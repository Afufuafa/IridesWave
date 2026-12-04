#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>
#include "irideswave/clap/clap_abi.h"
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

struct ClapPluginInfo {
    std::string filePath;
    std::string pluginId;
    std::string name;
    std::string vendor;
    std::string version;
    std::string description;
    bool isInstrument{false};
    bool hasGui{false};
};

/**
 * Cross-platform CLAP v1.2 Dynamic Library Scanner (Android/Linux/macOS dlopen, Windows LoadLibraryW).
 */
class ClapScanner {
public:
    static std::vector<ClapPluginInfo> scanFile(const std::string& filePath, std::string* outError = nullptr);
};

/**
 * Native C++17 RT-Safe CLAP v1.2 Plugin Host Node:
 *  - Dynamically loads any native CLAP plugin (.clap / .so / .dll) matching host CPU ABI.
 *  - Supports CLAP_EXT_PARAMS (up to 64 exposed controls + full RT-safe automation),
 *    CLAP_EXT_AUDIO_PORTS, CLAP_EXT_NOTE_PORTS, CLAP_EXT_GUI (desktop), CLAP_EXT_LATENCY.
 *  - Zero heap allocations during AudioNode::process().
 */
class ClapPluginNode final : public AudioNode {
public:
    static constexpr size_t kMaxCachedParams = 128;
    static constexpr size_t kMaxBlockEvents = 512;

    ClapPluginNode();
    ~ClapPluginNode() override;

    bool load(const std::string& filePath, const std::string& pluginId, std::string* outError = nullptr);
    bool isLoaded() const noexcept { return plugin_ != nullptr; }
    bool hasNativeGui() const noexcept { return hasGui_; }
    const clap_plugin_t* rawPlugin() const noexcept { return plugin_; }
    const clap_plugin_gui_t* rawGuiExt() const noexcept { return guiExt_; }

    const char* getName() const noexcept override { return name_.c_str(); }
    const char* getPluginId() const noexcept override { return pluginId_.c_str(); }
    NodeKind getKind() const noexcept override { return kind_; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    void release() override;

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return static_cast<int32_t>(params_.size()); }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;
    int32_t getLatencySamples() const noexcept override { return latencySamples_; }

    struct ModuleHandle;

    std::vector<uint8_t> saveState() const override;
    bool loadState(const uint8_t* data, size_t size) override;

private:
    struct ParamSlot {
        ParameterDescriptor desc;
        clap_id clapParamId{0};
        void* cookie{nullptr};
        std::atomic<float> value{0.0f};
    };

    struct PendingParamEvent {
        int32_t index{0};
        float value{0.0f};
    };

    void deactivateIfNeeded();

    std::shared_ptr<ModuleHandle> module_;
    clap_host_t host_{};
    clap_host_params_t hostParams_{};
    clap_host_gui_t hostGui_{};
    const clap_plugin_t* plugin_{nullptr};
    const clap_plugin_params_t* paramsExt_{nullptr};
    const clap_plugin_gui_t* guiExt_{nullptr};
    const clap_plugin_state_t* stateExt_{nullptr};
    const clap_plugin_latency_t* latencyExt_{nullptr};

    std::string filePath_;
    std::string pluginId_;
    std::string name_{"CLAP Plugin"};
    NodeKind kind_{NodeKind::Instrument};
    bool hasGui_{false};
    bool activated_{false};
    bool processingStarted_{false};
    double sampleRate_{kDefaultSampleRate};
    int32_t maxBlockFrames_{kMaxBlockFrames};
    int32_t latencySamples_{0};
    int64_t steadyTime_{0};

    std::vector<std::unique_ptr<ParamSlot>> params_;
    std::unordered_map<int32_t, size_t> paramIdToIndex_;
    LockFreeRingBuffer<PendingParamEvent, 256> pendingParamQueue_;

    // Pre-allocated RT audio scratch buffers (never allocate on audio thread)
    std::array<float, kMaxBlockFrames> inL_{};
    std::array<float, kMaxBlockFrames> inR_{};
    std::array<float, kMaxBlockFrames> outL_{};
    std::array<float, kMaxBlockFrames> outR_{};

    // Pre-allocated RT CLAP event storage
    union ClapEventSlot {
        clap_event_header_t header;
        clap_event_note_t note;
        clap_event_param_value_t param;
        clap_event_midi_t midi;
    };
    std::array<ClapEventSlot, kMaxBlockEvents> rtEventStorage_{};
    std::array<const clap_event_header_t*, kMaxBlockEvents> rtEventPtrs_{};
    uint32_t rtEventCount_{0};
};

} // namespace irideswave
