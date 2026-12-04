#pragma once

#include <array>
#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave::wavetable {

constexpr int32_t kNumWavetables   = 5;
constexpr int32_t kFramesPerTable  = 16;
constexpr int32_t kSamplesPerFrame = 256;

/**
 * Analytic additive-synthesized multi-frame wavetable bank (Vital-inspired).
 * Precomputed once at initialization; lookup is 100% RT-safe with bilinear
 * interpolation across phase and morph frame.
 */
class WavetableBank {
public:
    static const WavetableBank& instance();

    const char* getTableName(int32_t tableIndex) const noexcept;

    /**
     * Samples a wavetable at normalized phase [0, 1) and morph position [0, 1].
     */
    IRIDES_RT_SAFE float sample(int32_t tableIndex, float morph, float phase) const noexcept;

    /**
     * Copies a 128-point visualization slice of the current morphed waveform (for Tablet UI canvas).
     */
    void renderPreviewWave(int32_t tableIndex, float morph, float* outSamples, int32_t count) const noexcept;

private:
    WavetableBank();
    void buildBasicShapes(int32_t idx);
    void buildAnalogWarmth(int32_t idx);
    void buildHarmonicFm(int32_t idx);
    void buildVocalFormant(int32_t idx);
    void buildDigitalGlass(int32_t idx);
    void normalizeFrame(int32_t tableIdx, int32_t frameIdx);

    // Extra guard sample at index kSamplesPerFrame wraps index 0 for branchless interpolation
    float tables_[kNumWavetables][kFramesPerTable][kSamplesPerFrame + 1]{};
};

} // namespace irideswave::wavetable
