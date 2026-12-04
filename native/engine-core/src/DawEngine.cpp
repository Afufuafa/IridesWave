#include "irideswave/engine/DawEngine.h"
#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/core/ScopedNoDenormals.h"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <thread>

namespace irideswave {

DawEngine::DawEngine() {
    // Default Ableton-style Return A (Stereo Delay) & Return B (Hall Reverb), wet-only
    returnFx_[0] = std::make_unique<StereoDelayNode>(true);
    returnFx_[1] = std::make_unique<SimpleReverbNode>(true);
}

void DawEngine::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 32, kMaxBlockFrames);

    transport_.prepare(sampleRate_);
    masterLimiter_.prepare(sampleRate_);
    metronome_.prepare(sampleRate_);

    for (int32_t r = 0; r < kMaxReturnBuses; ++r) {
        if (returnFx_[static_cast<size_t>(r)]) {
            returnFx_[static_cast<size_t>(r)]->prepare(sampleRate_, maxBlockFrames_);
        }
    }

    const int32_t count = trackCount_.load(std::memory_order_acquire);
    for (int32_t t = 0; t < count; ++t) {
        if (tracks_[static_cast<size_t>(t)]) {
            tracks_[static_cast<size_t>(t)]->prepare(sampleRate_, maxBlockFrames_);
        }
    }
}

void DawEngine::reset() {
    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    commandQueue_.clear();
    transport_.setPlaying(false);
    transport_.resetPosition();
    masterLimiter_.reset();
    metronome_.reset();
    transportDiscontinuity_ = true;
    smoothedCpuLoad_ = 0.0f;
    telPlaying_.store(false, std::memory_order_relaxed);
    telBeatPos_.store(0.0, std::memory_order_relaxed);
    telBar_.store(1, std::memory_order_relaxed);
    telBeatInBar_.store(1, std::memory_order_relaxed);
    telBeatPhase_.store(0.0f, std::memory_order_relaxed);
    telMasterPeakL_.store(0.0f, std::memory_order_relaxed);
    telMasterPeakR_.store(0.0f, std::memory_order_relaxed);
    telMasterRmsL_.store(0.0f, std::memory_order_relaxed);
    telMasterRmsR_.store(0.0f, std::memory_order_relaxed);
    telCpuLoadPercent_.store(0.0f, std::memory_order_relaxed);

    for (auto& fx : returnFx_) {
        if (fx) fx->reset();
    }
    const int32_t count = trackCount_.load(std::memory_order_acquire);
    for (int32_t t = 0; t < count; ++t) {
        if (tracks_[static_cast<size_t>(t)]) {
            tracks_[static_cast<size_t>(t)]->reset();
        }
    }
    audioMutedForReconfig_.store(false, std::memory_order_release);
    DeferredReclaimer::instance().collect();
}

int32_t DawEngine::addTrack(const std::string& name, uint32_t colorArgb) {
    const int32_t idx = trackCount_.load(std::memory_order_acquire);
    if (idx >= kMaxTracks) return -1;

    auto track = std::make_unique<Track>(idx);
    track->setName(name);
    track->setColorArgb(colorArgb);
    track->prepare(sampleRate_, maxBlockFrames_);
    tracks_[static_cast<size_t>(idx)] = std::move(track);
    trackCount_.store(idx + 1, std::memory_order_release);
    return idx;
}

bool DawEngine::removeTrack(int32_t trackIndex) {
    const int32_t count = trackCount_.load(std::memory_order_acquire);
    if (trackIndex < 0 || trackIndex >= count) return false;

    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    // Shift remaining tracks left while audio callback is guaranteed quiescent
    for (int32_t i = trackIndex; i < count - 1; ++i) {
        tracks_[static_cast<size_t>(i)] = std::move(tracks_[static_cast<size_t>(i + 1)]);
    }
    tracks_[static_cast<size_t>(count - 1)].reset();
    trackCount_.store(count - 1, std::memory_order_release);
    audioMutedForReconfig_.store(false, std::memory_order_release);
    DeferredReclaimer::instance().collect();
    return true;
}

void DawEngine::clearTracks() {
    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    const int32_t count = trackCount_.exchange(0, std::memory_order_acq_rel);
    for (int32_t i = 0; i < count; ++i) {
        tracks_[static_cast<size_t>(i)].reset();
    }
    commandQueue_.clear();
    transportDiscontinuity_ = true;
    audioMutedForReconfig_.store(false, std::memory_order_release);
    DeferredReclaimer::instance().collect();
}

Track* DawEngine::getTrack(int32_t trackIndex) noexcept {
    if (trackIndex < 0 || trackIndex >= trackCount_.load(std::memory_order_acquire)) return nullptr;
    return tracks_[static_cast<size_t>(trackIndex)].get();
}

const Track* DawEngine::getTrack(int32_t trackIndex) const noexcept {
    if (trackIndex < 0 || trackIndex >= trackCount_.load(std::memory_order_acquire)) return nullptr;
    return tracks_[static_cast<size_t>(trackIndex)].get();
}

AudioNode* DawEngine::getReturnFx(int32_t returnIndex) noexcept {
    if (returnIndex < 0 || returnIndex >= kMaxReturnBuses) return nullptr;
    return returnFx_[static_cast<size_t>(returnIndex)].get();
}

// ============================================================================
// Lock-Free Control API
// ============================================================================
bool DawEngine::play() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::Play;
    return commandQueue_.push(cmd);
}

bool DawEngine::stop() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::Stop;
    return commandQueue_.push(cmd);
}

bool DawEngine::setBpm(double bpm) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetBpm;
    cmd.doubleValue = bpm;
    return commandQueue_.push(cmd);
}

bool DawEngine::setGlobalQuantize(LaunchQuantize q) noexcept {
    globalQuantize_.store(q, std::memory_order_relaxed);
    EngineCommand cmd;
    cmd.type = CommandType::SetQuantize;
    cmd.paramId = static_cast<int32_t>(q);
    return commandQueue_.push(cmd);
}

bool DawEngine::launchClip(int32_t trackIndex, int32_t sceneIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::LaunchClip;
    cmd.trackIndex = trackIndex;
    cmd.sceneOrSlot = sceneIndex;
    return commandQueue_.push(cmd);
}

bool DawEngine::stopTrack(int32_t trackIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::StopTrack;
    cmd.trackIndex = trackIndex;
    return commandQueue_.push(cmd);
}

bool DawEngine::launchScene(int32_t sceneIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::LaunchScene;
    cmd.sceneOrSlot = sceneIndex;
    return commandQueue_.push(cmd);
}

bool DawEngine::stopAllClips() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::StopAllClips;
    return commandQueue_.push(cmd);
}

bool DawEngine::sendRealtimeMidi(int32_t trackIndex, const MidiEvent& ev) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::RealtimeMidi;
    cmd.trackIndex = trackIndex;
    cmd.midiEvent = ev;
    return commandQueue_.push(cmd);
}

bool DawEngine::setDeviceParameter(int32_t trackIndex, int32_t deviceSlot, int32_t paramId, float value) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetDeviceParam;
    cmd.trackIndex = trackIndex;
    cmd.sceneOrSlot = deviceSlot;
    cmd.paramId = paramId;
    cmd.floatValue = value;
    return commandQueue_.push(cmd);
}

bool DawEngine::setMasterVolume(float linearGain) noexcept {
    masterVolume_.store(std::clamp(linearGain, 0.0f, 1.5f), std::memory_order_relaxed);
    return true;
}

bool DawEngine::seekToBeat(double beat) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SeekBeat;
    cmd.doubleValue = beat;
    return commandQueue_.push(cmd);
}

bool DawEngine::setLoopEnabled(bool enabled) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetLoopEnabled;
    cmd.paramId = enabled ? 1 : 0;
    return commandQueue_.push(cmd);
}

bool DawEngine::setLoopRange(double startBeat, double endBeat) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetLoopRange;
    cmd.doubleValue = startBeat;
    cmd.doubleValue2 = endBeat;
    return commandQueue_.push(cmd);
}

bool DawEngine::setMetronomeEnabled(bool enabled) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetMetronome;
    cmd.paramId = enabled ? 1 : 0;
    return commandQueue_.push(cmd);
}

// ============================================================================
// Audio Thread Execution
// ============================================================================
void DawEngine::drainCommands() noexcept {
    const int32_t numTracks = trackCount_.load(std::memory_order_acquire);
    for (int32_t t = 0; t < numTracks; ++t) {
        liveMidiPerTrack_[static_cast<size_t>(t)].clear();
    }

    EngineCommand cmd;
    while (commandQueue_.pop(cmd)) {
        const LaunchQuantize q = globalQuantize_.load(std::memory_order_relaxed);
        switch (cmd.type) {
            case CommandType::Play:
                transport_.setPlaying(true);
                break;

            case CommandType::Stop:
                transport_.setPlaying(false);
                transportDiscontinuity_ = true;
                for (int32_t t = 0; t < numTracks; ++t) {
                    if (tracks_[static_cast<size_t>(t)]) {
                        tracks_[static_cast<size_t>(t)]->launcher().immediateStopAll(
                            liveMidiPerTrack_[static_cast<size_t>(t)]);
                        tracks_[static_cast<size_t>(t)]->arrangement().flushAllActiveNotes(
                            0, liveMidiPerTrack_[static_cast<size_t>(t)]);
                    }
                }
                break;

            case CommandType::SetBpm:
                transport_.setBpm(cmd.doubleValue);
                break;

            case CommandType::SetQuantize:
                globalQuantize_.store(static_cast<LaunchQuantize>(cmd.paramId), std::memory_order_relaxed);
                break;

            case CommandType::LaunchClip:
                if (cmd.trackIndex >= 0 && cmd.trackIndex < numTracks && tracks_[static_cast<size_t>(cmd.trackIndex)]) {
                    if (!transport_.isPlaying()) {
                        transport_.setPlaying(true);
                    }
                    tracks_[static_cast<size_t>(cmd.trackIndex)]->launcher().triggerClip(
                        cmd.sceneOrSlot, q, transport_.isPlaying());
                }
                break;

            case CommandType::StopTrack:
                if (cmd.trackIndex >= 0 && cmd.trackIndex < numTracks && tracks_[static_cast<size_t>(cmd.trackIndex)]) {
                    tracks_[static_cast<size_t>(cmd.trackIndex)]->launcher().triggerStop(
                        q, transport_.isPlaying());
                }
                break;

            case CommandType::LaunchScene: {
                const bool wasPlaying = transport_.isPlaying();
                if (!wasPlaying) {
                    transport_.setPlaying(true);
                }
                const LaunchQuantize sceneQ = wasPlaying ? q : LaunchQuantize::None;
                for (int32_t t = 0; t < numTracks; ++t) {
                    if (tracks_[static_cast<size_t>(t)]) {
                        tracks_[static_cast<size_t>(t)]->launcher().triggerClip(
                            cmd.sceneOrSlot, sceneQ, true);
                    }
                }
                break;
            }

            case CommandType::StopAllClips:
                for (int32_t t = 0; t < numTracks; ++t) {
                    if (tracks_[static_cast<size_t>(t)]) {
                        tracks_[static_cast<size_t>(t)]->launcher().triggerStop(q, transport_.isPlaying());
                    }
                }
                break;

            case CommandType::RealtimeMidi:
                if (cmd.trackIndex >= 0 && cmd.trackIndex < numTracks) {
                    liveMidiPerTrack_[static_cast<size_t>(cmd.trackIndex)].push(cmd.midiEvent);
                }
                break;

            case CommandType::SetDeviceParam:
                if (cmd.trackIndex >= 0 && cmd.trackIndex < numTracks && tracks_[static_cast<size_t>(cmd.trackIndex)]) {
                    auto dev = tracks_[static_cast<size_t>(cmd.trackIndex)]->getDevice(cmd.sceneOrSlot);
                    if (dev) {
                        dev->setParameter(cmd.paramId, cmd.floatValue);
                    }
                }
                break;

            case CommandType::SeekBeat:
                transport_.seekToBeat(cmd.doubleValue);
                transportDiscontinuity_ = true;
                for (int32_t t = 0; t < numTracks; ++t) {
                    if (tracks_[static_cast<size_t>(t)]) {
                        tracks_[static_cast<size_t>(t)]->arrangement().flushAllActiveNotes(
                            0, liveMidiPerTrack_[static_cast<size_t>(t)]);
                    }
                }
                break;

            case CommandType::SetLoopEnabled:
                transport_.setLoopEnabled(cmd.paramId != 0);
                break;

            case CommandType::SetLoopRange:
                transport_.setLoopRange(cmd.doubleValue, cmd.doubleValue2);
                break;

            case CommandType::SetMetronome:
                metronome_.setEnabled(cmd.paramId != 0);
                break;

            default:
                break;
        }
    }
}

void DawEngine::renderPlanar(float* outLeft, float* outRight, int32_t numFrames) noexcept {
    if (!outLeft || !outRight || numFrames <= 0) return;

    struct RenderGuard {
        std::atomic<int32_t>& counter;
        explicit RenderGuard(std::atomic<int32_t>& c) noexcept : counter(c) {
            counter.fetch_add(1, std::memory_order_acq_rel);
        }
        ~RenderGuard() noexcept {
            counter.fetch_sub(1, std::memory_order_acq_rel);
        }
    } guard(activeRenderCallbacks_);

    if (audioMutedForReconfig_.load(std::memory_order_acquire)) {
        std::memset(outLeft, 0, static_cast<size_t>(numFrames) * sizeof(float));
        std::memset(outRight, 0, static_cast<size_t>(numFrames) * sizeof(float));
        return;
    }

    const auto t0 = std::chrono::steady_clock::now();

    ScopedNoDenormals noDenormals;

    // Chunk large requests safely into <= kMaxBlockFrames slices (and split cleanly at loop-end boundaries)
    int32_t processed = 0;
    while (processed < numFrames) {
        int32_t chunk = std::min(numFrames - processed, kMaxBlockFrames);

        if (processed == 0) {
            drainCommands();
        } else {
            const int32_t nt = trackCount_.load(std::memory_order_acquire);
            for (int32_t t = 0; t < nt; ++t) {
                liveMidiPerTrack_[static_cast<size_t>(t)].clear();
            }
        }

        bool wrappedLoop = false;
        if (transport_.isPlaying() && transport_.isLoopEnabled()) {
            const double loopStart = transport_.getLoopStartBeat();
            const double loopEnd = transport_.getLoopEndBeat();
            if (loopEnd > loopStart + 1e-6) {
                double curBeat = transport_.getBeatPosition();
                // Defensive guard: if playhead is already at or past loopEnd (e.g. loop enabled
                // past loopEnd or floating-point rounding on prior block), wrap immediately!
                if (curBeat >= loopEnd - 1e-9) {
                    transport_.seekToBeat(loopStart);
                    transportDiscontinuity_ = true;
                    curBeat = loopStart;
                }
                const double endBeat = curBeat + transport_.samplesToBeats(static_cast<double>(chunk));
                if (endBeat >= loopEnd - 1e-9) {
                    const double remSamples = transport_.beatsToSamples(std::max(0.0, loopEnd - curBeat));
                    const int32_t toLoopEnd = std::clamp(
                        static_cast<int32_t>(std::floor(remSamples + 0.5)),
                        1, chunk);
                    chunk = toLoopEnd;
                    wrappedLoop = true;
                }
            }
        }

        const TransportSnapshot snap = transport_.beginBlock(chunk);
        const bool isDisc = transportDiscontinuity_;
        transportDiscontinuity_ = false;

        StereoBufferView masterView = masterBuffer_.view(chunk);
        masterView.clear();

        StereoBufferView returnViews[kMaxReturnBuses];
        for (int32_t r = 0; r < kMaxReturnBuses; ++r) {
            returnViews[r] = returnBuffers_[static_cast<size_t>(r)].view(chunk);
            returnViews[r].clear();
        }

        const int32_t numTracks = trackCount_.load(std::memory_order_acquire);
        bool anySolo = false;
        for (int32_t t = 0; t < numTracks; ++t) {
            if (tracks_[static_cast<size_t>(t)] && tracks_[static_cast<size_t>(t)]->isSolo()) {
                anySolo = true;
                break;
            }
        }

        // Process all active tracks
        for (int32_t t = 0; t < numTracks; ++t) {
            Track* track = tracks_[static_cast<size_t>(t)].get();
            if (!track) continue;
            track->processBlock(snap, transport_, chunk, anySolo, isDisc,
                                &liveMidiPerTrack_[static_cast<size_t>(t)],
                                masterView, returnViews, kMaxReturnBuses);
        }

        // Process Return FX buses & sum into Master
        ProcessContext returnCtx;
        returnCtx.sampleRate = snap.sampleRate;
        returnCtx.bpm = snap.bpm;
        returnCtx.numFrames = chunk;
        returnCtx.transportPlaying = snap.playing;
        returnCtx.beatPosition = snap.beatPosition;

        for (int32_t r = 0; r < kMaxReturnBuses; ++r) {
            auto& fx = returnFx_[static_cast<size_t>(r)];
            if (fx && !fx->isBypassed()) {
                fx->process(returnViews[r], returnCtx);
                returnViews[r].sanitize();
                const float g = returnGains_[static_cast<size_t>(r)];
                masterView.addFrom(returnViews[r], g, g);
            }
        }

        // Optional built-in Metronome click on master bus
        metronome_.processBlock(masterView, snap.playing, snap.beatPosition, snap.blockEndBeat, snap.timeSigNumerator);

        // Master bus soft limiter + DC blocker
        masterLimiter_.process(masterView, masterVolume_.load(std::memory_order_relaxed));

        // Copy to caller planar outputs & compute master meters
        float peakL = 0.0f, peakR = 0.0f;
        float sumSqL = 0.0f, sumSqR = 0.0f;
        for (int32_t i = 0; i < chunk; ++i) {
            const float l = masterView.left[i];
            const float r = masterView.right[i];
            outLeft[processed + i]  = l;
            outRight[processed + i] = r;
            peakL = std::max(peakL, std::fabs(l));
            peakR = std::max(peakR, std::fabs(r));
            sumSqL += l * l;
            sumSqR += r * r;
        }

        const float invN = 1.0f / static_cast<float>(chunk);
        telPlaying_.store(snap.playing, std::memory_order_relaxed);
        telBpm_.store(snap.bpm, std::memory_order_relaxed);
        telBeatPos_.store(snap.beatPosition, std::memory_order_relaxed);
        telBar_.store(snap.bar, std::memory_order_relaxed);
        telBeatInBar_.store(snap.beatInBar, std::memory_order_relaxed);
        telBeatPhase_.store(snap.beatPhase, std::memory_order_relaxed);
        telLoopEnabled_.store(transport_.isLoopEnabled(), std::memory_order_relaxed);
        telLoopStart_.store(transport_.getLoopStartBeat(), std::memory_order_relaxed);
        telLoopEnd_.store(transport_.getLoopEndBeat(), std::memory_order_relaxed);
        telMetronome_.store(metronome_.isEnabled(), std::memory_order_relaxed);
        telMasterPeakL_.store(peakL, std::memory_order_relaxed);
        telMasterPeakR_.store(peakR, std::memory_order_relaxed);
        telMasterRmsL_.store(std::sqrt(sumSqL * invN), std::memory_order_relaxed);
        telMasterRmsR_.store(std::sqrt(sumSqR * invN), std::memory_order_relaxed);

        transport_.endBlock(chunk);
        if (wrappedLoop ||
            (transport_.isPlaying() && transport_.isLoopEnabled() &&
             transport_.getLoopEndBeat() > transport_.getLoopStartBeat() + 1e-6 &&
             transport_.getBeatPosition() >= transport_.getLoopEndBeat() - 1e-9)) {
            transport_.seekToBeat(transport_.getLoopStartBeat());
            transportDiscontinuity_ = true;
        }
        processed += chunk;
    }

    if (sampleRate_ > 0.0) {
        const auto t1 = std::chrono::steady_clock::now();
        const double elapsedSec = std::chrono::duration<double>(t1 - t0).count();
        const double budgetSec = static_cast<double>(numFrames) / std::max(8000.0, sampleRate_);
        const float instantPct = static_cast<float>(std::clamp((elapsedSec / budgetSec) * 100.0, 0.0, 100.0));
        const float alpha = (instantPct > smoothedCpuLoad_) ? 0.22f : 0.06f;
        smoothedCpuLoad_ += alpha * (instantPct - smoothedCpuLoad_);
        telCpuLoadPercent_.store(smoothedCpuLoad_, std::memory_order_relaxed);
    }
}

void DawEngine::renderInterleaved(float* outInterleavedStereo, int32_t numFrames) noexcept {
    if (!outInterleavedStereo || numFrames <= 0) return;

    float leftTmp[kMaxBlockFrames];
    float rightTmp[kMaxBlockFrames];

    int32_t processed = 0;
    while (processed < numFrames) {
        const int32_t chunk = std::min(numFrames - processed, kMaxBlockFrames);
        renderPlanar(leftTmp, rightTmp, chunk);
        for (int32_t i = 0; i < chunk; ++i) {
            outInterleavedStereo[(processed + i) * 2]     = leftTmp[i];
            outInterleavedStereo[(processed + i) * 2 + 1] = rightTmp[i];
        }
        processed += chunk;
    }
}

// ============================================================================
// Telemetry Polling
// ============================================================================
EngineTelemetry DawEngine::getTelemetry() const noexcept {
    EngineTelemetry t;
    t.playing = telPlaying_.load(std::memory_order_relaxed);
    t.bpm = telBpm_.load(std::memory_order_relaxed);
    t.beatPosition = telBeatPos_.load(std::memory_order_relaxed);
    t.bar = telBar_.load(std::memory_order_relaxed);
    t.beatInBar = telBeatInBar_.load(std::memory_order_relaxed);
    t.beatPhase = telBeatPhase_.load(std::memory_order_relaxed);
    t.loopEnabled = telLoopEnabled_.load(std::memory_order_relaxed);
    t.loopStartBeat = telLoopStart_.load(std::memory_order_relaxed);
    t.loopEndBeat = telLoopEnd_.load(std::memory_order_relaxed);
    t.metronomeEnabled = telMetronome_.load(std::memory_order_relaxed);
    t.quantize = globalQuantize_.load(std::memory_order_relaxed);
    t.masterMeter = MeterValues{
        telMasterPeakL_.load(std::memory_order_relaxed),
        telMasterPeakR_.load(std::memory_order_relaxed),
        telMasterRmsL_.load(std::memory_order_relaxed),
        telMasterRmsR_.load(std::memory_order_relaxed)
    };
    t.cpuLoadApprox = telCpuLoadPercent_.load(std::memory_order_relaxed);
    return t;
}

ClipPlayState DawEngine::getClipState(int32_t trackIndex, int32_t sceneIndex) const noexcept {
    const Track* track = getTrack(trackIndex);
    if (!track) return ClipPlayState::Empty;
    return track->launcher().getSlotState(sceneIndex);
}

float DawEngine::getTrackClipPhase(int32_t trackIndex) const noexcept {
    const Track* track = getTrack(trackIndex);
    if (!track) return 0.0f;
    return track->launcher().getClipPhaseNormalized();
}

MeterValues DawEngine::getTrackMeter(int32_t trackIndex) const noexcept {
    const Track* track = getTrack(trackIndex);
    if (!track) return {};
    return track->getMeterValues();
}

} // namespace irideswave
