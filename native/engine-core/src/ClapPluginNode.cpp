#include "irideswave/clap/ClapPluginNode.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <mutex>

#if defined(_WIN32)
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <dlfcn.h>
#endif

namespace irideswave {

// ============================================================================
// Ref-counted CLAP shared library cache (ensures entry->init / deinit runs once per .clap file!)
// ============================================================================
struct ClapPluginNode::ModuleHandle {
    std::string path;
#if defined(_WIN32)
    HMODULE lib{nullptr};
#else
    void* lib{nullptr};
#endif
    const clap_plugin_entry_t* entry{nullptr};
    const clap_plugin_factory_t* factory{nullptr};
    bool entryInited{false};

    ~ModuleHandle() {
        if (entryInited && entry && entry->deinit) {
            entry->deinit();
        }
#if defined(_WIN32)
        if (lib) FreeLibrary(lib);
#else
        if (lib) dlclose(lib);
#endif
    }
};

namespace {

std::mutex gClapModuleMutex;
std::unordered_map<std::string, std::weak_ptr<ClapPluginNode::ModuleHandle>> gClapModules;

#if defined(_WIN32)
std::wstring utf8ToWide(const std::string& utf8) {
    if (utf8.empty()) return {};
    const int n = MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), nullptr, 0);
    if (n <= 0) return std::wstring(utf8.begin(), utf8.end());
    std::wstring out(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), out.data(), n);
    return out;
}
#endif

std::shared_ptr<ClapPluginNode::ModuleHandle> acquireClapModule(
    const std::string& filePath,
    std::string* outError
) {
    std::lock_guard<std::mutex> lock(gClapModuleMutex);
    auto it = gClapModules.find(filePath);
    if (it != gClapModules.end()) {
        if (auto existing = it->second.lock()) {
            return existing;
        }
    }

    auto mod = std::make_shared<ClapPluginNode::ModuleHandle>();
    mod->path = filePath;

#if defined(_WIN32)
    const std::wstring wpath = utf8ToWide(filePath);
    mod->lib = LoadLibraryExW(wpath.c_str(), nullptr, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!mod->lib) {
        mod->lib = LoadLibraryW(wpath.c_str());
    }
    if (!mod->lib) {
        if (outError) *outError = "LoadLibraryW failed (err=" + std::to_string(GetLastError()) + ")";
        return nullptr;
    }
    auto* entry = reinterpret_cast<const clap_plugin_entry_t*>(GetProcAddress(mod->lib, "clap_entry"));
#else
    mod->lib = dlopen(filePath.c_str(), RTLD_LOCAL | RTLD_NOW);
    if (!mod->lib) {
        const char* err = dlerror();
        if (outError) *outError = err ? std::string(err) : "dlopen failed";
        return nullptr;
    }
    auto* entry = reinterpret_cast<const clap_plugin_entry_t*>(dlsym(mod->lib, "clap_entry"));
#endif

    if (!entry) {
        if (outError) *outError = "Missing exported symbol 'clap_entry'";
        return nullptr;
    }
    if (!clap_version_is_compatible(entry->clap_version)) {
        if (outError) *outError = "Incompatible CLAP ABI version";
        return nullptr;
    }
    if (entry->init) {
        if (!entry->init(filePath.c_str())) {
            if (outError) *outError = "clap_entry->init() returned false";
            return nullptr;
        }
        mod->entryInited = true;
    }
    mod->entry = entry;
    mod->factory = reinterpret_cast<const clap_plugin_factory_t*>(
        entry->get_factory ? entry->get_factory(CLAP_PLUGIN_FACTORY_ID) : nullptr);
    if (!mod->factory) {
        if (outError) *outError = "Plugin does not expose clap.plugin-factory";
        return nullptr;
    }

    gClapModules[filePath] = mod;
    return mod;
}

bool descriptorIsInstrument(const clap_plugin_descriptor_t* desc) {
    if (!desc || !desc->features) return false;
    bool hasInst = false;
    bool hasFx = false;
    for (size_t i = 0; desc->features[i] != nullptr && i < 32; ++i) {
        const char* f = desc->features[i];
        if (std::strcmp(f, CLAP_PLUGIN_FEATURE_INSTRUMENT) == 0 ||
            std::strcmp(f, CLAP_PLUGIN_FEATURE_SYNTHESIZER) == 0 ||
            std::strcmp(f, "sampler") == 0 ||
            std::strcmp(f, "drum-machine") == 0) {
            hasInst = true;
        } else if (std::strcmp(f, CLAP_PLUGIN_FEATURE_AUDIO_EFFECT) == 0) {
            hasFx = true;
        }
    }
    if (hasInst) return true;
    if (hasFx) return false;
    return false;
}

// Host callbacks
const void* CLAP_ABI hostGetExtension(const clap_host_t* host, const char* extensionId) {
    if (!host || !extensionId) return nullptr;
    auto* self = reinterpret_cast<ClapPluginNode*>(host->host_data);
    (void)self;
    // Keep minimal clean host extensions; plugins handle null extensions gracefully.
    return nullptr;
}

void CLAP_ABI hostRequestRestart(const clap_host_t*) {}
void CLAP_ABI hostRequestProcess(const clap_host_t*) {}
void CLAP_ABI hostRequestCallback(const clap_host_t*) {}

struct RtInputEventListCtx {
    const clap_event_header_t* const* ptrs{nullptr};
    uint32_t count{0};
};

uint32_t CLAP_ABI rtEventsSize(const clap_input_events_t* list) {
    auto* c = reinterpret_cast<const RtInputEventListCtx*>(list->ctx);
    return c ? c->count : 0;
}

const clap_event_header_t* CLAP_ABI rtEventsGet(const clap_input_events_t* list, uint32_t index) {
    auto* c = reinterpret_cast<const RtInputEventListCtx*>(list->ctx);
    if (!c || index >= c->count) return nullptr;
    return c->ptrs[index];
}

bool CLAP_ABI rtOutEventsPush(const clap_output_events_t*, const clap_event_header_t*) {
    return true;
}

} // namespace

// ============================================================================
// ClapScanner
// ============================================================================
std::vector<ClapPluginInfo> ClapScanner::scanFile(const std::string& filePath, std::string* outError) {
    std::vector<ClapPluginInfo> out;
    auto mod = acquireClapModule(filePath, outError);
    if (!mod || !mod->factory || !mod->factory->get_plugin_count || !mod->factory->get_plugin_descriptor) {
        return out;
    }

    const uint32_t count = mod->factory->get_plugin_count(mod->factory);
    for (uint32_t i = 0; i < count; ++i) {
        const clap_plugin_descriptor_t* d = mod->factory->get_plugin_descriptor(mod->factory, i);
        if (!d || !d->id || !d->name) continue;
        ClapPluginInfo info;
        info.filePath = filePath;
        info.pluginId = d->id;
        info.name = d->name;
        info.vendor = d->vendor ? d->vendor : "";
        info.version = d->version ? d->version : "";
        info.description = d->description ? d->description : "";
        info.isInstrument = descriptorIsInstrument(d);
        info.hasGui = true;
        out.push_back(std::move(info));
    }
    return out;
}

// ============================================================================
// ClapPluginNode
// ============================================================================
ClapPluginNode::ClapPluginNode() {
    host_.clap_version = CLAP_VERSION_INIT;
    host_.host_data = this;
    host_.name = "IridesWave DAW";
    host_.vendor = "IridesWave";
    host_.url = "https://irideswave.app";
    host_.version = "0.2.8";
    host_.get_extension = &hostGetExtension;
    host_.request_restart = &hostRequestRestart;
    host_.request_process = &hostRequestProcess;
    host_.request_callback = &hostRequestCallback;
}

ClapPluginNode::~ClapPluginNode() {
    release();
}

bool ClapPluginNode::load(const std::string& filePath, const std::string& pluginId, std::string* outError) {
    release();

    auto mod = acquireClapModule(filePath, outError);
    if (!mod || !mod->factory || !mod->factory->create_plugin) {
        return false;
    }

    std::string targetId = pluginId;
    if (targetId.empty() && mod->factory->get_plugin_count && mod->factory->get_plugin_descriptor) {
        if (mod->factory->get_plugin_count(mod->factory) > 0) {
            const auto* first = mod->factory->get_plugin_descriptor(mod->factory, 0);
            if (first && first->id) targetId = first->id;
        }
    }
    if (targetId.empty()) {
        if (outError) *outError = "No CLAP plugin id found in library";
        return false;
    }

    const clap_plugin_t* plug = mod->factory->create_plugin(mod->factory, &host_, targetId.c_str());
    if (!plug) {
        if (outError) *outError = "create_plugin returned null for id: " + targetId;
        return false;
    }
    if (plug->init && !plug->init(plug)) {
        if (plug->destroy) plug->destroy(plug);
        if (outError) *outError = "plugin->init() failed for id: " + targetId;
        return false;
    }

    module_ = std::move(mod);
    plugin_ = plug;
    filePath_ = filePath;
    pluginId_ = (plug->desc && plug->desc->id) ? plug->desc->id : targetId;
    name_ = (plug->desc && plug->desc->name) ? plug->desc->name : targetId;
    kind_ = descriptorIsInstrument(plug->desc) ? NodeKind::Instrument : NodeKind::AudioEffect;

    if (plug->get_extension) {
        paramsExt_ = reinterpret_cast<const clap_plugin_params_t*>(plug->get_extension(plug, CLAP_EXT_PARAMS));
        guiExt_ = reinterpret_cast<const clap_plugin_gui_t*>(plug->get_extension(plug, CLAP_EXT_GUI));
        stateExt_ = reinterpret_cast<const clap_plugin_state_t*>(plug->get_extension(plug, CLAP_EXT_STATE));
        latencyExt_ = reinterpret_cast<const clap_plugin_latency_t*>(plug->get_extension(plug, CLAP_EXT_LATENCY));

        // Refine Instrument vs AudioEffect using note-ports & audio-ports when descriptor features are ambiguous
        const auto* audioPorts = reinterpret_cast<const clap_plugin_audio_ports_t*>(
            plug->get_extension(plug, CLAP_EXT_AUDIO_PORTS));
        const auto* notePorts = reinterpret_cast<const clap_plugin_note_ports_t*>(
            plug->get_extension(plug, CLAP_EXT_NOTE_PORTS));
        if (audioPorts && audioPorts->count) {
            const uint32_t inPorts = audioPorts->count(plug, true);
            const uint32_t noteIn = (notePorts && notePorts->count) ? notePorts->count(plug, true) : 0;
            if (inPorts == 0 && noteIn > 0) {
                kind_ = NodeKind::Instrument;
            }
        }
    }

#if defined(_WIN32)
    hasGui_ = (guiExt_ && guiExt_->is_api_supported &&
               guiExt_->is_api_supported(plug, CLAP_WINDOW_API_WIN32, false));
#else
    hasGui_ = false;
#endif

    // Enumerate CLAP parameters (skip hidden/readonly, keep up to kMaxCachedParams)
    params_.clear();
    paramIdToIndex_.clear();
    if (paramsExt_ && paramsExt_->count && paramsExt_->get_info) {
        const uint32_t total = paramsExt_->count(plug);
        for (uint32_t i = 0; i < total && params_.size() < kMaxCachedParams; ++i) {
            clap_param_info_t info{};
            if (!paramsExt_->get_info(plug, i, &info)) continue;
            if ((info.flags & CLAP_PARAM_IS_HIDDEN) != 0 || (info.flags & CLAP_PARAM_IS_READONLY) != 0) {
                continue;
            }
            double curVal = info.default_value;
            if (paramsExt_->get_value) {
                paramsExt_->get_value(plug, info.id, &curVal);
            }
            auto slot = std::make_unique<ParamSlot>();
            const int32_t hostParamId = static_cast<int32_t>(params_.size());
            slot->clapParamId = info.id;
            slot->cookie = info.cookie;
            slot->desc.id = hostParamId;
            slot->desc.name = info.name[0] ? std::string(info.name) : ("Param " + std::to_string(i));
            slot->desc.group = info.module[0] ? std::string(info.module) : "CLAP";
            slot->desc.minValue = static_cast<float>(info.min_value);
            slot->desc.maxValue = static_cast<float>(info.max_value > info.min_value ? info.max_value : info.min_value + 1.0);
            slot->desc.defaultValue = static_cast<float>(std::clamp(info.default_value, info.min_value, static_cast<double>(slot->desc.maxValue)));
            slot->value.store(static_cast<float>(std::clamp(curVal, static_cast<double>(slot->desc.minValue), static_cast<double>(slot->desc.maxValue))),
                              std::memory_order_relaxed);
            paramIdToIndex_[hostParamId] = params_.size();
            params_.push_back(std::move(slot));
        }
    }

    return true;
}

void ClapPluginNode::deactivateIfNeeded() {
    if (!plugin_) return;
    if (processingStarted_ && plugin_->stop_processing) {
        plugin_->stop_processing(plugin_);
    }
    processingStarted_ = false;
    if (activated_ && plugin_->deactivate) {
        plugin_->deactivate(plugin_);
    }
    activated_ = false;
}

void ClapPluginNode::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 32, kMaxBlockFrames);
    if (!plugin_) return;

    deactivateIfNeeded();
    if (plugin_->activate) {
        activated_ = plugin_->activate(plugin_, sampleRate_, 1, static_cast<uint32_t>(maxBlockFrames_));
    }
    if (activated_ && plugin_->start_processing) {
        processingStarted_ = plugin_->start_processing(plugin_);
    }
    if (latencyExt_ && latencyExt_->get) {
        latencySamples_ = static_cast<int32_t>(latencyExt_->get(plugin_));
    }
    steadyTime_ = 0;
}

void ClapPluginNode::reset() noexcept {
    if (plugin_ && activated_ && plugin_->reset) {
        plugin_->reset(plugin_);
    }
}

void ClapPluginNode::release() {
    deactivateIfNeeded();
    if (plugin_) {
        if (plugin_->destroy) {
            plugin_->destroy(plugin_);
        }
        plugin_ = nullptr;
    }
    paramsExt_ = nullptr;
    guiExt_ = nullptr;
    stateExt_ = nullptr;
    latencyExt_ = nullptr;
    params_.clear();
    paramIdToIndex_.clear();
    module_.reset();
}

ParameterDescriptor ClapPluginNode::getParameterDescriptor(int32_t index) const {
    if (index < 0 || static_cast<size_t>(index) >= params_.size()) return {};
    return params_[static_cast<size_t>(index)]->desc;
}

void ClapPluginNode::setParameter(int32_t paramId, float value) noexcept {
    if (paramId < 0 || static_cast<size_t>(paramId) >= params_.size()) return;
    auto& slot = *params_[static_cast<size_t>(paramId)];
    const float clamped = std::clamp(value, slot.desc.minValue, slot.desc.maxValue);
    slot.value.store(clamped, std::memory_order_relaxed);
    pendingParamQueue_.push(PendingParamEvent{paramId, clamped});
}

float ClapPluginNode::getParameter(int32_t paramId) const noexcept {
    if (paramId < 0 || static_cast<size_t>(paramId) >= params_.size()) return 0.0f;
    return params_[static_cast<size_t>(paramId)]->value.load(std::memory_order_relaxed);
}

void ClapPluginNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (!plugin_ || !activated_ || bypassed_ || ctx.numFrames <= 0) return;

    const int32_t n = std::min(ctx.numFrames, kMaxBlockFrames);
    rtEventCount_ = 0;

    // 1. Drain pending RT parameter updates into CLAP_EVENT_PARAM_VALUE
    PendingParamEvent pe{};
    while (rtEventCount_ < kMaxBlockEvents && pendingParamQueue_.pop(pe)) {
        if (pe.index < 0 || static_cast<size_t>(pe.index) >= params_.size()) continue;
        const auto& slot = *params_[static_cast<size_t>(pe.index)];
        auto& ev = rtEventStorage_[rtEventCount_].param;
        std::memset(&ev, 0, sizeof(ev));
        ev.header.size = sizeof(clap_event_param_value_t);
        ev.header.time = 0;
        ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
        ev.header.type = CLAP_EVENT_PARAM_VALUE;
        ev.header.flags = 0;
        ev.param_id = slot.clapParamId;
        ev.cookie = slot.cookie;
        ev.note_id = -1;
        ev.port_index = -1;
        ev.channel = -1;
        ev.key = -1;
        ev.value = static_cast<double>(pe.value);
        rtEventPtrs_[rtEventCount_] = &rtEventStorage_[rtEventCount_].header;
        ++rtEventCount_;
    }

    // 2. Convert incoming DAW MidiEvents -> CLAP events
    if (ctx.midiIn) {
        const int32_t cnt = ctx.midiIn->count;
        for (int32_t i = 0; i < cnt && rtEventCount_ < kMaxBlockEvents; ++i) {
            const MidiEvent& me = ctx.midiIn->events[i];
            const uint32_t sampleTime = static_cast<uint32_t>(std::clamp(me.sampleOffset, 0, n - 1));
            if (me.kind == UmpMessageKind::NoteOn || me.kind == UmpMessageKind::NoteOff) {
                auto& ev = rtEventStorage_[rtEventCount_].note;
                std::memset(&ev, 0, sizeof(ev));
                ev.header.size = sizeof(clap_event_note_t);
                ev.header.time = sampleTime;
                ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
                ev.header.type = (me.kind == UmpMessageKind::NoteOn && me.value > 0.0f)
                    ? CLAP_EVENT_NOTE_ON : CLAP_EVENT_NOTE_OFF;
                ev.header.flags = 0;
                ev.note_id = -1;
                ev.port_index = 0;
                ev.channel = static_cast<int16_t>(me.channel & 0x0F);
                ev.key = static_cast<int16_t>(me.noteOrCc & 0x7F);
                ev.velocity = static_cast<double>(std::clamp(me.value, 0.0f, 1.0f));
                rtEventPtrs_[rtEventCount_] = &rtEventStorage_[rtEventCount_].header;
                ++rtEventCount_;
            } else if (me.kind == UmpMessageKind::ControlChange ||
                       me.kind == UmpMessageKind::PitchBend ||
                       me.kind == UmpMessageKind::PolyAftertouch ||
                       me.kind == UmpMessageKind::ChannelPressure) {
                auto& ev = rtEventStorage_[rtEventCount_].midi;
                std::memset(&ev, 0, sizeof(ev));
                ev.header.size = sizeof(clap_event_midi_t);
                ev.header.time = sampleTime;
                ev.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
                ev.header.type = CLAP_EVENT_MIDI;
                ev.port_index = 0;
                if (me.kind == UmpMessageKind::ControlChange) {
                    ev.data[0] = static_cast<uint8_t>(0xB0u | (me.channel & 0x0Fu));
                    ev.data[1] = static_cast<uint8_t>(me.noteOrCc & 0x7Fu);
                    ev.data[2] = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                } else if (me.kind == UmpMessageKind::PolyAftertouch) {
                    ev.data[0] = static_cast<uint8_t>(0xA0u | (me.channel & 0x0Fu));
                    ev.data[1] = static_cast<uint8_t>(me.noteOrCc & 0x7Fu);
                    ev.data[2] = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                } else if (me.kind == UmpMessageKind::ChannelPressure) {
                    ev.data[0] = static_cast<uint8_t>(0xD0u | (me.channel & 0x0Fu));
                    ev.data[1] = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                    ev.data[2] = 0;
                } else {
                    const int pb14 = std::clamp(static_cast<int>((me.value + 1.0f) * 8192.0f), 0, 16383);
                    ev.data[0] = static_cast<uint8_t>(0xE0u | (me.channel & 0x0Fu));
                    ev.data[1] = static_cast<uint8_t>(pb14 & 0x7F);
                    ev.data[2] = static_cast<uint8_t>((pb14 >> 7) & 0x7F);
                }
                rtEventPtrs_[rtEventCount_] = &rtEventStorage_[rtEventCount_].header;
                ++rtEventCount_;
            }
        }
    }

    // 3. Prepare non-overlapping stereo planar input/output buffers
    if (kind_ == NodeKind::AudioEffect) {
        std::memcpy(inL_.data(), audio.left, static_cast<size_t>(n) * sizeof(float));
        std::memcpy(inR_.data(), audio.right, static_cast<size_t>(n) * sizeof(float));
    } else {
        std::memset(inL_.data(), 0, static_cast<size_t>(n) * sizeof(float));
        std::memset(inR_.data(), 0, static_cast<size_t>(n) * sizeof(float));
    }
    std::memset(outL_.data(), 0, static_cast<size_t>(n) * sizeof(float));
    std::memset(outR_.data(), 0, static_cast<size_t>(n) * sizeof(float));

    float* inCh[2] = {inL_.data(), inR_.data()};
    float* outCh[2] = {outL_.data(), outR_.data()};

    clap_audio_buffer_t inBuf{};
    inBuf.data32 = inCh;
    inBuf.channel_count = 2;

    clap_audio_buffer_t outBuf{};
    outBuf.data32 = outCh;
    outBuf.channel_count = 2;

    clap_event_transport_t transport{};
    transport.header.size = sizeof(clap_event_transport_t);
    transport.header.space_id = CLAP_CORE_EVENT_SPACE_ID;
    transport.header.type = CLAP_EVENT_TRANSPORT;
    transport.flags = CLAP_TRANSPORT_HAS_TEMPO | CLAP_TRANSPORT_HAS_BEATS_TIMELINE | CLAP_TRANSPORT_HAS_TIME_SIGNATURE |
                      (ctx.transportPlaying ? CLAP_TRANSPORT_IS_PLAYING : 0u);
    transport.tempo = ctx.bpm;
    transport.song_pos_beats = static_cast<clap_beattime>(ctx.beatPosition * static_cast<double>(CLAP_BEATTIME_FACTOR));
    transport.bar_number = static_cast<int32_t>(ctx.beatPosition / 4.0);
    transport.bar_start = static_cast<clap_beattime>(transport.bar_number * 4.0 * static_cast<double>(CLAP_BEATTIME_FACTOR));
    transport.tsig_num = 4;
    transport.tsig_denom = 4;

    RtInputEventListCtx inEvtCtx{rtEventPtrs_.data(), rtEventCount_};
    clap_input_events_t inEvents{&inEvtCtx, &rtEventsSize, &rtEventsGet};
    clap_output_events_t outEvents{nullptr, &rtOutEventsPush};

    clap_process_t proc{};
    proc.steady_time = steadyTime_;
    proc.frames_count = static_cast<uint32_t>(n);
    proc.transport = &transport;
    proc.audio_inputs = (kind_ == NodeKind::AudioEffect) ? &inBuf : nullptr;
    proc.audio_inputs_count = (kind_ == NodeKind::AudioEffect) ? 1u : 0u;
    proc.audio_outputs = &outBuf;
    proc.audio_outputs_count = 1u;
    proc.in_events = &inEvents;
    proc.out_events = &outEvents;

    if (plugin_->process) {
        plugin_->process(plugin_, &proc);
    }
    steadyTime_ += n;

    // 4. Write back sanitized stereo audio
    for (int32_t i = 0; i < n; ++i) {
        float l = outL_[static_cast<size_t>(i)];
        float r = outR_[static_cast<size_t>(i)];
        if (!std::isfinite(l)) l = 0.0f;
        if (!std::isfinite(r)) r = 0.0f;
        audio.left[i] = std::clamp(l, -4.0f, 4.0f);
        audio.right[i] = std::clamp(r, -4.0f, 4.0f);
    }
}

std::vector<uint8_t> ClapPluginNode::saveState() const {
    if (!plugin_ || !stateExt_ || !stateExt_->save) return {};
    struct VecWriter {
        std::vector<uint8_t> data;
    } writer;
    clap_ostream_t os{};
    os.ctx = &writer;
    os.write = [](const clap_ostream_t* s, const void* buf, uint64_t sz) -> int64_t {
        auto* w = reinterpret_cast<VecWriter*>(s->ctx);
        const auto* bytes = reinterpret_cast<const uint8_t*>(buf);
        w->data.insert(w->data.end(), bytes, bytes + sz);
        return static_cast<int64_t>(sz);
    };
    if (!stateExt_->save(plugin_, &os)) return {};
    return writer.data;
}

bool ClapPluginNode::loadState(const uint8_t* data, size_t size) {
    if (!plugin_ || !stateExt_ || !stateExt_->load || !data || size == 0) return false;
    struct VecReader {
        const uint8_t* ptr;
        size_t len;
        size_t pos;
    } reader{data, size, 0};
    clap_istream_t is{};
    is.ctx = &reader;
    is.read = [](const clap_istream_t* s, void* buf, uint64_t sz) -> int64_t {
        auto* r = reinterpret_cast<VecReader*>(s->ctx);
        if (r->pos >= r->len) return 0;
        const size_t avail = std::min<size_t>(static_cast<size_t>(sz), r->len - r->pos);
        std::memcpy(buf, r->ptr + r->pos, avail);
        r->pos += avail;
        return static_cast<int64_t>(avail);
    };
    return stateExt_->load(plugin_, &is);
}

} // namespace irideswave
