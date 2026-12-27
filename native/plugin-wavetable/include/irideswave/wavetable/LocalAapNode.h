#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <cstring>
#include <string>
#include <vector>
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/AudioNode.h"
#include "irideswave/wavetable/AapPluginAbi.h"

namespace irideswave {

/**
 * In-process AAP v0.12.2 C-ABI Host Adapter.
 *
 * Wraps ANY plugin implementing `GetAndroidAudioPluginFactory()` (such as our
 * IridesWavetable AAP plugin) as a standard `irideswave::AudioNode`, exercising the exact
 * same `aap_buffer_t` + MIDI 2.0 UMP + Parameters + State protocol used across
 * Android Binder/SharedMemory — with zero IPC latency!
 */
class LocalAapNode final : public AudioNode {
public:
    LocalAapNode(AndroidAudioPluginFactory* factory,
                 std::string pluginId,
                 std::string displayName,
                 NodeKind kind = NodeKind::Instrument)
        : factory_(factory),
          pluginId_(std::move(pluginId)),
          displayName_(std::move(displayName)),
          kind_(kind) {
        for (auto& p : cachedParams_) {
            p.store(0.0f, std::memory_order_relaxed);
        }

        host_.context = this;
        host_.get_extension = [](AndroidAudioPluginHost*, const char*) -> void* { return nullptr; };
        host_.request_process = [](AndroidAudioPluginHost*) {};

        if (factory_ && factory_->instantiate) {
            plugin_ = factory_->instantiate(factory_, pluginId_.c_str(), &host_);
        }
        setupBufferCallbacks();
        initParamCacheFromDefaults();
    }

    ~LocalAapNode() override {
        release();
    }

    bool isValid() const noexcept { return plugin_ != nullptr; }

    const char* getName() const noexcept override { return displayName_.c_str(); }
    const char* getPluginId() const noexcept override { return pluginId_.c_str(); }
    NodeKind getKind() const noexcept override { return kind_; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override {
        if (!plugin_) return;
        maxFrames_ = std::clamp(maxBlockFrames, 32, kMaxBlockFrames);
        if (active_ && plugin_->deactivate) {
            plugin_->deactivate(plugin_);
            active_ = false;
        }
        if (plugin_->prepare) {
            plugin_->prepare(plugin_, static_cast<int>(sampleRate), &aapBuffer_);
        }
        if (plugin_->activate) {
            plugin_->activate(plugin_);
            active_ = true;
        }
    }

    void release() override {
        if (plugin_) {
            if (active_ && plugin_->deactivate) {
                plugin_->deactivate(plugin_);
                active_ = false;
            }
            if (factory_ && factory_->release) {
                factory_->release(factory_, plugin_);
            }
            plugin_ = nullptr;
        }
    }

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override {
        if (!plugin_ || !active_ || bypassed_) return;
        const int32_t n = std::min(audio.numFrames, maxFrames_);
        currentFrames_ = n;

        // Copy audio input for effects; clear output for instruments
        if (kind_ == NodeKind::AudioEffect) {
            std::memcpy(portInL_, audio.left, static_cast<size_t>(n) * sizeof(float));
            std::memcpy(portInR_, audio.right, static_cast<size_t>(n) * sizeof(float));
        } else {
            std::memset(portOutL_, 0, static_cast<size_t>(n) * sizeof(float));
            std::memset(portOutR_, 0, static_cast<size_t>(n) * sizeof(float));
        }

        // Encode block MIDI events + pending parameter updates into MIDI 2.0 UMP buffer
        auto* header = reinterpret_cast<AAPMidiBufferHeader*>(midiInRaw_);
        header->time_options = 0;
        uint32_t* umpOut = reinterpret_cast<uint32_t*>(midiInRaw_ + sizeof(AAPMidiBufferHeader));
        constexpr int32_t kMaxWords = (kMidiBufBytes - static_cast<int32_t>(sizeof(AAPMidiBufferHeader))) / 4;

        int32_t wordsWritten = 0;
        if (ctx.midiIn) {
            wordsWritten += ctx.midiIn->encodeToUmp(umpOut, kMaxWords, 0);
        }
        // Flush any queued parameter changes encoded as MIDI 2.0 Assignable Controllers
        PendingParamChange pc;
        while (pendingParams_.pop(pc) && wordsWritten + 2 <= kMaxWords) {
            wordsWritten += MidiEvent::param(0, pc.paramId, pc.normValue).toUmp64(umpOut + wordsWritten, 0);
        }
        header->length = static_cast<uint32_t>(wordsWritten * 4);

        // Execute AAP plugin process()
        if (plugin_->process) {
            plugin_->process(plugin_, &aapBuffer_, n, 0);
        }

        // Copy stereo output back into track buffer
        std::memcpy(audio.left, portOutL_, static_cast<size_t>(n) * sizeof(float));
        std::memcpy(audio.right, portOutR_, static_cast<size_t>(n) * sizeof(float));
    }

    int32_t getParameterCount() const noexcept override {
        auto* ext = getParametersExt();
        return (ext && ext->get_parameter_count) ? ext->get_parameter_count(ext, plugin_) : 0;
    }

    ParameterDescriptor getParameterDescriptor(int32_t index) const override {
        auto* ext = getParametersExt();
        if (!ext || !ext->get_parameter) return {};
        const aap_parameter_info_t info = ext->get_parameter(ext, plugin_, index);
        return ParameterDescriptor{
            static_cast<int32_t>(info.stable_id),
            std::string(info.display_name),
            std::string(info.path),
            static_cast<float>(info.min_value),
            static_cast<float>(info.max_value),
            static_cast<float>(info.default_value),
            ""
        };
    }

    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override {
        // Normalize plain value using parameter metadata bounds for MIDI 2.0 UMP transport
        float clampedPlain = value;
        float norm = std::clamp(value, 0.0f, 1.0f);
        auto* ext = getParametersExt();
        if (ext && ext->get_parameter_count && ext->get_parameter) {
            const int32_t count = ext->get_parameter_count(ext, plugin_);
            for (int32_t i = 0; i < count; ++i) {
                const auto info = ext->get_parameter(ext, plugin_, i);
                if (info.stable_id == paramId) {
                    clampedPlain = static_cast<float>(std::clamp(
                        static_cast<double>(value), info.min_value, info.max_value));
                    const double span = info.max_value - info.min_value;
                    if (span > 1e-9) {
                        norm = static_cast<float>(std::clamp((clampedPlain - info.min_value) / span, 0.0, 1.0));
                    }
                    break;
                }
            }
        }
        if (paramId >= 0 && paramId < kMaxCachedParams) {
            cachedParams_[static_cast<size_t>(paramId)].store(clampedPlain, std::memory_order_relaxed);
        }
        pendingParams_.push(PendingParamChange{paramId, norm});
    }

    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override {
        if (paramId < 0 || paramId >= kMaxCachedParams) return 0.0f;
        return cachedParams_[static_cast<size_t>(paramId)].load(std::memory_order_relaxed);
    }

    std::vector<uint8_t> saveState() const override {
        auto* ext = getStateExt();
        if (!ext || !ext->get_state_size || !ext->get_state) return {};
        const size_t sz = ext->get_state_size(ext, plugin_);
        if (sz == 0) return {};
        std::vector<uint8_t> bytes(sz);
        aap_state_t st{bytes.data(), bytes.size()};
        ext->get_state(ext, plugin_, &st);
        return bytes;
    }

    bool loadState(const uint8_t* data, size_t size) override {
        auto* ext = getStateExt();
        if (!ext || !ext->set_state || !data || size == 0) return false;
        aap_state_t st{const_cast<uint8_t*>(data), size};
        ext->set_state(ext, plugin_, &st);
        return true;
    }

private:
    struct PendingParamChange {
        int32_t paramId{0};
        float normValue{0.0f};
    };

    void initParamCacheFromDefaults() noexcept {
        auto* ext = getParametersExt();
        if (!ext || !ext->get_parameter_count || !ext->get_parameter) return;
        const int32_t count = ext->get_parameter_count(ext, plugin_);
        for (int32_t i = 0; i < count; ++i) {
            const auto info = ext->get_parameter(ext, plugin_, i);
            if (info.stable_id >= 0 && info.stable_id < kMaxCachedParams) {
                cachedParams_[static_cast<size_t>(info.stable_id)].store(
                    static_cast<float>(info.default_value), std::memory_order_relaxed);
            }
        }
    }

    aap_parameters_extension_t* getParametersExt() const noexcept {
        if (!plugin_ || !plugin_->get_extension) return nullptr;
        return static_cast<aap_parameters_extension_t*>(
            plugin_->get_extension(plugin_, AAP_PARAMETERS_EXTENSION_URI));
    }

    aap_state_extension_t* getStateExt() const noexcept {
        if (!plugin_ || !plugin_->get_extension) return nullptr;
        return static_cast<aap_state_extension_t*>(
            plugin_->get_extension(plugin_, AAP_STATE_EXTENSION_URI));
    }

    void setupBufferCallbacks() {
        audioOutPtrs_[0] = portOutL_;
        audioOutPtrs_[1] = portOutR_;
        audioInPtrs_[0]  = portInL_;
        audioInPtrs_[1]  = portInR_;

        // Standard AAP port layout: 0=OutL, 1=OutR, 2=InL, 3=InR, 4=Midi2In, 5=Midi2Out
        aapBuffer_.impl = this;
        aapBuffer_.num_frames = [](aap_buffer_t* self) -> int32_t {
            return static_cast<LocalAapNode*>(self->impl)->currentFrames_;
        };
        aapBuffer_.num_ports = [](aap_buffer_t*) -> int32_t { return 6; };
        aapBuffer_.get_buffer = [](aap_buffer_t* self, int32_t idx) -> void* {
            auto* n = static_cast<LocalAapNode*>(self->impl);
            switch (idx) {
                case 0: return n->portOutL_;
                case 1: return n->portOutR_;
                case 2: return n->portInL_;
                case 3: return n->portInR_;
                case 4: return n->midiInRaw_;
                case 5: return n->midiOutRaw_;
                default: return nullptr;
            }
        };
        aapBuffer_.get_buffer_size = [](aap_buffer_t* self, int32_t idx) -> int32_t {
            auto* n = static_cast<LocalAapNode*>(self->impl);
            if (idx >= 0 && idx <= 3) return n->maxFrames_ * static_cast<int32_t>(sizeof(float));
            if (idx == 4 || idx == 5) return kMidiBufBytes;
            return 0;
        };
        aapBuffer_.get_bus_count = [](aap_buffer_t*, enum aap_bus_kind, enum aap_port_direction) -> int32_t {
            return 1;
        };
        aapBuffer_.get_audio_channel_count = [](aap_buffer_t*, enum aap_port_direction, int32_t) -> int32_t {
            return 2;
        };
        aapBuffer_.get_audio_channels = [](aap_buffer_t* self, enum aap_port_direction dir, int32_t) -> float** {
            auto* n = static_cast<LocalAapNode*>(self->impl);
            return (dir == AAP_PORT_DIRECTION_OUTPUT) ? n->audioOutPtrs_ : n->audioInPtrs_;
        };
        aapBuffer_.get_event_buffer = [](aap_buffer_t* self, enum aap_port_direction dir, int32_t) -> void* {
            auto* n = static_cast<LocalAapNode*>(self->impl);
            return (dir == AAP_PORT_DIRECTION_INPUT) ? n->midiInRaw_ : n->midiOutRaw_;
        };
        aapBuffer_.get_event_buffer_capacity = [](aap_buffer_t*, enum aap_port_direction, int32_t) -> int32_t {
            return kMidiBufBytes;
        };
    }

    static constexpr int32_t kMidiBufBytes    = 8192;
    static constexpr int32_t kMaxCachedParams = 128;

    AndroidAudioPluginFactory* factory_{nullptr};
    AndroidAudioPluginHost host_{};
    AndroidAudioPlugin* plugin_{nullptr};
    std::string pluginId_;
    std::string displayName_;
    NodeKind kind_{NodeKind::Instrument};
    bool active_{false};

    int32_t maxFrames_{kMaxBlockFrames};
    int32_t currentFrames_{256};
    aap_buffer_t aapBuffer_{};

    float portOutL_[kMaxBlockFrames]{};
    float portOutR_[kMaxBlockFrames]{};
    float portInL_[kMaxBlockFrames]{};
    float portInR_[kMaxBlockFrames]{};
    float* audioOutPtrs_[2]{};
    float* audioInPtrs_[2]{};
    alignas(8) uint8_t midiInRaw_[kMidiBufBytes]{};
    alignas(8) uint8_t midiOutRaw_[kMidiBufBytes]{};

    std::array<std::atomic<float>, kMaxCachedParams> cachedParams_{};
    LockFreeRingBuffer<PendingParamChange, 256> pendingParams_;
};

} // namespace irideswave
