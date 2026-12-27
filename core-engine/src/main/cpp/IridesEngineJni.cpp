#include <jni.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <memory>
#include <mutex>
#include <shared_mutex>
#include <string>
#include <unordered_map>
#include <vector>
#if defined(__ANDROID__)
#include <fcntl.h>
#include <malloc.h>
#include <signal.h>
#include <unistd.h>
#endif

#include "AapRemoteProcessor.h"
#include "OboeAudioDriver.h"
#include "RemoteBridgeNode.h"
#include "irideswave/clap/ClapPluginNode.h"
#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/dsp/BuiltinInstruments.h"
#include "irideswave/dsp/OpenUtauVocalNode.h"
#include "irideswave/dsp/SoundFontNode.h"
#include "irideswave/engine/DawEngine.h"
#include "irideswave/sequencer/ArrangementPlayer.h"
#include "irideswave/wavetable/AapPluginAbi.h"
#include "irideswave/wavetable/LocalAapNode.h"
#include "irideswave/wavetable/WavetableBank.h"
#include "irideswave/wavetable/WavetableSynth.h"

namespace {

using namespace irideswave;
using namespace irideswave::android;
using namespace irideswave::wavetable;

struct NativeEngineHolder {
    DawEngine engine;
    OboeAudioDriver driver;

    NativeEngineHolder() : driver(engine) {}
};

std::shared_mutex gEngineRegistryMutex;
std::unordered_map<jlong, std::shared_ptr<NativeEngineHolder>> gEngineRegistry;
std::atomic<jlong> gNextEngineHandle{1};

#if defined(__ANDROID__)
char gNativeCrashLogPath[512] = {0};
struct sigaction gPrevSigSegv {};
struct sigaction gPrevSigAbrt {};
struct sigaction gPrevSigBus {};
struct sigaction gPrevSigFpe {};
struct sigaction gPrevSigIll {};
std::atomic<bool> gCrashHandlerInstalled{false};

inline void writeAllSafe(int fd, const char* buf, size_t len) {
    size_t written = 0;
    while (written < len) {
        ssize_t n = ::write(fd, buf + written, len - written);
        if (n <= 0) break;
        written += static_cast<size_t>(n);
    }
}

void iridesNativeCrashHandler(int sig, siginfo_t* info, void* ctx) {
    // Async-signal-safe minimal crash marker write (no heap alloc, no stdio, no locks)
    if (gNativeCrashLogPath[0] != '\0') {
        int fd = ::open(gNativeCrashLogPath, O_WRONLY | O_CREAT | O_TRUNC, 0644);
        if (fd >= 0) {
            const char* hdr = "NATIVE_SIGNAL=";
            writeAllSafe(fd, hdr, 14);
            const char* name = "UNKNOWN";
            switch (sig) {
                case SIGSEGV: name = "SIGSEGV"; break;
                case SIGABRT: name = "SIGABRT"; break;
                case SIGBUS:  name = "SIGBUS";  break;
                case SIGFPE:  name = "SIGFPE";  break;
                case SIGILL:  name = "SIGILL";  break;
                default: break;
            }
            size_t nlen = 0;
            while (name[nlen] != '\0') ++nlen;
            writeAllSafe(fd, name, nlen);
            writeAllSafe(fd, "\n", 1);
            ::fsync(fd);
            ::close(fd);
        }
    }
    struct sigaction* prev = nullptr;
    switch (sig) {
        case SIGSEGV: prev = &gPrevSigSegv; break;
        case SIGABRT: prev = &gPrevSigAbrt; break;
        case SIGBUS:  prev = &gPrevSigBus;  break;
        case SIGFPE:  prev = &gPrevSigFpe;  break;
        case SIGILL:  prev = &gPrevSigIll;  break;
        default: break;
    }
    if (prev && (prev->sa_flags & SA_SIGINFO) && prev->sa_sigaction) {
        prev->sa_sigaction(sig, info, ctx);
    } else if (prev && prev->sa_handler != SIG_DFL && prev->sa_handler != SIG_IGN && prev->sa_handler) {
        prev->sa_handler(sig);
    } else {
        ::signal(sig, SIG_DFL);
        ::raise(sig);
    }
}
#endif

inline std::shared_ptr<NativeEngineHolder> fromHandle(jlong h) {
    if (h <= 0) return nullptr;
    std::shared_lock<std::shared_mutex> lock(gEngineRegistryMutex);
    auto it = gEngineRegistry.find(h);
    return (it != gEngineRegistry.end()) ? it->second : nullptr;
}

struct NativeAudioAsset {
    int32_t sampleRate{48000};
    std::shared_ptr<std::vector<int16_t>> left;
    std::shared_ptr<std::vector<int16_t>> right;
};

// Shared native C++ PCM pool keyed by filePath:
// Decoded PCM lives in native heap (gigabytes available) instead of tiny Android ART Java heap,
// and multiple clips referencing the same audio file share the exact same shared_ptr with ZERO copy!
// Staging buffers are keyed by unique monotonic sessionId so concurrent decodes can NEVER interleave!
std::mutex gAudioPoolMutex;
std::unordered_map<std::string, NativeAudioAsset> gAudioPool;
std::unordered_map<int64_t, NativeAudioAsset> gAudioStaging;
std::atomic<int64_t> gNextAudioSessionId{1};

std::string jstringToStd(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    if (!c) return {};
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeCreate(JNIEnv*, jobject) {
    auto holder = std::make_shared<NativeEngineHolder>();
    const jlong id = gNextEngineHandle.fetch_add(1, std::memory_order_relaxed);
    {
        std::unique_lock<std::shared_mutex> lock(gEngineRegistryMutex);
        gEngineRegistry.emplace(id, std::move(holder));
    }
    return id;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    std::shared_ptr<NativeEngineHolder> holder;
    {
        std::unique_lock<std::shared_mutex> lock(gEngineRegistryMutex);
        auto it = gEngineRegistry.find(handle);
        if (it == gEngineRegistry.end()) return;
        holder = std::move(it->second);
        gEngineRegistry.erase(it);
    }
    if (holder) {
        holder->driver.stop();
        holder->engine.clearTracks();
    }
    holder.reset();
    DeferredReclaimer::instance().collect();
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeStartAudio(JNIEnv*, jobject, jlong handle) {
    auto h = fromHandle(handle);
    return (h && h->driver.start()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeRestartAudio(JNIEnv*, jobject, jlong handle) {
    auto h = fromHandle(handle);
    return (h && h->driver.restart()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeStopAudio(JNIEnv*, jobject, jlong handle) {
    if (auto h = fromHandle(handle)) h->driver.stop();
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetBufferMultiplier(JNIEnv*, jobject, jlong handle, jint mult) {
    if (auto h = fromHandle(handle)) h->driver.setBufferMultiplier(mult);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetOutputDeviceId(JNIEnv*, jobject, jlong handle, jint deviceId) {
    auto h = fromHandle(handle);
    return (h && h->driver.setOutputDeviceId(deviceId)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jintArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetAudioStats(JNIEnv* env, jobject, jlong handle) {
    // [sampleRate, framesPerBurst, bufferSizeFrames, bufferMultiplier]
    jintArray arr = env->NewIntArray(4);
    jint vals[4]{48000, 192, 384, 2};
    if (auto h = fromHandle(handle)) {
        vals[0] = h->driver.getSampleRate();
        vals[1] = h->driver.getFramesPerBurst();
        vals[2] = h->driver.getBufferSizeInFrames();
        vals[3] = h->driver.getBufferMultiplier();
    }
    env->SetIntArrayRegion(arr, 0, 4, vals);
    return arr;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeInstallCrashHandler(JNIEnv* env, jclass, jstring pathStr) {
#if defined(__ANDROID__)
    if (!pathStr) return;
    const char* raw = env->GetStringUTFChars(pathStr, nullptr);
    if (!raw) return;
    size_t i = 0;
    while (raw[i] != '\0' && i + 1 < sizeof(gNativeCrashLogPath)) {
        gNativeCrashLogPath[i] = raw[i];
        ++i;
    }
    gNativeCrashLogPath[i] = '\0';
    env->ReleaseStringUTFChars(pathStr, raw);

    bool expected = false;
    if (!gCrashHandlerInstalled.compare_exchange_strong(expected, true)) {
        return;
    }
    struct sigaction sa {};
    sa.sa_sigaction = iridesNativeCrashHandler;
    sa.sa_flags = SA_SIGINFO | SA_RESETHAND;
    sigemptyset(&sa.sa_mask);
    ::sigaction(SIGSEGV, &sa, &gPrevSigSegv);
    ::sigaction(SIGABRT, &sa, &gPrevSigAbrt);
    ::sigaction(SIGBUS,  &sa, &gPrevSigBus);
    ::sigaction(SIGFPE,  &sa, &gPrevSigFpe);
    ::sigaction(SIGILL,  &sa, &gPrevSigIll);
#else
    (void)env;
    (void)pathStr;
#endif
}

JNIEXPORT jint JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetSampleRate(JNIEnv*, jobject, jlong handle) {
    auto h = fromHandle(handle);
    return h ? h->driver.getSampleRate() : 48000;
}

JNIEXPORT jint JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAddTrack(JNIEnv* env, jobject, jlong handle,
                                                        jstring name, jint colorArgb) {
    auto h = fromHandle(handle);
    if (!h) return -1;
    const char* cname = env->GetStringUTFChars(name, nullptr);
    const int32_t idx = h->engine.addTrack(cname ? cname : "Track", static_cast<uint32_t>(colorArgb));
    env->ReleaseStringUTFChars(name, cname);
    return idx;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeRemoveTrack(JNIEnv*, jobject, jlong handle, jint trackIndex) {
    if (auto h = fromHandle(handle)) {
        h->engine.forEachDeviceQuiesced([](const std::shared_ptr<AudioNode>& node) {
            if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(node)) {
                aap->detach();
            }
        }, trackIndex);
        h->engine.removeTrack(trackIndex);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeClearTracks(JNIEnv*, jobject, jlong handle) {
    if (auto h = fromHandle(handle)) {
        h->engine.forEachDeviceQuiesced([](const std::shared_ptr<AudioNode>& node) {
            if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(node)) {
                aap->detach();
            }
        });
        h->engine.clearTracks();
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachBuiltinWavetable(JNIEnv*, jobject, jlong handle,
                                                                      jint trackIndex, jint deviceSlot,
                                                                      jint factoryPreset) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    auto node = std::make_shared<LocalAapNode>(
        GetAndroidAudioPluginFactory(),
        WavetableSynth::kPluginId,
        "IridesWave Synth",
        NodeKind::Instrument);
    track->setDevice(deviceSlot, node);
    h->engine.setDeviceParameter(trackIndex, deviceSlot, kPresetIndex, static_cast<float>(factoryPreset));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachBuiltinInstrument(JNIEnv*, jobject, jlong handle,
                                                                       jint trackIndex, jint deviceSlot,
                                                                       jint instType) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    std::shared_ptr<AudioNode> node;
    switch (instType) {
        case 0: node = std::make_shared<GrandPianoNode>(); break;
        case 1: node = std::make_shared<StudioDrumKitNode>(); break;
        case 2: node = std::make_shared<OrchestraEnsembleNode>(); break;
        case 3: node = std::make_shared<FmSynthNode>(); break;
        case 4: node = std::make_shared<ChoirPadNode>(); break;
        case 5: node = std::make_shared<GuitarPluckNode>(); break;
        case 6: node = std::make_shared<VintageKeysNode>(); break;
        case 7: node = std::make_shared<WorldEthnicNode>(); break;
        case 8: node = std::make_shared<Sub808BassNode>(); break;
        case 9: node = std::make_shared<SoundFontNode>(); break;
        default: return;
    }
    track->setDevice(deviceSlot, node);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeLoadSoundFontBank(JNIEnv* env, jobject, jstring sf2Path) {
    if (!sf2Path) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(sf2Path, nullptr);
    if (!chars) return JNI_FALSE;
    std::string path(chars);
    env->ReleaseStringUTFChars(sf2Path, chars);
    return SoundFontBankPool::loadDefaultBank(path) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeLoadSoundFontBankAt(JNIEnv* env, jobject, jint slot, jstring sf2Path) {
    if (!sf2Path) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(sf2Path, nullptr);
    if (!chars) return JNI_FALSE;
    std::string path(chars);
    env->ReleaseStringUTFChars(sf2Path, chars);
    return SoundFontBankPool::loadBankAt(static_cast<int>(slot), path) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeIsSoundFontBankLoadedAt(JNIEnv*, jobject, jint slot) {
    return SoundFontBankPool::isSlotLoaded(static_cast<int>(slot)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeUnloadSoundFontBankAt(JNIEnv*, jobject, jint slot) {
    return SoundFontBankPool::unloadBankAt(static_cast<int>(slot)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeUnloadSoundFontBankIfUnused(JNIEnv*, jobject) {
    return SoundFontBankPool::unloadIfUnused() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeIsSoundFontBankLoaded(JNIEnv*, jobject) {
    return SoundFontBankPool::isLoaded() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativePurgeAllocator(JNIEnv*, jobject) {
    DeferredReclaimer::instance().collect();
#if defined(__ANDROID__) && defined(M_PURGE)
    mallopt(M_PURGE, 0);
#endif
}

JNIEXPORT jfloat JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeBusReduction(JNIEnv*,jobject,jlong handle,jint bus,jint slot) {
    auto h=fromHandle(handle);return h?h->engine.mixGainReduction(bus,slot):-1.f;
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeRefreshPdc(JNIEnv*,jobject,jlong handle) {
    auto h=fromHandle(handle);return h && h->engine.refreshMixLatency();
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetBusControls(JNIEnv*, jobject, jlong handle, jint bus, jfloat gain, jfloat pan, jfloat trim, jboolean mute, jboolean solo) {
    auto h=fromHandle(handle); return h && h->engine.setMixBusControls(bus,gain,pan,trim,mute,solo);
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetSendControls(JNIEnv*, jobject, jlong handle, jint source, jboolean fromTrack, jint index, jfloat gain, jfloat pan) {
    auto h=fromHandle(handle); return h && h->engine.setMixSendControls(source,fromTrack==JNI_TRUE,index,gain,pan);
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetMixTrackTrim(JNIEnv*, jobject, jlong handle, jint track, jfloat trim) {
    auto h=fromHandle(handle); return h && h->engine.setMixTrackTrim(track,trim);
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetBusDeviceParam(JNIEnv*, jobject, jlong handle, jint bus, jint slot, jint paramId, jfloat value) {
    auto h=fromHandle(handle); return h && h->engine.setMixBusDeviceParameter(bus,slot,paramId,value);
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetBusDeviceBypass(JNIEnv*, jobject, jlong handle, jint bus, jint slot, jboolean bypassed) {
    auto h=fromHandle(handle); return h && h->engine.setMixBusDeviceBypass(bus,slot,bypassed==JNI_TRUE);
}
JNIEXPORT jboolean JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeSetDetectorListen(JNIEnv*, jobject, jlong handle, jint bus, jint slot, jboolean on) {
    auto h=fromHandle(handle); return h && h->engine.setDetectorListen(bus,slot,on==JNI_TRUE);
}
JNIEXPORT jfloatArray JNICALL Java_com_irideswave_engine_IridesAudioEngine_nativeMixerMeters(JNIEnv* env,jobject,jlong handle) {
    auto h=fromHandle(handle); if(!h)return nullptr;
    auto meters=h->engine.mixerMeters();std::vector<float> values;values.reserve(4*meters.size());
    for(const auto& m: meters)values.insert(values.end(),{m.peakL,m.peakR,m.rmsL,m.rmsR});
    auto arr=env->NewFloatArray(static_cast<jsize>(values.size())); if(arr)env->SetFloatArrayRegion(arr,0,values.size(),values.data());return arr;
}

static std::shared_ptr<AudioNode> makeMixFx(int type) {
    switch (type) {
        case 0: return std::make_shared<StudioFilterNode>();
        case 1: return std::make_shared<SimpleReverbNode>(false);
        case 2: return std::make_shared<StereoDelayNode>(false);
        case 3: return std::make_shared<ParametricEq3Node>();
        case 4: return std::make_shared<StudioCompressorNode>();
        case 5: return std::make_shared<ChorusEnsembleNode>();
        case 6: return std::make_shared<TubeOverdriveNode>();
        case 7: return std::make_shared<StereoPhaserNode>();
        case 8: return std::make_shared<StereoFlangerNode>();
        case 9: return std::make_shared<AutoPanTremoloNode>();
        case 10: return std::make_shared<ShimmerReverbNode>(false);
        case 11: return std::make_shared<StereoWidenerNode>();
        case 12: return std::make_shared<ParametricEq8Node>();
        case 13: return std::make_shared<AutoFilterNode>();
        case 14: return std::make_shared<GateExpanderNode>();
        case 15: return std::make_shared<BrickwallLimiterNode>();
        case 16: return std::make_shared<VinylTapeNode>();
        case 17: return std::make_shared<MultibandOttNode>();
        case 18: return std::make_shared<PlateReverbNode>(false);
        case 19: return std::make_shared<SpringReverbNode>(false);
        case 20: return std::make_shared<CathedralFdnReverbNode>(false);
        default: return nullptr;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetMixGraph(JNIEnv* env, jobject, jlong handle, jintArray packet) {
    auto h = fromHandle(handle);
    if (!h || !packet) return JNI_FALSE;
    const int size = env->GetArrayLength(packet);
    if (!size) return h->engine.setMixGraph(nullptr);
    std::vector<jint> words(size);
    env->GetIntArrayRegion(packet, 0, size, words.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    int pos=0; bool ok=true;
    auto integer = [&]() -> int { if (pos>=size) { ok=false; return 0; } return words[pos++]; };
    auto scalar = [&]() { int bits=integer(); float v; static_assert(sizeof(v)==sizeof(bits)); std::memcpy(&v,&bits,sizeof(v)); if (!std::isfinite(v)) ok=false; return v; };
    auto count = [&](int limit) { int n=integer(); if(n<0 || n>limit || n>size-pos) {ok=false;return 0;} return n; };
    if(integer()!=3) return JNI_FALSE;
    int tracks=count(h->engine.getTrackCount()), buses=count(1024);
    if (!ok || tracks != h->engine.getTrackCount()) return JNI_FALSE;
    auto graph=std::make_unique<MixGraph>();
    graph->tracks.resize(tracks); graph->buses.resize(buses);
    auto route = [&](MixRouteSpec& r) {
        r.output=integer(); r.trim=scalar(); const int n=count(buses);
        for(int i=0;i<n && ok;++i){
            MixSendSpec s; s.target=integer(); s.gain=scalar(); s.pre=integer()!=0; s.pan=scalar();
            if(!(s.gain>=0.f && s.gain<=1.f && s.pan>=-1.f && s.pan<=1.f)) ok=false;
            r.sends.push_back(std::move(s));
        }
        const int keys=count(buses*128);
        for(int i=0;i<keys && ok;++i) r.detectors.push_back({integer(),integer(),scalar(),integer()!=0});
        int lanes=count(n+2);for(int i=0;i<lanes && ok;++i){
            int kind=integer(),slot=integer();MixLane* l=nullptr;
            if(kind==0)l=&r.fader;else if(kind==1)l=&r.pan;else if(kind==2 && slot>=0 && slot<n)l=&r.sends[slot].lane;
            if(!l){ok=false;return;}int points=count(65536);
            for(int j=0;j<points && ok;++j){uint64_t bits=static_cast<uint32_t>(integer());bits|=uint64_t(static_cast<uint32_t>(integer()))<<32;double beat;std::memcpy(&beat,&bits,sizeof(beat));l->points.push_back({beat,scalar()});}
        }
    };
    auto chain = [&](MixInserts& inserts) {
        int n=count(128);
        for(int i=0;i<n && ok;++i) {
            auto fx=makeMixFx(integer()); if(!fx) {ok=false;return;}
            fx->setBypassed(integer()!=0); const int params=count(1024);
            for(int j=0;j<params && ok;++j) {int id=integer(); fx->setParameter(id,scalar());}
            inserts.push_back(std::move(fx));
        }
    };
    for(auto& r:graph->tracks) route(r);
    for(auto& b:graph->buses) {route(b.route); b.gain=scalar(); b.pan=scalar(); b.mute=integer()!=0; b.solo=integer()!=0;chain(b.inserts);}
    chain(graph->masterInserts);
    return ok && pos==size && h->engine.setMixGraph(std::move(graph));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachBuiltinFx(JNIEnv*, jobject, jlong handle,
                                                               jint trackIndex, jint deviceSlot,
                                                               jint fxType) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    if (auto node = makeMixFx(fxType)) track->setDevice(deviceSlot, node);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeRemoveDevice(JNIEnv*, jobject, jlong handle,
                                                            jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return;
    h->engine.removeDeviceQuiesced(trackIndex, deviceSlot, [](const std::shared_ptr<AudioNode>& node) {
        if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(node)) {
            aap->detach();
        }
    });
}

static jobjectArray packAudioNodeParamDescriptors(JNIEnv* env, const AudioNode& node);

JNIEXPORT jobjectArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachRemoteAapPlugin(JNIEnv* env, jobject, jlong handle,
                                                                     jint trackIndex, jint deviceSlot,
                                                                     jlong aapClientPtr,
                                                                     jstring pluginId,
                                                                     jstring displayName,
                                                                     jint instanceId,
                                                                     jboolean isInstrument) {
    auto h = fromHandle(handle);
    if (!h || aapClientPtr == 0) return nullptr;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return nullptr;

    const char* cId = env->GetStringUTFChars(pluginId, nullptr);
    const char* cName = env->GetStringUTFChars(displayName, nullptr);
    auto* client = reinterpret_cast<aap::PluginClient*>(aapClientPtr);

    auto remoteNode = AapRemoteProcessor::create(
        client,
        cId ? cId : "",
        cName ? cName : "AAP Plugin",
        instanceId,
        h->driver.getSampleRate(),
        isInstrument ? NodeKind::Instrument : NodeKind::AudioEffect);

    env->ReleaseStringUTFChars(pluginId, cId);
    env->ReleaseStringUTFChars(displayName, cName);

    if (!remoteNode) return nullptr;
    if (!track->setDevice(deviceSlot, remoteNode)) return nullptr;
    return packAudioNodeParamDescriptors(env, *remoteNode);
}

static jobjectArray packAudioNodeParamDescriptors(JNIEnv* env, const AudioNode& node) {
    jclass strCls = env->FindClass("java/lang/String");
    const int32_t count = std::min<int32_t>(node.getParameterCount(), 48);
    jobjectArray arr = env->NewObjectArray(count, strCls, nullptr);
    for (int32_t i = 0; i < count; ++i) {
        const auto d = node.getParameterDescriptor(i);
        const float cur = node.getParameter(d.id);
        std::string line = std::to_string(d.id) + "\t" +
                           std::to_string(d.minValue) + "\t" +
                           std::to_string(d.maxValue) + "\t" +
                           std::to_string(cur) + "\t" +
                           d.group + "\t" +
                           d.name;
        jstring js = env->NewStringUTF(line.c_str());
        env->SetObjectArrayElement(arr, i, js);
        env->DeleteLocalRef(js);
    }
    return arr;
}

JNIEXPORT jobjectArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeScanClapFile(
    JNIEnv* env, jobject, jstring filePath) {
    jclass strCls = env->FindClass("java/lang/String");
    if (!filePath) return env->NewObjectArray(0, strCls, nullptr);
    const std::string path = jstringToStd(env, filePath);
    std::string err;
    auto infos = ClapScanner::scanFile(path, &err);
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(infos.size()), strCls, nullptr);
    for (size_t i = 0; i < infos.size(); ++i) {
        const auto& info = infos[i];
        std::string row = info.pluginId + "\t" +
                          info.name + "\t" +
                          info.vendor + "\t" +
                          info.version + "\t" +
                          (info.isInstrument ? "1" : "0");
        jstring js = env->NewStringUTF(row.c_str());
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), js);
        env->DeleteLocalRef(js);
    }
    return arr;
}

JNIEXPORT jobjectArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachClapPlugin(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jstring filePath, jstring pluginId) {
    auto h = fromHandle(handle);
    if (!h || !filePath) return nullptr;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return nullptr;

    const std::string path = jstringToStd(env, filePath);
    const std::string pid = jstringToStd(env, pluginId);
    auto node = std::make_shared<ClapPluginNode>();
    std::string err;
    if (!node->load(path, pid, &err)) {
        return nullptr;
    }
    node->prepare(static_cast<double>(h->driver.getSampleRate()), kMaxBlockFrames);
    if (!track->setDevice(deviceSlot, node)) {
        return nullptr;
    }
    return packAudioNodeParamDescriptors(env, *node);
}

JNIEXPORT jobjectArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachRemoteBridgePlugin(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jstring host, jint port, jstring remotePluginId, jboolean isInstrument, jboolean offlineSync) {
    auto h = fromHandle(handle);
    if (!h || !host || !remotePluginId) return nullptr;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return nullptr;

    const std::string hostStr = jstringToStd(env, host);
    const std::string pidStr = jstringToStd(env, remotePluginId);
    auto node = std::make_shared<RemoteBridgeNode>();
    std::string err;
    const double sr = static_cast<double>(h->driver.getSampleRate() > 0 ? h->driver.getSampleRate() : 48000);
    if (!node->connect(hostStr, port, pidStr, isInstrument == JNI_TRUE, sr, 512, offlineSync == JNI_TRUE, &err)) {
        return nullptr;
    }
    node->prepare(sr, 512);
    if (!track->setDevice(deviceSlot, node)) {
        return nullptr;
    }
    return packAudioNodeParamDescriptors(env, *node);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeOpenRemoteBridgeGui(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return JNI_FALSE;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return JNI_FALSE;
    auto dev = track->getDevice(deviceSlot);
    auto* bridge = dynamic_cast<RemoteBridgeNode*>(dev.get());
    return (bridge && bridge->openRemoteGui()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetRemoteBridgeRttUs(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return -1;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return -1;
    auto dev = track->getDevice(deviceSlot);
    auto* bridge = dynamic_cast<RemoteBridgeNode*>(dev.get());
    return bridge ? bridge->getLastRttMicros() : -1;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAttachOpenUtauVocal(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot, jint voiceProfile) {
    auto h = fromHandle(handle);
    if (!h) return JNI_FALSE;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return JNI_FALSE;
    auto node = std::make_shared<OpenUtauVocalNode>();
    node->prepare(static_cast<double>(h->driver.getSampleRate()), kMaxBlockFrames);
    node->setParameter(0, static_cast<float>(std::clamp(voiceProfile, 0, 2)));
    return track->setDevice(deviceSlot, node) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetVocalNoteCues(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jdoubleArray startBeats, jdoubleArray endBeats, jintArray pitches,
    jintArray vowelStartIds, jintArray vowelEndIds,
    jintArray consonantKinds, jfloatArray consonantFreqs) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    auto* vocal = dynamic_cast<OpenUtauVocalNode*>(dev.get());
    if (!vocal) return;

    const jsize n = env->GetArrayLength(pitches);
    auto* sb = env->GetDoubleArrayElements(startBeats, nullptr);
    auto* eb = env->GetDoubleArrayElements(endBeats, nullptr);
    auto* pt = env->GetIntArrayElements(pitches, nullptr);
    auto* vs = env->GetIntArrayElements(vowelStartIds, nullptr);
    auto* ve = env->GetIntArrayElements(vowelEndIds, nullptr);
    auto* cs = env->GetIntArrayElements(consonantKinds, nullptr);
    auto* cf = env->GetFloatArrayElements(consonantFreqs, nullptr);

    auto cues = std::make_shared<std::vector<VocalNoteCue>>();
    cues->reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        cues->push_back(VocalNoteCue{
            sb[i], eb[i], pt[i],
            static_cast<uint8_t>(std::clamp(vs[i], 0, 7)),
            static_cast<uint8_t>(std::clamp(ve[i], 0, 7)),
            static_cast<uint8_t>(std::clamp(cs[i], 0, 6)),
            cf[i]
        });
    }
    env->ReleaseDoubleArrayElements(startBeats, sb, JNI_ABORT);
    env->ReleaseDoubleArrayElements(endBeats, eb, JNI_ABORT);
    env->ReleaseIntArrayElements(pitches, pt, JNI_ABORT);
    env->ReleaseIntArrayElements(vowelStartIds, vs, JNI_ABORT);
    env->ReleaseIntArrayElements(vowelEndIds, ve, JNI_ABORT);
    env->ReleaseIntArrayElements(consonantKinds, cs, JNI_ABORT);
    env->ReleaseFloatArrayElements(consonantFreqs, cf, JNI_ABORT);

    vocal->setVocalNoteCues(std::move(cues));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetVocalAutomation(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jintArray laneCounts, jdoubleArray songBeats, jfloatArray values) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    auto* vocal = dynamic_cast<OpenUtauVocalNode*>(dev.get());
    if (!vocal) return;

    const jsize numLanes = std::min<jsize>(env->GetArrayLength(laneCounts), static_cast<jsize>(VocalAutomationSet::kLaneCount));
    const jsize totalPts = std::min(env->GetArrayLength(songBeats), env->GetArrayLength(values));
    auto* lc = env->GetIntArrayElements(laneCounts, nullptr);
    auto* sb = env->GetDoubleArrayElements(songBeats, nullptr);
    auto* vl = env->GetFloatArrayElements(values, nullptr);

    auto autoSet = std::make_shared<VocalAutomationSet>();
    jsize cursor = 0;
    for (jsize l = 0; l < numLanes; ++l) {
        const jsize cnt = std::max<jsize>(0, lc[l]);
        auto& dst = autoSet->lanes[static_cast<size_t>(l)];
        dst.reserve(static_cast<size_t>(cnt));
        for (jsize i = 0; i < cnt && cursor < totalPts; ++i, ++cursor) {
            dst.push_back(VocalEnvPoint{sb[cursor], std::clamp(vl[cursor], 0.0f, 1.0f)});
        }
        std::sort(dst.begin(), dst.end(), [](const VocalEnvPoint& a, const VocalEnvPoint& b) {
            return a.songBeat < b.songBeat;
        });
    }

    env->ReleaseIntArrayElements(laneCounts, lc, JNI_ABORT);
    env->ReleaseDoubleArrayElements(songBeats, sb, JNI_ABORT);
    env->ReleaseFloatArrayElements(values, vl, JNI_ABORT);

    vocal->setVocalAutomation(std::move(autoSet));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetVocalRenderedPhrase(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jdouble startBeat, jdouble bpm, jint sampleRate, jfloatArray left, jfloatArray right) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    auto* vocal = dynamic_cast<OpenUtauVocalNode*>(dev.get());
    if (!vocal) return;

    if (!left || !right) {
        vocal->setRenderedPhrases(nullptr, false);
        return;
    }
    const jsize n = std::min(env->GetArrayLength(left), env->GetArrayLength(right));
    if (n <= 0) {
        vocal->setRenderedPhrases(nullptr, false);
        return;
    }
    auto list = std::make_shared<std::vector<VocalRenderedPhrase>>();
    VocalRenderedPhrase phrase;
    phrase.startBeat = startBeat;
    phrase.bpm = bpm > 10.0 ? bpm : 120.0;
    phrase.sampleRate = static_cast<double>(sampleRate > 8000 ? sampleRate : 48000);
    phrase.endBeat = startBeat + (static_cast<double>(n) / phrase.sampleRate) * (phrase.bpm / 60.0);
    phrase.left.resize(static_cast<size_t>(n));
    phrase.right.resize(static_cast<size_t>(n));
    env->GetFloatArrayRegion(left, 0, n, phrase.left.data());
    env->GetFloatArrayRegion(right, 0, n, phrase.right.data());
    list->push_back(std::move(phrase));
    vocal->setRenderedPhrases(std::move(list), true);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetVocalRenderedSegments(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jboolean externalMode,
    jdoubleArray startBeats, jdoubleArray bpms, jintArray sampleRates,
    jobjectArray leftArrays, jobjectArray rightArrays) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    auto* vocal = dynamic_cast<OpenUtauVocalNode*>(dev.get());
    if (!vocal) return;

    const jsize count = (startBeats && bpms && sampleRates && leftArrays && rightArrays)
        ? std::min({env->GetArrayLength(startBeats), env->GetArrayLength(bpms),
                    env->GetArrayLength(sampleRates), env->GetArrayLength(leftArrays),
                    env->GetArrayLength(rightArrays)})
        : 0;

    if (count <= 0) {
        vocal->setRenderedPhrases(nullptr, externalMode == JNI_TRUE);
        return;
    }

    auto* sb = env->GetDoubleArrayElements(startBeats, nullptr);
    auto* bm = env->GetDoubleArrayElements(bpms, nullptr);
    auto* sr = env->GetIntArrayElements(sampleRates, nullptr);

    auto list = std::make_shared<std::vector<VocalRenderedPhrase>>();
    list->reserve(static_cast<size_t>(count));

    for (jsize i = 0; i < count; ++i) {
        auto* lArr = static_cast<jfloatArray>(env->GetObjectArrayElement(leftArrays, i));
        auto* rArr = static_cast<jfloatArray>(env->GetObjectArrayElement(rightArrays, i));
        if (lArr && rArr) {
            const jsize n = std::min(env->GetArrayLength(lArr), env->GetArrayLength(rArr));
            if (n > 0) {
                VocalRenderedPhrase phrase;
                phrase.startBeat = sb[i];
                phrase.bpm = bm[i] > 10.0 ? bm[i] : 120.0;
                phrase.sampleRate = static_cast<double>(sr[i] > 8000 ? sr[i] : 48000);
                phrase.endBeat = phrase.startBeat +
                    (static_cast<double>(n) / phrase.sampleRate) * (phrase.bpm / 60.0);
                phrase.left.resize(static_cast<size_t>(n));
                env->GetFloatArrayRegion(lArr, 0, n, phrase.left.data());
                // Deduplicate mono vocal buffers in C++ RAM (saves 50% native vocal PCM memory!)
                if (env->IsSameObject(lArr, rArr) == JNI_FALSE) {
                    phrase.right.resize(static_cast<size_t>(n));
                    env->GetFloatArrayRegion(rArr, 0, n, phrase.right.data());
                }
                list->push_back(std::move(phrase));
            }
        }
        if (lArr) env->DeleteLocalRef(lArr);
        if (rArr) env->DeleteLocalRef(rArr);
    }

    env->ReleaseDoubleArrayElements(startBeats, sb, JNI_ABORT);
    env->ReleaseDoubleArrayElements(bpms, bm, JNI_ABORT);
    env->ReleaseIntArrayElements(sampleRates, sr, JNI_ABORT);

    vocal->setRenderedPhrases(std::move(list), externalMode == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetVocalClipGains(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot,
    jdoubleArray startBeats, jdoubleArray endBeats, jfloatArray gains,
    jdoubleArray fadeInBeats, jdoubleArray fadeOutBeats,
    jfloatArray fadeInCurves, jfloatArray fadeOutCurves) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    auto* vocal = dynamic_cast<OpenUtauVocalNode*>(dev.get());
    if (!vocal) return;

    const jsize count = (startBeats && endBeats && gains)
        ? std::min({env->GetArrayLength(startBeats), env->GetArrayLength(endBeats), env->GetArrayLength(gains)})
        : 0;
    auto list = std::make_shared<std::vector<VocalClipGainSpan>>();
    if (count > 0) {
        auto* sb = env->GetDoubleArrayElements(startBeats, nullptr);
        auto* eb = env->GetDoubleArrayElements(endBeats, nullptr);
        auto* gn = env->GetFloatArrayElements(gains, nullptr);
        auto* fi = (fadeInBeats && env->GetArrayLength(fadeInBeats) >= count) ? env->GetDoubleArrayElements(fadeInBeats, nullptr) : nullptr;
        auto* fo = (fadeOutBeats && env->GetArrayLength(fadeOutBeats) >= count) ? env->GetDoubleArrayElements(fadeOutBeats, nullptr) : nullptr;
        auto* fic = (fadeInCurves && env->GetArrayLength(fadeInCurves) >= count) ? env->GetFloatArrayElements(fadeInCurves, nullptr) : nullptr;
        auto* foc = (fadeOutCurves && env->GetArrayLength(fadeOutCurves) >= count) ? env->GetFloatArrayElements(fadeOutCurves, nullptr) : nullptr;
        list->reserve(static_cast<size_t>(count));
        for (jsize i = 0; i < count; ++i) {
            VocalClipGainSpan span;
            span.startBeat = sb[i];
            span.endBeat = eb[i];
            span.gain = std::clamp(gn[i], 0.0f, 3.0f);
            span.fadeInBeats = fi ? std::max(0.0, fi[i]) : 0.0;
            span.fadeOutBeats = fo ? std::max(0.0, fo[i]) : 0.0;
            span.fadeInCurve = fic ? std::clamp(fic[i], -1.0f, 1.0f) : 0.0f;
            span.fadeOutCurve = foc ? std::clamp(foc[i], -1.0f, 1.0f) : 0.0f;
            list->push_back(span);
        }
        env->ReleaseDoubleArrayElements(startBeats, sb, JNI_ABORT);
        env->ReleaseDoubleArrayElements(endBeats, eb, JNI_ABORT);
        env->ReleaseFloatArrayElements(gains, gn, JNI_ABORT);
        if (fi) env->ReleaseDoubleArrayElements(fadeInBeats, fi, JNI_ABORT);
        if (fo) env->ReleaseDoubleArrayElements(fadeOutBeats, fo, JNI_ABORT);
        if (fic) env->ReleaseFloatArrayElements(fadeInCurves, fic, JNI_ABORT);
        if (foc) env->ReleaseFloatArrayElements(fadeOutCurves, foc, JNI_ABORT);
    }
    vocal->setClipGains(std::move(list));
}

/**
 * Replaces the full list of Arrangement Clips on a track atomically (RT-safe snapshot swap).
 * Clips are packed flat across parallel arrays for zero-overhead JNI marshalling:
 *   clipStarts[c], clipLengths[c], clipLoopLengths[c], clipLooping[c], clipNoteCounts[c]
 *   notePitches[n], noteStarts[n], noteDurations[n], noteVelocities[n]
 */
JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetArrangementClips(
    JNIEnv* env, jobject, jlong handle, jint trackIndex,
    jdoubleArray clipStarts, jdoubleArray clipLengths, jdoubleArray clipLoopLengths,
    jbooleanArray clipLooping, jintArray clipNoteCounts,
    jintArray notePitches, jdoubleArray noteStarts, jdoubleArray noteDurations, jfloatArray noteVelocities) {

    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    const jsize numClips = env->GetArrayLength(clipStarts);
    auto* cs = env->GetDoubleArrayElements(clipStarts, nullptr);
    auto* cl = env->GetDoubleArrayElements(clipLengths, nullptr);
    auto* cll = env->GetDoubleArrayElements(clipLoopLengths, nullptr);
    const jsize numLooping = clipLooping ? env->GetArrayLength(clipLooping) : 0;
    auto* cloop = clipLooping ? env->GetBooleanArrayElements(clipLooping, nullptr) : nullptr;
    auto* cnc = env->GetIntArrayElements(clipNoteCounts, nullptr);

    const jsize totalNotes = env->GetArrayLength(notePitches);
    auto* np = env->GetIntArrayElements(notePitches, nullptr);
    auto* ns = env->GetDoubleArrayElements(noteStarts, nullptr);
    auto* nd = env->GetDoubleArrayElements(noteDurations, nullptr);
    auto* nv = env->GetFloatArrayElements(noteVelocities, nullptr);

    auto list = std::make_shared<ArrangementClipList>();
    list->reserve(static_cast<size_t>(numClips));

    jsize noteCursor = 0;
    for (jsize c = 0; c < numClips; ++c) {
        auto clip = std::make_shared<MidiClip>();
        clip->loopLengthBeats = std::max(0.25, cll[c]);
        clip->looping = (cloop && c < numLooping) ? (cloop[c] != JNI_FALSE) : true;

        const jsize nCount = cnc[c];
        clip->notes.reserve(static_cast<size_t>(std::max(0, nCount)));
        for (jsize i = 0; i < nCount && noteCursor < totalNotes; ++i, ++noteCursor) {
            clip->notes.push_back(MidiNote{np[noteCursor], ns[noteCursor], nd[noteCursor], nv[noteCursor], 0});
        }
        clip->sortNotes();
        list->push_back(ArrangementClip{cs[c], std::max(0.25, cl[c]), clip});
    }

    env->ReleaseDoubleArrayElements(clipStarts, cs, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipLengths, cl, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipLoopLengths, cll, JNI_ABORT);
    if (cloop) env->ReleaseBooleanArrayElements(clipLooping, cloop, JNI_ABORT);
    env->ReleaseIntArrayElements(clipNoteCounts, cnc, JNI_ABORT);
    env->ReleaseIntArrayElements(notePitches, np, JNI_ABORT);
    env->ReleaseDoubleArrayElements(noteStarts, ns, JNI_ABORT);
    env->ReleaseDoubleArrayElements(noteDurations, nd, JNI_ABORT);
    env->ReleaseFloatArrayElements(noteVelocities, nv, JNI_ABORT);

    track->arrangement().setClips(list);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativePlay(JNIEnv*, jobject, jlong handle) {
    if (auto h = fromHandle(handle)) h->engine.play();
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeStop(JNIEnv*, jobject, jlong handle) {
    if (auto h = fromHandle(handle)) h->engine.stop();
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeResetTransport(JNIEnv*, jobject, jlong handle) {
    if (auto h = fromHandle(handle)) h->engine.reset();
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSeekBeat(JNIEnv*, jobject, jlong handle, jdouble beat) {
    if (auto h = fromHandle(handle)) h->engine.seekToBeat(beat);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetLoop(JNIEnv*, jobject, jlong handle,
                                                       jboolean enabled, jdouble startBeat, jdouble endBeat) {
    if (auto h = fromHandle(handle)) {
        h->engine.setLoopRange(startBeat, endBeat);
        h->engine.setLoopEnabled(enabled == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetRecordingActive(
    JNIEnv*, jobject, jlong handle, jboolean active) {
    if (auto h = fromHandle(handle)) {
        h->engine.setRecordingActive(active == JNI_TRUE);
    }
}

JNIEXPORT jdouble JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetLiveBeatPosition(
    JNIEnv*, jobject, jlong handle) {
    auto h = fromHandle(handle);
    return h ? static_cast<jdouble>(h->engine.getLiveBeatPosition()) : 0.0;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetMetronome(JNIEnv*, jobject, jlong handle, jboolean enabled) {
    if (auto h = fromHandle(handle)) h->engine.setMetronomeEnabled(enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetMetronomeSound(JNIEnv*, jobject, jlong handle, jint soundType) {
    if (auto h = fromHandle(handle)) h->engine.setMetronomeSoundType(soundType);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetTrackPitchEnvelope(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jdoubleArray songBeats, jfloatArray bipolarBends) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    const jsize count = (songBeats && bipolarBends)
        ? std::min(env->GetArrayLength(songBeats), env->GetArrayLength(bipolarBends))
        : 0;
    auto pts = std::make_shared<std::vector<PitchAutomationPoint>>();
    if (count > 0) {
        jdouble* bs = env->GetDoubleArrayElements(songBeats, nullptr);
        jfloat* vs = env->GetFloatArrayElements(bipolarBends, nullptr);
        pts->reserve(static_cast<size_t>(count));
        for (jsize i = 0; i < count; ++i) {
            const float rawV = vs[i];
            const bool isEnd = rawV < -1.5f; // Sentinel <= -2.0f marks clip end boundary
            const float clamped = isEnd ? 0.0f : std::clamp(rawV, -1.0f, 1.0f);
            pts->push_back(PitchAutomationPoint{bs[i], clamped, isEnd});
        }
        std::stable_sort(pts->begin(), pts->end(), [](const PitchAutomationPoint& a, const PitchAutomationPoint& b) {
            if (a.songBeat != b.songBeat) return a.songBeat < b.songBeat;
            return a.isEndBoundary && !b.isEndBoundary; // End boundary of preceding clip precedes start of touching next clip
        });
        env->ReleaseDoubleArrayElements(songBeats, bs, JNI_ABORT);
        env->ReleaseFloatArrayElements(bipolarBends, vs, JNI_ABORT);
    }
    track->setPitchAutomation(std::move(pts));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetTrackAutomation(
    JNIEnv* env, jobject, jlong handle, jint trackIndex,
    jintArray laneCountsArr, jdoubleArray songBeatsArr, jfloatArray valuesArr) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    auto autoSet = std::make_shared<TrackAutomationSet>();
    if (laneCountsArr && songBeatsArr && valuesArr) {
        const jsize lcLen = env->GetArrayLength(laneCountsArr);
        const jsize totalPts = std::min(env->GetArrayLength(songBeatsArr), env->GetArrayLength(valuesArr));
        jint* laneCounts = env->GetIntArrayElements(laneCountsArr, nullptr);
        jdouble* beats = (totalPts > 0) ? env->GetDoubleArrayElements(songBeatsArr, nullptr) : nullptr;
        jfloat* vals = (totalPts > 0) ? env->GetFloatArrayElements(valuesArr, nullptr) : nullptr;

        jsize cursor = 0;
        const size_t lanesToRead = std::min(static_cast<size_t>(lcLen), TrackAutomationSet::kLaneCount);
        for (size_t lane = 0; lane < lanesToRead; ++lane) {
            const jsize cnt = std::max<jsize>(0, laneCounts[lane]);
            auto& dst = autoSet->lanes[lane];
            dst.reserve(static_cast<size_t>(cnt));
            for (jsize k = 0; k < cnt && cursor < totalPts; ++k, ++cursor) {
                const float rawV = vals[cursor];
                const bool isEnd = rawV < -0.5f; // Sentinel -1.0f marks clip end boundary
                const float clamped = isEnd ? 0.5f : std::clamp(rawV, 0.0f, 1.0f);
                dst.push_back(TrackAutomationPoint{beats[cursor], clamped, isEnd});
            }
            std::stable_sort(dst.begin(), dst.end(), [](const TrackAutomationPoint& a, const TrackAutomationPoint& b) {
                if (a.songBeat != b.songBeat) return a.songBeat < b.songBeat;
                return a.isEndBoundary && !b.isEndBoundary; // End boundary precedes start of touching next clip
            });
        }

        if (beats) env->ReleaseDoubleArrayElements(songBeatsArr, beats, JNI_ABORT);
        if (vals) env->ReleaseFloatArrayElements(valuesArr, vals, JNI_ABORT);
        env->ReleaseIntArrayElements(laneCountsArr, laneCounts, JNI_ABORT);
    }
    track->setTrackAutomation(std::move(autoSet));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetBpm(JNIEnv*, jobject, jlong handle, jdouble bpm) {
    if (auto h = fromHandle(handle)) h->engine.setBpm(bpm);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetMasterVolume(JNIEnv*, jobject, jlong handle, jfloat gain) {
    if (auto h = fromHandle(handle)) h->engine.setMasterVolume(gain);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSendNote(JNIEnv*, jobject, jlong handle,
                                                        jint trackIndex, jint pitch,
                                                        jfloat velocity, jboolean isNoteOn) {
    if (auto h = fromHandle(handle)) {
        const auto ev = isNoteOn
            ? MidiEvent::noteOn(0, 0, static_cast<uint8_t>(pitch & 0x7F), velocity)
            : MidiEvent::noteOff(0, 0, static_cast<uint8_t>(pitch & 0x7F), 0.0f);
        h->engine.sendRealtimeMidi(trackIndex, ev);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSendCc(JNIEnv*, jobject, jlong handle,
                                                      jint trackIndex, jint ccNumber, jfloat normValue) {
    if (auto h = fromHandle(handle)) {
        h->engine.sendRealtimeMidi(
            trackIndex,
            MidiEvent::cc(0, 0, static_cast<uint8_t>(ccNumber & 0x7F), normValue));
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSendPitchBend(JNIEnv*, jobject, jlong handle,
                                                             jint trackIndex, jfloat bipolarValue) {
    if (auto h = fromHandle(handle)) {
        h->engine.sendRealtimeMidi(trackIndex, MidiEvent::pitchBend(0, 0, bipolarValue));
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSendPolyAftertouch(JNIEnv*, jobject, jlong handle,
                                                                  jint trackIndex, jint pitch, jfloat pressure) {
    if (auto h = fromHandle(handle)) {
        h->engine.sendRealtimeMidi(
            trackIndex,
            MidiEvent::polyAftertouch(0, 0, static_cast<uint8_t>(pitch & 0x7F), pressure));
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSendChannelPressure(JNIEnv*, jobject, jlong handle,
                                                                   jint trackIndex, jfloat pressure) {
    if (auto h = fromHandle(handle)) {
        h->engine.sendRealtimeMidi(trackIndex, MidiEvent::channelPressure(0, 0, pressure));
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetTrackMixer(JNIEnv*, jobject, jlong handle,
                                                             jint trackIndex, jfloat volume,
                                                             jfloat pan, jboolean muted, jboolean solo,
                                                             jfloat sendA, jfloat sendB) {
    if (auto h = fromHandle(handle)) {
        if (auto* t = h->engine.getTrack(trackIndex)) {
            t->setVolume(volume);
            t->setPan(pan);
            t->setMuted(muted == JNI_TRUE);
            t->setSolo(solo == JNI_TRUE);
            t->setSendLevel(0, sendA);
            t->setSendLevel(1, sendB);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetDeviceParam(JNIEnv*, jobject, jlong handle,
                                                              jint trackIndex, jint deviceSlot,
                                                              jint paramId, jfloat value) {
    if (auto h = fromHandle(handle)) {
        h->engine.setDeviceParameter(trackIndex, deviceSlot, paramId, value);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetDeviceBypass(JNIEnv*, jobject, jlong handle,
                                                               jint trackIndex, jint deviceSlot,
                                                               jboolean bypassed) {
    if (auto h = fromHandle(handle)) {
        if (auto* t = h->engine.getTrack(trackIndex)) {
            if (auto dev = t->getDevice(deviceSlot)) {
                dev->setBypassed(bypassed == JNI_TRUE);
                h->engine.refreshMixLatency();
            }
        }
    }
}

JNIEXPORT jstring JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetDevicePluginId(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return nullptr;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return nullptr;
    auto dev = track->getDevice(deviceSlot);
    if (!dev) return nullptr;
    const char* pid = dev->getPluginId();
    return pid ? env->NewStringUTF(pid) : nullptr;
}

JNIEXPORT jobjectArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetDeviceParamDescriptors(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return nullptr;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return nullptr;
    auto dev = track->getDevice(deviceSlot);
    if (!dev) return nullptr;
    return packAudioNodeParamDescriptors(env, *dev);
}

JNIEXPORT jlong JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetAapParamFeedbackSeq(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return 0;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return 0;
    auto dev = track->getDevice(deviceSlot);
    auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(dev);
    return aap ? static_cast<jlong>(aap->getParamFeedbackSeq()) : 0;
}

JNIEXPORT jlongArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetAapPresetFeedback(
    JNIEnv* env, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    jlong out[3] = {0, 0, -1};
    auto h = fromHandle(handle);
    if (h) {
        if (auto* track = h->engine.getTrack(trackIndex)) {
            if (auto dev = track->getDevice(deviceSlot)) {
                if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(dev)) {
                    out[0] = static_cast<jlong>(aap->getPresetFeedbackSeq());
                    out[1] = static_cast<jlong>(aap->getPresetsUpdatedSeq());
                    out[2] = static_cast<jlong>(aap->getReportedPresetIndex());
                }
            }
        }
    }
    jlongArray arr = env->NewLongArray(3);
    if (arr) {
        env->SetLongArrayRegion(arr, 0, 3, out);
    }
    return arr;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeClearAapReportedPresetIndex(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(dev)) {
        aap->clearReportedPresetIndex();
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetAapControlMute(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot, jboolean muted) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(dev)) {
        aap->setControlMuted(muted == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSyncAapCachedParam(
    JNIEnv*, jobject, jlong handle, jint trackIndex, jint deviceSlot, jint paramId, jfloat value) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;
    auto dev = track->getDevice(deviceSlot);
    if (auto aap = std::dynamic_pointer_cast<AapRemoteProcessor>(dev)) {
        aap->syncCachedParamFromHost(paramId, value);
    }
}

JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativePollTelemetry(JNIEnv* env, jobject, jlong handle) {
    // Periodically reclaim retired audio-thread shared_ptr snapshots on the control thread
    static std::atomic<uint32_t> pollTicks{0};
    if ((pollTicks.fetch_add(1, std::memory_order_relaxed) & 63u) == 0u) {
        DeferredReclaimer::instance().collect();
    }
    // [0:playing, 1:bpm, 2:beatPos, 3:bar, 4:beatInBar, 5:beatPhase, 6:masterL, 7:masterR, 8:loopOn, 9:metroOn, 10:cpuLoadPct]
    // Followed by stereo L/R peaks for all active tracks: [11 + t*2] = peakL, [11 + t*2 + 1] = peakR
    constexpr int32_t kHeader = 11;
    std::vector<MeterValues> trackMeters;
    EngineTelemetry tel{};
    if (auto h = fromHandle(handle)) {
        tel = h->engine.getTelemetry();
        h->engine.copyTrackMeters(trackMeters);
    }
    const int32_t tc = static_cast<int32_t>(trackMeters.size());
    const int32_t total = kHeader + tc * 2;
    std::vector<float> vals(static_cast<size_t>(total), 0.0f);
    vals[0] = tel.playing ? 1.0f : 0.0f;
    vals[1] = static_cast<float>(tel.bpm);
    vals[2] = static_cast<float>(tel.beatPosition);
    vals[3] = static_cast<float>(tel.bar);
    vals[4] = static_cast<float>(tel.beatInBar);
    vals[5] = tel.beatPhase;
    vals[6] = tel.masterMeter.peakL;
    vals[7] = tel.masterMeter.peakR;
    vals[8] = tel.loopEnabled ? 1.0f : 0.0f;
    vals[9] = tel.metronomeEnabled ? 1.0f : 0.0f;
    vals[10] = tel.cpuLoadApprox;

    for (int32_t t = 0; t < tc; ++t) {
        vals[static_cast<size_t>(kHeader + t * 2)]     = trackMeters[static_cast<size_t>(t)].peakL;
        vals[static_cast<size_t>(kHeader + t * 2 + 1)] = trackMeters[static_cast<size_t>(t)].peakR;
    }
    jfloatArray arr = env->NewFloatArray(total);
    if (arr) {
        env->SetFloatArrayRegion(arr, 0, total, vals.data());
    }
    return arr;
}

JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeGetWavetablePreview(JNIEnv* env, jobject,
                                                                   jint tableIndex, jfloat morph) {
    constexpr int32_t kPts = 128;
    float wave[kPts]{};
    WavetableBank::instance().renderPreviewWave(tableIndex, morph, wave, kPts);
    jfloatArray arr = env->NewFloatArray(kPts);
    env->SetFloatArrayRegion(arr, 0, kPts, wave);
    return arr;
}

JNIEXPORT jlong JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolBegin(
    JNIEnv*, jobject, jint sampleRate, jint reserveFrames) {
    const int64_t sid = gNextAudioSessionId.fetch_add(1, std::memory_order_relaxed);
    NativeAudioAsset staging;
    staging.sampleRate = std::clamp<int32_t>(sampleRate, 8000, 192000);
    staging.left = std::make_shared<std::vector<int16_t>>();
    staging.right = std::make_shared<std::vector<int16_t>>();
    if (reserveFrames > 0) {
        const size_t cap = static_cast<size_t>(std::min<int32_t>(reserveFrames, 48000 * 600));
        staging.left->reserve(cap);
        staging.right->reserve(cap);
    }
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    gAudioStaging[sid] = std::move(staging);
    return static_cast<jlong>(sid);
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolAppend(
    JNIEnv* env, jobject, jlong sessionId, jshortArray leftChunk, jshortArray rightChunk, jint count) {
    if (sessionId <= 0 || count <= 0 || !leftChunk || !rightChunk) return;
    const jsize n = std::min<jsize>(count, std::min(env->GetArrayLength(leftChunk), env->GetArrayLength(rightChunk)));
    if (n <= 0) return;
    std::vector<int16_t> tmpL(static_cast<size_t>(n));
    std::vector<int16_t> tmpR(static_cast<size_t>(n));
    env->GetShortArrayRegion(leftChunk, 0, n, tmpL.data());
    env->GetShortArrayRegion(rightChunk, 0, n, tmpR.data());
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    auto it = gAudioStaging.find(static_cast<int64_t>(sessionId));
    if (it != gAudioStaging.end() && it->second.left && it->second.right) {
        it->second.left->insert(it->second.left->end(), tmpL.begin(), tmpL.end());
        it->second.right->insert(it->second.right->end(), tmpR.begin(), tmpR.end());
    }
}

JNIEXPORT jlong JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolFinish(
    JNIEnv* env, jobject, jlong sessionId, jstring path, jint sampleRate) {
    const std::string key = jstringToStd(env, path);
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    auto it = gAudioStaging.find(static_cast<int64_t>(sessionId));
    if (it == gAudioStaging.end()) return 0;
    NativeAudioAsset asset = std::move(it->second);
    gAudioStaging.erase(it);
    if (key.empty() || !asset.left || asset.left->empty()) return 0;
    asset.sampleRate = std::clamp<int32_t>(sampleRate, 8000, 192000);
    asset.left->shrink_to_fit();
    asset.right->shrink_to_fit();
    const jlong frames = static_cast<jlong>(asset.left->size());
    gAudioPool[key] = std::move(asset);
    return frames;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolAbort(
    JNIEnv*, jobject, jlong sessionId) {
    if (sessionId <= 0) return;
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    gAudioStaging.erase(static_cast<int64_t>(sessionId));
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolRename(
    JNIEnv* env, jobject, jstring oldPath, jstring newPath) {
    const std::string oldKey = jstringToStd(env, oldPath);
    const std::string newKey = jstringToStd(env, newPath);
    if (oldKey.empty() || newKey.empty() || oldKey == newKey) return;
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    auto it = gAudioPool.find(oldKey);
    if (it != gAudioPool.end()) {
        NativeAudioAsset asset = std::move(it->second);
        gAudioPool.erase(it);
        gAudioPool[newKey] = std::move(asset);
    }
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolRemove(
    JNIEnv* env, jobject, jstring path) {
    const std::string key = jstringToStd(env, path);
    if (key.empty()) return;
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    gAudioPool.erase(key);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAudioPoolHas(
    JNIEnv* env, jobject, jstring path) {
    const std::string key = jstringToStd(env, path);
    if (key.empty()) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gAudioPoolMutex);
    auto it = gAudioPool.find(key);
    return (it != gAudioPool.end() && it->second.left && !it->second.left->empty()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSetTrackAudioClipsByPath(
    JNIEnv* env, jobject, jlong handle, jint trackIndex,
    jobjectArray clipPaths, jdoubleArray clipStarts, jdoubleArray clipLengths,
    jdoubleArray clipOffsetsSec, jfloatArray clipGains,
    jdoubleArray fadeInBeatsArr, jdoubleArray fadeOutBeatsArr,
    jfloatArray fadeInCurveArr, jfloatArray fadeOutCurveArr,
    jbooleanArray flexEnabledArr, jintArray flexModeArr,
    jdoubleArray flexOrigBpmArr, jfloatArray flexPitchArr,
    jintArray flexMarkerCounts, jdoubleArray flexMarkerSrcSecs, jdoubleArray flexMarkerDstBeats) {
    auto h = fromHandle(handle);
    if (!h) return;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return;

    const jsize numClips = clipPaths ? env->GetArrayLength(clipPaths) : 0;
    auto list = std::make_shared<std::vector<AudioClipData>>();
    if (numClips == 0) {
        track->setAudioClips(list);
        return;
    }

    jdouble* cs = env->GetDoubleArrayElements(clipStarts, nullptr);
    jdouble* cl = env->GetDoubleArrayElements(clipLengths, nullptr);
    jdouble* co = env->GetDoubleArrayElements(clipOffsetsSec, nullptr);
    jfloat* cg = clipGains ? env->GetFloatArrayElements(clipGains, nullptr) : nullptr;
    jdouble* fib = (fadeInBeatsArr && env->GetArrayLength(fadeInBeatsArr) >= numClips) ? env->GetDoubleArrayElements(fadeInBeatsArr, nullptr) : nullptr;
    jdouble* fob = (fadeOutBeatsArr && env->GetArrayLength(fadeOutBeatsArr) >= numClips) ? env->GetDoubleArrayElements(fadeOutBeatsArr, nullptr) : nullptr;
    jfloat* fic = (fadeInCurveArr && env->GetArrayLength(fadeInCurveArr) >= numClips) ? env->GetFloatArrayElements(fadeInCurveArr, nullptr) : nullptr;
    jfloat* foc = (fadeOutCurveArr && env->GetArrayLength(fadeOutCurveArr) >= numClips) ? env->GetFloatArrayElements(fadeOutCurveArr, nullptr) : nullptr;
    jboolean* fe = flexEnabledArr ? env->GetBooleanArrayElements(flexEnabledArr, nullptr) : nullptr;
    jint* fm = flexModeArr ? env->GetIntArrayElements(flexModeArr, nullptr) : nullptr;
    jdouble* fb = flexOrigBpmArr ? env->GetDoubleArrayElements(flexOrigBpmArr, nullptr) : nullptr;
    jfloat* fp = flexPitchArr ? env->GetFloatArrayElements(flexPitchArr, nullptr) : nullptr;
    jint* fmc = flexMarkerCounts ? env->GetIntArrayElements(flexMarkerCounts, nullptr) : nullptr;
    const jsize totalMarkers = flexMarkerSrcSecs ? env->GetArrayLength(flexMarkerSrcSecs) : 0;
    jdouble* fms = (totalMarkers > 0 && flexMarkerSrcSecs) ? env->GetDoubleArrayElements(flexMarkerSrcSecs, nullptr) : nullptr;
    jdouble* fmd = (totalMarkers > 0 && flexMarkerDstBeats) ? env->GetDoubleArrayElements(flexMarkerDstBeats, nullptr) : nullptr;

    list->reserve(static_cast<size_t>(numClips));
    jsize mkCursor = 0;
    {
        std::lock_guard<std::mutex> lock(gAudioPoolMutex);
        for (jsize i = 0; i < numClips; ++i) {
            const jsize mCount = fmc ? std::max<jsize>(0, fmc[i]) : 0;
            auto jPath = static_cast<jstring>(env->GetObjectArrayElement(clipPaths, i));
            const std::string key = jstringToStd(env, jPath);
            if (jPath) env->DeleteLocalRef(jPath);
            auto it = gAudioPool.find(key);
            if (it != gAudioPool.end() && it->second.left && it->second.right && !it->second.left->empty()) {
                AudioClipData item;
                item.startBeat = cs[i];
                item.lengthBeats = std::max(0.125, cl[i]);
                item.sourceOffsetSec = std::max(0.0, co[i]);
                item.sampleRate = static_cast<double>(it->second.sampleRate);
                item.gain = cg ? std::clamp(cg[i], 0.0f, 4.0f) : 1.0f;
                item.fadeInBeats = fib ? std::clamp(fib[i], 0.0, item.lengthBeats) : 0.0;
                item.fadeOutBeats = fob ? std::clamp(fob[i], 0.0, item.lengthBeats) : 0.0;
                item.fadeInCurve = fic ? std::clamp(fic[i], -1.0f, 1.0f) : 0.0f;
                item.fadeOutCurve = foc ? std::clamp(foc[i], -1.0f, 1.0f) : 0.0f;
                item.flexEnabled = fe ? (fe[i] == JNI_TRUE) : false;
                item.flexMode = fm ? std::clamp<int32_t>(fm[i], 0, 3) : 0;
                item.flexOriginalBpm = fb ? std::clamp(fb[i], 40.0, 240.0) : 120.0;
                item.flexPitchSemitones = fp ? std::clamp(fp[i], -12.0f, 12.0f) : 0.0f;
                if (mCount > 0 && fms && fmd) {
                    item.flexMarkers.reserve(static_cast<size_t>(mCount));
                    for (jsize m = 0; m < mCount && (mkCursor + m) < totalMarkers; ++m) {
                        item.flexMarkers.push_back(FlexMarkerData{fms[mkCursor + m], fmd[mkCursor + m]});
                    }
                }
                item.left = it->second.left;
                item.right = it->second.right;
                list->push_back(std::move(item));
            }
            mkCursor += mCount;
        }
    }

    env->ReleaseDoubleArrayElements(clipStarts, cs, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipLengths, cl, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipOffsetsSec, co, JNI_ABORT);
    if (cg) env->ReleaseFloatArrayElements(clipGains, cg, JNI_ABORT);
    if (fib) env->ReleaseDoubleArrayElements(fadeInBeatsArr, fib, JNI_ABORT);
    if (fob) env->ReleaseDoubleArrayElements(fadeOutBeatsArr, fob, JNI_ABORT);
    if (fic) env->ReleaseFloatArrayElements(fadeInCurveArr, fic, JNI_ABORT);
    if (foc) env->ReleaseFloatArrayElements(fadeOutCurveArr, foc, JNI_ABORT);
    if (fe) env->ReleaseBooleanArrayElements(flexEnabledArr, fe, JNI_ABORT);
    if (fm) env->ReleaseIntArrayElements(flexModeArr, fm, JNI_ABORT);
    if (fb) env->ReleaseDoubleArrayElements(flexOrigBpmArr, fb, JNI_ABORT);
    if (fp) env->ReleaseFloatArrayElements(flexPitchArr, fp, JNI_ABORT);
    if (fmc) env->ReleaseIntArrayElements(flexMarkerCounts, fmc, JNI_ABORT);
    if (fms) env->ReleaseDoubleArrayElements(flexMarkerSrcSecs, fms, JNI_ABORT);
    if (fmd) env->ReleaseDoubleArrayElements(flexMarkerDstBeats, fmd, JNI_ABORT);

    track->setAudioClips(list);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeUpdateAudioClipMeta(
    JNIEnv* env, jobject, jlong handle, jint trackIndex,
    jdoubleArray clipStarts, jdoubleArray clipLengths,
    jdoubleArray clipOffsetsSec, jfloatArray clipGains,
    jdoubleArray fadeInBeatsArr, jdoubleArray fadeOutBeatsArr,
    jfloatArray fadeInCurveArr, jfloatArray fadeOutCurveArr,
    jbooleanArray flexEnabledArr, jintArray flexModeArr,
    jdoubleArray flexOrigBpmArr, jfloatArray flexPitchArr,
    jintArray flexMarkerCounts, jdoubleArray flexMarkerSrcSecs, jdoubleArray flexMarkerDstBeats) {
    auto h = fromHandle(handle);
    if (!h) return JNI_FALSE;
    auto* track = h->engine.getTrack(trackIndex);
    if (!track) return JNI_FALSE;

    auto existing = track->getAudioClips();
    const jsize numClips = clipStarts ? env->GetArrayLength(clipStarts) : 0;
    if (!existing || static_cast<jsize>(existing->size()) != numClips) {
        return JNI_FALSE;
    }

    jdouble* cs = env->GetDoubleArrayElements(clipStarts, nullptr);
    jdouble* cl = env->GetDoubleArrayElements(clipLengths, nullptr);
    jdouble* co = env->GetDoubleArrayElements(clipOffsetsSec, nullptr);
    jfloat* cg = env->GetFloatArrayElements(clipGains, nullptr);
    jdouble* fib = (fadeInBeatsArr && env->GetArrayLength(fadeInBeatsArr) >= numClips) ? env->GetDoubleArrayElements(fadeInBeatsArr, nullptr) : nullptr;
    jdouble* fob = (fadeOutBeatsArr && env->GetArrayLength(fadeOutBeatsArr) >= numClips) ? env->GetDoubleArrayElements(fadeOutBeatsArr, nullptr) : nullptr;
    jfloat* fic = (fadeInCurveArr && env->GetArrayLength(fadeInCurveArr) >= numClips) ? env->GetFloatArrayElements(fadeInCurveArr, nullptr) : nullptr;
    jfloat* foc = (fadeOutCurveArr && env->GetArrayLength(fadeOutCurveArr) >= numClips) ? env->GetFloatArrayElements(fadeOutCurveArr, nullptr) : nullptr;
    jboolean* fe = flexEnabledArr ? env->GetBooleanArrayElements(flexEnabledArr, nullptr) : nullptr;
    jint* fm = flexModeArr ? env->GetIntArrayElements(flexModeArr, nullptr) : nullptr;
    jdouble* fb = flexOrigBpmArr ? env->GetDoubleArrayElements(flexOrigBpmArr, nullptr) : nullptr;
    jfloat* fp = flexPitchArr ? env->GetFloatArrayElements(flexPitchArr, nullptr) : nullptr;
    jint* fmc = flexMarkerCounts ? env->GetIntArrayElements(flexMarkerCounts, nullptr) : nullptr;
    const jsize totalMarkers = flexMarkerSrcSecs ? env->GetArrayLength(flexMarkerSrcSecs) : 0;
    jdouble* fms = (totalMarkers > 0 && flexMarkerSrcSecs) ? env->GetDoubleArrayElements(flexMarkerSrcSecs, nullptr) : nullptr;
    jdouble* fmd = (totalMarkers > 0 && flexMarkerDstBeats) ? env->GetDoubleArrayElements(flexMarkerDstBeats, nullptr) : nullptr;

    auto updated = std::make_shared<std::vector<AudioClipData>>();
    updated->reserve(static_cast<size_t>(numClips));
    jsize mkCursor = 0;
    for (jsize i = 0; i < numClips; ++i) {
        const jsize mCount = fmc ? std::max<jsize>(0, fmc[i]) : 0;
        AudioClipData copy = (*existing)[static_cast<size_t>(i)]; // Shares left/right PCM shared_ptr (zero copy!)
        copy.startBeat = cs[i];
        copy.lengthBeats = std::max(0.125, cl[i]);
        copy.sourceOffsetSec = std::max(0.0, co[i]);
        copy.gain = std::clamp(cg[i], 0.0f, 4.0f);
        copy.fadeInBeats = fib ? std::clamp(fib[i], 0.0, copy.lengthBeats) : 0.0;
        copy.fadeOutBeats = fob ? std::clamp(fob[i], 0.0, copy.lengthBeats) : 0.0;
        copy.fadeInCurve = fic ? std::clamp(fic[i], -1.0f, 1.0f) : 0.0f;
        copy.fadeOutCurve = foc ? std::clamp(foc[i], -1.0f, 1.0f) : 0.0f;
        copy.flexEnabled = fe ? (fe[i] == JNI_TRUE) : false;
        copy.flexMode = fm ? std::clamp<int32_t>(fm[i], 0, 3) : 0;
        copy.flexOriginalBpm = fb ? std::clamp(fb[i], 40.0, 240.0) : 120.0;
        copy.flexPitchSemitones = fp ? std::clamp(fp[i], -12.0f, 12.0f) : 0.0f;
        copy.flexMarkers.clear();
        if (mCount > 0 && fms && fmd) {
            copy.flexMarkers.reserve(static_cast<size_t>(mCount));
            for (jsize m = 0; m < mCount && (mkCursor + m) < totalMarkers; ++m) {
                copy.flexMarkers.push_back(FlexMarkerData{fms[mkCursor + m], fmd[mkCursor + m]});
            }
        }
        mkCursor += mCount;
        updated->push_back(std::move(copy));
    }

    env->ReleaseDoubleArrayElements(clipStarts, cs, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipLengths, cl, JNI_ABORT);
    env->ReleaseDoubleArrayElements(clipOffsetsSec, co, JNI_ABORT);
    env->ReleaseFloatArrayElements(clipGains, cg, JNI_ABORT);
    if (fib) env->ReleaseDoubleArrayElements(fadeInBeatsArr, fib, JNI_ABORT);
    if (fob) env->ReleaseDoubleArrayElements(fadeOutBeatsArr, fob, JNI_ABORT);
    if (fic) env->ReleaseFloatArrayElements(fadeInCurveArr, fic, JNI_ABORT);
    if (foc) env->ReleaseFloatArrayElements(fadeOutCurveArr, foc, JNI_ABORT);
    if (fe) env->ReleaseBooleanArrayElements(flexEnabledArr, fe, JNI_ABORT);
    if (fm) env->ReleaseIntArrayElements(flexModeArr, fm, JNI_ABORT);
    if (fb) env->ReleaseDoubleArrayElements(flexOrigBpmArr, fb, JNI_ABORT);
    if (fp) env->ReleaseFloatArrayElements(flexPitchArr, fp, JNI_ABORT);
    if (fmc) env->ReleaseIntArrayElements(flexMarkerCounts, fmc, JNI_ABORT);
    if (fms) env->ReleaseDoubleArrayElements(flexMarkerSrcSecs, fms, JNI_ABORT);
    if (fmd) env->ReleaseDoubleArrayElements(flexMarkerDstBeats, fmd, JNI_ABORT);

    track->setAudioClips(updated);
    return JNI_TRUE;
}

/**
 * Multi-band (low <300Hz, mid 300-2500Hz, high >2500Hz) positive log-energy spectral flux
 * onset-strength + local moving-mean subtraction + comb-filter tempogram (60..180 BPM)
 * with harmonic reinforcement (1x + 0.5x + 0.25x) and gentle prior centered near 118 BPM.
 */
JNIEXPORT jdouble JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeEstimateAudioBpm(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec) {
    const std::string key = jstringToStd(env, path);
    std::shared_ptr<std::vector<int16_t>> left;
    std::shared_ptr<std::vector<int16_t>> right;
    int32_t sr = 48000;
    {
        std::lock_guard<std::mutex> lock(gAudioPoolMutex);
        auto it = gAudioPool.find(key);
        if (it == gAudioPool.end() || !it->second.left || it->second.left->empty()) return 120.0;
        left = it->second.left;
        right = it->second.right;
        sr = std::max<int32_t>(8000, it->second.sampleRate);
    }

    const size_t total = std::min(left->size(), right->size());
    const size_t startFrame = static_cast<size_t>(std::max(0.0, offsetSec) * sr);
    if (startFrame >= total) return 120.0;
    const double analyzeSec = std::clamp(durationSec > 0.5 ? durationSec : 35.0, 2.0, 60.0);
    const size_t endFrame = std::min(total, startFrame + static_cast<size_t>(analyzeSec * sr));

    // Build ~100 Hz (~10ms hop) 3-band positive log-energy spectral flux onset envelope
    const size_t hop = static_cast<size_t>(std::max(64, sr / 100));
    const size_t numHops = (endFrame > startFrame) ? ((endFrame - startFrame) / hop) : 0;
    if (numHops < 80) return 120.0;

    constexpr double kPi = 3.14159265358979323846;
    struct BiquadState {
        double b0{1.0}, b1{0.0}, b2{0.0}, a1{0.0}, a2{0.0};
        double z1{0.0}, z2{0.0};
        inline double step(double x) noexcept {
            const double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    };
    auto makeLpf = [&](double cutoffHz) -> BiquadState {
        const double fc = std::clamp(cutoffHz, 20.0, static_cast<double>(sr) * 0.45);
        const double w0 = 2.0 * kPi * (fc / static_cast<double>(sr));
        const double c = std::cos(w0);
        const double a = std::sin(w0) / (2.0 * 0.70710678);
        const double a0 = 1.0 + a;
        return BiquadState{((1.0 - c) * 0.5) / a0, (1.0 - c) / a0, ((1.0 - c) * 0.5) / a0,
                           (-2.0 * c) / a0, (1.0 - a) / a0, 0.0, 0.0};
    };
    auto makeHpf = [&](double cutoffHz) -> BiquadState {
        const double fc = std::clamp(cutoffHz, 20.0, static_cast<double>(sr) * 0.45);
        const double w0 = 2.0 * kPi * (fc / static_cast<double>(sr));
        const double c = std::cos(w0);
        const double a = std::sin(w0) / (2.0 * 0.70710678);
        const double a0 = 1.0 + a;
        return BiquadState{((1.0 + c) * 0.5) / a0, (-(1.0 + c)) / a0, ((1.0 + c) * 0.5) / a0,
                           (-2.0 * c) / a0, (1.0 - a) / a0, 0.0, 0.0};
    };

    BiquadState lowLpf = makeLpf(300.0);
    BiquadState midHpf = makeHpf(300.0);
    BiquadState midLpf = makeLpf(2500.0);
    BiquadState highHpf = makeHpf(2500.0);

    std::vector<float> rawFlux(numHops, 0.0f);
    double prevLogL = 0.0, prevLogM = 0.0, prevLogH = 0.0;
    const int16_t* pL = left->data();
    const int16_t* pR = right->data();
    constexpr double kLogGain = 60.0;

    for (size_t h = 0; h < numHops; ++h) {
        const size_t s0 = startFrame + h * hop;
        const size_t s1 = std::min(endFrame, s0 + hop);
        double eL = 0.0, eM = 0.0, eH = 0.0;
        for (size_t s = s0; s < s1; ++s) {
            const double m = 0.5 * (static_cast<double>(pL[s]) + static_cast<double>(pR[s])) * (1.0 / 32768.0);
            const double xl = lowLpf.step(m);
            const double xm = midLpf.step(midHpf.step(m));
            const double xh = highHpf.step(m);
            eL += xl * xl;
            eM += xm * xm;
            eH += xh * xh;
        }
        const double invN = 1.0 / static_cast<double>(std::max<size_t>(1, s1 - s0));
        const double logL = std::log1p(kLogGain * std::sqrt(eL * invN));
        const double logM = std::log1p(kLogGain * std::sqrt(eM * invN));
        const double logH = std::log1p(kLogGain * std::sqrt(eH * invN));
        if (h > 0) {
            const double dL = std::max(0.0, logL - prevLogL);
            const double dM = std::max(0.0, logM - prevLogM);
            const double dH = std::max(0.0, logH - prevLogH);
            rawFlux[h] = static_cast<float>(1.20 * dL + 1.00 * dM + 0.75 * dH);
        }
        prevLogL = logL;
        prevLogM = logM;
        prevLogH = logH;
    }

    // Subtract local moving mean (~310ms window) and half-wave rectify to isolate sharp rhythmic onsets
    std::vector<float> odf(numHops, 0.0f);
    std::vector<double> prefix(numHops + 1, 0.0);
    for (size_t h = 0; h < numHops; ++h) {
        prefix[h + 1] = prefix[h] + static_cast<double>(rawFlux[h]);
    }
    const size_t meanHalfWin = 15; // +/- 150ms
    double odfEnergy = 0.0;
    for (size_t h = 0; h < numHops; ++h) {
        const size_t lo = (h > meanHalfWin) ? (h - meanHalfWin) : 0;
        const size_t hi = std::min(numHops - 1, h + meanHalfWin);
        const double localMean = (prefix[hi + 1] - prefix[lo]) / static_cast<double>(hi - lo + 1);
        const float v = static_cast<float>(std::max(0.0, static_cast<double>(rawFlux[h]) - localMean));
        odf[h] = v;
        odfEnergy += static_cast<double>(v) * static_cast<double>(v);
    }
    if (odfEnergy <= 1e-10) return 120.0;

    // Precompute normalized onset autocorrelation up to 4x beat lag of 60 BPM
    const double envRate = static_cast<double>(sr) / static_cast<double>(hop);
    const size_t minLag = std::max<size_t>(4, static_cast<size_t>(std::floor(envRate * 60.0 / 185.0)));
    const size_t maxLag = std::min<size_t>(
        numHops - 10,
        static_cast<size_t>(std::ceil(4.0 * envRate * 60.0 / 58.0)) + 2);
    std::vector<double> acf(maxLag + 1, 0.0);
    for (size_t lag = minLag; lag <= maxLag; ++lag) {
        const size_t limit = numHops - lag;
        if (limit < 16) break;
        double sum = 0.0;
        for (size_t i = 0; i < limit; ++i) {
            sum += static_cast<double>(odf[i]) * static_cast<double>(odf[i + lag]);
        }
        acf[lag] = sum / static_cast<double>(limit);
    }

    auto sampleAcf = [&](double lagD) -> double {
        if (lagD < static_cast<double>(minLag) || lagD >= static_cast<double>(maxLag)) return 0.0;
        const size_t i0 = static_cast<size_t>(lagD);
        const size_t i1 = std::min(maxLag, i0 + 1);
        const double frac = lagD - static_cast<double>(i0);
        return acf[i0] * (1.0 - frac) + acf[i1] * frac;
    };

    // Comb-filter tempogram scoring across 60..180 BPM with harmonic reinforcement (1x + 0.5x + 0.25x)
    // and gentle log-tempo prior centered near 118 BPM.
    double bestBpm = 120.0;
    double bestScore = -1.0;
    for (int bpm = 60; bpm <= 180; ++bpm) {
        const double lag1 = envRate * 60.0 / static_cast<double>(bpm); // 1x beat
        if (lag1 >= static_cast<double>(maxLag)) continue;
        double comb = 1.0 * sampleAcf(lag1);
        double wSum = 1.0;
        if (2.0 * lag1 < static_cast<double>(maxLag)) {
            comb += 0.50 * sampleAcf(2.0 * lag1); // 0.5x tempo (2-beat)
            wSum += 0.50;
        }
        if (4.0 * lag1 < static_cast<double>(maxLag)) {
            comb += 0.25 * sampleAcf(4.0 * lag1); // 0.25x tempo (4-beat bar)
            wSum += 0.25;
        }
        const double normComb = comb / wSum;
        const double logDist = std::log2(static_cast<double>(bpm) / 118.0);
        const double prior = 0.84 + 0.16 * std::exp(-0.5 * (logDist / 0.45) * (logDist / 0.45));
        const double score = normComb * prior;
        if (score > bestScore) {
            bestScore = score;
            bestBpm = static_cast<double>(bpm);
        }
    }
    return bestBpm;
}

} // extern "C"

namespace {

struct AnalyzedVocalNote {
    int pitch{60};
    double startBeat{0.0};
    double durationBeats{0.25};
    double velocity{0.8};
};

struct AnalyzedEnvPoint {
    double beat{0.0};
    double value{0.5};
};

struct VocalAnalysisCoreResult {
    std::vector<AnalyzedVocalNote> notes;
    std::vector<AnalyzedEnvPoint> pitchBend;
    std::vector<AnalyzedEnvPoint> dynamics;
    std::vector<AnalyzedEnvPoint> breath;
    std::vector<AnalyzedEnvPoint> tension;
    std::vector<AnalyzedEnvPoint> vibrato;
};

static std::vector<AnalyzedEnvPoint> compactEnvelopeSeries(
    const std::vector<AnalyzedEnvPoint>& raw,
    double tolerance,
    double maxGapBeats) {
    if (raw.size() <= 2) return raw;
    std::vector<AnalyzedEnvPoint> out;
    out.reserve(raw.size() / 2 + 4);
    out.push_back(raw.front());
    size_t anchor = 0;
    for (size_t i = 1; i + 1 < raw.size(); ++i) {
        const auto& a = raw[anchor];
        const auto& c = raw[i + 1];
        const auto& b = raw[i];
        const double span = std::max(1e-6, c.beat - a.beat);
        const double t = (b.beat - a.beat) / span;
        const double interp = a.value + (c.value - a.value) * t;
        if (std::fabs(b.value - interp) >= tolerance || (b.beat - a.beat) >= maxGapBeats) {
            out.push_back(b);
            anchor = i;
        }
    }
    out.push_back(raw.back());
    return out;
}

struct ExtractedVocalBands {
    double effSr{24000.0};
    std::vector<float> rawMono;
    std::vector<float> bpMono;
    std::vector<float> hfMono;
    std::vector<float> formantMono;
    std::vector<float> lowMono;
};

static ExtractedVocalBands extractVocalBands(
    const std::string& key,
    double offsetSec,
    double durationSec) {
    ExtractedVocalBands out;
    std::shared_ptr<std::vector<int16_t>> left;
    std::shared_ptr<std::vector<int16_t>> right;
    int32_t sr = 48000;
    {
        std::lock_guard<std::mutex> lock(gAudioPoolMutex);
        auto it = gAudioPool.find(key);
        if (it == gAudioPool.end() || !it->second.left || it->second.left->empty()) {
            return out;
        }
        left = it->second.left;
        right = it->second.right;
        sr = std::max<int32_t>(8000, it->second.sampleRate);
    }

    const size_t total = std::min(left->size(), right->size());
    const size_t startFrame = static_cast<size_t>(std::max(0.0, offsetSec) * sr);
    if (startFrame + 512 >= total) return out;
    const double maxAnalyzeSec = std::clamp(durationSec > 0.1 ? durationSec : 120.0, 0.25, 240.0);
    const size_t endFrame = std::min(total, startFrame + static_cast<size_t>(maxAnalyzeSec * sr));

    // Downsample cleanly with box-average anti-aliasing to ~24 kHz for fast, crisp vocal analysis
    const int32_t decim = (sr >= 40000) ? 2 : 1;
    const double effSr = static_cast<double>(sr) / static_cast<double>(decim);
    const size_t monoLen = (endFrame - startFrame) / static_cast<size_t>(decim);
    if (monoLen < 256) return out;

    out.effSr = effSr;
    out.rawMono.resize(monoLen);
    const int16_t* pL = left->data();
    const int16_t* pR = right->data();
    for (size_t i = 0; i < monoLen; ++i) {
        double acc = 0.0;
        const size_t base = startFrame + i * static_cast<size_t>(decim);
        for (int32_t d = 0; d < decim && (base + static_cast<size_t>(d)) < endFrame; ++d) {
            const size_t idx = base + static_cast<size_t>(d);
            acc += 0.5 * (static_cast<double>(pL[idx]) + static_cast<double>(pR[idx])) * (1.0 / 32768.0);
        }
        out.rawMono[i] = static_cast<float>(acc / static_cast<double>(decim));
    }

    constexpr double kPi = 3.14159265358979323846;
    auto runBiquad = [&](std::vector<float>& buf, double b0, double b1, double b2, double a1, double a2) {
        double z1 = 0.0, z2 = 0.0;
        for (size_t i = 0; i < buf.size(); ++i) {
            const double x = static_cast<double>(buf[i]);
            const double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            buf[i] = static_cast<float>(y);
        }
    };
    auto applyHpf = [&](std::vector<float>& buf, double cutoffHz) {
        const double fc = std::clamp(cutoffHz, 20.0, effSr * 0.45);
        const double w0 = 2.0 * kPi * (fc / effSr);
        const double c = std::cos(w0);
        const double a = std::sin(w0) / (2.0 * 0.70710678);
        const double a0 = 1.0 + a;
        runBiquad(buf, ((1.0 + c) * 0.5) / a0, (-(1.0 + c)) / a0, ((1.0 + c) * 0.5) / a0,
                  (-2.0 * c) / a0, (1.0 - a) / a0);
    };
    auto applyLpf = [&](std::vector<float>& buf, double cutoffHz) {
        const double fc = std::clamp(cutoffHz, 20.0, effSr * 0.45);
        const double w0 = 2.0 * kPi * (fc / effSr);
        const double c = std::cos(w0);
        const double a = std::sin(w0) / (2.0 * 0.70710678);
        const double a0 = 1.0 + a;
        runBiquad(buf, ((1.0 - c) * 0.5) / a0, (1.0 - c) / a0, ((1.0 - c) * 0.5) / a0,
                  (-2.0 * c) / a0, (1.0 - a) / a0);
    };

    // Fundamental band (80 Hz .. 1150 Hz)
    out.bpMono = out.rawMono;
    applyHpf(out.bpMono, 80.0);
    applyLpf(out.bpMono, 1150.0);

    // Multi-band vocal spectral decomposition (always computed so Pass 7 onset segmentation
    // and Pass 5b timbre shift detection always have consonant & formant cues)
    out.hfMono = out.rawMono;      // 3.0k .. 9.0kHz (consonants / breathiness)
    applyHpf(out.hfMono, 3000.0);
    if (effSr > 19000.0) applyLpf(out.hfMono, 9000.0);

    out.formantMono = out.rawMono; // 900 .. 3200Hz (vocal formants / syllable energy / tension)
    applyHpf(out.formantMono, 900.0);
    applyLpf(out.formantMono, 3200.0);

    out.lowMono = out.rawMono;     // 100 .. 750Hz (fundamental / low-band reference)
    applyHpf(out.lowMono, 100.0);
    applyLpf(out.lowMono, 750.0);

    return out;
}

struct VocalFrameFeatures {
    size_t numFrames{0};
    double frameDurSec{0.01};
    std::vector<float> frameRawRms;
    std::vector<float> frameBpRms;
    std::vector<float> frameZcr;
    std::vector<float> frameHfRms;
    std::vector<float> frameFormantRms;
    std::vector<float> frameLowRms;
    float p95{1e-4f};
    float rmsGate{0.008f};
    float p95Raw{1e-4f};
};

static void finalizeVocalFeaturePercentiles(VocalFrameFeatures& feat) {
    if (feat.numFrames == 0) return;
    std::vector<float> sortedRms = feat.frameBpRms;
    std::sort(sortedRms.begin(), sortedRms.end());
    const float p20 = sortedRms[std::min(sortedRms.size() - 1, (sortedRms.size() * 20) / 100)];
    feat.p95 = std::max(1e-4f, sortedRms[std::min(sortedRms.size() - 1, (sortedRms.size() * 95) / 100)]);
    feat.rmsGate = std::max(0.008f, std::min(feat.p95 * 0.17f, p20 * 2.5f + feat.p95 * 0.07f));

    std::vector<float> sortedRaw = feat.frameRawRms;
    std::sort(sortedRaw.begin(), sortedRaw.end());
    feat.p95Raw = std::max(1e-4f, sortedRaw[std::min(sortedRaw.size() - 1, (sortedRaw.size() * 95) / 100)]);
}

/**
 * Shared Pass 4..9 vocal segmentation, octave outlier repair, legato-continuous quantization,
 * and 5-lane expression extraction used identically by both built-in YIN and external ONNX F0 (SwiftF0).
 */
static VocalAnalysisCoreResult runVocalPasses4To9(
    const VocalFrameFeatures& feat,
    std::vector<double>& rawF0Track,
    std::vector<float>& frameCmnd,
    double safeBpm,
    bool extractExpression) {
    VocalAnalysisCoreResult result;
    const size_t numFrames = feat.numFrames;
    if (numFrames < 4 || rawF0Track.size() != numFrames || frameCmnd.size() != numFrames) {
        return result;
    }

    const double frameDurSec = std::max(1e-4, feat.frameDurSec);
    const auto& frameRawRms = feat.frameRawRms;
    const auto& frameBpRms = feat.frameBpRms;
    const auto& frameHfRms = feat.frameHfRms;
    const auto& frameFormantRms = feat.frameFormantRms;
    const auto& frameLowRms = feat.frameLowRms;
    const float p95 = feat.p95;
    const float rmsGate = feat.rmsGate;
    const float p95Raw = feat.p95Raw;

    auto medianOf = [](std::vector<double> v) -> double {
        if (v.empty()) return -1.0;
        std::sort(v.begin(), v.end());
        return v[v.size() / 2];
    };
    auto medianOfFloat = [](std::vector<float> v) -> float {
        if (v.empty()) return 1.0f;
        std::sort(v.begin(), v.end());
        return v[v.size() / 2];
    };

    // Pass 4: Bridge tiny unvoiced dips (<= 65ms) when surrounding pitches are within 1.8 semitones
    const size_t maxBridgeFrames = std::max<size_t>(2, static_cast<size_t>(std::lround(0.065 / frameDurSec)));
    for (size_t f = 1; f + 2 < numFrames; ++f) {
        if (rawF0Track[f] < 0.0 && rawF0Track[f - 1] > 0.0) {
            size_t gapEnd = f;
            while (gapEnd < numFrames && (gapEnd - f) <= maxBridgeFrames && rawF0Track[gapEnd] < 0.0) ++gapEnd;
            if (gapEnd < numFrames && rawF0Track[gapEnd] > 0.0 &&
                std::fabs(rawF0Track[gapEnd] - rawF0Track[f - 1]) <= 1.8) {
                const float cLeft = frameCmnd[f - 1];
                const float cRight = frameCmnd[gapEnd];
                for (size_t g = f; g < gapEnd; ++g) {
                    const double t = static_cast<double>(g - f + 1) / static_cast<double>(gapEnd - f + 1);
                    rawF0Track[g] = rawF0Track[f - 1] + t * (rawF0Track[gapEnd] - rawF0Track[f - 1]);
                    frameCmnd[g] = std::min(0.24f, static_cast<float>(cLeft + t * (cRight - cLeft)));
                }
            }
        }
    }

    // Pass 5: 5-frame median filter on raw MIDI pitch curve (kills micro-spikes while keeping ornaments)
    std::vector<double> pitchTrack = rawF0Track;
    {
        std::vector<double> win;
        win.reserve(5);
        for (size_t f = 0; f < numFrames; ++f) {
            if (rawF0Track[f] < 0.0) continue;
            win.clear();
            const size_t lo = (f >= 2) ? (f - 2) : 0;
            const size_t hi = std::min(numFrames - 1, f + 2);
            for (size_t k = lo; k <= hi; ++k) {
                if (rawF0Track[k] > 0.0) win.push_back(rawF0Track[k]);
            }
            if (win.size() >= 3) {
                std::sort(win.begin(), win.end());
                pitchTrack[f] = win[win.size() / 2];
            }
        }
    }

    // Pass 5b: Phrase-Level Octave Outlier Correction (fixes chest/falsetto/breathy register +/-12 st flips)
    {
        std::vector<std::pair<double, double>> weightedClean;
        std::vector<std::pair<double, double>> weightedAll;
        weightedClean.reserve(numFrames);
        weightedAll.reserve(numFrames);
        for (size_t f = 0; f < numFrames; ++f) {
            if (pitchTrack[f] <= 0.0) continue;
            const double w = std::max(1e-4, static_cast<double>(frameBpRms[f]) * std::max(0.1, 1.0 - static_cast<double>(frameCmnd[f])));
            weightedAll.emplace_back(pitchTrack[f], w);
            if (frameCmnd[f] < 0.20f) {
                weightedClean.emplace_back(pitchTrack[f], w);
            }
        }
        auto& refPool = (weightedClean.size() >= 10) ? weightedClean : weightedAll;
        if (refPool.size() >= 8) {
            std::sort(refPool.begin(), refPool.end(),
                      [](const auto& a, const auto& b) { return a.first < b.first; });
            double totalW = 0.0;
            for (const auto& pw : refPool) totalW += pw.second;
            double accW = 0.0;
            double songMedianMidi = refPool[refPool.size() / 2].first;
            for (const auto& pw : refPool) {
                accW += pw.second;
                if (accW >= 0.5 * totalW) {
                    songMedianMidi = pw.first;
                    break;
                }
            }

            // Build voiced segments split by unvoiced gaps >= 200ms OR sudden >= 9.0 st register jumps
            struct VoicedSeg {
                size_t startFrame;
                size_t endFrame;
                double medianMidi;
                float medCmnd;
                double fmtLowRatio;
                size_t voicedCount;
            };
            std::vector<VoicedSeg> segs;
            const size_t phraseGapFrames = std::max<size_t>(4, static_cast<size_t>(std::ceil(0.20 / frameDurSec)));
            const double neighborWindowSec = 0.60;

            size_t f = 0;
            while (f < numFrames) {
                if (pitchTrack[f] <= 0.0) { ++f; continue; }
                const size_t sStart = f;
                size_t lastVoiced = f;
                double lastPitch = pitchTrack[f];
                std::vector<double> pVals;
                std::vector<float> cVals;
                std::vector<double> flVals;
                pVals.reserve(64);
                cVals.reserve(64);
                flVals.reserve(64);

                while (f < numFrames) {
                    if (pitchTrack[f] > 0.0) {
                        const size_t unvoicedGap = f - lastVoiced;
                        if (f > sStart && (unvoicedGap >= phraseGapFrames || std::fabs(pitchTrack[f] - lastPitch) >= 9.0)) {
                            break;
                        }
                        pVals.push_back(pitchTrack[f]);
                        cVals.push_back(frameCmnd[f]);
                        flVals.push_back(static_cast<double>(frameFormantRms[f]) / (static_cast<double>(frameLowRms[f]) + 1e-4));
                        lastVoiced = f;
                        lastPitch = pitchTrack[f];
                    } else if ((f - lastVoiced) >= phraseGapFrames) {
                        break;
                    }
                    ++f;
                }
                if (!pVals.empty()) {
                    segs.push_back(VoicedSeg{
                        sStart,
                        lastVoiced + 1,
                        medianOf(pVals),
                        medianOfFloat(cVals),
                        medianOf(flVals),
                        pVals.size()
                    });
                }
                if (f <= lastVoiced) f = lastVoiced + 1;
            }

            // Evaluate each segment against nearby neighbors (within 0.6s) and songMedianMidi
            for (size_t s = 0; s < segs.size(); ++s) {
                const auto& cur = segs[s];
                int prevIdx = -1;
                int nextIdx = -1;
                if (s > 0) {
                    const double gapPrev = (cur.startFrame >= segs[s - 1].endFrame)
                        ? (static_cast<double>(cur.startFrame - segs[s - 1].endFrame) * frameDurSec)
                        : 0.0;
                    if (gapPrev <= neighborWindowSec) prevIdx = static_cast<int>(s - 1);
                }
                if (s + 1 < segs.size()) {
                    const double gapNext = (segs[s + 1].startFrame >= cur.endFrame)
                        ? (static_cast<double>(segs[s + 1].startFrame - cur.endFrame) * frameDurSec)
                        : 0.0;
                    if (gapNext <= neighborWindowSec) nextIdx = static_cast<int>(s + 1);
                }
                if (prevIdx < 0 && nextIdx < 0) continue;

                double nbPitch = 0.0;
                float nbCmnd = 0.0f;
                double nbFmtLow = 1.0;
                bool sandwiched = false;

                if (prevIdx >= 0 && nextIdx >= 0) {
                    const auto& pSeg = segs[static_cast<size_t>(prevIdx)];
                    const auto& nSeg = segs[static_cast<size_t>(nextIdx)];
                    const double dPrev = cur.medianMidi - pSeg.medianMidi;
                    const double dNext = cur.medianMidi - nSeg.medianMidi;
                    if (std::fabs(pSeg.medianMidi - nSeg.medianMidi) <= 7.0 &&
                        ((dPrev >= 10.5 && dPrev <= 13.5 && dNext >= 10.5 && dNext <= 13.5) ||
                         (dPrev <= -10.5 && dPrev >= -13.5 && dNext <= -10.5 && dNext >= -13.5))) {
                        sandwiched = true;
                        nbPitch = 0.5 * (pSeg.medianMidi + nSeg.medianMidi);
                        nbCmnd = 0.5f * (pSeg.medCmnd + nSeg.medCmnd);
                        nbFmtLow = 0.5 * (pSeg.fmtLowRatio + nSeg.fmtLowRatio);
                    } else {
                        // Pick the neighbor closer to songMedianMidi
                        const bool usePrev = std::fabs(pSeg.medianMidi - songMedianMidi) <= std::fabs(nSeg.medianMidi - songMedianMidi);
                        const auto& chosen = usePrev ? pSeg : nSeg;
                        nbPitch = chosen.medianMidi;
                        nbCmnd = chosen.medCmnd;
                        nbFmtLow = chosen.fmtLowRatio;
                    }
                } else {
                    const auto& chosen = segs[static_cast<size_t>(prevIdx >= 0 ? prevIdx : nextIdx)];
                    nbPitch = chosen.medianMidi;
                    nbCmnd = chosen.medCmnd;
                    nbFmtLow = chosen.fmtLowRatio;
                }

                const double diff = cur.medianMidi - nbPitch;
                const double absDiff = std::fabs(diff);
                if (absDiff >= 10.5 && absDiff <= 13.5) {
                    const double shift = (diff > 0.0) ? -12.0 : 12.0;
                    const double folded = cur.medianMidi + shift;
                    const bool closeToNeighbor = (std::fabs(folded - nbPitch) <= 5.0);
                    const bool closeToSong = (std::fabs(folded - songMedianMidi) <= 8.0) &&
                                             (std::fabs(folded - songMedianMidi) < std::fabs(cur.medianMidi - songMedianMidi) - 2.0);
                    const double rCur = std::max(1e-3, cur.fmtLowRatio);
                    const double rNb = std::max(1e-3, nbFmtLow);
                    const double timbreRatioChange = std::max(rCur / rNb, rNb / rCur);
                    const bool mediocreCmnd = (cur.medCmnd >= 0.14f) || (cur.medCmnd > nbCmnd + 0.04f);
                    const bool timbreShifted = (timbreRatioChange >= 1.55);

                    if (closeToNeighbor && closeToSong && (mediocreCmnd || timbreShifted || sandwiched)) {
                        for (size_t k = cur.startFrame; k < cur.endFrame && k < numFrames; ++k) {
                            if (pitchTrack[k] > 0.0) pitchTrack[k] += shift;
                            if (rawF0Track[k] > 0.0) rawF0Track[k] += shift;
                        }
                        segs[s].medianMidi = folded;
                    }
                }
            }
        }
    }

    // Pass 6: Global vocal tuning offset compensation
    {
        constexpr double kTwoPi = 6.28318530717958647692;
        double sumSin = 0.0, sumCos = 0.0;
        int voicedCnt = 0;
        for (size_t f = 0; f < numFrames; ++f) {
            if (pitchTrack[f] > 0.0) {
                const double frac = pitchTrack[f] - std::round(pitchTrack[f]);
                sumSin += std::sin(frac * kTwoPi);
                sumCos += std::cos(frac * kTwoPi);
                ++voicedCnt;
            }
        }
        if (voicedCnt >= 20) {
            const double avgAngle = std::atan2(sumSin, sumCos);
            const double globalTuningOffset = std::clamp(avgAngle / kTwoPi, -0.40, 0.40);
            for (size_t f = 0; f < numFrames; ++f) {
                if (pitchTrack[f] > 0.0) pitchTrack[f] -= globalTuningOffset;
                if (rawF0Track[f] > 0.0) rawF0Track[f] -= globalTuningOffset;
            }
        }
    }

    // Pass 7: Continuous Singing Segmentation with Sharp Pitch Steps + Multi-Cue Syllable Re-Articulation
    struct RawNote {
        size_t startFrame;
        size_t endFrame;
        int pitch;
        float peakRms;
        bool splitByOnset{false};
    };
    std::vector<RawNote> notes;
    const size_t minSustainedShiftFrames = std::max<size_t>(
        3, static_cast<size_t>(std::ceil(0.055 / frameDurSec))); // >= 55ms
    const size_t minSyllableFrames = std::max<size_t>(
        minSustainedShiftFrames + 1, static_cast<size_t>(std::ceil(0.120 / frameDurSec))); // >= 120ms
    const size_t minNoteFrames = std::max<size_t>(
        3, static_cast<size_t>(std::lround(0.065 / frameDurSec)));
    const size_t shortGlitchFrames = std::max<size_t>(
        minNoteFrames, static_cast<size_t>(std::lround(0.085 / frameDurSec)));

    size_t i = 0;
    bool nextStartsFromOnsetSplit = false;
    while (i < numFrames) {
        if (pitchTrack[i] < 0.0) {
            nextStartsFromOnsetSplit = false;
            ++i;
            continue;
        }
        const size_t segStart = i;
        const bool startedByOnset = nextStartsFromOnsetSplit;
        nextStartsFromOnsetSplit = false;

        std::vector<double> segCorePitches;
        segCorePitches.reserve(64);
        segCorePitches.push_back(pitchTrack[i]);
        std::vector<float> segCmnds;
        segCmnds.reserve(64);
        segCmnds.push_back(frameCmnd[i]);

        double refPitch = pitchTrack[i];
        float peakRms = frameBpRms[i];
        float minRecentRms = frameBpRms[i];
        float peakFormant = frameFormantRms[i];
        float minRecentFormant = frameFormantRms[i];
        float recentMaxHfRatio = frameHfRms[i] / (frameLowRms[i] + 1e-4f);
        size_t shiftStreak = 0;
        int shiftSign = 0;
        ++i;

        while (i < numFrames && pitchTrack[i] > 0.0) {
            const double curP = pitchTrack[i];
            const float curRms = frameBpRms[i];
            const float curFormant = frameFormantRms[i];
            const float curHfRatio = frameHfRms[i] / (frameLowRms[i] + 1e-4f);

            // Multi-cue syllable re-articulation detector for consecutive same-pitch syllables (>= 120ms)
            if ((i - segStart) >= minSyllableFrames) {
                const bool legatoRmsValley =
                    (minRecentRms < peakRms * 0.62f) &&
                    (curRms > minRecentRms * 1.28f) &&
                    (curRms > rmsGate * 1.45f);
                const bool cleanVoiced = (frameCmnd[i] < 0.28f) && (curRms > rmsGate * 1.30f);
                const bool consonantOnsetFlux = cleanVoiced && (
                    (recentMaxHfRatio > 0.45f && curHfRatio < recentMaxHfRatio * 0.72f &&
                     curFormant > minRecentFormant * 1.18f) ||
                    (minRecentFormant < peakFormant * 0.58f && curFormant > minRecentFormant * 1.35f));
                if (legatoRmsValley || consonantOnsetFlux) {
                    nextStartsFromOnsetSplit = true;
                    break;
                }
            }

            const double deltaSt = curP - refPitch;
            if (std::fabs(deltaSt) >= 0.85) {
                const int curSign = (deltaSt > 0.0) ? 1 : -1;
                if (shiftStreak == 0 || curSign == shiftSign) {
                    ++shiftStreak;
                    shiftSign = curSign;
                } else {
                    shiftStreak = 1;
                    shiftSign = curSign;
                }
                if (shiftStreak >= minSustainedShiftFrames) {
                    const size_t rollback = shiftStreak - 1;
                    if (i > segStart + rollback) {
                        i -= rollback;
                        if (segCmnds.size() > rollback) {
                            segCmnds.resize(segCmnds.size() - rollback);
                        }
                    }
                    break;
                }
            } else {
                shiftStreak = 0;
                shiftSign = 0;
                segCorePitches.push_back(curP);
                if (segCorePitches.size() <= 20 || (segCorePitches.size() % 4) == 0) {
                    refPitch = medianOf(segCorePitches);
                }
            }

            segCmnds.push_back(frameCmnd[i]);
            peakRms = std::max(curRms, peakRms * 0.994f);
            minRecentRms = std::min(minRecentRms * 1.025f, curRms);
            peakFormant = std::max(curFormant, peakFormant * 0.992f);
            minRecentFormant = std::min(minRecentFormant * 1.025f, curFormant);
            recentMaxHfRatio = std::max(curHfRatio, recentMaxHfRatio * 0.88f);
            ++i;
        }

        const size_t segFrames = (i > segStart) ? (i - segStart) : 0;
        const float medCmnd = medianOfFloat(segCmnds);
        const bool isWeakMicroGlitch = (segFrames < shortGlitchFrames && peakRms < p95 * 0.30f);
        if (segFrames >= minNoteFrames && !segCorePitches.empty() && medCmnd < 0.30f && !isWeakMicroGlitch) {
            size_t trimLo = (segCorePitches.size() >= 8) ? 2 : 0;
            size_t trimHi = (segCorePitches.size() >= 8) ? (segCorePitches.size() - 1) : segCorePitches.size();
            std::vector<double> core(
                segCorePitches.begin() + static_cast<ptrdiff_t>(trimLo),
                segCorePitches.begin() + static_cast<ptrdiff_t>(trimHi));
            const int midiPitch = std::clamp(static_cast<int>(std::llround(medianOf(core))), 36, 88);
            notes.push_back(RawNote{segStart, i, midiPitch, peakRms, startedByOnset});
        }
    }

    // Pass 7b: Merge tiny adjacent same-pitch unvoiced dropout gaps (< 45ms),
    // while strictly preserving intentional syllable re-articulation splits!
    if (notes.size() > 1) {
        std::vector<RawNote> merged;
        merged.reserve(notes.size());
        merged.push_back(notes.front());
        for (size_t k = 1; k < notes.size(); ++k) {
            auto& prev = merged.back();
            const auto& cur = notes[k];
            const double gapSec = (cur.startFrame >= prev.endFrame)
                ? (static_cast<double>(cur.startFrame - prev.endFrame) * frameDurSec)
                : 0.0;
            if (cur.pitch == prev.pitch && !cur.splitByOnset && gapSec < 0.045) {
                prev.endFrame = std::max(prev.endFrame, cur.endFrame);
                prev.peakRms = std::max(prev.peakRms, cur.peakRms);
            } else {
                merged.push_back(cur);
            }
        }
        notes.swap(merged);
    }

    // Pass 8: Adaptive Rhythm Quantization + Phrase-Aware Legato Continuity + Monophonic Non-Overlap
    const double beatsPerSec = safeBpm / 60.0;
    auto adaptiveSnapBeat = [](double b) -> double {
        const double q16 = std::round(b * 4.0) / 4.0;
        if (std::fabs(b - q16) <= 0.085) return std::max(0.0, q16);
        return std::max(0.0, std::round(b * 8.0) / 8.0);
    };

    std::vector<double> noteRawStartSec(notes.size(), 0.0);
    std::vector<double> noteRawEndSec(notes.size(), 0.0);
    std::vector<double> noteQStart(notes.size(), 0.0);
    for (size_t k = 0; k < notes.size(); ++k) {
        noteRawStartSec[k] = static_cast<double>(notes[k].startFrame) * frameDurSec;
        noteRawEndSec[k] = static_cast<double>(notes[k].endFrame) * frameDurSec;
        double qs = adaptiveSnapBeat(noteRawStartSec[k] * beatsPerSec);
        if (k > 0 && qs < noteQStart[k - 1] + 0.125) {
            qs = noteQStart[k - 1] + 0.125;
        }
        noteQStart[k] = qs;
    }

    result.notes.reserve(notes.size());
    for (size_t nIdx = 0; nIdx < notes.size(); ++nIdx) {
        const auto& rn = notes[nIdx];
        const double qStart = noteQStart[nIdx];
        double qEnd = std::max(qStart + 0.125, adaptiveSnapBeat(noteRawEndSec[nIdx] * beatsPerSec));

        if (nIdx + 1 < notes.size()) {
            const double rawGapSec = std::max(0.0, noteRawStartSec[nIdx + 1] - noteRawEndSec[nIdx]);
            const double nextQStart = noteQStart[nIdx + 1];
            if (rawGapSec < 0.18 || notes[nIdx + 1].splitByOnset) {
                // Same sung phrase (no deliberate breath/rest) or re-articulated syllable -> exact legato connection!
                qEnd = std::max(qStart + 0.125, nextQStart);
            } else {
                // Genuine phrase rest: keep strictly monophonic and avoid closing >= 0.20s rests via quantization
                if (qEnd > nextQStart) {
                    qEnd = std::max(qStart + 0.125, nextQStart);
                }
                if (rawGapSec >= 0.20 && qEnd >= nextQStart && (nextQStart - qStart) >= 0.25) {
                    qEnd = std::max(qStart + 0.125, nextQStart - 0.125);
                }
            }
        }
        const double qDur = std::max(0.125, qEnd - qStart);
        const double vel = std::clamp(0.32 + 0.68 * std::sqrt(static_cast<double>(rn.peakRms / p95)), 0.28, 1.0);
        result.notes.push_back(AnalyzedVocalNote{rn.pitch, qStart, qDur, vel});
    }

    if (!extractExpression) {
        return result;
    }

    // Pass 9: Full Vocal Expression Extraction (PITCH_BEND, DYNAMICS, BREATH, TENSION, VIBRATO)
    std::vector<int> frameNotePitch(numFrames, -1);
    for (size_t nIdx = 0; nIdx < notes.size(); ++nIdx) {
        const size_t sF = std::min(numFrames, notes[nIdx].startFrame);
        const size_t eF = std::min(numFrames, notes[nIdx].endFrame);
        for (size_t f = sF; f < eF; ++f) {
            frameNotePitch[f] = notes[nIdx].pitch;
        }
    }
    for (size_t f = 0; f < numFrames; ++f) {
        if (frameNotePitch[f] >= 0 || rawF0Track[f] <= 0.0) continue;
        for (size_t d = 1; d <= 6; ++d) {
            if (f >= d && frameNotePitch[f - d] >= 0) { frameNotePitch[f] = frameNotePitch[f - d]; break; }
            if (f + d < numFrames && frameNotePitch[f + d] >= 0) { frameNotePitch[f] = frameNotePitch[f + d]; break; }
        }
    }

    std::vector<double> dynRaw(numFrames, 0.0);
    std::vector<double> breRaw(numFrames, 0.16);
    std::vector<double> tenRaw(numFrames, 0.46);
    std::vector<double> vibRaw(numFrames, 0.0);

    for (size_t f = 0; f < numFrames; ++f) {
        const float r = frameRawRms[f];
        const double normR = std::clamp(static_cast<double>(r / p95Raw), 0.0, 1.0);
        const bool inActiveNote = (frameNotePitch[f] >= 0);
        if (inActiveNote) {
            dynRaw[f] = std::clamp(0.26 + 0.74 * std::pow(normR, 0.75), 0.26, 1.0);
        } else {
            dynRaw[f] = std::clamp(normR * 0.45, 0.0, 0.26);
        }

        const bool audible = (r > rmsGate * 0.45f);
        if (!audible) {
            breRaw[f] = 0.14;
            tenRaw[f] = 0.46;
        } else {
            const double aperiodicity = (rawF0Track[f] > 0.0)
                ? std::clamp(static_cast<double>(frameCmnd[f]) / 0.36, 0.0, 1.0)
                : 0.78;
            const double hfRatio = std::clamp(
                static_cast<double>(frameHfRms[f]) / (static_cast<double>(r) + 1e-5) * 2.0,
                0.0, 1.0);
            const double breVal = 0.55 * aperiodicity + 0.45 * hfRatio;
            breRaw[f] = inActiveNote ? std::clamp(breVal, 0.08, 0.72) : std::clamp(breVal, 0.08, 0.85);

            const double tiltDb = 20.0 * std::log10(
                (static_cast<double>(frameFormantRms[f]) + 1e-5) /
                (static_cast<double>(frameLowRms[f]) + 1e-5));
            tenRaw[f] = std::clamp((tiltDb + 18.0) / 24.0, 0.22, 0.82);
        }
    }

    // 4-7.5 Hz local F0 oscillation depth for VOCAL_VIBRATO
    const size_t vibHalfWin = std::max<size_t>(8, static_cast<size_t>(std::lround(0.15 / frameDurSec)));
    constexpr std::array<double, 5> kVibFreqs = {4.2, 5.0, 5.8, 6.6, 7.4};
    constexpr double kTwoPi = 6.28318530717958647692;
    for (size_t f = 0; f < numFrames; ++f) {
        if (rawF0Track[f] <= 0.0) continue;
        const size_t lo = (f > vibHalfWin) ? (f - vibHalfWin) : 0;
        const size_t hi = std::min(numFrames - 1, f + vibHalfWin);
        const double centerF0 = rawF0Track[f];

        double sumT = 0.0, sumY = 0.0, sumTT = 0.0, sumTY = 0.0;
        int cnt = 0;
        for (size_t k = lo; k <= hi; ++k) {
            if (rawF0Track[k] > 0.0 && std::fabs(rawF0Track[k] - centerF0) <= 2.5) {
                const double t = static_cast<double>(static_cast<ptrdiff_t>(k) - static_cast<ptrdiff_t>(f)) * frameDurSec;
                const double y = rawF0Track[k] - centerF0;
                sumT += t;
                sumY += y;
                sumTT += t * t;
                sumTY += t * y;
                ++cnt;
            }
        }
        if (cnt < 12) continue;
        const double denom = static_cast<double>(cnt) * sumTT - sumT * sumT;
        const double slope = (std::fabs(denom) > 1e-9) ? ((static_cast<double>(cnt) * sumTY - sumT * sumY) / denom) : 0.0;
        const double intercept = (sumY - slope * sumT) / static_cast<double>(cnt);

        double maxAmpSt = 0.0;
        for (double vf : kVibFreqs) {
            double re = 0.0, im = 0.0;
            for (size_t k = lo; k <= hi; ++k) {
                if (rawF0Track[k] > 0.0 && std::fabs(rawF0Track[k] - centerF0) <= 2.5) {
                    const double t = static_cast<double>(static_cast<ptrdiff_t>(k) - static_cast<ptrdiff_t>(f)) * frameDurSec;
                    const double resid = (rawF0Track[k] - centerF0) - (intercept + slope * t);
                    const double ph = kTwoPi * vf * t;
                    re += resid * std::cos(ph);
                    im += resid * std::sin(ph);
                }
            }
            const double amp = (2.0 / static_cast<double>(cnt)) * std::sqrt(re * re + im * im);
            if (amp > maxAmpSt) maxAmpSt = amp;
        }
        vibRaw[f] = std::clamp(maxAmpSt / 0.85, 0.0, 1.0);
    }

    auto smoothBox = [](const std::vector<double>& in, size_t radius) -> std::vector<double> {
        std::vector<double> out(in.size(), 0.0);
        for (size_t k = 0; k < in.size(); ++k) {
            const size_t lo = (k >= radius) ? (k - radius) : 0;
            const size_t hi = std::min(in.size() - 1, k + radius);
            double s = 0.0;
            for (size_t j = lo; j <= hi; ++j) s += in[j];
            out[k] = s / static_cast<double>(hi - lo + 1);
        }
        return out;
    };

    std::vector<double> pbDiffRaw(numFrames, 0.0);
    for (size_t f = 0; f < numFrames; ++f) {
        if (rawF0Track[f] > 0.0 && frameNotePitch[f] >= 0) {
            const double rawSt = rawF0Track[f] - static_cast<double>(frameNotePitch[f]);
            pbDiffRaw[f] = (std::fabs(rawSt) <= 4.5) ? std::clamp(rawSt, -1.8, 1.8) : 0.0;
        }
    }
    std::vector<double> pbDiffMed(numFrames, 0.0);
    for (size_t f = 0; f < numFrames; ++f) {
        const int np = frameNotePitch[f];
        if (np < 0 || rawF0Track[f] <= 0.0) continue;
        double win[5];
        int cnt = 0;
        const size_t lo = (f >= 2) ? (f - 2) : 0;
        const size_t hi = std::min(numFrames - 1, f + 2);
        for (size_t j = lo; j <= hi && cnt < 5; ++j) {
            if (frameNotePitch[j] == np && rawF0Track[j] > 0.0) {
                win[cnt++] = pbDiffRaw[j];
            }
        }
        if (cnt > 0) {
            std::sort(win, win + cnt);
            pbDiffMed[f] = win[cnt / 2];
        }
    }
    std::vector<double> pbDiffSmooth(numFrames, 0.0);
    for (size_t f = 0; f < numFrames; ++f) {
        const int np = frameNotePitch[f];
        if (np < 0 || rawF0Track[f] <= 0.0) continue;
        const size_t lo = (f >= 1) ? (f - 1) : 0;
        const size_t hi = std::min(numFrames - 1, f + 1);
        double sum = 0.0;
        int cnt = 0;
        for (size_t j = lo; j <= hi; ++j) {
            if (frameNotePitch[j] == np && rawF0Track[j] > 0.0) {
                sum += pbDiffMed[j];
                ++cnt;
            }
        }
        pbDiffSmooth[f] = (cnt > 0) ? (sum / static_cast<double>(cnt)) : pbDiffMed[f];
    }
    const double taperFrames = std::max(1.0, 0.024 / frameDurSec);
    for (const auto& rn : notes) {
        const size_t sF = std::min(numFrames, rn.startFrame);
        const size_t eF = std::min(numFrames, rn.endFrame);
        if (eF <= sF) continue;
        for (size_t f = sF; f < eF; ++f) {
            const double distStart = static_cast<double>(f - sF);
            const double distEnd = static_cast<double>((eF - 1) - f);
            const double edgeTaper = std::clamp(std::min(distStart, distEnd) / taperFrames, 0.0, 1.0);
            pbDiffSmooth[f] *= edgeTaper;
        }
    }

    const auto dynSmooth = smoothBox(dynRaw, 2);
    const auto breSmooth = smoothBox(breRaw, 3);
    const auto tenSmooth = smoothBox(tenRaw, 3);
    const auto vibSmooth = smoothBox(vibRaw, 2);

    std::vector<AnalyzedEnvPoint> pbPts;
    std::vector<AnalyzedEnvPoint> dynPts;
    std::vector<AnalyzedEnvPoint> brePts;
    std::vector<AnalyzedEnvPoint> tenPts;
    std::vector<AnalyzedEnvPoint> vibPts;
    pbPts.reserve(numFrames / 2 + 2);
    dynPts.reserve(numFrames / 3 + 2);
    brePts.reserve(numFrames / 3 + 2);
    tenPts.reserve(numFrames / 3 + 2);
    vibPts.reserve(numFrames / 3 + 2);

    for (size_t f = 0; f < numFrames; ++f) {
        const double beat = (static_cast<double>(f) * frameDurSec) * beatsPerSec;
        if ((f % 2) == 0 || f + 1 == numFrames) {
            const double clampedSt = std::clamp(pbDiffSmooth[f], -2.2, 2.2);
            const double pb = 0.5 + (clampedSt / 12.0) * 0.5;
            pbPts.push_back(AnalyzedEnvPoint{beat, std::clamp(pb, 0.0, 1.0)});
        }
        if ((f % 3) == 0 || f + 1 == numFrames) {
            const double dynOut = (frameNotePitch[f] >= 0)
                ? std::clamp(dynSmooth[f], 0.26, 1.0)
                : std::clamp(dynSmooth[f], 0.0, 1.0);
            dynPts.push_back(AnalyzedEnvPoint{beat, dynOut});
            brePts.push_back(AnalyzedEnvPoint{beat, std::clamp(breSmooth[f], 0.08, 0.85)});
            tenPts.push_back(AnalyzedEnvPoint{beat, std::clamp(tenSmooth[f], 0.22, 0.82)});
            vibPts.push_back(AnalyzedEnvPoint{beat, std::clamp(vibSmooth[f], 0.0, 1.0)});
        }
    }

    result.pitchBend = compactEnvelopeSeries(pbPts, 0.004, 0.5);
    result.dynamics = compactEnvelopeSeries(dynPts, 0.016, 0.5);
    result.breath = compactEnvelopeSeries(brePts, 0.016, 0.5);
    result.tension = compactEnvelopeSeries(tenPts, 0.016, 0.5);
    result.vibrato = compactEnvelopeSeries(vibPts, 0.016, 0.5);
    return result;
}

static jdoubleArray packVocalAnalysisResult(JNIEnv* env, const VocalAnalysisCoreResult& analyzed) {
    const size_t totalDoubles = 6
        + analyzed.notes.size() * 4
        + analyzed.pitchBend.size() * 2
        + analyzed.dynamics.size() * 2
        + analyzed.breath.size() * 2
        + analyzed.tension.size() * 2
        + analyzed.vibrato.size() * 2;

    std::vector<double> packed;
    packed.reserve(totalDoubles);
    packed.push_back(static_cast<double>(analyzed.notes.size()));
    packed.push_back(static_cast<double>(analyzed.pitchBend.size()));
    packed.push_back(static_cast<double>(analyzed.dynamics.size()));
    packed.push_back(static_cast<double>(analyzed.breath.size()));
    packed.push_back(static_cast<double>(analyzed.tension.size()));
    packed.push_back(static_cast<double>(analyzed.vibrato.size()));

    for (const auto& n : analyzed.notes) {
        packed.push_back(static_cast<double>(n.pitch));
        packed.push_back(n.startBeat);
        packed.push_back(n.durationBeats);
        packed.push_back(n.velocity);
    }
    auto appendEnv = [&](const std::vector<AnalyzedEnvPoint>& pts) {
        for (const auto& p : pts) {
            packed.push_back(p.beat);
            packed.push_back(p.value);
        }
    };
    appendEnv(analyzed.pitchBend);
    appendEnv(analyzed.dynamics);
    appendEnv(analyzed.breath);
    appendEnv(analyzed.tension);
    appendEnv(analyzed.vibrato);

    jdoubleArray out = env->NewDoubleArray(static_cast<jsize>(packed.size()));
    if (!packed.empty()) {
        env->SetDoubleArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return out;
}

static VocalAnalysisCoreResult runVocalAudioAnalysisInternal(
    const std::string& key,
    double offsetSec,
    double durationSec,
    double bpm,
    bool extractExpression) {
    VocalAnalysisCoreResult result;
    const double safeBpm = std::clamp(bpm, 40.0, 240.0);
    ExtractedVocalBands bands = extractVocalBands(key, offsetSec, durationSec);
    const size_t winSize = 1536; // ~64ms at 24kHz -> captures 4+ full periods even for low male vocals (~70Hz)
    const size_t halfWin = winSize / 2;
    const size_t hopSize = 256;  // ~10.67ms frame step
    const size_t monoLen = bands.rawMono.size();
    if (monoLen < winSize + 4) return result;

    const double effSr = bands.effSr;
    const size_t minLag = std::max<size_t>(18, static_cast<size_t>(effSr / 1080.0)); // ~C6
    const size_t maxLag = std::min<size_t>(halfWin - 2, static_cast<size_t>(effSr / 68.0)); // ~C#2

    // Pass 1: Per-frame RMS, ZCR, and multi-band spectral RMS
    const size_t numFrames = (monoLen - winSize) / hopSize + 1;
    VocalFrameFeatures feat;
    feat.numFrames = numFrames;
    feat.frameDurSec = static_cast<double>(hopSize) / effSr;
    feat.frameRawRms.assign(numFrames, 0.0f);
    feat.frameBpRms.assign(numFrames, 0.0f);
    feat.frameZcr.assign(numFrames, 0.0f);
    feat.frameHfRms.assign(numFrames, 0.0f);
    feat.frameFormantRms.assign(numFrames, 0.0f);
    feat.frameLowRms.assign(numFrames, 0.0f);

    for (size_t f = 0; f < numFrames; ++f) {
        const size_t pos = f * hopSize;
        double sumRaw = 0.0, sumBp = 0.0;
        double sumHf = 0.0, sumFmt = 0.0, sumLow = 0.0;
        int zc = 0;
        float prev = bands.rawMono[pos];
        for (size_t j = 0; j < winSize; ++j) {
            const float xr = bands.rawMono[pos + j];
            const float xb = bands.bpMono[pos + j];
            const float xh = bands.hfMono[pos + j];
            const float xf = bands.formantMono[pos + j];
            const float xl = bands.lowMono[pos + j];
            sumRaw += static_cast<double>(xr * xr);
            sumBp += static_cast<double>(xb * xb);
            sumHf += static_cast<double>(xh * xh);
            sumFmt += static_cast<double>(xf * xf);
            sumLow += static_cast<double>(xl * xl);
            if ((xr >= 0.0f && prev < 0.0f) || (xr < 0.0f && prev >= 0.0f)) ++zc;
            prev = xr;
        }
        const double invW = 1.0 / static_cast<double>(winSize);
        feat.frameRawRms[f] = static_cast<float>(std::sqrt(sumRaw * invW));
        feat.frameBpRms[f] = static_cast<float>(std::sqrt(sumBp * invW));
        feat.frameZcr[f] = static_cast<float>(zc) * static_cast<float>(invW);
        feat.frameHfRms[f] = static_cast<float>(std::sqrt(sumHf * invW));
        feat.frameFormantRms[f] = static_cast<float>(std::sqrt(sumFmt * invW));
        feat.frameLowRms[f] = static_cast<float>(std::sqrt(sumLow * invW));
    }
    finalizeVocalFeaturePercentiles(feat);

    // Lightweight Goertzel power evaluator for octave-up harmonic verification
    constexpr double kTwoPi = 6.28318530717958647692;
    auto goertzelPower = [&](size_t pos, size_t len, double freqHz) -> double {
        const double w = kTwoPi * (freqHz / effSr);
        const double coeff = 2.0 * std::cos(w);
        double s0 = 0.0, s1 = 0.0, s2 = 0.0;
        for (size_t j = 0; j < len; ++j) {
            s0 = static_cast<double>(bands.bpMono[pos + j]) + coeff * s1 - s2;
            s2 = s1;
            s1 = s0;
        }
        return std::max(0.0, s1 * s1 + s2 * s2 - coeff * s1 * s2);
    };

    // Pass 2: Multi-candidate YIN CMND per frame with subharmonic & 2nd-harmonic octave-trap guards
    constexpr int kMaxCand = 4;
    constexpr int kStates = kMaxCand + 1;
    struct PitchCand {
        double midiFloat{-1.0};
        float rawCmnd{1.0f};
        float scoreCmnd{1.0f};
    };
    std::vector<std::array<PitchCand, kMaxCand>> frameCands(numFrames);
    std::vector<int> frameCandCounts(numFrames, 0);
    std::vector<float> cmnd(halfWin, 1.0f);

    for (size_t f = 0; f < numFrames; ++f) {
        const float bpRms = feat.frameBpRms[f];
        const float rawRms = feat.frameRawRms[f];
        if (bpRms < feat.rmsGate || (feat.frameZcr[f] > 0.24f && bpRms < rawRms * 0.45f)) {
            continue;
        }
        const size_t pos = f * hopSize;
        cmnd[0] = 1.0f;
        double runningSum = 0.0;
        for (size_t tau = 1; tau <= maxLag; ++tau) {
            double d = 0.0;
            for (size_t j = 0; j < halfWin; ++j) {
                const float delta = bands.bpMono[pos + j] - bands.bpMono[pos + j + tau];
                d += static_cast<double>(delta * delta);
            }
            runningSum += d;
            cmnd[tau] = (runningSum > 1e-12)
                ? static_cast<float>((d * static_cast<double>(tau)) / runningSum)
                : 1.0f;
        }

        struct Valley {
            size_t tau;
            float val;
            float score;
        };
        std::vector<Valley> valleys;
        valleys.reserve(16);
        for (size_t tau = minLag; tau + 1 <= maxLag; ++tau) {
            if (cmnd[tau] < 0.36f && cmnd[tau] <= cmnd[tau - 1] && cmnd[tau] <= cmnd[tau + 1]) {
                valleys.push_back(Valley{tau, cmnd[tau], cmnd[tau]});
            }
        }
        if (valleys.empty()) {
            size_t bestT = 0;
            float bestV = 0.34f;
            for (size_t tau = minLag; tau + 1 <= maxLag; ++tau) {
                if (cmnd[tau] < bestV) { bestV = cmnd[tau]; bestT = tau; }
            }
            if (bestT >= minLag) valleys.push_back(Valley{bestT, bestV, bestV});
        }

        // Guard A: Detect subharmonic (octave-down) traps before sorting
        // If valley tau has another valid valley near tau/2 ([0.47*tau .. 0.53*tau]) with
        // cmnd[halfTau] <= cmnd[tau] + 0.085f, penalize tau (+0.32f) so the true higher fundamental wins.
        for (size_t vi = 0; vi < valleys.size(); ++vi) {
            const size_t tau = valleys[vi].tau;
            const double loHalf = 0.47 * static_cast<double>(tau);
            const double hiHalf = 0.53 * static_cast<double>(tau);
            bool hasHigherFundamental = false;
            for (size_t hj = 0; hj < valleys.size(); ++hj) {
                if (hj == vi) continue;
                const double ht = static_cast<double>(valleys[hj].tau);
                if (ht >= loHalf && ht <= hiHalf && valleys[hj].val <= valleys[vi].val + 0.085f) {
                    hasHigherFundamental = true;
                    break;
                }
            }
            if (hasHigherFundamental) {
                valleys[vi].score += 0.32f;
            }
        }

        // Guard B: Detect 2nd-harmonic (octave-up) traps before sorting
        // For each valley tau with 2*tau <= maxLag, check if cmnd[2*tau] is genuinely deeper
        // (cmnd[2*tau] < cmnd[tau] - 0.05f) within vocal register MIDI 45..76 with real fundamental energy.
        const size_t gLen = std::min<size_t>(halfWin, 512);
        for (size_t vi = 0; vi < valleys.size(); ++vi) {
            const size_t tau = valleys[vi].tau;
            if (tau * 2 > maxLag) continue;
            const size_t dblLo = std::max(minLag, tau * 2 > 2 ? tau * 2 - 2 : minLag);
            const size_t dblHi = std::min(maxLag, tau * 2 + 2);
            size_t bestDblTau = tau * 2;
            float bestDblVal = cmnd[bestDblTau];
            for (size_t t = dblLo; t <= dblHi; ++t) {
                if (cmnd[t] < bestDblVal) {
                    bestDblVal = cmnd[t];
                    bestDblTau = t;
                }
            }
            const double dblHz = effSr / static_cast<double>(bestDblTau);
            const double dblMidi = 69.0 + 12.0 * std::log2(dblHz / 440.0);
            if (dblMidi >= 45.0 && dblMidi <= 76.0 && bestDblVal < valleys[vi].val - 0.05f) {
                const double pF0 = goertzelPower(pos, gLen, dblHz);
                const double pH2 = goertzelPower(pos, gLen, dblHz * 2.0);
                if (pF0 >= pH2 * 0.12) {
                    valleys[vi].score += 0.14f;
                    // Give slight preference to the matching lower fundamental valley if present
                    for (size_t dj = 0; dj < valleys.size(); ++dj) {
                        if (valleys[dj].tau >= dblLo && valleys[dj].tau <= dblHi) {
                            valleys[dj].score = std::max(0.0f, valleys[dj].score - 0.04f);
                        }
                    }
                }
            }
        }

        std::sort(valleys.begin(), valleys.end(), [&](const Valley& a, const Valley& b) {
            const float sa = a.score + 0.025f * (static_cast<float>(a.tau) / static_cast<float>(maxLag));
            const float sb = b.score + 0.025f * (static_cast<float>(b.tau) / static_cast<float>(maxLag));
            return sa < sb;
        });

        int count = 0;
        for (const auto& v : valleys) {
            if (count >= kMaxCand) break;
            const float s0 = cmnd[v.tau - 1];
            const float s1 = cmnd[v.tau];
            const float s2 = cmnd[v.tau + 1];
            const float denom = 2.0f * (2.0f * s1 - s2 - s0);
            const double betterTau = (std::fabs(denom) > 1e-6f)
                ? (static_cast<double>(v.tau) + static_cast<double>(s2 - s0) / static_cast<double>(denom))
                : static_cast<double>(v.tau);
            const double hz = effSr / std::max(1.0, betterTau);
            const double midiF = 69.0 + 12.0 * std::log2(hz / 440.0);
            if (midiF >= 36.0 && midiF <= 88.0) {
                frameCands[f][static_cast<size_t>(count)] = PitchCand{
                    midiF,
                    v.val,
                    std::clamp(v.score, 0.0f, 0.99f)
                };
                ++count;
            }
        }
        frameCandCounts[f] = count;
    }

    // Pass 3: Viterbi DP for smooth, octave-error-free vocal pitch trajectory
    std::vector<std::array<double, kStates>> dpCost(numFrames);
    std::vector<std::array<int, kStates>> dpBack(numFrames);
    constexpr double kInf = 1e12;

    auto stateEmitCost = [&](size_t f, int st) -> double {
        const int cnt = frameCandCounts[f];
        if (st == 0) {
            if (cnt == 0) return 0.0;
            const float bestCmnd = frameCands[f][0].rawCmnd;
            const float relEnergy = std::clamp(feat.frameBpRms[f] / feat.p95, 0.0f, 1.5f);
            return (bestCmnd < 0.22f)
                ? (0.45 + 0.55 * static_cast<double>(relEnergy) * (1.0 - static_cast<double>(bestCmnd)))
                : 0.14;
        }
        const int ci = st - 1;
        if (ci >= cnt) return kInf;
        const auto& c = frameCands[f][static_cast<size_t>(ci)];
        double rangePen = 0.0;
        if (c.midiFloat < 45.0) rangePen = (45.0 - c.midiFloat) * 0.035;
        else if (c.midiFloat > 80.0) rangePen = (c.midiFloat - 80.0) * 0.035;
        return static_cast<double>(c.scoreCmnd) * 2.2 + rangePen;
    };

    for (int st = 0; st < kStates; ++st) {
        dpCost[0][static_cast<size_t>(st)] = stateEmitCost(0, st);
        dpBack[0][static_cast<size_t>(st)] = 0;
    }
    for (size_t f = 1; f < numFrames; ++f) {
        for (int st = 0; st < kStates; ++st) {
            const double emit = stateEmitCost(f, st);
            if (emit >= kInf * 0.5) {
                dpCost[f][static_cast<size_t>(st)] = kInf;
                dpBack[f][static_cast<size_t>(st)] = 0;
                continue;
            }
            double bestPrev = kInf;
            int bestPIdx = 0;
            for (int ps = 0; ps < kStates; ++ps) {
                const double pc = dpCost[f - 1][static_cast<size_t>(ps)];
                if (pc >= kInf * 0.5) continue;
                double trans = 0.0;
                if (ps == 0 && st == 0) {
                    trans = 0.0;
                } else if (ps == 0 || st == 0) {
                    trans = 0.24;
                } else {
                    const double p0 = frameCands[f - 1][static_cast<size_t>(ps - 1)].midiFloat;
                    const double p1 = frameCands[f][static_cast<size_t>(st - 1)].midiFloat;
                    const double dp = std::fabs(p1 - p0);
                    if (dp <= 0.9) {
                        trans = dp * 0.045;
                    } else if (std::fabs(dp - 12.0) < 1.35) {
                        trans = 2.65;
                    } else if (std::fabs(dp - 24.0) < 1.4) {
                        trans = 2.90;
                    } else {
                        trans = std::min(1.25, 0.14 + dp * 0.075);
                    }
                }
                const double candCost = pc + trans + emit;
                if (candCost < bestPrev) {
                    bestPrev = candCost;
                    bestPIdx = ps;
                }
            }
            dpCost[f][static_cast<size_t>(st)] = bestPrev;
            dpBack[f][static_cast<size_t>(st)] = bestPIdx;
        }
    }

    // Backtrack optimal vocal pitch path + record chosen raw YIN aperiodicity (CMND)
    std::vector<double> rawF0Track(numFrames, -1.0);
    std::vector<float> frameCmnd(numFrames, 1.0f);
    {
        int curSt = 0;
        double bestEnd = kInf;
        for (int st = 0; st < kStates; ++st) {
            if (dpCost[numFrames - 1][static_cast<size_t>(st)] < bestEnd) {
                bestEnd = dpCost[numFrames - 1][static_cast<size_t>(st)];
                curSt = st;
            }
        }
        for (size_t idx = numFrames; idx-- > 0;) {
            if (curSt > 0 && (curSt - 1) < frameCandCounts[idx]) {
                const auto& cand = frameCands[idx][static_cast<size_t>(curSt - 1)];
                rawF0Track[idx] = cand.midiFloat;
                frameCmnd[idx] = cand.rawCmnd;
            }
            curSt = dpBack[idx][static_cast<size_t>(curSt)];
        }
    }

    return runVocalPasses4To9(feat, rawF0Track, frameCmnd, safeBpm, extractExpression);
}

// =========================================================================
// Fast Mixed-Radix Cooley-Tukey / Stockham FFT & STFT/ISTFT (Radices 2,3,4,5)
// Supports nFft = 512, 960, 4096, 6144, 7680, and any 2^a * 3^b * 5^c size
// =========================================================================

struct ComplexD {
    double re{0.0};
    double im{0.0};
};

class MixedRadixFft {
public:
    explicit MixedRadixFft(int32_t n) : n_(std::max<int32_t>(1, n)) {
        int32_t rem = n_;
        while ((rem % 4) == 0) { radices_.push_back(4); rem /= 4; }
        while ((rem % 2) == 0) { radices_.push_back(2); rem /= 2; }
        while ((rem % 3) == 0) { radices_.push_back(3); rem /= 3; }
        while ((rem % 5) == 0) { radices_.push_back(5); rem /= 5; }
        if (rem > 1) {
            radices_.push_back(rem);
        }
        scratch_.resize(static_cast<size_t>(n_));
    }

    void transform(std::vector<ComplexD>& data, bool inverse) {
        if (n_ <= 1 || static_cast<int32_t>(data.size()) < n_) return;
        constexpr double kTwoPi = 6.283185307179586476925286766559;
        const double sign = inverse ? 1.0 : -1.0;

        // Precompute constants for radix-3 and radix-5
        const double c3 = -0.5;
        const double s3 = sign * 0.866025403784438646763723170753; // sin(2*pi/3)
        const double c5_1 = 0.309016994374947424102293417183;      // cos(2*pi/5)
        const double s5_1 = sign * 0.951056516295153572116439333379; // sin(2*pi/5)
        const double c5_2 = -0.809016994374947424102293417183;     // cos(4*pi/5)
        const double s5_2 = sign * 0.587785252292473129168705954639; // sin(4*pi/5)

        ComplexD* src = data.data();
        ComplexD* dst = scratch_.data();
        int32_t m = 1;

        for (int32_t r : radices_) {
            const int32_t rm = r * m;
            const int32_t q = n_ / rm;
            const double baseAngle = sign * kTwoPi / static_cast<double>(rm);

            if (r == 2) {
                for (int32_t k = 0; k < m; ++k) {
                    const double ang = baseAngle * static_cast<double>(k);
                    const double wRe = std::cos(ang);
                    const double wIm = std::sin(ang);
                    for (int32_t j = 0; j < q; ++j) {
                        const ComplexD v0 = src[j * m + k];
                        const ComplexD raw1 = src[(q + j) * m + k];
                        const ComplexD v1{raw1.re * wRe - raw1.im * wIm, raw1.re * wIm + raw1.im * wRe};
                        const int32_t outBase = j * rm + k;
                        dst[outBase]     = {v0.re + v1.re, v0.im + v1.im};
                        dst[outBase + m] = {v0.re - v1.re, v0.im - v1.im};
                    }
                }
            } else if (r == 4) {
                for (int32_t k = 0; k < m; ++k) {
                    const double ang = baseAngle * static_cast<double>(k);
                    const double w1Re = std::cos(ang);
                    const double w1Im = std::sin(ang);
                    const double w2Re = w1Re * w1Re - w1Im * w1Im;
                    const double w2Im = 2.0 * w1Re * w1Im;
                    const double w3Re = w2Re * w1Re - w2Im * w1Im;
                    const double w3Im = w2Re * w1Im + w2Im * w1Re;
                    for (int32_t j = 0; j < q; ++j) {
                        const ComplexD v0 = src[j * m + k];
                        const ComplexD r1 = src[(q + j) * m + k];
                        const ComplexD r2 = src[(2 * q + j) * m + k];
                        const ComplexD r3 = src[(3 * q + j) * m + k];
                        const ComplexD v1{r1.re * w1Re - r1.im * w1Im, r1.re * w1Im + r1.im * w1Re};
                        const ComplexD v2{r2.re * w2Re - r2.im * w2Im, r2.re * w2Im + r2.im * w2Re};
                        const ComplexD v3{r3.re * w3Re - r3.im * w3Im, r3.re * w3Im + r3.im * w3Re};

                        const ComplexD t0{v0.re + v2.re, v0.im + v2.im};
                        const ComplexD t1{v0.re - v2.re, v0.im - v2.im};
                        const ComplexD t2{v1.re + v3.re, v1.im + v3.im};
                        // sign * i * (v1 - v3): if sign=-1 -> (im, -re); if sign=+1 -> (-im, re)
                        const ComplexD d13{v1.re - v3.re, v1.im - v3.im};
                        const ComplexD t3{-sign * d13.im, sign * d13.re};

                        const int32_t outBase = j * rm + k;
                        dst[outBase]         = {t0.re + t2.re, t0.im + t2.im};
                        dst[outBase + m]     = {t1.re + t3.re, t1.im + t3.im};
                        dst[outBase + 2 * m] = {t0.re - t2.re, t0.im - t2.im};
                        dst[outBase + 3 * m] = {t1.re - t3.re, t1.im - t3.im};
                    }
                }
            } else if (r == 3) {
                for (int32_t k = 0; k < m; ++k) {
                    const double ang = baseAngle * static_cast<double>(k);
                    const double w1Re = std::cos(ang);
                    const double w1Im = std::sin(ang);
                    const double w2Re = w1Re * w1Re - w1Im * w1Im;
                    const double w2Im = 2.0 * w1Re * w1Im;
                    for (int32_t j = 0; j < q; ++j) {
                        const ComplexD v0 = src[j * m + k];
                        const ComplexD r1 = src[(q + j) * m + k];
                        const ComplexD r2 = src[(2 * q + j) * m + k];
                        const ComplexD v1{r1.re * w1Re - r1.im * w1Im, r1.re * w1Im + r1.im * w1Re};
                        const ComplexD v2{r2.re * w2Re - r2.im * w2Im, r2.re * w2Im + r2.im * w2Re};

                        const ComplexD sum12{v1.re + v2.re, v1.im + v2.im};
                        const ComplexD dif12{v1.re - v2.re, v1.im - v2.im};
                        const double midRe = v0.re + c3 * sum12.re;
                        const double midIm = v0.im + c3 * sum12.im;
                        const double rotRe = -s3 * dif12.im;
                        const double rotIm =  s3 * dif12.re;

                        const int32_t outBase = j * rm + k;
                        dst[outBase]         = {v0.re + sum12.re, v0.im + sum12.im};
                        dst[outBase + m]     = {midRe + rotRe, midIm + rotIm};
                        dst[outBase + 2 * m] = {midRe - rotRe, midIm - rotIm};
                    }
                }
            } else if (r == 5) {
                for (int32_t k = 0; k < m; ++k) {
                    const double ang = baseAngle * static_cast<double>(k);
                    const double w1Re = std::cos(ang);
                    const double w1Im = std::sin(ang);
                    const double w2Re = w1Re * w1Re - w1Im * w1Im;
                    const double w2Im = 2.0 * w1Re * w1Im;
                    const double w3Re = w2Re * w1Re - w2Im * w1Im;
                    const double w3Im = w2Re * w1Im + w2Im * w1Re;
                    const double w4Re = w2Re * w2Re - w2Im * w2Im;
                    const double w4Im = 2.0 * w2Re * w2Im;
                    for (int32_t j = 0; j < q; ++j) {
                        const ComplexD v0 = src[j * m + k];
                        const ComplexD r1 = src[(q + j) * m + k];
                        const ComplexD r2 = src[(2 * q + j) * m + k];
                        const ComplexD r3 = src[(3 * q + j) * m + k];
                        const ComplexD r4 = src[(4 * q + j) * m + k];
                        const ComplexD v1{r1.re * w1Re - r1.im * w1Im, r1.re * w1Im + r1.im * w1Re};
                        const ComplexD v2{r2.re * w2Re - r2.im * w2Im, r2.re * w2Im + r2.im * w2Re};
                        const ComplexD v3{r3.re * w3Re - r3.im * w3Im, r3.re * w3Im + r3.im * w3Re};
                        const ComplexD v4{r4.re * w4Re - r4.im * w4Im, r4.re * w4Im + r4.im * w4Re};

                        const ComplexD s14{v1.re + v4.re, v1.im + v4.im};
                        const ComplexD d14{v1.re - v4.re, v1.im - v4.im};
                        const ComplexD s23{v2.re + v3.re, v2.im + v3.im};
                        const ComplexD d23{v2.re - v3.re, v2.im - v3.im};

                        const double rA_re = v0.re + c5_1 * s14.re + c5_2 * s23.re;
                        const double rA_im = v0.im + c5_1 * s14.im + c5_2 * s23.im;
                        const double iA_re = -(s5_1 * d14.im + s5_2 * d23.im);
                        const double iA_im =   s5_1 * d14.re + s5_2 * d23.re;

                        const double rB_re = v0.re + c5_2 * s14.re + c5_1 * s23.re;
                        const double rB_im = v0.im + c5_2 * s14.im + c5_1 * s23.im;
                        const double iB_re = -(s5_2 * d14.im - s5_1 * d23.im);
                        const double iB_im =   s5_2 * d14.re - s5_1 * d23.re;

                        const int32_t outBase = j * rm + k;
                        dst[outBase]         = {v0.re + s14.re + s23.re, v0.im + s14.im + s23.im};
                        dst[outBase + m]     = {rA_re + iA_re, rA_im + iA_im};
                        dst[outBase + 2 * m] = {rB_re + iB_re, rB_im + iB_im};
                        dst[outBase + 3 * m] = {rB_re - iB_re, rB_im - iB_im};
                        dst[outBase + 4 * m] = {rA_re - iA_re, rA_im - iA_im};
                    }
                }
            } else {
                // Generic radix-r DFT fallback for any remaining prime factor > 5
                std::vector<ComplexD> v(static_cast<size_t>(r));
                for (int32_t k = 0; k < m; ++k) {
                    const double ang = baseAngle * static_cast<double>(k);
                    for (int32_t j = 0; j < q; ++j) {
                        for (int32_t p = 0; p < r; ++p) {
                            const ComplexD raw = src[(p * q + j) * m + k];
                            const double a = ang * static_cast<double>(p);
                            const double wr = std::cos(a);
                            const double wi = std::sin(a);
                            v[static_cast<size_t>(p)] = {raw.re * wr - raw.im * wi, raw.re * wi + raw.im * wr};
                        }
                        const int32_t outBase = j * rm + k;
                        for (int32_t a = 0; a < r; ++a) {
                            double sr = 0.0, si = 0.0;
                            const double stepA = sign * kTwoPi * static_cast<double>(a) / static_cast<double>(r);
                            for (int32_t p = 0; p < r; ++p) {
                                const double th = stepA * static_cast<double>(p);
                                const double wr = std::cos(th);
                                const double wi = std::sin(th);
                                const ComplexD& vp = v[static_cast<size_t>(p)];
                                sr += vp.re * wr - vp.im * wi;
                                si += vp.re * wi + vp.im * wr;
                            }
                            dst[outBase + a * m] = {sr, si};
                        }
                    }
                }
            }

            std::swap(src, dst);
            m = rm;
        }

        if (src != data.data()) {
            std::copy(src, src + n_, data.data());
        }
        if (inverse) {
            const double invN = 1.0 / static_cast<double>(n_);
            for (int32_t i = 0; i < n_; ++i) {
                data[static_cast<size_t>(i)].re *= invN;
                data[static_cast<size_t>(i)].im *= invN;
            }
        }
    }

private:
    int32_t n_;
    std::vector<int32_t> radices_;
    std::vector<ComplexD> scratch_;
};

static std::vector<float> makeStftWindow(int32_t nFft, int32_t windowType) {
    constexpr double kPi = 3.1415926535897932384626433832795;
    std::vector<float> win(static_cast<size_t>(nFft), 1.0f);
    if (windowType == 0) {
        // Periodic Hann window (matches torch.hann_window(nFft, periodic=True))
        for (int32_t i = 0; i < nFft; ++i) {
            win[static_cast<size_t>(i)] = static_cast<float>(
                0.5 * (1.0 - std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(nFft))));
        }
    } else if (windowType == 1) {
        // Sqrt of periodic Hann window (GTCRN)
        for (int32_t i = 0; i < nFft; ++i) {
            const double h = 0.5 * (1.0 - std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(nFft)));
            win[static_cast<size_t>(i)] = static_cast<float>(std::sqrt(std::max(0.0, h)));
        }
    } else if (windowType == 2) {
        // Vorbis window: sin(pi/2 * sin^2(pi * (i + 0.5) / N)) (DPDFNet2)
        for (int32_t i = 0; i < nFft; ++i) {
            const double s = std::sin(kPi * (static_cast<double>(i) + 0.5) / static_cast<double>(nFft));
            win[static_cast<size_t>(i)] = static_cast<float>(std::sin(0.5 * kPi * s * s));
        }
    }
    return win;
}

static inline int64_t reflectIndex(int64_t idx, int64_t len) noexcept {
    if (len <= 1) return 0;
    while (idx < 0 || idx >= len) {
        if (idx < 0) idx = -idx;
        if (idx >= len) idx = 2 * (len - 1) - idx;
    }
    return idx;
}

} // namespace

extern "C" {

/**
 * Reads stereo int16 PCM from gAudioPool, mixes to mono float [-1, 1], and resamples
 * (with box-average anti-aliasing when downsampling) to targetSampleRate (capped <= 240s).
 */
JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeReadMonoFloatSegment(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec, jint targetSampleRate) {
    const std::string key = jstringToStd(env, path);
    std::shared_ptr<std::vector<int16_t>> left;
    std::shared_ptr<std::vector<int16_t>> right;
    int32_t srcSr = 48000;
    {
        std::lock_guard<std::mutex> lock(gAudioPoolMutex);
        auto it = gAudioPool.find(key);
        if (it == gAudioPool.end() || !it->second.left || it->second.left->empty()) {
            return env->NewFloatArray(0);
        }
        left = it->second.left;
        right = it->second.right;
        srcSr = std::max<int32_t>(8000, it->second.sampleRate);
    }

    const size_t total = std::min(left->size(), right->size());
    const size_t startFrame = static_cast<size_t>(std::max(0.0, offsetSec) * srcSr);
    if (startFrame >= total) return env->NewFloatArray(0);

    const int32_t dstSr = std::clamp<int32_t>(targetSampleRate, 8000, 96000);
    const double maxSec = std::clamp(durationSec > 0.05 ? durationSec : 120.0, 0.05, 240.0);
    const size_t endFrame = std::min(total, startFrame + static_cast<size_t>(std::ceil(maxSec * srcSr)));
    const size_t srcLen = endFrame - startFrame;
    if (srcLen == 0) return env->NewFloatArray(0);

    const size_t maxOutSamples = static_cast<size_t>(240) * static_cast<size_t>(dstSr);
    const size_t outLen = std::min<size_t>(
        maxOutSamples,
        std::max<size_t>(1, static_cast<size_t>(std::llround(
            static_cast<double>(srcLen) * static_cast<double>(dstSr) / static_cast<double>(srcSr)))));

    const int16_t* pL = left->data() + startFrame;
    const int16_t* pR = right->data() + startFrame;
    auto monoAt = [&](size_t idx) -> double {
        const size_t c = std::min(idx, srcLen - 1);
        return 0.5 * (static_cast<double>(pL[c]) + static_cast<double>(pR[c])) * (1.0 / 32768.0);
    };

    std::vector<float> outBuf(outLen, 0.0f);
    if (dstSr == srcSr) {
        for (size_t i = 0; i < outLen; ++i) {
            outBuf[i] = static_cast<float>(monoAt(i));
        }
    } else if (dstSr < srcSr) {
        // Exact fractional box-average anti-aliasing across each output sample's source interval
        const double ratio = static_cast<double>(srcSr) / static_cast<double>(dstSr);
        for (size_t i = 0; i < outLen; ++i) {
            const double s0 = static_cast<double>(i) * ratio;
            const double s1 = std::min(static_cast<double>(srcLen), s0 + ratio);
            if (s1 <= s0) {
                outBuf[i] = static_cast<float>(monoAt(static_cast<size_t>(s0)));
                continue;
            }
            const size_t i0 = static_cast<size_t>(std::floor(s0));
            const size_t i1 = static_cast<size_t>(std::floor(s1));
            double sum = 0.0;
            double wSum = 0.0;
            if (i0 == i1) {
                sum = monoAt(i0);
                wSum = 1.0;
            } else {
                const double wFirst = static_cast<double>(i0 + 1) - s0;
                sum += monoAt(i0) * wFirst;
                wSum += wFirst;
                for (size_t k = i0 + 1; k < i1 && k < srcLen; ++k) {
                    sum += monoAt(k);
                    wSum += 1.0;
                }
                const double wLast = s1 - static_cast<double>(i1);
                if (wLast > 1e-6 && i1 < srcLen) {
                    sum += monoAt(i1) * wLast;
                    wSum += wLast;
                }
            }
            outBuf[i] = static_cast<float>(wSum > 1e-9 ? (sum / wSum) : 0.0);
        }
    } else {
        // Linear interpolation upsampling
        const double ratio = static_cast<double>(srcSr) / static_cast<double>(dstSr);
        for (size_t i = 0; i < outLen; ++i) {
            const double pos = static_cast<double>(i) * ratio;
            const size_t i0 = static_cast<size_t>(pos);
            const size_t i1 = std::min(srcLen - 1, i0 + 1);
            const double frac = pos - static_cast<double>(i0);
            outBuf[i] = static_cast<float>(monoAt(i0) * (1.0 - frac) + monoAt(i1) * frac);
        }
    }

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outBuf.size()));
    if (!outBuf.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outBuf.size()), outBuf.data());
    }
    return out;
}

/**
 * Reads stereo int16 PCM from gAudioPool, converts to interleaved stereo float [-1, 1]
 * ([L0, R0, L1, R1, ...]), and resamples cleanly (fractional box-average when downsampling,
 * linear interpolation when upsampling) to targetSampleRate (capped <= 240s).
 */
JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeReadStereoFloatSegment(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec, jint targetSampleRate) {
    const std::string key = jstringToStd(env, path);
    std::shared_ptr<std::vector<int16_t>> left;
    std::shared_ptr<std::vector<int16_t>> right;
    int32_t srcSr = 48000;
    {
        std::lock_guard<std::mutex> lock(gAudioPoolMutex);
        auto it = gAudioPool.find(key);
        if (it == gAudioPool.end() || !it->second.left || it->second.left->empty()) {
            return env->NewFloatArray(0);
        }
        left = it->second.left;
        right = it->second.right;
        srcSr = std::max<int32_t>(8000, it->second.sampleRate);
    }

    const size_t total = std::min(left->size(), right->size());
    const size_t startFrame = static_cast<size_t>(std::max(0.0, offsetSec) * srcSr);
    if (startFrame >= total) return env->NewFloatArray(0);

    const int32_t dstSr = std::clamp<int32_t>(targetSampleRate, 8000, 96000);
    const double maxSec = std::clamp(durationSec > 0.05 ? durationSec : 120.0, 0.05, 240.0);
    const size_t endFrame = std::min(total, startFrame + static_cast<size_t>(std::ceil(maxSec * srcSr)));
    const size_t srcLen = endFrame - startFrame;
    if (srcLen == 0) return env->NewFloatArray(0);

    const size_t maxOutFrames = static_cast<size_t>(240) * static_cast<size_t>(dstSr);
    const size_t outFrames = std::min<size_t>(
        maxOutFrames,
        std::max<size_t>(1, static_cast<size_t>(std::llround(
            static_cast<double>(srcLen) * static_cast<double>(dstSr) / static_cast<double>(srcSr)))));

    const int16_t* pL = left->data() + startFrame;
    const int16_t* pR = right->data() + startFrame;
    auto sampleL = [&](size_t idx) -> double {
        const size_t c = std::min(idx, srcLen - 1);
        return static_cast<double>(pL[c]) * (1.0 / 32768.0);
    };
    auto sampleR = [&](size_t idx) -> double {
        const size_t c = std::min(idx, srcLen - 1);
        return static_cast<double>(pR[c]) * (1.0 / 32768.0);
    };

    std::vector<float> outBuf(outFrames * 2, 0.0f);
    if (dstSr == srcSr) {
        for (size_t i = 0; i < outFrames; ++i) {
            outBuf[i * 2]     = static_cast<float>(sampleL(i));
            outBuf[i * 2 + 1] = static_cast<float>(sampleR(i));
        }
    } else if (dstSr < srcSr) {
        const double ratio = static_cast<double>(srcSr) / static_cast<double>(dstSr);
        for (size_t i = 0; i < outFrames; ++i) {
            const double s0 = static_cast<double>(i) * ratio;
            const double s1 = std::min(static_cast<double>(srcLen), s0 + ratio);
            if (s1 <= s0) {
                const size_t idx = static_cast<size_t>(s0);
                outBuf[i * 2]     = static_cast<float>(sampleL(idx));
                outBuf[i * 2 + 1] = static_cast<float>(sampleR(idx));
                continue;
            }
            const size_t i0 = static_cast<size_t>(std::floor(s0));
            const size_t i1 = static_cast<size_t>(std::floor(s1));
            double sumL = 0.0, sumR = 0.0, wSum = 0.0;
            if (i0 == i1) {
                sumL = sampleL(i0);
                sumR = sampleR(i0);
                wSum = 1.0;
            } else {
                const double wFirst = static_cast<double>(i0 + 1) - s0;
                sumL += sampleL(i0) * wFirst;
                sumR += sampleR(i0) * wFirst;
                wSum += wFirst;
                for (size_t k = i0 + 1; k < i1 && k < srcLen; ++k) {
                    sumL += sampleL(k);
                    sumR += sampleR(k);
                    wSum += 1.0;
                }
                const double wLast = s1 - static_cast<double>(i1);
                if (wLast > 1e-6 && i1 < srcLen) {
                    sumL += sampleL(i1) * wLast;
                    sumR += sampleR(i1) * wLast;
                    wSum += wLast;
                }
            }
            const double invW = (wSum > 1e-9) ? (1.0 / wSum) : 0.0;
            outBuf[i * 2]     = static_cast<float>(sumL * invW);
            outBuf[i * 2 + 1] = static_cast<float>(sumR * invW);
        }
    } else {
        const double ratio = static_cast<double>(srcSr) / static_cast<double>(dstSr);
        for (size_t i = 0; i < outFrames; ++i) {
            const double pos = static_cast<double>(i) * ratio;
            const size_t i0 = static_cast<size_t>(pos);
            const size_t i1 = std::min(srcLen - 1, i0 + 1);
            const double frac = pos - static_cast<double>(i0);
            outBuf[i * 2]     = static_cast<float>(sampleL(i0) * (1.0 - frac) + sampleL(i1) * frac);
            outBuf[i * 2 + 1] = static_cast<float>(sampleR(i0) * (1.0 - frac) + sampleR(i1) * frac);
        }
    }

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outBuf.size()));
    if (!outBuf.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outBuf.size()), outBuf.data());
    }
    return out;
}

/**
 * Fast native mixed-radix real STFT (supports nFft = 512, 960, 4096, 6144, 7680, etc.).
 * windowType: 0 = periodic Hann, 1 = sqrt(periodic Hann), 2 = Vorbis window.
 * Returns flattened [numFrames * (nFft/2 + 1) * 2] interleaved (re, im) floats.
 */
JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeComputeStft(
    JNIEnv* env, jobject, jfloatArray samplesArr, jint nFft, jint hop, jint windowType, jboolean center) {
    if (!samplesArr || nFft < 2 || (nFft % 2) != 0 || hop <= 0) {
        return env->NewFloatArray(0);
    }
    const jsize nSamples = env->GetArrayLength(samplesArr);
    if (nSamples <= 0) return env->NewFloatArray(0);

    std::vector<float> input(static_cast<size_t>(nSamples));
    env->GetFloatArrayRegion(samplesArr, 0, nSamples, input.data());

    const int32_t pad = (center == JNI_TRUE) ? (nFft / 2) : 0;
    const int64_t rawPaddedLen = static_cast<int64_t>(nSamples) + static_cast<int64_t>(pad) * 2;
    const int64_t paddedLen = std::max<int64_t>(rawPaddedLen, static_cast<int64_t>(nFft));
    std::vector<float> padded(static_cast<size_t>(paddedLen), 0.0f);

    if (center == JNI_TRUE) {
        for (int64_t i = 0; i < rawPaddedLen; ++i) {
            const int64_t srcIdx = reflectIndex(i - pad, static_cast<int64_t>(nSamples));
            padded[static_cast<size_t>(i)] = input[static_cast<size_t>(srcIdx)];
        }
    } else {
        std::copy(input.begin(), input.end(), padded.begin());
    }

    const int64_t numFrames = 1 + (paddedLen - static_cast<int64_t>(nFft)) / static_cast<int64_t>(hop);
    const int32_t numBins = nFft / 2 + 1;
    std::vector<float> win = makeStftWindow(nFft, windowType);
    MixedRadixFft fft(nFft);
    std::vector<ComplexD> buf(static_cast<size_t>(nFft));

    std::vector<float> out(static_cast<size_t>(numFrames) * static_cast<size_t>(numBins) * 2, 0.0f);
    for (int64_t f = 0; f < numFrames; ++f) {
        const size_t base = static_cast<size_t>(f * static_cast<int64_t>(hop));
        for (int32_t i = 0; i < nFft; ++i) {
            buf[static_cast<size_t>(i)] = {
                static_cast<double>(padded[base + static_cast<size_t>(i)] * win[static_cast<size_t>(i)]),
                0.0
            };
        }
        fft.transform(buf, false);
        float* dst = out.data() + static_cast<size_t>(f) * static_cast<size_t>(numBins) * 2;
        for (int32_t k = 0; k < numBins; ++k) {
            dst[k * 2]     = static_cast<float>(buf[static_cast<size_t>(k)].re);
            dst[k * 2 + 1] = static_cast<float>(buf[static_cast<size_t>(k)].im);
        }
    }

    jfloatArray res = env->NewFloatArray(static_cast<jsize>(out.size()));
    if (!out.empty()) {
        env->SetFloatArrayRegion(res, 0, static_cast<jsize>(out.size()), out.data());
    }
    return res;
}

/**
 * Fast native mixed-radix real ISTFT matching nativeComputeStft.
 * specInterleaved: flattened [numFrames * (nFft/2 + 1) * 2] interleaved (re, im) floats.
 */
JNIEXPORT jfloatArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeComputeIstft(
    JNIEnv* env, jobject, jfloatArray specInterleaved, jint numFrames,
    jint nFft, jint hop, jint windowType, jboolean center, jint targetLen) {
    if (!specInterleaved || numFrames <= 0 || nFft < 2 || (nFft % 2) != 0 || hop <= 0) {
        return env->NewFloatArray(0);
    }
    const int32_t numBins = nFft / 2 + 1;
    const int64_t expectedLen = static_cast<int64_t>(numFrames) * static_cast<int64_t>(numBins) * 2;
    const jsize actualLen = env->GetArrayLength(specInterleaved);
    if (actualLen < expectedLen) {
        return env->NewFloatArray(0);
    }

    std::vector<float> spec(static_cast<size_t>(expectedLen));
    env->GetFloatArrayRegion(specInterleaved, 0, static_cast<jsize>(expectedLen), spec.data());

    const int64_t fullLen = static_cast<int64_t>(nFft) + static_cast<int64_t>(numFrames - 1) * static_cast<int64_t>(hop);
    std::vector<double> accum(static_cast<size_t>(fullLen), 0.0);
    std::vector<double> denom(static_cast<size_t>(fullLen), 0.0);
    std::vector<float> win = makeStftWindow(nFft, windowType);
    std::vector<double> winSq(static_cast<size_t>(nFft));
    for (int32_t i = 0; i < nFft; ++i) {
        const double w = static_cast<double>(win[static_cast<size_t>(i)]);
        winSq[static_cast<size_t>(i)] = w * w;
    }

    MixedRadixFft fft(nFft);
    std::vector<ComplexD> buf(static_cast<size_t>(nFft));
    const int32_t half = nFft / 2;

    for (int32_t f = 0; f < numFrames; ++f) {
        const float* src = spec.data() + static_cast<size_t>(f) * static_cast<size_t>(numBins) * 2;
        buf[0] = {static_cast<double>(src[0]), 0.0};
        for (int32_t k = 1; k < half; ++k) {
            const double re = static_cast<double>(src[k * 2]);
            const double im = static_cast<double>(src[k * 2 + 1]);
            buf[static_cast<size_t>(k)] = {re, im};
            buf[static_cast<size_t>(nFft - k)] = {re, -im};
        }
        buf[static_cast<size_t>(half)] = {static_cast<double>(src[half * 2]), 0.0};

        fft.transform(buf, true);

        const size_t base = static_cast<size_t>(static_cast<int64_t>(f) * static_cast<int64_t>(hop));
        for (int32_t i = 0; i < nFft; ++i) {
            const double w = static_cast<double>(win[static_cast<size_t>(i)]);
            accum[base + static_cast<size_t>(i)] += buf[static_cast<size_t>(i)].re * w;
            denom[base + static_cast<size_t>(i)] += winSq[static_cast<size_t>(i)];
        }
    }

    const int64_t trim = (center == JNI_TRUE) ? static_cast<int64_t>(half) : 0;
    const int64_t startIdx = std::min(trim, fullLen);
    const int64_t endIdx = std::max(startIdx, fullLen - trim);
    const int64_t naturalLen = endIdx - startIdx;
    const int64_t outLen = (targetLen > 0) ? static_cast<int64_t>(targetLen) : naturalLen;

    std::vector<float> out(static_cast<size_t>(std::max<int64_t>(0, outLen)), 0.0f);
    const int64_t copyLen = std::min(naturalLen, outLen);
    for (int64_t i = 0; i < copyLen; ++i) {
        const size_t idx = static_cast<size_t>(startIdx + i);
        const double d = denom[idx];
        out[static_cast<size_t>(i)] = (d > 1e-8) ? static_cast<float>(accum[idx] / d) : 0.0f;
    }

    jfloatArray res = env->NewFloatArray(static_cast<jsize>(out.size()));
    if (!out.empty()) {
        env->SetFloatArrayRegion(res, 0, static_cast<jsize>(out.size()), out.data());
    }
    return res;
}

/**
 * Segments notes and extracts all 5 vocal expression curves from an external neural F0 track
 * (e.g. SwiftF0 ONNX) combined with native multi-band spectral RMS from gAudioPool.
 * Returns the EXACT same packed format as nativeAnalyzeAudioToVocal.
 */
JNIEXPORT jdoubleArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeSegmentVocalFromExternalF0(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec, jdouble bpm,
    jdoubleArray f0MidiArr, jfloatArray confArr, jdouble frameDurSec, jboolean extractExpression) {
    if (!f0MidiArr || !confArr) {
        return packVocalAnalysisResult(env, VocalAnalysisCoreResult{});
    }
    const jsize nF0 = env->GetArrayLength(f0MidiArr);
    const jsize nConf = env->GetArrayLength(confArr);
    const size_t numFrames = static_cast<size_t>(std::min(nF0, nConf));
    if (numFrames < 4) {
        return packVocalAnalysisResult(env, VocalAnalysisCoreResult{});
    }

    const std::string key = jstringToStd(env, path);
    const double safeBpm = std::clamp(bpm, 40.0, 240.0);
    const double safeFrameDur = std::clamp(frameDurSec, 0.002, 0.100);
    const double spanSec = std::max(durationSec, static_cast<double>(numFrames) * safeFrameDur + 0.1);

    ExtractedVocalBands bands = extractVocalBands(key, offsetSec, spanSec);
    if (bands.rawMono.size() < 256) {
        return packVocalAnalysisResult(env, VocalAnalysisCoreResult{});
    }

    std::vector<double> rawF0Track(numFrames, -1.0);
    std::vector<float> confVec(numFrames, 0.0f);
    env->GetDoubleArrayRegion(f0MidiArr, 0, static_cast<jsize>(numFrames), rawF0Track.data());
    env->GetFloatArrayRegion(confArr, 0, static_cast<jsize>(numFrames), confVec.data());

    const double effSr = bands.effSr;
    const size_t monoLen = bands.rawMono.size();
    const size_t winLen = std::clamp<size_t>(static_cast<size_t>(std::lround(0.048 * effSr)), 256, 1536);
    const size_t halfWin = winLen / 2;

    VocalFrameFeatures feat;
    feat.numFrames = numFrames;
    feat.frameDurSec = safeFrameDur;
    feat.frameRawRms.assign(numFrames, 0.0f);
    feat.frameBpRms.assign(numFrames, 0.0f);
    feat.frameZcr.assign(numFrames, 0.0f);
    feat.frameHfRms.assign(numFrames, 0.0f);
    feat.frameFormantRms.assign(numFrames, 0.0f);
    feat.frameLowRms.assign(numFrames, 0.0f);

    for (size_t f = 0; f < numFrames; ++f) {
        const size_t center = std::min(
            monoLen - 1,
            static_cast<size_t>(std::llround((static_cast<double>(f) + 0.5) * safeFrameDur * effSr)));
        const size_t lo = (center > halfWin) ? (center - halfWin) : 0;
        const size_t hi = std::min(monoLen, lo + winLen);
        const size_t count = std::max<size_t>(1, hi - lo);

        double sumRaw = 0.0, sumBp = 0.0;
        double sumHf = 0.0, sumFmt = 0.0, sumLow = 0.0;
        for (size_t j = lo; j < hi; ++j) {
            const float xr = bands.rawMono[j];
            const float xb = bands.bpMono[j];
            const float xh = bands.hfMono[j];
            const float xf = bands.formantMono[j];
            const float xl = bands.lowMono[j];
            sumRaw += static_cast<double>(xr * xr);
            sumBp += static_cast<double>(xb * xb);
            sumHf += static_cast<double>(xh * xh);
            sumFmt += static_cast<double>(xf * xf);
            sumLow += static_cast<double>(xl * xl);
        }
        const double invC = 1.0 / static_cast<double>(count);
        feat.frameRawRms[f] = static_cast<float>(std::sqrt(sumRaw * invC));
        feat.frameBpRms[f] = static_cast<float>(std::sqrt(sumBp * invC));
        feat.frameHfRms[f] = static_cast<float>(std::sqrt(sumHf * invC));
        feat.frameFormantRms[f] = static_cast<float>(std::sqrt(sumFmt * invC));
        feat.frameLowRms[f] = static_cast<float>(std::sqrt(sumLow * invC));
    }
    finalizeVocalFeaturePercentiles(feat);

    // Map external neural confidence (0..1) into equivalent CMND aperiodicity (0..1)
    std::vector<float> frameCmnd(numFrames, 1.0f);
    for (size_t f = 0; f < numFrames; ++f) {
        const float conf = std::clamp(confVec[f], 0.0f, 1.0f);
        if (rawF0Track[f] >= 30.0 && rawF0Track[f] <= 96.0 && conf > 0.0f &&
            feat.frameBpRms[f] >= feat.rmsGate * 0.55f) {
            frameCmnd[f] = std::clamp((1.0f - conf) * 0.55f, 0.0f, 1.0f);
        } else {
            rawF0Track[f] = -1.0;
            frameCmnd[f] = 1.0f;
        }
    }

    const auto analyzed = runVocalPasses4To9(
        feat, rawF0Track, frameCmnd, safeBpm, extractExpression == JNI_TRUE);
    return packVocalAnalysisResult(env, analyzed);
}

/**
 * Continuous Singing-to-MIDI Transcriber (Vibrato & Ornament Tolerant):
 * Returns flat DoubleArray of quads: [startBeat, durationBeats, midiPitch, velocity, ...].
 */
JNIEXPORT jdoubleArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAnalyzeAudioToMidi(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec, jdouble bpm) {
    const std::string key = jstringToStd(env, path);
    const auto analyzed = runVocalAudioAnalysisInternal(key, offsetSec, durationSec, bpm, false);

    std::vector<double> packed;
    packed.reserve(analyzed.notes.size() * 4);
    for (const auto& n : analyzed.notes) {
        packed.push_back(n.startBeat);
        packed.push_back(n.durationBeats);
        packed.push_back(static_cast<double>(n.pitch));
        packed.push_back(n.velocity);
    }

    jdoubleArray out = env->NewDoubleArray(static_cast<jsize>(packed.size()));
    if (!packed.empty()) {
        env->SetDoubleArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return out;
}

/**
 * Full Singing-to-Vocal Analyzer returning notes + 5 vocal expression curves packed as:
 * [noteCount, pbCount, dynCount, breCount, tenCount, vibCount,
 *  ...notes(pitch, startBeat, durBeats, vel)...,
 *  ...pb(beat, val)..., ...dyn(beat, val)..., ...bre(beat, val)..., ...ten(beat, val)..., ...vib(beat, val)...]
 */
JNIEXPORT jdoubleArray JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeAnalyzeAudioToVocal(
    JNIEnv* env, jobject, jstring path, jdouble offsetSec, jdouble durationSec, jdouble bpm) {
    const std::string key = jstringToStd(env, path);
    const auto analyzed = runVocalAudioAnalysisInternal(key, offsetSec, durationSec, bpm, true);
    return packVocalAnalysisResult(env, analyzed);
}

static jboolean bounceOfflineWavImpl(
    JNIEnv* env, jlong handle, jstring outputPath,
    jdouble bpm, jdouble durationBeats, jint sampleRate, jint bitDepth, jdoubleArray deviceAutomation = nullptr, int tap=-1, double tailSeconds=.6) {
    auto h = fromHandle(handle);
    if (!h || !outputPath) return JNI_FALSE;
    // Optional device-parameter automation table (offline bounce): repeated
    //   [trackIndex, slotIndex, paramId, n, (beat, value) * n]
    // Values are already mapped to the parameter's real range by the caller. Before the first
    // point the manual value wins (nothing is written); after the last point the value holds.
    std::vector<double> autoData;
    if (deviceAutomation != nullptr) {
        const jsize autoLen = env->GetArrayLength(deviceAutomation);
        if (autoLen > 0) {
            autoData.resize(static_cast<size_t>(autoLen));
            env->GetDoubleArrayRegion(deviceAutomation, 0, autoLen, autoData.data());
        }
    }
    const std::vector<double>* autoPtr = autoData.empty() ? nullptr : &autoData;

    const char* pathStr = env->GetStringUTFChars(outputPath, nullptr);
    if (!pathStr) return JNI_FALSE;
    std::string outPath(pathStr);
    env->ReleaseStringUTFChars(outputPath, pathStr);

    const int32_t sr = std::clamp<int32_t>(sampleRate, 22050, 96000);
    const uint16_t bitsPerSample = (bitDepth == 32) ? 32 : ((bitDepth == 24) ? 24 : 16);
    const uint16_t audioFormat = (bitsPerSample == 32) ? 3 : 1; // 3 = IEEE Float, 1 = Linear PCM
    const double safeBpm = std::clamp(bpm, 40.0, 240.0);
    const double safeBeats = std::clamp(durationBeats, 1.0, 2400.0);
    if (!std::isfinite(bpm) || !std::isfinite(durationBeats) || !std::isfinite(tailSeconds) || tailSeconds<0 || tailSeconds>30 || !h->engine.selectOfflineTap(tap)) return JNI_FALSE;
    const int64_t programFrames=std::min<int64_t>(static_cast<int64_t>(safeBeats*60.0/safeBpm*sr),static_cast<int64_t>(sr)*600);
    const int64_t totalFrames=programFrames+static_cast<int64_t>(std::llround(tailSeconds*sr));

    h->engine.prepare(static_cast<double>(sr), 512);
    if(!h->engine.refreshMixLatency())return JNI_FALSE;
    h->engine.setBpm(safeBpm);
    h->engine.setLoopEnabled(false);
    h->engine.setMetronomeEnabled(false);
    h->engine.seekToBeat(0.0);
    h->engine.play();

    std::ofstream out(outPath, std::ios::binary);
    if (!out.is_open()) return JNI_FALSE;

    const uint16_t numChannels = 2;
    const uint16_t bytesPerSample = bitsPerSample / 8;
    const uint16_t blockAlign = numChannels * bytesPerSample;
    const uint32_t byteRate = static_cast<uint32_t>(sr) * blockAlign;
    const uint32_t dataBytes = static_cast<uint32_t>(totalFrames * blockAlign);
    const uint32_t riffSize = 36 + dataBytes;

    auto writeU32 = [&](uint32_t v) { out.write(reinterpret_cast<const char*>(&v), 4); };
    auto writeU16 = [&](uint16_t v) { out.write(reinterpret_cast<const char*>(&v), 2); };

    out.write("RIFF", 4);
    writeU32(riffSize);
    out.write("WAVE", 4);
    out.write("fmt ", 4);
    writeU32(16);
    writeU16(audioFormat);
    writeU16(numChannels);
    writeU32(static_cast<uint32_t>(sr));
    writeU32(byteRate);
    writeU16(blockAlign);
    writeU16(bitsPerSample);
    out.write("data", 4);
    writeU32(dataBytes);

    constexpr int32_t kBlock = 512;
    std::vector<float> floatBuf(kBlock * 2);
    std::vector<int16_t> pcm16Buf(kBlock * 2);
    std::vector<uint8_t> pcm24Buf(kBlock * 2 * 3);

    int64_t remaining = totalFrames;
    while (remaining > 0) {
        const auto written=totalFrames-remaining;
        if(written==programFrames)h->engine.beginOfflineTail();
        const auto untilBoundary=written<programFrames ? programFrames-written : remaining;
        const int32_t chunk=static_cast<int32_t>(std::min<int64_t>(untilBoundary,kBlock));
        if (autoPtr != nullptr) {
            const double beatNow = static_cast<double>(written) / static_cast<double>(sr) * safeBpm / 60.0;
            size_t ai = 0;
            while (ai + 4 <= autoPtr->size()) {
                const int aTrack = static_cast<int>((*autoPtr)[ai]);
                const int aSlot = static_cast<int>((*autoPtr)[ai + 1]);
                const int aParam = static_cast<int>((*autoPtr)[ai + 2]);
                const int aN = static_cast<int>((*autoPtr)[ai + 3]);
                ai += 4;
                if (aN < 0 || ai + static_cast<size_t>(aN) * 2 > autoPtr->size()) break;
                if (aN > 0) {
                    double aValue = -1.0;
                    const double firstBeat = (*autoPtr)[ai];
                    if (beatNow >= firstBeat) {
                        const double lastBeat = (*autoPtr)[ai + static_cast<size_t>(aN - 1) * 2];
                        if (beatNow >= lastBeat) {
                            aValue = (*autoPtr)[ai + static_cast<size_t>(aN - 1) * 2 + 1];
                        } else {
                            double prevBeat = firstBeat;
                            double prevVal = (*autoPtr)[ai + 1];
                            for (int k = 1; k < aN; ++k) {
                                const double b = (*autoPtr)[ai + static_cast<size_t>(k) * 2];
                                const double v = (*autoPtr)[ai + static_cast<size_t>(k) * 2 + 1];
                                if (beatNow < b) {
                                    const double span = std::max(1e-9, b - prevBeat);
                                    aValue = prevVal + (v - prevVal) * ((beatNow - prevBeat) / span);
                                    break;
                                }
                                prevBeat = b;
                                prevVal = v;
                            }
                        }
                    }
                    if (aValue >= 0.0) h->engine.setDeviceParameter(aTrack, aSlot, aParam, static_cast<float>(aValue));
                }
                ai += static_cast<size_t>(aN) * 2;
            }
        }
        h->engine.renderInterleaved(floatBuf.data(), chunk);
        const int32_t sampleCount = chunk * 2;
        if (bitsPerSample == 32) {
            out.write(reinterpret_cast<const char*>(floatBuf.data()),
                      static_cast<std::streamsize>(sampleCount) * 4);
        } else if (bitsPerSample == 24) {
            for (int32_t i = 0; i < sampleCount; ++i) {
                const double s = std::clamp(static_cast<double>(floatBuf[static_cast<size_t>(i)]), -1.0, 1.0);
                int32_t v = static_cast<int32_t>(std::llround(s * 8388607.0));
                v = std::clamp(v, -8388608, 8388607);
                const size_t o = static_cast<size_t>(i) * 3;
                pcm24Buf[o]     = static_cast<uint8_t>(v & 0xFF);
                pcm24Buf[o + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
                pcm24Buf[o + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
            }
            out.write(reinterpret_cast<const char*>(pcm24Buf.data()),
                      static_cast<std::streamsize>(sampleCount) * 3);
        } else {
            for (int32_t i = 0; i < sampleCount; ++i) {
                const float s = std::clamp(floatBuf[static_cast<size_t>(i)], -1.0f, 1.0f);
                pcm16Buf[static_cast<size_t>(i)] = static_cast<int16_t>(std::lrintf(s * 32767.0f));
            }
            out.write(reinterpret_cast<const char*>(pcm16Buf.data()),
                      static_cast<std::streamsize>(sampleCount) * 2);
        }
        remaining -= chunk;
    }

    h->engine.stop();
    out.flush();
    return out.good() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeBounceOfflineWav(
    JNIEnv* env, jobject, jlong handle, jstring outputPath,
    jdouble bpm, jdouble durationBeats, jint sampleRate) {
    return bounceOfflineWavImpl(env, handle, outputPath, bpm, durationBeats, sampleRate, 16);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeBounceMixTap(JNIEnv* env,jobject,jlong handle,jstring path,jdouble bpm,jdouble beats,jint rate,jint depth,jint tap,jdouble tail) {
    return bounceOfflineWavImpl(env,handle,path,bpm,beats,rate,depth,nullptr,tap,tail);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeBounceOfflineWavEx(
    JNIEnv* env, jobject, jlong handle, jstring outputPath,
    jdouble bpm, jdouble durationBeats, jint sampleRate, jint bitDepth) {
    return bounceOfflineWavImpl(env, handle, outputPath, bpm, durationBeats, sampleRate, bitDepth);
}

JNIEXPORT jboolean JNICALL
Java_com_irideswave_engine_IridesAudioEngine_nativeBounceOfflineWavExAuto(
    JNIEnv* env, jobject, jlong handle, jstring outputPath,
    jdouble bpm, jdouble durationBeats, jint sampleRate, jint bitDepth, jdoubleArray deviceAutomation) {
    return bounceOfflineWavImpl(env, handle, outputPath, bpm, durationBeats, sampleRate, bitDepth, deviceAutomation);
}

} // extern "C"
