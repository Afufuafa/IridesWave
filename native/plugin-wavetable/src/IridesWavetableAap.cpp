#include "irideswave/wavetable/AapPluginAbi.h"
#include "irideswave/wavetable/WavetableSynth.h"
#include "irideswave/midi/UmpEvent.h"
#include <algorithm>
#include <cstring>
#include <new>

namespace {

using namespace irideswave;
using namespace irideswave::wavetable;

struct IridesWavetableInstance {
    WavetableSynth synth;
    double sampleRate{kDefaultSampleRate};
    bool active{false};
    MidiEventBuffer midiScratch;
};

// ============================================================================
// AAP v0.12.2 Parameters Extension
// ============================================================================
int32_t wt_get_parameter_count(aap_parameters_extension_t*, AndroidAudioPlugin*) {
    return kParamCount;
}

aap_parameter_info_t wt_get_parameter(aap_parameters_extension_t*, AndroidAudioPlugin*, int32_t index) {
    aap_parameter_info_t info{};
    if (index < 0 || index >= kParamCount) {
        info.stable_id = -1;
        return info;
    }
    const auto& spec = getParamSpecs()[index];
    info.stable_id = static_cast<int16_t>(spec.id);
    std::strncpy(info.display_name, spec.name, AAP_MAX_PARAMETER_NAME_CHARS - 1);
    std::strncpy(info.path, spec.group, AAP_MAX_PARAMETER_PATH_CHARS - 1);
    info.min_value = spec.minVal;
    info.max_value = spec.maxVal;
    info.default_value = spec.defaultVal;
    info.per_note_enabled = false;
    return info;
}

double wt_get_parameter_property(aap_parameters_extension_t*, AndroidAudioPlugin*, int32_t, int32_t) {
    return 0.0;
}

int32_t wt_get_enumeration_count(aap_parameters_extension_t*, AndroidAudioPlugin*, int32_t parameterId) {
    if (parameterId == kOsc1Table || parameterId == kOsc2Table) return kNumWavetables;
    if (parameterId == kFilterType) return 3;
    if (parameterId == kPresetIndex) return kNumFactoryPresets;
    if (parameterId == kLfoShape) return 4;
    if (parameterId == kVoiceMode) return 2;
    return 0;
}

aap_parameter_enum_t wt_get_enumeration(aap_parameters_extension_t*, AndroidAudioPlugin*,
                                        int32_t parameterId, int32_t enumIndex) {
    aap_parameter_enum_t e{};
    if (parameterId == kOsc1Table || parameterId == kOsc2Table) {
        const int32_t idx = std::clamp(enumIndex, 0, kNumWavetables - 1);
        std::strncpy(e.name, WavetableBank::instance().getTableName(idx), AAP_MAX_PARAMETER_ENUM_NAME - 1);
        e.value = static_cast<double>(idx);
    } else if (parameterId == kFilterType) {
        static constexpr const char* kFilterNames[3] = {"LowPass", "BandPass", "HighPass"};
        const int32_t idx = std::clamp(enumIndex, 0, 2);
        std::strncpy(e.name, kFilterNames[idx], AAP_MAX_PARAMETER_ENUM_NAME - 1);
        e.value = static_cast<double>(idx);
    } else if (parameterId == kPresetIndex) {
        static constexpr const char* kPresets[kNumFactoryPresets] = {
            "Init Saw",
            "Supersaw Lead",
            "Deep Sub Bass",
            "Formant Pad",
            "Glass Pluck",
            "HyperSaw Anthem",
            "Acid 303 Bass",
            "Ethereal Choir",
            "Crystal FM Bell",
            "Mono Glide Lead"
        };
        const int32_t idx = std::clamp(enumIndex, 0, kNumFactoryPresets - 1);
        std::strncpy(e.name, kPresets[idx], AAP_MAX_PARAMETER_ENUM_NAME - 1);
        e.value = static_cast<double>(idx);
    } else if (parameterId == kLfoShape) {
        static constexpr const char* kLfoShapes[4] = {"Sine", "Triangle", "Saw", "S&H"};
        const int32_t idx = std::clamp(enumIndex, 0, 3);
        std::strncpy(e.name, kLfoShapes[idx], AAP_MAX_PARAMETER_ENUM_NAME - 1);
        e.value = static_cast<double>(idx);
    } else if (parameterId == kVoiceMode) {
        static constexpr const char* kVoiceModes[2] = {"Poly", "Mono Legato"};
        const int32_t idx = std::clamp(enumIndex, 0, 1);
        std::strncpy(e.name, kVoiceModes[idx], AAP_MAX_PARAMETER_ENUM_NAME - 1);
        e.value = static_cast<double>(idx);
    }
    return e;
}

static aap_parameters_extension_t gParametersExt = {
    nullptr,
    wt_get_parameter_count,
    wt_get_parameter,
    wt_get_parameter_property,
    wt_get_enumeration_count,
    wt_get_enumeration
};

// ============================================================================
// AAP v0.12.2 State Extension
// ============================================================================
size_t wt_get_state_size(aap_state_extension_t*, AndroidAudioPlugin* plugin) {
    if (!plugin || !plugin->plugin_specific) return 0;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    return inst->synth.saveState().size();
}

void wt_get_state(aap_state_extension_t*, AndroidAudioPlugin* plugin, aap_state_t* destination) {
    if (!plugin || !plugin->plugin_specific || !destination || !destination->data) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    const auto bytes = inst->synth.saveState();
    const size_t n = std::min(destination->data_size, bytes.size());
    std::memcpy(destination->data, bytes.data(), n);
    destination->data_size = n;
}

void wt_set_state(aap_state_extension_t*, AndroidAudioPlugin* plugin, aap_state_t* source) {
    if (!plugin || !plugin->plugin_specific || !source || !source->data) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    inst->synth.loadState(static_cast<const uint8_t*>(source->data), source->data_size);
}

static aap_state_extension_t gStateExt = {
    nullptr,
    wt_get_state_size,
    wt_get_state,
    wt_set_state
};

// ============================================================================
// AAP Core Lifecycle Callbacks
// ============================================================================
void wt_prepare(AndroidAudioPlugin* plugin, int sampleRate, aap_buffer_t* audioBuffer) {
    if (!plugin || !plugin->plugin_specific) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    inst->sampleRate = (sampleRate > 8000) ? static_cast<double>(sampleRate) : kDefaultSampleRate;
    const int32_t maxFrames = (audioBuffer && audioBuffer->num_frames)
        ? audioBuffer->num_frames(audioBuffer) : kMaxBlockFrames;
    inst->synth.prepare(inst->sampleRate, maxFrames);
}

void wt_activate(AndroidAudioPlugin* plugin) {
    if (!plugin || !plugin->plugin_specific) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    inst->active = true;
}

void wt_deactivate(AndroidAudioPlugin* plugin) {
    if (!plugin || !plugin->plugin_specific) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    inst->active = false;
    inst->synth.reset();
}

void wt_process(AndroidAudioPlugin* plugin, aap_buffer_t* audioBuffer, int32_t frameCount, int64_t /*timeoutNs*/) {
    if (!plugin || !plugin->plugin_specific || !audioBuffer || frameCount <= 0) return;
    auto* inst = static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    if (!inst->active) return;

    // Resolve stereo audio output buffers (bus API preferred, flattened port fallback)
    float* outL = nullptr;
    float* outR = nullptr;
    if (audioBuffer->get_audio_channels && audioBuffer->get_audio_channel_count) {
        const int32_t chCount = audioBuffer->get_audio_channel_count(audioBuffer, AAP_PORT_DIRECTION_OUTPUT, 0);
        float** chs = audioBuffer->get_audio_channels(audioBuffer, AAP_PORT_DIRECTION_OUTPUT, 0);
        if (chs && chCount >= 1) outL = chs[0];
        if (chs && chCount >= 2) outR = chs[1];
    }
    if (!outL && audioBuffer->get_buffer && audioBuffer->num_ports && audioBuffer->num_ports(audioBuffer) >= 2) {
        outL = static_cast<float*>(audioBuffer->get_buffer(audioBuffer, 0));
        outR = static_cast<float*>(audioBuffer->get_buffer(audioBuffer, 1));
    }
    if (!outL || !outR) return;

    // Decode incoming MIDI 2.0 UMP event buffer
    inst->midiScratch.clear();
    void* rawMidi = nullptr;
    int32_t rawCap = 0;
    if (audioBuffer->get_event_buffer && audioBuffer->get_event_buffer_capacity) {
        rawMidi = audioBuffer->get_event_buffer(audioBuffer, AAP_PORT_DIRECTION_INPUT, 0);
        rawCap  = audioBuffer->get_event_buffer_capacity(audioBuffer, AAP_PORT_DIRECTION_INPUT, 0);
    }
    if (rawMidi && rawCap > static_cast<int32_t>(sizeof(AAPMidiBufferHeader))) {
        const auto* header = static_cast<const AAPMidiBufferHeader*>(rawMidi);
        const int32_t payloadBytes = std::min(
            static_cast<int32_t>(header->length),
            rawCap - static_cast<int32_t>(sizeof(AAPMidiBufferHeader)));
        const int32_t totalWords = payloadBytes / 4;
        const auto* words = reinterpret_cast<const uint32_t*>(
            static_cast<const uint8_t*>(rawMidi) + sizeof(AAPMidiBufferHeader));

        int32_t idx = 0;
        while (idx < totalWords) {
            MidiEvent ev;
            if (MidiEvent::fromUmp(words, totalWords, idx, 0, ev)) {
                inst->midiScratch.push(ev);
            }
        }
    }

    StereoBufferView view{outL, outR, frameCount};
    view.clear();

    ProcessContext ctx;
    ctx.sampleRate = inst->sampleRate;
    ctx.numFrames = frameCount;
    ctx.midiIn = &inst->midiScratch;

    inst->synth.process(view, ctx);
}

void* wt_get_extension(AndroidAudioPlugin*, const char* uri) {
    if (!uri) return nullptr;
    if (std::strcmp(uri, AAP_PARAMETERS_EXTENSION_URI) == 0) return &gParametersExt;
    if (std::strcmp(uri, AAP_STATE_EXTENSION_URI) == 0) return &gStateExt;
    return nullptr;
}

AndroidAudioPlugin* wt_instantiate(AndroidAudioPluginFactory*, const char*, AndroidAudioPluginHost*) {
    auto* plugin = new (std::nothrow) AndroidAudioPlugin{};
    auto* inst = new (std::nothrow) IridesWavetableInstance{};
    if (!plugin || !inst) {
        delete plugin;
        delete inst;
        return nullptr;
    }
    plugin->plugin_specific = inst;
    plugin->prepare = wt_prepare;
    plugin->activate = wt_activate;
    plugin->process = wt_process;
    plugin->deactivate = wt_deactivate;
    plugin->get_extension = wt_get_extension;
    plugin->get_plugin_info = nullptr;
    return plugin;
}

void wt_release(AndroidAudioPluginFactory*, AndroidAudioPlugin* plugin) {
    if (!plugin) return;
    delete static_cast<IridesWavetableInstance*>(plugin->plugin_specific);
    delete plugin;
}

static AndroidAudioPluginFactory gFactory = {
    wt_instantiate,
    wt_release,
    nullptr
};

} // namespace

extern "C" AAP_PUBLIC_API AndroidAudioPluginFactory* GetAndroidAudioPluginFactory() {
    return &gFactory;
}
