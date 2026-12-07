#include "irideswave/engine/DawEngine.h"
#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/core/ScopedNoDenormals.h"
#include <algorithm>
#include <chrono>
#include <cmath>
#include <thread>

namespace irideswave {

DawEngine::DawEngine() {
    tracks_.resize(static_cast<size_t>(kInitialTrackCapacity));
    liveMidiPerTrack_.resize(static_cast<size_t>(kInitialTrackCapacity));
    // Default Ableton-style Return A (Stereo Delay) & Return B (Hall Reverb), wet-only
    returnFx_[0] = std::make_unique<StereoDelayNode>(true);
    returnFx_[1] = std::make_unique<SimpleReverbNode>(true);
}

DawEngine::~DawEngine() {
    std::lock_guard<std::mutex> lifecycleLock(workerLifecycleMutex_);
    parallelWorkersActive_.store(false, std::memory_order_release);
    workerShutdown_.store(true, std::memory_order_release);
    {
        std::lock_guard<std::mutex> cvLock(workerCvMutex_);
        workerCv_.notify_all();
    }
    for (auto& w : workers_) {
        if (w.joinable()) {
            w.join();
        }
    }
    workers_.clear();
}

void DawEngine::setParallelProcessingEnabled(bool enabled) {
    std::lock_guard<std::mutex> lifecycleLock(workerLifecycleMutex_);
    if (!enabled) {
        parallelWorkersActive_.store(false, std::memory_order_release);
        return;
    }
    if (workers_.empty()) {
        workerShutdown_.store(false, std::memory_order_release);
        workers_.reserve(kNumParallelWorkers);
        for (size_t i = 0; i < kNumParallelWorkers; ++i) {
            workers_.emplace_back([this]() { workerLoop(); });
        }
    }
    parallelWorkersActive_.store(true, std::memory_order_release);
}

void DawEngine::processJobSlotTracks(ParallelJobSlot& slot) noexcept {
    const int32_t numTracks = slot.numTracks;
    for (;;) {
        const int32_t t = slot.nextTrackIndex.fetch_add(1, std::memory_order_acq_rel);
        if (t >= numTracks) break;
        Track* track = tracks_[static_cast<size_t>(t)].get();
        if (track) {
            track->processDspOnly(slot.snap, transport_, slot.chunk,
                                  slot.anySolo, slot.isDisc,
                                  &liveMidiPerTrack_[static_cast<size_t>(t)]);
        }
        slot.remainingTracks.fetch_sub(1, std::memory_order_release);
    }
}

void DawEngine::workerLoop() noexcept {
    ScopedNoDenormals noDenormals;
    uint64_t lastSeen = 0;
    bool lastWasPlaying = false;

    while (!workerShutdown_.load(std::memory_order_acquire)) {
        uint64_t pub = publishedJob_.load(std::memory_order_acquire);
        if (pub == lastSeen) {
            if (lastWasPlaying) {
                const auto spinEnd = std::chrono::steady_clock::now() + std::chrono::microseconds(50);
                while (pub == lastSeen && !workerShutdown_.load(std::memory_order_acquire)) {
                    std::this_thread::yield();
                    pub = publishedJob_.load(std::memory_order_acquire);
                    if (pub != lastSeen) break;
                    if (std::chrono::steady_clock::now() >= spinEnd) break;
                }
            }
            if (pub == lastSeen && !workerShutdown_.load(std::memory_order_acquire)) {
                sleepingWorkers_.fetch_add(1, std::memory_order_seq_cst);
                {
                    std::unique_lock<std::mutex> lock(workerCvMutex_);
                    workerCv_.wait(lock, [&]() {
                        return workerShutdown_.load(std::memory_order_seq_cst) ||
                               publishedJob_.load(std::memory_order_seq_cst) != lastSeen;
                    });
                }
                sleepingWorkers_.fetch_sub(1, std::memory_order_seq_cst);
                if (workerShutdown_.load(std::memory_order_acquire)) break;
                pub = publishedJob_.load(std::memory_order_acquire);
                if (sleepingWorkers_.load(std::memory_order_seq_cst) > 0) {
                    workerCv_.notify_all();
                }
            }
        }

        if (workerShutdown_.load(std::memory_order_acquire)) break;
        if (pub == lastSeen) continue;

        lastSeen = pub;
        const uint64_t gen = pub >> 3;
        const size_t slotIdx = static_cast<size_t>(pub & (kParallelJobSlots - 1));
        auto& slot = jobSlots_[slotIdx];

        slot.activeReaders.fetch_add(1, std::memory_order_seq_cst);
        if (slot.generation.load(std::memory_order_seq_cst) == gen) {
            lastWasPlaying = slot.snap.playing;
            processJobSlotTracks(slot);
        }
        slot.activeReaders.fetch_sub(1, std::memory_order_release);
    }
}

bool DawEngine::dispatchParallelTracks(const TransportSnapshot& snap,
                                       int32_t chunk,
                                       bool anySolo,
                                       bool isDisc,
                                       int32_t numTracks) noexcept {
    const uint64_t gen = nextJobGeneration_++;
    const size_t startIdx = static_cast<size_t>(gen & (kParallelJobSlots - 1));
    size_t chosenSlot = kParallelJobSlots;
    for (size_t attempt = 0; attempt < kParallelJobSlots; ++attempt) {
        const size_t idx = (startIdx + attempt) & (kParallelJobSlots - 1);
        auto& candidate = jobSlots_[idx];
        candidate.generation.store(0, std::memory_order_seq_cst);
        if (candidate.activeReaders.load(std::memory_order_seq_cst) == 0) {
            chosenSlot = idx;
            break;
        }
    }
    if (chosenSlot >= kParallelJobSlots) {
        return false;
    }

    auto& slot = jobSlots_[chosenSlot];
    slot.snap = snap;
    slot.chunk = chunk;
    slot.anySolo = anySolo;
    slot.isDisc = isDisc;
    slot.numTracks = numTracks;
    slot.nextTrackIndex.store(0, std::memory_order_relaxed);
    slot.remainingTracks.store(numTracks, std::memory_order_relaxed);
    slot.generation.store(gen, std::memory_order_release);

    publishedJob_.store((gen << 3) | static_cast<uint64_t>(chosenSlot), std::memory_order_seq_cst);
    if (sleepingWorkers_.load(std::memory_order_seq_cst) > 0) {
        std::unique_lock<std::mutex> lock(workerCvMutex_, std::try_to_lock);
        workerCv_.notify_all();
    }

    // Audio thread participates directly in stealing tracks so it never sits idle
    processJobSlotTracks(slot);

    while (slot.remainingTracks.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    slot.generation.store(0, std::memory_order_release);
    return true;
}

void DawEngine::prepare(double sampleRate, int32_t maxBlockFrames) {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 32, kMaxBlockFrames);

    transport_.prepare(sampleRate_);
    masterLimiter_.prepare(sampleRate_);
    metronome_.prepare(sampleRate_);

    for (int32_t r = 0; r < kMaxReturnBuses; ++r) {
        returnIdleSamples_[static_cast<size_t>(r)] = 0;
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
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    while (commandPushLock_.test_and_set(std::memory_order_acquire)) {}
    commandQueue_.clear();
    commandPushLock_.clear(std::memory_order_release);
    transport_.setPlaying(false);
    transport_.resetPosition();
    masterLimiter_.reset();
    metronome_.reset();
    transportDiscontinuity_ = true;
    smoothedCpuLoad_ = 0.0f;
    parallelTailSamples_ = 0;
    returnIdleSamples_.fill(0);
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
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    const int32_t idx = trackCount_.load(std::memory_order_acquire);

    auto track = std::make_unique<Track>(idx);
    track->setName(name);
    track->setColorArgb(colorArgb);
    track->prepare(sampleRate_, maxBlockFrames_);

    if (static_cast<size_t>(idx) >= tracks_.size()) {
        // Dynamically grow track & live-MIDI tables while audio callback is guaranteed quiescent
        const size_t newCap = std::max<size_t>(
            tracks_.size() * 2,
            static_cast<size_t>(idx) + 32
        );
        audioMutedForReconfig_.store(true, std::memory_order_release);
        while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
            std::this_thread::yield();
        }
        tracks_.resize(newCap);
        liveMidiPerTrack_.resize(newCap);
        tracks_[static_cast<size_t>(idx)] = std::move(track);
        trackCount_.store(idx + 1, std::memory_order_release);
        audioMutedForReconfig_.store(false, std::memory_order_release);
        return idx;
    }

    tracks_[static_cast<size_t>(idx)] = std::move(track);
    trackCount_.store(idx + 1, std::memory_order_release);
    return idx;
}

bool DawEngine::removeTrack(int32_t trackIndex) {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    const int32_t count = trackCount_.load(std::memory_order_acquire);
    if (trackIndex < 0 || trackIndex >= count) return false;

    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    // Shift remaining tracks left while audio callback is guaranteed quiescent
    for (int32_t i = trackIndex; i < count - 1; ++i) {
        tracks_[static_cast<size_t>(i)] = std::move(tracks_[static_cast<size_t>(i + 1)]);
        if (tracks_[static_cast<size_t>(i)]) {
            tracks_[static_cast<size_t>(i)]->setIndex(i);
        }
    }
    tracks_[static_cast<size_t>(count - 1)].reset();
    trackCount_.store(count - 1, std::memory_order_release);
    audioMutedForReconfig_.store(false, std::memory_order_release);
    DeferredReclaimer::instance().collect();
    return true;
}

void DawEngine::clearTracks() {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    const int32_t count = trackCount_.exchange(0, std::memory_order_acq_rel);
    for (int32_t i = 0; i < count; ++i) {
        tracks_[static_cast<size_t>(i)].reset();
    }
    while (commandPushLock_.test_and_set(std::memory_order_acquire)) {}
    commandQueue_.clear();
    commandPushLock_.clear(std::memory_order_release);
    transportDiscontinuity_ = true;
    audioMutedForReconfig_.store(false, std::memory_order_release);
    DeferredReclaimer::instance().collect();
}

bool DawEngine::removeDeviceQuiesced(
    int32_t trackIndex,
    int32_t deviceSlot,
    const std::function<void(const std::shared_ptr<AudioNode>&)>& beforeRelease) {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    const int32_t count = trackCount_.load(std::memory_order_acquire);
    if (trackIndex < 0 || trackIndex >= count || static_cast<size_t>(trackIndex) >= tracks_.size()) {
        return false;
    }
    Track* track = tracks_[static_cast<size_t>(trackIndex)].get();
    if (!track) return false;
    auto existing = track->getDevice(deviceSlot);
    if (!existing) return false;

    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    if (beforeRelease) {
        beforeRelease(existing);
    }
    existing.reset();
    track->removeDevice(deviceSlot);
    DeferredReclaimer::instance().collect();
    audioMutedForReconfig_.store(false, std::memory_order_release);
    return true;
}

void DawEngine::forEachDeviceQuiesced(
    const std::function<void(const std::shared_ptr<AudioNode>&)>& fn,
    int32_t onlyTrackIndex) {
    if (!fn) return;
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    const int32_t count = trackCount_.load(std::memory_order_acquire);
    audioMutedForReconfig_.store(true, std::memory_order_release);
    while (activeRenderCallbacks_.load(std::memory_order_acquire) > 0) {
        std::this_thread::yield();
    }
    const int32_t startIdx = (onlyTrackIndex >= 0) ? onlyTrackIndex : 0;
    const int32_t endIdx = (onlyTrackIndex >= 0) ? std::min(onlyTrackIndex + 1, count) : count;
    for (int32_t t = startIdx; t < endIdx; ++t) {
        if (static_cast<size_t>(t) >= tracks_.size()) break;
        Track* track = tracks_[static_cast<size_t>(t)].get();
        if (!track) continue;
        for (int32_t s = 0; s < kMaxDevicesPerTrack; ++s) {
            if (auto dev = track->getDevice(s)) {
                fn(dev);
            }
        }
    }
    audioMutedForReconfig_.store(false, std::memory_order_release);
}

Track* DawEngine::getTrack(int32_t trackIndex) noexcept {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    if (trackIndex < 0 || trackIndex >= trackCount_.load(std::memory_order_acquire)) return nullptr;
    if (static_cast<size_t>(trackIndex) >= tracks_.size()) return nullptr;
    return tracks_[static_cast<size_t>(trackIndex)].get();
}

const Track* DawEngine::getTrack(int32_t trackIndex) const noexcept {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    if (trackIndex < 0 || trackIndex >= trackCount_.load(std::memory_order_acquire)) return nullptr;
    if (static_cast<size_t>(trackIndex) >= tracks_.size()) return nullptr;
    return tracks_[static_cast<size_t>(trackIndex)].get();
}

AudioNode* DawEngine::getReturnFx(int32_t returnIndex) noexcept {
    if (returnIndex < 0 || returnIndex >= kMaxReturnBuses) return nullptr;
    return returnFx_[static_cast<size_t>(returnIndex)].get();
}

// ============================================================================
// Lock-Free Control API
// ============================================================================
bool DawEngine::pushCommand(const EngineCommand& cmd) noexcept {
    while (commandPushLock_.test_and_set(std::memory_order_acquire)) {
        // Brief producer-side spinlock so UI & MIDI Binder threads can push safely;
        // audio thread consumer (drainCommands) remains 100% wait-free.
    }
    const bool ok = commandQueue_.push(cmd);
    commandPushLock_.clear(std::memory_order_release);
    return ok;
}

bool DawEngine::play() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::Play;
    return pushCommand(cmd);
}

bool DawEngine::stop() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::Stop;
    return pushCommand(cmd);
}

bool DawEngine::setBpm(double bpm) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetBpm;
    cmd.doubleValue = bpm;
    return pushCommand(cmd);
}

bool DawEngine::setGlobalQuantize(LaunchQuantize q) noexcept {
    globalQuantize_.store(q, std::memory_order_relaxed);
    EngineCommand cmd;
    cmd.type = CommandType::SetQuantize;
    cmd.paramId = static_cast<int32_t>(q);
    return pushCommand(cmd);
}

bool DawEngine::launchClip(int32_t trackIndex, int32_t sceneIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::LaunchClip;
    cmd.trackIndex = trackIndex;
    cmd.sceneOrSlot = sceneIndex;
    return pushCommand(cmd);
}

bool DawEngine::stopTrack(int32_t trackIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::StopTrack;
    cmd.trackIndex = trackIndex;
    return pushCommand(cmd);
}

bool DawEngine::launchScene(int32_t sceneIndex) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::LaunchScene;
    cmd.sceneOrSlot = sceneIndex;
    return pushCommand(cmd);
}

bool DawEngine::stopAllClips() noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::StopAllClips;
    return pushCommand(cmd);
}

bool DawEngine::sendRealtimeMidi(int32_t trackIndex, const MidiEvent& ev) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::RealtimeMidi;
    cmd.trackIndex = trackIndex;
    cmd.midiEvent = ev;
    return pushCommand(cmd);
}

bool DawEngine::setDeviceParameter(int32_t trackIndex, int32_t deviceSlot, int32_t paramId, float value) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetDeviceParam;
    cmd.trackIndex = trackIndex;
    cmd.sceneOrSlot = deviceSlot;
    cmd.paramId = paramId;
    cmd.floatValue = value;
    return pushCommand(cmd);
}

bool DawEngine::setMasterVolume(float linearGain) noexcept {
    masterVolume_.store(std::clamp(linearGain, 0.0f, 1.5f), std::memory_order_relaxed);
    return true;
}

bool DawEngine::seekToBeat(double beat) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SeekBeat;
    cmd.doubleValue = beat;
    return pushCommand(cmd);
}

bool DawEngine::setLoopEnabled(bool enabled) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetLoopEnabled;
    cmd.paramId = enabled ? 1 : 0;
    return pushCommand(cmd);
}

bool DawEngine::setLoopRange(double startBeat, double endBeat) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetLoopRange;
    cmd.doubleValue = startBeat;
    cmd.doubleValue2 = endBeat;
    return pushCommand(cmd);
}

bool DawEngine::setMetronomeEnabled(bool enabled) noexcept {
    EngineCommand cmd;
    cmd.type = CommandType::SetMetronome;
    cmd.paramId = enabled ? 1 : 0;
    return pushCommand(cmd);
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
                    auto* track = tracks_[static_cast<size_t>(t)].get();
                    if (track) {
                        auto& midiBuf = liveMidiPerTrack_[static_cast<size_t>(t)];
                        track->launcher().immediateStopAll(midiBuf);
                        track->arrangement().flushAllActiveNotes(0, midiBuf);
                        auto slot0 = track->getDevice(0);
                        if (slot0 && slot0->getKind() == NodeKind::Instrument) {
                            midiBuf.push(MidiEvent::cc(0, 0, 64, 0.0f));  // Sustain Off
                            midiBuf.push(MidiEvent::cc(0, 0, 123, 0.0f)); // All Notes Off
                        }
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
                    tracks_[static_cast<size_t>(cmd.trackIndex)]->setDeviceParameter(
                        cmd.sceneOrSlot, cmd.paramId, cmd.floatValue);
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
        if (transport_.isPlaying() && transport_.isLoopEnabled() &&
            !recordingActive_.load(std::memory_order_relaxed)) {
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

        int32_t audibleTrackCount = 0;
        bool anyLiveMidi = false;
        for (int32_t t = 0; t < numTracks; ++t) {
            Track* track = tracks_[static_cast<size_t>(t)].get();
            if (track && track->isAudible(anySolo)) {
                ++audibleTrackCount;
            }
            if (liveMidiPerTrack_[static_cast<size_t>(t)].count > 0) {
                anyLiveMidi = true;
            }
        }
        if (snap.playing || anyLiveMidi) {
            parallelTailSamples_ = static_cast<int32_t>(std::max(8000.0, snap.sampleRate));
        } else if (parallelTailSamples_ > 0) {
            parallelTailSamples_ = std::max(0, parallelTailSamples_ - chunk);
        }

        // Process all active tracks (parallel worker pool when >= 2 audible tracks and active)
        const bool useParallel = parallelWorkersActive_.load(std::memory_order_acquire) &&
                                 numTracks >= 2 &&
                                 audibleTrackCount >= 2 &&
                                 (snap.playing || anyLiveMidi || parallelTailSamples_ > 0);
        if (useParallel && dispatchParallelTracks(snap, chunk, anySolo, isDisc, numTracks)) {
            for (int32_t t = 0; t < numTracks; ++t) {
                Track* track = tracks_[static_cast<size_t>(t)].get();
                if (!track) continue;
                track->mixToBuses(chunk, masterView, returnViews, kMaxReturnBuses);
            }
        } else {
            for (int32_t t = 0; t < numTracks; ++t) {
                Track* track = tracks_[static_cast<size_t>(t)].get();
                if (!track) continue;
                track->processBlock(snap, transport_, chunk, anySolo, isDisc,
                                    &liveMidiPerTrack_[static_cast<size_t>(t)],
                                    masterView, returnViews, kMaxReturnBuses);
            }
        }

        // Process Return FX buses & sum into Master (with idle auto-skip when stopped & silent > 1.0s)
        ProcessContext returnCtx;
        returnCtx.sampleRate = snap.sampleRate;
        returnCtx.bpm = snap.bpm;
        returnCtx.numFrames = chunk;
        returnCtx.transportPlaying = snap.playing;
        returnCtx.beatPosition = snap.beatPosition;

        const int32_t returnIdleThreshold = static_cast<int32_t>(std::max(8000.0, snap.sampleRate));
        for (int32_t r = 0; r < kMaxReturnBuses; ++r) {
            auto& fx = returnFx_[static_cast<size_t>(r)];
            if (fx && !fx->isBypassed()) {
                float inPeak = 0.0f;
                for (int32_t i = 0; i < chunk; ++i) {
                    const float aL = std::fabs(returnViews[r].left[i]);
                    const float aR = std::fabs(returnViews[r].right[i]);
                    if (aL > inPeak) inPeak = aL;
                    if (aR > inPeak) inPeak = aR;
                }
                if (snap.playing || inPeak >= 1e-5f) {
                    returnIdleSamples_[static_cast<size_t>(r)] = 0;
                } else if (returnIdleSamples_[static_cast<size_t>(r)] >= returnIdleThreshold) {
                    continue;
                }

                fx->process(returnViews[r], returnCtx);
                returnViews[r].sanitize();

                float outPeak = 0.0f;
                for (int32_t i = 0; i < chunk; ++i) {
                    const float aL = std::fabs(returnViews[r].left[i]);
                    const float aR = std::fabs(returnViews[r].right[i]);
                    if (aL > outPeak) outPeak = aL;
                    if (aR > outPeak) outPeak = aR;
                }
                if (!snap.playing && inPeak < 1e-5f && outPeak < 1e-5f) {
                    returnIdleSamples_[static_cast<size_t>(r)] = std::min(
                        returnIdleThreshold,
                        returnIdleSamples_[static_cast<size_t>(r)] + chunk);
                } else {
                    returnIdleSamples_[static_cast<size_t>(r)] = 0;
                }

                if (outPeak > 0.0f) {
                    const float g = returnGains_[static_cast<size_t>(r)];
                    masterView.addFrom(returnViews[r], g, g);
                }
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
        if (!recordingActive_.load(std::memory_order_relaxed) &&
            (wrappedLoop ||
             (transport_.isPlaying() && transport_.isLoopEnabled() &&
              transport_.getLoopEndBeat() > transport_.getLoopStartBeat() + 1e-6 &&
              transport_.getBeatPosition() >= transport_.getLoopEndBeat() - 1e-9))) {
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

void DawEngine::copyTrackMeters(std::vector<MeterValues>& out) const {
    std::lock_guard<std::mutex> tableLock(trackTableMutex_);
    const int32_t count = std::min<int32_t>(
        trackCount_.load(std::memory_order_acquire),
        static_cast<int32_t>(tracks_.size())
    );
    out.resize(static_cast<size_t>(std::max(0, count)));
    for (int32_t t = 0; t < count; ++t) {
        const Track* trk = tracks_[static_cast<size_t>(t)].get();
        out[static_cast<size_t>(t)] = trk ? trk->getMeterValues() : MeterValues{};
    }
}

} // namespace irideswave
