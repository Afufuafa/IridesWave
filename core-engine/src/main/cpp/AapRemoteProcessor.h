#pragma once

#include <aap/core/host/plugin-host.h>
#include <aap/core/host/plugin-instance.h>
#include <aap/ext/midi.h>
#include <atomic>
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
    void release() override;

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override {
        return static_cast<int32_t>(paramDescs_.size());
    }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct ParamMsg {
        int32_t paramId;
        float normValue;
    };

    struct CachedAapParam {
        int32_t id{0};
        std::string name;
        float minValue{0.0f};
        float maxValue{1.0f};
        float defaultValue{0.0f};
        float currentValue{0.0f};
    };

    static constexpr int64_t kProcessTimeoutNs = 50'000'000LL; // 50ms IPC watchdog
    static constexpr int32_t kMaxExposedParams = 48;

    aap::PluginInstance* instance_{nullptr};
    std::string pluginId_;
    std::string displayName_;
    int32_t preparedSampleRate_{48000};
    NodeKind kind_{NodeKind::Instrument};

    int32_t midiInPort_{-1};
    int32_t inCount_{0};
    int32_t inPorts_[2]{-1, -1};
    int32_t outCount_{0};
    int32_t outPorts_[2]{-1, -1};

    std::vector<CachedAapParam> paramDescs_;

    uint32_t umpScratch_[512]{};
    LockFreeRingBuffer<ParamMsg, 64> pendingParams_;
};

} // namespace irideswave::android
