#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <utility>
#include <vector>

namespace irideswave::bridge {

struct EmbeddedBridgeConfig {
    uint16_t tcpPort{24860};
    uint16_t udpPort{24861};
    bool enableUdp{true};
    bool scanClap{true};
    bool scanVst3{true};
    std::vector<std::string> extraClapDirs;
    std::vector<std::string> extraVst3Dirs;
};

using BridgeLogFn = std::function<void(const std::string& source, const std::string& msg, const std::string& level)>;

/**
 * In-process CLAP v1.2 + VST3 Plugin Bridge runtime shared by both
 * IridesStudioLink.exe (single-process desktop GUI) and IridesBridgeServer.exe (CLI).
 */
class EmbeddedBridgeHost {
public:
    EmbeddedBridgeHost();
    ~EmbeddedBridgeHost();

    EmbeddedBridgeHost(const EmbeddedBridgeHost&) = delete;
    EmbeddedBridgeHost& operator=(const EmbeddedBridgeHost&) = delete;

    void setLogCallback(BridgeLogFn cb);
    void rescanPlugins(const EmbeddedBridgeConfig& cfg);
    bool start(const EmbeddedBridgeConfig& cfg, std::string* outError = nullptr);
    void stop();

    bool isRunning() const;
    uint16_t activeTcpPort() const;
    uint16_t activeUdpPort() const;
    std::string hostName() const;
    std::pair<size_t, size_t> pluginCounts() const; // {clapCount, vst3Count}
    std::string pluginsJsonArray() const;           // "[ ... ]"

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

} // namespace irideswave::bridge
