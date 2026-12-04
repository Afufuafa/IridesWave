/**
 * IridesBridgeServer — Cross-Platform Desktop PC Plugin Host for IridesWave DAW
 *
 * Hosts real desktop CLAP v1.2 and VST3 plugins (Vital, FabFilter, Surge XT, Serum,
 * Dexed, Kontakt, etc.) and streams MIDI / dry audio <-> stereo wet PCM over LAN Wi-Fi,
 * Virtual LAN (ZeroTier / Tailscale / WireGuard), or USB-C (`adb reverse`).
 *
 * Open-Source Acknowledgements:
 *  - Implements the open CLAP v1.2 C ABI specification (https://github.com/free-audio/clap, MIT License).
 *  - Implements a self-contained binary-compatible VST3 COM host ABI (Steinberg VST3 specification).
 *  - Remote plugin hosting architecture inspired by AudioGridder (https://github.com/apohl79/audiogridder, MIT License).
 */

#include "irideswave/bridge/BridgeProtocol.h"
#include "irideswave/clap/ClapPluginNode.h"
#include "Vst3PluginNode.h"
#include "BridgeHostEngine.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cmath>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <iostream>
#include <memory>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>

#if defined(_WIN32)
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <objbase.h>
#include <ole2.h>
#pragma comment(lib, "ws2_32.lib")
#pragma comment(lib, "ole32.lib")
using SocketHandle = SOCKET;
constexpr SocketHandle kInvalidSocket = INVALID_SOCKET;
inline void closeSock(SocketHandle s) { if (s != INVALID_SOCKET) closesocket(s); }
#else
#include <arpa/inet.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/socket.h>
#include <unistd.h>
using SocketHandle = int;
constexpr SocketHandle kInvalidSocket = -1;
inline void closeSock(SocketHandle s) { if (s >= 0) ::close(s); }
#endif

namespace fs = std::filesystem;
using namespace irideswave;
using namespace irideswave::bridge;

namespace {

std::atomic<bool> gRunning{true};
std::mutex gLogMutex;
BridgeLogFn gLogCallback;

void emitBridgeLog(const std::string& source, const std::string& msg, const std::string& level = "info") {
    BridgeLogFn cb;
    {
        std::lock_guard<std::mutex> lk(gLogMutex);
        cb = gLogCallback;
    }
    if (cb) {
        cb(source, msg, level);
    } else {
        std::cout << "[" << source << "] " << msg << "\n";
        std::cout.flush();
    }
}

void handleSignal(int) {
    gRunning.store(false);
}

const char* getOsName() {
#if defined(_WIN32)
    return "Windows";
#elif defined(__APPLE__)
    return "macOS";
#else
    return "Linux";
#endif
}

std::string getHostMachineName() {
#if defined(_WIN32)
    wchar_t wbuf[128]{};
    DWORD sz = 128;
    if (GetComputerNameW(wbuf, &sz) && sz > 0) {
        const int n = WideCharToMultiByte(CP_UTF8, 0, wbuf, static_cast<int>(sz), nullptr, 0, nullptr, nullptr);
        if (n > 0) {
            std::string utf8(static_cast<size_t>(n), '\0');
            WideCharToMultiByte(CP_UTF8, 0, wbuf, static_cast<int>(sz), utf8.data(), n, nullptr, nullptr);
            return utf8;
        }
    }
#else
    char buf[128]{};
    if (::gethostname(buf, sizeof(buf) - 1) == 0) return std::string(buf);
#endif
    return "PC-Studio";
}

#if defined(_WIN32)
std::wstring utf8ToWideStr(const std::string& utf8) {
    if (utf8.empty()) return {};
    const int n = MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), nullptr, 0);
    if (n <= 0) return std::wstring(utf8.begin(), utf8.end());
    std::wstring out(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), out.data(), n);
    return out;
}
#endif

std::string sanitizeTab(const std::string& s) {
    std::string out = s;
    for (char& c : out) {
        if (c == '\t' || c == '\r' || c == '\n') c = ' ';
    }
    return out;
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20u) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

bool sendAll(SocketHandle sock, const uint8_t* data, size_t len) {
    size_t sent = 0;
    while (sent < len) {
#if defined(_WIN32)
        int n = ::send(sock, reinterpret_cast<const char*>(data + sent), static_cast<int>(len - sent), 0);
#else
        ssize_t n = ::send(sock, data + sent, len - sent, MSG_NOSIGNAL);
#endif
        if (n <= 0) return false;
        sent += static_cast<size_t>(n);
    }
    return true;
}

bool recvAll(SocketHandle sock, uint8_t* data, size_t len) {
    size_t got = 0;
    while (got < len) {
#if defined(_WIN32)
        int n = ::recv(sock, reinterpret_cast<char*>(data + got), static_cast<int>(len - got), 0);
#else
        ssize_t n = ::recv(sock, data + got, len - got, 0);
#endif
        if (n <= 0) return false;
        got += static_cast<size_t>(n);
    }
    return true;
}

bool sendFrame(SocketHandle sock, MsgType type, uint16_t sessionId, const void* payload, uint32_t payloadSize) {
    uint8_t hdr[12];
    FrameHeader h{};
    h.type = static_cast<uint8_t>(type);
    h.sessionId = sessionId;
    h.payloadSize = payloadSize;
    encodeHeader(h, hdr);
    if (!sendAll(sock, hdr, 12)) return false;
    if (payloadSize > 0 && payload) {
        if (!sendAll(sock, reinterpret_cast<const uint8_t*>(payload), payloadSize)) return false;
    }
    return true;
}

bool recvFrame(SocketHandle sock, FrameHeader& outHdr, std::vector<uint8_t>& outPayload) {
    uint8_t hdr[12];
    if (!recvAll(sock, hdr, 12)) return false;
    if (!decodeHeader(hdr, outHdr)) return false;
    outPayload.resize(outHdr.payloadSize);
    if (outHdr.payloadSize > 0) {
        if (!recvAll(sock, outPayload.data(), outHdr.payloadSize)) return false;
    }
    return true;
}

#if defined(_MSC_VER)
// Guard against misbehaving third-party VST3/CLAP DLLs throwing structured exceptions during scan.
// Separate C++ unwindable helpers from the SEH __try/__except frames to avoid MSVC C2712.
void invokeVst3ScanInner(const std::string* filePath, std::vector<Vst3PluginInfo>* outInfos, std::string* outErr) {
    *outInfos = Vst3Scanner::scanBinaryFile(*filePath, outErr);
}

void invokeClapScanInner(const std::string* filePath, std::vector<ClapPluginInfo>* outInfos, std::string* outErr) {
    *outInfos = ClapScanner::scanFile(*filePath, outErr);
}

bool safeScanVst3File(const std::string& filePath, std::vector<Vst3PluginInfo>& outInfos, std::string& outErr) {
    bool crashed = false;
    __try {
        invokeVst3ScanInner(&filePath, &outInfos, &outErr);
    } __except (EXCEPTION_EXECUTE_HANDLER) {
        crashed = true;
    }
    if (crashed) {
        outInfos.clear();
        outErr = "SEH exception raised while scanning VST3 binary";
        return false;
    }
    return true;
}

bool safeScanClapFile(const std::string& filePath, std::vector<ClapPluginInfo>& outInfos, std::string& outErr) {
    bool crashed = false;
    __try {
        invokeClapScanInner(&filePath, &outInfos, &outErr);
    } __except (EXCEPTION_EXECUTE_HANDLER) {
        crashed = true;
    }
    if (crashed) {
        outInfos.clear();
        outErr = "SEH exception raised while scanning CLAP binary";
        return false;
    }
    return true;
}
#else
bool safeScanVst3File(const std::string& filePath, std::vector<Vst3PluginInfo>& outInfos, std::string& outErr) {
    try {
        outInfos = Vst3Scanner::scanBinaryFile(filePath, &outErr);
        return true;
    } catch (const std::exception& e) {
        outInfos.clear();
        outErr = e.what();
        return false;
    } catch (...) {
        outInfos.clear();
        outErr = "Unknown exception while scanning VST3 binary";
        return false;
    }
}

bool safeScanClapFile(const std::string& filePath, std::vector<ClapPluginInfo>& outInfos, std::string& outErr) {
    try {
        outInfos = ClapScanner::scanFile(filePath, &outErr);
        return true;
    } catch (const std::exception& e) {
        outInfos.clear();
        outErr = e.what();
        return false;
    } catch (...) {
        outInfos.clear();
        outErr = "Unknown exception while scanning CLAP binary";
        return false;
    }
}
#endif

enum class PluginFormat {
    Clap,
    Vst3
};

struct CatalogEntry {
    PluginFormat format{PluginFormat::Clap};
    std::string filePath;
    std::string pluginId;
    std::string name;
    std::string vendor;
    bool isInstrument{false};
    bool hasGui{false};
    std::array<int8_t, 16> vst3Cid{};
};

struct ScanOptions {
    bool scanClap{true};
    bool scanVst3{true};
    std::vector<std::string> extraClapDirs;
    std::vector<std::string> extraVst3Dirs;
    bool quietStdout{false};
};

class PluginCatalog {
public:
    void scan(const ScanOptions& opts) {
        std::vector<CatalogEntry> found;
        std::unordered_map<std::string, bool> seenIds;
        std::ostream& logOut = opts.quietStdout ? std::cerr : std::cout;

        // 1. Scan CLAP plugins
        if (opts.scanClap) {
            std::vector<fs::path> clapRoots;
#if defined(_WIN32)
            clapRoots.emplace_back("C:\\Program Files\\Common Files\\CLAP");
            if (const char* localApp = std::getenv("LOCALAPPDATA")) {
                clapRoots.emplace_back(fs::path(localApp) / "Programs" / "Common" / "CLAP");
            }
#elif defined(__APPLE__)
            clapRoots.emplace_back("/Library/Audio/Plug-Ins/CLAP");
            if (const char* home = std::getenv("HOME")) {
                clapRoots.emplace_back(fs::path(home) / "Library/Audio/Plug-Ins/CLAP");
            }
#else
            clapRoots.emplace_back("/usr/lib/clap");
            clapRoots.emplace_back("/usr/local/lib/clap");
            if (const char* home = std::getenv("HOME")) {
                clapRoots.emplace_back(fs::path(home) / ".clap");
            }
#endif
            for (const auto& d : opts.extraClapDirs) {
                if (!d.empty()) clapRoots.emplace_back(d);
            }

            for (const auto& root : clapRoots) {
                std::error_code ec;
                if (!fs::exists(root, ec)) continue;
                for (auto it = fs::recursive_directory_iterator(
                         root, fs::directory_options::skip_permission_denied, ec);
                     !ec && it != fs::recursive_directory_iterator();
                     it.increment(ec)) {
                    const auto& entry = *it;
                    std::string extLower = entry.path().extension().string();
                    std::transform(extLower.begin(), extLower.end(), extLower.begin(),
                                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
                    if (extLower != ".clap") continue;
                    if (!entry.is_regular_file(ec)) continue;

                    std::string err;
                    std::vector<ClapPluginInfo> infos;
                    const std::string pStr = entry.path().string();
                    safeScanClapFile(pStr, infos, err);
                    if (infos.empty() && !err.empty()) {
                        std::cerr << "[Scan][CLAP] Skipped " << pStr << ": " << err << "\n";
                    }
                    for (auto& info : infos) {
                        if (seenIds.count(info.pluginId)) continue;
                        seenIds[info.pluginId] = true;
                        logOut << "  + CLAP [" << (info.isInstrument ? "INST" : "FX") << "] "
                               << info.name << " (" << info.vendor << ") id=" << info.pluginId << "\n";
                        CatalogEntry ce{};
                        ce.format = PluginFormat::Clap;
                        ce.filePath = std::move(info.filePath);
                        ce.pluginId = std::move(info.pluginId);
                        ce.name = std::move(info.name);
                        ce.vendor = std::move(info.vendor);
                        ce.isInstrument = info.isInstrument;
                        ce.hasGui = info.hasGui;
                        found.push_back(std::move(ce));
                    }
                }
            }
        }

        // 2. Scan VST3 plugins
        if (opts.scanVst3) {
            std::vector<fs::path> vst3Roots;
#if defined(_WIN32)
            vst3Roots.emplace_back("C:\\Program Files\\Common Files\\VST3");
            if (const char* localApp = std::getenv("LOCALAPPDATA")) {
                vst3Roots.emplace_back(fs::path(localApp) / "Programs" / "Common" / "VST3");
            }
#elif defined(__APPLE__)
            vst3Roots.emplace_back("/Library/Audio/Plug-Ins/VST3");
            if (const char* home = std::getenv("HOME")) {
                vst3Roots.emplace_back(fs::path(home) / "Library/Audio/Plug-Ins/VST3");
            }
#else
            vst3Roots.emplace_back("/usr/lib/vst3");
            vst3Roots.emplace_back("/usr/local/lib/vst3");
            if (const char* home = std::getenv("HOME")) {
                vst3Roots.emplace_back(fs::path(home) / ".vst3");
            }
#endif
            for (const auto& d : opts.extraVst3Dirs) {
                if (!d.empty()) vst3Roots.emplace_back(d);
            }

            std::unordered_map<std::string, bool> seenBinaries;
            for (const auto& root : vst3Roots) {
                std::error_code ec;
                if (!fs::exists(root, ec)) continue;
                auto binaries = Vst3Scanner::collectVst3BinariesInDir(root.string());
                for (const auto& binPath : binaries) {
                    if (seenBinaries.count(binPath)) continue;
                    seenBinaries[binPath] = true;

                    std::string err;
                    std::vector<Vst3PluginInfo> infos;
                    safeScanVst3File(binPath, infos, err);
                    if (infos.empty() && !err.empty()) {
                        std::cerr << "[Scan][VST3] Skipped " << binPath << ": " << err << "\n";
                    }
                    for (auto& info : infos) {
                        if (seenIds.count(info.pluginId)) continue;
                        seenIds[info.pluginId] = true;
                        logOut << "  + VST3 [" << (info.isInstrument ? "INST" : "FX") << "] "
                               << info.name << " (" << info.vendor << ") id=" << info.pluginId << "\n";
                        CatalogEntry ce{};
                        ce.format = PluginFormat::Vst3;
                        ce.filePath = std::move(info.filePath);
                        ce.pluginId = std::move(info.pluginId);
                        ce.name = std::move(info.name);
                        ce.vendor = std::move(info.vendor);
                        ce.isInstrument = info.isInstrument;
                        ce.hasGui = info.hasGui;
                        ce.vst3Cid = info.cid;
                        found.push_back(std::move(ce));
                    }
                }
            }
        }

        // Stable alphabetical sort by format, then display name
        std::sort(found.begin(), found.end(), [](const CatalogEntry& a, const CatalogEntry& b) {
            if (a.format != b.format) return a.format < b.format;
            return a.name < b.name;
        });

        std::lock_guard<std::mutex> lk(mutex_);
        entries_ = std::move(found);
    }

    size_t count() const {
        std::lock_guard<std::mutex> lk(mutex_);
        return entries_.size();
    }

    std::pair<size_t, size_t> countByFormat() const {
        std::lock_guard<std::mutex> lk(mutex_);
        size_t clapCount = 0, vst3Count = 0;
        for (const auto& e : entries_) {
            if (e.format == PluginFormat::Clap) ++clapCount;
            else ++vst3Count;
        }
        return {clapCount, vst3Count};
    }

    bool findById(const std::string& pluginId, CatalogEntry& out) const {
        std::lock_guard<std::mutex> lk(mutex_);
        for (const auto& e : entries_) {
            if (e.pluginId == pluginId) {
                out = e;
                return true;
            }
        }
        return false;
    }

    // Tab-delimited response rows: id \t name \t vendor \t isInstrument(1/0) \t hasGui(1/0) \t format
    std::string serializeList() const {
        std::lock_guard<std::mutex> lk(mutex_);
        std::ostringstream oss;
        for (const auto& e : entries_) {
            oss << sanitizeTab(e.pluginId) << '\t'
                << sanitizeTab(e.name) << '\t'
                << sanitizeTab(e.vendor) << '\t'
                << (e.isInstrument ? '1' : '0') << '\t'
                << (e.hasGui ? '1' : '0') << '\t'
                << (e.format == PluginFormat::Vst3 ? "VST3" : "CLAP") << '\n';
        }
        return oss.str();
    }

    std::string serializePluginsArrayJson() const {
        std::lock_guard<std::mutex> lk(mutex_);
        std::ostringstream oss;
        oss << "[";
        for (size_t i = 0; i < entries_.size(); ++i) {
            const auto& e = entries_[i];
            oss << "{"
                << "\"id\":\"" << jsonEscape(e.pluginId) << "\","
                << "\"name\":\"" << jsonEscape(e.name) << "\","
                << "\"vendor\":\"" << jsonEscape(e.vendor) << "\","
                << "\"isInstrument\":" << (e.isInstrument ? "true" : "false") << ","
                << "\"hasGui\":" << (e.hasGui ? "true" : "false") << ","
                << "\"format\":\"" << (e.format == PluginFormat::Vst3 ? "VST3" : "CLAP") << "\","
                << "\"path\":\"" << jsonEscape(e.filePath) << "\""
                << "}";
            if (i + 1 < entries_.size()) oss << ",";
        }
        oss << "]";
        return oss.str();
    }

    std::string serializeJson(const std::string& hostName, bool clapEnabled, bool vst3Enabled) const {
        std::lock_guard<std::mutex> lk(mutex_);
        std::ostringstream oss;
        oss << "{\n"
            << "  \"hostName\": \"" << jsonEscape(hostName) << "\",\n"
            << "  \"osName\": \"" << jsonEscape(getOsName()) << "\",\n"
            << "  \"clapEnabled\": " << (clapEnabled ? "true" : "false") << ",\n"
            << "  \"vst3Enabled\": " << (vst3Enabled ? "true" : "false") << ",\n"
            << "  \"count\": " << entries_.size() << ",\n"
            << "  \"plugins\": [\n";
        for (size_t i = 0; i < entries_.size(); ++i) {
            const auto& e = entries_[i];
            oss << "    {"
                << "\"id\": \"" << jsonEscape(e.pluginId) << "\", "
                << "\"name\": \"" << jsonEscape(e.name) << "\", "
                << "\"vendor\": \"" << jsonEscape(e.vendor) << "\", "
                << "\"isInstrument\": " << (e.isInstrument ? "true" : "false") << ", "
                << "\"hasGui\": " << (e.hasGui ? "true" : "false") << ", "
                << "\"format\": \"" << (e.format == PluginFormat::Vst3 ? "VST3" : "CLAP") << "\", "
                << "\"path\": \"" << jsonEscape(e.filePath) << "\""
                << "}";
            if (i + 1 < entries_.size()) oss << ",";
            oss << "\n";
        }
        oss << "  ]\n}\n";
        return oss.str();
    }

private:
    mutable std::mutex mutex_;
    std::vector<CatalogEntry> entries_;
};

#if defined(_WIN32)
void registerBridgeGuiWindowClass() {
    static const wchar_t* kCls = L"IridesBridgePluginGuiWindow";
    static std::once_flag sRegFlag;
    std::call_once(sRegFlag, []() {
        WNDCLASSW wc{};
        wc.lpfnWndProc = [](HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) -> LRESULT {
            if (msg == WM_CLOSE) {
                DestroyWindow(hwnd);
                return 0;
            }
            if (msg == WM_DESTROY) {
                PostQuitMessage(0);
                return 0;
            }
            return DefWindowProcW(hwnd, msg, wp, lp);
        };
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.lpszClassName = kCls;
        wc.hCursor = LoadCursor(nullptr, IDC_ARROW);
        wc.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
        RegisterClassW(&wc);
    });
}

void openClapGuiWindowAsync(std::shared_ptr<ClapPluginNode> node, std::string title) {
    std::thread([node = std::move(node), title = std::move(title)]() {
        const HRESULT hr = OleInitialize(nullptr);
        const auto* plug = node->rawPlugin();
        const auto* gui = node->rawGuiExt();
        if (!plug || !gui || !gui->is_api_supported || !gui->is_api_supported(plug, CLAP_WINDOW_API_WIN32, false)) {
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }
        if (!gui->create || !gui->create(plug, CLAP_WINDOW_API_WIN32, false)) {
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }
        uint32_t w = 960, h = 600;
        if (gui->get_size) gui->get_size(plug, &w, &h);
        if (w < 200) w = 800;
        if (h < 150) h = 540;

        registerBridgeGuiWindowClass();
        RECT rc{0, 0, static_cast<LONG>(w), static_cast<LONG>(h)};
        AdjustWindowRect(&rc, WS_OVERLAPPEDWINDOW, FALSE);
        std::wstring wTitle = utf8ToWideStr(title + " [CLAP - IridesBridge]");
        HWND hwnd = CreateWindowExW(
            0, L"IridesBridgePluginGuiWindow", wTitle.c_str(), WS_OVERLAPPEDWINDOW | WS_VISIBLE,
            CW_USEDEFAULT, CW_USEDEFAULT, rc.right - rc.left, rc.bottom - rc.top,
            nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
        if (!hwnd) {
            if (gui->destroy) gui->destroy(plug);
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }

        clap_window_t cw{};
        cw.api = CLAP_WINDOW_API_WIN32;
        cw.win32 = hwnd;
        if (gui->set_parent) gui->set_parent(plug, &cw);
        if (gui->show) gui->show(plug);

        MSG msg{};
        while (gRunning.load() && GetMessageW(&msg, nullptr, 0, 0) > 0) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
        if (gui->hide) gui->hide(plug);
        if (gui->destroy) gui->destroy(plug);
        if (SUCCEEDED(hr)) OleUninitialize();
    }).detach();
}

class Vst3PlugFrameImpl final : public vst3abi::IPlugFrame {
public:
    explicit Vst3PlugFrameImpl(HWND hwnd) : hwnd_(hwnd) {}

    vst3abi::tresult VST3_API queryInterface(const vst3abi::TUID _iid, void** obj) override {
        if (!obj) return vst3abi::kInvalidArgument;
        if (vst3abi::uidEqual(_iid, vst3abi::kIID_FUnknown) ||
            vst3abi::uidEqual(_iid, vst3abi::kIID_IPlugFrame)) {
            addRef();
            *obj = static_cast<vst3abi::IPlugFrame*>(this);
            return vst3abi::kResultOk;
        }
        *obj = nullptr;
        return vst3abi::kNoInterface;
    }
    vst3abi::uint32 VST3_API addRef() override { return ++refCount_; }
    vst3abi::uint32 VST3_API release() override { return --refCount_; }

    vst3abi::tresult VST3_API resizeView(vst3abi::IPlugView* view, vst3abi::ViewRect* newSize) override {
        if (!view || !newSize || !hwnd_) return vst3abi::kInvalidArgument;
        const int w = std::max<int>(200, static_cast<int>(newSize->right - newSize->left));
        const int h = std::max<int>(150, static_cast<int>(newSize->bottom - newSize->top));
        RECT rc{0, 0, w, h};
        const DWORD style = static_cast<DWORD>(GetWindowLongPtrW(hwnd_, GWL_STYLE));
        AdjustWindowRect(&rc, style, FALSE);
        SetWindowPos(hwnd_, nullptr, 0, 0, rc.right - rc.left, rc.bottom - rc.top,
                     SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE);
        view->onSize(newSize);
        return vst3abi::kResultOk;
    }

private:
    std::atomic<vst3abi::uint32> refCount_{1};
    HWND hwnd_{nullptr};
};

void openVst3GuiWindowAsync(std::shared_ptr<Vst3PluginNode> node, std::string title) {
    std::thread([node = std::move(node), title = std::move(title)]() {
        const HRESULT hr = OleInitialize(nullptr);
        vst3abi::IPlugView* view = node->createEditorView();
        if (!view) {
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }
        if (view->isPlatformTypeSupported(vst3abi::kPlatformTypeHWND) != vst3abi::kResultOk) {
            view->release();
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }

        vst3abi::ViewRect vr{0, 0, 960, 600};
        if (view->getSize(&vr) != vst3abi::kResultOk) {
            vr = {0, 0, 960, 600};
        }
        LONG w = std::max<LONG>(200, static_cast<LONG>(vr.right - vr.left));
        LONG h = std::max<LONG>(150, static_cast<LONG>(vr.bottom - vr.top));

        registerBridgeGuiWindowClass();
        RECT rc{0, 0, w, h};
        AdjustWindowRect(&rc, WS_OVERLAPPEDWINDOW, FALSE);
        std::wstring wTitle = utf8ToWideStr(title + " [VST3 - IridesBridge]");
        HWND hwnd = CreateWindowExW(
            0, L"IridesBridgePluginGuiWindow", wTitle.c_str(), WS_OVERLAPPEDWINDOW | WS_VISIBLE,
            CW_USEDEFAULT, CW_USEDEFAULT, rc.right - rc.left, rc.bottom - rc.top,
            nullptr, nullptr, GetModuleHandleW(nullptr), nullptr);
        if (!hwnd) {
            view->release();
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }

        Vst3PlugFrameImpl frame(hwnd);
        view->setFrame(&frame);
        if (view->attached(hwnd, vst3abi::kPlatformTypeHWND) != vst3abi::kResultOk) {
            view->setFrame(nullptr);
            view->release();
            DestroyWindow(hwnd);
            if (SUCCEEDED(hr)) OleUninitialize();
            return;
        }

        MSG msg{};
        while (gRunning.load() && GetMessageW(&msg, nullptr, 0, 0) > 0) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }

        view->setFrame(nullptr);
        view->removed();
        view->release();
        if (SUCCEEDED(hr)) OleUninitialize();
    }).detach();
}
#endif

struct ClientSession {
    uint16_t id{0};
    PluginFormat format{PluginFormat::Clap};
    std::shared_ptr<AudioNode> node;
    std::shared_ptr<ClapPluginNode> clapNode;
    std::shared_ptr<Vst3PluginNode> vst3Node;
    std::array<float, kMaxBlockFrames> bufL{};
    std::array<float, kMaxBlockFrames> bufR{};
    MidiEventBuffer midiBuf{};
};

void handleClient(SocketHandle clientSock, const PluginCatalog& catalog, const std::string& hostName) {
#if !defined(_WIN32)
    int one = 1;
    ::setsockopt(clientSock, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));
#else
    BOOL one = TRUE;
    ::setsockopt(clientSock, IPPROTO_TCP, TCP_NODELAY, reinterpret_cast<const char*>(&one), sizeof(one));
    const HRESULT comHr = CoInitializeEx(nullptr, COINIT_MULTITHREADED);
#endif

    std::unordered_map<uint16_t, std::unique_ptr<ClientSession>> sessions;
    uint16_t nextSessionId = 1;
    std::vector<uint8_t> rxPayload;
    std::vector<uint8_t> txPayload;
    rxPayload.reserve(16384);
    txPayload.reserve(16384);

    while (gRunning.load()) {
        FrameHeader hdr{};
        if (!recvFrame(clientSock, hdr, rxPayload)) {
            break;
        }
        const auto msgType = static_cast<MsgType>(hdr.type);
        switch (msgType) {
            case MsgType::HelloReq: {
                std::ostringstream oss;
                oss << "IRIDES_BRIDGE\t" << kBridgeProtocolVersion << '\t'
                    << sanitizeTab(hostName) << '\t'
                    << catalog.count() << '\t'
                    << getOsName();
                const std::string body = oss.str();
                sendFrame(clientSock, MsgType::HelloResp, 0, body.data(), static_cast<uint32_t>(body.size()));
                break;
            }

            case MsgType::PingReq: {
                sendFrame(clientSock, MsgType::PongResp, hdr.sessionId, rxPayload.data(), static_cast<uint32_t>(rxPayload.size()));
                break;
            }

            case MsgType::ListPluginsReq: {
                const std::string body = catalog.serializeList();
                sendFrame(clientSock, MsgType::ListPluginsResp, 0, body.data(), static_cast<uint32_t>(body.size()));
                break;
            }

            case MsgType::CreateSessionReq: {
                const std::string req(reinterpret_cast<const char*>(rxPayload.data()), rxPayload.size());
                // Format: pluginId \t sampleRate \t maxFrames
                std::vector<std::string> cols;
                size_t p = 0;
                while (p <= req.size()) {
                    size_t idx = req.find('\t', p);
                    if (idx == std::string::npos) { cols.push_back(req.substr(p)); break; }
                    cols.push_back(req.substr(p, idx - p));
                    p = idx + 1;
                }
                const std::string plugId = cols.empty() ? "" : cols[0];
                const double sr = cols.size() > 1 ? std::max(8000.0, std::atof(cols[1].c_str())) : 48000.0;
                // Always prepare with kMaxBlockFrames (2048) so coalesced batches process cleanly without truncation
                const int32_t maxFr = kMaxBlockFrames;

                CatalogEntry entry{};
                if (!catalog.findById(plugId, entry)) {
                    const std::string err = "Plugin not found: " + plugId;
                    sendFrame(clientSock, MsgType::ErrorResp, 0, err.data(), static_cast<uint32_t>(err.size()));
                    break;
                }

                auto sess = std::make_unique<ClientSession>();
                sess->format = entry.format;
                std::string loadErr;

                if (entry.format == PluginFormat::Clap) {
                    auto clapNode = std::make_shared<ClapPluginNode>();
                    if (!clapNode->load(entry.filePath, entry.pluginId, &loadErr)) {
                        const std::string err = "CLAP load failed: " + loadErr;
                        sendFrame(clientSock, MsgType::ErrorResp, 0, err.data(), static_cast<uint32_t>(err.size()));
                        break;
                    }
                    clapNode->prepare(sr, maxFr);
                    sess->clapNode = clapNode;
                    sess->node = clapNode;
                } else {
                    auto vst3Node = std::make_shared<Vst3PluginNode>();
                    if (!vst3Node->load(entry.filePath, entry.vst3Cid, entry.name, entry.isInstrument, &loadErr)) {
                        const std::string err = "VST3 load failed: " + loadErr;
                        sendFrame(clientSock, MsgType::ErrorResp, 0, err.data(), static_cast<uint32_t>(err.size()));
                        break;
                    }
                    vst3Node->prepare(sr, maxFr);
                    sess->vst3Node = vst3Node;
                    sess->node = vst3Node;
                }

                const uint16_t sid = nextSessionId++;
                sess->id = sid;
                auto& node = sess->node;

                std::ostringstream oss;
                oss << "OK\t" << sid << '\t'
                    << (node->getKind() == NodeKind::Instrument ? '1' : '0') << '\t'
                    << sanitizeTab(node->getName()) << '\n';
                const int32_t pCount = std::min<int32_t>(node->getParameterCount(), 48);
                for (int32_t i = 0; i < pCount; ++i) {
                    const auto d = node->getParameterDescriptor(i);
                    const float cur = node->getParameter(d.id);
                    oss << "P\t" << d.id << '\t'
                        << d.minValue << '\t' << d.maxValue << '\t'
                        << d.defaultValue << '\t' << cur << '\t'
                        << sanitizeTab(d.group) << '\t' << sanitizeTab(d.name) << '\n';
                }

                const std::string loadedName = node->getName();
                const char* fmtLabel = (entry.format == PluginFormat::Vst3) ? "VST3" : "CLAP";
                sessions[sid] = std::move(sess);

                const std::string body = oss.str();
                emitBridgeLog("Bridge", "Session #" + std::to_string(sid) + " loaded [" + fmtLabel + "] " + loadedName + " (" + std::to_string(pCount) + " params)");
                sendFrame(clientSock, MsgType::CreateSessionResp, sid, body.data(), static_cast<uint32_t>(body.size()));
                break;
            }

            case MsgType::DestroySessionReq: {
                auto it = sessions.find(hdr.sessionId);
                if (it != sessions.end()) {
                    emitBridgeLog("Bridge", "Session #" + std::to_string(hdr.sessionId) + " closed");
                    sessions.erase(it);
                }
                sendFrame(clientSock, MsgType::DestroySessionResp, hdr.sessionId, nullptr, 0);
                break;
            }

            case MsgType::SetParamReq: {
                auto it = sessions.find(hdr.sessionId);
                if (it != sessions.end() && rxPayload.size() >= sizeof(WireSetParamPayload)) {
                    WireSetParamPayload wp{};
                    std::memcpy(&wp, rxPayload.data(), sizeof(wp));
                    it->second->node->setParameter(static_cast<int32_t>(wp.paramId), wp.value);
                }
                break;
            }

            case MsgType::OpenGuiReq: {
                auto it = sessions.find(hdr.sessionId);
                bool opened = false;
#if defined(_WIN32)
                if (it != sessions.end()) {
                    auto& sess = *it->second;
                    if (sess.format == PluginFormat::Clap && sess.clapNode && sess.clapNode->hasNativeGui()) {
                        openClapGuiWindowAsync(sess.clapNode, sess.clapNode->getName());
                        opened = true;
                    } else if (sess.format == PluginFormat::Vst3 && sess.vst3Node && sess.vst3Node->hasNativeGui()) {
                        openVst3GuiWindowAsync(sess.vst3Node, sess.vst3Node->getName());
                        opened = true;
                    }
                }
#endif
                const uint8_t okByte = opened ? 1u : 0u;
                sendFrame(clientSock, MsgType::OpenGuiResp, hdr.sessionId, &okByte, 1);
                break;
            }

            case MsgType::ProcessBlockReq: {
                auto it = sessions.find(hdr.sessionId);
                if (it == sessions.end() || rxPayload.size() < sizeof(WireProcessReqHeader)) {
                    const std::string err = "Invalid session or block";
                    sendFrame(clientSock, MsgType::ErrorResp, hdr.sessionId, err.data(), static_cast<uint32_t>(err.size()));
                    break;
                }
                const auto t0 = std::chrono::steady_clock::now();
                auto& sess = *it->second;
                WireProcessReqHeader rh{};
                std::memcpy(&rh, rxPayload.data(), sizeof(rh));
                const int32_t totalFrames = std::clamp<int32_t>(static_cast<int32_t>(rh.numFrames), 1, 16384);

                const size_t midiOffset = sizeof(rh);
                const size_t midiBytes = static_cast<size_t>(rh.midiCount) * sizeof(WireMidiEvent);
                const size_t dryOffset = midiOffset + midiBytes;
                const size_t dryBytes = rh.hasDryAudio ? (static_cast<size_t>(totalFrames) * 2 * sizeof(float)) : 0;
                const bool hasValidMidi = (rh.midiCount > 0 && rxPayload.size() >= midiOffset + midiBytes);
                const auto* evPtr = hasValidMidi
                    ? reinterpret_cast<const WireMidiEvent*>(rxPayload.data() + midiOffset)
                    : nullptr;
                const bool hasValidDry = (rh.hasDryAudio && rxPayload.size() >= dryOffset + dryBytes);
                const auto* dry = hasValidDry
                    ? reinterpret_cast<const float*>(rxPayload.data() + dryOffset)
                    : nullptr;

                const size_t audioBytes = static_cast<size_t>(totalFrames) * 2 * sizeof(float);
                txPayload.resize(sizeof(WireProcessRespHeader) + audioBytes);
                auto* outInterleaved = reinterpret_cast<float*>(txPayload.data() + sizeof(WireProcessRespHeader));

                // Process in sub-chunks of up to kMaxBlockFrames (2048) so any batch size is handled cleanly
                int32_t done = 0;
                while (done < totalFrames) {
                    const int32_t chunk = std::min<int32_t>(kMaxBlockFrames, totalFrames - done);
                    const int32_t chunkEnd = done + chunk;

                    sess.midiBuf.clear();
                    if (evPtr) {
                        for (uint16_t i = 0; i < rh.midiCount; ++i) {
                            const auto& we = evPtr[i];
                            const int32_t rawOff = std::clamp<int32_t>(static_cast<int32_t>(we.sampleOffset), 0, totalFrames - 1);
                            if (rawOff < done || rawOff >= chunkEnd) continue;
                            const int32_t off = rawOff - done;
                            const uint8_t st = we.status & 0xF0u;
                            const uint8_t ch = we.status & 0x0Fu;
                            if (st == 0x90u && we.data2 > 0) {
                                sess.midiBuf.push(MidiEvent::noteOn(off, ch, we.data1, we.data2 / 127.0f));
                            } else if (st == 0x80u || (st == 0x90u && we.data2 == 0)) {
                                sess.midiBuf.push(MidiEvent::noteOff(off, ch, we.data1, 0.0f));
                            } else if (st == 0xB0u) {
                                sess.midiBuf.push(MidiEvent::cc(off, ch, we.data1, we.data2 / 127.0f));
                            } else if (st == 0xE0u) {
                                const int v14 = static_cast<int>(we.data1) | (static_cast<int>(we.data2) << 7);
                                sess.midiBuf.push(MidiEvent::pitchBend(off, ch, (v14 - 8192) / 8192.0f));
                            }
                        }
                    }

                    if (dry) {
                        for (int32_t i = 0; i < chunk; ++i) {
                            const size_t srcIdx = static_cast<size_t>(done + i) * 2;
                            sess.bufL[static_cast<size_t>(i)] = dry[srcIdx];
                            sess.bufR[static_cast<size_t>(i)] = dry[srcIdx + 1];
                        }
                    } else {
                        std::memset(sess.bufL.data(), 0, static_cast<size_t>(chunk) * sizeof(float));
                        std::memset(sess.bufR.data(), 0, static_cast<size_t>(chunk) * sizeof(float));
                    }

                    StereoBufferView view{sess.bufL.data(), sess.bufR.data(), chunk};
                    ProcessContext ctx{};
                    ctx.sampleRate = rh.sampleRate > 8000.0f ? rh.sampleRate : 48000.0;
                    ctx.numFrames = chunk;
                    ctx.transportPlaying = rh.transportPlaying != 0;
                    ctx.midiIn = &sess.midiBuf;
                    sess.node->process(view, ctx);

                    // Sanitize non-finite outputs and clamp [-4.0f, 4.0f] before sending over wire
                    for (int32_t i = 0; i < chunk; ++i) {
                        float l = sess.bufL[static_cast<size_t>(i)];
                        float r = sess.bufR[static_cast<size_t>(i)];
                        if (!std::isfinite(l)) l = 0.0f;
                        if (!std::isfinite(r)) r = 0.0f;
                        const size_t dstIdx = static_cast<size_t>(done + i) * 2;
                        outInterleaved[dstIdx] = std::clamp(l, -4.0f, 4.0f);
                        outInterleaved[dstIdx + 1] = std::clamp(r, -4.0f, 4.0f);
                    }
                    done += chunk;
                }

                const auto t1 = std::chrono::steady_clock::now();
                WireProcessRespHeader respH{};
                respH.seq = rh.seq;
                respH.numFrames = static_cast<uint32_t>(totalFrames);
                respH.procTimeUs = static_cast<uint32_t>(
                    std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count());
                std::memcpy(txPayload.data(), &respH, sizeof(respH));

                if (!sendFrame(clientSock, MsgType::ProcessBlockResp, hdr.sessionId,
                               txPayload.data(), static_cast<uint32_t>(txPayload.size()))) {
                    sessions.clear();
                    closeSock(clientSock);
#if defined(_WIN32)
                    if (SUCCEEDED(comHr)) CoUninitialize();
#endif
                    return;
                }
                break;
            }

            default:
                break;
        }
    }

    sessions.clear();
    closeSock(clientSock);
#if defined(_WIN32)
    if (SUCCEEDED(comHr)) CoUninitialize();
#endif
}

void udpDiscoveryThread(uint16_t udpPort, uint16_t tcpPort, const PluginCatalog& catalog, const std::string& hostName) {
    SocketHandle sock = ::socket(AF_INET, SOCK_DGRAM, 0);
    if (sock == kInvalidSocket) return;

    int reuse = 1;
    ::setsockopt(sock, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&reuse), sizeof(reuse));
#if defined(_WIN32)
    DWORD timeoutMs = 500;
    ::setsockopt(sock, SOL_SOCKET, SO_RCVTIMEO, reinterpret_cast<const char*>(&timeoutMs), sizeof(timeoutMs));
#else
    struct timeval tv{0, 500000};
    ::setsockopt(sock, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
#endif

    sockaddr_in bindAddr{};
    bindAddr.sin_family = AF_INET;
    bindAddr.sin_addr.s_addr = htonl(INADDR_ANY);
    bindAddr.sin_port = htons(udpPort);
    if (::bind(sock, reinterpret_cast<sockaddr*>(&bindAddr), sizeof(bindAddr)) != 0) {
        closeSock(sock);
        return;
    }

    char buf[256];
    while (gRunning.load()) {
        sockaddr_in from{};
        socklen_t fromLen = sizeof(from);
        const int n = static_cast<int>(::recvfrom(sock, buf, sizeof(buf) - 1, 0, reinterpret_cast<sockaddr*>(&from), &fromLen));
        if (n <= 0) continue;
        buf[n] = '\0';
        if (std::strncmp(buf, "IRIDES_BRIDGE_DISCOVER", 22) == 0) {
            std::ostringstream oss;
            oss << "IRIDES_BRIDGE_HERE\t" << sanitizeTab(hostName) << '\t'
                << tcpPort << '\t' << catalog.count() << '\t'
                << getOsName();
            const std::string reply = oss.str();
            ::sendto(sock, reply.data(), static_cast<int>(reply.size()), 0, reinterpret_cast<sockaddr*>(&from), fromLen);
        }
    }
    closeSock(sock);
}

void printUsage() {
    std::cout << "IridesBridgeServer v0.4.0 (IridesWave LAN / Virtual LAN / USB-C PC Plugin Bridge)\n"
              << "Hosts both CLAP v1.2 and VST3 desktop plugins.\n\n"
              << "Usage:\n"
              << "  IridesBridgeServer [options]\n\n"
              << "Options:\n"
              << "  --port <port>        TCP bridge port (default: 24860)\n"
              << "  --udp-port <port>    UDP LAN discovery port (default: 24861)\n"
              << "  --dir <folder>       Additional CLAP plugin search directory (repeatable)\n"
              << "  --clap-dir <folder>  Alias for --dir\n"
              << "  --vst3-dir <folder>  Additional VST3 plugin search directory (repeatable)\n"
              << "  --no-clap            Disable CLAP plugin scanning & hosting\n"
              << "  --no-vst3            Disable VST3 plugin scanning & hosting\n"
              << "  --no-udp             Disable UDP broadcast auto-discovery responder\n"
              << "  --list-only          Scan plugins, print JSON catalog to stdout, and exit 0\n"
              << "  --scan-only          Scan plugins, print text summary, and exit 0\n"
              << "  -h, --help           Show this help message\n";
}

} // namespace

namespace irideswave::bridge {

struct EmbeddedBridgeHost::Impl {
    PluginCatalog catalog;
    std::string hostNameStr{getHostMachineName()};
    std::atomic<bool> running{false};
    std::atomic<uint16_t> tcpPort{kDefaultBridgeTcpPort};
    std::atomic<uint16_t> udpPort{kDefaultBridgeUdpPort};
    std::mutex lifecycleMutex;
    SocketHandle listenSock{kInvalidSocket};
    std::thread acceptThread;
    std::thread udpThread;

    void stopLocked() {
        running.store(false);
        gRunning.store(false);
        if (listenSock != kInvalidSocket) {
            closeSock(listenSock);
            listenSock = kInvalidSocket;
        }
        if (acceptThread.joinable()) {
            acceptThread.join();
        }
        if (udpThread.joinable()) {
            udpThread.join();
        }
    }
};

EmbeddedBridgeHost::EmbeddedBridgeHost() : impl_(std::make_unique<Impl>()) {}

EmbeddedBridgeHost::~EmbeddedBridgeHost() {
    stop();
}

void EmbeddedBridgeHost::setLogCallback(BridgeLogFn cb) {
    std::lock_guard<std::mutex> lk(gLogMutex);
    gLogCallback = std::move(cb);
}

void EmbeddedBridgeHost::rescanPlugins(const EmbeddedBridgeConfig& cfg) {
    ScanOptions opts{};
    opts.scanClap = cfg.scanClap;
    opts.scanVst3 = cfg.scanVst3;
    opts.extraClapDirs = cfg.extraClapDirs;
    opts.extraVst3Dirs = cfg.extraVst3Dirs;
    opts.quietStdout = true;
    impl_->catalog.scan(opts);
    const auto [cc, vc] = impl_->catalog.countByFormat();
    emitBridgeLog("Plugins", "Scanned " + std::to_string(cc + vc) + " plugins (" +
                  std::to_string(cc) + " CLAP, " + std::to_string(vc) + " VST3)");
}

bool EmbeddedBridgeHost::start(const EmbeddedBridgeConfig& cfg, std::string* outError) {
    std::lock_guard<std::mutex> lk(impl_->lifecycleMutex);
    impl_->stopLocked();

    SocketHandle sock = ::socket(AF_INET, SOCK_STREAM, 0);
    if (sock == kInvalidSocket) {
        if (outError) *outError = "Failed to create TCP listen socket";
        emitBridgeLog("Bridge", "Failed to create TCP listen socket", "error");
        return false;
    }
    int reuse = 1;
    ::setsockopt(sock, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&reuse), sizeof(reuse));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons(cfg.tcpPort);
    if (::bind(sock, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) != 0) {
        closeSock(sock);
        const std::string err = "Failed to bind TCP port " + std::to_string(cfg.tcpPort);
        if (outError) *outError = err;
        emitBridgeLog("Bridge", err, "error");
        return false;
    }
    if (::listen(sock, 16) != 0) {
        closeSock(sock);
        if (outError) *outError = "listen() failed";
        emitBridgeLog("Bridge", "TCP listen() failed", "error");
        return false;
    }

    impl_->listenSock = sock;
    impl_->tcpPort.store(cfg.tcpPort);
    impl_->udpPort.store(cfg.udpPort);
    gRunning.store(true);
    impl_->running.store(true);

    if (cfg.enableUdp) {
        impl_->udpThread = std::thread([this, udpPort = cfg.udpPort, tcpPort = cfg.tcpPort]() {
            udpDiscoveryThread(udpPort, tcpPort, impl_->catalog, impl_->hostNameStr);
        });
    }

    impl_->acceptThread = std::thread([this, sock]() {
        while (impl_->running.load() && gRunning.load()) {
            fd_set readSet;
            FD_ZERO(&readSet);
            FD_SET(sock, &readSet);
            timeval tv{0, 150000};
            const int sel = ::select(static_cast<int>(sock) + 1, &readSet, nullptr, nullptr, &tv);
            if (sel <= 0) continue;

            sockaddr_in clientAddr{};
            socklen_t clientLen = sizeof(clientAddr);
            SocketHandle clientSock = ::accept(sock, reinterpret_cast<sockaddr*>(&clientAddr), &clientLen);
            if (clientSock == kInvalidSocket) {
                if (!impl_->running.load()) break;
                continue;
            }
            char ipBuf[64]{};
            inet_ntop(AF_INET, &clientAddr.sin_addr, ipBuf, sizeof(ipBuf));
            emitBridgeLog("Bridge", std::string("Android DAW connected from ") + ipBuf);
            std::thread(handleClient, clientSock, std::cref(impl_->catalog), std::cref(impl_->hostNameStr)).detach();
        }
    });

    emitBridgeLog("Bridge", "Plugin bridge online: TCP :" + std::to_string(cfg.tcpPort) +
                  (cfg.enableUdp ? (" | UDP Discovery :" + std::to_string(cfg.udpPort)) : " | UDP Discovery: OFF"));
    return true;
}

void EmbeddedBridgeHost::stop() {
    std::lock_guard<std::mutex> lk(impl_->lifecycleMutex);
    const bool wasRunning = impl_->running.load();
    impl_->stopLocked();
    if (wasRunning) {
        emitBridgeLog("Bridge", "Plugin bridge stopped");
    }
}

bool EmbeddedBridgeHost::isRunning() const {
    return impl_->running.load();
}

uint16_t EmbeddedBridgeHost::activeTcpPort() const {
    return impl_->tcpPort.load();
}

uint16_t EmbeddedBridgeHost::activeUdpPort() const {
    return impl_->udpPort.load();
}

std::string EmbeddedBridgeHost::hostName() const {
    return impl_->hostNameStr;
}

std::pair<size_t, size_t> EmbeddedBridgeHost::pluginCounts() const {
    return impl_->catalog.countByFormat();
}

std::string EmbeddedBridgeHost::pluginsJsonArray() const {
    return impl_->catalog.serializePluginsArrayJson();
}

} // namespace irideswave::bridge

#ifndef IRIDES_BRIDGE_EMBEDDED
int main(int argc, char** argv) {
    uint16_t tcpPort = kDefaultBridgeTcpPort;
    uint16_t udpPort = kDefaultBridgeUdpPort;
    ScanOptions scanOpts{};
    bool enableUdp = true;
    bool scanOnly = false;
    bool listOnly = false;

    for (int i = 1; i < argc; ++i) {
        std::string arg = argv[i];
        if (arg == "--port" && i + 1 < argc) {
            tcpPort = static_cast<uint16_t>(std::atoi(argv[++i]));
        } else if (arg == "--udp-port" && i + 1 < argc) {
            udpPort = static_cast<uint16_t>(std::atoi(argv[++i]));
        } else if ((arg == "--dir" || arg == "--clap-dir") && i + 1 < argc) {
            scanOpts.extraClapDirs.emplace_back(argv[++i]);
        } else if (arg == "--vst3-dir" && i + 1 < argc) {
            scanOpts.extraVst3Dirs.emplace_back(argv[++i]);
        } else if (arg == "--no-clap") {
            scanOpts.scanClap = false;
        } else if (arg == "--no-vst3") {
            scanOpts.scanVst3 = false;
        } else if (arg == "--no-udp") {
            enableUdp = false;
        } else if (arg == "--list-only") {
            listOnly = true;
            scanOpts.quietStdout = true;
        } else if (arg == "--scan-only") {
            scanOnly = true;
        } else if (arg == "--help" || arg == "-h") {
            printUsage();
            return 0;
        }
    }

    std::signal(SIGINT, handleSignal);
    std::signal(SIGTERM, handleSignal);

#if defined(_WIN32)
    SetConsoleOutputCP(CP_UTF8);
    // Suppress OS "missing DLL" modal error dialogs when scanning third-party plugins
    SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOOPENFILEERRORBOX);
    const HRESULT comHr = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    WSADATA wsa{};
    if (WSAStartup(MAKEWORD(2, 2), &wsa) != 0) {
        std::cerr << "WSAStartup failed\n";
        if (SUCCEEDED(comHr)) CoUninitialize();
        return 1;
    }
#endif

    const std::string hostName = getHostMachineName();
    if (!listOnly) {
        std::cout << "============================================================\n";
        std::cout << " IridesBridgeServer v0.4.0 — PC CLAP + VST3 Plugin Bridge\n";
        std::cout << " Open Standards: CLAP v1.2 (MIT) + VST3 COM ABI\n";
        std::cout << "============================================================\n";
        std::cout << "[Host] " << hostName << " | Scanning plugins ("
                  << (scanOpts.scanClap ? "CLAP " : "")
                  << (scanOpts.scanVst3 ? "VST3" : "")
                  << ")...\n";
    }

    PluginCatalog catalog;
    catalog.scan(scanOpts);
    const auto [clapCount, vst3Count] = catalog.countByFormat();

    if (listOnly) {
        std::cout << catalog.serializeJson(hostName, scanOpts.scanClap, scanOpts.scanVst3);
        std::cout.flush();
#if defined(_WIN32)
        WSACleanup();
        if (SUCCEEDED(comHr)) CoUninitialize();
#endif
        return 0;
    }

    std::cout << "[Ready] Discovered " << catalog.count() << " plugin(s) ("
              << clapCount << " CLAP, " << vst3Count << " VST3).\n";

    if (scanOnly) {
#if defined(_WIN32)
        WSACleanup();
        if (SUCCEEDED(comHr)) CoUninitialize();
#endif
        return 0;
    }

    SocketHandle listenSock = ::socket(AF_INET, SOCK_STREAM, 0);
    if (listenSock == kInvalidSocket) {
        std::cerr << "Failed to create TCP listen socket\n";
#if defined(_WIN32)
        WSACleanup();
        if (SUCCEEDED(comHr)) CoUninitialize();
#endif
        return 1;
    }
    int reuse = 1;
    ::setsockopt(listenSock, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&reuse), sizeof(reuse));

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons(tcpPort);
    if (::bind(listenSock, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) != 0) {
        std::cerr << "Failed to bind TCP port " << tcpPort << "\n";
        closeSock(listenSock);
#if defined(_WIN32)
        WSACleanup();
        if (SUCCEEDED(comHr)) CoUninitialize();
#endif
        return 1;
    }
    if (::listen(listenSock, 16) != 0) {
        std::cerr << "listen() failed\n";
        closeSock(listenSock);
#if defined(_WIN32)
        WSACleanup();
        if (SUCCEEDED(comHr)) CoUninitialize();
#endif
        return 1;
    }

    std::thread udpThread;
    if (enableUdp) {
        udpThread = std::thread(udpDiscoveryThread, udpPort, tcpPort, std::cref(catalog), std::cref(hostName));
    }

    std::cout << "[Listening] TCP :" << tcpPort
              << (enableUdp ? (" | UDP Discovery :" + std::to_string(udpPort)) : " | UDP Discovery: OFF") << "\n";
    std::cout << "  - Wi-Fi / Virtual LAN: Open IridesWave -> Settings -> Plugins -> Scan LAN PC\n";
    std::cout << "  - USB-C Low-Latency: run `adb reverse tcp:" << tcpPort << " tcp:" << tcpPort
              << "` then connect 127.0.0.1:" << tcpPort << "\n";
    std::cout << "Press Ctrl+C to stop.\n";
    std::cout.flush();

    while (gRunning.load()) {
        sockaddr_in clientAddr{};
        socklen_t clientLen = sizeof(clientAddr);
        SocketHandle clientSock = ::accept(listenSock, reinterpret_cast<sockaddr*>(&clientAddr), &clientLen);
        if (clientSock == kInvalidSocket) {
            if (!gRunning.load()) break;
            continue;
        }
        char ipBuf[64]{};
        inet_ntop(AF_INET, &clientAddr.sin_addr, ipBuf, sizeof(ipBuf));
        std::cout << "[Connect] Tablet connected from " << ipBuf << "\n";
        std::cout.flush();
        std::thread(handleClient, clientSock, std::cref(catalog), std::cref(hostName)).detach();
    }

    closeSock(listenSock);
    if (udpThread.joinable()) udpThread.join();
#if defined(_WIN32)
    WSACleanup();
    if (SUCCEEDED(comHr)) CoUninitialize();
#endif
    return 0;
}
#endif // !IRIDES_BRIDGE_EMBEDDED
