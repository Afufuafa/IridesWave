#pragma once

#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave {

/**
 * Sample-accurate musical transport clock.
 * Tracks exact musical beat position (double beats), bar:beat:tick,
 * tempo (BPM), time signature, and Ableton-style quantized boundary queries.
 */
struct TransportSnapshot {
    bool playing{false};
    double bpm{kDefaultBpm};
    int32_t timeSigNumerator{4};
    int32_t timeSigDenominator{4};
    double sampleRate{kDefaultSampleRate};
    int64_t samplePosition{0};
    double beatPosition{0.0};       // Start beat of current block
    double blockEndBeat{0.0};       // End beat of current block
    int32_t bar{1};                 // 1-indexed bar
    int32_t beatInBar{1};           // 1-indexed beat within bar
    float beatPhase{0.0f};          // [0, 1) within current beat
};

class TransportClock {
public:
    void prepare(double sampleRate) noexcept;
    void setBpm(double bpm) noexcept;
    void setTimeSignature(int32_t numerator, int32_t denominator) noexcept;
    void setPlaying(bool playing) noexcept;
    void resetPosition() noexcept;
    void seekToBeat(double beat) noexcept;
    void setLoopEnabled(bool enabled) noexcept;
    void setLoopRange(double startBeat, double endBeat) noexcept;

    IRIDES_RT_SAFE TransportSnapshot beginBlock(int32_t numFrames) noexcept;
    IRIDES_RT_SAFE void endBlock(int32_t numFrames) noexcept;

    bool isPlaying() const noexcept { return playing_; }
    double getBpm() const noexcept { return bpm_; }
    double getSampleRate() const noexcept { return sampleRate_; }
    double getBeatPosition() const noexcept { return beatPosition_; }
    int32_t getBeatsPerBar() const noexcept { return timeSigNum_; }
    bool isLoopEnabled() const noexcept { return loopEnabled_; }
    double getLoopStartBeat() const noexcept { return loopStartBeat_; }
    double getLoopEndBeat() const noexcept { return loopEndBeat_; }

    /**
     * Converts a musical beat delta to frames at the current BPM and sample rate.
     */
    double beatsToSamples(double beats) const noexcept;
    double samplesToBeats(double samples) const noexcept;

    /**
     * Returns the quantize grid size in musical beats for the given LaunchQuantize setting.
     * Returns 0.0 for LaunchQuantize::None (immediate).
     */
    double quantizeGridBeats(LaunchQuantize q) const noexcept;

    /**
     * Checks if a quantize grid boundary falls within [blockStartBeat, blockEndBeat).
     * If so, returns true and writes the exact sample offset [0, numFrames) and boundary beat.
     */
    bool findQuantizeBoundaryInBlock(double blockStartBeat,
                                     double blockEndBeat,
                                     int32_t numFrames,
                                     LaunchQuantize q,
                                     int32_t& outSampleOffset,
                                     double& outBoundaryBeat) const noexcept;

private:
    bool playing_{false};
    double sampleRate_{kDefaultSampleRate};
    double bpm_{kDefaultBpm};
    int32_t timeSigNum_{4};
    int32_t timeSigDen_{4};
    int64_t samplePosition_{0};
    double beatPosition_{0.0};
    bool loopEnabled_{true};
    double loopStartBeat_{0.0};
    double loopEndBeat_{16.0};
};

} // namespace irideswave
