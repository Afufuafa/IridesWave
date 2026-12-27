#include "irideswave/wavetable/WavetableBank.h"
#include <algorithm>
#include <cmath>
#include <vector>

namespace irideswave::wavetable {

namespace {

constexpr int32_t kFftSize = kSamplesPerFrame; // 512 (power of 2)
constexpr int32_t kMaxMipHarmonics = 128;      // mip 0: 128, mip 1: 64, ..., mip 7: 1

/**
 * In-place iterative radix-2 Cooley-Tukey FFT (init-time only, zero RT usage).
 */
void computeFft(std::vector<float>& re, std::vector<float>& im, bool inverse) {
    const int32_t n = kFftSize;

    // Bit-reversal permutation
    for (int32_t i = 1, j = 0; i < n; ++i) {
        int32_t bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) {
            std::swap(re[static_cast<size_t>(i)], re[static_cast<size_t>(j)]);
            std::swap(im[static_cast<size_t>(i)], im[static_cast<size_t>(j)]);
        }
    }

    const float dir = inverse ? 1.0f : -1.0f;
    for (int32_t len = 2; len <= n; len <<= 1) {
        const float angle = dir * kTwoPi / static_cast<float>(len);
        const float wLenRe = std::cos(angle);
        const float wLenIm = std::sin(angle);
        const int32_t half = len >> 1;

        for (int32_t i = 0; i < n; i += len) {
            float wRe = 1.0f;
            float wIm = 0.0f;
            for (int32_t j = 0; j < half; ++j) {
                const size_t uIdx = static_cast<size_t>(i + j);
                const size_t vIdx = static_cast<size_t>(i + j + half);
                const float uRe = re[uIdx];
                const float uIm = im[uIdx];
                const float vRe = re[vIdx] * wRe - im[vIdx] * wIm;
                const float vIm = re[vIdx] * wIm + im[vIdx] * wRe;
                re[uIdx] = uRe + vRe;
                im[uIdx] = uIm + vIm;
                re[vIdx] = uRe - vRe;
                im[vIdx] = uIm - vIm;

                const float nextWRe = wRe * wLenRe - wIm * wLenIm;
                wIm = wRe * wLenIm + wIm * wLenRe;
                wRe = nextWRe;
            }
        }
    }

    if (inverse) {
        const float invN = 1.0f / static_cast<float>(n);
        for (int32_t i = 0; i < n; ++i) {
            re[static_cast<size_t>(i)] *= invN;
            im[static_cast<size_t>(i)] *= invN;
        }
    }
}

} // namespace

const WavetableBank& WavetableBank::instance() {
    static const WavetableBank bank;
    return bank;
}

const char* WavetableBank::getTableName(int32_t tableIndex) const noexcept {
    static constexpr const char* kNames[kNumWavetables] = {
        "Basic Shapes",
        "Analog Warmth",
        "Harmonic FM",
        "Vocal Formant",
        "Digital Glass",
        "SuperSaw",
        "Acid 303",
        "Vocal Choir",
        "Metallic Bell",
        "Organ Drawbar"
    };
    const int32_t idx = std::clamp(tableIndex, 0, kNumWavetables - 1);
    return kNames[idx];
}

WavetableBank::WavetableBank() {
    buildBasicShapes(0);
    buildAnalogWarmth(1);
    buildHarmonicFm(2);
    buildVocalFormant(3);
    buildDigitalGlass(4);
    buildSuperSaw(5);
    buildAcid303(6);
    buildVocalChoir(7);
    buildMetallicBell(8);
    buildOrganDrawbar(9);
}

void WavetableBank::finalizeFrameAndMipmaps(int32_t t, int32_t f) {
    float* base = tables_[t][f][0];

    // 1. Remove DC offset and normalize mip 0 to peak 0.95
    float mean = 0.0f;
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        mean += base[i];
    }
    mean /= static_cast<float>(kSamplesPerFrame);

    float maxAbs = 0.0f;
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        base[i] -= mean;
        maxAbs = std::max(maxAbs, std::fabs(base[i]));
    }
    const float scale = (maxAbs > 1e-5f) ? (0.95f / maxAbs) : 1.0f;
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        base[i] *= scale;
    }

    // 2. Forward FFT of normalized mip 0 frame
    std::vector<float> specRe(kFftSize, 0.0f);
    std::vector<float> specIm(kFftSize, 0.0f);
    for (int32_t i = 0; i < kFftSize; ++i) {
        specRe[static_cast<size_t>(i)] = base[i];
    }
    computeFft(specRe, specIm, false);

    // 3. Generate exact band-limited octave mipmaps (preserving relative gain across levels)
    std::vector<float> tmpRe(kFftSize, 0.0f);
    std::vector<float> tmpIm(kFftSize, 0.0f);

    for (int32_t m = 0; m < kNumMipLevels; ++m) {
        const int32_t maxH = std::max(1, kMaxMipHarmonics >> m);
        std::fill(tmpRe.begin(), tmpRe.end(), 0.0f);
        std::fill(tmpIm.begin(), tmpIm.end(), 0.0f);

        // Keep harmonics 1..maxH (DC bin 0 and Nyquist stay 0)
        for (int32_t h = 1; h <= maxH; ++h) {
            const size_t pos = static_cast<size_t>(h);
            const size_t neg = static_cast<size_t>(kFftSize - h);
            tmpRe[pos] = specRe[pos];
            tmpIm[pos] = specIm[pos];
            tmpRe[neg] = specRe[neg];
            tmpIm[neg] = specIm[neg];
        }

        computeFft(tmpRe, tmpIm, true);

        float* dst = tables_[t][f][m];
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            dst[i] = tmpRe[static_cast<size_t>(i)];
        }
        dst[kSamplesPerFrame] = dst[0];
    }
}

void WavetableBank::buildBasicShapes(int32_t idx) {
    // Smooth morph: Sine -> Triangle -> Sawtooth -> Square -> Narrow Pulse
    constexpr int32_t kMaxHarmonics = 64;
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            const float sine = std::sin(phase);
            float tri = 0.0f;
            float saw = 0.0f;
            float sqr = 0.0f;
            float pulse = 0.0f;

            for (int32_t h = 1; h <= kMaxHarmonics; ++h) {
                const float hf = static_cast<float>(h);
                const float s = std::sin(hf * phase);
                const float x = kPi * hf / static_cast<float>(kMaxHarmonics + 1);
                const float sigma = std::sin(x) / x;

                saw += (sigma / hf) * ((h % 2 == 0) ? -s : s);
                if (h % 2 == 1) {
                    const float sign = (((h - 1) / 2) % 2 == 0) ? 1.0f : -1.0f;
                    tri += (sigma * sign / (hf * hf)) * s;
                    sqr += (sigma / hf) * s;
                }
                pulse += (sigma / hf) * std::sin(hf * kPi * 0.2f) * std::cos(hf * phase);
            }

            float v = 0.0f;
            if (pos < 0.25f) {
                const float u = pos / 0.25f;
                v = sine * (1.0f - u) + tri * u;
            } else if (pos < 0.50f) {
                const float u = (pos - 0.25f) / 0.25f;
                v = tri * (1.0f - u) + saw * u;
            } else if (pos < 0.75f) {
                const float u = (pos - 0.50f) / 0.25f;
                v = saw * (1.0f - u) + sqr * u;
            } else {
                const float u = (pos - 0.75f) / 0.25f;
                v = sqr * (1.0f - u) + pulse * u;
            }
            tables_[idx][f][0][i] = v;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildAnalogWarmth(int32_t idx) {
    // Saturated harmonic sweep from warm muted saw to rich brassy wavefold
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float brightness = 0.4f + pos * 3.0f;
        const float fold = 1.0f + pos * 1.9f;
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t h = 1; h <= 48; ++h) {
                const float hf = static_cast<float>(h);
                const float amp = std::exp(-0.14f * (hf - 1.0f) / brightness) / std::sqrt(hf);
                sum += amp * std::sin(hf * phase + 0.12f * hf * pos);
            }
            tables_[idx][f][0][i] = std::tanh(sum * fold);
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildHarmonicFm(int32_t idx) {
    // Vital-style FM index sweep (ratio 2:1 -> 3:1 blend)
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float modIndex = pos * 4.2f;
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            const float mod = std::sin(2.0f * phase) * (1.0f - pos * 0.4f)
                            + std::sin(3.0f * phase) * (pos * 0.4f);
            tables_[idx][f][0][i] = std::sin(phase + modIndex * mod);
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildVocalFormant(int32_t idx) {
    // Vowel formant spectral envelope sweep (Ah -> Eh -> Ee -> Oh -> Oo)
    struct Vowel { float f1; float f2; };
    static constexpr Vowel kVowels[5] = {
        {3.0f, 7.0f},   // Ah
        {2.5f, 10.0f},  // Eh
        {1.8f, 13.0f},  // Ee
        {2.2f, 5.0f},   // Oh
        {1.5f, 3.5f}    // Oo
    };
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1) * 4.0f;
        const int32_t v0 = std::min(3, static_cast<int32_t>(pos));
        const float frac = pos - static_cast<float>(v0);
        const float c1 = kVowels[v0].f1 * (1.0f - frac) + kVowels[v0 + 1].f1 * frac;
        const float c2 = kVowels[v0].f2 * (1.0f - frac) + kVowels[v0 + 1].f2 * frac;

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t h = 1; h <= 40; ++h) {
                const float hf = static_cast<float>(h);
                const float g1 = std::exp(-0.5f * ((hf - c1) * (hf - c1)) / 1.8f);
                const float g2 = 0.65f * std::exp(-0.5f * ((hf - c2) * (hf - c2)) / 2.6f);
                const float amp = (0.18f / hf) + g1 + g2;
                sum += amp * std::sin(hf * phase);
            }
            tables_[idx][f][0][i] = sum;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildDigitalGlass(int32_t idx) {
    // Crystalline odd-harmonic shimmer & bell partials
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = std::sin(phase);
            sum += (0.55f * (1.0f - 0.5f * pos)) * std::sin(3.0f * phase);
            sum += (0.45f * pos) * std::sin(5.0f * phase + 0.5f * pos);
            sum += (0.35f * pos) * std::sin(7.0f * phase);
            sum += (0.28f * pos * pos) * std::sin(11.0f * phase);
            sum += (0.22f * pos * pos) * std::sin(15.0f * phase);
            sum += (0.16f * pos * pos * pos) * std::sin(19.0f * phase + 0.3f * pos);
            sum += (0.12f * pos * pos * pos) * std::sin(23.0f * phase);
            tables_[idx][f][0][i] = sum;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildSuperSaw(int32_t idx) {
    // High-density stacked multi-saw spectral shape with progressive phase dispersion & cluster width
    static constexpr float kPhaseOffsets[7] = {0.0f, 0.143f, 0.317f, 0.489f, 0.631f, 0.779f, 0.913f};
    static constexpr float kWeights[7]      = {1.0f, 0.78f,  0.74f,  0.68f,  0.68f,  0.74f,  0.78f};

    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float spread = 0.03f + pos * 0.97f;
        const float airBoost = 0.2f + pos * 1.1f;

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;

            for (int32_t h = 1; h <= 64; ++h) {
                const float hf = static_cast<float>(h);
                const float invH = 1.0f / std::pow(hf, 0.92f - 0.14f * pos);
                const float x = kPi * hf / 65.0f;
                const float sigma = std::sin(x) / x;

                float cluster = 0.0f;
                for (int32_t s = 0; s < 7; ++s) {
                    const float pShift = kPhaseOffsets[s] * spread * (0.35f + 0.08f * hf);
                    cluster += kWeights[s] * std::sin(hf * phase + kTwoPi * pShift);
                }
                const float shimmer = (h >= 8) ? (1.0f + airBoost * 0.18f) : 1.0f;
                sum += cluster * invH * sigma * shimmer * ((h % 2 == 0) ? -1.0f : 1.0f);
            }
            tables_[idx][f][0][i] = sum;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildAcid303(int32_t idx) {
    // TB-303 style resonant diode-clipped sawtooth sweep with screaming moving filter peak
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float cutoffH = 2.0f + pos * pos * 26.0f;
        const float resGain = 2.4f + pos * 2.2f;
        const float drive = 1.25f + pos * 1.15f;

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t h = 1; h <= 64; ++h) {
                const float hf = static_cast<float>(h);
                // 18 dB/oct-inspired TB-303 slope + resonant bump near cutoffH
                const float ratio = hf / cutoffH;
                const float lp = 1.0f / std::sqrt(1.0f + ratio * ratio * ratio * ratio * ratio);
                const float diff = (hf - cutoffH) / std::max(0.9f, 0.22f * cutoffH);
                const float peak = resGain * std::exp(-0.5f * diff * diff);
                const float sawAmp = (1.0f / hf) * ((h % 2 == 0) ? -1.0f : 1.0f);
                const float sqBlend = (h % 2 == 1) ? (1.0f + 0.35f * pos) : (1.0f - 0.15f * pos);
                sum += sawAmp * sqBlend * (lp + peak * 0.45f) * std::sin(hf * phase);
            }
            // Subtle asymmetric diode saturation
            tables_[idx][f][0][i] = std::tanh(sum * drive + 0.08f * pos) - std::tanh(0.08f * pos);
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildVocalChoir(int32_t idx) {
    // 3-formant lush vocal choir morphing smoothly through A -> E -> I -> O -> U
    struct ChoirVowel { float f1; float f2; float f3; float bw1; float bw2; };
    static constexpr ChoirVowel kChoir[5] = {
        { 3.8f,  6.2f, 13.0f, 1.4f, 1.8f}, // A
        { 2.6f, 10.2f, 14.5f, 1.3f, 2.0f}, // E
        { 1.9f, 12.8f, 17.5f, 1.1f, 2.2f}, // I
        { 2.4f,  4.8f, 12.2f, 1.2f, 1.6f}, // O
        { 1.7f,  3.6f, 11.5f, 1.1f, 1.5f}  // U
    };

    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1) * 4.0f;
        const int32_t v0 = std::min(3, static_cast<int32_t>(pos));
        const float frac = pos - static_cast<float>(v0);

        const float c1  = kChoir[v0].f1  + (kChoir[v0 + 1].f1  - kChoir[v0].f1)  * frac;
        const float c2  = kChoir[v0].f2  + (kChoir[v0 + 1].f2  - kChoir[v0].f2)  * frac;
        const float c3  = kChoir[v0].f3  + (kChoir[v0 + 1].f3  - kChoir[v0].f3)  * frac;
        const float bw1 = kChoir[v0].bw1 + (kChoir[v0 + 1].bw1 - kChoir[v0].bw1) * frac;
        const float bw2 = kChoir[v0].bw2 + (kChoir[v0 + 1].bw2 - kChoir[v0].bw2) * frac;

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t h = 1; h <= 48; ++h) {
                const float hf = static_cast<float>(h);
                const float g1 = 1.00f * std::exp(-0.5f * ((hf - c1) * (hf - c1)) / (bw1 * bw1));
                const float g2 = 0.72f * std::exp(-0.5f * ((hf - c2) * (hf - c2)) / (bw2 * bw2));
                const float g3 = 0.42f * std::exp(-0.5f * ((hf - c3) * (hf - c3)) / 4.2f);
                const float fund = (h == 1) ? 0.85f : (0.12f / hf);
                const float phOff = (h > 4) ? (0.09f * hf) : 0.0f; // Gentle ensemble phase spread
                sum += (fund + g1 + g2 + g3) * std::sin(hf * phase + phOff);
            }
            tables_[idx][f][0][i] = sum;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildMetallicBell(int32_t idx) {
    // Complex FM bell / metallic percussion partials (integer ratios for seamless wavetable looping)
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float idx1 = 0.4f + pos * 3.6f;
        const float idx2 = pos * pos * 2.8f;

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            // Cascaded FM carrier with sparse metallic modulator ratios
            const float mod2 = std::sin(7.0f * phase) * (0.6f + 0.4f * pos)
                             + std::sin(11.0f * phase) * (0.4f * pos);
            const float mod1 = std::sin(3.0f * phase + idx2 * mod2) * 0.65f
                             + std::sin(5.0f * phase) * (0.45f * pos);
            const float carrier = std::sin(phase + idx1 * mod1);
            // Blend in crystalline bell overtone cluster
            const float chime = 0.35f * std::sin(2.0f * phase) * (1.0f - 0.5f * pos)
                              + 0.25f * std::sin(6.0f * phase) * pos
                              + 0.20f * std::sin(13.0f * phase) * pos * pos
                              + 0.14f * std::sin(17.0f * phase) * pos * pos;
            tables_[idx][f][0][i] = carrier + chime;
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

void WavetableBank::buildOrganDrawbar(int32_t idx) {
    // Classic 9-drawbar tonewheel registrations (16', 5-1/3', 8', 4', 2-2/3', 2', 1-3/5', 1-1/3', 1')
    static constexpr int32_t kHarmonics[9] = {1, 3, 2, 4, 6, 8, 10, 12, 16};
    static constexpr float kRegs[5][9] = {
        {0.9f, 0.2f, 0.7f, 0.1f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f}, // Warm Flute / Jazz
        {1.0f, 0.8f, 1.0f, 0.4f, 0.0f, 0.2f, 0.0f, 0.0f, 0.0f}, // Classic 888000000
        {1.0f, 0.0f, 0.9f, 0.9f, 0.5f, 0.7f, 0.0f, 0.4f, 0.6f}, // Percussive Gospel
        {0.7f, 0.5f, 0.8f, 1.0f, 0.8f, 0.9f, 0.6f, 0.7f, 0.9f}, // Bright Rock
        {1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f}  // Full Drawbars 888888888
    };

    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1) * 4.0f;
        const int32_t r0 = std::min(3, static_cast<int32_t>(pos));
        const float frac = pos - static_cast<float>(r0);

        float amps[9]{};
        for (int32_t d = 0; d < 9; ++d) {
            amps[d] = kRegs[r0][d] + (kRegs[r0 + 1][d] - kRegs[r0][d]) * frac;
        }

        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t d = 0; d < 9; ++d) {
                if (amps[d] > 1e-4f) {
                    const float weight = (d < 3) ? 1.0f : (0.85f / std::sqrt(static_cast<float>(d - 1)));
                    sum += amps[d] * weight * std::sin(static_cast<float>(kHarmonics[d]) * phase);
                }
            }
            // Subtle Hammond tube warmth
            tables_[idx][f][0][i] = std::tanh(sum * (0.85f + 0.25f * (pos * 0.25f)));
        }
        finalizeFrameAndMipmaps(idx, f);
    }
}

float WavetableBank::sampleMip(int32_t t, int32_t mip, int32_t f0, int32_t f1,
                               float fFrac, int32_t s0, float sFrac) const noexcept {
    const float* row0 = tables_[t][f0][mip];
    const float* row1 = tables_[t][f1][mip];
    const float v0 = row0[s0] + (row0[s0 + 1] - row0[s0]) * sFrac;
    const float v1 = row1[s0] + (row1[s0 + 1] - row1[s0]) * sFrac;
    return v0 + (v1 - v0) * fFrac;
}

float WavetableBank::sample(int32_t tableIndex, float morph, float phase) const noexcept {
    const int32_t t = std::clamp(tableIndex, 0, kNumWavetables - 1);
    const float m = std::clamp(morph, 0.0f, 1.0f) * static_cast<float>(kFramesPerTable - 1);
    const int32_t f0 = static_cast<int32_t>(m);
    const int32_t f1 = std::min(f0 + 1, kFramesPerTable - 1);
    const float fFrac = m - static_cast<float>(f0);

    float p = phase - std::floor(phase);
    if (p < 0.0f || p >= 1.0f) p = 0.0f;
    const float sPos = p * static_cast<float>(kSamplesPerFrame);
    const int32_t s0 = static_cast<int32_t>(sPos) & (kSamplesPerFrame - 1);
    const float sFrac = sPos - std::floor(sPos);

    return sampleMip(t, 0, f0, f1, fFrac, s0, sFrac);
}

float WavetableBank::sampleBandLimited(int32_t tableIndex, float morph,
                                       float phase, float phaseInc) const noexcept {
    const int32_t t = std::clamp(tableIndex, 0, kNumWavetables - 1);
    const float m = std::clamp(morph, 0.0f, 1.0f) * static_cast<float>(kFramesPerTable - 1);
    const int32_t f0 = static_cast<int32_t>(m);
    const int32_t f1 = std::min(f0 + 1, kFramesPerTable - 1);
    const float fFrac = m - static_cast<float>(f0);

    float p = phase - std::floor(phase);
    if (p < 0.0f || p >= 1.0f) p = 0.0f;
    const float sPos = p * static_cast<float>(kSamplesPerFrame);
    const int32_t s0 = static_cast<int32_t>(sPos) & (kSamplesPerFrame - 1);
    const float sFrac = sPos - std::floor(sPos);

    // Choose octave mipmap so highest partial stays comfortably below Nyquist (~17-19 kHz max)
    const float absInc = std::fabs(phaseInc);
    const float mipPos = (absInc > (1.0f / 360.0f))
        ? std::clamp(std::log2(absInc * 360.0f), 0.0f, static_cast<float>(kNumMipLevels - 1))
        : 0.0f;
    const int32_t m0 = static_cast<int32_t>(mipPos);
    const int32_t m1 = std::min(m0 + 1, kNumMipLevels - 1);
    const float mFrac = mipPos - static_cast<float>(m0);

    const float vM0 = sampleMip(t, m0, f0, f1, fFrac, s0, sFrac);
    if (mFrac <= 1e-4f || m1 == m0) {
        return vM0;
    }
    const float vM1 = sampleMip(t, m1, f0, f1, fFrac, s0, sFrac);
    return vM0 + (vM1 - vM0) * mFrac;
}

void WavetableBank::renderPreviewWave(int32_t tableIndex, float morph, float* outSamples, int32_t count) const noexcept {
    if (!outSamples || count <= 0) return;
    for (int32_t i = 0; i < count; ++i) {
        const float phase = static_cast<float>(i) / static_cast<float>(count);
        outSamples[i] = sample(tableIndex, morph, phase);
    }
}

} // namespace irideswave::wavetable
