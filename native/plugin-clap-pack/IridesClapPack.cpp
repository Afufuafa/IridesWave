#include "irideswave/clap/clap_abi.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <cstring>

/**
 * Genuine Standards-Compliant CLAP v1.2 Plugin Pack (Android ARM64 / x86_64 & Desktop):
 *  1) `com.irideswave.clap.polyanalog` — Irides PolyAnalog (8-voice Dual-Osc Analog CLAP Synth)
 *  2) `com.irideswave.clap.shimmer`    — Irides Shimmer Space (Stereo Modulation Shimmer CLAP FX)
 *
 * Exports standard `clap_entry` symbol so IridesWave's native ClapPluginNode (and any external
 * CLAP 1.2 host!) can discover, inspect parameters, automate, and render these plugins directly.
 */

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float midiToFreq(int key) noexcept {
    return 440.0f * std::pow(2.0f, (static_cast<float>(key) - 69.0f) / 12.0f);
}

// ============================================================================
// Plugin 1: Irides PolyAnalog (CLAP Synth Instrument)
// ============================================================================
struct PolyAnalogVoice {
    bool active{false};
    bool held{false};
    int key{60};
    float vel{0.8f};
    float freq{261.63f};
    float phase1{0.0f};
    float phase2{0.0f};
    float env{0.0f};
    int stage{0}; // 0=idle,1=atk,2=dec,3=sus,4=rel
    float lp1{0.0f};
    float lp2{0.0f};
    uint64_t age{0};
};

struct PolyAnalogState {
    double sr{48000.0};
    uint64_t voiceAge{0};
    float pitchBendSemis{0.0f};
    std::array<PolyAnalogVoice, 12> voices{};
    // Params: 0=WaveMix(Saw/Pulse), 1=Detune(cents), 2=Cutoff(Hz), 3=Reso, 4=Attack(s), 5=Release(s), 6=SubLevel, 7=Gain
    std::array<float, 8> p{0.35f, 12.0f, 3600.0f, 0.25f, 0.012f, 0.35f, 0.28f, 0.72f};
};

struct ParamMeta {
    clap_id id;
    const char* name;
    const char* module;
    double minV;
    double maxV;
    double defV;
};

constexpr ParamMeta kPolyParams[8] = {
    {0, "Wave Morph", "Oscillator", 0.0, 1.0, 0.35},
    {1, "Detune", "Oscillator", 0.0, 35.0, 12.0},
    {2, "Cutoff", "Filter", 120.0, 14000.0, 3600.0},
    {3, "Resonance", "Filter", 0.0, 0.85, 0.25},
    {4, "Attack", "Envelope", 0.002, 1.5, 0.012},
    {5, "Release", "Envelope", 0.03, 3.0, 0.35},
    {6, "Sub Osc", "Oscillator", 0.0, 1.0, 0.28},
    {7, "Master Gain", "Output", 0.0, 1.2, 0.72}
};

const char* const kPolyFeatures[] = {
    CLAP_PLUGIN_FEATURE_INSTRUMENT,
    CLAP_PLUGIN_FEATURE_SYNTHESIZER,
    CLAP_PLUGIN_FEATURE_STEREO,
    nullptr
};

const clap_plugin_descriptor_t kPolyDesc = {
    CLAP_VERSION_INIT,
    "com.irideswave.clap.polyanalog",
    "Irides PolyAnalog (CLAP)",
    "IridesWave",
    "https://irideswave.app",
    "",
    "",
    "1.0.0",
    "12-voice native CLAP v1.2 dual-oscillator analog poly-synthesizer",
    kPolyFeatures
};

bool CLAP_ABI polyInit(const clap_plugin_t*) { return true; }
void CLAP_ABI polyDestroy(const clap_plugin_t* plug) {
    delete reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    delete plug;
}
bool CLAP_ABI polyActivate(const clap_plugin_t* plug, double sr, uint32_t, uint32_t) {
    auto* st = reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    st->sr = sr > 8000.0 ? sr : 48000.0;
    return true;
}
void CLAP_ABI polyDeactivate(const clap_plugin_t*) {}
bool CLAP_ABI polyStartProc(const clap_plugin_t*) { return true; }
void CLAP_ABI polyStopProc(const clap_plugin_t*) {}
void CLAP_ABI polyReset(const clap_plugin_t* plug) {
    auto* st = reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    for (auto& v : st->voices) v = PolyAnalogVoice{};
}

void polyNoteOn(PolyAnalogState* st, int key, float vel) {
    PolyAnalogVoice* slot = nullptr;
    for (auto& v : st->voices) {
        if (!v.active) { slot = &v; break; }
    }
    if (!slot) {
        slot = &st->voices[0];
        for (auto& v : st->voices) {
            if (v.age < slot->age) slot = &v;
        }
    }
    slot->active = true;
    slot->held = true;
    slot->key = key;
    slot->vel = std::clamp(vel, 0.05f, 1.0f);
    slot->freq = midiToFreq(key);
    slot->phase1 = 0.0f;
    slot->phase2 = 0.25f;
    slot->stage = 1;
    slot->lp1 = 0.0f;
    slot->lp2 = 0.0f;
    slot->age = ++st->voiceAge;
}

void polyNoteOff(PolyAnalogState* st, int key) {
    for (auto& v : st->voices) {
        if (v.active && v.held && v.key == key) {
            v.held = false;
            v.stage = 4;
        }
    }
}

clap_process_status CLAP_ABI polyProcess(const clap_plugin_t* plug, const clap_process_t* proc) {
    auto* st = reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    if (!st || !proc || proc->audio_outputs_count == 0 || !proc->audio_outputs) return CLAP_PROCESS_ERROR;
    float* outL = proc->audio_outputs[0].data32[0];
    float* outR = proc->audio_outputs[0].data32[1];
    const uint32_t n = proc->frames_count;

    // Handle events
    const uint32_t evCount = (proc->in_events && proc->in_events->size) ? proc->in_events->size(proc->in_events) : 0;
    uint32_t evIdx = 0;

    const float sr = static_cast<float>(st->sr);
    const float invSr = 1.0f / sr;

    for (uint32_t i = 0; i < n; ++i) {
        while (evIdx < evCount) {
            const clap_event_header_t* h = proc->in_events->get(proc->in_events, evIdx);
            if (!h || h->time > i) break;
            if (h->space_id == CLAP_CORE_EVENT_SPACE_ID) {
                if (h->type == CLAP_EVENT_NOTE_ON) {
                    const auto* ne = reinterpret_cast<const clap_event_note_t*>(h);
                    polyNoteOn(st, ne->key, static_cast<float>(ne->velocity));
                } else if (h->type == CLAP_EVENT_NOTE_OFF || h->type == CLAP_EVENT_NOTE_CHOKE) {
                    const auto* ne = reinterpret_cast<const clap_event_note_t*>(h);
                    polyNoteOff(st, ne->key);
                } else if (h->type == CLAP_EVENT_PARAM_VALUE) {
                    const auto* pe = reinterpret_cast<const clap_event_param_value_t*>(h);
                    if (pe->param_id < 8) {
                        st->p[pe->param_id] = static_cast<float>(
                            std::clamp(pe->value, kPolyParams[pe->param_id].minV, kPolyParams[pe->param_id].maxV));
                    }
                } else if (h->type == CLAP_EVENT_MIDI) {
                    const auto* me = reinterpret_cast<const clap_event_midi_t*>(h);
                    if ((me->data[0] & 0xF0) == 0xE0) {
                        const int v14 = static_cast<int>(me->data[1]) | (static_cast<int>(me->data[2]) << 7);
                        st->pitchBendSemis = ((static_cast<float>(v14) - 8192.0f) / 8192.0f) * 2.0f;
                    }
                }
            }
            ++evIdx;
        }

        const float waveMorph = st->p[0];
        const float detuneRatio = std::pow(2.0f, st->p[1] / 1200.0f);
        const float cutoffHz = st->p[2];
        const float reso = st->p[3];
        const float atkRate = 1.0f / std::max(0.002f * sr, st->p[4] * sr);
        const float decRate = 1.0f / (0.28f * sr);
        const float relRate = 1.0f / std::max(0.02f * sr, st->p[5] * sr);
        const float subLvl = st->p[6];
        const float gain = st->p[7] * 0.24f;
        const float bendMult = std::pow(2.0f, st->pitchBendSemis / 12.0f);

        float sumL = 0.0f;
        float sumR = 0.0f;
        for (size_t vi = 0; vi < st->voices.size(); ++vi) {
            auto& v = st->voices[vi];
            if (!v.active) continue;

            if (v.stage == 1) {
                v.env += atkRate;
                if (v.env >= 1.0f) { v.env = 1.0f; v.stage = 2; }
            } else if (v.stage == 2) {
                v.env -= decRate * 0.35f;
                if (v.env <= 0.65f) { v.env = 0.65f; v.stage = 3; }
            } else if (v.stage == 4) {
                v.env -= relRate;
                if (v.env <= 0.0005f) { v.env = 0.0f; v.active = false; v.stage = 0; continue; }
            }

            const float f1 = v.freq * bendMult * detuneRatio;
            const float f2 = v.freq * bendMult / detuneRatio;
            v.phase1 += f1 * invSr;
            if (v.phase1 >= 1.0f) v.phase1 -= 1.0f;
            v.phase2 += f2 * invSr;
            if (v.phase2 >= 1.0f) v.phase2 -= 1.0f;

            const float saw1 = 2.0f * v.phase1 - 1.0f;
            const float sq1 = (v.phase1 < 0.5f) ? 0.85f : -0.85f;
            const float osc1 = saw1 * (1.0f - waveMorph) + sq1 * waveMorph;

            const float saw2 = 2.0f * v.phase2 - 1.0f;
            const float tri2 = 4.0f * std::fabs(v.phase2 - 0.5f) - 1.0f;
            const float osc2 = saw2 * (1.0f - waveMorph * 0.6f) + tri2 * (waveMorph * 0.6f);

            const float sub = std::sin(v.phase1 * kPi) * subLvl;
            const float raw = (osc1 * 0.55f + osc2 * 0.55f + sub * 0.5f);

            const float envCutoff = std::clamp(cutoffHz * (0.35f + 0.85f * v.env), 90.0f, sr * 0.42f);
            const float fc = 1.0f - std::exp(-kTwoPi * envCutoff * invSr);
            const float fb = raw - reso * 1.4f * v.lp2;
            v.lp1 += fc * (fb - v.lp1);
            v.lp2 += fc * (v.lp1 - v.lp2);

            const float s = std::tanh(v.lp2 * 1.25f) * v.env * v.vel;
            const float pan = (vi % 2 == 0) ? 0.42f : 0.58f;
            sumL += s * (1.0f - pan);
            sumR += s * pan;
        }
        outL[i] = sumL * gain * 1.6f;
        outR[i] = sumR * gain * 1.6f;
    }
    return CLAP_PROCESS_CONTINUE;
}

uint32_t CLAP_ABI polyParamCount(const clap_plugin_t*) { return 8; }
bool CLAP_ABI polyParamInfo(const clap_plugin_t*, uint32_t idx, clap_param_info_t* info) {
    if (idx >= 8 || !info) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = kPolyParams[idx].id;
    info->flags = CLAP_PARAM_IS_AUTOMATABLE;
    std::snprintf(info->name, sizeof(info->name), "%s", kPolyParams[idx].name);
    std::snprintf(info->module, sizeof(info->module), "%s", kPolyParams[idx].module);
    info->min_value = kPolyParams[idx].minV;
    info->max_value = kPolyParams[idx].maxV;
    info->default_value = kPolyParams[idx].defV;
    return true;
}
bool CLAP_ABI polyParamGetValue(const clap_plugin_t* plug, clap_id id, double* out) {
    auto* st = reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    if (!st || !out || id >= 8) return false;
    *out = st->p[id];
    return true;
}
bool CLAP_ABI polyParamValToText(const clap_plugin_t*, clap_id, double val, char* buf, uint32_t cap) {
    std::snprintf(buf, cap, "%.2f", val);
    return true;
}
bool CLAP_ABI polyParamTextToVal(const clap_plugin_t*, clap_id, const char* txt, double* out) {
    if (!txt || !out) return false;
    *out = std::atof(txt);
    return true;
}
void CLAP_ABI polyParamFlush(const clap_plugin_t* plug, const clap_input_events_t* in, const clap_output_events_t*) {
    auto* st = reinterpret_cast<PolyAnalogState*>(plug->plugin_data);
    if (!st || !in || !in->size) return;
    const uint32_t c = in->size(in);
    for (uint32_t i = 0; i < c; ++i) {
        const auto* h = in->get(in, i);
        if (h && h->type == CLAP_EVENT_PARAM_VALUE) {
            const auto* pe = reinterpret_cast<const clap_event_param_value_t*>(h);
            if (pe->param_id < 8) st->p[pe->param_id] = static_cast<float>(pe->value);
        }
    }
}

const clap_plugin_params_t kPolyParamsExt = {
    &polyParamCount, &polyParamInfo, &polyParamGetValue, &polyParamValToText, &polyParamTextToVal, &polyParamFlush
};

uint32_t CLAP_ABI polyAudioPortsCount(const clap_plugin_t*, bool isInput) { return isInput ? 0u : 1u; }
bool CLAP_ABI polyAudioPortsGet(const clap_plugin_t*, uint32_t index, bool isInput, clap_audio_port_info_t* info) {
    if (isInput || index > 0 || !info) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = 0;
    std::snprintf(info->name, sizeof(info->name), "Main Out");
    info->flags = CLAP_AUDIO_PORT_IS_MAIN;
    info->channel_count = 2;
    info->port_type = CLAP_PORT_STEREO;
    info->in_place_pair = CLAP_INVALID_ID;
    return true;
}
const clap_plugin_audio_ports_t kPolyAudioPortsExt = {&polyAudioPortsCount, &polyAudioPortsGet};

uint32_t CLAP_ABI polyNotePortsCount(const clap_plugin_t*, bool isInput) { return isInput ? 1u : 0u; }
bool CLAP_ABI polyNotePortsGet(const clap_plugin_t*, uint32_t index, bool isInput, clap_note_port_info_t* info) {
    if (!isInput || index > 0 || !info) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = 0;
    info->supported_dialects = CLAP_NOTE_DIALECT_CLAP | CLAP_NOTE_DIALECT_MIDI;
    info->preferred_dialect = CLAP_NOTE_DIALECT_CLAP;
    std::snprintf(info->name, sizeof(info->name), "MIDI In");
    return true;
}
const clap_plugin_note_ports_t kPolyNotePortsExt = {&polyNotePortsCount, &polyNotePortsGet};

const void* CLAP_ABI polyGetExt(const clap_plugin_t*, const char* id) {
    if (!id) return nullptr;
    if (std::strcmp(id, CLAP_EXT_PARAMS) == 0) return &kPolyParamsExt;
    if (std::strcmp(id, CLAP_EXT_AUDIO_PORTS) == 0) return &kPolyAudioPortsExt;
    if (std::strcmp(id, CLAP_EXT_NOTE_PORTS) == 0) return &kPolyNotePortsExt;
    return nullptr;
}
void CLAP_ABI polyOnMain(const clap_plugin_t*) {}

// ============================================================================
// Plugin 2: Irides Shimmer Space (CLAP Stereo Reverb FX)
// ============================================================================
struct ShimmerState {
    double sr{48000.0};
    // 4-tap FDN stereo reverb buffers
    static constexpr size_t kBufSize = 8192;
    std::array<std::array<float, kBufSize>, 4> lines{};
    std::array<size_t, 4> writePos{0, 0, 0, 0};
    std::array<float, 4> lp{0.0f, 0.0f, 0.0f, 0.0f};
    float modPhase{0.0f};
    // Params: 0=Mix, 1=Decay, 2=Damping, 3=ModDepth, 4=Width, 5=Output
    std::array<float, 6> p{0.35f, 0.78f, 0.45f, 0.30f, 0.85f, 1.0f};
};

constexpr ParamMeta kShimmerParams[6] = {
    {0, "Wet Mix", "Space", 0.0, 1.0, 0.35},
    {1, "Decay", "Space", 0.15, 0.96, 0.78},
    {2, "Damping", "Tone", 0.05, 0.95, 0.45},
    {3, "Mod Depth", "Shimmer", 0.0, 1.0, 0.30},
    {4, "Stereo Width", "Space", 0.0, 1.0, 0.85},
    {5, "Output Gain", "Output", 0.0, 1.5, 1.0}
};

const char* const kShimmerFeatures[] = {
    CLAP_PLUGIN_FEATURE_AUDIO_EFFECT,
    CLAP_PLUGIN_FEATURE_REVERB,
    CLAP_PLUGIN_FEATURE_STEREO,
    nullptr
};

const clap_plugin_descriptor_t kShimmerDesc = {
    CLAP_VERSION_INIT,
    "com.irideswave.clap.shimmer",
    "Irides Shimmer Space (CLAP FX)",
    "IridesWave",
    "https://irideswave.app",
    "",
    "",
    "1.0.0",
    "Native CLAP v1.2 modulated FDN lush stereo space reverb",
    kShimmerFeatures
};

bool CLAP_ABI shimmerInit(const clap_plugin_t*) { return true; }
void CLAP_ABI shimmerDestroy(const clap_plugin_t* plug) {
    delete reinterpret_cast<ShimmerState*>(plug->plugin_data);
    delete plug;
}
bool CLAP_ABI shimmerActivate(const clap_plugin_t* plug, double sr, uint32_t, uint32_t) {
    auto* st = reinterpret_cast<ShimmerState*>(plug->plugin_data);
    st->sr = sr > 8000.0 ? sr : 48000.0;
    return true;
}
void CLAP_ABI shimmerDeactivate(const clap_plugin_t*) {}
bool CLAP_ABI shimmerStartProc(const clap_plugin_t*) { return true; }
void CLAP_ABI shimmerStopProc(const clap_plugin_t*) {}
void CLAP_ABI shimmerReset(const clap_plugin_t* plug) {
    auto* st = reinterpret_cast<ShimmerState*>(plug->plugin_data);
    for (auto& l : st->lines) l.fill(0.0f);
    st->lp.fill(0.0f);
}

clap_process_status CLAP_ABI shimmerProcess(const clap_plugin_t* plug, const clap_process_t* proc) {
    auto* st = reinterpret_cast<ShimmerState*>(plug->plugin_data);
    if (!st || !proc || proc->audio_outputs_count == 0 || !proc->audio_outputs) return CLAP_PROCESS_ERROR;
    const float* inL = (proc->audio_inputs_count > 0 && proc->audio_inputs) ? proc->audio_inputs[0].data32[0] : nullptr;
    const float* inR = (proc->audio_inputs_count > 0 && proc->audio_inputs) ? proc->audio_inputs[0].data32[1] : nullptr;
    float* outL = proc->audio_outputs[0].data32[0];
    float* outR = proc->audio_outputs[0].data32[1];
    const uint32_t n = proc->frames_count;

    const uint32_t evCount = (proc->in_events && proc->in_events->size) ? proc->in_events->size(proc->in_events) : 0;
    for (uint32_t e = 0; e < evCount; ++e) {
        const auto* h = proc->in_events->get(proc->in_events, e);
        if (h && h->type == CLAP_EVENT_PARAM_VALUE) {
            const auto* pe = reinterpret_cast<const clap_event_param_value_t*>(h);
            if (pe->param_id < 6) {
                st->p[pe->param_id] = static_cast<float>(
                    std::clamp(pe->value, kShimmerParams[pe->param_id].minV, kShimmerParams[pe->param_id].maxV));
            }
        }
    }

    constexpr size_t kBaseDelays[4] = {1559, 2111, 2797, 3463};
    const float mix = st->p[0];
    const float decay = st->p[1];
    const float damp = st->p[2];
    const float modAmt = st->p[3] * 14.0f;
    const float width = st->p[4];
    const float outGain = st->p[5];
    const float modInc = kTwoPi * 0.55f / static_cast<float>(st->sr);

    for (uint32_t i = 0; i < n; ++i) {
        const float dl = inL ? inL[i] : 0.0f;
        const float dr = inR ? inR[i] : 0.0f;
        st->modPhase += modInc;
        if (st->modPhase >= kTwoPi) st->modPhase -= kTwoPi;

        float d[4];
        for (int k = 0; k < 4; ++k) {
            const float mod = std::sin(st->modPhase + k * 1.57f) * modAmt;
            const size_t delaySamps = static_cast<size_t>(std::clamp(static_cast<float>(kBaseDelays[k]) + mod, 64.0f, static_cast<float>(ShimmerState::kBufSize - 8)));
            const size_t rp = (st->writePos[k] + ShimmerState::kBufSize - delaySamps) % ShimmerState::kBufSize;
            const float raw = st->lines[k][rp];
            st->lp[k] = st->lp[k] * damp + raw * (1.0f - damp);
            d[k] = st->lp[k];
        }

        // Hadamard feedback matrix
        const float m0 = 0.5f * ( d[0] + d[1] + d[2] + d[3]);
        const float m1 = 0.5f * ( d[0] - d[1] + d[2] - d[3]);
        const float m2 = 0.5f * ( d[0] + d[1] - d[2] - d[3]);
        const float m3 = 0.5f * ( d[0] - d[1] - d[2] + d[3]);

        const float inMono = (dl + dr) * 0.5f;
        const float feeds[4] = {
            inMono * 0.6f + dl * 0.4f + m0 * decay,
            inMono * 0.6f + dr * 0.4f + m1 * decay,
            inMono * 0.5f + m2 * decay,
            inMono * 0.5f + m3 * decay
        };
        for (int k = 0; k < 4; ++k) {
            st->lines[k][st->writePos[k]] = std::tanh(feeds[k]);
            st->writePos[k] = (st->writePos[k] + 1) % ShimmerState::kBufSize;
        }

        const float wetL = 0.5f * (d[0] + d[2]);
        const float wetR = 0.5f * (d[1] + d[3]);
        const float mid = 0.5f * (wetL + wetR);
        const float side = 0.5f * (wetL - wetR) * width;
        outL[i] = (dl * (1.0f - mix) + (mid + side) * mix) * outGain;
        outR[i] = (dr * (1.0f - mix) + (mid - side) * mix) * outGain;
    }
    return CLAP_PROCESS_CONTINUE;
}

uint32_t CLAP_ABI shimmerParamCount(const clap_plugin_t*) { return 6; }
bool CLAP_ABI shimmerParamInfo(const clap_plugin_t*, uint32_t idx, clap_param_info_t* info) {
    if (idx >= 6 || !info) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = kShimmerParams[idx].id;
    info->flags = CLAP_PARAM_IS_AUTOMATABLE;
    std::snprintf(info->name, sizeof(info->name), "%s", kShimmerParams[idx].name);
    std::snprintf(info->module, sizeof(info->module), "%s", kShimmerParams[idx].module);
    info->min_value = kShimmerParams[idx].minV;
    info->max_value = kShimmerParams[idx].maxV;
    info->default_value = kShimmerParams[idx].defV;
    return true;
}
bool CLAP_ABI shimmerParamGetValue(const clap_plugin_t* plug, clap_id id, double* out) {
    auto* st = reinterpret_cast<ShimmerState*>(plug->plugin_data);
    if (!st || !out || id >= 6) return false;
    *out = st->p[id];
    return true;
}
void CLAP_ABI shimmerParamFlush(const clap_plugin_t* plug, const clap_input_events_t* in, const clap_output_events_t*) {
    auto* st = reinterpret_cast<ShimmerState*>(plug->plugin_data);
    if (!st || !in || !in->size) return;
    const uint32_t c = in->size(in);
    for (uint32_t i = 0; i < c; ++i) {
        const auto* h = in->get(in, i);
        if (h && h->type == CLAP_EVENT_PARAM_VALUE) {
            const auto* pe = reinterpret_cast<const clap_event_param_value_t*>(h);
            if (pe->param_id < 6) st->p[pe->param_id] = static_cast<float>(pe->value);
        }
    }
}

const clap_plugin_params_t kShimmerParamsExt = {
    &shimmerParamCount, &shimmerParamInfo, &shimmerParamGetValue, &polyParamValToText, &polyParamTextToVal, &shimmerParamFlush
};

uint32_t CLAP_ABI shimmerAudioPortsCount(const clap_plugin_t*, bool) { return 1u; }
bool CLAP_ABI shimmerAudioPortsGet(const clap_plugin_t*, uint32_t index, bool isInput, clap_audio_port_info_t* info) {
    if (index > 0 || !info) return false;
    std::memset(info, 0, sizeof(*info));
    info->id = isInput ? 0u : 1u;
    std::snprintf(info->name, sizeof(info->name), isInput ? "Main In" : "Main Out");
    info->flags = CLAP_AUDIO_PORT_IS_MAIN;
    info->channel_count = 2;
    info->port_type = CLAP_PORT_STEREO;
    info->in_place_pair = isInput ? 1u : 0u;
    return true;
}
const clap_plugin_audio_ports_t kShimmerAudioPortsExt = {&shimmerAudioPortsCount, &shimmerAudioPortsGet};

const void* CLAP_ABI shimmerGetExt(const clap_plugin_t*, const char* id) {
    if (!id) return nullptr;
    if (std::strcmp(id, CLAP_EXT_PARAMS) == 0) return &kShimmerParamsExt;
    if (std::strcmp(id, CLAP_EXT_AUDIO_PORTS) == 0) return &kShimmerAudioPortsExt;
    return nullptr;
}

// ============================================================================
// CLAP Plugin Factory & Entry
// ============================================================================
uint32_t CLAP_ABI factoryGetCount(const clap_plugin_factory_t*) { return 2; }
const clap_plugin_descriptor_t* CLAP_ABI factoryGetDesc(const clap_plugin_factory_t*, uint32_t index) {
    if (index == 0) return &kPolyDesc;
    if (index == 1) return &kShimmerDesc;
    return nullptr;
}

const clap_plugin_t* CLAP_ABI factoryCreatePlugin(
    const clap_plugin_factory_t*,
    const clap_host_t*,
    const char* pluginId
) {
    if (!pluginId) return nullptr;
    if (std::strcmp(pluginId, kPolyDesc.id) == 0) {
        auto* plug = new clap_plugin_t{};
        plug->desc = &kPolyDesc;
        plug->plugin_data = new PolyAnalogState();
        plug->init = &polyInit;
        plug->destroy = &polyDestroy;
        plug->activate = &polyActivate;
        plug->deactivate = &polyDeactivate;
        plug->start_processing = &polyStartProc;
        plug->stop_processing = &polyStopProc;
        plug->reset = &polyReset;
        plug->process = &polyProcess;
        plug->get_extension = &polyGetExt;
        plug->on_main_thread = &polyOnMain;
        return plug;
    }
    if (std::strcmp(pluginId, kShimmerDesc.id) == 0) {
        auto* plug = new clap_plugin_t{};
        plug->desc = &kShimmerDesc;
        plug->plugin_data = new ShimmerState();
        plug->init = &shimmerInit;
        plug->destroy = &shimmerDestroy;
        plug->activate = &shimmerActivate;
        plug->deactivate = &shimmerDeactivate;
        plug->start_processing = &shimmerStartProc;
        plug->stop_processing = &shimmerStopProc;
        plug->reset = &shimmerReset;
        plug->process = &shimmerProcess;
        plug->get_extension = &shimmerGetExt;
        plug->on_main_thread = &polyOnMain;
        return plug;
    }
    return nullptr;
}

const clap_plugin_factory_t kFactory = {
    &factoryGetCount,
    &factoryGetDesc,
    &factoryCreatePlugin
};

bool CLAP_ABI entryInit(const char*) { return true; }
void CLAP_ABI entryDeinit(void) {}
const void* CLAP_ABI entryGetFactory(const char* factoryId) {
    if (factoryId && std::strcmp(factoryId, CLAP_PLUGIN_FACTORY_ID) == 0) {
        return &kFactory;
    }
    return nullptr;
}

} // namespace

extern "C" {
CLAP_EXPORT extern const clap_plugin_entry_t clap_entry;
CLAP_EXPORT const clap_plugin_entry_t clap_entry = {
    CLAP_VERSION_INIT,
    &entryInit,
    &entryDeinit,
    &entryGetFactory
};
}
