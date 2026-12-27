#pragma once

#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave::wavetable {

constexpr int32_t kNumWavetables   = 10;
constexpr int32_t kFramesPerTable  = 16;
constexpr int32_t kSamplesPerFrame = 512;
constexpr int32_t kNumMipLevels    = 8;

/**
 * Analytic additive-synthesized multi-frame wavetable bank (Vital-inspired, v2).
 * Precomputed once at initialization with 8 octave band-limited mipmap levels
 * via radix-2 FFT harmonic truncation; lookup is 100% RT-safe with bilinear
 * (sample) or trilinear (sampleBandLimited) interpolation.
 */
class WavetableBank {
public:
    static const WavetableBank& instance();

    const char* getTableName(int32_t tableIndex) const noexcept;

    /**
     * Samples the full-resolution wavetable at normalized phase [0, 1) and morph position [0, 1].
     * Kept for backwards compatibility and waveform preview.
     */
    IRIDES_RT_SAFE float sample(int32_t tableIndex, float morph, float phase) const noexcept;

    /**
     * Band-limited wavetable lookup with trilinear interpolation across
     * (mipmap level, morph frame, phase). `phaseInc` is cycles per sample (freqHz / sampleRate).
     */
    IRIDES_RT_SAFE float sampleBandLimited(int32_t tableIndex, float morph,
                                           float phase, float phaseInc) const noexcept;

    /**
     * Copies a visualization slice of the current morphed waveform (for Tablet UI canvas).
     */
    void renderPreviewWave(int32_t tableIndex, float morph, float* outSamples, int32_t count) const noexcept;

private:
    WavetableBank();

    void buildBasicShapes(int32_t idx);
    void buildAnalogWarmth(int32_t idx);
    void buildHarmonicFm(int32_t idx);
    void buildVocalFormant(int32_t idx);
    void buildDigitalGlass(int32_t idx);
    void buildSuperSaw(int32_t idx);
    void buildAcid303(int32_t idx);
    void buildVocalChoir(int32_t idx);
    void buildMetallicBell(int32_t idx);
    void buildOrganDrawbar(int32_t idx);

    void finalizeFrameAndMipmaps(int32_t tableIdx, int32_t frameIdx);

    IRIDES_RT_SAFE float sampleMip(int32_t t, int32_t mip, int32_t f0, int32_t f1,
                                   float fFrac, int32_t s0, float sFrac) const noexcept;

    // Extra guard sample at index kSamplesPerFrame wraps index 0 for branchless interpolation
    float tables_[kNumWavetables][kFramesPerTable][kNumMipLevels][kSamplesPerFrame + 1]{};
};

} // namespace irideswave::wavetable
