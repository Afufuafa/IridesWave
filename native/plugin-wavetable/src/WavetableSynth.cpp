#include "irideswave/wavetable/WavetableSynth.h"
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

struct StateBlobV1 {
    uint32_t magic;
    uint32_t version;
    float values[kParamCount];
};

constexpr uint32_t kStateMagic   = 0x4E575431u; // "NWT1"
constexpr uint32_t kStateVersion = 1u;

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
    // Initialize default parameter values from ParamSpec table
    const ParamSpec* specs = getParamSpecs();
    for (int32_t i = 0; i < kParamCount; ++i) {
        params_[static_cast<size_t>(i)].store(specs[i].defaultVal, std::memory_order_relaxed);
    }
    // Ensure wavetable bank is precomputed before audio thread starts
    (void)WavetableBank::instance();
}

void WavetableSynth::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    invSampleRate_ = static_cast<float>(1.0 / sampleRate_);
    reset();
}

void WavetableSynth::reset() noexcept {
    for (auto& v : voices_) {
        v.active = false;
        v.note = -1;
        v.ampEnv.reset();
        v.modEnv.reset();
        v.filter.reset();
    }
    std::memset(chorusBufL_, 0, sizeof(chorusBufL_));
    std::memset(chorusBufR_, 0, sizeof(chorusBufR_));
    chorusWritePos_ = 0;
    lfoPhase_ = 0.0f;
    chorusLfoPhase_ = 0.0f;
    pitchBendSemitones_ = 0.0f;
    channelPressure_ = 0.0f;
    cc74Brightness_ = 0.0f;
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
    auto set = [&](ParamId id, float val) {
        params_[static_cast<size_t>(id)].store(val, std::memory_order_relaxed);
    };

    switch (preset) {
        case FactoryPreset::InitSaw:
            set(kOsc1Table, 0.0f); set(kOsc1Morph, 0.50f); set(kOsc1Unison, 1.0f); set(kOsc1Detune, 0.0f); set(kOsc1Level, 0.85f);
            set(kOsc2Level, 0.0f); set(kSubLevel, 0.0f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.78f); set(kFilterRes, 0.15f); set(kFilterEnvAmt, 0.25f);
            set(kAmpAttack, 0.02f); set(kAmpDecay, 0.25f); set(kAmpSustain, 0.80f); set(kAmpRelease, 0.20f);
            set(kLfoToMorph, 0.0f); set(kLfoToCutoff, 0.0f); set(kChorusMix, 0.0f);
            break;

        case FactoryPreset::SupersawLead:
            set(kOsc1Table, 1.0f); set(kOsc1Morph, 0.75f); set(kOsc1Unison, 7.0f); set(kOsc1Detune, 0.36f); set(kOsc1Level, 0.90f);
            set(kOsc2Table, 0.0f); set(kOsc2Morph, 0.50f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.35f);
            set(kSubLevel, 0.20f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.72f); set(kFilterRes, 0.28f); set(kFilterEnvAmt, 0.38f);
            set(kAmpAttack, 0.03f); set(kAmpDecay, 0.30f); set(kAmpSustain, 0.78f); set(kAmpRelease, 0.28f);
            set(kModAttack, 0.01f); set(kModDecay, 0.32f); set(kModSustain, 0.25f); set(kModRelease, 0.25f);
            set(kLfoRate, 0.30f); set(kLfoToMorph, 0.22f); set(kLfoToCutoff, 0.08f); set(kChorusMix, 0.32f);
            break;

        case FactoryPreset::DeepSubBass:
            set(kOsc1Table, 1.0f); set(kOsc1Morph, 0.28f); set(kOsc1Unison, 2.0f); set(kOsc1Detune, 0.12f); set(kOsc1Level, 0.75f);
            set(kOsc2Table, 2.0f); set(kOsc2Morph, 0.20f); set(kOsc2Semitone, 0.0f); set(kOsc2Level, 0.25f);
            set(kSubLevel, 0.85f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.34f); set(kFilterRes, 0.30f); set(kFilterEnvAmt, 0.45f);
            set(kAmpAttack, 0.01f); set(kAmpDecay, 0.28f); set(kAmpSustain, 0.70f); set(kAmpRelease, 0.18f);
            set(kModAttack, 0.005f); set(kModDecay, 0.22f); set(kModSustain, 0.05f); set(kModRelease, 0.15f);
            set(kLfoRate, 0.15f); set(kLfoToMorph, 0.10f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.05f);
            break;

        case FactoryPreset::FormantPad:
            set(kOsc1Table, 3.0f); set(kOsc1Morph, 0.40f); set(kOsc1Unison, 5.0f); set(kOsc1Detune, 0.30f); set(kOsc1Level, 0.80f);
            set(kOsc2Table, 4.0f); set(kOsc2Morph, 0.65f); set(kOsc2Semitone, 7.0f); set(kOsc2Level, 0.45f);
            set(kSubLevel, 0.25f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.56f); set(kFilterRes, 0.22f); set(kFilterEnvAmt, 0.25f);
            set(kAmpAttack, 0.42f); set(kAmpDecay, 0.45f); set(kAmpSustain, 0.85f); set(kAmpRelease, 0.52f);
            set(kModAttack, 0.38f); set(kModDecay, 0.50f); set(kModSustain, 0.40f); set(kModRelease, 0.45f);
            set(kLfoRate, 0.18f); set(kLfoToMorph, 0.45f); set(kLfoToCutoff, 0.16f); set(kChorusMix, 0.48f);
            break;

        case FactoryPreset::GlassPluck:
            set(kOsc1Table, 4.0f); set(kOsc1Morph, 0.72f); set(kOsc1Unison, 3.0f); set(kOsc1Detune, 0.18f); set(kOsc1Level, 0.85f);
            set(kOsc2Table, 2.0f); set(kOsc2Morph, 0.55f); set(kOsc2Semitone, 12.0f); set(kOsc2Level, 0.45f);
            set(kSubLevel, 0.10f);
            set(kFilterType, 0.0f); set(kFilterCutoff, 0.42f); set(kFilterRes, 0.25f); set(kFilterEnvAmt, 0.65f);
            set(kAmpAttack, 0.005f); set(kAmpDecay, 0.34f); set(kAmpSustain, 0.0f); set(kAmpRelease, 0.26f);
            set(kModAttack, 0.005f); set(kModDecay, 0.22f); set(kModSustain, 0.0f); set(kModRelease, 0.18f);
            set(kLfoRate, 0.35f); set(kLfoToMorph, 0.15f); set(kLfoToCutoff, 0.05f); set(kChorusMix, 0.28f);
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
    StateBlobV1 blob{};
    blob.magic = kStateMagic;
    blob.version = kStateVersion;
    for (int32_t i = 0; i < kParamCount; ++i) {
        blob.values[i] = params_[static_cast<size_t>(i)].load(std::memory_order_relaxed);
    }
    std::vector<uint8_t> out(sizeof(StateBlobV1));
    std::memcpy(out.data(), &blob, sizeof(StateBlobV1));
    return out;
}

bool WavetableSynth::loadState(const uint8_t* data, size_t size) {
    if (!data || size < sizeof(StateBlobV1)) return false;
    StateBlobV1 blob{};
    std::memcpy(&blob, data, sizeof(StateBlobV1));
    if (blob.magic != kStateMagic || blob.version != kStateVersion) return false;
    const ParamSpec* specs = getParamSpecs();
    for (int32_t i = 0; i < kParamCount; ++i) {
        if (i == kPresetIndex) continue; // Keep explicit parameter values intact
        params_[static_cast<size_t>(i)].store(
            std::clamp(blob.values[i], specs[i].minVal, specs[i].maxVal),
            std::memory_order_relaxed);
    }
    return true;
}

void WavetableSynth::noteOn(uint8_t channel, uint8_t note, float velocity) noexcept {
    // 1. Reuse same note or pick idle voice, else steal oldest voice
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
    chosen->note = note;
    chosen->channel = channel;
    chosen->velocity = std::clamp(velocity, 0.05f, 1.0f);
    chosen->aftertouch = 0.0f;
    chosen->age = ++voiceAgeCounter_;

    // Deterministic spread of initial unison phases to avoid massive click on attack
    for (int32_t u = 0; u < kMaxUnisonVoices; ++u) {
        chosen->osc1Phase[u] = static_cast<float>(u) * 0.14159f;
    }
    chosen->osc2Phase = 0.0f;
    chosen->subPhase = 0.0f;
    chosen->filter.reset();
    chosen->ampEnv.noteOn();
    chosen->modEnv.noteOn();
}

void WavetableSynth::noteOff(uint8_t channel, uint8_t note) noexcept {
    for (auto& v : voices_) {
        if (v.active && v.note == note && v.channel == channel) {
            v.ampEnv.noteOff();
            v.modEnv.noteOff();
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
            pitchBendSemitones_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f; // +/- 12 semitones (+/- 1 octave) for Pitch Envelope & MPE!
            break;
        case UmpMessageKind::ControlChange:
            if (ev.noteOrCc == 1) {
                // Mod wheel -> Filter Cutoff macro
                setParameter(kFilterCutoff, 0.2f + ev.value * 0.75f);
            } else if (ev.noteOrCc == 74) {
                cc74Brightness_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.noteOrCc == 123 || ev.noteOrCc == 120) {
                // All Notes Off / All Sound Off
                channelPressure_ = 0.0f;
                cc74Brightness_ = 0.0f;
                for (auto& v : voices_) {
                    v.aftertouch = 0.0f;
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

    const int32_t osc2Tbl   = static_cast<int32_t>(std::lround(getParameter(kOsc2Table)));
    const float osc2Morph0  = getParameter(kOsc2Morph);
    const float osc2Semi    = getParameter(kOsc2Semitone);
    const float osc2Lvl     = getParameter(kOsc2Level);

    const float subLvl      = getParameter(kSubLevel);

    const int32_t fltMode   = static_cast<int32_t>(std::lround(getParameter(kFilterType)));
    const float fltCutNorm  = getParameter(kFilterCutoff);
    const float fltRes      = getParameter(kFilterRes);
    const float fltEnvAmt   = getParameter(kFilterEnvAmt);

    const float ampA = mapEnvTime(getParameter(kAmpAttack), 0.002f, 2.0f);
    const float ampD = mapEnvTime(getParameter(kAmpDecay), 0.01f, 3.0f);
    const float ampS = getParameter(kAmpSustain);
    const float ampR = mapEnvTime(getParameter(kAmpRelease), 0.01f, 4.0f);

    const float modA = mapEnvTime(getParameter(kModAttack), 0.002f, 2.0f);
    const float modD = mapEnvTime(getParameter(kModDecay), 0.01f, 3.0f);
    const float modS = getParameter(kModSustain);
    const float modR = mapEnvTime(getParameter(kModRelease), 0.01f, 3.0f);

    const float lfoHz       = 0.1f + getParameter(kLfoRate) * getParameter(kLfoRate) * 12.0f;
    const float lfoMorphAmt = getParameter(kLfoToMorph);
    const float lfoCutAmt   = getParameter(kLfoToCutoff);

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
        const float pan = offset * 0.85f;
        computeEqualPowerPan(pan, unisonPanL[u], unisonPanR[u]);
    }

    const float osc2TransposeRatio = std::pow(2.0f, osc2Semi / 12.0f);
    const float pitchBendRatio = std::pow(2.0f, pitchBendSemitones_ / 12.0f);
    const float srF = static_cast<float>(sampleRate_);

    for (int32_t i = startFrame; i < endFrame; ++i) {
        // Advance global LFO
        const float lfoVal = std::sin(kTwoPi * lfoPhase_);
        lfoPhase_ += lfoHz * invSampleRate_;
        if (lfoPhase_ >= 1.0f) lfoPhase_ -= 1.0f;

        const float osc1MorphBase = std::clamp(osc1Morph0 + lfoVal * lfoMorphAmt * 0.5f, 0.0f, 1.0f);
        const float osc2MorphBase = std::clamp(osc2Morph0 + lfoVal * lfoMorphAmt * 0.35f, 0.0f, 1.0f);

        float sumL = 0.0f;
        float sumR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;

            const float amp = v.ampEnv.next(ampA, ampD, ampS, ampR, invSampleRate_);
            if (!v.ampEnv.isActive()) {
                v.active = false;
                continue;
            }
            const float mod = v.modEnv.next(modA, modD, modS, modR, invSampleRate_);
            const float voicePressure = std::max(v.aftertouch, channelPressure_);
            const float osc1Morph = std::clamp(osc1MorphBase + voicePressure * 0.35f, 0.0f, 1.0f);
            const float osc2Morph = std::clamp(osc2MorphBase + voicePressure * 0.25f, 0.0f, 1.0f);

            const float baseHz = midiNoteToHz(v.note) * pitchBendRatio;
            const float baseInc = baseHz * invSampleRate_;

            // OSC 1 (Unison stereo wavetable)
            float vL = 0.0f;
            float vR = 0.0f;
            if (osc1Lvl > 1e-4f) {
                for (int32_t u = 0; u < unisonCnt; ++u) {
                    const float s = bank.sample(osc1Tbl, osc1Morph, v.osc1Phase[u]);
                    vL += s * unisonPanL[u];
                    vR += s * unisonPanR[u];
                    v.osc1Phase[u] += baseInc * unisonRatio[u];
                    if (v.osc1Phase[u] >= 1.0f) v.osc1Phase[u] -= 1.0f;
                }
                const float g1 = osc1Lvl * unisonNormGain;
                vL *= g1;
                vR *= g1;
            }

            // OSC 2 (Mono center wavetable)
            if (osc2Lvl > 1e-4f) {
                const float s2 = bank.sample(osc2Tbl, osc2Morph, v.osc2Phase) * osc2Lvl;
                vL += s2;
                vR += s2;
                v.osc2Phase += baseInc * osc2TransposeRatio;
                if (v.osc2Phase >= 1.0f) v.osc2Phase -= 1.0f;
            }

            // Sub Oscillator (-1 octave pure sine)
            if (subLvl > 1e-4f) {
                const float sub = std::sin(kTwoPi * v.subPhase) * subLvl;
                vL += sub;
                vR += sub;
                v.subPhase += baseInc * 0.5f;
                if (v.subPhase >= 1.0f) v.subPhase -= 1.0f;
            }

            // Per-voice ZDF SVF filter with Mod Envelope + LFO + Aftertouch/CC74 modulation
            const float exprMod = std::max(voicePressure, cc74Brightness_);
            const float cutModNorm = std::clamp(
                fltCutNorm + mod * fltEnvAmt * 0.65f + lfoVal * lfoCutAmt * 0.35f + exprMod * 0.35f,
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
