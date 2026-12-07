#pragma once

#include <aap/core/host/plugin-host.h>
#include <aap/core/host/plugin-instance.h>
#include <aap/ext/midi.h>
#include <aap/ext/presets.h>
#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave::android {

/**
 * Sandboxed Out-of-Process AAP v0.12.2 Host Adapter.
 *
 * Bridges any installed third-party Android Audio Plugin (Vitaloid, Surge,
 * Odin2, Vaporizer2, Sfizz, or standalone IridesWavetable AAP) directly into
 * a Track's Device Chain as a first-class irideswave::AudioNode.
 */
class AapRemoteProcessor final : public AudioNode {
public:
    static std::shared_ptr<AapRemoteProcessor> create(aap::PluginClient* client,
                                                      const std::string& pluginId,
                                                      const std::string& displayName,
                                                      int32_t instanceId,
                                                      int32_t preparedSampleRate,
                                                      NodeKind kind);

    AapRemoteProcessor(aap::PluginInstance* instance,
                       std::string pluginId,
                       std::string displayName,
                       int32_t preparedSampleRate,
                       NodeKind kind);
    ~AapRemoteProcessor() override;

    const char* getName() const noexcept override { return displayName_.c_str(); }
    const char* getPluginId() const noexcept override { return pluginId_.c_str(); }
    NodeKind getKind() const noexcept override { return kind_; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    void release() override;

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override {
        return static_cast<int32_t>(paramDescs_.size());
    }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

    void setControlMuted(bool muted) noexcept {
        controlMuted_.store(muted, std::memory_order_release);
        fadeInRequested_.store(true, std::memory_order_release);
        idleResetRequested_.store(true, std::memory_order_release);
    }
    void detach() noexcept {
        controlMuted_.store(true, std::memory_order_release);
        detached_.store(true, std::memory_order_release);
        instance_.store(nullptr, std::memory_order_release);
    }
    bool isControlMuted() const noexcept {
        return controlMuted_.load(std::memory_order_acquire);
    }
    uint64_t getParamFeedbackSeq() const noexcept {
        return paramFeedbackSeq_.load(std::memory_order_acquire);
    }
    uint64_t getPresetFeedbackSeq() const noexcept {
        return presetHostState_ ? presetHostState_->presetLoadedSeq.load(std::memory_order_acquire) : 0u;
    }
    uint64_t getPresetsUpdatedSeq() const noexcept {
        return presetHostState_ ? presetHostState_->presetsUpdatedSeq.load(std::memory_order_acquire) : 0u;
    }
    int32_t getReportedPresetIndex() const noexcept {
        return reportedPresetIndex_.load(std::memory_order_acquire);
    }
    void clearReportedPresetIndex() noexcept {
        reportedPresetIndex_.store(-1, std::memory_order_release);
    }
    void syncCachedParamFromHost(int32_t paramId, float value) noexcept;

    struct PresetHostState {
        std::atomic<uint64_t> presetLoadedSeq{0};
        std::atomic<uint64_t> presetsUpdatedSeq{0};
        aap_presets_host_extension_t hostExt{};
    };

private:
    struct ParamMsg {
        int32_t paramId;
        float normValue;
        uint32_t transportValue;
    };

    struct CachedAapParam {
        int32_t id{0};
        std::string name;
        float minValue{0.0f};
        float maxValue{1.0f};
        float defaultValue{0.0f};
    };

    static constexpr int32_t kProcessTimeoutNs = 50'000'000; // 50ms IPC watchdog
    static constexpr int32_t kMaxExposedParams = 48;
    static constexpr int32_t kFadeInSamples = 64;

    bool pushParamMsg(const ParamMsg& msg) noexcept;

    std::atomic<aap::PluginInstance*> instance_{nullptr};
    std::string pluginId_;
    std::string displayName_;
    int32_t preparedSampleRate_{48000};
    NodeKind kind_{NodeKind::Instrument};

    int32_t midiInPort_{-1};
    int32_t midiOutPort_{-1};
    int32_t midiMappingPolicy_{AAP_PARAMETERS_MAPPING_POLICY_NONE};
    int32_t inCount_{0};
    int32_t inPorts_[2]{-1, -1};
    int32_t outCount_{0};
    int32_t outPorts_[2]{-1, -1};

    std::vector<CachedAapParam> paramDescs_;
    std::array<std::atomic<float>, static_cast<size_t>(kMaxExposedParams)> paramValues_;

    std::atomic<uint64_t> paramFeedbackSeq_{0};
    std::atomic<int32_t> reportedPresetIndex_{-1};
    std::shared_ptr<PresetHostState> presetHostState_;
    std::atomic<bool> controlMuted_{false};
    std::atomic<bool> detached_{false};
    std::atomic<bool> fadeInRequested_{true};
    std::atomic<bool> idleResetRequested_{true};
    int32_t fadeInRemaining_{kFadeInSamples};

    // RT-thread-only idle auto-sleep tracking
    uint64_t activeNotesLow_{0};
    uint64_t activeNotesHigh_{0};
    bool sustainHeld_{false};
    int32_t silentSamples_{0};
    bool idleSleeping_{false};

    uint32_t umpScratch_[512]{};
    LockFreeRingBuffer<ParamMsg, 256> pendingParams_;
    std::atomic_flag paramPushLock_ = ATOMIC_FLAG_INIT;
};

} // namespace irideswave::android
