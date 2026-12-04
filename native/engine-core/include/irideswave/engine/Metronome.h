#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave {

/**
 * Crisp synthesized DAW Metronome (Woodblock-style pitched sine burst).
 * Beat 1 of each bar plays an accented high ping (1320 Hz); other beats play 880 Hz.
 */
class Metronome {
public:
    void prepare(double sampleRate) noexcept {
        sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
        reset();
    }

    void reset() noexcept {
        samplesRemaining_ = 0;
        phase_ = 0.0f;
        lastBeatIndex_ = -1;
    }

    void setEnabled(bool enabled) noexcept { enabled_ = enabled; }
    bool isEnabled() const noexcept { return enabled_; }
    void setGain(float gain) noexcept { gain_ = std::clamp(gain, 0.0f, 1.0f); }
    void setSoundType(int32_t soundType) noexcept {
        soundType_.store(std::clamp(soundType, 0, 3), std::memory_order_relaxed);
    }
    int32_t getSoundType() const noexcept { return soundType_.load(std::memory_order_relaxed); }

    IRIDES_RT_SAFE void processBlock(StereoBufferView& masterBus,
                                   bool playing,
                                   double blockStartBeat,
                                   double blockEndBeat,
                                   int32_t beatsPerBar) noexcept {
        if (!enabled_ || !playing || masterBus.numFrames <= 0 || blockEndBeat <= blockStartBeat) {
            if (!playing) {
                lastBeatIndex_ = -1;
                samplesRemaining_ = 0;
            }
            return;
        }

        const int32_t n = masterBus.numFrames;
        const int64_t startBeatFloor = static_cast<int64_t>(std::floor(blockStartBeat + 1e-9));
        const int64_t endBeatFloor   = static_cast<int64_t>(std::floor(blockEndBeat - 1e-9));

        int32_t triggerOffset = -1;
        bool isAccent = false;

        if (lastBeatIndex_ != startBeatFloor && (blockStartBeat - static_cast<double>(startBeatFloor)) < 0.05) {
            triggerOffset = 0;
            lastBeatIndex_ = startBeatFloor;
            isAccent = (beatsPerBar > 0) && ((startBeatFloor % beatsPerBar) == 0);
        } else if (endBeatFloor > startBeatFloor && endBeatFloor != lastBeatIndex_) {
            const double frac = (static_cast<double>(endBeatFloor) - blockStartBeat) /
                                (blockEndBeat - blockStartBeat);
            triggerOffset = std::clamp(static_cast<int32_t>(std::llround(frac * n)), 0, n - 1);
            lastBeatIndex_ = endBeatFloor;
            isAccent = (beatsPerBar > 0) && ((endBeatFloor % beatsPerBar) == 0);
        }

        const int32_t st = soundType_.load(std::memory_order_relaxed);
        const double durSec = (st == 2) ? 0.065 : (st == 3 ? 0.040 : (st == 0 ? 0.016 : 0.026));
        const int32_t clickTotalSamples = static_cast<int32_t>(sampleRate_ * durSec);

        for (int32_t i = 0; i < n; ++i) {
            if (i == triggerOffset) {
                samplesRemaining_ = clickTotalSamples;
                totalClickSamples_ = clickTotalSamples;
                phase_ = 0.0f;
                switch (st) {
                    case 0: // Crisp Click
                        freqHz_ = isAccent ? 2100.0f : 1400.0f;
                        clickAmp_ = isAccent ? 0.36f : 0.24f;
                        break;
                    case 2: // Soft Bell
                        freqHz_ = isAccent ? 1568.0f : 1046.5f;
                        clickAmp_ = isAccent ? 0.30f : 0.20f;
                        break;
                    case 3: // Synth Beep
                        freqHz_ = isAccent ? 1760.0f : 880.0f;
                        clickAmp_ = isAccent ? 0.28f : 0.19f;
                        break;
                    default: // Woodblock
                        freqHz_ = isAccent ? 1320.0f : 880.0f;
                        clickAmp_ = isAccent ? 0.34f : 0.22f;
                        break;
                }
            }

            if (samplesRemaining_ > 0) {
                const float env = static_cast<float>(samplesRemaining_) /
                                  static_cast<float>(std::max(1, totalClickSamples_));
                float wave = std::sin(kTwoPi * phase_);
                if (st == 0) {
                    wave += 0.35f * std::sin(kTwoPi * phase_ * 2.7f);
                } else if (st == 2) {
                    wave += 0.45f * std::sin(kTwoPi * phase_ * 2.0f) * env;
                } else if (st == 3) {
                    wave = (wave >= 0.0f ? 0.7f : -0.7f) * 0.5f + wave * 0.5f;
                }
                const float sample = wave * (env * env) * clickAmp_ * gain_;
                masterBus.left[i]  += sample;
                masterBus.right[i] += sample;

                phase_ += freqHz_ / static_cast<float>(sampleRate_);
                if (phase_ >= 1.0f) phase_ -= 1.0f;
                --samplesRemaining_;
            }
        }
    }

private:
    double sampleRate_{kDefaultSampleRate};
    bool enabled_{false};
    float gain_{0.85f};
    int64_t lastBeatIndex_{-1};
    int32_t samplesRemaining_{0};
    int32_t totalClickSamples_{1000};
    float phase_{0.0f};
    float freqHz_{880.0f};
    float clickAmp_{0.25f};
    std::atomic<int32_t> soundType_{1};
};

} // namespace irideswave
