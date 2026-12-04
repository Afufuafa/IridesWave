#pragma once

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
};

using AudioClipListPtr = std::shared_ptr<const std::vector<AudioClipData>>;
using PitchAutomationPtr = std::shared_ptr<const std::vector<PitchAutomationPoint>>;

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

    // Mixer parameters (atomic, lock-free safe from any thread)
    void setVolume(float linearGain) noexcept { volume_.store(std::clamp(linearGain, 0.0f, 2.0f), std::memory_order_relaxed); }
    float getVolume() const noexcept { return volume_.load(std::memory_order_relaxed); }

    void setPan(float pan) noexcept { pan_.store(std::clamp(pan, -1.0f, 1.0f), std::memory_order_relaxed); }
    float getPan() const noexcept { return pan_.load(std::memory_order_relaxed); }

    void setMuted(bool muted) noexcept { muted_.store(muted, std::memory_order_relaxed); }
    bool isMuted() const noexcept { return muted_.load(std::memory_order_relaxed); }

    void setSolo(bool solo) noexcept { solo_.store(solo, std::memory_order_relaxed); }
    bool isSolo() const noexcept { return solo_.load(std::memory_order_relaxed); }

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

    TrackSessionLauncher launcher_;
    ArrangementPlayer arrangement_;
    AudioClipListPtr audioClips_;
    PitchAutomationPtr pitchAutomation_;
    float lastAutoPitchBend_{0.0f};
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

    std::atomic<float> volume_{0.85f};
    std::atomic<float> pan_{0.0f};
    std::atomic<bool> muted_{false};
    std::atomic<bool> solo_{false};
    std::atomic<bool> armed_{false};
    std::array<std::atomic<float>, kMaxReturnBuses> sendLevels_{};

    float smoothedGainL_{0.60f};
    float smoothedGainR_{0.60f};

    std::atomic<float> meterPeakL_{0.0f};
    std::atomic<float> meterPeakR_{0.0f};
    std::atomic<float> meterRmsL_{0.0f};
    std::atomic<float> meterRmsR_{0.0f};
};

} // namespace irideswave
