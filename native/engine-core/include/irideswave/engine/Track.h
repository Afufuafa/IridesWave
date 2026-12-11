#pragma once
#include "irideswave/engine/MixLane.h"

#include <array>
#include <atomic>
#include <memory>
#include <string>
#include <vector>
#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/core/Types.h"
#include "irideswave/dsp/AudioNode.h"
#include "irideswave/midi/UmpEvent.h"
#include "irideswave/sequencer/ArrangementPlayer.h"
#include "irideswave/sequencer/SessionLauncher.h"

namespace irideswave {

/**
 * Immutable stereo PCM audio clip placed on a Track's arrangement timeline.
 * Swapped atomically via shared_ptr so the audio thread stays 100% lock-free.
 */
struct FlexMarkerData {
    double sourceSec{0.0};
    double targetBeat{0.0};
};

struct AudioClipData {
    double startBeat{0.0};
    double lengthBeats{4.0};
    double sourceOffsetSec{0.0};
    double sampleRate{kDefaultSampleRate};
    float gain{1.0f};
    double fadeInBeats{0.0};
    double fadeOutBeats{0.0};
    float fadeInCurve{0.0f};   // -1.0 concave .. 0.0 linear .. +1.0 convex/equal-power
    float fadeOutCurve{0.0f};
    bool flexEnabled{false};
    int32_t flexMode{0}; // 0=BEAT_SLICE, 1=TONAL_SMOOTH, 2=VOCAL_STUDIO, 3=REPITCH
    double flexOriginalBpm{120.0};
    float flexPitchSemitones{0.0f};
    std::vector<FlexMarkerData> flexMarkers;
    std::shared_ptr<const std::vector<int16_t>> left;
    std::shared_ptr<const std::vector<int16_t>> right;
};

struct PitchAutomationPoint {
    double songBeat{0.0};
    float bipolarBend{0.0f}; // [-1.0 .. +1.0] mapped to +/- 12 semitones
    bool isEndBoundary{false};
};

struct TrackAutomationPoint {
    double songBeat{0.0};
    float value{0.5f}; // normalized [0.0 .. 1.0]
    bool isEndBoundary{false};
};

/**
 * Song-timeline automation lanes for ordinary non-vocal track/clip parameters:
 *   0 = CLIP_GAIN       (0..1 -> 0.0x .. 2.0x track clip gain multiplier, 0.5 = 1.0x unity)
 *   1 = PAN             (0..1 -> -1.0 .. +1.0 stereo pan, 0.5 = center)
 *   2 = FILTER_CUTOFF   (0..1 -> device cutoff/brightness param, or track fallback SVF lowpass)
 *   3 = FILTER_RESO     (0..1 -> device resonance param, or track fallback SVF resonance)
 *   4 = WAVETABLE_MORPH (0..1 -> wavetable morph / FM index / vowel / matched timbre param)
 *   5 = SEND_DELAY      (0..1 -> Return A delay send level)
 *   6 = SEND_REVERB     (0..1 -> Return B reverb send level)
 */
struct TrackAutomationSet {
    static constexpr size_t kLaneCount = 7;
    enum Lane : size_t {
        kClipGain       = 0,
        kPan            = 1,
        kFilterCutoff   = 2,
        kFilterReso     = 3,
        kWavetableMorph = 4,
        kSendDelay      = 5,
        kSendReverb     = 6
    };

    std::array<std::vector<TrackAutomationPoint>, kLaneCount> lanes{};

    // Clip-scoped automation sampling: active only within [clipStart, clipEnd) segments;
    // outside any automated clip (before first point, in gaps after clip end, or past last clip end),
    // returns false so the track cleanly restores its baseline parameter!
    bool sampleLane(size_t laneIdx, double songBeat, float& outVal) const noexcept {
        if (laneIdx >= kLaneCount) return false;
        const auto& pts = lanes[laneIdx];
        if (pts.empty()) return false;
        if (songBeat < pts.front().songBeat - 1e-9) {
            return false;
        }
        if (songBeat >= pts.back().songBeat - 1e-9) {
            // If the last point is a clip-end boundary sentinel (or past clip end), clip automation ended -> restore baseline!
            if (pts.back().isEndBoundary) {
                return false;
            }
            outVal = pts.back().value;
            return true;
        }
        size_t lo = 0;
        size_t hi = pts.size() - 1;
        while (lo + 1 < hi) {
            const size_t mid = lo + ((hi - lo) >> 1);
            if (pts[mid].songBeat <= songBeat) lo = mid;
            else hi = mid;
        }
        const auto& a = pts[lo];
        const auto& b = pts[hi];
        // A clip end-boundary sentinel followed by a later clip's start point represents an unautomated gap between clips.
        if (a.isEndBoundary && !b.isEndBoundary) {
            return false;
        }
        const double span = b.songBeat - a.songBeat;
        if (span <= 1e-6) {
            outVal = b.value;
            return true;
        }
        const float t = static_cast<float>(std::clamp((songBeat - a.songBeat) / span, 0.0, 1.0));
        outVal = a.value + (b.value - a.value) * t;
        return true;
    }
};

using AudioClipListPtr = std::shared_ptr<const std::vector<AudioClipData>>;
using PitchAutomationPtr = std::shared_ptr<const std::vector<PitchAutomationPoint>>;
using TrackAutomationPtr = std::shared_ptr<const TrackAutomationSet>;

/**
 * Single DAW Track modeled after Ableton Live:
 *   [ArrangementPlayer / SessionLauncher / Live MIDI In / Audio Clips]
 *        -> [Device 0: Instrument (or Audio Input)]
 *        -> [Device 1..N-1: Audio FX Chain]
 *        -> [Volume / Pan / Mute / Solo]
 *        -> [Pre/Post-Fader Sends -> Return A / Return B]
 *        -> [Peak/RMS Metering]
 */
class Track {
public:
    explicit Track(int32_t index = 0);

    void prepare(double sampleRate, int32_t maxBlockFrames);
    void reset() noexcept;

    int32_t getIndex() const noexcept { return index_; }
    void setIndex(int32_t index) noexcept { index_ = index; }
    const std::string& getName() const noexcept { return name_; }
    void setName(std::string name) { name_ = std::move(name); }
    uint32_t getColorArgb() const noexcept { return colorArgb_; }
    void setColorArgb(uint32_t color) noexcept { colorArgb_ = color; }

    // Device Chain management (called from control thread when engine is safe or via command)
    IRIDES_CONTROL_THREAD bool setDevice(int32_t slotIndex, std::shared_ptr<AudioNode> node);
    IRIDES_CONTROL_THREAD void removeDevice(int32_t slotIndex);
    std::shared_ptr<AudioNode> getDevice(int32_t slotIndex) const;
    int32_t getActiveDeviceCount() const noexcept;

    // Lock-free audio clips swap (called from control thread, read on audio thread)
    IRIDES_CONTROL_THREAD void setAudioClips(AudioClipListPtr clips) {
        retireSwap(audioClips_, std::move(clips));
    }
    AudioClipListPtr getAudioClips() const noexcept {
        return std::atomic_load_explicit(&audioClips_, std::memory_order_acquire);
    }

    // Lock-free pitch bend automation curve swap
    IRIDES_CONTROL_THREAD void setPitchAutomation(PitchAutomationPtr points) {
        retireSwap(pitchAutomation_, std::move(points));
    }

    // Lock-free ordinary parameter automation curves swap (Gain, Pan, Filter, Morph, Sends)
    IRIDES_CONTROL_THREAD void setTrackAutomation(TrackAutomationPtr autoSet) {
        retireSwap(trackAutomation_, std::move(autoSet));
    }

    // Applies a manual device parameter change and keeps any active automation baseline in sync
    IRIDES_RT_SAFE void setDeviceParameter(int32_t slotIndex, int32_t paramId, float value) noexcept;

    // Mixer parameters (atomic, lock-free safe from any thread)
    void setVolume(float linearGain) noexcept { volume_.store(std::clamp(linearGain, 0.0f, 2.0f), std::memory_order_relaxed); }
    float getVolume() const noexcept { return volume_.load(std::memory_order_relaxed); }

    void setPan(float pan) noexcept { pan_.store(std::clamp(pan, -1.0f, 1.0f), std::memory_order_relaxed); }
    float getPan() const noexcept { return pan_.load(std::memory_order_relaxed); }

    void setMuted(bool muted) noexcept { muted_.store(muted, std::memory_order_relaxed); }
    bool isMuted() const noexcept { return muted_.load(std::memory_order_relaxed); }

    void setSolo(bool solo) noexcept { solo_.store(solo, std::memory_order_relaxed); }
    bool isSolo() const noexcept { return solo_.load(std::memory_order_relaxed); }

    bool isAudible(bool anyTrackSoloed) const noexcept {
        return anyTrackSoloed ? solo_.load(std::memory_order_relaxed)
                              : !muted_.load(std::memory_order_relaxed);
    }

    void setArmed(bool armed) noexcept { armed_.store(armed, std::memory_order_relaxed); }
    bool isArmed() const noexcept { return armed_.load(std::memory_order_relaxed); }

    void setSendLevel(int32_t returnBusIndex, float level) noexcept {
        if (returnBusIndex >= 0 && returnBusIndex < kMaxReturnBuses) {
            sendLevels_[static_cast<size_t>(returnBusIndex)].store(
                std::clamp(level, 0.0f, 1.0f), std::memory_order_relaxed);
        }
    }
    float getSendLevel(int32_t returnBusIndex) const noexcept {
        if (returnBusIndex >= 0 && returnBusIndex < kMaxReturnBuses) {
            return sendLevels_[static_cast<size_t>(returnBusIndex)].load(std::memory_order_relaxed);
        }
        return 0.0f;
    }

    TrackSessionLauncher& launcher() noexcept { return launcher_; }
    const TrackSessionLauncher& launcher() const noexcept { return launcher_; }

    ArrangementPlayer& arrangement() noexcept { return arrangement_; }
    const ArrangementPlayer& arrangement() const noexcept { return arrangement_; }

    MeterValues getMeterValues() const noexcept {
        return MeterValues{
            meterPeakL_.load(std::memory_order_relaxed),
            meterPeakR_.load(std::memory_order_relaxed),
            meterRmsL_.load(std::memory_order_relaxed),
            meterRmsR_.load(std::memory_order_relaxed)
        };
    }

    IRIDES_RT_SAFE void processDspOnly(const TransportSnapshot& transport,
                                       const TransportClock& clock,
                                       int32_t numFrames,
                                       bool anyTrackSoloed,
                                       bool transportDiscontinuity,
                                       const MidiEventBuffer* liveMidiIn) noexcept;

    // Non-owning: bound only while render is quiescent; owned by current MixGraph.
    void bindMixLanes(const MixLane* f,const MixLane* p) noexcept { faderLane_=f;panLane_=p; }
    void setInputTrim(float trim) noexcept { inputTrim_.store(trim, std::memory_order_relaxed); }
    StereoBufferView preFaderView(int frames) noexcept { return scratchAudio_.view(lastBlockSkipped_ ? 0 : frames); }

    IRIDES_RT_SAFE void mixToBuses(int32_t numFrames,
                                   StereoBufferView& masterBus,
                                   StereoBufferView* returnBuses,
                                   int32_t numReturnBuses) noexcept;

    IRIDES_RT_SAFE void processBlock(const TransportSnapshot& transport,
                                   const TransportClock& clock,
                                   int32_t numFrames,
                                   bool anyTrackSoloed,
                                   bool transportDiscontinuity,
                                   const MidiEventBuffer* liveMidiIn,
                                   StereoBufferView& masterBus,
                                   StereoBufferView* returnBuses,
                                   int32_t numReturnBuses) noexcept;

private:
    int32_t index_{0};
    std::string name_{"Track"};
    uint32_t colorArgb_{0xFF38BDF8u};
    double sampleRate_{kDefaultSampleRate};
    int32_t maxBlockFrames_{kMaxBlockFrames};

    struct DeviceAutoTarget {
        int32_t slot{-1};
        int32_t paramId{-1};
        float minVal{0.0f};
        float maxVal{1.0f};
    };
    struct DeviceAutoTargets {
        DeviceAutoTarget cutoff{};
        DeviceAutoTarget reso{};
        DeviceAutoTarget morph{};
    };
    IRIDES_CONTROL_THREAD void refreshAutoTargets();
    IRIDES_RT_SAFE void restoreDeviceAutoOverride(size_t autoIdx) noexcept;

    TrackSessionLauncher launcher_;
    ArrangementPlayer arrangement_;
    AudioClipListPtr audioClips_;
    PitchAutomationPtr pitchAutomation_;
    TrackAutomationPtr trackAutomation_;
    std::shared_ptr<const DeviceAutoTargets> autoTargets_;
    float lastAutoPitchBend_{0.0f};
    std::array<bool, 3> devAutoActive_{false, false, false};
    std::array<int32_t, 3> devAutoSlot_{-1, -1, -1};
    std::array<int32_t, 3> devAutoParamId_{-1, -1, -1};
    std::array<float, 3> devAutoSavedBase_{0.5f, 0.5f, 0.5f};
    float autoSvfIc1L_{0.0f}, autoSvfIc2L_{0.0f};
    float autoSvfIc1R_{0.0f}, autoSvfIc2R_{0.0f};
    std::array<std::shared_ptr<AudioNode>, kMaxDevicesPerTrack> devices_{};

    StereoBuffer scratchAudio_;
    MidiEventBuffer scratchMidi_;

    // RT-safe fixed-capacity WSOLA cross-correlation grain states (zero heap allocations in processBlock)
    static constexpr size_t kMaxWsolaSlots = 8;
    struct WsolaSlot {
        const int16_t* clipKeyL{nullptr};
        double clipStartBeat{-1.0};
        int32_t flexMode{-1};
        double lastRelBeat{-1e9};
        double grainPhase{0.0};
        double originSrcSecA{0.0};
        double originSrcSecB{0.0};
        bool prevHalfB{false};
        bool initialized{false};
        uint64_t lastUsedCounter{0};

        void reset() noexcept {
            clipKeyL = nullptr;
            clipStartBeat = -1.0;
            flexMode = -1;
            lastRelBeat = -1e9;
            grainPhase = 0.0;
            originSrcSecA = 0.0;
            originSrcSecB = 0.0;
            prevHalfB = false;
            initialized = false;
            lastUsedCounter = 0;
        }
    };
    std::array<WsolaSlot, kMaxWsolaSlots> wsolaSlots_{};
    uint64_t wsolaUsageCounter_{0};

    const MixLane* faderLane_{nullptr};
    const MixLane* panLane_{nullptr};
    std::atomic<float> inputTrim_{1.f};
    std::atomic<float> volume_{0.85f};
    std::atomic<float> pan_{0.0f};
    std::atomic<bool> muted_{false};
    std::atomic<bool> solo_{false};
    std::atomic<bool> armed_{false};
    std::array<std::atomic<float>, kMaxReturnBuses> sendLevels_{};

    float smoothedGainL_{0.60f};
    float smoothedGainR_{0.60f};
    float cachedTargetGainL_{0.0f};
    float cachedTargetGainR_{0.0f};
    float cachedSendA_{0.0f};
    float cachedSendB_{0.0f};
    bool wasAudible_{true};
    bool needsMuteFlush_{false};
    bool lastBlockSkipped_{false};

    std::atomic<float> meterPeakL_{0.0f};
    std::atomic<float> meterPeakR_{0.0f};
    std::atomic<float> meterRmsL_{0.0f};
    std::atomic<float> meterRmsR_{0.0f};
};

} // namespace irideswave
