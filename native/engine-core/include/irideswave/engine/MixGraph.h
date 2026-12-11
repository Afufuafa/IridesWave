#pragma once

#include <atomic>
#include <vector>
#include "irideswave/engine/MixLane.h"
#include <memory>
#include "irideswave/engine/PdcDelay.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {
// Packed control-thread representation. Bus indices refer to a validated topological
// ordering, never to the UI display order. -1 is the unique master output.
// Live send level/balance. The audio thread reads only these atomics; the plain gain/pan fields
// are control-thread state used when a graph is built and are never read while rendering.
struct MixSendCtl { std::atomic<float> gain{1.f}; std::atomic<float> pan{0.f}; };
// Shared so the spec stays copyable while route vectors grow; one instance per send either way.
struct MixSendSpec { int target; float gain; bool pre; PdcDelay delay{}; MixLane lane{}; float liveGain{1.f}; float pan{0.f}; std::shared_ptr<MixSendCtl> ctl{}; };
struct DetectorSpec { int target, slot; float gain; bool pre; PdcDelay delay{}; };
struct MixRouteSpec { int output{-1}; std::vector<MixSendSpec> sends; float trim{1.f}; std::vector<DetectorSpec> detectors; PdcDelay direct{}; MixLane fader{},pan{}; };
using MixInserts = std::vector<std::shared_ptr<AudioNode>>;
struct MixBusSpec {
    MixRouteSpec route;
    float gain{1.f}, pan{0.f};
    bool mute{false}, solo{false};
    MixInserts inserts;
};
struct MixBusLive {
    std::atomic<float> gain{1}, pan{0}, trim{1}, peakL{0}, peakR{0}, rmsL{0}, rmsR{0};
    std::atomic<bool> mute{false};
    float smoothL{1}, smoothR{1};
};
struct MixGraph {
    std::unique_ptr<MixBusLive[]> live;
    std::vector<std::vector<std::unique_ptr<StereoBuffer>>> keys;
    int masterArrival{0};
    // Monitoring only: when set, the detector key of that insert is added to master so the user can
    // hear what is driving the compressor. Never part of the normal mix path.
    std::atomic<int> listenBus{-1}, listenSlot{-1};
    std::vector<std::array<PdcDelay,kMaxReturnBuses>> legacySendDelays;
    std::array<StereoBuffer,kMaxReturnBuses> legacyScratch;
    std::vector<int> compiledTrackLatency;
    // Topological control-thread pass. For a detector on insert k, main reaches
    // the detector comparison after the preceding inserts, not at bus input time.
    bool preparePdc(const std::vector<int>& trackLatency) {
        constexpr int maxPath=262144;
        size_t remainingFrames=4*1024*1024; // 32 MiB of stereo delay storage per graph
        if(trackLatency.size()!=tracks.size() || !valid())return false;
        std::vector<int> input(buses.size()+1),output(buses.size());
        std::vector<std::vector<int>> prefix(buses.size());
        for(size_t i=0;i<buses.size();++i){
            int total=0;
            for(const auto& fx:buses[i].inserts){
                prefix[i].push_back(total);
                int d=fx&&!fx->isBypassed()?fx->getLatencySamples():0;
                if(d<0 || d>maxPath-total)return false;
                total+=d;
            }
            prefix[i].push_back(total);
        }
        auto dest=[&](int t){return t<0?buses.size():static_cast<size_t>(t);};
        auto propagate=[&](const MixRouteSpec& route,int time){
            auto& main=input[dest(route.output)];main=std::max(main,time);
            for(auto& s:route.sends)input[s.target]=std::max(input[s.target],time);
            for(auto& d:route.detectors)input[d.target]=std::max(input[d.target],time-prefix[d.target][d.slot]);
        };
        for(size_t i=0;i<tracks.size();++i){int t=trackLatency[i];if(t<0 || t>maxPath)return false;propagate(tracks[i],t);}
        for(size_t i=0;i<buses.size();++i){output[i]=input[i]+prefix[i].back();if(output[i]>maxPath)return false;propagate(buses[i].route,output[i]);}
        // Stage all rings before replacing any active edge (reject over-budget plans atomically).
        std::vector<std::pair<PdcDelay*,PdcDelay>> pending;
        auto stage=[&](PdcDelay& target,int frames){pending.emplace_back(&target,PdcDelay{});return pending.back().second.allocate(frames,remainingFrames);};
        auto alloc=[&](MixRouteSpec& r,int time){
            if(!stage(r.direct,input[dest(r.output)]-time))return false;
            for(auto& s:r.sends)if(!stage(s.delay,input[s.target]-time))return false;
            for(auto& d:r.detectors)if(!stage(d.delay,input[d.target]+prefix[d.target][d.slot]-time))return false;
            return true;
        };
        for(size_t i=0;i<tracks.size();++i)if(!alloc(tracks[i],trackLatency[i]))return false;
        for(size_t i=0;i<buses.size();++i)if(!alloc(buses[i].route,output[i]))return false;
        // Legacy A/B returns have zero algorithmic latency (their echo/reverb time
        // is musical). Align the track feed at unity before summing into each return.
        std::vector<std::array<PdcDelay,kMaxReturnBuses>> legacy(tracks.size());
        for(size_t i=0;i<tracks.size();++i)for(auto& delay:legacy[i])
            if(!delay.allocate(input.back()-trackLatency[i],remainingFrames))return false;
        legacySendDelays.swap(legacy);
        compiledTrackLatency=trackLatency;
        for(auto& entry:pending)*entry.first=std::move(entry.second);
        masterArrival=input.back();return true;
    }
    void clearDelays() noexcept {
        auto clear=[](MixRouteSpec& r){r.direct.clear();for(auto& s:r.sends)s.delay.clear();for(auto& d:r.detectors)d.delay.clear();};
        for(auto& delays:legacySendDelays)for(auto& delay:delays)delay.clear();
        for(auto& r:tracks)clear(r);
        for(auto& b:buses)clear(b.route);
    }
    void clearInputs(int frames) noexcept {
        for(auto& buf:buffers) buf.view(frames).clear();
        for(auto& slots:keys) for(auto& key:slots) if(key) key->view(frames).clear();
    }
    void prepareLive() {
        keys.resize(buses.size());
        for(size_t i=0;i<buses.size();++i) keys[i].resize(buses[i].inserts.size());
        auto bind=[&](const MixRouteSpec& r){for(auto& d:r.detectors){auto& k=keys[d.target][d.slot];if(!k)k=std::make_unique<StereoBuffer>();}};
        for(auto& r:tracks) bind(r);
        for(auto& b:buses) bind(b.route);
        live = std::make_unique<MixBusLive[]>(buses.size());
        for(size_t i=0;i<buses.size();++i) {
            const auto& b=buses[i]; auto& c=live[i]; c.gain=b.gain;c.pan=b.pan;c.trim=b.route.trim;c.mute=b.mute;
            c.smoothL=b.gain*(1.f-std::max(0.f,b.pan)); c.smoothR=b.gain*(1.f+std::min(0.f,b.pan));
        }
        auto live=[](MixRouteSpec& r){for(auto& s:r.sends){
            s.ctl=std::make_shared<MixSendCtl>(); s.ctl->gain.store(s.gain,std::memory_order_relaxed);
            s.ctl->pan.store(s.pan,std::memory_order_relaxed); s.liveGain=s.gain;
        }};
        for(auto& r:tracks)live(r);
        for(auto& b:buses)live(b.route);
    }
    std::vector<MixRouteSpec> tracks;
    std::vector<MixBusSpec> buses;
    MixInserts masterInserts;
    std::vector<StereoBuffer> buffers;
    StereoBuffer postScratch;
    double automationBeat{-1};
    bool hasBusSolo{false};
    std::vector<bool> upstream, downstream;
    void prepareSolo() {
        upstream.assign(buses.size(),false); downstream.assign(buses.size(),false); hasBusSolo=false;
        for(size_t i=buses.size();i-- > 0;) {
            const auto& b=buses[i]; hasBusSolo |= b.solo;
            upstream[i]=b.solo || (b.route.output>=0 && upstream[b.route.output]);
            for(auto& s:b.route.sends) if(upstream[s.target]) upstream[i]=true;
        }
        for(size_t i=0;i<buses.size();++i) {
            const auto& b=buses[i]; if(!b.solo && !downstream[i]) continue;
            downstream[i]=true;
            if(b.route.output>=0) downstream[b.route.output]=true;
            for(auto& s:b.route.sends) downstream[s.target]=true;
        }
    }
    bool allowEdge(int target, bool full) const noexcept {
        return !hasBusSolo || full || (target>=0 && upstream[target]);
    }

    bool valid() const noexcept {
        const int count = static_cast<int>(buses.size());
        auto routeOK = [this,count](const MixRouteSpec& r, int source) {
            if(!r.fader.valid(0,1.5f)||!r.pan.valid(-1,1))return false;
            for(auto& s:r.sends)if(!s.lane.valid(0,1))return false;
            if (!(r.trim >= 0.f && r.trim <= 4.f)) return false;
            if (r.output != -1 && (r.output <= source || r.output >= count)) return false;
            for (const auto& s : r.sends) if (s.target <= source || s.target >= count || !(s.gain >= 0.f && s.gain <= 1.f) || !(s.pan >= -1.f && s.pan <= 1.f)) return false;
            for(auto& d:r.detectors){
                if(d.target<=source || d.target>=count || d.slot<0 || !(d.gain>=0 && d.gain<=4)) return false;
                auto& chain=buses[d.target].inserts;
                if(static_cast<size_t>(d.slot)>=chain.size() || !chain[d.slot] || !chain[d.slot]->acceptsDetector()) return false;
            }
            return true;
        };
        for (const auto& r : tracks) if (!routeOK(r, -1)) return false;
        for (int i = 0; i < count; ++i) if (!routeOK(buses[i].route, i) || !(buses[i].gain >= 0 && buses[i].gain <= 4) || !(buses[i].pan >= -1 && buses[i].pan <= 1)) return false;
        return true;
    }
    StereoBufferView destination(int idx, StereoBufferView master) noexcept {
        return idx < 0 ? master : buffers[idx].view(master.numFrames);
    }
    // Per-block: automation overrides the manual send level; PdcDelay ramps between blocks.
    void updateSendGains() noexcept {
        auto apply=[this](MixRouteSpec& r){for(auto& s:r.sends)
            s.liveGain=s.lane.read(automationBeat,s.ctl?s.ctl->gain.load(std::memory_order_relaxed):s.gain);};
        for(auto& r:tracks)apply(r);
        for(auto& b:buses)apply(b.route);
    }
    void send(MixRouteSpec& route, bool pre, StereoBufferView src, bool full = false) noexcept {
        for(auto& d:route.detectors) if(d.pre==pre) d.delay.add(keys[d.target][d.slot]->view(src.numFrames),src,d.gain,d.gain);
        for (auto& s : route.sends) if (s.pre == pre && allowEdge(s.target,full)) {
            // Without an active lane the manual level is authoritative, so a send added after
            // prepareLive() can never fall back to unity gain.
            const float manual=s.ctl?s.ctl->gain.load(std::memory_order_relaxed):s.gain;
            const float pan=s.ctl?s.ctl->pan.load(std::memory_order_relaxed):s.pan;
            const float g = s.lane.points.empty() ? manual : s.liveGain;
            s.delay.add(buffers[s.target].view(src.numFrames),src,g*(1.f-std::max(0.f,pan)),g*(1.f+std::min(0.f,pan)));
        }
    }
    static void processInserts(const MixInserts& chain, StereoBufferView audio, const ProcessContext& ctx) noexcept {
        for (const auto& fx : chain) if (fx && !fx->isBypassed()) fx->process(audio, ctx);
    }
    void processBuses(StereoBufferView master, const ProcessContext& ctx) noexcept {
        for (size_t i = 0; i < buses.size(); ++i) {
            auto& b = buses[i]; auto audio = buffers[i].view(master.numFrames);
            auto& c=live[i]; const float trim=c.trim.load(std::memory_order_relaxed);
            if (trim != 1) for (int j=0; j<audio.numFrames; ++j) { audio.left[j] *= trim; audio.right[j] *= trim; }
            for(size_t slot=0;slot<b.inserts.size();++slot){
                const auto& fx=b.inserts[slot];if(!fx || fx->isBypassed()) continue;
                auto call=ctx; StereoBufferView key;
                if(keys[i][slot]) { key=keys[i][slot]->view(audio.numFrames); call.detector=&key; }
                fx->process(audio,call);
            }
            if (c.mute.load(std::memory_order_relaxed)) { c.peakL=0;c.peakR=0;c.rmsL=0;c.rmsR=0;continue; }
            const bool full = hasBusSolo && downstream[i];
            send(b.route, true, audio,full);
            // Stereo balance, unity center. Track pan law remains unchanged.
            const float gain=b.route.fader.read(automationBeat,c.gain.load(std::memory_order_relaxed)), pan=b.route.pan.read(automationBeat,c.pan.load(std::memory_order_relaxed));
            const float l=gain*(1.f-std::max(0.f,pan)), r=gain*(1.f+std::min(0.f,pan));
            float pl=0,pr=0,sl=0,sr=0;
            for (int j=0; j<audio.numFrames; ++j) {
                c.smoothL+=(l-c.smoothL)*0.015f; c.smoothR+=(r-c.smoothR)*0.015f;
                const float a=(audio.left[j]*=c.smoothL), d=(audio.right[j]*=c.smoothR);
                pl=std::max(pl,std::fabs(a));pr=std::max(pr,std::fabs(d));sl+=a*a;sr+=d*d;
            }
            c.peakL=pl;c.peakR=pr;c.rmsL=std::sqrt(sl/audio.numFrames);c.rmsR=std::sqrt(sr/audio.numFrames);
            if (allowEdge(b.route.output,full)) b.route.direct.add(destination(b.route.output, master),audio,1.f,1.f);
            send(b.route,false,audio,full);
        }
        const int lb=listenBus.load(std::memory_order_relaxed);
        if(lb>=0 && static_cast<size_t>(lb)<buses.size()){
            const int ls=listenSlot.load(std::memory_order_relaxed);
            if(ls>=0 && static_cast<size_t>(ls)<keys[lb].size() && keys[lb][ls]){
                auto k=keys[lb][ls]->view(master.numFrames);
                for(int j=0;j<master.numFrames;++j){master.left[j]+=k.left[j];master.right[j]+=k.right[j];}
            }
        }
    }
};
}
