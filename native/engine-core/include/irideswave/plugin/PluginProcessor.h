#pragma once

#include <memory>
#include <string>
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

/**
 * Plugin metadata exposed to the DAW browser & Device Rack regardless of backend
 * (In-process Built-in, Local AAP C-ABI, Remote Sandboxed AAP Service, or future CLAP/VST3).
 */
enum class PluginBackend : int32_t {
    BuiltinDsp    = 0,
    LocalAapAbi   = 1, // In-process AAP C ABI (zero Binder latency, e.g. embedded IridesWavetable)
    RemoteAapIpc  = 2  // Cross-process sandboxed Android AudioPluginService.V4 (Vitaloid, Surge, etc.)
};

struct PluginDescriptor {
    std::string pluginId;
    std::string displayName;
    std::string developer;
    std::string packageName; // Android package name for Remote AAP
    NodeKind kind{NodeKind::Instrument};
    PluginBackend backend{PluginBackend::BuiltinDsp};
    bool hasNativeGui{false};
};

/**
 * Factory interface for instantiating AudioNodes by pluginId.
 * Allows decoupling engine-core from Android/AAP/JUCE/CLAP specifics.
 */
class PluginHostFactory {
public:
    virtual ~PluginHostFactory() = default;
    virtual std::unique_ptr<AudioNode> createNode(const std::string& pluginId) = 0;
};

} // namespace irideswave
