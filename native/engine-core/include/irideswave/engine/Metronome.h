#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave {

/**
 * Synthesized DAW Metronome whose 4 sound profiles are bit-for-bit matched to the Kotlin
 * [CountInSoundPlayer] used for the record count-in, so the metronome and the count-in click
 * always sound identical and are both driven by `DawSettingsModel.countInSoundType`:
 *  0 CLASSIC_CLICK : crisp percussive click (env exp(-95t), +2.1x harmonic)
 *  1 WOODBLOCK     : resonant pitched wooden knock (env exp(-55t), pitch drop, +2.75x harmonic)
 *  2 SOFT_SINE     : gentle bell sine with 4 ms attack (env exp(-32t))
 *  3 DIGITAL_BEEP  : tight electronic DAW beep (square-ish attack, linear release)
 */
class Metronome {
public:
    void prepare(double sampleRate) noexcept {
        sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
        reset();
    }

    void reset() noexcept {
        samplesRemaining_ = 0;
        elapsedSamples_ = 0;
        phase_ = 0.0f;
        phase2_ = 0.0f;
        env_ = 1.0f;
        pitchDropFactor_ = 1.0f;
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
        // Shared envelope/decay coefficients (identical to CountInSoundPlayer)
        const float decay = (st == 0) ? 95.0f : (st == 1 ? 55.0f : (st == 2 ? 32.0f : 0.0f));
        const float decayMul = std::exp(-decay / static_cast<float>(sampleRate_));
        const float pitchDropMul = std::exp(-140.0f / static_cast<float>(sampleRate_));
        const double durSec = (st == 0) ? 0.045 : (st == 1 ? 0.065 : (st == 2 ? 0.090 : 0.055));
        const int32_t clickTotalSamples = std::max(1, static_cast<int32_t>(sampleRate_ * durSec));
        const float baseFreq = (st == 0) ? (isAccent ? 1680.0f : 1120.0f)
                            : (st == 1) ? (isAccent ? 980.0f : 740.0f)
                            : (st == 2) ? (isAccent ? 880.0f : 660.0f)
                                        : (isAccent ? 1400.0f : 1000.0f);
        const float harmMult = (st == 0) ? 2.1f : (st == 1 ? 2.75f : 1.0f);
        const float amp = isAccent ? 0.72f : 0.48f;
        const int32_t softAttackSamples = (st == 2)
            ? std::max(1, static_cast<int32_t>(sampleRate_ * 0.004))
            : 1;
        const int32_t beepHoldSamples = (st == 3)
            ? std::max(1, static_cast<int32_t>(sampleRate_ * 0.04))
            : 1;

        for (int32_t i = 0; i < n; ++i) {
            if (i == triggerOffset) {
                samplesRemaining_ = clickTotalSamples;
                totalClickSamples_ = clickTotalSamples;
                elapsedSamples_ = 0;
                phase_ = 0.0f;
                phase2_ = 0.0f;
                freqHz_ = baseFreq;
                clickAmp_ = amp;
                env_ = 1.0f;
                pitchDropFactor_ = 1.0f;
            }

            if (samplesRemaining_ > 0) {
                const float invSr = 1.0f / static_cast<float>(sampleRate_);
                float freqInst = freqHz_;
                if (st == 1) {
                    freqInst = freqHz_ * (1.0f + 0.14f * pitchDropFactor_);
                    pitchDropFactor_ *= pitchDropMul;
                }

                float wave;
                if (st == 0) {
                    wave = std::sin(kTwoPi * phase_) * 0.75f + std::sin(kTwoPi * phase2_) * 0.25f;
                } else if (st == 1) {
                    wave = std::sin(kTwoPi * phase_) * 0.8f + std::sin(kTwoPi * phase2_) * 0.2f;
                } else if (st == 2) {
                    wave = std::sin(kTwoPi * phase_);
                } else {
                    const float s = std::sin(kTwoPi * phase_);
                    wave = (s >= 0.0f ? 0.5f : -0.5f) * 0.45f + s * 0.55f;
                }

                // Envelope (per-type, matching the Kotlin count-in player)
                float envNow;
                if (st == 0 || st == 1) {
                    envNow = env_;
                    env_ *= decayMul;
                } else if (st == 2) {
                    const float attack = (elapsedSamples_ < softAttackSamples)
                        ? static_cast<float>(elapsedSamples_) / static_cast<float>(softAttackSamples)
                        : 1.0f;
                    envNow = attack * env_;
                    env_ *= decayMul;
                } else {
                    envNow = (elapsedSamples_ < beepHoldSamples)
                        ? 1.0f
                        : std::clamp(
                            static_cast<float>(totalClickSamples_ - elapsedSamples_) /
                            static_cast<float>(std::max(1, totalClickSamples_ - beepHoldSamples)),
                            0.0f, 1.0f);
                }

                const float sample = wave * envNow * clickAmp_ * gain_;
                masterBus.left[i]  += sample;
                masterBus.right[i] += sample;

                const float inc = freqInst * invSr;
                phase_ += inc;
                if (phase_ >= 1.0f) phase_ -= 1.0f;
                phase2_ += inc * harmMult;
                while (phase2_ >= 1.0f) phase2_ -= 1.0f;

                ++elapsedSamples_;
                --samplesRemaining_;
            }
        }
    }

private:
    double sampleRate_{kDefaultSampleRate};
    bool enabled_{false};
    float gain_{1.0f};
    int64_t lastBeatIndex_{-1};
    int32_t samplesRemaining_{0};
    int32_t totalClickSamples_{1000};
    int32_t elapsedSamples_{0};
    float phase_{0.0f};
    float phase2_{0.0f};
    float freqHz_{880.0f};
    float clickAmp_{0.25f};
    float env_{1.0f};
    float pitchDropFactor_{1.0f};
    std::atomic<int32_t> soundType_{1};
};

} // namespace irideswave
