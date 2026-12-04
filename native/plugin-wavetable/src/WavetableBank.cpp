#include "irideswave/wavetable/WavetableBank.h"
#include <algorithm>
#include <cmath>

namespace irideswave::wavetable {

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
        "Digital Glass"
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
}

void WavetableBank::normalizeFrame(int32_t t, int32_t f) {
    float maxAbs = 0.0f;
    float mean = 0.0f;
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        mean += tables_[t][f][i];
    }
    mean /= static_cast<float>(kSamplesPerFrame);
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        tables_[t][f][i] -= mean;
        maxAbs = std::max(maxAbs, std::fabs(tables_[t][f][i]));
    }
    const float scale = (maxAbs > 1e-5f) ? (0.95f / maxAbs) : 1.0f;
    for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
        tables_[t][f][i] *= scale;
    }
    tables_[t][f][kSamplesPerFrame] = tables_[t][f][0];
}

void WavetableBank::buildBasicShapes(int32_t idx) {
    // Smooth morph: Sine -> Triangle -> Sawtooth -> Square -> Narrow Pulse
    constexpr int32_t kMaxHarmonics = 28;
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sine = std::sin(phase);
            float tri = 0.0f;
            float saw = 0.0f;
            float sqr = 0.0f;
            float pulse = 0.0f;

            for (int32_t h = 1; h <= kMaxHarmonics; ++h) {
                const float hf = static_cast<float>(h);
                const float s = std::sin(hf * phase);
                // Gibbs-damped Lanczos window for cleaner high harmonics
                const float x = kPi * hf / static_cast<float>(kMaxHarmonics + 1);
                const float sigma = std::sin(x) / x;

                saw += (sigma / hf) * ((h % 2 == 0) ? -s : s);
                if (h % 2 == 1) {
                    const float sign = (((h - 1) / 2) % 2 == 0) ? 1.0f : -1.0f;
                    tri += (sigma * sign / (hf * hf)) * s;
                    sqr += (sigma / hf) * s;
                }
                // 20% duty cycle pulse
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
            tables_[idx][f][i] = v;
        }
        normalizeFrame(idx, f);
    }
}

void WavetableBank::buildAnalogWarmth(int32_t idx) {
    // Saturated harmonic sweep from warm muted saw to rich brassy wavefold
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float brightness = 0.4f + pos * 2.4f;
        const float fold = 1.0f + pos * 1.8f;
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            float sum = 0.0f;
            for (int32_t h = 1; h <= 24; ++h) {
                const float hf = static_cast<float>(h);
                const float amp = std::exp(-0.18f * (hf - 1.0f) / brightness) / std::sqrt(hf);
                sum += amp * std::sin(hf * phase + 0.12f * hf * pos);
            }
            tables_[idx][f][i] = std::tanh(sum * fold);
        }
        normalizeFrame(idx, f);
    }
}

void WavetableBank::buildHarmonicFm(int32_t idx) {
    // Vital-style FM index sweep (ratio 2:1 -> 3:1 blend)
    for (int32_t f = 0; f < kFramesPerTable; ++f) {
        const float pos = static_cast<float>(f) / static_cast<float>(kFramesPerTable - 1);
        const float modIndex = pos * 3.8f;
        for (int32_t i = 0; i < kSamplesPerFrame; ++i) {
            const float phase = kTwoPi * static_cast<float>(i) / static_cast<float>(kSamplesPerFrame);
            const float mod = std::sin(2.0f * phase) * (1.0f - pos * 0.4f)
                            + std::sin(3.0f * phase) * (pos * 0.4f);
            tables_[idx][f][i] = std::sin(phase + modIndex * mod);
        }
        normalizeFrame(idx, f);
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
            for (int32_t h = 1; h <= 24; ++h) {
                const float hf = static_cast<float>(h);
                const float g1 = std::exp(-0.5f * ((hf - c1) * (hf - c1)) / 1.8f);
                const float g2 = 0.65f * std::exp(-0.5f * ((hf - c2) * (hf - c2)) / 2.6f);
                const float amp = (0.18f / hf) + g1 + g2;
                sum += amp * std::sin(hf * phase);
            }
            tables_[idx][f][i] = sum;
        }
        normalizeFrame(idx, f);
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
            sum += (0.20f * pos * pos) * std::sin(15.0f * phase);
            tables_[idx][f][i] = sum;
        }
        normalizeFrame(idx, f);
    }
}

float WavetableBank::sample(int32_t tableIndex, float morph, float phase) const noexcept {
    const int32_t t = std::clamp(tableIndex, 0, kNumWavetables - 1);
    const float m = std::clamp(morph, 0.0f, 1.0f) * static_cast<float>(kFramesPerTable - 1);
    const int32_t f0 = static_cast<int32_t>(m);
    const int32_t f1 = std::min(f0 + 1, kFramesPerTable - 1);
    const float fFrac = m - static_cast<float>(f0);

    // Wrap phase cleanly into [0, 1)
    float p = phase - std::floor(phase);
    const float sPos = p * static_cast<float>(kSamplesPerFrame);
    const int32_t s0 = static_cast<int32_t>(sPos) & (kSamplesPerFrame - 1);
    const float sFrac = sPos - std::floor(sPos);

    const float v0 = tables_[t][f0][s0] + (tables_[t][f0][s0 + 1] - tables_[t][f0][s0]) * sFrac;
    const float v1 = tables_[t][f1][s0] + (tables_[t][f1][s0 + 1] - tables_[t][f1][s0]) * sFrac;
    return v0 + (v1 - v0) * fFrac;
}

void WavetableBank::renderPreviewWave(int32_t tableIndex, float morph, float* outSamples, int32_t count) const noexcept {
    if (!outSamples || count <= 0) return;
    for (int32_t i = 0; i < count; ++i) {
        const float phase = static_cast<float>(i) / static_cast<float>(count);
        outSamples[i] = sample(tableIndex, morph, phase);
    }
}

} // namespace irideswave::wavetable
