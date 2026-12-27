#include "irideswave/dsp/BuiltinInstruments.h"
#include <algorithm>
#include <cmath>

namespace irideswave {

namespace {
inline float fastRandSigned(uint32_t& state) noexcept {
    state = state * 1664525u + 1013904223u;
    return static_cast<float>(static_cast<int32_t>(state >> 8)) * (1.0f / 8388608.0f) - 1.0f;
}

inline double midiToHz(double noteFloat) noexcept {
    return 440.0 * std::pow(2.0, (noteFloat - 69.0) / 12.0);
}

inline float softSat(float x) noexcept {
    const float c = std::clamp(x, -4.0f, 4.0f);
    return std::tanh(c);
}

inline float nextNoise(uint32_t& state) noexcept { return fastRandSigned(state); }
inline float fastTanh(float x) noexcept { return softSat(x); }

inline float polyBlepSaw(double phase01, double dt) noexcept {
    double saw = 2.0 * phase01 - 1.0;
    if (phase01 < dt) {
        double t = phase01 / std::max(dt, 1e-9);
        saw -= (t + t - t * t - 1.0);
    } else if (phase01 > 1.0 - dt) {
        double t = (phase01 - 1.0) / std::max(dt, 1e-9);
        saw -= (t * t + t + t + 1.0);
    }
    return static_cast<float>(saw);
}
} // namespace

// ============================================================================
// 1. GrandPianoNode (Physical-Modeling / Modal Struck-String & Electric Piano)
// ============================================================================
void GrandPianoNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void GrandPianoNode::reset() noexcept {
    for (auto& v : voices_) v.active = false;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void GrandPianoNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int32_t preset = std::clamp(static_cast<int32_t>(std::lround(preset_.load(std::memory_order_relaxed))), 0, 4);
    const float tone = std::clamp(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float hammer = std::clamp(hammer_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float reso = std::clamp(resonance_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relParam = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float stereo = std::clamp(stereo_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) {
                    if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                }
                if (!slot) {
                    for (auto& v : voices_) {
                        if (!v.active) { slot = &v; break; }
                    }
                }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) {
                        if (v.env < slot->env) slot = &v;
                    }
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->ageSec = 0.0;
                slot->phase1 = slot->phase2 = slot->phase3 = slot->phase4 = slot->phase5 = 0.0;
                slot->env = 1.0f;
                slot->hammerEnv = 1.0f;
                slot->lpState = 0.0f;
                slot->aftertouch = 0.0f;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) {
                    if (v.active && v.note == ev.noteOrCc) v.held = false;
                }
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f;
            }
        }
    };

    // Preset character: 0=Concert Grand, 1=Felt Upright, 2=Warm Rhodes EP, 3=Crystal EP, 4=Bright Stage
    const double inharm = (preset == 2) ? 0.0001 : (preset == 3 ? 0.0008 : 0.00038);
    const double relSec = 0.08 + relParam * 1.4;
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (relSec * sr)));
    const float hammerDecay = static_cast<float>(std::exp(-1.0 / (0.012 * sr)));

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;

            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_);
            // Higher notes decay naturally faster like real piano strings
            const double pitchScale = std::clamp(std::pow(2.0, (60.0 - v.note) / 28.0), 0.28, 2.6);
            const double baseDecaySec = (preset == 2 ? 2.8 : 2.3) * pitchScale * (0.65 + 0.7 * reso);
            const float natDecay = static_cast<float>(std::exp(-1.0 / (baseDecaySec * sr)));

            v.env *= (v.held || sustainPedal_) ? natDecay : relCoeff;
            v.hammerEnv *= hammerDecay;
            v.ageSec += invSr;

            if (v.env < 1e-4f) {
                v.active = false;
                continue;
            }

            // Soft 2.5ms attack ramp prevents clicks on note start
            const float attackRamp = static_cast<float>(std::min(1.0, v.ageSec / 0.0025));

            const double f1 = freq;
            const double f2 = freq * 2.0 * std::sqrt(1.0 + 4.0 * inharm);
            const double f3 = freq * 3.0 * std::sqrt(1.0 + 9.0 * inharm);
            const double f4 = (preset == 3) ? (freq * 7.0) : (freq * 4.0 * std::sqrt(1.0 + 16.0 * inharm));
            const double f5 = (preset == 2) ? (freq * 1.003) : (freq * 5.0 * std::sqrt(1.0 + 25.0 * inharm));

            v.phase1 += f1 * invSr; if (v.phase1 >= 1.0) v.phase1 -= 1.0;
            v.phase2 += f2 * invSr; if (v.phase2 >= 1.0) v.phase2 -= 1.0;
            v.phase3 += f3 * invSr; if (v.phase3 >= 1.0) v.phase3 -= 1.0;
            v.phase4 += f4 * invSr; if (v.phase4 >= 1.0) v.phase4 -= 1.0;
            v.phase5 += f5 * invSr; if (v.phase5 >= 1.0) v.phase5 -= 1.0;

            const float expr = std::max({v.aftertouch, channelPressure_, brightnessCc_, modWheel_});
            const float hBright = std::clamp((0.25f + 0.75f * tone) * (0.4f + 0.6f * v.velocity) + expr * 0.25f, 0.1f, 1.0f);
            const float upperDecay = std::exp(static_cast<float>(-v.ageSec * (1.8 + (1.0f - tone) * 3.5)));

            float s = 0.0f;
            if (preset == 2) {
                // Warm Rhodes EP: rich fundamental + detuned warm chorus fundamental + gentle bell tine
                s = 0.62f * std::sin(static_cast<float>(kTwoPi * v.phase1))
                  + 0.24f * std::sin(static_cast<float>(kTwoPi * v.phase5))
                  + 0.14f * hBright * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase3))
                  + 0.10f * hammer * v.hammerEnv * std::sin(static_cast<float>(kTwoPi * v.phase4));
            } else if (preset == 3) {
                // Crystal Bell EP: shimmering 7th-partial FM bell over warm tine
                s = 0.56f * std::sin(static_cast<float>(kTwoPi * v.phase1))
                  + 0.24f * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase2))
                  + 0.20f * hBright * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase4))
                  + 0.12f * reso * std::sin(static_cast<float>(kTwoPi * v.phase3));
            } else {
                // Acoustic Piano (Concert Grand / Felt Upright / Bright Stage)
                const float p2w = (preset == 1) ? 0.28f : 0.44f;
                const float p3w = (preset == 1) ? 0.10f : 0.24f;
                const float p4w = (preset == 4) ? 0.22f : 0.12f;
                const float p5w = (preset == 4) ? 0.14f : 0.06f;
                s = 0.55f * std::sin(static_cast<float>(kTwoPi * v.phase1))
                  + p2w * hBright * std::sin(static_cast<float>(kTwoPi * v.phase2))
                  + p3w * hBright * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase3))
                  + p4w * hBright * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase4))
                  + p5w * hBright * upperDecay * std::sin(static_cast<float>(kTwoPi * v.phase5));
            }

            // Felt/Wood hammer impact transient
            if (v.hammerEnv > 0.005f) {
                const float noise = fastRandSigned(v.rng);
                s += noise * hammer * v.hammerEnv * 0.22f * v.velocity;
            }

            // Smooth velocity-dependent tonal lowpass
            const float lpCut = std::clamp(0.08f + hBright * (preset == 1 ? 0.42f : 0.78f) + expr * 0.18f, 0.06f, 0.94f);
            v.lpState += (s - v.lpState) * lpCut;
            const float sample = v.lpState * v.env * attackRamp * v.velocity * (1.0f + expr * 0.22f) * 0.42f;

            // Natural pianist stereo image: bass left -> treble right
            const float pan = std::clamp((static_cast<float>(v.note) - 60.0f) / 36.0f, -1.0f, 1.0f) * stereo;
            const float gL = std::cos((pan + 1.0f) * 0.78539816f);
            const float gR = std::sin((pan + 1.0f) * 0.78539816f);
            outL += sample * gL;
            outR += sample * gR;
        }

        audio.left[i]  += softSat(outL);
        audio.right[i] += softSat(outR);
    }
}

ParameterDescriptor GrandPianoNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:    return {kPreset,    "Preset",    "Piano", 0.0f, 4.0f, 0.0f, ""};
        case kTone:      return {kTone,      "Tone",      "Piano", 0.0f, 1.0f, 0.64f, "%"};
        case kHammer:    return {kHammer,    "Hammer",    "Piano", 0.0f, 1.0f, 0.55f, "%"};
        case kResonance: return {kResonance, "Resonance", "Piano", 0.0f, 1.0f, 0.46f, "%"};
        case kRelease:   return {kRelease,   "Release",   "Piano", 0.0f, 1.0f, 0.42f, "s"};
        case kStereo:    return {kStereo,    "Stereo",    "Piano", 0.0f, 1.0f, 0.72f, "%"};
        default:         return {};
    }
}

void GrandPianoNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:    preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kTone:      tone_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kHammer:    hammer_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kResonance: resonance_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:   release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kStereo:    stereo_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float GrandPianoNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:    return preset_.load(std::memory_order_relaxed);
        case kTone:      return tone_.load(std::memory_order_relaxed);
        case kHammer:    return hammer_.load(std::memory_order_relaxed);
        case kResonance: return resonance_.load(std::memory_order_relaxed);
        case kRelease:   return release_.load(std::memory_order_relaxed);
        case kStereo:    return stereo_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// 2. StudioDrumKitNode (Original Synthesized Acoustic / 808 / 909 / Lo-Fi Kit)
// ============================================================================
void StudioDrumKitNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void StudioDrumKitNode::reset() noexcept {
    for (auto& v : voices_) v.active = false;
}

StudioDrumKitNode::DrumPart StudioDrumKitNode::mapNoteToPart(uint8_t note) noexcept {
    switch (note) {
        case 35: case 36: return kKick;
        case 37: return kRim;
        case 38: case 40: return kSnare;
        case 39: return kClap;
        case 41: case 43: return kLowTom;
        case 42: case 44: return kClosedHat;
        case 45: case 47: return kMidTom;
        case 46: return kOpenHat;
        case 48: case 50: return kHighTom;
        case 49: case 52: case 55: case 57: return kCrash;
        case 51: case 53: case 59: return kRide;
        default: break;
    }
    // Musical chromatic fallback so every octave on the tablet piano triggers a complete kit!
    switch (note % 12) {
        case 0: return kKick;
        case 1: return kRim;
        case 2: return kSnare;
        case 3: return kClap;
        case 4: return kSnare;
        case 5: return kLowTom;
        case 6: return kClosedHat;
        case 7: return kMidTom;
        case 8: return kClosedHat;
        case 9: return kHighTom;
        case 10: return kOpenHat;
        default: return kCrash;
    }
}

void StudioDrumKitNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int32_t kit = std::clamp(static_cast<int32_t>(std::lround(kit_.load(std::memory_order_relaxed))), 0, 3);
    const float tuneSemi = std::clamp(tune_.load(std::memory_order_relaxed), -1.0f, 1.0f) * 12.0f;
    const double tuneMult = std::pow(2.0, tuneSemi / 12.0);
    const float punch = std::clamp(punch_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float decayScale = 0.45f + 1.35f * std::clamp(decay_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float drive = std::clamp(drive_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float room = std::clamp(room_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                const DrumPart part = mapNoteToPart(ev.noteOrCc);
                // Choke open hat when closed hat hits
                if (part == kClosedHat) {
                    for (auto& v : voices_) {
                        if (v.active && v.part == kOpenHat) v.active = false;
                    }
                }
                DrumVoice* slot = nullptr;
                for (auto& v : voices_) {
                    if (!v.active) { slot = &v; break; }
                }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) {
                        if (v.ageSec > slot->ageSec) slot = &v;
                    }
                }
                slot->active = true;
                slot->part = part;
                slot->velocity = std::clamp(ev.value, 0.08f, 1.0f);
                slot->ageSec = 0.0f;
                slot->phase = slot->phase2 = slot->phase3 = 0.0;
                slot->hpState = slot->bpState1 = slot->bpState2 = 0.0f;
                slot->pan = (part == kClosedHat || part == kOpenHat) ? -0.24f
                          : (part == kRide || part == kCrash) ? 0.28f
                          : (part == kLowTom) ? 0.26f
                          : (part == kHighTom) ? -0.22f
                          : 0.0f;
            }
        }
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;
            const float t = v.ageSec;
            v.ageSec += static_cast<float>(invSr);
            float sample = 0.0f;

            switch (v.part) {
                case kKick: {
                    const float dur = (kit == 1 ? 0.65f : 0.32f) * decayScale;
                    if (t > dur + 0.1f) { v.active = false; continue; }
                    const float fEnd = (kit == 1 ? 42.0f : (kit == 2 ? 50.0f : 56.0f)) * static_cast<float>(tuneMult);
                    const float fPeak = fEnd * (kit == 2 ? 4.2f : 3.2f);
                    const float pitchEnv = std::exp(-t / (0.024f + (1.0f - punch) * 0.02f));
                    const float freq = fEnd + (fPeak - fEnd) * pitchEnv;
                    v.phase += freq * invSr; if (v.phase >= 1.0) v.phase -= 1.0;
                    const float ampEnv = std::exp(-t / (dur * 0.42f));
                    const float click = std::exp(-t / 0.003f) * punch * 0.55f * fastRandSigned(v.rng);
                    sample = (std::sin(static_cast<float>(kTwoPi * v.phase)) * ampEnv + click) * 0.95f;
                    break;
                }
                case kSnare: {
                    const float dur = 0.28f * decayScale;
                    if (t > dur + 0.12f) { v.active = false; continue; }
                    const float bodyFreq = (kit == 1 ? 165.0f : (kit == 2 ? 195.0f : 185.0f)) * static_cast<float>(tuneMult);
                    v.phase += (bodyFreq * (1.0f + 0.7f * std::exp(-t / 0.012f))) * invSr;
                    if (v.phase >= 1.0) v.phase -= 1.0;
                    const float body = std::sin(static_cast<float>(kTwoPi * v.phase)) * std::exp(-t / (0.075f * decayScale));
                    const float n = fastRandSigned(v.rng);
                    v.hpState += (n - v.hpState) * 0.22f;
                    const float snareWire = (n - v.hpState) * std::exp(-t / (0.12f * decayScale));
                    sample = body * 0.58f + snareWire * (0.55f + 0.25f * punch);
                    break;
                }
                case kClap: {
                    const float dur = 0.30f * decayScale;
                    if (t > dur + 0.1f) { v.active = false; continue; }
                    // 3 micro-bursts separated by ~11ms like a classic studio handclap
                    float burst = 0.0f;
                    if (t < 0.036f) {
                        const float local = std::fmod(t, 0.0115f);
                        burst = std::exp(-local / 0.0035f);
                    }
                    const float tail = (t >= 0.030f) ? std::exp(-(t - 0.030f) / (0.11f * decayScale)) * 0.75f : 0.0f;
                    const float n = fastRandSigned(v.rng);
                    v.bpState1 += (n - v.bpState1) * 0.35f;
                    v.bpState2 += (v.bpState1 - v.bpState2) * 0.15f;
                    const float bp = v.bpState1 - v.bpState2;
                    sample = bp * (burst + tail) * 1.4f;
                    break;
                }
                case kClosedHat:
                case kOpenHat: {
                    const bool isOpen = (v.part == kOpenHat);
                    const float dur = (isOpen ? 0.42f : 0.065f) * decayScale;
                    if (t > dur + 0.08f) { v.active = false; continue; }
                    // Metallic inharmonic FM cluster + crisp high-pass noise
                    v.phase  += (3120.0 * tuneMult) * invSr; if (v.phase >= 1.0) v.phase -= 1.0;
                    v.phase2 += (4780.0 * tuneMult) * invSr; if (v.phase2 >= 1.0) v.phase2 -= 1.0;
                    const float metal = (v.phase < 0.5 ? 1.0f : -1.0f) * (v.phase2 < 0.5 ? 1.0f : -1.0f);
                    const float n = fastRandSigned(v.rng);
                    const float raw = n * 0.65f + metal * 0.35f;
                    v.hpState += (raw - v.hpState) * 0.52f;
                    const float hp = raw - v.hpState;
                    const float env = std::exp(-t / (isOpen ? (0.16f * decayScale) : (0.026f * decayScale)));
                    sample = hp * env * 0.72f;
                    break;
                }
                case kLowTom:
                case kMidTom:
                case kHighTom: {
                    const float dur = 0.38f * decayScale;
                    if (t > dur + 0.08f) { v.active = false; continue; }
                    const float baseHz = (v.part == kLowTom ? 88.0f : (v.part == kMidTom ? 128.0f : 178.0f)) * static_cast<float>(tuneMult);
                    const float freq = baseHz * (1.0f + 0.9f * std::exp(-t / 0.025f));
                    v.phase += freq * invSr; if (v.phase >= 1.0) v.phase -= 1.0;
                    const float env = std::exp(-t / (0.15f * decayScale));
                    sample = std::sin(static_cast<float>(kTwoPi * v.phase)) * env * 0.85f;
                    break;
                }
                case kCrash:
                case kRide: {
                    const bool isCrash = (v.part == kCrash);
                    const float dur = (isCrash ? 1.15f : 0.75f) * decayScale;
                    if (t > dur + 0.2f) { v.active = false; continue; }
                    v.phase  += (2420.0 * tuneMult) * invSr; if (v.phase >= 1.0) v.phase -= 1.0;
                    v.phase2 += (3910.0 * tuneMult) * invSr; if (v.phase2 >= 1.0) v.phase2 -= 1.0;
                    v.phase3 += (5630.0 * tuneMult) * invSr; if (v.phase3 >= 1.0) v.phase3 -= 1.0;
                    const float bell = std::sin(static_cast<float>(kTwoPi * v.phase))
                                     * std::sin(static_cast<float>(kTwoPi * v.phase2))
                                     + 0.5f * std::sin(static_cast<float>(kTwoPi * v.phase3));
                    const float n = fastRandSigned(v.rng);
                    const float raw = isCrash ? (n * 0.72f + bell * 0.28f) : (bell * 0.52f + n * 0.48f);
                    v.hpState += (raw - v.hpState) * 0.42f;
                    const float env = std::exp(-t / ((isCrash ? 0.48f : 0.30f) * decayScale));
                    sample = (raw - v.hpState) * env * 0.58f;
                    break;
                }
                case kRim:
                case kCowbell: {
                    const float dur = (v.part == kRim ? 0.06f : 0.22f) * decayScale;
                    if (t > dur + 0.05f) { v.active = false; continue; }
                    const double fA = (v.part == kRim ? 1680.0 : 545.0) * tuneMult;
                    const double fB = (v.part == kRim ? 420.0 : 815.0) * tuneMult;
                    v.phase += fA * invSr; if (v.phase >= 1.0) v.phase -= 1.0;
                    v.phase2 += fB * invSr; if (v.phase2 >= 1.0) v.phase2 -= 1.0;
                    const float env = std::exp(-t / (v.part == kRim ? 0.015f : 0.085f));
                    sample = (0.5f * std::sin(static_cast<float>(kTwoPi * v.phase))
                            + 0.5f * std::sin(static_cast<float>(kTwoPi * v.phase2))) * env * 0.78f;
                    break;
                }
            }

            if (kit == 3) {
                // Lo-Fi Vinyl gentle warmth & grit
                sample = softSat(sample * 1.35f) * 0.85f;
            }
            const float amp = sample * v.velocity * 0.72f;
            const float gL = std::cos((v.pan + 1.0f) * 0.78539816f);
            const float gR = std::sin((v.pan + 1.0f) * 0.78539816f);
            outL += amp * gL;
            outR += amp * gR;
        }

        const float preDrive = 1.0f + drive * 2.4f;
        const float lOut = softSat(outL * preDrive) * (1.0f + room * 0.12f);
        const float rOut = softSat(outR * preDrive) * (1.0f + room * 0.12f);
        audio.left[i]  += lOut;
        audio.right[i] += rOut;
    }
}

ParameterDescriptor StudioDrumKitNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kKit:   return {kKit,   "Kit",   "Drums", 0.0f, 3.0f, 0.0f, ""};
        case kTune:  return {kTune,  "Tune",  "Drums", -1.0f, 1.0f, 0.0f, "st"};
        case kPunch: return {kPunch, "Punch", "Drums", 0.0f, 1.0f, 0.62f, "%"};
        case kDecay: return {kDecay, "Decay", "Drums", 0.0f, 1.0f, 0.55f, "%"};
        case kDrive: return {kDrive, "Drive", "Drums", 0.0f, 1.0f, 0.14f, "%"};
        case kRoom:  return {kRoom,  "Room",  "Drums", 0.0f, 1.0f, 0.36f, "%"};
        default:     return {};
    }
}

void StudioDrumKitNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kKit:   kit_.store(std::clamp(value, 0.0f, 3.0f), std::memory_order_relaxed); break;
        case kTune:  tune_.store(std::clamp(value, -1.0f, 1.0f), std::memory_order_relaxed); break;
        case kPunch: punch_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDecay: decay_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDrive: drive_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRoom:  room_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StudioDrumKitNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kKit:   return kit_.load(std::memory_order_relaxed);
        case kTune:  return tune_.load(std::memory_order_relaxed);
        case kPunch: return punch_.load(std::memory_order_relaxed);
        case kDecay: return decay_.load(std::memory_order_relaxed);
        case kDrive: return drive_.load(std::memory_order_relaxed);
        case kRoom:  return room_.load(std::memory_order_relaxed);
        default:     return 0.0f;
    }
}

// ============================================================================
// 3. OrchestraEnsembleNode (Bowed Strings, Cello, French Horn, Brass, Pizz, Flute)
// ============================================================================
void OrchestraEnsembleNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void OrchestraEnsembleNode::reset() noexcept {
    for (auto& v : voices_) v.active = false;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void OrchestraEnsembleNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int32_t section = std::clamp(static_cast<int32_t>(std::lround(section_.load(std::memory_order_relaxed))), 0, 5);
    const float atkP = std::clamp(attack_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relP = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float bright = std::clamp(brightness_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float vib = std::clamp(vibrato_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float ens = std::clamp(ensemble_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const bool isPizz = (section == 4);
    const bool isFlute = (section == 5);
    const bool isHorn = (section == 2);
    const bool isBrass = (section == 3);

    const double atkSec = isPizz ? 0.004 : (0.015 + atkP * 0.72);
    const double relSec = isPizz ? (0.14 + relP * 0.45) : (0.08 + relP * 1.5);
    const float atkStep = static_cast<float>(1.0 / std::max(1.0, atkSec * sr));
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (relSec * sr)));

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) if (v.env < slot->env) slot = &v;
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->env = isPizz ? 0.95f : 0.001f;
                slot->vibPhase = 0.0;
                slot->lpL = slot->lpR = 0.0f;
                slot->aftertouch = 0.0f;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f;
            }
        }
    };

    const double detuneSpread = 0.002 + ens * 0.009;
    const double vibHz = isFlute ? 5.2 : 5.7;

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;

            if (isPizz) {
                v.env *= relCoeff;
            } else if (v.held || sustainPedal_) {
                v.env = std::min(1.0f, v.env + atkStep);
            } else {
                v.env *= relCoeff;
            }
            if (v.env < 1e-4f) { v.active = false; continue; }

            const float expr = std::max(v.aftertouch, channelPressure_);
            const float brightExpr = std::max(expr, brightnessCc_);
            const float vibAmt = std::clamp(vib + std::max(expr, modWheel_) * 0.65f, 0.0f, 1.4f);

            v.vibPhase += vibHz * invSr;
            if (v.vibPhase >= 1.0) v.vibPhase -= 1.0;
            const double vibSemi = std::sin(kTwoPi * v.vibPhase) * (vibAmt * 0.28) * v.env;
            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_ + vibSemi);

            const double dt1 = freq * invSr;
            const double dt2 = freq * (1.0 + detuneSpread) * invSr;
            const double dt3 = freq * (1.0 - detuneSpread * 0.85) * invSr;
            v.p1 += dt1; if (v.p1 >= 1.0) v.p1 -= 1.0;
            v.p2 += dt2; if (v.p2 >= 1.0) v.p2 -= 1.0;
            v.p3 += dt3; if (v.p3 >= 1.0) v.p3 -= 1.0;

            float sigL = 0.0f, sigR = 0.0f;
            if (isFlute) {
                // Warm Concert Flute: pure sine + gentle 2nd harmonic + subtle air breath
                const float breath = fastRandSigned(v.rng) * 0.045f * (0.4f + 0.6f * bright);
                const float s = 0.72f * std::sin(static_cast<float>(kTwoPi * v.p1))
                              + 0.18f * bright * std::sin(static_cast<float>(kTwoPi * 2.0 * v.p1))
                              + breath;
                sigL = s;
                sigR = s * 0.96f;
            } else if (isPizz) {
                // Pizzicato Strings: plucked damped saw/sine blend
                const float s = 0.55f * std::sin(static_cast<float>(kTwoPi * v.p1))
                              + 0.45f * polyBlepSaw(v.p1, dt1) * v.env;
                sigL = s;
                sigR = s;
            } else {
                // Bowed Strings / Cello / French Horn / Brass Ensemble
                const float s1 = polyBlepSaw(v.p1, dt1);
                const float s2 = polyBlepSaw(v.p2, dt2);
                const float s3 = polyBlepSaw(v.p3, dt3);
                const float sub = std::sin(static_cast<float>(kTwoPi * v.p1));
                const float subMix = (isHorn || section == 1) ? 0.35f : 0.15f;
                sigL = (s1 * 0.42f + s2 * 0.44f + sub * subMix);
                sigR = (s1 * 0.42f + s3 * 0.44f + sub * subMix);
            }

            // Expressive envelope-coupled tonal lowpass (brass swells brighten with env!)
            const float cutBase = isHorn ? 0.10f : (isBrass ? 0.14f : (isFlute ? 0.28f : 0.12f));
            const float envMod = (isBrass || isHorn) ? (0.45f * v.env) : (0.25f * v.env);
            const float cut = std::clamp(cutBase + bright * 0.48f + envMod * bright + brightExpr * 0.32f, 0.04f, 0.92f);
            v.lpL += (sigL - v.lpL) * cut;
            v.lpR += (sigR - v.lpR) * cut;

            const float gain = v.env * v.velocity * (1.0f + expr * 0.30f) * 0.34f;
            outL += v.lpL * gain;
            outR += v.lpR * gain;
        }

        audio.left[i]  += softSat(outL);
        audio.right[i] += softSat(outR);
    }
}

ParameterDescriptor OrchestraEnsembleNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kSection:    return {kSection,    "Section",    "Orchestra", 0.0f, 5.0f, 0.0f, ""};
        case kAttack:     return {kAttack,     "Attack",     "Orchestra", 0.0f, 1.0f, 0.38f, "s"};
        case kRelease:    return {kRelease,    "Release",    "Orchestra", 0.0f, 1.0f, 0.52f, "s"};
        case kBrightness: return {kBrightness, "Brightness", "Orchestra", 0.0f, 1.0f, 0.58f, "%"};
        case kVibrato:    return {kVibrato,    "Vibrato",    "Orchestra", 0.0f, 1.0f, 0.35f, "%"};
        case kEnsemble:   return {kEnsemble,   "Ensemble",   "Orchestra", 0.0f, 1.0f, 0.68f, "%"};
        default:          return {};
    }
}

void OrchestraEnsembleNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kSection:    section_.store(std::clamp(value, 0.0f, 5.0f), std::memory_order_relaxed); break;
        case kAttack:     attack_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:    release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kBrightness: brightness_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kVibrato:    vibrato_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kEnsemble:   ensemble_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float OrchestraEnsembleNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kSection:    return section_.load(std::memory_order_relaxed);
        case kAttack:     return attack_.load(std::memory_order_relaxed);
        case kRelease:    return release_.load(std::memory_order_relaxed);
        case kBrightness: return brightness_.load(std::memory_order_relaxed);
        case kVibrato:    return vibrato_.load(std::memory_order_relaxed);
        case kEnsemble:   return ensemble_.load(std::memory_order_relaxed);
        default:          return 0.0f;
    }
}

// ============================================================================
// 4. FmSynthNode (2-Op + Sub FM Bass, Marimba, Pluck Harp & Acid Lead)
// ============================================================================
void FmSynthNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void FmSynthNode::reset() noexcept {
    for (auto& v : voices_) v.active = false;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void FmSynthNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int32_t preset = std::clamp(static_cast<int32_t>(std::lround(preset_.load(std::memory_order_relaxed))), 0, 4);
    const float ratioP = std::clamp(ratio_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float idxP = std::clamp(index_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float modDecP = std::clamp(modDecay_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float cutP = std::clamp(cutoff_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relP = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    static constexpr double kRatios[8] = {0.5, 1.0, 2.0, 3.0, 4.0, 5.0, 7.0, 9.0};
    const double fmRatio = kRatios[std::clamp(static_cast<int32_t>(std::lround(ratioP * 7.0f)), 0, 7)];
    const bool percussive = (preset == 2 || preset == 3);
    const float modDecayCoeff = static_cast<float>(std::exp(-1.0 / ((0.04 + modDecP * 0.9) * sr)));
    const float ampDecayCoeff = percussive
        ? static_cast<float>(std::exp(-1.0 / ((0.22 + relP * 1.3) * sr)))
        : static_cast<float>(std::exp(-1.0 / ((0.04 + relP * 0.85) * sr)));

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) if (v.ampEnv < slot->ampEnv) slot = &v;
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->carPhase = slot->modPhase = slot->subPhase = 0.0;
                slot->ampEnv = 1.0f;
                slot->modEnv = 1.0f;
                slot->lastMod = 0.0f;
                slot->lpState = 0.0f;
                slot->aftertouch = 0.0f;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f;
            }
        }
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float out = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;
            v.modEnv *= modDecayCoeff;
            if (percussive || (!v.held && !sustainPedal_)) {
                v.ampEnv *= ampDecayCoeff;
            }
            if (v.ampEnv < 1e-4f) { v.active = false; continue; }

            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_);
            v.carPhase += freq * invSr; if (v.carPhase >= 1.0) v.carPhase -= 1.0;
            v.modPhase += (freq * fmRatio) * invSr; if (v.modPhase >= 1.0) v.modPhase -= 1.0;
            v.subPhase += (freq * 0.5) * invSr; if (v.subPhase >= 1.0) v.subPhase -= 1.0;

            const float expr = std::max(v.aftertouch, channelPressure_);
            const float brightExpr = std::max({expr, brightnessCc_, modWheel_});
            const float fb = (preset == 4) ? 0.55f : 0.18f;
            const float modSig = std::sin(static_cast<float>(kTwoPi * v.modPhase) + v.lastMod * fb);
            v.lastMod = modSig;
            const float fmDepth = (idxP * 5.2f * (0.15f + 0.85f * v.modEnv) + expr * 2.8f) * v.velocity;
            const float carrier = std::sin(static_cast<float>(kTwoPi * v.carPhase) + modSig * fmDepth);
            const float subAmt = (preset == 0) ? 0.55f : (preset == 1 ? 0.28f : 0.0f);
            const float raw = carrier * (1.0f - subAmt * 0.4f) + std::sin(static_cast<float>(kTwoPi * v.subPhase)) * subAmt;

            const float lp = std::clamp(0.06f + cutP * 0.88f + brightExpr * 0.25f, 0.05f, 0.96f);
            v.lpState += (raw - v.lpState) * lp;
            out += v.lpState * v.ampEnv * v.velocity * (1.0f + expr * 0.20f) * 0.44f;
        }

        const float sat = softSat(out);
        audio.left[i]  += sat;
        audio.right[i] += sat;
    }
}

ParameterDescriptor FmSynthNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:   return {kPreset,   "Preset",    "FM", 0.0f, 4.0f, 0.0f, ""};
        case kRatio:    return {kRatio,    "FM Ratio",  "FM", 0.0f, 1.0f, 0.25f, ""};
        case kIndex:    return {kIndex,    "FM Index",  "FM", 0.0f, 1.0f, 0.55f, "%"};
        case kModDecay: return {kModDecay, "Mod Decay", "FM", 0.0f, 1.0f, 0.42f, "s"};
        case kCutoff:   return {kCutoff,   "Cutoff",    "FM", 0.0f, 1.0f, 0.78f, "Hz"};
        case kRelease:  return {kRelease,  "Release",   "FM", 0.0f, 1.0f, 0.26f, "s"};
        default:        return {};
    }
}

void FmSynthNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:   preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kRatio:    ratio_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kIndex:    index_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kModDecay: modDecay_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kCutoff:   cutoff_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:  release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float FmSynthNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:   return preset_.load(std::memory_order_relaxed);
        case kRatio:    return ratio_.load(std::memory_order_relaxed);
        case kIndex:    return index_.load(std::memory_order_relaxed);
        case kModDecay: return modDecay_.load(std::memory_order_relaxed);
        case kCutoff:   return cutoff_.load(std::memory_order_relaxed);
        case kRelease:  return release_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// 5. ChoirPadNode (Dual-Formant Vowel Resonator Choir & Atmospheric Shimmer Pad)
// ============================================================================
void ChoirPadNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void ChoirPadNode::reset() noexcept {
    for (auto& v : voices_) v.active = false;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void ChoirPadNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const float vowel = std::clamp(vowel_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float shimmer = std::clamp(shimmer_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float detune = std::clamp(detune_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float atkP = std::clamp(attack_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relP = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float atkStep = static_cast<float>(1.0 / std::max(1.0, (0.04 + atkP * 1.1) * sr));
    const float relCoeff = static_cast<float>(std::exp(-1.0 / ((0.18 + relP * 2.1) * sr)));

    // Interpolate vocal formants (Oo 320/800 -> Ah 730/1100 -> Eh 530/1840 -> Ee 290/2250 Hz)
    const float f1Hz = 320.0f + vowel * 380.0f;
    const float f2Hz = 820.0f + vowel * 1380.0f;
    const float g1 = std::tan(static_cast<float>(3.14159265358979323846 * std::clamp<double>(f1Hz / sr, 0.002, 0.35)));
    const float g2 = std::tan(static_cast<float>(3.14159265358979323846 * std::clamp<double>(f2Hz / sr, 0.002, 0.35)));
    const float kRes = 0.24f;
    const float a1_1 = 1.0f / (1.0f + g1 * (g1 + kRes));
    const float a2_1 = g1 * a1_1;
    const float a3_1 = g1 * a2_1;
    const float a1_2 = 1.0f / (1.0f + g2 * (g2 + kRes));
    const float a2_2 = g2 * a1_2;
    const float a3_2 = g2 * a2_2;

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) if (v.env < slot->env) slot = &v;
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->env = 0.001f;
                slot->f1Ic1 = slot->f1Ic2 = slot->f2Ic1 = slot->f2Ic2 = 0.0f;
                slot->aftertouch = 0.0f;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = std::clamp(ev.value, -1.0f, 1.0f) * 12.0f;
            }
        }
    };

    const double detSpread = 0.002 + detune * 0.011;

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;

        for (auto& v : voices_) {
            if (!v.active) continue;
            if (v.held || sustainPedal_) v.env = std::min(1.0f, v.env + atkStep);
            else v.env *= relCoeff;
            if (v.env < 1e-4f) { v.active = false; continue; }

            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_);
            const double dt1 = freq * (1.0 - detSpread) * invSr;
            const double dt2 = freq * (1.0 + detSpread) * invSr;
            v.p1 += dt1; if (v.p1 >= 1.0) v.p1 -= 1.0;
            v.p2 += dt2; if (v.p2 >= 1.0) v.p2 -= 1.0;
            v.pShim += (freq * 2.0) * invSr; if (v.pShim >= 1.0) v.pShim -= 1.0;

            const float s1 = polyBlepSaw(v.p1, dt1);
            const float s2 = polyBlepSaw(v.p2, dt2);
            const float expr = std::max(v.aftertouch, channelPressure_);
            const float shimBoost = std::clamp(shimmer + std::max(expr, brightnessCc_) * 0.45f, 0.0f, 1.35f);
            const float shim = std::sin(static_cast<float>(kTwoPi * v.pShim)) * shimBoost * 0.32f;
            const float src = (s1 + s2) * 0.42f;

            // Parallel Bandpass Formant 1 & Formant 2
            const float v3_1 = src - v.f1Ic2;
            const float v1_1 = a1_1 * v.f1Ic1 + a2_1 * v3_1;
            const float v2_1 = v.f1Ic2 + a2_1 * v.f1Ic1 + a3_1 * v3_1;
            v.f1Ic1 = 2.0f * v1_1 - v.f1Ic1;
            v.f1Ic2 = 2.0f * v2_1 - v.f1Ic2;

            const float v3_2 = src - v.f2Ic2;
            const float v1_2 = a1_2 * v.f2Ic1 + a2_2 * v3_2;
            const float v2_2 = v.f2Ic2 + a2_2 * v.f2Ic1 + a3_2 * v3_2;
            v.f2Ic1 = 2.0f * v1_2 - v.f2Ic1;
            v.f2Ic2 = 2.0f * v2_2 - v.f2Ic2;

            if (!std::isfinite(v.f1Ic1) || std::fabs(v.f1Ic1) > 12.0f) v.f1Ic1 = v.f1Ic2 = 0.0f;
            if (!std::isfinite(v.f2Ic1) || std::fabs(v.f2Ic1) > 12.0f) v.f2Ic1 = v.f2Ic2 = 0.0f;

            const float formL = v1_1 * 0.65f + v1_2 * 0.45f + shim;
            const float formR = v1_1 * 0.55f + v1_2 * 0.58f - shim * 0.7f;
            const float gain = v.env * v.velocity * (1.0f + std::max(expr, modWheel_) * 0.35f) * 0.42f;
            outL += formL * gain;
            outR += formR * gain;
        }

        audio.left[i]  += softSat(outL);
        audio.right[i] += softSat(outR);
    }
}

ParameterDescriptor ChoirPadNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:  return {kPreset,  "Preset",  "Pad", 0.0f, 3.0f, 0.0f, ""};
        case kVowel:   return {kVowel,   "Vowel",   "Pad", 0.0f, 1.0f, 0.35f, ""};
        case kShimmer: return {kShimmer, "Shimmer", "Pad", 0.0f, 1.0f, 0.42f, "%"};
        case kDetune:  return {kDetune,  "Detune",  "Pad", 0.0f, 1.0f, 0.48f, "%"};
        case kAttack:  return {kAttack,  "Attack",  "Pad", 0.0f, 1.0f, 0.48f, "s"};
        case kRelease: return {kRelease, "Release", "Pad", 0.0f, 1.0f, 0.64f, "s"};
        default:       return {};
    }
}

void ChoirPadNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:  preset_.store(std::clamp(value, 0.0f, 3.0f), std::memory_order_relaxed); break;
        case kVowel:   vowel_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kShimmer: shimmer_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDetune:  detune_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kAttack:  attack_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease: release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float ChoirPadNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:  return preset_.load(std::memory_order_relaxed);
        case kVowel:   return vowel_.load(std::memory_order_relaxed);
        case kShimmer: return shimmer_.load(std::memory_order_relaxed);
        case kDetune:  return detune_.load(std::memory_order_relaxed);
        case kAttack:  return attack_.load(std::memory_order_relaxed);
        case kRelease: return release_.load(std::memory_order_relaxed);
        default:       return 0.0f;
    }
}

// ============================================================================
// 6. GuitarPluckNode (Karplus-Strong Physical Waveguide Guitar & Electric Bass)
// ============================================================================

void GuitarPluckNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void GuitarPluckNode::reset() noexcept {
    for (auto& v : voices_) {
        v.active = false;
        v.held = false;
        v.env = 0.0f;
        v.energy = 0.0f;
        v.lpState = 0.0f;
        v.bodyState1 = 0.0f;
        v.bodyState2 = 0.0f;
        v.ring.fill(0.0f);
    }
    pitchBendSemis_ = 0.0f;
    sustainPedal_ = false;
}

void GuitarPluckNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const int preset = static_cast<int>(std::round(std::clamp(preset_.load(std::memory_order_relaxed), 0.0f, 4.0f)));
    const float bright = std::clamp(brightness_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float pluck = std::clamp(pluck_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float dampP = std::clamp(damping_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float bodyAmt = std::clamp(body_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float stereo = std::clamp(stereo_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto triggerVoice = [&](uint8_t note, float vel) noexcept {
        Voice* slot = nullptr;
        for (auto& v : voices_) if (v.active && v.note == note) { slot = &v; break; }
        if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
        if (!slot) {
            slot = &voices_[0];
            for (auto& v : voices_) if (v.energy < slot->energy) slot = &v;
        }
        slot->active = true;
        slot->held = true;
        slot->note = note;
        slot->velocity = std::clamp(vel, 0.05f, 1.0f);
        slot->env = 1.0f;
        slot->energy = 1.0f;
        slot->lpState = 0.0f;
        slot->bodyState1 = 0.0f;
        slot->bodyState2 = 0.0f;
        slot->ring.fill(0.0f);

        const double pitchShift = (preset == 4) ? -12.0 : 0.0;
        const double freq = midiToHz(static_cast<double>(note) + pitchShift + pitchBendSemis_);
        const float delay = static_cast<float>(std::clamp(sr / std::max(30.0, freq), 16.0, static_cast<double>(kMaxDelay - 4)));
        slot->delaySamples = delay;
        const int32_t len = std::clamp(static_cast<int32_t>(std::ceil(delay)) + 1, 16, kMaxDelay - 2);

        // Excite string waveguide with pick-position comb-filtered noise burst
        const float pickPos = (preset == 1) ? 0.28f : (preset == 3 ? 0.34f : (0.12f + (1.0f - pluck) * 0.24f));
        const int32_t combLag = std::max(1, static_cast<int32_t>(delay * pickPos));
        float prev = 0.0f;
        const float excLp = (preset == 1 || preset == 4) ? 0.28f : (0.40f + bright * 0.45f);
        for (int32_t i = 0; i < len; ++i) {
            const float n = nextNoise(slot->rng);
            prev += excLp * (n - prev);
            slot->ring[i] = prev * slot->velocity;
        }
        for (int32_t i = len - 1; i >= combLag; --i) {
            slot->ring[i] -= slot->ring[i - combLag] * 0.55f;
        }
        float dcSum = 0.0f;
        for (int32_t i = 0; i < len; ++i) {
            dcSum += slot->ring[i];
        }
        const float dcMean = dcSum / static_cast<float>(len);
        for (int32_t i = 0; i < len; ++i) {
            slot->ring[i] -= dcMean;
        }
        // Position write head just past the excitation burst so frame 0 reads ring[1..2]
        slot->writeIdx = len % kMaxDelay;
    };

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                triggerVoice(ev.noteOrCc, ev.value);
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange && ev.noteOrCc == 64) {
                sustainPedal_ = (ev.value >= 0.5f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = ev.value * 2.0f;
            }
        }
    };

    const float baseFeedback = 0.986f + dampP * 0.0125f;
    const float lpAlpha = (preset == 1) ? (0.28f + bright * 0.32f)
                        : (preset == 3) ? (0.30f + bright * 0.30f)
                        : (preset == 4) ? (0.22f + bright * 0.34f)
                        : (0.42f + bright * 0.46f);
    const float relDecay = static_cast<float>(std::exp(-1.0 / ((0.08 + dampP * 0.35) * sr)));

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;
        for (auto& v : voices_) {
            if (!v.active) continue;
            const double pitchShift = (preset == 4) ? -12.0 : 0.0;
            const double freq = midiToHz(static_cast<double>(v.note) + pitchShift + pitchBendSemis_);
            const float delay = static_cast<float>(std::clamp(sr / std::max(30.0, freq), 16.0, static_cast<double>(kMaxDelay - 4)));
            float readPos = static_cast<float>(v.writeIdx) - delay;
            while (readPos < 0.0f) readPos += static_cast<float>(kMaxDelay);
            const int32_t idx0 = static_cast<int32_t>(readPos) % kMaxDelay;
            const int32_t idx1 = (idx0 + 1) % kMaxDelay;
            const float frac = readPos - std::floor(readPos);
            const float delayed = v.ring[idx0] * (1.0f - frac) + v.ring[idx1] * frac;

            // String low-pass damping inside waveguide loop
            v.lpState += lpAlpha * (delayed - v.lpState);
            const float fb = (v.held || sustainPedal_) ? baseFeedback : (baseFeedback * 0.992f);
            v.ring[v.writeIdx] = v.lpState * fb;
            v.writeIdx = (v.writeIdx + 1) % kMaxDelay;

            if (!v.held && !sustainPedal_) v.env *= relDecay;

            // Acoustic wood body / pickup warmth resonance
            v.bodyState1 += 0.045f * (delayed - v.bodyState1);
            v.bodyState2 += 0.14f * (v.bodyState1 - v.bodyState2);
            float sample = delayed * (1.0f - bodyAmt * 0.30f) + (v.bodyState1 - v.bodyState2 * 0.65f) * (bodyAmt * 1.45f);
            if (preset == 2) { // Clean electric pickup chime
                sample = fastTanh(sample * 1.25f) * 0.92f;
            } else if (preset == 4) { // Punchy finger electric bass
                sample = fastTanh((sample + v.bodyState1 * 0.65f) * 1.35f) * 0.95f;
            }
            sample *= v.env * 0.42f;
            v.energy = v.energy * 0.9992f + std::fabs(sample) * 0.008f;
            if (v.energy < 1e-5f || v.env < 1e-4f) {
                v.active = false;
                continue;
            }
            const float pan = std::clamp(((static_cast<float>(v.note) - 60.0f) / 30.0f) * stereo * 0.65f, -0.75f, 0.75f);
            outL += sample * (0.72f - pan * 0.28f);
            outR += sample * (0.72f + pan * 0.28f);
        }
        audio.left[i]  += fastTanh(outL);
        audio.right[i] += fastTanh(outR);
    }
}

ParameterDescriptor GuitarPluckNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:     return {kPreset, "Preset", "Guitar", 0.0f, 4.0f, 0.0f, ""};
        case kBrightness: return {kBrightness, "Tone", "Guitar", 0.0f, 1.0f, 0.68f, "%"};
        case kPluck:      return {kPluck, "Pluck", "Guitar", 0.0f, 1.0f, 0.58f, "%"};
        case kDamping:    return {kDamping, "Sustain", "Guitar", 0.0f, 1.0f, 0.62f, "%"};
        case kBody:       return {kBody, "Body", "Guitar", 0.0f, 1.0f, 0.46f, "%"};
        case kStereo:     return {kStereo, "Stereo", "Guitar", 0.0f, 1.0f, 0.60f, "%"};
        default:          return {};
    }
}

void GuitarPluckNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:     preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kBrightness: brightness_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kPluck:      pluck_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDamping:    damping_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kBody:       body_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kStereo:     stereo_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float GuitarPluckNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:     return preset_.load(std::memory_order_relaxed);
        case kBrightness: return brightness_.load(std::memory_order_relaxed);
        case kPluck:      return pluck_.load(std::memory_order_relaxed);
        case kDamping:    return damping_.load(std::memory_order_relaxed);
        case kBody:       return body_.load(std::memory_order_relaxed);
        case kStereo:     return stereo_.load(std::memory_order_relaxed);
        default:          return 0.0f;
    }
}

// ============================================================================
// 7. VintageKeysNode (Rhodes / Wurli / FM EP / Tonewheel Jazz & Pipe Organ)
// ============================================================================

void VintageKeysNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void VintageKeysNode::reset() noexcept {
    for (auto& v : voices_) { v.active = false; v.held = false; v.env = 0.0f; v.aftertouch = 0.0f; }
    tremPhase_ = 0.0;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void VintageKeysNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int preset = static_cast<int>(std::round(std::clamp(preset_.load(std::memory_order_relaxed), 0.0f, 4.0f)));
    const float tine = std::clamp(tine_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float bark = std::clamp(bark_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float tremRate = std::clamp(tremRate_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float tremDep = std::clamp(tremDep_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relP = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const bool isOrgan = (preset == 3 || preset == 4);
    const double tremHz = 1.2 + tremRate * 7.5;
    const float relCoeff = static_cast<float>(std::exp(-1.0 / ((isOrgan ? (0.04 + relP * 0.35) : (0.08 + relP * 0.95)) * sr)));

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) if (v.env < slot->env) slot = &v;
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->ageSec = 0.0;
                slot->p1 = slot->p2 = slot->p3 = slot->p4 = 0.0;
                slot->env = 0.01f;
                slot->aftertouch = 0.0f;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = ev.value * 2.0f;
            }
        }
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        tremPhase_ += tremHz * invSr;
        if (tremPhase_ >= 1.0) tremPhase_ -= 1.0;
        const float tremSin = std::sin(static_cast<float>(tremPhase_ * 6.283185307179586));
        const float gainL = 1.0f - tremDep * 0.42f * (0.5f + 0.5f * tremSin);
        const float gainR = 1.0f - tremDep * 0.42f * (0.5f - 0.5f * tremSin);

        float sumL = 0.0f, sumR = 0.0f;
        for (auto& v : voices_) {
            if (!v.active) continue;
            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_);
            v.ageSec += invSr;
            if (v.held || sustainPedal_) {
                if (isOrgan) {
                    v.env = std::min(1.0f, v.env + static_cast<float>(invSr * (preset == 4 ? 18.0 : 120.0)));
                } else {
                    const float atk = std::min(1.0f, static_cast<float>(v.ageSec * 220.0));
                    const float dec = std::exp(-static_cast<float>(v.ageSec) * (0.45f + (1.0f - relP) * 0.55f));
                    v.env = atk * dec;
                }
            } else {
                v.env *= relCoeff;
            }
            if (v.env < 1e-4f) { v.active = false; continue; }

            const double dp = freq * invSr * 6.283185307179586;
            v.p1 += dp;
            v.p2 += dp * (isOrgan ? 2.0 : (preset == 2 ? 7.0 : 3.0));
            v.p3 += dp * (isOrgan ? 3.0 : (preset == 1 ? 5.0 : 6.0));
            v.p4 += dp * (isOrgan ? 4.0 : 14.0);

            float sig = 0.0f;
            if (preset == 0) { // Warm Rhodes tine EP
                const float tineEnv = std::exp(-static_cast<float>(v.ageSec) * 9.5f);
                const float fm = std::sin(static_cast<float>(v.p4)) * tine * tineEnv * (0.6f + v.velocity * 1.1f);
                sig = std::sin(static_cast<float>(v.p1) + fm) * 0.78f
                    + std::sin(static_cast<float>(v.p2)) * (0.14f + bark * 0.18f) * v.velocity
                    + std::sin(static_cast<float>(v.p3)) * tine * 0.16f * tineEnv;
            } else if (preset == 1) { // Wurlitzer reed bark EP
                const float reedEnv = std::exp(-static_cast<float>(v.ageSec) * 6.5f);
                sig = std::sin(static_cast<float>(v.p1)) * 0.72f
                    + std::sin(static_cast<float>(v.p2)) * (0.22f + bark * 0.25f) * v.velocity
                    + std::sin(static_cast<float>(v.p3)) * tine * 0.24f * reedEnv;
                sig = fastTanh(sig * (1.25f + bark * 1.4f));
            } else if (preset == 2) { // Crystal FM Bell EP
                const float bellEnv = std::exp(-static_cast<float>(v.ageSec) * 5.2f);
                const float mod = std::sin(static_cast<float>(v.p2)) * (0.4f + tine * 1.6f) * bellEnv;
                sig = std::sin(static_cast<float>(v.p1) + mod) * 0.76f
                    + std::sin(static_cast<float>(v.p4)) * 0.18f * tine * bellEnv;
            } else if (preset == 3) { // Jazz Drawbar Tonewheel Organ (888000000 + percussion)
                const float perc = std::sin(static_cast<float>(v.p3)) * std::exp(-static_cast<float>(v.ageSec) * 18.0f) * tine * 0.42f;
                sig = std::sin(static_cast<float>(v.p1 * 0.5)) * 0.36f
                    + std::sin(static_cast<float>(v.p1)) * 0.52f
                    + std::sin(static_cast<float>(v.p2)) * (0.28f + tine * 0.24f)
                    + std::sin(static_cast<float>(v.p3)) * (0.14f + tine * 0.22f)
                    + std::sin(static_cast<float>(v.p4)) * (tine * 0.22f) + perc;
            } else { // Cathedral Pipe Organ
                sig = std::sin(static_cast<float>(v.p1 * 0.5)) * 0.38f
                    + std::sin(static_cast<float>(v.p1)) * 0.45f
                    + std::sin(static_cast<float>(v.p2)) * (0.30f + tine * 0.20f)
                    + std::sin(static_cast<float>(v.p3)) * (0.22f + tine * 0.18f)
                    + std::sin(static_cast<float>(v.p4)) * (0.16f + tine * 0.22f);
            }

            const float expr = std::max(v.aftertouch, channelPressure_);
            const float barkExpr = std::clamp(bark + std::max(expr, brightnessCc_) * 0.35f, 0.0f, 1.0f);
            if (barkExpr > 0.02f) sig = fastTanh(sig * (1.0f + barkExpr * 1.9f));
            const float out = sig * v.env * (isOrgan ? (0.22f + 0.14f * v.velocity) : (0.32f * v.velocity)) * (1.0f + std::max(expr, modWheel_) * 0.25f);
            sumL += out * gainL;
            sumR += out * gainR;
        }
        audio.left[i]  += fastTanh(sumL);
        audio.right[i] += fastTanh(sumR);
    }
}

ParameterDescriptor VintageKeysNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:   return {kPreset, "Preset", "Keys", 0.0f, 4.0f, 0.0f, ""};
        case kTine:     return {kTine, "Tine", "Keys", 0.0f, 1.0f, 0.55f, "%"};
        case kBark:     return {kBark, "Bark", "Keys", 0.0f, 1.0f, 0.24f, "%"};
        case kTremRate: return {kTremRate, "Trem Rate", "Keys", 0.0f, 1.0f, 0.38f, "Hz"};
        case kTremDep:  return {kTremDep, "Tremolo", "Keys", 0.0f, 1.0f, 0.32f, "%"};
        case kRelease:  return {kRelease, "Release", "Keys", 0.0f, 1.0f, 0.40f, "s"};
        default:        return {};
    }
}

void VintageKeysNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:   preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kTine:     tine_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kBark:     bark_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kTremRate: tremRate_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kTremDep:  tremDep_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:  release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float VintageKeysNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:   return preset_.load(std::memory_order_relaxed);
        case kTine:     return tine_.load(std::memory_order_relaxed);
        case kBark:     return bark_.load(std::memory_order_relaxed);
        case kTremRate: return tremRate_.load(std::memory_order_relaxed);
        case kTremDep:  return tremDep_.load(std::memory_order_relaxed);
        case kRelease:  return release_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// 8. WorldEthnicNode (Guzheng / Pipa / Bamboo Dizi / Erhu / Marimba & Kalimba)
// ============================================================================

void WorldEthnicNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void WorldEthnicNode::reset() noexcept {
    for (auto& v : voices_) {
        v.active = false;
        v.held = false;
        v.env = 0.0f;
        v.lpState = 0.0f;
        v.bodyState = 0.0f;
        v.ring.fill(0.0f);
    }
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    sustainPedal_ = false;
}

void WorldEthnicNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int preset = static_cast<int>(std::round(std::clamp(preset_.load(std::memory_order_relaxed), 0.0f, 4.0f)));
    const float tone = std::clamp(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float expr = std::clamp(express_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float vib = std::clamp(vibrato_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float reso = std::clamp(resonance_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relP = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const bool isPluckedWaveguide = (preset == 0 || preset == 1);
    const float relCoeff = static_cast<float>(std::exp(-1.0 / ((0.06 + relP * 0.90) * sr)));

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                Voice* slot = nullptr;
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) { slot = &v; break; }
                if (!slot) for (auto& v : voices_) if (!v.active) { slot = &v; break; }
                if (!slot) {
                    slot = &voices_[0];
                    for (auto& v : voices_) if (v.env < slot->env) slot = &v;
                }
                slot->active = true;
                slot->held = true;
                slot->note = ev.noteOrCc;
                slot->velocity = std::clamp(ev.value, 0.05f, 1.0f);
                slot->ageSec = 0.0;
                slot->p1 = slot->p2 = slot->p3 = slot->vibPhase = 0.0;
                slot->env = isPluckedWaveguide ? 1.0f : 0.01f;
                slot->lpState = 0.0f;
                slot->bodyState = 0.0f;
                slot->aftertouch = 0.0f;
                slot->writeIdx = 0;
                if (isPluckedWaveguide) {
                    slot->ring.fill(0.0f);
                    const double freq = midiToHz(static_cast<double>(ev.noteOrCc) + pitchBendSemis_);
                    const float delay = static_cast<float>(std::clamp(sr / std::max(40.0, freq), 16.0, static_cast<double>(kMaxDelay - 4)));
                    slot->delaySamples = delay;
                    const int32_t len = std::clamp(static_cast<int32_t>(std::ceil(delay)) + 1, 16, kMaxDelay - 2);
                    float prev = 0.0f;
                    const float lp = (preset == 1) ? 0.72f : (0.52f + tone * 0.35f);
                    for (int32_t k = 0; k < len; ++k) {
                        const float n = nextNoise(slot->rng);
                        prev += lp * (n - prev);
                        // Bright nail-pluck impulse for Guzheng / Pipa
                        const float nail = (k < 18) ? ((1.0f - k / 18.0f) * expr * 0.55f) : 0.0f;
                        slot->ring[k] = (prev + nail * n) * slot->velocity;
                    }
                    float dcSum = 0.0f;
                    for (int32_t k = 0; k < len; ++k) {
                        dcSum += slot->ring[k];
                    }
                    const float dcMean = dcSum / static_cast<float>(len);
                    for (int32_t k = 0; k < len; ++k) {
                        slot->ring[k] -= dcMean;
                    }
                    // Position write head just past the excitation burst so frame 0 reads ring[1..2]
                    slot->writeIdx = len % kMaxDelay;
                }
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.held = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) sustainPedal_ = (ev.value >= 0.5f);
                else if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch) {
                const float p = std::clamp(ev.value, 0.0f, 1.0f);
                for (auto& v : voices_) if (v.active && v.note == ev.noteOrCc) v.aftertouch = p;
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = ev.value * 2.0f;
            }
        }
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        float outL = 0.0f, outR = 0.0f;
        for (auto& v : voices_) {
            if (!v.active) continue;
            const float exprAt = std::max(v.aftertouch, channelPressure_);
            const float vibAt = std::clamp(vib + std::max(exprAt, modWheel_) * 0.65f, 0.0f, 1.4f);
            const float toneAt = std::clamp(tone + std::max(exprAt, brightnessCc_) * 0.35f, 0.0f, 1.0f);
            v.ageSec += invSr;
            v.vibPhase += (preset == 3 ? 5.6 : 5.1) * invSr;
            const float vibFade = std::min(1.0f, static_cast<float>(v.ageSec * 2.8));
            const float vibSemi = std::sin(static_cast<float>(v.vibPhase * 6.283185307179586)) * vibAt * vibFade * (preset == 3 ? 0.36f : 0.22f);
            const double freq = midiToHz(static_cast<double>(v.note) + pitchBendSemis_ + vibSemi);
            float sample = 0.0f;

            if (isPluckedWaveguide) {
                // Guzheng (long silky resonant decay) vs Pipa (crisp, percussive short wood snap)
                const float delay = static_cast<float>(std::clamp(sr / std::max(40.0, freq), 16.0, static_cast<double>(kMaxDelay - 4)));
                float readPos = static_cast<float>(v.writeIdx) - delay;
                while (readPos < 0.0f) readPos += static_cast<float>(kMaxDelay);
                const int32_t idx0 = static_cast<int32_t>(readPos) % kMaxDelay;
                const int32_t idx1 = (idx0 + 1) % kMaxDelay;
                const float frac = readPos - std::floor(readPos);
                const float delayed = v.ring[idx0] * (1.0f - frac) + v.ring[idx1] * frac;
                const float alpha = (preset == 0) ? (0.48f + toneAt * 0.40f) : (0.56f + toneAt * 0.36f);
                v.lpState += alpha * (delayed - v.lpState);
                const float fb = (preset == 0) ? (0.992f + relP * 0.0065f) : (0.974f + relP * 0.014f);
                v.ring[v.writeIdx] = v.lpState * ((v.held || sustainPedal_) ? fb : fb * 0.992f);
                v.writeIdx = (v.writeIdx + 1) % kMaxDelay;
                if (!v.held && !sustainPedal_) v.env *= relCoeff;
                if (v.ageSec > (preset == 0 ? 4.5 : 1.6)) v.env *= 0.9992f;
                v.bodyState += 0.08f * (delayed - v.bodyState);
                sample = (delayed + v.bodyState * reso * 0.85f) * v.env * 0.42f;
            } else if (preset == 2) {
                // Bamboo Dizi Flute (pure breathy sine + 2nd/3rd membrane buzz + air jet noise)
                if (v.held || sustainPedal_) {
                    v.env = std::min(1.0f, v.env + static_cast<float>(invSr * (9.0 + expr * 14.0)));
                } else {
                    v.env *= relCoeff;
                }
                const double dp = freq * invSr * 6.283185307179586;
                v.p1 += dp; v.p2 += dp * 2.0; v.p3 += dp * 3.0;
                const float breathNoise = nextNoise(v.rng) * (0.04f + expr * 0.09f) * (0.35f + 0.65f * std::exp(-static_cast<float>(v.ageSec) * 8.0f));
                v.lpState += (0.18f + toneAt * 0.35f) * (breathNoise - v.lpState);
                const float body = std::sin(static_cast<float>(v.p1)) * 0.72f
                    + std::sin(static_cast<float>(v.p2)) * (0.20f + toneAt * 0.16f)
                    + std::sin(static_cast<float>(v.p3)) * (0.08f + reso * 0.16f); // Dizi dimo membrane shimmer
                sample = (body + v.lpState) * v.env * v.velocity * (1.0f + exprAt * 0.28f) * 0.34f;
            } else if (preset == 3) {
                // Erhu (bowed singing Chinese fiddle with nasal wood formant & expressive vibrato)
                if (v.held || sustainPedal_) {
                    v.env = std::min(1.0f, v.env + static_cast<float>(invSr * (6.0 + expr * 10.0)));
                } else {
                    v.env *= relCoeff;
                }
                const double dp = freq * invSr;
                v.p1 += dp; if (v.p1 >= 1.0) v.p1 -= 1.0;
                const float saw = static_cast<float>(2.0 * v.p1 - 1.0);
                // Bandpass-like nasal resonance around ~1.1kHz-2.2kHz
                v.lpState += (0.14f + toneAt * 0.24f) * (saw - v.lpState);
                v.bodyState += 0.045f * (v.lpState - v.bodyState);
                const float nasal = (v.lpState - v.bodyState * (0.45f + reso * 0.35f)) * 1.45f;
                sample = fastTanh(nasal * (1.1f + (expr + exprAt * 0.45f) * 0.6f)) * v.env * v.velocity * (1.0f + exprAt * 0.25f) * 0.32f;
            } else {
                // Marimba & Kalimba (wood bar / thumb-piano resonant modal strike)
                const float mallet = std::exp(-static_cast<float>(v.ageSec) * 42.0f) * expr * 0.35f;
                const float dec = std::exp(-static_cast<float>(v.ageSec) * (2.2f + (1.0f - relP) * 4.5f));
                v.env = (v.held || sustainPedal_) ? dec : (dec * relCoeff);
                const double dp = freq * invSr * 6.283185307179586;
                v.p1 += dp; v.p2 += dp * 3.98; v.p3 += dp * 9.2; // Modal bar overtones (1 : 4 : 9.2)
                sample = (std::sin(static_cast<float>(v.p1)) * 0.78f
                    + std::sin(static_cast<float>(v.p2)) * (0.20f + toneAt * 0.18f) * std::exp(-static_cast<float>(v.ageSec) * 9.0f)
                    + std::sin(static_cast<float>(v.p3)) * (0.10f * reso + mallet)) * v.env * v.velocity * 0.40f;
            }

            if (v.env < 1e-4f) { v.active = false; continue; }
            const float pan = std::clamp(((static_cast<float>(v.note) - 64.0f) / 30.0f) * 0.45f, -0.6f, 0.6f);
            outL += sample * (0.72f - pan * 0.25f);
            outR += sample * (0.72f + pan * 0.25f);
        }
        audio.left[i]  += fastTanh(outL);
        audio.right[i] += fastTanh(outR);
    }
}

ParameterDescriptor WorldEthnicNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset:    return {kPreset, "Preset", "World", 0.0f, 4.0f, 0.0f, ""};
        case kTone:      return {kTone, "Tone", "World", 0.0f, 1.0f, 0.65f, "%"};
        case kExpress:   return {kExpress, "Express", "World", 0.0f, 1.0f, 0.52f, "%"};
        case kVibrato:   return {kVibrato, "Vibrato", "World", 0.0f, 1.0f, 0.35f, "%"};
        case kResonance: return {kResonance, "Body", "World", 0.0f, 1.0f, 0.55f, "%"};
        case kRelease:   return {kRelease, "Release", "World", 0.0f, 1.0f, 0.50f, "s"};
        default:         return {};
    }
}

void WorldEthnicNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset:    preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kTone:      tone_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kExpress:   express_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kVibrato:   vibrato_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kResonance: resonance_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:   release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float WorldEthnicNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset:    return preset_.load(std::memory_order_relaxed);
        case kTone:      return tone_.load(std::memory_order_relaxed);
        case kExpress:   return express_.load(std::memory_order_relaxed);
        case kVibrato:   return vibrato_.load(std::memory_order_relaxed);
        case kResonance: return resonance_.load(std::memory_order_relaxed);
        case kRelease:   return release_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// 9. Sub808BassNode (Modern Trap 808 / Distorted 808 / Deep Sub / Reese / Acid 303)
// ============================================================================

void Sub808BassNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void Sub808BassNode::reset() noexcept {
    active_ = false;
    held_ = false;
    env_ = 0.0f;
    phase1_ = phase2_ = 0.0;
    lpIc1_ = lpIc2_ = 0.0f;
    pitchBendSemis_ = 0.0f;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
}

void Sub808BassNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double invSr = 1.0 / sr;
    const int preset = static_cast<int>(std::round(std::clamp(preset_.load(std::memory_order_relaxed), 0.0f, 4.0f)));
    const float punch = std::clamp(punch_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float drive = std::clamp(drive_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float decayP = std::clamp(decay_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float cutoffP = std::clamp(cutoff_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float glideP = std::clamp(glide_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float glideCoeff = (glideP < 0.02f) ? 1.0f : static_cast<float>(1.0 - std::exp(-1.0 / ((0.008 + glideP * 0.22) * sr)));
    const float relCoeff = static_cast<float>(std::exp(-1.0 / ((0.04 + decayP * 0.65) * sr)));

    int32_t evIdx = 0;
    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;

    auto handleEventsUpTo = [&](int32_t frame) noexcept {
        if (!ctx.midiIn) return;
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= frame) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                const bool legato = active_ && held_ && (glideP > 0.05f);
                targetNote_ = ev.noteOrCc;
                if (!legato) {
                    currentNote_ = static_cast<float>(ev.noteOrCc);
                    ageSec_ = 0.0;
                    env_ = 1.0f;
                }
                velocity_ = std::clamp(ev.value, 0.05f, 1.0f);
                active_ = true;
                held_ = true;
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                if (ev.noteOrCc == targetNote_) held_ = false;
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 1) modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                else if (ev.noteOrCc == 74) brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PolyAftertouch && ev.noteOrCc == targetNote_) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::ChannelPressure) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                pitchBendSemis_ = ev.value * 2.0f;
            }
        }
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        handleEventsUpTo(i);
        if (!active_) continue;
        ageSec_ += invSr;
        currentNote_ += (static_cast<float>(targetNote_) - currentNote_) * glideCoeff;

        // 808 transient pitch drop (punchy kick thump at note onset)
        const float pitchDropSemi = (preset <= 2) ? (punch * 24.0f * std::exp(-static_cast<float>(ageSec_) * 48.0f)) : 0.0f;
        // Shift into bass register if user plays C3..C5 on keyboard while preserving C1..C2 sub keys
        const float regShift = (currentNote_ > 56.0f) ? -12.0f : 0.0f;
        const double freq = midiToHz(static_cast<double>(currentNote_ + regShift + pitchBendSemis_ + pitchDropSemi));

        if (held_) {
            if (preset <= 1) {
                env_ = std::exp(-static_cast<float>(ageSec_) * (0.35f + (1.0f - decayP) * 1.85f));
            } else {
                env_ = std::min(1.0f, env_ + static_cast<float>(invSr * 160.0));
            }
        } else {
            env_ *= relCoeff;
        }
        if (env_ < 1e-4f) { active_ = false; continue; }

        phase1_ += freq * invSr;
        if (phase1_ >= 1.0) phase1_ -= 1.0;
        const double detuneRatio = (preset == 3) ? 1.0085 : 1.0;
        phase2_ += freq * detuneRatio * invSr;
        if (phase2_ >= 1.0) phase2_ -= 1.0;

        float rawL = 0.0f, rawR = 0.0f;
        if (preset == 0 || preset == 1) {
            // Classic / Saturated Trap 808
            const float sine = std::sin(static_cast<float>(phase1_ * 6.283185307179586));
            const float tri = static_cast<float>(4.0 * std::fabs(phase1_ - 0.5) - 1.0);
            const float drv = (preset == 1) ? (2.2f + drive * 4.5f) : (1.15f + drive * 2.4f);
            const float mixed = sine * 0.85f + tri * (0.15f + drive * 0.25f);
            const float sat = fastTanh(mixed * drv + 0.08f * drive) - 0.08f * drive;
            rawL = rawR = sat;
        } else if (preset == 2) {
            // Clean Deep Sub
            const float sine = std::sin(static_cast<float>(phase1_ * 6.283185307179586));
            const float h2 = std::sin(static_cast<float>(phase1_ * 12.566370614359172)) * (0.12f * drive);
            rawL = rawR = sine + h2;
        } else if (preset == 3) {
            // Wide Detuned Reese Bass
            const float s1 = static_cast<float>(2.0 * phase1_ - 1.0);
            const float s2 = static_cast<float>(2.0 * phase2_ - 1.0);
            rawL = fastTanh((s1 * 0.65f + s2 * 0.35f) * (1.2f + drive * 2.0f));
            rawR = fastTanh((s1 * 0.35f + s2 * 0.65f) * (1.2f + drive * 2.0f));
        } else {
            // Acid 303 Squelch Bass
            const float saw = static_cast<float>(2.0 * phase1_ - 1.0);
            const float sq = (phase1_ < 0.5) ? 0.6f : -0.6f;
            rawL = rawR = fastTanh((saw * 0.7f + sq * 0.3f) * (1.3f + drive * 2.8f));
        }

        // Dynamic SVF Low-pass filter (extra snappy envelope for Acid 303!)
        const float envMod = (preset == 4) ? (std::exp(-static_cast<float>(ageSec_) * 7.5f) * 0.58f) : (punch * 0.22f * std::exp(-static_cast<float>(ageSec_) * 12.0f));
        const float exprFilter = std::max({channelPressure_, brightnessCc_, modWheel_}) * 0.35f;
        const float fcNorm = std::clamp(cutoffP * 0.85f + envMod + exprFilter, 0.03f, 0.96f);
        const float fcHz = 70.0f * std::pow(120.0f, fcNorm);
        const float g = std::tan(static_cast<float>(3.14159265358979323846 * std::clamp<double>(fcHz / sr, 0.002, 0.42)));
        const float kRes = (preset == 4) ? 0.32f : 1.15f;
        const float a1 = 1.0f / (1.0f + g * (g + kRes));
        const float a2 = g * a1;
        const float a3 = g * a2;
        const float monoIn = 0.5f * (rawL + rawR);
        const float v3 = monoIn - lpIc2_;
        const float v1 = a1 * lpIc1_ + a2 * v3;
        const float v2 = lpIc2_ + a2 * lpIc1_ + a3 * v3;
        lpIc1_ = 2.0f * v1 - lpIc1_;
        lpIc2_ = 2.0f * v2 - lpIc2_;
        const float filtered = v2;

        const float widthDiff = (rawL - rawR) * 0.32f;
        const float outGain = env_ * velocity_ * 0.52f;
        audio.left[i]  += fastTanh((filtered + widthDiff) * outGain);
        audio.right[i] += fastTanh((filtered - widthDiff) * outGain);
    }
}

ParameterDescriptor Sub808BassNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreset: return {kPreset, "Preset", "808", 0.0f, 4.0f, 0.0f, ""};
        case kPunch:  return {kPunch, "Punch", "808", 0.0f, 1.0f, 0.62f, "%"};
        case kDrive:  return {kDrive, "Drive", "808", 0.0f, 1.0f, 0.36f, "%"};
        case kDecay:  return {kDecay, "Decay", "808", 0.0f, 1.0f, 0.68f, "s"};
        case kCutoff: return {kCutoff, "Cutoff", "808", 0.0f, 1.0f, 0.72f, "Hz"};
        case kGlide:  return {kGlide, "Glide", "808", 0.0f, 1.0f, 0.18f, "ms"};
        default:      return {};
    }
}

void Sub808BassNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kPreset: preset_.store(std::clamp(value, 0.0f, 4.0f), std::memory_order_relaxed); break;
        case kPunch:  punch_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDrive:  drive_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDecay:  decay_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kCutoff: cutoff_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kGlide:  glide_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float Sub808BassNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreset: return preset_.load(std::memory_order_relaxed);
        case kPunch:  return punch_.load(std::memory_order_relaxed);
        case kDrive:  return drive_.load(std::memory_order_relaxed);
        case kDecay:  return decay_.load(std::memory_order_relaxed);
        case kCutoff: return cutoff_.load(std::memory_order_relaxed);
        case kGlide:  return glide_.load(std::memory_order_relaxed);
        default:      return 0.0f;
    }
}

} // namespace irideswave
