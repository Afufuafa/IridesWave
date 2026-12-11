#include "AapRemoteProcessor.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace irideswave::android {

namespace {

void staticNotifyPresetLoaded(aap_presets_host_extension_t* ext, AndroidAudioPluginHost* /*host*/) {
    if (!ext || !ext->aapxs_context) return;
    auto* st = static_cast<AapRemoteProcessor::PresetHostState*>(ext->aapxs_context);
    st->presetLoadedSeq.fetch_add(1, std::memory_order_release);
}

void staticNotifyPresetsUpdated(aap_presets_host_extension_t* ext, AndroidAudioPluginHost* /*host*/) {
    if (!ext || !ext->aapxs_context) return;
    auto* st = static_cast<AapRemoteProcessor::PresetHostState*>(ext->aapxs_context);
    st->presetsUpdatedSeq.fetch_add(1, std::memory_order_release);
    st->presetLoadedSeq.fetch_add(1, std::memory_order_release);
}

bool isAapActive(aap::PluginInstance* inst) noexcept {
    return inst && inst->getInstanceState() ==
           aap::PluginInstantiationState::PLUGIN_INSTANTIATION_STATE_ACTIVE;
}

bool isAapInactive(aap::PluginInstance* inst) noexcept {
    return inst && inst->getInstanceState() ==
           aap::PluginInstantiationState::PLUGIN_INSTANTIATION_STATE_INACTIVE;
}

uint32_t umpWordCountForMessageType(uint8_t mt) noexcept {
    switch (mt) {
        case 0x0:
        case 0x1:
        case 0x2:
        case 0x6:
        case 0x7:
            return 1u;
        case 0x3:
        case 0x4:
        case 0x8:
        case 0x9:
        case 0xA:
            return 2u;
        case 0xB:
        case 0xC:
            return 3u;
        case 0x5:
        case 0xD:
        case 0xE:
        case 0xF:
            return 4u;
        default:
            return 1u;
    }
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
    for (auto& v : paramValues_) {
        v.store(0.0f, std::memory_order_relaxed);
    }
    auto* inst = instance_.load(std::memory_order_acquire);
    if (!inst) return;

    midiInPort_ = inst->getMainEventPortIndex(AAP_PORT_DIRECTION_INPUT);
    midiOutPort_ = inst->getMainEventPortIndex(AAP_PORT_DIRECTION_OUTPUT);
    midiMappingPolicy_ = inst->getStandardExtensions().getMidiMappingPolicy();

    // Register AAP Presets host extension callback so plugins switching presets inside their GUI notify host
    presetHostState_ = std::make_shared<PresetHostState>();
    presetHostState_->hostExt.aapxs_context = presetHostState_.get();
    presetHostState_->hostExt.notify_preset_loaded = staticNotifyPresetLoaded;
    presetHostState_->hostExt.notify_presets_updated = staticNotifyPresetsUpdated;
    if (auto* remoteInst = dynamic_cast<aap::RemotePluginInstance*>(inst)) {
        auto prevGetHostExt = remoteInst->getHostExtension;
        auto stateRef = presetHostState_;
        remoteInst->getHostExtension = [prevGetHostExt = std::move(prevGetHostExt), stateRef = std::move(stateRef)](
                                           aap::RemotePluginInstance* ri, uint8_t urid, const char* uri) -> void* {
            if (uri && std::strcmp(uri, AAP_PRESETS_EXTENSION_URI) == 0) {
                return &stateRef->hostExt;
            }
            return prevGetHostExt ? prevGetHostExt(ri, urid, uri) : nullptr;
        };
    }

    if (auto* inBus = inst->getBus(AAP_BUS_KIND_AUDIO, AAP_PORT_DIRECTION_INPUT, 0)) {
        inCount_ = std::min(inBus->getChannelCount(), 2);
        for (int32_t ch = 0; ch < inCount_; ++ch) {
            inPorts_[ch] = inBus->getPortIndex(ch);
        }
    }

    if (auto* outBus = inst->getBus(AAP_BUS_KIND_AUDIO, AAP_PORT_DIRECTION_OUTPUT, 0)) {
        outCount_ = std::min(outBus->getChannelCount(), 2);
        for (int32_t ch = 0; ch < outCount_; ++ch) {
            outPorts_[ch] = outBus->getPortIndex(ch);
        }
    }

    // Snapshot exposed AAP v0.12.2 parameters (non-RT control thread during instantiation)
    const int32_t totalParams = std::min(inst->getNumParameters(), kMaxExposedParams);
    paramDescs_.reserve(static_cast<size_t>(std::max(0, totalParams)));
    for (int32_t i = 0; i < totalParams; ++i) {
        if (paramDescs_.size() >= static_cast<size_t>(kMaxExposedParams)) break;
        const auto* pi = inst->getParameter(i);
        if (!pi) continue;
        float minV = static_cast<float>(pi->getMinimumValue());
        float maxV = static_cast<float>(pi->getMaximumValue());
        if (!std::isfinite(minV) || !std::isfinite(maxV) || !(maxV > minV)) {
            minV = 0.0f;
            maxV = 1.0f;
        }
        float defV = static_cast<float>(pi->getDefaultValue());
        if (!std::isfinite(defV)) {
            defV = minV;
        }
        defV = std::clamp(defV, minV, maxV);
        const char* rawName = pi->getName();
        CachedAapParam cp;
        cp.id = pi->getId();
        cp.name = (rawName && rawName[0] != '\0') ? std::string(rawName) : ("Param " + std::to_string(cp.id));
        cp.minValue = minV;
        cp.maxValue = maxV;
        cp.defaultValue = defV;
        const size_t slot = paramDescs_.size();
        paramDescs_.push_back(std::move(cp));
        paramValues_[slot].store(defV, std::memory_order_relaxed);
    }
}

AapRemoteProcessor::~AapRemoteProcessor() {
    release();
}

void AapRemoteProcessor::prepare(double /*sampleRate*/, int32_t /*maxBlockFrames*/) {
    if (detached_.load(std::memory_order_acquire)) return;
    fadeInRequested_.store(true, std::memory_order_release);
    idleResetRequested_.store(true, std::memory_order_release);
    auto* inst = instance_.load(std::memory_order_acquire);
    if (isAapInactive(inst)) {
        inst->activate();
    }
}

void AapRemoteProcessor::reset() noexcept {
    fadeInRequested_.store(true, std::memory_order_release);
    idleResetRequested_.store(true, std::memory_order_release);
}

void AapRemoteProcessor::release() {
    if (detached_.load(std::memory_order_acquire)) return;
    auto* inst = instance_.load(std::memory_order_acquire);
    if (isAapActive(inst)) {
        inst->deactivate();
    }
}

bool AapRemoteProcessor::pushParamMsg(const ParamMsg& msg) noexcept {
    while (paramPushLock_.test_and_set(std::memory_order_acquire)) {
        // Brief producer-side spinlock; RT consumer pop() stays wait-free.
    }
    const bool ok = pendingParams_.push(msg);
    paramPushLock_.clear(std::memory_order_release);
    return ok;
}

ParameterDescriptor AapRemoteProcessor::getParameterDescriptor(int32_t index) const {
    if (index < 0 || static_cast<size_t>(index) >= paramDescs_.size()) {
        return {};
    }
    const auto& p = paramDescs_[static_cast<size_t>(index)];
    return ParameterDescriptor{
        p.id,
        p.name.c_str(),
        "AAP",
        p.minValue,
        p.maxValue,
        p.defaultValue,
        ""
    };
}

void AapRemoteProcessor::syncCachedParamFromHost(int32_t paramId, float value) noexcept {
    if (!std::isfinite(value)) return;
    for (size_t i = 0; i < paramDescs_.size(); ++i) {
        if (paramDescs_[i].id == paramId) {
            const float clamped = std::clamp(value, paramDescs_[i].minValue, paramDescs_[i].maxValue);
            paramValues_[i].store(clamped, std::memory_order_relaxed);
            return;
        }
    }
}

void AapRemoteProcessor::setParameter(int32_t paramId, float value) noexcept {
    if (!std::isfinite(value)) return;
    float minV = 0.0f;
    float maxV = 1.0f;
    float clamped = std::clamp(value, 0.0f, 1.0f);
    for (size_t i = 0; i < paramDescs_.size(); ++i) {
        if (paramDescs_[i].id == paramId) {
            minV = paramDescs_[i].minValue;
            maxV = paramDescs_[i].maxValue;
            clamped = std::clamp(value, minV, maxV);
            paramValues_[i].store(clamped, std::memory_order_relaxed);
            break;
        }
    }
    const float norm = static_cast<float>(aapParameterPlainToNormalized(minV, maxV, clamped));
    const uint32_t transportVal = aapParameterPlainToTransportUint32(minV, maxV, clamped);
    pushParamMsg(ParamMsg{paramId, norm, transportVal});
}

float AapRemoteProcessor::getParameter(int32_t paramId) const noexcept {
    for (size_t i = 0; i < paramDescs_.size(); ++i) {
        if (paramDescs_[i].id == paramId) {
            return paramValues_[i].load(std::memory_order_relaxed);
        }
    }
    return 0.0f;
}

void AapRemoteProcessor::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (detached_.load(std::memory_order_acquire) || controlMuted_.load(std::memory_order_acquire)) {
        fadeInRemaining_ = kFadeInSamples;
        activeNotesLow_ = 0;
        activeNotesHigh_ = 0;
        sustainHeld_ = false;
        silentSamples_ = 0;
        idleSleeping_ = false;
        if (kind_ == NodeKind::Instrument) {
            audio.clear();
        }
        return;
    }

    auto* inst = instance_.load(std::memory_order_acquire);
    if (bypassed_ || !isAapActive(inst) || outCount_ <= 0) {
        fadeInRemaining_ = kFadeInSamples;
        activeNotesLow_ = 0;
        activeNotesHigh_ = 0;
        sustainHeld_ = false;
        silentSamples_ = 0;
        idleSleeping_ = false;
        if (!bypassed_ && kind_ == NodeKind::Instrument) {
            audio.clear();
        }
        return;
    }

    if (static_cast<int32_t>(ctx.sampleRate) != preparedSampleRate_) return;

    auto* buffer = inst->getAudioPluginBuffer();
    if (!buffer || buffer->num_frames(buffer) < audio.numFrames) return;

    if (idleResetRequested_.exchange(false, std::memory_order_acquire)) {
        activeNotesLow_ = 0;
        activeNotesHigh_ = 0;
        sustainHeld_ = false;
        silentSamples_ = 0;
        idleSleeping_ = false;
    }

    if (fadeInRequested_.exchange(false, std::memory_order_acquire)) {
        fadeInRemaining_ = kFadeInSamples;
    }

    const int32_t frames = audio.numFrames;

    // 0. Update RT-thread note/sustain tracking & check smart idle auto-sleep
    const bool hasMidi = (ctx.midiIn && ctx.midiIn->count > 0);
    if (hasMidi) {
        for (int32_t i = 0; i < ctx.midiIn->count; ++i) {
            const auto& ev = ctx.midiIn->events[i];
            if (ev.kind == UmpMessageKind::NoteOn) {
                const uint8_t n = ev.noteOrCc & 0x7Fu;
                if (ev.value > 0.0f) {
                    if (n < 64) activeNotesLow_ |= (1ULL << n);
                    else activeNotesHigh_ |= (1ULL << (n - 64));
                } else {
                    if (n < 64) activeNotesLow_ &= ~(1ULL << n);
                    else activeNotesHigh_ &= ~(1ULL << (n - 64));
                }
            } else if (ev.kind == UmpMessageKind::NoteOff) {
                const uint8_t n = ev.noteOrCc & 0x7Fu;
                if (n < 64) activeNotesLow_ &= ~(1ULL << n);
                else activeNotesHigh_ &= ~(1ULL << (n - 64));
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                if (ev.noteOrCc == 64) {
                    sustainHeld_ = (ev.value >= 0.5f);
                } else if (ev.noteOrCc == 120 || ev.noteOrCc == 123) {
                    activeNotesLow_ = 0;
                    activeNotesHigh_ = 0;
                    sustainHeld_ = false;
                }
            }
        }
    }

    const bool hasPendingParams = !pendingParams_.empty();
    bool hasInputAudio = false;
    if (kind_ != NodeKind::Instrument) {
        for (int32_t i = 0; i < frames; ++i) {
            if (std::fabs(audio.left[i]) > 2e-5f || std::fabs(audio.right[i]) > 2e-5f) {
                hasInputAudio = true;
                break;
            }
        }
    }

    if (idleSleeping_) {
        if (kind_ == NodeKind::Instrument) {
            // Also check activeAudioTail: never sleep right after MIDI stops if plugin still had audio recently
            if (!hasMidi && !hasPendingParams &&
                activeNotesLow_ == 0 && activeNotesHigh_ == 0 && !sustainHeld_) {
                audio.clear();
                return;
            }
        } else {
            if (!hasMidi && !hasPendingParams && !hasInputAudio) {
                return;
            }
        }
        idleSleeping_ = false;
        silentSamples_ = 0;
        // Do NOT force fade-in ramp when waking up for an effect or live-played synth note unless waking from long sleep
    } else if (hasMidi || hasPendingParams || hasInputAudio) {
        silentSamples_ = 0;
    }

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
        auto* header = static_cast<AAPMidiBufferHeader*>(buffer->get_buffer(buffer, midiInPort_));
        const int32_t cap = buffer->get_buffer_size(buffer, midiInPort_) -
                            static_cast<int32_t>(sizeof(AAPMidiBufferHeader));
        const int32_t maxWords = std::min<int32_t>(512, std::max<int32_t>(0, cap / static_cast<int32_t>(sizeof(uint32_t))));
        int32_t words = 0;
        if (ctx.midiIn && ctx.midiIn->count > 0 && maxWords > 0) {
            words += ctx.midiIn->encodeToUmp(umpScratch_, maxWords, 0);
        }

        const bool canUseSysex8 = (midiMappingPolicy_ & AAP_PARAMETERS_MAPPING_POLICY_SYSEX8) == 0;
        const bool canUseAcc = (midiMappingPolicy_ & AAP_PARAMETERS_MAPPING_POLICY_ACC) == 0;
        const int32_t paramWords = canUseSysex8 ? 4 : (canUseAcc ? 2 : 0);

        ParamMsg pm{};
        if (paramWords > 0 && maxWords >= paramWords) {
            while (words + paramWords <= maxWords && pendingParams_.pop(pm)) {
                if (canUseSysex8) {
                    uint32_t w1 = 0, w2 = 0, w3 = 0, w4 = 0;
                    aapMidi2ParameterSysex8(
                        &w1, &w2, &w3, &w4,
                        0, 0, 0, 0,
                        static_cast<uint16_t>(pm.paramId & 0xFFFF),
                        pm.transportValue);
                    umpScratch_[words++] = w1;
                    umpScratch_[words++] = w2;
                    umpScratch_[words++] = w3;
                    umpScratch_[words++] = w4;
                } else if (canUseAcc) {
                    words += MidiEvent::param(0, pm.paramId, pm.normValue).toUmp64(umpScratch_ + words, 0);
                }
            }
        } else {
            // Drain queue so stale items do not accumulate if plugin rejects both SysEx8 and ACC
            while (pendingParams_.pop(pm)) {}
        }

        const int32_t bytes = words * static_cast<int32_t>(sizeof(uint32_t));
        if (header && bytes <= cap) {
            header->time_options = 0;
            header->length = static_cast<uint32_t>(bytes);
            if (bytes > 0) {
                std::memcpy(header + 1, umpScratch_, static_cast<size_t>(bytes));
            }
        }
    }

    // Clear MIDI output header length prior to process() so we never re-parse stale feedback packets
    if (midiOutPort_ >= 0) {
        auto* outHdr = static_cast<AAPMidiBufferHeader*>(buffer->get_buffer(buffer, midiOutPort_));
        if (outHdr && buffer->get_buffer_size(buffer, midiOutPort_) >= static_cast<int32_t>(sizeof(AAPMidiBufferHeader))) {
            outHdr->time_options = 0;
            outHdr->length = 0;
        }
    }

    // 3. Execute sandboxed cross-process AAP process()
    inst->process(frames, kProcessTimeoutNs);

    // 4. Read stereo audio & parameter feedback back (if plugin died during IPC, safely leave audio untouched/silent)
    if (!isAapActive(inst)) {
        fadeInRemaining_ = kFadeInSamples;
        if (kind_ == NodeKind::Instrument) audio.clear();
        return;
    }

    // 4a. Parse real-time GUI -> Host parameter feedback from MIDI 2.0 output port
    if (midiOutPort_ >= 0) {
        const auto* outHdr = static_cast<const AAPMidiBufferHeader*>(buffer->get_buffer(buffer, midiOutPort_));
        const int32_t totalBufBytes = buffer->get_buffer_size(buffer, midiOutPort_);
        const int32_t maxPayloadBytes = totalBufBytes - static_cast<int32_t>(sizeof(AAPMidiBufferHeader));
        if (outHdr && maxPayloadBytes >= 4 && outHdr->length >= 4) {
            const uint32_t clampedBytes = std::min<uint32_t>(outHdr->length, static_cast<uint32_t>(maxPayloadBytes));
            const uint32_t totalWords = clampedBytes / static_cast<uint32_t>(sizeof(uint32_t));
            const auto* outWords = reinterpret_cast<const uint32_t*>(outHdr + 1);

            uint32_t wi = 0;
            while (wi < totalWords) {
                const uint32_t w0 = outWords[wi];
                const uint8_t mt = static_cast<uint8_t>((w0 >> 28) & 0x0Fu);
                const uint32_t pktWords = umpWordCountForMessageType(mt);
                if (wi + pktWords > totalWords) break;

                if (mt == 0x5) {
                    uint8_t group = 0, ch = 0, key = 0, extra = 0;
                    uint16_t index = 0;
                    uint32_t normalizedValue = 0;
                    if (aapReadMidi2ParameterSysex8(
                            &group, &ch, &key, &extra, &index, &normalizedValue,
                            outWords[wi], outWords[wi + 1], outWords[wi + 2], outWords[wi + 3])) {
                        const int32_t paramId = static_cast<int32_t>(index);
                        for (size_t i = 0; i < paramDescs_.size(); ++i) {
                            if (paramDescs_[i].id == paramId) {
                                const auto& p = paramDescs_[i];
                                float plain = static_cast<float>(
                                    aapParameterTransportUint32ToPlain(p.minValue, p.maxValue, normalizedValue));
                                if (std::isfinite(plain)) {
                                    plain = std::clamp(plain, p.minValue, p.maxValue);
                                    const float prev = paramValues_[i].exchange(plain, std::memory_order_relaxed);
                                    if (std::fabs(plain - prev) > 1e-4f) {
                                        paramFeedbackSeq_.fetch_add(1, std::memory_order_release);
                                    }
                                }
                                break;
                            }
                        }
                    }
                } else if (mt == 0x4 && (((w0 >> 16) & 0xF0u) == 0x30u)) {
                    const int32_t paramId = static_cast<int32_t>((((w0 >> 8) & 0x7Fu) << 7) | (w0 & 0x7Fu));
                    const uint32_t transportVal = outWords[wi + 1];
                    for (size_t i = 0; i < paramDescs_.size(); ++i) {
                        if (paramDescs_[i].id == paramId) {
                            const auto& p = paramDescs_[i];
                            float plain = static_cast<float>(
                                aapParameterTransportUint32ToPlain(p.minValue, p.maxValue, transportVal));
                            if (std::isfinite(plain)) {
                                plain = std::clamp(plain, p.minValue, p.maxValue);
                                paramValues_[i].store(plain, std::memory_order_relaxed);
                                paramFeedbackSeq_.fetch_add(1, std::memory_order_release);
                            }
                            break;
                        }
                    }
                } else if (mt == 0x4 && (((w0 >> 16) & 0xF0u) == 0xC0u)) {
                    // MIDI 2.0 Program Change -> sync plugin-initiated preset change back to host
                    const uint32_t w1 = outWords[wi + 1];
                    const int32_t program = static_cast<int32_t>((w1 >> 24) & 0x7Fu);
                    const bool bankValid = (w0 & 0x01u) != 0u;
                    int32_t presetIdx = program;
                    if (bankValid) {
                        const int32_t bankMsb = static_cast<int32_t>((w1 >> 8) & 0x7Fu);
                        const int32_t bankLsb = static_cast<int32_t>(w1 & 0x7Fu);
                        const int32_t bank = (bankMsb > 0) ? bankMsb : bankLsb;
                        if (bank > 0) presetIdx = bank * 128 + program;
                    }
                    reportedPresetIndex_.store(presetIdx, std::memory_order_release);
                    if (presetHostState_) {
                        presetHostState_->presetLoadedSeq.fetch_add(1, std::memory_order_release);
                    }
                } else if (mt == 0x2 && (((w0 >> 16) & 0xF0u) == 0xC0u)) {
                    // MIDI 1.0 Channel Voice Program Change
                    const int32_t program = static_cast<int32_t>((w0 >> 8) & 0x7Fu);
                    reportedPresetIndex_.store(program, std::memory_order_release);
                    if (presetHostState_) {
                        presetHostState_->presetLoadedSeq.fetch_add(1, std::memory_order_release);
                    }
                }

                wi += pktWords;
            }
        }
    }

    // 4b. Copy, sanitize, measure output peak, and apply anti-pop fade-in ramp to output audio
    const auto* outL = static_cast<const float*>(buffer->get_buffer(buffer, outPorts_[0]));
    const auto* outR = (outCount_ >= 2)
        ? static_cast<const float*>(buffer->get_buffer(buffer, outPorts_[1]))
        : outL;

    float outPeak = 0.0f;
    if (outL && outR) {
        for (int32_t i = 0; i < frames; ++i) {
            float l = outL[i];
            float r = outR[i];
            if (!std::isfinite(l)) l = 0.0f;
            if (!std::isfinite(r)) r = 0.0f;
            l = std::clamp(l, -4.0f, 4.0f);
            r = std::clamp(r, -4.0f, 4.0f);
            const float aL = std::fabs(l);
            const float aR = std::fabs(r);
            if (aL > outPeak) outPeak = aL;
            if (aR > outPeak) outPeak = aR;
            if (fadeInRemaining_ > 0) {
                const float gain = static_cast<float>(kFadeInSamples - fadeInRemaining_) /
                                   static_cast<float>(kFadeInSamples);
                l *= gain;
                r *= gain;
                --fadeInRemaining_;
            }
            audio.left[i] = l;
            audio.right[i] = r;
        }
    } else if (kind_ == NodeKind::Instrument) {
        audio.clear();
    }

    // 4c. Accumulate silent tail and enter idle sleep to skip cross-process IPC when quiet
    // Use a generous tail window (>= 4s when transport stopped, >= 6s when playing) so rapid note/glissando
    // playing or reverb/EQ tails never bounce rapidly in/out of idle sleep with fade-in ramps.
    if (outPeak < 1.5e-4f &&
        activeNotesLow_ == 0 &&
        activeNotesHigh_ == 0 &&
        !sustainHeld_ &&
        (kind_ == NodeKind::Instrument || !hasInputAudio)) {
        silentSamples_ += frames;
        const int32_t sr = std::max(8000, preparedSampleRate_);
        const int32_t threshold = ctx.transportPlaying ? (sr * 6) : (sr * 4);
        if (silentSamples_ >= threshold) {
            idleSleeping_ = true;
            fadeInRemaining_ = 0; // Let plugin wake smoothly without chopping note attack!
        }
    } else {
        silentSamples_ = 0;
    }
}

} // namespace irideswave::android
