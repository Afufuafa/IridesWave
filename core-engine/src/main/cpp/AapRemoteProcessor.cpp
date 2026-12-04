#include "AapRemoteProcessor.h"
#include <algorithm>
#include <cstring>

namespace irideswave::android {

namespace {

bool isAapActive(aap::PluginInstance* inst) noexcept {
    return inst && inst->getInstanceState() ==
           aap::PluginInstantiationState::PLUGIN_INSTANTIATION_STATE_ACTIVE;
}

bool isAapInactive(aap::PluginInstance* inst) noexcept {
    return inst && inst->getInstanceState() ==
           aap::PluginInstantiationState::PLUGIN_INSTANTIATION_STATE_INACTIVE;
}

} // namespace

std::shared_ptr<AapRemoteProcessor> AapRemoteProcessor::create(aap::PluginClient* client,
                                                               const std::string& pluginId,
                                                               const std::string& displayName,
                                                               int32_t instanceId,
                                                               int32_t preparedSampleRate,
                                                               NodeKind kind) {
    if (!client || pluginId.empty() || instanceId < 0) return nullptr;
    auto* inst = client->getInstance(pluginId.c_str(), instanceId);
    if (!inst) return nullptr;
    return std::make_shared<AapRemoteProcessor>(inst, pluginId, displayName, preparedSampleRate, kind);
}

AapRemoteProcessor::AapRemoteProcessor(aap::PluginInstance* instance,
                                       std::string pluginId,
                                       std::string displayName,
                                       int32_t preparedSampleRate,
                                       NodeKind kind)
    : instance_(instance),
      pluginId_(std::move(pluginId)),
      displayName_(std::move(displayName)),
      preparedSampleRate_(preparedSampleRate),
      kind_(kind) {
    if (!instance_) return;

    midiInPort_ = instance_->getMainEventPortIndex(AAP_PORT_DIRECTION_INPUT);

    if (auto* inBus = instance_->getBus(AAP_BUS_KIND_AUDIO, AAP_PORT_DIRECTION_INPUT, 0)) {
        inCount_ = std::min(inBus->getChannelCount(), 2);
        for (int32_t ch = 0; ch < inCount_; ++ch) {
            inPorts_[ch] = inBus->getPortIndex(ch);
        }
    }

    if (auto* outBus = instance_->getBus(AAP_BUS_KIND_AUDIO, AAP_PORT_DIRECTION_OUTPUT, 0)) {
        outCount_ = std::min(outBus->getChannelCount(), 2);
        for (int32_t ch = 0; ch < outCount_; ++ch) {
            outPorts_[ch] = outBus->getPortIndex(ch);
        }
    }
}

AapRemoteProcessor::~AapRemoteProcessor() {
    release();
}

void AapRemoteProcessor::prepare(double /*sampleRate*/, int32_t /*maxBlockFrames*/) {
    if (isAapInactive(instance_)) {
        instance_->activate();
    }
}

void AapRemoteProcessor::release() {
    if (isAapActive(instance_)) {
        instance_->deactivate();
    }
}

void AapRemoteProcessor::setParameter(int32_t paramId, float normalizedValue) noexcept {
    pendingParams_.push(ParamMsg{paramId, std::clamp(normalizedValue, 0.0f, 1.0f)});
}

void AapRemoteProcessor::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || !isAapActive(instance_) || outCount_ <= 0) return;
    if (static_cast<int32_t>(ctx.sampleRate) != preparedSampleRate_) return;

    auto* buffer = instance_->getAudioPluginBuffer();
    if (!buffer || buffer->num_frames(buffer) < audio.numFrames) return;

    const int32_t frames = audio.numFrames;

    // 1. Copy planar stereo input into AAP shared-memory audio input ports (for FX plugins)
    if (inCount_ >= 2 && inPorts_[0] >= 0 && inPorts_[1] >= 0) {
        auto* inL = static_cast<float*>(buffer->get_buffer(buffer, inPorts_[0]));
        auto* inR = static_cast<float*>(buffer->get_buffer(buffer, inPorts_[1]));
        if (inL && inR) {
            std::memcpy(inL, audio.left, static_cast<size_t>(frames) * sizeof(float));
            std::memcpy(inR, audio.right, static_cast<size_t>(frames) * sizeof(float));
        }
    } else if (inCount_ == 1 && inPorts_[0] >= 0) {
        auto* inM = static_cast<float*>(buffer->get_buffer(buffer, inPorts_[0]));
        if (inM) {
            for (int32_t i = 0; i < frames; ++i) {
                inM[i] = 0.5f * (audio.left[i] + audio.right[i]);
            }
        }
    }

    // 2. Serialize block MIDI + queued parameter updates into MIDI 2.0 UMP event port
    if (midiInPort_ >= 0) {
        int32_t words = 0;
        if (ctx.midiIn && ctx.midiIn->count > 0) {
            words += ctx.midiIn->encodeToUmp(umpScratch_, 512, 0);
        }
        ParamMsg pm{};
        while (pendingParams_.pop(pm) && words + 2 <= 512) {
            words += MidiEvent::param(0, pm.paramId, pm.normValue).toUmp64(umpScratch_ + words, 0);
        }

        auto* header = static_cast<AAPMidiBufferHeader*>(buffer->get_buffer(buffer, midiInPort_));
        const int32_t cap = buffer->get_buffer_size(buffer, midiInPort_) -
                            static_cast<int32_t>(sizeof(AAPMidiBufferHeader));
        const int32_t bytes = words * static_cast<int32_t>(sizeof(uint32_t));
        if (header && bytes <= cap) {
            header->time_options = 0;
            header->length = static_cast<uint32_t>(bytes);
            if (bytes > 0) {
                std::memcpy(header + 1, umpScratch_, static_cast<size_t>(bytes));
            }
        }
    }

    // 3. Execute sandboxed cross-process AAP process()
    instance_->process(frames, kProcessTimeoutNs);

    // 4. Read stereo audio back (if plugin died during IPC, safely leave audio untouched/silent)
    if (!isAapActive(instance_)) {
        if (kind_ == NodeKind::Instrument) audio.clear();
        return;
    }

    const auto* outL = static_cast<const float*>(buffer->get_buffer(buffer, outPorts_[0]));
    const auto* outR = (outCount_ >= 2)
        ? static_cast<const float*>(buffer->get_buffer(buffer, outPorts_[1]))
        : outL;

    if (outL && outR) {
        std::memcpy(audio.left, outL, static_cast<size_t>(frames) * sizeof(float));
        std::memcpy(audio.right, outR, static_cast<size_t>(frames) * sizeof(float));
    }
}

} // namespace irideswave::android
