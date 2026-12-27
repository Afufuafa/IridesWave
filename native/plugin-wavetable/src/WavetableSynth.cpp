#include "irideswave/wavetable/WavetableSynth.h"
#include "irideswave/core/ScopedNoDenormals.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace irideswave::wavetable {

namespace {

inline float mapEnvTime(float norm, float minSec, float maxSec) noexcept {
    const float n = std::clamp(norm, 0.0f, 1.0f);
    return minSec + (maxSec - minSec) * (n * n * n); // Musical exponential taper
}

inline float mapCutoffHz(float norm) noexcept {
    const float n = std::clamp(norm, 0.0f, 1.0f);
    return 40.0f * std::pow(450.0f, n); // 40 Hz -> 18,000 Hz
}

inline float nextNoiseBipolar(uint32_t& state) noexcept {
    uint32_t x = (state != 0u) ? state : 0x6D2B79F5u;
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    state = x;
    return static_cast<float>(x) * (2.0f / 4294967295.0f) - 1.0f;
}

/**
 * Nonlinear phase warp for OSC1:
 *  - [0.0, 0.5]: smooth asymmetric PWM / Bend
 *  - (0.5, 1.0]: smooth Bend + continuous self-fold/sync style harmonic morph
 */
inline float warpPhase(float p, float warp) noexcept {
    const float b = std::clamp(warp * 2.0f, 0.0f, 1.0f);
    const float pivot = 0.5f - 0.36f * b; // 0.5 -> 0.14
    float bent = (p < pivot)
        ? (0.5f * (p / pivot))
        : (0.5f + 0.5f * ((p - pivot) / (1.0f - pivot)));

    if (warp > 0.5f) {
        const float syncAmt = (warp - 0.5f) * 2.0f; // 0..1
        // Windowed hard-sync style phase multiplier blended smoothly with bent phase
        const float mult = 1.0f + syncAmt * 3.0f;   // 1x..4x
        const float syncP = bent * mult;
        const float folded = syncP + syncAmt * 0.18f * std::sin(kTwoPi * bent * 2.0f);
        bent = bent + (folded - bent) * (0.45f + 0.55f * syncAmt);
    }
    return bent;
}

struct StateBlobV1 {
    uint32_t magic;
    uint32_t version;
    float values[kParamCountV1];
};

struct StateBlobV2 {
    uint32_t magic;
    uint32_t version;
    float values[kParamCount];
};

constexpr uint32_t kStateMagic     = 0x4E575431u; // "NWT1"
constexpr uint32_t kStateVersionV1 = 1u;
constexpr uint32_t kStateVersionV2 = 2u;

} // namespace

// ============================================================================
// ADSR Envelope
// ============================================================================
float WavetableSynth::Adsr::next(float attackSec, float decaySec, float sustain, float releaseSec, float invSr) noexcept {
    switch (stage) {
        case Stage::Idle:
            value = 0.0f;
            return 0.0f;

        case Stage::Attack: {
            const float step = invSr / std::max(0.0015f, attackSec);
            value += step;
            if (value >= 1.0f) {
                value = 1.0f;
                stage = Stage::Decay;
            }
            return value;
        }

        case Stage::Decay: {
            const float coeff = std::exp(-4.5f * invSr / std::max(0.005f, decaySec));
            value = sustain + (value - sustain) * coeff;
            if (std::fabs(value - sustain) < 1e-4f) {
                value = sustain;
                stage = Stage::Sustain;
            }
            return value;
        }

        case Stage::Sustain:
            value = sustain;
            return value;

        case Stage::Release: {
            const float coeff = std::exp(-4.5f * invSr / std::max(0.005f, releaseSec));
            value *= coeff;
            if (value < 1e-4f) {
                value = 0.0f;
                stage = Stage::Idle;
            }
            return value;
        }
    }
    return 0.0f;
}

// ============================================================================
// TPT / ZDF State-Variable Filter (Andrew Simper Cytomic formulation)
// ============================================================================
void WavetableSynth::ZdfSvf::processStereo(float& l, float& r, float cutoffHz, float res,
                                           int32_t mode, float sampleRate) noexcept {
    const float fc = std::clamp(cutoffHz, 25.0f, sampleRate * 0.44f);
    const float g  = std::tan(kPi * fc / sampleRate);
    const float k  = 2.0f - 1.92f * std::clamp(res, 0.0f, 0.98f); // Damping
    const float a1 = 1.0f / (1.0f + g * (g + k));
    const float a2 = g * a1;
    const float a3 = g * a2;

    auto stepChannel = [&](float v0, float& ic1, float& ic2) -> float {
        const float v3 = v0 - ic2;
        const float v1 = a1 * ic1 + a2 * v3;
        const float v2 = ic2 + a2 * ic1 + a3 * v3;
        ic1 = 2.0f * v1 - ic1;
        ic2 = 2.0f * v2 - ic2;
        switch (mode) {
            case 1:  return v1;                  // Bandpass
            case 2:  return v0 - k * v1 - v2;    // Highpass
            default: return v2;                  // Lowpass
        }
    };

    l = stepChannel(l, ic1L, ic2L);
    r = stepChannel(r, ic1R, ic2R);
}

// ============================================================================
// WavetableSynth
// ============================================================================
WavetableSynth::WavetableSynth() {
    const ParamSpec* specs = getParamSpecs();
    for (int32_t i = 0; i < kParamCount; ++i) {
        params_[static_cast<size_t>(i)].store(specs[i].defaultVal, std::memory_order_relaxed);
    }
    for (int32_t i = 0; i < kMaxPolyphony; ++i) {
        const uint32_t idx = static_cast<uint32_t>(i + 1);
        voices_[static_cast<size_t>(i)].rngL = 0x13579BDFu ^ (idx * 0x9E3779B9u);
        voices_[static_cast<size_t>(i)].rngR = 0x2468ACE1u ^ (idx * 0x85EBCA6Bu);
    }
    // Ensure wavetable bank (and mipmaps) are precomputed before audio thread starts
    (void)WavetableBank::instance();
}

void WavetableSynth::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    invSampleRate_ = static_cast<float>(1.0 / sampleRate_);
    reset();
}

void WavetableSynth::reset() noexcept {
    for (int32_t i = 0; i < kMaxPolyphony; ++i) {
        auto& v = voices_[static_cast<size_t>(i)];
        v.active = false;
        v.keyHeld = false;
        v.sustained = false;
        v.note = -1;
        v.currentNote = 60.0f;
        v.aftertouch = 0.0f;
        v.noiseLpL = 0.0f;
        v.noiseLpR = 0.0f;
        v.ampEnv.reset();
        v.modEnv.reset();
        v.filter.reset();
    }
    monoStackSize_ = 0;
    lastPlayedNote_ = -1.0f;
    std::memset(chorusBufL_, 0, sizeof(chorusBufL_));
    std::memset(chorusBufR_, 0, sizeof(chorusBufR_));
    chorusWritePos_ = 0;
    lfoPhase_ = 0.0f;
    lfoShValue_ = 0.0f;
    chorusLfoPhase_ = 0.0f;
    pitchBendSemitones_ = 0.0f;
    channelPressure_ = 0.0f;
    cc74Brightness_ = 0.0f;
    modWheel_ = 0.0f;
    sustainPedal_ = false;
}

ParameterDescriptor WavetableSynth::getParameterDescriptor(int32_t index) const {
    if (index < 0 || index >= kParamCount) return {};
    const auto& s = getParamSpecs()[index];
    return ParameterDescriptor{s.id, s.name, s.group, s.minVal, s.maxVal, s.defaultVal, s.unit};
}

void WavetableSynth::setParameter(int32_t paramId, float value) noexcept {
    if (paramId < 0 || paramId >= kParamCount) return;
    const auto& s = getParamSpecs()[paramId];
    const float clamped = std::clamp(value, s.minVal, s.maxVal);
    params_[static_cast<size_t>(paramId)].store(clamped, std::memory_order_relaxed);
    if (paramId == kPresetIndex) {
        loadFactoryPreset(static_cast<FactoryPreset>(static_cast<int32_t>(std::lround(clamped))));
    }
}

float WavetableSynth::getParameter(int32_t paramId) const noexcept {
    if (paramId < 0 || paramId >= kParamCount) return 0.0f;
    return params_[static_cast<size_t>(paramId)].load(std::memory_order_relaxed);
}

void WavetableSynth::setParameterNormalized(int32_t paramId, float norm01) noexcept {
    if (paramId < 0 || paramId >= kParamCount) return;
    const auto& s = getParamSpecs()[paramId];
    const float plain = s.minVal + std::clamp(norm01, 0.0f, 1.0f) * (s.maxVal - s.minVal);
    setParameter(paramId, plain);
}

float WavetableSynth::getParameterNormalized(int32_t paramId) const noexcept {
    if (paramId < 0 || paramId >= kParamCount) return 0.0f;
    const auto& s = getParamSpecs()[paramId];
    const float span = s.maxVal - s.minVal;
    if (span <= 1e-6f) return 0.0f;
    return std::clamp((getParameter(paramId) - s.minVal) / span, 0.0f, 1.0f);
}

void WavetableSynth::loadFactoryPreset(FactoryPreset preset) noexcept {
    const ParamSpec* specs = getParamSpecs();
    auto set = [&](ParamId id, float val) {
        const auto& s = specs[id];
        params_[static_cast<size_t>(id)].store(std::clamp(val, s.minVal, s.maxVal), std::memory_order_relaxed);
    };

    // Reset all 36 parameters cleanly to defaults so no stale values leak across presets
    for (int32_t i = 0; i < kParamCount; ++i) {
        params_[static_cast<size_t>(i)].store(specs[i].defaultVal, std::memory_order_relaxed);
    }
    const int32_t presetIdx = std::clamp(static_cast<int32_t>(preset), 0, kNumFactoryPresets - 1);
    params_[static_cast<size_t>(kPresetIndex)].store(static_cast<float>(presetIdx), std::memory_order_relaxed);

    switch (static_cast<FactoryPreset>(presetIdx)) {
        case FactoryPreset::InitSaw:
            set(kOsc1Table, 0.0f); set(kOsc1Morph, 0.50f); set(kOsc1Unison, 1.0f); set(kOsc1Detune, 0.0f); set(kOsc1Level, 0.85f);
            set(kOsc2Table, 0.0f); set(kOsc2Morph, 0.50f); set(kOsc2Semitone, 0.0f); set(kOsc2Level, 0.0f);
            set(kSubLevel, 0.0f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.78f); set(kFilterRes, 0.15f); set(kFilterEnvAmt, 0.25f);
            set(kAmpAttack, 0.02f); set(kAmpDecay, 0.25f); set(kAmpSustain, 0.80f); set(kAmpRelease, 0.20f);
            set(kModAttack, 0.02f); set(kModDecay, 0.25f); set(kModSustain, 0.20f); set(kModRelease, 0.20f);
            set(kLfoRate, 0.25f); set(kLfoToMorph, 0.0f); set(kLfoToCutoff, 0.0f); set(kChorusMix, 0.0f);
            set(kOsc1Warp, 0.0f); set(kNoiseLevel, 0.0f); set(kFilterDrive, 0.0f); set(kGlideTime, 0.0f);
            set(kLfoShape, 0.0f); set(kLfoToPitch, 0.0f); set(kUnisonSpread, 0.75f); set(kVoiceMode, 0.0f);
            break;

        case FactoryPreset::SupersawLead:
            set(kOsc1Table, 1.0f); set(kOsc1Morph, 0.75f); set(kOsc1Unison, 7.0f); set(kOsc1Detune, 0.36f); set(kOsc1Level, 0.90f);
            set(kOsc2Table, 0.0f); set(kOsc2Morph, 0.50f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.35f);
            set(kSubLevel, 0.20f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.72f); set(kFilterRes, 0.28f); set(kFilterEnvAmt, 0.38f);
            set(kAmpAttack, 0.03f); set(kAmpDecay, 0.30f); set(kAmpSustain, 0.78f); set(kAmpRelease, 0.28f);
            set(kModAttack, 0.01f); set(kModDecay, 0.32f); set(kModSustain, 0.25f); set(kModRelease, 0.25f);
            set(kLfoRate, 0.30f); set(kLfoToMorph, 0.22f); set(kLfoToCutoff, 0.08f); set(kChorusMix, 0.32f);
            set(kFilterDrive, 0.14f); set(kUnisonSpread, 0.88f);
            break;

        case FactoryPreset::DeepSubBass:
            set(kOsc1Table, 1.0f); set(kOsc1Morph, 0.28f); set(kOsc1Unison, 2.0f); set(kOsc1Detune, 0.12f); set(kOsc1Level, 0.75f);
            set(kOsc2Table, 2.0f); set(kOsc2Morph, 0.20f); set(kOsc2Semitone, 0.0f); set(kOsc2Level, 0.25f);
            set(kSubLevel, 0.85f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.34f); set(kFilterRes, 0.30f); set(kFilterEnvAmt, 0.45f);
            set(kAmpAttack, 0.01f); set(kAmpDecay, 0.28f); set(kAmpSustain, 0.70f); set(kAmpRelease, 0.18f);
            set(kModAttack, 0.005f); set(kModDecay, 0.22f); set(kModSustain, 0.05f); set(kModRelease, 0.15f);
            set(kLfoRate, 0.15f); set(kLfoToMorph, 0.10f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.05f);
            set(kFilterDrive, 0.22f); set(kGlideTime, 0.10f); set(kUnisonSpread, 0.30f);
            break;

        case FactoryPreset::FormantPad:
            set(kOsc1Table, 3.0f); set(kOsc1Morph, 0.40f); set(kOsc1Unison, 5.0f); set(kOsc1Detune, 0.30f); set(kOsc1Level, 0.80f);
            set(kOsc2Table, 4.0f); set(kOsc2Morph, 0.65f); set(kOsc2Semitone, 7.0f); set(kOsc2Level, 0.45f);
            set(kSubLevel, 0.25f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.56f); set(kFilterRes, 0.22f); set(kFilterEnvAmt, 0.25f);
            set(kAmpAttack, 0.42f); set(kAmpDecay, 0.45f); set(kAmpSustain, 0.85f); set(kAmpRelease, 0.52f);
            set(kModAttack, 0.38f); set(kModDecay, 0.50f); set(kModSustain, 0.40f); set(kModRelease, 0.45f);
            set(kLfoRate, 0.18f); set(kLfoToMorph, 0.45f); set(kLfoToCutoff, 0.16f); set(kChorusMix, 0.48f);
            set(kLfoShape, 1.0f); set(kUnisonSpread, 0.85f); set(kNoiseLevel, 0.04f);
            break;

        case FactoryPreset::GlassPluck:
            set(kOsc1Table, 4.0f); set(kOsc1Morph, 0.72f); set(kOsc1Unison, 3.0f); set(kOsc1Detune, 0.18f); set(kOsc1Level, 0.85f);
            set(kOsc2Table, 2.0f); set(kOsc2Morph, 0.55f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.45f);
            set(kSubLevel, 0.10f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.42f); set(kFilterRes, 0.25f); set(kFilterEnvAmt, 0.65f);
            set(kAmpAttack, 0.005f); set(kAmpDecay, 0.34f); set(kAmpSustain, 0.0f); set(kAmpRelease, 0.26f);
            set(kModAttack, 0.005f); set(kModDecay, 0.22f); set(kModSustain, 0.0f); set(kModRelease, 0.18f);
            set(kLfoRate, 0.35f); set(kLfoToMorph, 0.15f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.28f);
            set(kUnisonSpread, 0.70f);
            break;

        case FactoryPreset::HyperSawAnthem:
            set(kOsc1Table, 5.0f); set(kOsc1Morph, 0.72f); set(kOsc1Unison, 7.0f); set(kOsc1Detune, 0.44f); set(kOsc1Level, 0.92f);
            set(kOsc2Table, 5.0f); set(kOsc2Morph, 0.60f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.42f);
            set(kSubLevel, 0.26f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.76f); set(kFilterRes, 0.20f); set(kFilterEnvAmt, 0.34f);
            set(kAmpAttack, 0.02f); set(kAmpDecay, 0.34f); set(kAmpSustain, 0.82f); set(kAmpRelease, 0.32f);
            set(kModAttack, 0.01f); set(kModDecay, 0.30f); set(kModSustain, 0.30f); set(kModRelease, 0.25f);
            set(kLfoRate, 0.26f); set(kLfoToMorph, 0.18f); set(kLfoToCutoff, 0.06f); set(kChorusMix, 0.44f);
            set(kOsc1Warp, 0.18f); set(kNoiseLevel, 0.06f); set(kFilterDrive, 0.25f);
            set(kLfoShape, 0.0f); set(kLfoToPitch, 0.04f); set(kUnisonSpread, 0.96f); set(kVoiceMode, 0.0f);
            break;

        case FactoryPreset::Acid303Bass:
            set(kOsc1Table, 6.0f); set(kOsc1Morph, 0.48f); set(kOsc1Unison, 1.0f); set(kOsc1Detune, 0.0f); set(kOsc1Level, 0.92f);
            set(kOsc2Table, 0.0f); set(kOsc2Morph, 0.50f); set(kOsc2Semitone, -12.0f); set(kOsc2Level, 0.18f);
            set(kSubLevel, 0.35f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.26f); set(kFilterRes, 0.74f); set(kFilterEnvAmt, 0.78f);
            set(kAmpAttack, 0.004f); set(kAmpDecay, 0.26f); set(kAmpSustain, 0.35f); set(kAmpRelease, 0.14f);
            set(kModAttack, 0.004f); set(kModDecay, 0.22f); set(kModSustain, 0.08f); set(kModRelease, 0.12f);
            set(kLfoRate, 0.38f); set(kLfoToMorph, 0.16f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.06f);
            set(kOsc1Warp, 0.22f); set(kNoiseLevel, 0.0f); set(kFilterDrive, 0.62f); set(kGlideTime, 0.30f);
            set(kLfoShape, 2.0f); set(kLfoToPitch, 0.0f); set(kUnisonSpread, 0.0f); set(kVoiceMode, 1.0f);
            break;

        case FactoryPreset::EtherealChoir:
            set(kOsc1Table, 7.0f); set(kOsc1Morph, 0.35f); set(kOsc1Unison, 5.0f); set(kOsc1Detune, 0.32f); set(kOsc1Level, 0.84f);
            set(kOsc2Table, 3.0f); set(kOsc2Morph, 0.55f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.38f);
            set(kSubLevel, 0.22f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.60f); set(kFilterRes, 0.18f); set(kFilterEnvAmt, 0.20f);
            set(kAmpAttack, 0.52f); set(kAmpDecay, 0.48f); set(kAmpSustain, 0.88f); set(kAmpRelease, 0.62f);
            set(kModAttack, 0.45f); set(kModDecay, 0.52f); set(kModSustain, 0.48f); set(kModRelease, 0.55f);
            set(kLfoRate, 0.18f); set(kLfoToMorph, 0.52f); set(kLfoToCutoff, 0.12f); set(kChorusMix, 0.56f);
            set(kOsc1Warp, 0.08f); set(kNoiseLevel, 0.10f); set(kFilterDrive, 0.08f); set(kGlideTime, 0.0f);
            set(kLfoShape, 1.0f); set(kLfoToPitch, 0.07f); set(kUnisonSpread, 0.92f); set(kVoiceMode, 0.0f);
            break;

        case FactoryPreset::CrystalFmBell:
            set(kOsc1Table, 8.0f); set(kOsc1Morph, 0.58f); set(kOsc1Unison, 3.0f); set(kOsc1Detune, 0.16f); set(kOsc1Level, 0.88f);
            set(kOsc2Table, 4.0f); set(kOsc2Morph, 0.72f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.48f);
            set(kSubLevel, 0.08f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.52f); set(kFilterRes, 0.18f); set(kFilterEnvAmt, 0.55f);
            set(kAmpAttack, 0.002f); set(kAmpDecay, 0.56f); set(kAmpSustain, 0.0f); set(kAmpRelease, 0.52f);
            set(kModAttack, 0.002f); set(kModDecay, 0.36f); set(kModSustain, 0.0f); set(kModRelease, 0.32f);
            set(kLfoRate, 0.32f); set(kLfoToMorph, 0.24f); set(kLfoToCutoff, 0.08f); set(kChorusMix, 0.36f);
            set(kOsc1Warp, 0.14f); set(kNoiseLevel, 0.05f); set(kFilterDrive, 0.10f); set(kGlideTime, 0.0f);
            set(kLfoShape, 3.0f); set(kLfoToPitch, 0.03f); set(kUnisonSpread, 0.82f); set(kVoiceMode, 0.0f);
            break;

        case FactoryPreset::MonoGlideLead:
            set(kOsc1Table, 0.0f); set(kOsc1Morph, 0.54f); set(kOsc1Unison, 3.0f); set(kOsc1Detune, 0.18f); set(kOsc1Level, 0.88f);
            set(kOsc2Table, 1.0f); set(kOsc2Morph, 0.65f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.30f);
            set(kSubLevel, 0.18f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.68f); set(kFilterRes, 0.32f); set(kFilterEnvAmt, 0.32f);
            set(kAmpAttack, 0.01f); set(kAmpDecay, 0.28f); set(kAmpSustain, 0.84f); set(kAmpRelease, 0.24f);
            set(kModAttack, 0.01f); set(kModDecay, 0.24f); set(kModSustain, 0.28f); set(kModRelease, 0.20f);
            set(kLfoRate, 0.68f); set(kLfoToMorph, 0.12f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.28f);
            set(kOsc1Warp, 0.36f); set(kNoiseLevel, 0.02f); set(kFilterDrive, 0.34f); set(kGlideTime, 0.44f);
            set(kLfoShape, 0.0f); set(kLfoToPitch, 0.16f); set(kUnisonSpread, 0.65f); set(kVoiceMode, 1.0f);
            break;
    }
}

int32_t WavetableSynth::getActiveVoiceCount() const noexcept {
    int32_t count = 0;
    for (const auto& v : voices_) {
        if (v.active) ++count;
    }
    return count;
}

std::vector<uint8_t> WavetableSynth::saveState() const {
    StateBlobV2 blob{};
    blob.magic = kStateMagic;
    blob.version = kStateVersionV2;
    for (int32_t i = 0; i < kParamCount; ++i) {
        blob.values[i] = params_[static_cast<size_t>(i)].load(std::memory_order_relaxed);
    }
    std::vector<uint8_t> out(sizeof(StateBlobV2));
    std::memcpy(out.data(), &blob, sizeof(StateBlobV2));
    return out;
}

bool WavetableSynth::loadState(const uint8_t* data, size_t size) {
    if (!data || size < (sizeof(uint32_t) * 2)) return false;
    uint32_t magic = 0;
    uint32_t version = 0;
    std::memcpy(&magic, data, sizeof(uint32_t));
    std::memcpy(&version, data + sizeof(uint32_t), sizeof(uint32_t));
    if (magic != kStateMagic) return false;

    const ParamSpec* specs = getParamSpecs();
    auto storeSafe = [&](int32_t idx, float val) {
        if (idx == kPresetIndex) return; // Keep explicit parameter values intact
        const float safeVal = std::isfinite(val)
            ? std::clamp(val, specs[idx].minVal, specs[idx].maxVal)
            : specs[idx].defaultVal;
        params_[static_cast<size_t>(idx)].store(safeVal, std::memory_order_relaxed);
    };

    if (version == kStateVersionV2 && size >= sizeof(StateBlobV2)) {
        StateBlobV2 blob{};
        std::memcpy(&blob, data, sizeof(StateBlobV2));
        for (int32_t i = 0; i < kParamCount; ++i) {
            storeSafe(i, blob.values[i]);
        }
        return true;
    }

    if (version == kStateVersionV1 && size >= sizeof(StateBlobV1)) {
        StateBlobV1 blob{};
        std::memcpy(&blob, data, sizeof(StateBlobV1));
        for (int32_t i = 0; i < kParamCountV1; ++i) {
            storeSafe(i, blob.values[i]);
        }
        // Reset newly added v2 parameters to safe defaults
        for (int32_t i = kParamCountV1; i < kParamCount; ++i) {
            params_[static_cast<size_t>(i)].store(specs[i].defaultVal, std::memory_order_relaxed);
        }
        return true;
    }

    return false;
}

void WavetableSynth::pushMonoNote(uint8_t channel, uint8_t note, float velocity) noexcept {
    removeMonoNote(channel, note);
    if (monoStackSize_ >= kMaxPolyphony) {
        for (int32_t i = 1; i < kMaxPolyphony; ++i) {
            monoStack_[static_cast<size_t>(i - 1)] = monoStack_[static_cast<size_t>(i)];
        }
        monoStackSize_ = kMaxPolyphony - 1;
    }
    monoStack_[static_cast<size_t>(monoStackSize_++)] = HeldNote{channel, note, velocity};
}

void WavetableSynth::removeMonoNote(uint8_t channel, uint8_t note) noexcept {
    int32_t write = 0;
    for (int32_t read = 0; read < monoStackSize_; ++read) {
        const auto& hn = monoStack_[static_cast<size_t>(read)];
        if (hn.channel == channel && hn.note == note) continue;
        monoStack_[static_cast<size_t>(write++)] = hn;
    }
    monoStackSize_ = write;
}

void WavetableSynth::releaseSustainedVoices() noexcept {
    const bool monoMode = getParameter(kVoiceMode) >= 0.5f;
    if (monoMode) {
        Voice& v = voices_[0];
        if (v.active && v.sustained) {
            v.sustained = false;
            if (monoStackSize_ > 0) {
                const auto& top = monoStack_[static_cast<size_t>(monoStackSize_ - 1)];
                v.note = top.note;
                v.channel = top.channel;
                v.keyHeld = true;
            } else {
                v.keyHeld = false;
                v.ampEnv.noteOff();
                v.modEnv.noteOff();
            }
        }
        return;
    }

    for (auto& v : voices_) {
        if (v.active && v.sustained) {
            v.sustained = false;
            v.keyHeld = false;
            v.ampEnv.noteOff();
            v.modEnv.noteOff();
        }
    }
}

void WavetableSynth::noteOn(uint8_t channel, uint8_t note, float velocity) noexcept {
    const float clampedVel = std::clamp(velocity, 0.05f, 1.0f);
    const bool monoMode = getParameter(kVoiceMode) >= 0.5f;
    const bool hasGlide = getParameter(kGlideTime) > 1e-4f;

    if (monoMode) {
        // Silence any stray poly voices if mode was switched while notes rang
        for (int32_t i = 1; i < kMaxPolyphony; ++i) {
            voices_[static_cast<size_t>(i)].active = false;
            voices_[static_cast<size_t>(i)].keyHeld = false;
            voices_[static_cast<size_t>(i)].sustained = false;
            voices_[static_cast<size_t>(i)].ampEnv.reset();
            voices_[static_cast<size_t>(i)].modEnv.reset();
        }

        Voice& v = voices_[0];
        const bool wasLegato = (v.active && v.keyHeld && monoStackSize_ > 0);
        pushMonoNote(channel, note, clampedVel);

        v.note = note;
        v.channel = channel;
        v.keyHeld = true;
        v.sustained = false;
        v.age = ++voiceAgeCounter_;

        if (wasLegato) {
            // Legato: glide pitch smoothly without retriggering envelopes or resetting phases/filter
            v.velocity = v.velocity * 0.5f + clampedVel * 0.5f;
            lastPlayedNote_ = static_cast<float>(note);
            return;
        }

        v.active = true;
        v.velocity = clampedVel;
        v.aftertouch = 0.0f;
        v.currentNote = (hasGlide && lastPlayedNote_ >= 0.0f) ? lastPlayedNote_ : static_cast<float>(note);
        lastPlayedNote_ = static_cast<float>(note);

        for (int32_t u = 0; u < kMaxUnisonVoices; ++u) {
            v.osc1Phase[u] = static_cast<float>(u) * 0.14159f;
        }
        v.osc2Phase = 0.0f;
        v.subPhase = 0.0f;
        v.filter.reset();
        v.ampEnv.noteOn();
        v.modEnv.noteOn();
        return;
    }

    // Polyphonic allocation: reuse same note or pick idle voice, else steal oldest voice
    Voice* chosen = nullptr;
    for (auto& v : voices_) {
        if (v.active && v.note == note && v.channel == channel) {
            chosen = &v;
            break;
        }
    }
    if (!chosen) {
        for (auto& v : voices_) {
            if (!v.active) {
                chosen = &v;
                break;
            }
        }
    }
    if (!chosen) {
        chosen = &voices_[0];
        for (auto& v : voices_) {
            if (v.age < chosen->age) chosen = &v;
        }
    }

    chosen->active = true;
    chosen->keyHeld = true;
    chosen->sustained = false;
    chosen->note = note;
    chosen->currentNote = (hasGlide && lastPlayedNote_ >= 0.0f) ? lastPlayedNote_ : static_cast<float>(note);
    lastPlayedNote_ = static_cast<float>(note);
    chosen->channel = channel;
    chosen->velocity = clampedVel;
    chosen->aftertouch = 0.0f;
    chosen->age = ++voiceAgeCounter_;

    // Deterministic spread of initial unison phases to avoid massive click on attack
    for (int32_t u = 0; u < kMaxUnisonVoices; ++u) {
        chosen->osc1Phase[u] = static_cast<float>(u) * 0.14159f;
    }
    chosen->osc2Phase = 0.0f;
    chosen->subPhase = 0.0f;
    chosen->noiseLpL = 0.0f;
    chosen->noiseLpR = 0.0f;
    chosen->filter.reset();
    chosen->ampEnv.noteOn();
    chosen->modEnv.noteOn();
}

void WavetableSynth::noteOff(uint8_t channel, uint8_t note) noexcept {
    const bool monoMode = getParameter(kVoiceMode) >= 0.5f;
    if (monoMode) {
        removeMonoNote(channel, note);
        Voice& v = voices_[0];
        if (!v.active) return;

        if (monoStackSize_ > 0) {
            const auto& top = monoStack_[static_cast<size_t>(monoStackSize_ - 1)];
            v.note = top.note;
            v.channel = top.channel;
            v.keyHeld = true;
            v.sustained = false;
            lastPlayedNote_ = static_cast<float>(top.note);
            return;
        }

        v.keyHeld = false;
        if (sustainPedal_) {
            v.sustained = true;
        } else {
            v.sustained = false;
            v.ampEnv.noteOff();
            v.modEnv.noteOff();
        }
        return;
    }

    for (auto& v : voices_) {
        if (v.active && v.note == note && v.channel == channel) {
            v.keyHeld = false;
            if (sustainPedal_) {
                v.sustained = true;
            } else {
                v.sustained = false;
                v.ampEnv.noteOff();
                v.modEnv.noteOff();
            }
        }
    }
}

void WavetableSynth::handleMidiEvent(const MidiEvent& ev) noexcept {
    switch (ev.kind) {
        case UmpMessageKind::NoteOn:
            noteOn(ev.channel, ev.noteOrCc, ev.value);
            break;
        case UmpMessageKind::NoteOff:
            noteOff(ev.channel, ev.noteOrCc);
            break;
        case UmpMessageKind::PitchBend:
            pitchBendSemitones_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f; // +/- 12 semitones (+/- 1 octave)
            break;
        case UmpMessageKind::ControlChange:
            if (ev.noteOrCc == 1) {
                // Non-destructive Mod Wheel modulation source
                modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.noteOrCc == 64) {
                // Sustain pedal
                const bool down = (ev.value >= 0.5f);
                if (sustainPedal_ && !down) {
                    releaseSustainedVoices();
                }
                sustainPedal_ = down;
            } else if (ev.noteOrCc == 74) {
                cc74Brightness_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.noteOrCc == 123 || ev.noteOrCc == 120) {
                // All Notes Off / All Sound Off
                channelPressure_ = 0.0f;
                cc74Brightness_ = 0.0f;
                modWheel_ = 0.0f;
                sustainPedal_ = false;
                monoStackSize_ = 0;
                for (auto& v : voices_) {
                    v.aftertouch = 0.0f;
                    v.keyHeld = false;
                    v.sustained = false;
                    v.ampEnv.noteOff();
                    v.modEnv.noteOff();
                }
            }
            break;
        case UmpMessageKind::PolyAftertouch: {
            const float p = std::clamp(ev.value, 0.0f, 1.0f);
            for (auto& v : voices_) {
                if (v.active && v.note == ev.noteOrCc && v.channel == ev.channel) {
                    v.aftertouch = p;
                }
            }
            break;
        }
        case UmpMessageKind::ChannelPressure:
            channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            break;
        case UmpMessageKind::ParamChange:
            setParameterNormalized(ev.paramId, ev.value);
            break;
        default:
            break;
    }
}

void WavetableSynth::renderSlice(StereoBufferView& audio, int32_t startFrame, int32_t endFrame) noexcept {
    if (endFrame <= startFrame) return;

    const auto& bank = WavetableBank::instance();

    const int32_t osc1Tbl   = static_cast<int32_t>(std::lround(getParameter(kOsc1Table)));
    const float osc1Morph0  = getParameter(kOsc1Morph);
    const int32_t unisonCnt = std::clamp(static_cast<int32_t>(std::lround(getParameter(kOsc1Unison))), 1, kMaxUnisonVoices);
    const float detuneNorm  = getParameter(kOsc1Detune);
    const float osc1Lvl     = getParameter(kOsc1Level);
    const float osc1Warp    = getParameter(kOsc1Warp);
    const float unisonWidth = getParameter(kUnisonSpread);

    const int32_t osc2Tbl   = static_cast<int32_t>(std::lround(getParameter(kOsc2Table)));
    const float osc2Morph0  = getParameter(kOsc2Morph);
    const float osc2Semi    = getParameter(kOsc2Semitone);
    const float osc2Lvl     = getParameter(kOsc2Level);

    const float subLvl      = getParameter(kSubLevel);
    const float noiseLvl    = getParameter(kNoiseLevel);

    const int32_t fltMode   = static_cast<int32_t>(std::lround(getParameter(kFilterType)));
    const float fltCutNorm  = getParameter(kFilterCutoff);
    const float fltRes      = getParameter(kFilterRes);
    const float fltEnvAmt   = getParameter(kFilterEnvAmt);
    const float fltDrive    = getParameter(kFilterDrive);

    const float ampA = mapEnvTime(getParameter(kAmpAttack), 0.002f, 2.0f);
    const float ampD = mapEnvTime(getParameter(kAmpDecay), 0.01f, 3.0f);
    const float ampS = getParameter(kAmpSustain);
    const float ampR = mapEnvTime(getParameter(kAmpRelease), 0.01f, 4.0f);

    const float modA = mapEnvTime(getParameter(kModAttack), 0.002f, 2.0f);
    const float modD = mapEnvTime(getParameter(kModDecay), 0.01f, 3.0f);
    const float modS = getParameter(kModSustain);
    const float modR = mapEnvTime(getParameter(kModRelease), 0.01f, 3.0f);

    const float lfoRateNorm = getParameter(kLfoRate);
    const float lfoHz       = 0.1f + lfoRateNorm * lfoRateNorm * 12.0f;
    const int32_t lfoShape  = std::clamp(static_cast<int32_t>(std::lround(getParameter(kLfoShape))), 0, 3);
    const float lfoMorphAmt = getParameter(kLfoToMorph);
    const float lfoCutAmt   = getParameter(kLfoToCutoff);
    const float lfoPitchAmt = getParameter(kLfoToPitch);

    const float glideNorm   = getParameter(kGlideTime);
    const float glideSec    = glideNorm * glideNorm * 0.6f; // 0ms .. 600ms
    const float glideCoeff  = (glideSec > 1e-4f)
        ? (1.0f - std::exp(-4.5f * invSampleRate_ / glideSec))
        : 1.0f;

    const float chorusMix   = getParameter(kChorusMix);
    const float masterGain  = getParameter(kMasterGain) * 0.35f; // Polyphonic headroom

    // Precompute unison detune ratios & stereo pans once per slice
    float unisonRatio[kMaxUnisonVoices]{};
    float unisonPanL[kMaxUnisonVoices]{};
    float unisonPanR[kMaxUnisonVoices]{};
    const float unisonNormGain = 1.0f / std::sqrt(static_cast<float>(unisonCnt));
    const float maxDetuneSemitones = detuneNorm * 0.45f; // up to +/- 45 cents

    for (int32_t u = 0; u < unisonCnt; ++u) {
        const float offset = (unisonCnt == 1)
            ? 0.0f
            : (static_cast<float>(u) / static_cast<float>(unisonCnt - 1)) * 2.0f - 1.0f; // [-1, +1]
        unisonRatio[u] = std::pow(2.0f, (offset * maxDetuneSemitones) / 12.0f);
        const float pan = offset * unisonWidth;
        computeEqualPowerPan(pan, unisonPanL[u], unisonPanR[u]);
    }

    const float osc2TransposeRatio = std::pow(2.0f, osc2Semi / 12.0f);
    const float srF = static_cast<float>(sampleRate_);
    const float warpAaScale = 1.0f + osc1Warp * 2.2f;
    const float driveAmt = 1.0f + fltDrive * 4.5f;
    const float driveComp = (fltDrive > 1e-4f) ? (1.0f / std::tanh(1.0f + fltDrive * 2.5f)) : 1.0f;
    const float totalPitchModDepth = lfoPitchAmt * 2.0f + modWheel_ * 0.35f; // +/- 2st + subtle wheel vibrato

    for (int32_t i = startFrame; i < endFrame; ++i) {
        // Compute multi-shape LFO value in [-1, +1]
        float lfoVal = 0.0f;
        switch (lfoShape) {
            case 1: { // Triangle (starts at 0, peaks +1 at 0.25, -1 at 0.75)
                float t = lfoPhase_ + 0.25f;
                if (t >= 1.0f) t -= 1.0f;
                lfoVal = 1.0f - 4.0f * std::fabs(t - 0.5f);
                break;
            }
            case 2: // Rising Saw
                lfoVal = 2.0f * lfoPhase_ - 1.0f;
                break;
            case 3: // Sample & Hold
                lfoVal = lfoShValue_;
                break;
            default: // Sine
                lfoVal = std::sin(kTwoPi * lfoPhase_);
                break;
        }

        lfoPhase_ += lfoHz * invSampleRate_;
        if (lfoPhase_ >= 1.0f) {
            lfoPhase_ -= std::floor(lfoPhase_);
            if (lfoShape == 3) {
                lfoShValue_ = nextNoiseBipolar(lfoRngState_);
            }
        }

        const float osc1MorphBase = std::clamp(osc1Morph0 + lfoVal * lfoMorphAmt * 0.5f, 0.0f, 1.0f);
        const float osc2MorphBase = std::clamp(osc2Morph0 + lfoVal * lfoMorphAmt * 0.35f, 0.0f, 1.0f);
        const float lfoPitchSemi = lfoVal * totalPitchModDepth;

        float sumL = 0.0f;
        float sumR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;

            const float amp = v.ampEnv.next(ampA, ampD, ampS, ampR, invSampleRate_);
            if (!v.ampEnv.isActive()) {
                v.active = false;
                v.keyHeld = false;
                v.sustained = false;
                continue;
            }
            const float mod = v.modEnv.next(modA, modD, modS, modR, invSampleRate_);
            const float voicePressure = std::max(v.aftertouch, channelPressure_);
            const float osc1Morph = std::clamp(osc1MorphBase + voicePressure * 0.35f, 0.0f, 1.0f);
            const float osc2Morph = std::clamp(osc2MorphBase + voicePressure * 0.25f, 0.0f, 1.0f);

            // Smooth portamento glide toward target note
            const float targetNote = static_cast<float>(v.note);
            v.currentNote += (targetNote - v.currentNote) * glideCoeff;
            if (std::fabs(targetNote - v.currentNote) < 1e-4f) {
                v.currentNote = targetNote;
            }

            const float totalNote = v.currentNote + pitchBendSemitones_ + lfoPitchSemi;
            const float baseHz = 440.0f * std::pow(2.0f, (totalNote - 69.0f) / 12.0f);
            const float baseInc = baseHz * invSampleRate_;

            // OSC 1 (Band-limited Unison stereo wavetable + phase warp)
            float vL = 0.0f;
            float vR = 0.0f;
            if (osc1Lvl > 1e-4f) {
                const bool useWarp = (osc1Warp > 1e-4f);
                for (int32_t u = 0; u < unisonCnt; ++u) {
                    const float effPhase = useWarp ? warpPhase(v.osc1Phase[u], osc1Warp) : v.osc1Phase[u];
                    const float uInc = baseInc * unisonRatio[u];
                    const float s = bank.sampleBandLimited(osc1Tbl, osc1Morph, effPhase, uInc * warpAaScale);
                    vL += s * unisonPanL[u];
                    vR += s * unisonPanR[u];
                    v.osc1Phase[u] += uInc;
                    if (v.osc1Phase[u] >= 1.0f) v.osc1Phase[u] -= std::floor(v.osc1Phase[u]);
                }
                const float g1 = osc1Lvl * unisonNormGain;
                vL *= g1;
                vR *= g1;
            }

            // OSC 2 (Band-limited mono center wavetable)
            if (osc2Lvl > 1e-4f) {
                const float osc2Inc = baseInc * osc2TransposeRatio;
                const float s2 = bank.sampleBandLimited(osc2Tbl, osc2Morph, v.osc2Phase, osc2Inc) * osc2Lvl;
                vL += s2;
                vR += s2;
                v.osc2Phase += osc2Inc;
                if (v.osc2Phase >= 1.0f) v.osc2Phase -= std::floor(v.osc2Phase);
            }

            // Sub Oscillator (-1 octave pure sine)
            if (subLvl > 1e-4f) {
                const float sub = std::sin(kTwoPi * v.subPhase) * subLvl;
                vL += sub;
                vR += sub;
                v.subPhase += baseInc * 0.5f;
                if (v.subPhase >= 1.0f) v.subPhase -= std::floor(v.subPhase);
            }

            // Stereo warm-filtered noise source (pre-filter, follows amp envelope)
            if (noiseLvl > 1e-4f) {
                const float rawL = nextNoiseBipolar(v.rngL);
                const float rawR = nextNoiseBipolar(v.rngR);
                v.noiseLpL += (rawL - v.noiseLpL) * 0.32f;
                v.noiseLpR += (rawR - v.noiseLpR) * 0.32f;
                const float nGain = noiseLvl * 0.45f;
                vL += (rawL * 0.35f + v.noiseLpL * 0.65f) * nGain;
                vR += (rawR * 0.35f + v.noiseLpR * 0.65f) * nGain;
            }

            // Pre-filter warm analog tanh saturation with gain compensation
            if (fltDrive > 1e-4f) {
                vL = std::tanh(vL * driveAmt) * driveComp;
                vR = std::tanh(vR * driveAmt) * driveComp;
            }

            // Per-voice ZDF SVF filter with Mod Envelope + LFO + Aftertouch/CC74 + Mod Wheel modulation
            const float exprMod = std::max(voicePressure, cc74Brightness_);
            const float cutModNorm = std::clamp(
                fltCutNorm + mod * fltEnvAmt * 0.65f + lfoVal * lfoCutAmt * 0.35f
                    + exprMod * 0.35f + modWheel_ * 0.25f,
                0.0f, 1.0f);
            const float cutoffHz = mapCutoffHz(cutModNorm);
            v.filter.processStereo(vL, vR, cutoffHz, fltRes, fltMode, srF);

            const float voiceGain = amp * v.velocity * (1.0f + voicePressure * 0.22f);
            sumL += vL * voiceGain;
            sumR += vR * voiceGain;
        }

        // Built-in stereo chorus
        if (chorusMix > 1e-4f) {
            chorusLfoPhase_ += 0.65f * invSampleRate_;
            if (chorusLfoPhase_ >= 1.0f) chorusLfoPhase_ -= 1.0f;
            const float modL = std::sin(kTwoPi * chorusLfoPhase_);
            const float modR = std::cos(kTwoPi * chorusLfoPhase_);

            const float delaySamplesL = (0.012f + 0.0045f * modL) * srF;
            const float delaySamplesR = (0.015f + 0.0045f * modR) * srF;

            auto readFrac = [&](const float* buf, float delaySamples) -> float {
                float readPos = static_cast<float>(chorusWritePos_) - delaySamples;
                while (readPos < 0.0f) readPos += static_cast<float>(kChorusBufSize);
                const int32_t i0 = static_cast<int32_t>(readPos) & (kChorusBufSize - 1);
                const int32_t i1 = (i0 + 1) & (kChorusBufSize - 1);
                const float frac = readPos - std::floor(readPos);
                return buf[i0] + (buf[i1] - buf[i0]) * frac;
            };

            const float wetL = readFrac(chorusBufL_, delaySamplesL);
            const float wetR = readFrac(chorusBufR_, delaySamplesR);
            chorusBufL_[chorusWritePos_] = sumL;
            chorusBufR_[chorusWritePos_] = sumR;
            chorusWritePos_ = (chorusWritePos_ + 1) & (kChorusBufSize - 1);

            sumL = sumL * (1.0f - chorusMix * 0.5f) + wetL * (chorusMix * 0.65f);
            sumR = sumR * (1.0f - chorusMix * 0.5f) + wetR * (chorusMix * 0.65f);
        }

        audio.left[i]  += sumL * masterGain;
        audio.right[i] += sumR * masterGain;
    }
}

void WavetableSynth::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0) return;

    ScopedNoDenormals noDenormals;

    int32_t currentFrame = 0;
    if (ctx.midiIn && ctx.midiIn->count > 0) {
        for (int32_t e = 0; e < ctx.midiIn->count; ++e) {
            const auto& ev = ctx.midiIn->events[e];
            const int32_t evFrame = std::clamp(ev.sampleOffset, currentFrame, audio.numFrames);
            if (evFrame > currentFrame) {
                renderSlice(audio, currentFrame, evFrame);
                currentFrame = evFrame;
            }
            handleMidiEvent(ev);
        }
    }

    if (currentFrame < audio.numFrames) {
        renderSlice(audio, currentFrame, audio.numFrames);
    }
}

} // namespace irideswave::wavetable
