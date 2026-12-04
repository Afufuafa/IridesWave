/**
 * IridesStudioLink — Native Single-Process Windows Tray Service for IridesWave DAW
 *
 * Pure MSVC C++17 Background Tray Service + In-Process CLAP/VST3 Plugin Bridge +
 * Native HTTP/1.1 Morandi Liquid-Glass Web Control UI & Cloud DiffSinger API Server.
 *
 * Zero script wrappers, zero packers, zero background mystery processes:
 *  - Task Manager shows only ONE process: IridesStudioLink.exe
 *  - Runs cleanly in the Windows System Tray and opens the Web Control Dashboard
 *  - One-click USB-C Direct Connect via `adb reverse` (on-demand only; 0 startup subprocesses)
 *  - Clean exit from Tray Menu or Web UI (`POST /api/shutdown`) with 0 residual processes
 *  - Native DXGI GPU detection (no nvidia-smi subprocess)
 *  - Native iphlpapi LAN / Virtual LAN / USB-C discovery (no ipconfig subprocess)
 */

#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif

#include <winsock2.h>
#include <ws2tcpip.h>
#include <iphlpapi.h>
#include <windows.h>
#include <windowsx.h>
#include <shellapi.h>
#include <dwmapi.h>
#include <dxgi.h>
#include <objbase.h>
#include <shlobj.h>

#include "BridgeHostEngine.h"

#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <deque>
#include <filesystem>
#include <fstream>
#include <iomanip>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <sstream>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#pragma comment(lib, "ws2_32.lib")
#pragma comment(lib, "iphlpapi.lib")
#pragma comment(lib, "dxgi.lib")
#pragma comment(lib, "dwmapi.lib")
#pragma comment(lib, "user32.lib")
#pragma comment(lib, "gdi32.lib")
#pragma comment(lib, "shell32.lib")
#pragma comment(lib, "ole32.lib")
#pragma comment(lib, "advapi32.lib")

namespace fs = std::filesystem;
using namespace irideswave::bridge;

namespace {

constexpr const char* kAppVersion = "0.4.3";
constexpr UINT kWmTrayIcon = WM_APP + 101;
constexpr UINT kWmRefreshUi = WM_APP + 102;
constexpr UINT kWmOpenWeb = WM_APP + 103;
constexpr UINT kIdAppIcon = 101;

// Mini service launcher card button IDs
constexpr int kBtnCopyUrl = 1001;
constexpr int kBtnUsbDirect = 1002;
constexpr int kBtnHideTray = 1003;
constexpr int kBtnQuitApp = 1004;

// Tray menu IDs
constexpr int kMenuShowCard = 2000;
constexpr int kMenuCopyUrl = 2001;
constexpr int kMenuUsbConnect = 2002;
constexpr int kMenuRescan = 2003;
constexpr int kMenuExit = 2004;

// =============================================================================
// UTF-8 / Wide String Helpers
// =============================================================================
std::wstring utf8ToWide(const std::string& s) {
    if (s.empty()) return {};
    const int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), nullptr, 0);
    if (n <= 0) return std::wstring(s.begin(), s.end());
    std::wstring w(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), w.data(), n);
    return w;
}

std::string wideToUtf8(const std::wstring& w) {
    if (w.empty()) return {};
    const int n = WideCharToMultiByte(CP_UTF8, 0, w.data(), static_cast<int>(w.size()), nullptr, 0, nullptr, nullptr);
    if (n <= 0) return {};
    std::string s(static_cast<size_t>(n), '\0');
    WideCharToMultiByte(CP_UTF8, 0, w.data(), static_cast<int>(w.size()), s.data(), n, nullptr, nullptr);
    return s;
}

std::string toLowerAscii(std::string s) {
    for (char& c : s) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return s;
}

std::string trimStr(const std::string& s) {
    size_t a = 0;
    while (a < s.size() && std::isspace(static_cast<unsigned char>(s[a]))) ++a;
    size_t b = s.size();
    while (b > a && std::isspace(static_cast<unsigned char>(s[b - 1]))) --b;
    return s.substr(a, b - a);
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

std::string nowTimeStr() {
    std::time_t t = std::time(nullptr);
    std::tm tmLocal{};
    localtime_s(&tmLocal, &t);
    char buf[16];
    std::snprintf(buf, sizeof(buf), "%02d:%02d:%02d", tmLocal.tm_hour, tmLocal.tm_min, tmLocal.tm_sec);
    return buf;
}

fs::path getExeDir() {
    wchar_t buf[MAX_PATH * 2]{};
    DWORD n = GetModuleFileNameW(nullptr, buf, static_cast<DWORD>(std::size(buf)));
    if (n == 0) return fs::current_path();
    return fs::path(std::wstring(buf, n)).parent_path();
}

std::string readFileBytes(const fs::path& p) {
    std::ifstream ifs(p, std::ios::binary);
    if (!ifs) return {};
    std::ostringstream oss;
    oss << ifs.rdbuf();
    return oss.str();
}

// =============================================================================
// Minimal Self-Contained JSON Parser (for studio_link_config.json & /api/config)
// =============================================================================
struct JsonVal {
    enum class Type { Null, Bool, Number, String, Array, Object } type{Type::Null};
    bool bVal{false};
    double nVal{0.0};
    std::string sVal;
    std::vector<JsonVal> aVal;
    std::map<std::string, JsonVal> oVal;

    bool isObject() const { return type == Type::Object; }
    bool isArray() const { return type == Type::Array; }
    bool isString() const { return type == Type::String; }
    bool isBool() const { return type == Type::Bool; }
    bool isNumber() const { return type == Type::Number; }
};

class JsonParser {
public:
    explicit JsonParser(const std::string& src) : s_(src) {}

    bool parse(JsonVal& out) {
        skipWs();
        if (!parseValue(out)) return false;
        skipWs();
        return true;
    }

private:
    const std::string& s_;
    size_t pos_{0};

    void skipWs() {
        while (pos_ < s_.size() && (s_[pos_] == ' ' || s_[pos_] == '\t' || s_[pos_] == '\r' || s_[pos_] == '\n')) {
            ++pos_;
        }
    }

    bool parseValue(JsonVal& out) {
        skipWs();
        if (pos_ >= s_.size()) return false;
        char c = s_[pos_];
        if (c == '{') return parseObject(out);
        if (c == '[') return parseArray(out);
        if (c == '"') {
            out.type = JsonVal::Type::String;
            return parseString(out.sVal);
        }
        if (c == 't' && s_.compare(pos_, 4, "true") == 0) {
            pos_ += 4;
            out.type = JsonVal::Type::Bool;
            out.bVal = true;
            return true;
        }
        if (c == 'f' && s_.compare(pos_, 5, "false") == 0) {
            pos_ += 5;
            out.type = JsonVal::Type::Bool;
            out.bVal = false;
            return true;
        }
        if (c == 'n' && s_.compare(pos_, 4, "null") == 0) {
            pos_ += 4;
            out.type = JsonVal::Type::Null;
            return true;
        }
        if (c == '-' || (c >= '0' && c <= '9')) {
            return parseNumber(out);
        }
        return false;
    }

    bool parseString(std::string& out) {
        if (pos_ >= s_.size() || s_[pos_] != '"') return false;
        ++pos_;
        out.clear();
        while (pos_ < s_.size()) {
            char c = s_[pos_++];
            if (c == '"') return true;
            if (c == '\\') {
                if (pos_ >= s_.size()) return false;
                char esc = s_[pos_++];
                switch (esc) {
                    case '"': out.push_back('"'); break;
                    case '\\': out.push_back('\\'); break;
                    case '/': out.push_back('/'); break;
                    case 'b': out.push_back('\b'); break;
                    case 'f': out.push_back('\f'); break;
                    case 'n': out.push_back('\n'); break;
                    case 'r': out.push_back('\r'); break;
                    case 't': out.push_back('\t'); break;
                    case 'u': {
                        if (pos_ + 4 > s_.size()) return false;
                        unsigned cp = 0;
                        for (int k = 0; k < 4; ++k) {
                            char h = s_[pos_++];
                            cp <<= 4;
                            if (h >= '0' && h <= '9') cp |= static_cast<unsigned>(h - '0');
                            else if (h >= 'a' && h <= 'f') cp |= static_cast<unsigned>(h - 'a' + 10);
                            else if (h >= 'A' && h <= 'F') cp |= static_cast<unsigned>(h - 'A' + 10);
                        }
                        if (cp < 0x80) {
                            out.push_back(static_cast<char>(cp));
                        } else if (cp < 0x800) {
                            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
                            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                        } else {
                            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
                            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
                            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
                        }
                        break;
                    }
                    default: out.push_back(esc); break;
                }
            } else {
                out.push_back(c);
            }
        }
        return false;
    }

    bool parseNumber(JsonVal& out) {
        size_t start = pos_;
        if (s_[pos_] == '-') ++pos_;
        while (pos_ < s_.size() && std::isdigit(static_cast<unsigned char>(s_[pos_]))) ++pos_;
        if (pos_ < s_.size() && s_[pos_] == '.') {
            ++pos_;
            while (pos_ < s_.size() && std::isdigit(static_cast<unsigned char>(s_[pos_]))) ++pos_;
        }
        if (pos_ < s_.size() && (s_[pos_] == 'e' || s_[pos_] == 'E')) {
            ++pos_;
            if (pos_ < s_.size() && (s_[pos_] == '+' || s_[pos_] == '-')) ++pos_;
            while (pos_ < s_.size() && std::isdigit(static_cast<unsigned char>(s_[pos_]))) ++pos_;
        }
        out.type = JsonVal::Type::Number;
        out.nVal = std::strtod(s_.substr(start, pos_ - start).c_str(), nullptr);
        return pos_ > start;
    }

    bool parseArray(JsonVal& out) {
        ++pos_; // '['
        out.type = JsonVal::Type::Array;
        out.aVal.clear();
        skipWs();
        if (pos_ < s_.size() && s_[pos_] == ']') { ++pos_; return true; }
        while (pos_ < s_.size()) {
            JsonVal item;
            if (!parseValue(item)) return false;
            out.aVal.push_back(std::move(item));
            skipWs();
            if (pos_ < s_.size() && s_[pos_] == ',') { ++pos_; continue; }
            if (pos_ < s_.size() && s_[pos_] == ']') { ++pos_; return true; }
            return false;
        }
        return false;
    }

    bool parseObject(JsonVal& out) {
        ++pos_; // '{'
        out.type = JsonVal::Type::Object;
        out.oVal.clear();
        skipWs();
        if (pos_ < s_.size() && s_[pos_] == '}') { ++pos_; return true; }
        while (pos_ < s_.size()) {
            skipWs();
            std::string key;
            if (!parseString(key)) return false;
            skipWs();
            if (pos_ >= s_.size() || s_[pos_] != ':') return false;
            ++pos_;
            JsonVal val;
            if (!parseValue(val)) return false;
            out.oVal[std::move(key)] = std::move(val);
            skipWs();
            if (pos_ < s_.size() && s_[pos_] == ',') { ++pos_; continue; }
            if (pos_ < s_.size() && s_[pos_] == '}') { ++pos_; return true; }
            return false;
        }
        return false;
    }
};

// =============================================================================
// Native Hardware & Network Discovery (ZERO Subprocesses!)
// =============================================================================
struct NetAddressEntry {
    std::string ip;
    std::string kind;      // "lan", "vlan", "usb"
    std::string label;
    std::string ifaceName;
};

std::string detectGpuNameNative() {
    IDXGIFactory1* factory = nullptr;
    if (FAILED(CreateDXGIFactory1(__uuidof(IDXGIFactory1), reinterpret_cast<void**>(&factory))) || !factory) {
        return {};
    }
    std::string bestName;
    SIZE_T bestVram = 0;
    for (UINT idx = 0; ; ++idx) {
        IDXGIAdapter1* adapter = nullptr;
        if (factory->EnumAdapters1(idx, &adapter) == DXGI_ERROR_NOT_FOUND) break;
        if (!adapter) continue;
        DXGI_ADAPTER_DESC1 desc{};
        if (SUCCEEDED(adapter->GetDesc1(&desc))) {
            const bool isSoftware = (desc.Flags & DXGI_ADAPTER_FLAG_SOFTWARE) != 0;
            if (!isSoftware) {
                std::string name = wideToUtf8(desc.Description);
                if (desc.DedicatedVideoMemory > bestVram || bestName.empty()) {
                    bestVram = desc.DedicatedVideoMemory;
                    bestName = name;
                }
            }
        }
        adapter->Release();
    }
    factory->Release();
    return bestName;
}

std::pair<std::string, std::string> classifyIpv4(const std::string& ip, const std::string& ifaceName) {
    const std::string low = toLowerAscii(ifaceName);
    static const char* kVlanKeywords[] = {
        "zerotier", "tailscale", "wireguard", "wintun", "wg", "tun", "tap",
        "vpn", "radmin", "hamachi", "clash", "mihomo", "easytier"
    };
    for (const char* kw : kVlanKeywords) {
        if (low.find(kw) != std::string::npos) {
            return {"vlan", ifaceName.empty() ? "Virtual LAN" : ("Virtual LAN (" + ifaceName + ")")};
        }
    }
    unsigned a = 0, b = 0, c = 0, d = 0;
    if (std::sscanf(ip.c_str(), "%u.%u.%u.%u", &a, &b, &c, &d) == 4) {
        if (a == 127) return {"usb", "USB-C (adb reverse)"};
        if (a == 100 && b >= 64 && b <= 127) {
            return {"vlan", ifaceName.empty() ? "Virtual LAN (100.x)" : ("Virtual LAN / Tailscale (" + ifaceName + ")")};
        }
        if (a == 10) {
            return {"vlan", ifaceName.empty() ? "Virtual LAN / 10.x" : ("Virtual LAN / 10.x (" + ifaceName + ")")};
        }
        if ((a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31)) {
            return {"lan", ifaceName.empty() ? "Wi-Fi / LAN" : ("LAN (" + ifaceName + ")")};
        }
    }
    return {"lan", ifaceName.empty() ? "Network" : ifaceName};
}

std::vector<NetAddressEntry> enumerateNetworkAddressesNative() {
    std::vector<NetAddressEntry> found;
    ULONG bufSize = 16384;
    std::vector<uint8_t> buf(bufSize);
    auto* addrs = reinterpret_cast<IP_ADAPTER_ADDRESSES*>(buf.data());
    DWORD ret = GetAdaptersAddresses(AF_INET, GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER,
                                     nullptr, addrs, &bufSize);
    if (ret == ERROR_BUFFER_OVERFLOW) {
        buf.resize(bufSize);
        addrs = reinterpret_cast<IP_ADAPTER_ADDRESSES*>(buf.data());
        ret = GetAdaptersAddresses(AF_INET, GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER,
                                   nullptr, addrs, &bufSize);
    }
    if (ret == NO_ERROR) {
        for (auto* cur = addrs; cur != nullptr; cur = cur->Next) {
            if (cur->OperStatus != IfOperStatusUp) continue;
            if (cur->IfType == IF_TYPE_SOFTWARE_LOOPBACK) continue;
            std::string iface = cur->FriendlyName ? wideToUtf8(cur->FriendlyName) : "";
            for (auto* uni = cur->FirstUnicastAddress; uni != nullptr; uni = uni->Next) {
                if (!uni->Address.lpSockaddr || uni->Address.lpSockaddr->sa_family != AF_INET) continue;
                auto* sin = reinterpret_cast<sockaddr_in*>(uni->Address.lpSockaddr);
                char ipStr[64]{};
                if (!inet_ntop(AF_INET, &sin->sin_addr, ipStr, sizeof(ipStr))) continue;
                std::string ip(ipStr);
                if (ip.rfind("127.", 0) == 0 || ip.rfind("169.254.", 0) == 0 || ip == "0.0.0.0") continue;
                bool dup = false;
                for (const auto& e : found) { if (e.ip == ip) { dup = true; break; } }
                if (dup) continue;
                auto [kind, label] = classifyIpv4(ip, iface);
                found.push_back({ip, kind, label, iface});
            }
        }
    }
    std::sort(found.begin(), found.end(), [](const NetAddressEntry& x, const NetAddressEntry& y) {
        int kx = (x.kind == "lan") ? 0 : 1;
        int ky = (y.kind == "lan") ? 0 : 1;
        if (kx != ky) return kx < ky;
        return x.ip < y.ip;
    });
    found.push_back({"127.0.0.1", "usb", "USB-C (adb reverse)", "Loopback"});
    return found;
}

// =============================================================================
// Real Python + ONNX Runtime Disk Probe (ZERO Subprocesses on Startup!)
// =============================================================================
struct PythonRuntimeProbe {
    std::wstring pythonExe;
    bool onnxAvailable{false};
    bool numpyAvailable{false};
    std::string providerLabel{"Unavailable (missing onnxruntime, numpy)"};
};

PythonRuntimeProbe probeLocalPythonOnDisk() {
    PythonRuntimeProbe res;
    std::vector<fs::path> candidates;

    auto addSearchRoot = [&](const wchar_t* envName, const std::wstring& rel) {
        wchar_t buf[MAX_PATH * 2]{};
        if (GetEnvironmentVariableW(envName, buf, static_cast<DWORD>(std::size(buf))) > 0) {
            fs::path root = fs::path(buf) / rel;
            std::error_code ec;
            if (fs::is_directory(root, ec)) {
                for (const auto& entry : fs::directory_iterator(root, ec)) {
                    fs::path exe = entry.path() / L"python.exe";
                    if (fs::is_regular_file(exe, ec)) candidates.push_back(exe);
                }
            }
        }
    };

    addSearchRoot(L"LOCALAPPDATA", L"Python");
    addSearchRoot(L"LOCALAPPDATA", L"Programs\\Python");
    addSearchRoot(L"APPDATA", L"uv\\python");

    for (const auto& exe : candidates) {
        std::error_code ec;
        fs::path root = exe.parent_path();
        fs::path sitePkgs = root / L"Lib" / L"site-packages";
        bool hasOrt = fs::is_directory(sitePkgs / L"onnxruntime", ec);
        bool hasNumpy = fs::is_directory(sitePkgs / L"numpy", ec);
        if (res.pythonExe.empty() || (hasOrt && hasNumpy)) {
            fs::path canon = fs::canonical(exe, ec);
            res.pythonExe = (!ec && !canon.empty()) ? canon.wstring() : exe.wstring();
            res.onnxAvailable = hasOrt;
            res.numpyAvailable = hasNumpy;
            if (hasOrt && hasNumpy) {
                bool hasCuda = fs::exists(sitePkgs / L"onnxruntime" / L"capi" / L"onnxruntime_providers_cuda.dll", ec);
                bool hasDml = fs::exists(sitePkgs / L"onnxruntime" / L"capi" / L"DirectML.dll", ec);
                res.providerLabel = hasCuda ? "CUDAExecutionProvider" : (hasDml ? "DmlExecutionProvider" : "CPUExecutionProvider");
                break;
            }
        }
    }
    if (!res.onnxAvailable || !res.numpyAvailable) {
        std::string missing;
        if (!res.onnxAvailable) missing += "onnxruntime";
        if (!res.numpyAvailable) {
            if (!missing.empty()) missing += ", ";
            missing += "numpy";
        }
        res.providerLabel = "Unavailable (missing " + missing + ")";
    }
    return res;
}

// =============================================================================
// DiffSinger Voicebank & Vocoder Scanner (Native C++17 std::filesystem)
// =============================================================================
struct VoicebankInfo {
    std::string id;
    std::string name;
    std::string path;
    bool hasPitch{false};
    bool hasVariance{false};
    std::vector<std::string> languages;
    std::string vocoderHint;
};

struct VocoderInfo {
    std::string id;
    std::string name;
    std::string path;
    int sampleRate{44100};
    int hopSize{512};
    int numMelBins{128};
    std::string melBase{"10"};
    double fileSizeMb{0.0};
};

std::string extractYamlValue(const std::string& text, const std::string& keyLower) {
    std::istringstream iss(text);
    std::string line;
    while (std::getline(iss, line)) {
        auto hashPos = line.find('#');
        if (hashPos != std::string::npos) line = line.substr(0, hashPos);
        auto colon = line.find(':');
        if (colon == std::string::npos) continue;
        std::string k = toLowerAscii(trimStr(line.substr(0, colon)));
        if (k == keyLower) {
            std::string v = trimStr(line.substr(colon + 1));
            if (v.size() >= 2 && ((v.front() == '"' && v.back() == '"') || (v.front() == '\'' && v.back() == '\''))) {
                v = v.substr(1, v.size() - 2);
            }
            return v;
        }
    }
    return {};
}

std::vector<VoicebankInfo> scanVoicebanksNative(const std::string& customDir) {
    std::vector<VoicebankInfo> out;
    std::vector<fs::path> roots;
    if (!customDir.empty()) roots.push_back(fs::path(utf8ToWide(customDir)));

    wchar_t docsPath[MAX_PATH]{};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_PERSONAL, nullptr, 0, docsPath))) {
        fs::path ouSingers = fs::path(docsPath) / L"OpenUtau" / L"Singers";
        std::error_code ec;
        if (fs::is_directory(ouSingers, ec)) roots.push_back(ouSingers);
    }

    for (const auto& root : roots) {
        std::error_code ec;
        if (!fs::is_directory(root, ec)) continue;
        for (auto it = fs::recursive_directory_iterator(root, fs::directory_options::skip_permission_denied, ec);
             it != fs::recursive_directory_iterator(); it.increment(ec)) {
            if (it.depth() > 3) { it.disable_recursion_pending(); continue; }
            if (!it->is_regular_file(ec)) continue;
            if (toLowerAscii(wideToUtf8(it->path().filename().wstring())) != "dsconfig.yaml") continue;
            fs::path dir = it->path().parent_path();
            std::string dirNameLow = toLowerAscii(wideToUtf8(dir.filename().wstring()));
            // Skip OpenUtau v2 modular sub-component folders (dsdur / dspitch / dsvariance / dsmain)
            if (dirNameLow == "dsdur" || dirNameLow == "dspitch" || dirNameLow == "dsvariance" || dirNameLow == "dsmain") {
                continue;
            }
            // If parent directory also has dsconfig.yaml, this is a submodule (not a top-level voicebank)
            if (fs::is_regular_file(dir.parent_path() / L"dsconfig.yaml", ec)) {
                continue;
            }
            std::string dirUtf8 = wideToUtf8(dir.wstring());
            bool dup = false;
            for (const auto& ex : out) { if (ex.path == dirUtf8) { dup = true; break; } }
            if (dup) continue;

            std::string yaml = readFileBytes(it->path());
            VoicebankInfo info;
            info.name = wideToUtf8(dir.filename().wstring());
            info.id = info.name;
            info.path = dirUtf8;
            info.vocoderHint = extractYamlValue(yaml, "vocoder");
            info.hasPitch = !extractYamlValue(yaml, "pitch").empty() || fs::is_directory(dir / L"dspitch", ec);
            info.hasVariance = !extractYamlValue(yaml, "variance").empty() || fs::is_directory(dir / L"dsvariance", ec);
            auto hasLang = [&](const wchar_t* fname) {
                return fs::is_regular_file(dir / fname, ec) ||
                       fs::is_regular_file(dir / L"dsdur" / fname, ec) ||
                       fs::is_regular_file(dir / L"dsmain" / fname, ec);
            };
            if (hasLang(L"dsdict-zh.yaml")) info.languages.push_back("zh");
            if (hasLang(L"dsdict-ja.yaml")) info.languages.push_back("ja");
            if (hasLang(L"dsdict-en.yaml")) info.languages.push_back("en");
            out.push_back(std::move(info));
        }
    }
    return out;
}

std::vector<VocoderInfo> scanVocodersNative(const std::string& customDir) {
    std::vector<VocoderInfo> out;
    std::vector<fs::path> roots;
    if (!customDir.empty()) roots.push_back(fs::path(utf8ToWide(customDir)));

    wchar_t docsPath[MAX_PATH]{};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_PERSONAL, nullptr, 0, docsPath))) {
        fs::path ouDeps = fs::path(docsPath) / L"OpenUtau" / L"Dependencies";
        std::error_code ec;
        if (fs::is_directory(ouDeps, ec)) roots.push_back(ouDeps);
    }

    for (const auto& root : roots) {
        std::error_code ec;
        if (!fs::is_directory(root, ec)) continue;
        for (auto it = fs::recursive_directory_iterator(root, fs::directory_options::skip_permission_denied, ec);
             it != fs::recursive_directory_iterator(); it.increment(ec)) {
            if (it.depth() > 3) { it.disable_recursion_pending(); continue; }
            if (!it->is_regular_file(ec)) continue;
            std::string fname = toLowerAscii(wideToUtf8(it->path().filename().wstring()));
            if (fname.size() <= 5 || fname.substr(fname.size() - 5) != ".onnx") continue;
            if (fname.find("acoustic") != std::string::npos || fname.find("linguistic") != std::string::npos ||
                fname.find("pitch") != std::string::npos || fname.find("variance") != std::string::npos ||
                fname.find("dur") != std::string::npos) {
                continue;
            }
            fs::path p = it->path();
            std::string pUtf8 = wideToUtf8(p.wstring());
            bool dup = false;
            for (const auto& ex : out) { if (ex.path == pUtf8) { dup = true; break; } }
            if (dup) continue;

            VocoderInfo v;
            v.path = pUtf8;
            v.name = wideToUtf8(p.parent_path().filename().wstring());
            if (v.name.empty() || toLowerAscii(v.name) == "vocoders") {
                v.name = wideToUtf8(p.stem().wstring());
            }
            v.id = v.name;
            auto sz = fs::file_size(p, ec);
            v.fileSizeMb = std::round((static_cast<double>(sz) / (1024.0 * 1024.0)) * 10.0) / 10.0;

            fs::path vcfg = p.parent_path() / L"vocoder.yaml";
            if (fs::is_regular_file(vcfg, ec)) {
                std::string y = readFileBytes(vcfg);
                std::string n = extractYamlValue(y, "name");
                if (!n.empty()) v.name = n;
                std::string sr = extractYamlValue(y, "sample_rate");
                if (!sr.empty()) v.sampleRate = std::max(8000, std::atoi(sr.c_str()));
                std::string hop = extractYamlValue(y, "hop_size");
                if (!hop.empty()) v.hopSize = std::max(64, std::atoi(hop.c_str()));
                std::string mb = extractYamlValue(y, "num_mel_bins");
                if (!mb.empty()) v.numMelBins = std::max(16, std::atoi(mb.c_str()));
                std::string base = extractYamlValue(y, "mel_base");
                if (!base.empty()) v.melBase = base;
            }
            out.push_back(std::move(v));
        }
    }
    return out;
}

// =============================================================================
// App Configuration & Shared State
// =============================================================================
struct StudioLinkConfig {
    bool pluginBridgeEnabled{true};
    bool clapEnabled{true};
    bool vst3Enabled{true};
    bool udpDiscoveryEnabled{true};
    int bridgePort{24860};
    int controlPort{24861};
    std::vector<std::string> clapDirs;
    std::vector<std::string> vst3Dirs;
    bool vocalRenderEnabled{true};
    std::string voicebanksDir;
    std::string vocodersDir;
    std::string devicePreference{"auto"};
    std::string language{"zh"};
    std::string theme{"dark"};
};

struct LogItem {
    std::string ts;
    std::string level;
    std::string source;
    std::string message;
};

struct UsbConnectResult {
    bool ok{false};
    std::vector<std::string> devices;
    int bridgePort{24860};
    int controlPort{24861};
    std::string message;
};

// Locate adb.exe on-demand (never called at startup -> 0 startup subprocesses)
std::wstring findAdbExecutable() {
    std::error_code ec;
    auto checkEnvSubpath = [&](const wchar_t* envName, const wchar_t* suffix) -> std::wstring {
        wchar_t val[1024]{};
        DWORD len = GetEnvironmentVariableW(envName, val, 1024);
        if (len > 0 && len < 1024) {
            fs::path p = fs::path(val) / suffix;
            if (fs::is_regular_file(p, ec)) return p.wstring();
        }
        return {};
    };

    if (auto p = checkEnvSubpath(L"LOCALAPPDATA", L"Android\\Sdk\\platform-tools\\adb.exe"); !p.empty()) return p;
    if (auto p = checkEnvSubpath(L"ANDROID_HOME", L"platform-tools\\adb.exe"); !p.empty()) return p;
    if (auto p = checkEnvSubpath(L"ANDROID_SDK_ROOT", L"platform-tools\\adb.exe"); !p.empty()) return p;

    wchar_t found[MAX_PATH]{};
    DWORD n = SearchPathW(nullptr, L"adb.exe", nullptr, MAX_PATH, found, nullptr);
    if (n > 0 && n < MAX_PATH) {
        return std::wstring(found, n);
    }
    return {};
}

bool runCommandCapture(
    const std::wstring& exePath,
    const std::wstring& args,
    HANDLE jobHandle,
    std::string& outOutput,
    DWORD& outExitCode,
    DWORD timeoutMs = 8000
) {
    outOutput.clear();
    outExitCode = 1;

    SECURITY_ATTRIBUTES sa{};
    sa.nLength = sizeof(sa);
    sa.bInheritHandle = TRUE;

    HANDLE hRead = nullptr;
    HANDLE hWrite = nullptr;
    if (!CreatePipe(&hRead, &hWrite, &sa, 0)) {
        return false;
    }
    SetHandleInformation(hRead, HANDLE_FLAG_INHERIT, 0);

    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW | STARTF_USESTDHANDLES;
    si.wShowWindow = SW_HIDE;
    si.hStdOutput = hWrite;
    si.hStdError = hWrite;
    si.hStdInput = nullptr;

    PROCESS_INFORMATION pi{};
    std::wstring cmd = L"\"" + exePath + L"\" " + args;
    std::vector<wchar_t> cmdBuf(cmd.begin(), cmd.end());
    cmdBuf.push_back(L'\0');

    const BOOL ok = CreateProcessW(
        nullptr,
        cmdBuf.data(),
        nullptr,
        nullptr,
        TRUE,
        CREATE_NO_WINDOW | CREATE_SUSPENDED,
        nullptr,
        nullptr,
        &si,
        &pi
    );
    CloseHandle(hWrite);

    if (!ok) {
        CloseHandle(hRead);
        return false;
    }

    if (jobHandle) {
        AssignProcessToJobObject(jobHandle, pi.hProcess);
    }
    ResumeThread(pi.hThread);

    const ULONGLONG deadline = GetTickCount64() + timeoutMs;
    char buf[1024];
    bool timedOut = false;
    for (;;) {
        DWORD avail = 0;
        if (PeekNamedPipe(hRead, nullptr, 0, nullptr, &avail, nullptr) && avail > 0) {
            DWORD got = 0;
            if (ReadFile(hRead, buf, std::min<DWORD>(avail, sizeof(buf)), &got, nullptr) && got > 0) {
                outOutput.append(buf, got);
                continue;
            }
        }
        const DWORD waitRes = WaitForSingleObject(pi.hProcess, 25);
        if (waitRes == WAIT_OBJECT_0) {
            while (PeekNamedPipe(hRead, nullptr, 0, nullptr, &avail, nullptr) && avail > 0) {
                DWORD got = 0;
                if (!ReadFile(hRead, buf, std::min<DWORD>(avail, sizeof(buf)), &got, nullptr) || got == 0) break;
                outOutput.append(buf, got);
            }
            break;
        }
        if (GetTickCount64() >= deadline) {
            TerminateProcess(pi.hProcess, 1);
            timedOut = true;
            break;
        }
    }

    if (timedOut) {
        outExitCode = 124;
    } else {
        GetExitCodeProcess(pi.hProcess, &outExitCode);
    }

    CloseHandle(hRead);
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return !timedOut;
}

class StudioLinkController {
public:
    StudioLinkController() {
        exeDir_ = getExeDir();
        studioLinkDir_ = exeDir_ / L"studio-link";
        webDir_ = studioLinkDir_ / L"web";
        configPath_ = studioLinkDir_ / L"studio_link_config.json";
        scriptPath_ = studioLinkDir_ / L"irides_studio_link.py";

        // Default vocal directories
        config_.voicebanksDir = wideToUtf8((studioLinkDir_ / L"voicebanks").wstring());
        config_.vocodersDir = wideToUtf8((studioLinkDir_ / L"vocoders").wstring());

        loadConfig();
        gpuName_ = detectGpuNameNative();
        hostName_ = bridge_.hostName();

        bridge_.setLogCallback([this](const std::string& src, const std::string& msg, const std::string& lvl) {
            addLog(src, msg, lvl);
        });

        // Create a Windows Job Object with KILL_ON_JOB_CLOSE so any on-demand render helper
        // is guaranteed by the Windows kernel to terminate if our app exits.
        jobHandle_ = CreateJobObjectW(nullptr, nullptr);
        if (jobHandle_) {
            JOBOBJECT_EXTENDED_LIMIT_INFORMATION info{};
            info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            SetInformationJobObject(jobHandle_, JobObjectExtendedLimitInformation, &info, sizeof(info));
        }
    }

    ~StudioLinkController() {
        shutdown();
        if (jobHandle_) {
            CloseHandle(jobHandle_);
            jobHandle_ = nullptr;
        }
    }

    void setUiHwnd(HWND hwnd) {
        uiHwnd_.store(hwnd);
    }

    void addLog(const std::string& source, const std::string& message, const std::string& level = "info") {
        {
            std::lock_guard<std::mutex> lk(logMutex_);
            logs_.push_back({nowTimeStr(), level, source, message});
            while (logs_.size() > 220) logs_.pop_front();
        }
        notifyUi();
    }

    void clearLogs() {
        {
            std::lock_guard<std::mutex> lk(logMutex_);
            logs_.clear();
        }
        notifyUi();
    }

    void startup(bool autoOpenBrowser = true) {
        addLog("StudioLink", std::string("IridesStudioLink v") + kAppVersion + " started (native single-process tray service)");
        if (!gpuName_.empty()) {
            addLog("Hardware", "Detected GPU: " + gpuName_);
        }
        startHttpServer();
        if (autoOpenBrowser) {
            HWND h = uiHwnd_.load();
            if (h && IsWindow(h)) {
                PostMessageW(h, kWmOpenWeb, 0, 0);
            }
        }
        rescanAll();
        if (config_.pluginBridgeEnabled) {
            startOrRestartBridge();
        }
    }

    void requestShutdownFromWeb() {
        addLog("StudioLink", "Shutdown requested via Web UI");
        HWND h = uiHwnd_.load();
        if (h && IsWindow(h)) {
            PostMessageW(h, WM_CLOSE, 0, 0);
        }
    }

    UsbConnectResult connectUsbAdb() {
        UsbConnectResult res;
        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            res.bridgePort = config_.bridgePort;
            res.controlPort = config_.controlPort;
        }

        const std::wstring adbPath = findAdbExecutable();
        if (adbPath.empty()) {
            {
                std::lock_guard<std::mutex> lk(stateMutex_);
                usbConnected_ = false;
                usbDevices_.clear();
            }
            res.ok = false;
            res.message = "未找到 adb.exe（请安装 Android SDK Platform-Tools 或将 adb 加入系统 PATH）";
            addLog("USB-C", res.message, "warn");
            return res;
        }

        std::string devOut;
        DWORD exitCode = 1;
        if (!runCommandCapture(adbPath, L"devices", jobHandle_, devOut, exitCode, 8000) || exitCode != 0) {
            {
                std::lock_guard<std::mutex> lk(stateMutex_);
                usbConnected_ = false;
                usbDevices_.clear();
            }
            res.ok = false;
            res.message = "执行 adb devices 失败（请检查 USB 驱动或 ADB 服务状态）";
            addLog("USB-C", res.message, "error");
            return res;
        }

        std::vector<std::string> readySerials;
        std::vector<std::string> unauthorizedSerials;
        std::istringstream iss(devOut);
        std::string line;
        while (std::getline(iss, line)) {
            line = trimStr(line);
            if (line.empty()) continue;
            if (line.rfind("List of devices", 0) == 0 || line.rfind("*", 0) == 0) continue;
            std::istringstream ls(line);
            std::string serial, state;
            ls >> serial >> state;
            if (serial.empty() || state.empty()) continue;
            if (state == "device") {
                readySerials.push_back(serial);
            } else if (state == "unauthorized") {
                unauthorizedSerials.push_back(serial);
            }
        }

        if (readySerials.empty()) {
            {
                std::lock_guard<std::mutex> lk(stateMutex_);
                usbConnected_ = false;
                usbDevices_.clear();
            }
            res.ok = false;
            if (!unauthorizedSerials.empty()) {
                res.message = "检测到未授权设备 (" + unauthorizedSerials[0] + ")，请在平板屏幕上点击「允许 USB 调试」后重试";
            } else {
                res.message = "未检测到已开启 USB 调试的 Android 设备（请连接 USB-C 数据线并开启开发者选项中的 USB 调试）";
            }
            addLog("USB-C", res.message, "warn");
            return res;
        }

        std::vector<std::string> forwarded;
        std::string lastErr;
        for (const auto& serial : readySerials) {
            std::wstring wSerial = utf8ToWide(serial);
            std::wstring args1 = L"-s \"" + wSerial + L"\" reverse tcp:" +
                                 std::to_wstring(res.bridgePort) + L" tcp:" + std::to_wstring(res.bridgePort);
            std::wstring args2 = L"-s \"" + wSerial + L"\" reverse tcp:" +
                                 std::to_wstring(res.controlPort) + L" tcp:" + std::to_wstring(res.controlPort);
            std::string out1, out2;
            DWORD ec1 = 1, ec2 = 1;
            bool ok1 = runCommandCapture(adbPath, args1, jobHandle_, out1, ec1, 6000) && ec1 == 0;
            bool ok2 = runCommandCapture(adbPath, args2, jobHandle_, out2, ec2, 6000) && ec2 == 0;
            if (ok1 && ok2) {
                forwarded.push_back(serial);
            } else {
                lastErr = trimStr(ok1 ? out2 : out1);
            }
        }

        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            usbConnected_ = !forwarded.empty();
            usbDevices_ = forwarded;
        }

        if (forwarded.empty()) {
            res.ok = false;
            res.message = "ADB Reverse 端口转发失败" + (lastErr.empty() ? "" : (": " + lastErr));
            addLog("USB-C", res.message, "error");
            return res;
        }

        res.ok = true;
        res.devices = forwarded;
        std::ostringstream msg;
        msg << "USB-C 直连已建立 (" << forwarded.size() << " 台设备: ";
        for (size_t i = 0; i < forwarded.size(); ++i) {
            if (i) msg << ", ";
            msg << forwarded[i];
        }
        msg << ") · 平板输入 127.0.0.1:" << res.bridgePort;
        res.message = msg.str();
        addLog("USB-C", res.message);
        return res;
    }

    static std::string buildUsbConnectJson(const UsbConnectResult& r) {
        std::ostringstream oss;
        oss << "{"
            << "\"ok\":" << (r.ok ? "true" : "false") << ","
            << "\"devices\":[";
        for (size_t i = 0; i < r.devices.size(); ++i) {
            if (i) oss << ",";
            oss << "\"" << jsonEscape(r.devices[i]) << "\"";
        }
        oss << "],"
            << "\"bridgePort\":" << r.bridgePort << ","
            << "\"controlPort\":" << r.controlPort << ","
            << "\"message\":\"" << jsonEscape(r.message) << "\""
            << "}";
        return oss.str();
    }

    void shutdown() {
        stopHttpServer();
        bridge_.stop();
    }

    void rescanAll() {
        StudioLinkConfig cfgCopy = getConfigCopy();
        EmbeddedBridgeConfig bcfg = toBridgeConfig(cfgCopy);
        bridge_.rescanPlugins(bcfg);

        auto vbs = scanVoicebanksNative(cfgCopy.voicebanksDir);
        auto vocs = scanVocodersNative(cfgCopy.vocodersDir);
        auto py = probeLocalPythonOnDisk();
        auto ips = enumerateNetworkAddressesNative();

        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            voicebanks_ = std::move(vbs);
            vocoders_ = std::move(vocs);
            pyProbe_ = std::move(py);
            ips_ = std::move(ips);
            lastScanTime_ = nowTimeStr();
        }
        notifyUi();
    }

    bool startOrRestartBridge() {
        StudioLinkConfig cfgCopy = getConfigCopy();
        std::string err;
        bool ok = bridge_.start(toBridgeConfig(cfgCopy), &err);
        notifyUi();
        return ok;
    }

    void stopBridge() {
        bridge_.stop();
        notifyUi();
    }

    void toggleBridgeFromUi() {
        bool nextEnabled = false;
        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            config_.pluginBridgeEnabled = !config_.pluginBridgeEnabled;
            nextEnabled = config_.pluginBridgeEnabled;
            saveConfigLocked();
        }
        if (nextEnabled) startOrRestartBridge();
        else stopBridge();
    }

    std::string primaryLanIp() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        for (const auto& e : ips_) {
            if (e.kind == "lan") return e.ip;
        }
        for (const auto& e : ips_) {
            if (e.kind == "vlan") return e.ip;
        }
        return "127.0.0.1";
    }

    int controlPort() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return config_.controlPort;
    }

    int bridgePort() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return config_.bridgePort;
    }

    bool isBridgeRunning() const {
        return bridge_.isRunning();
    }

    std::pair<size_t, size_t> pluginCounts() const {
        return bridge_.pluginCounts();
    }

    std::string gpuName() const { return gpuName_; }
    std::string hostName() const { return hostName_; }

    std::vector<NetAddressEntry> ipsCopy() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return ips_;
    }

    std::pair<size_t, size_t> vocalCounts() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return {voicebanks_.size(), vocoders_.size()};
    }

    std::string vocalProviderLabel() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return pyProbe_.providerLabel;
    }

    std::wstring formattedLogText() const {
        std::lock_guard<std::mutex> lk(logMutex_);
        std::ostringstream oss;
        for (const auto& l : logs_) {
            oss << "[" << l.ts << "] [" << l.source << "] " << l.message << "\r\n";
        }
        return utf8ToWide(oss.str());
    }

    std::string buildStatusJson() const {
        StudioLinkConfig cfg;
        std::vector<NetAddressEntry> ips;
        std::vector<VoicebankInfo> vbs;
        std::vector<VocoderInfo> vocs;
        PythonRuntimeProbe py;
        std::string lastScan;
        bool usbConnected = false;
        std::vector<std::string> usbDevices;
        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            cfg = config_;
            ips = ips_;
            vbs = voicebanks_;
            vocs = vocoders_;
            py = pyProbe_;
            lastScan = lastScanTime_;
            usbConnected = usbConnected_;
            usbDevices = usbDevices_;
        }
        auto [clapCount, vst3Count] = bridge_.pluginCounts();
        const std::string pluginsArr = bridge_.pluginsJsonArray();
        const bool running = bridge_.isRunning();
        const DWORD pid = GetCurrentProcessId();

        std::vector<LogItem> logsCopy;
        {
            std::lock_guard<std::mutex> lk(logMutex_);
            logsCopy.assign(logs_.begin(), logs_.end());
        }

        std::ostringstream oss;
        oss << "{"
            << "\"appName\":\"IridesStudioLink\","
            << "\"version\":\"" << kAppVersion << "\","
            << "\"hostName\":\"" << jsonEscape(hostName_) << "\","
            << "\"osName\":\"Windows\","
            << "\"gpuName\":\"" << jsonEscape(gpuName_) << "\","
            << "\"bridgePort\":" << cfg.bridgePort << ","
            << "\"controlPort\":" << cfg.controlPort << ","
            << "\"ips\":[";
        for (size_t i = 0; i < ips.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"ip\":\"" << jsonEscape(ips[i].ip) << "\","
                << "\"kind\":\"" << jsonEscape(ips[i].kind) << "\","
                << "\"label\":\"" << jsonEscape(ips[i].label) << "\","
                << "\"interface\":\"" << jsonEscape(ips[i].ifaceName) << "\"}";
        }
        oss << "],"
            << "\"usbConnected\":" << (usbConnected ? "true" : "false") << ","
            << "\"usbDevices\":[";
        for (size_t i = 0; i < usbDevices.size(); ++i) {
            if (i) oss << ",";
            oss << "\"" << jsonEscape(usbDevices[i]) << "\"";
        }
        oss << "],"
            << "\"bridgeBinaryFound\":true,"
            << "\"bridgeBinaryPath\":\"in-process\","
            << "\"pluginBridgeEnabled\":" << (cfg.pluginBridgeEnabled ? "true" : "false") << ","
            << "\"pluginBridgeRunning\":" << (running ? "true" : "false") << ","
            << "\"pluginBridgePid\":" << (running ? std::to_string(pid) : "null") << ","
            << "\"clapEnabled\":" << (cfg.clapEnabled ? "true" : "false") << ","
            << "\"vst3Enabled\":" << (cfg.vst3Enabled ? "true" : "false") << ","
            << "\"udpDiscoveryEnabled\":" << (cfg.udpDiscoveryEnabled ? "true" : "false") << ","
            << "\"clapDirs\":[";
        for (size_t i = 0; i < cfg.clapDirs.size(); ++i) {
            if (i) oss << ",";
            oss << "\"" << jsonEscape(cfg.clapDirs[i]) << "\"";
        }
        oss << "],\"vst3Dirs\":[";
        for (size_t i = 0; i < cfg.vst3Dirs.size(); ++i) {
            if (i) oss << ",";
            oss << "\"" << jsonEscape(cfg.vst3Dirs[i]) << "\"";
        }
        oss << "],"
            << "\"vocalRenderEnabled\":" << (cfg.vocalRenderEnabled ? "true" : "false") << ","
            << "\"voicebanksDir\":\"" << jsonEscape(cfg.voicebanksDir) << "\","
            << "\"vocodersDir\":\"" << jsonEscape(cfg.vocodersDir) << "\","
            << "\"devicePreference\":\"" << jsonEscape(cfg.devicePreference) << "\","
            << "\"language\":\"" << jsonEscape(cfg.language) << "\","
            << "\"theme\":\"" << jsonEscape(cfg.theme) << "\","
            << "\"onnxAvailable\":" << (py.onnxAvailable ? "true" : "false") << ","
            << "\"numpyAvailable\":" << (py.numpyAvailable ? "true" : "false") << ","
            << "\"vocalProvider\":\"" << jsonEscape(py.providerLabel) << "\","
            << "\"lastScanTime\":\"" << jsonEscape(lastScan) << "\","
            << "\"stats\":{"
            << "\"clapCount\":" << clapCount << ","
            << "\"vst3Count\":" << vst3Count << ","
            << "\"totalPlugins\":" << (clapCount + vst3Count) << ","
            << "\"voicebankCount\":" << vbs.size() << ","
            << "\"vocoderCount\":" << vocs.size()
            << "},"
            << "\"plugins\":" << pluginsArr << ","
            << "\"voicebanks\":[";
        for (size_t i = 0; i < vbs.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"id\":\"" << jsonEscape(vbs[i].id) << "\","
                << "\"name\":\"" << jsonEscape(vbs[i].name) << "\","
                << "\"path\":\"" << jsonEscape(vbs[i].path) << "\","
                << "\"hasPitch\":" << (vbs[i].hasPitch ? "true" : "false") << ","
                << "\"hasVariance\":" << (vbs[i].hasVariance ? "true" : "false") << ","
                << "\"vocoderHint\":\"" << jsonEscape(vbs[i].vocoderHint) << "\","
                << "\"languages\":[";
            for (size_t j = 0; j < vbs[i].languages.size(); ++j) {
                if (j) oss << ",";
                oss << "\"" << jsonEscape(vbs[i].languages[j]) << "\"";
            }
            oss << "]}";
        }
        oss << "],\"vocoders\":[";
        for (size_t i = 0; i < vocs.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"id\":\"" << jsonEscape(vocs[i].id) << "\","
                << "\"name\":\"" << jsonEscape(vocs[i].name) << "\","
                << "\"path\":\"" << jsonEscape(vocs[i].path) << "\","
                << "\"sampleRate\":" << vocs[i].sampleRate << ","
                << "\"hopSize\":" << vocs[i].hopSize << ","
                << "\"numMelBins\":" << vocs[i].numMelBins << ","
                << "\"melBase\":\"" << jsonEscape(vocs[i].melBase) << "\","
                << "\"fileSizeMb\":" << vocs[i].fileSizeMb << "}";
        }
        oss << "],\"logs\":[";
        for (size_t i = 0; i < logsCopy.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"ts\":\"" << jsonEscape(logsCopy[i].ts) << "\","
                << "\"level\":\"" << jsonEscape(logsCopy[i].level) << "\","
                << "\"source\":\"" << jsonEscape(logsCopy[i].source) << "\","
                << "\"message\":\"" << jsonEscape(logsCopy[i].message) << "\"}";
        }
        oss << "]}";
        return oss.str();
    }

    std::string buildVocalVoicebanksJson() const {
        StudioLinkConfig cfg;
        std::vector<VoicebankInfo> vbs;
        std::vector<VocoderInfo> vocs;
        PythonRuntimeProbe py;
        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            cfg = config_;
            vbs = voicebanks_;
            vocs = vocoders_;
            py = pyProbe_;
        }
        std::ostringstream oss;
        oss << "{\"voicebanks\":[";
        for (size_t i = 0; i < vbs.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"id\":\"" << jsonEscape(vbs[i].id) << "\",\"name\":\"" << jsonEscape(vbs[i].name)
                << "\",\"path\":\"" << jsonEscape(vbs[i].path) << "\"}";
        }
        oss << "],\"vocoders\":[";
        for (size_t i = 0; i < vocs.size(); ++i) {
            if (i) oss << ",";
            oss << "{\"id\":\"" << jsonEscape(vocs[i].id) << "\",\"name\":\"" << jsonEscape(vocs[i].name)
                << "\",\"sampleRate\":" << vocs[i].sampleRate << "}";
        }
        oss << "],\"vocalRenderEnabled\":" << (cfg.vocalRenderEnabled ? "true" : "false")
            << ",\"vocalProvider\":\"" << jsonEscape(py.providerLabel) << "\""
            << ",\"onnxAvailable\":" << (py.onnxAvailable ? "true" : "false") << "}";
        return oss.str();
    }

    std::string applyConfigPatchJson(const std::string& body) {
        JsonVal root;
        JsonParser parser(body);
        if (!parser.parse(root) || !root.isObject()) {
            return buildStatusJson();
        }
        bool needBridgeSync = false;
        bool needPluginScan = false;
        bool needVocalScan = false;

        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            auto getBool = [&](const char* k, bool& field, bool trigBridge, bool trigPlugin) {
                auto it = root.oVal.find(k);
                if (it != root.oVal.end() && it->second.isBool() && field != it->second.bVal) {
                    field = it->second.bVal;
                    if (trigBridge) needBridgeSync = true;
                    if (trigPlugin) needPluginScan = true;
                }
            };
            getBool("pluginBridgeEnabled", config_.pluginBridgeEnabled, true, false);
            getBool("clapEnabled", config_.clapEnabled, true, true);
            getBool("vst3Enabled", config_.vst3Enabled, true, true);
            getBool("udpDiscoveryEnabled", config_.udpDiscoveryEnabled, true, false);
            getBool("vocalRenderEnabled", config_.vocalRenderEnabled, false, false);

            if (auto it = root.oVal.find("bridgePort"); it != root.oVal.end() && it->second.isNumber()) {
                int p = std::clamp(static_cast<int>(it->second.nVal), 1024, 65534);
                if (p != config_.bridgePort) {
                    config_.bridgePort = p;
                    needBridgeSync = true;
                }
            }
            auto getDirList = [&](const char* k, std::vector<std::string>& field) {
                auto it = root.oVal.find(k);
                if (it == root.oVal.end()) return;
                std::vector<std::string> next;
                if (it->second.isArray()) {
                    for (const auto& item : it->second.aVal) {
                        if (item.isString()) {
                            std::string t = trimStr(item.sVal);
                            if (!t.empty()) next.push_back(t);
                        }
                    }
                } else if (it->second.isString()) {
                    std::istringstream iss(it->second.sVal);
                    std::string line;
                    while (std::getline(iss, line)) {
                        std::string t = trimStr(line);
                        if (!t.empty()) next.push_back(t);
                    }
                }
                if (next != field) {
                    field = std::move(next);
                    needPluginScan = true;
                    needBridgeSync = true;
                }
            };
            getDirList("clapDirs", config_.clapDirs);
            getDirList("vst3Dirs", config_.vst3Dirs);

            auto getStr = [&](const char* k, std::string& field, bool trigVocal) {
                auto it = root.oVal.find(k);
                if (it != root.oVal.end() && it->second.isString()) {
                    std::string v = trimStr(it->second.sVal);
                    if (v != field) {
                        field = v;
                        if (trigVocal) needVocalScan = true;
                    }
                }
            };
            getStr("voicebanksDir", config_.voicebanksDir, true);
            getStr("vocodersDir", config_.vocodersDir, true);
            getStr("devicePreference", config_.devicePreference, false);
            getStr("language", config_.language, false);
            getStr("theme", config_.theme, false);

            saveConfigLocked();
        }

        if (needPluginScan || needVocalScan) rescanAll();
        if (needBridgeSync) {
            if (getConfigCopy().pluginBridgeEnabled) startOrRestartBridge();
            else stopBridge();
        }
        notifyUi();
        return buildStatusJson();
    }

    // On-demand Cloud DiffSinger vocal render (spawns helper ONLY when requested & available)
    struct VocalRenderResult {
        int httpStatus{503};
        std::string contentType{"application/json; charset=utf-8"};
        std::string body;
        int sampleRate{44100};
        std::string provider;
        std::string summary;
    };

    VocalRenderResult handleVocalRender(const std::string& jsonBody) {
        VocalRenderResult res;
        StudioLinkConfig cfg;
        PythonRuntimeProbe py;
        {
            std::lock_guard<std::mutex> lk(stateMutex_);
            cfg = config_;
            py = pyProbe_;
        }
        if (!cfg.vocalRenderEnabled) {
            res.httpStatus = 503;
            res.body = "{\"error\":\"Cloud DiffSinger vocal renderer is disabled\"}";
            return res;
        }
        if (!py.onnxAvailable || !py.numpyAvailable || py.pythonExe.empty() || !fs::is_regular_file(scriptPath_)) {
            res.httpStatus = 503;
            res.body = "{\"error\":\"onnxruntime/numpy not installed on PC Studio Link. Run: pip install onnxruntime-gpu numpy pyyaml\"}";
            return res;
        }

        // Write payload to local studio-link/.render_tmp (avoids %TEMP% permission/AV restrictions)
        std::error_code dirEc;
        fs::path tmpDir = studioLinkDir_ / L".render_tmp";
        fs::create_directories(tmpDir, dirEc);
        static std::atomic<uint64_t> renderSeq{0};
        std::wstring stem = L"irides_vocal_" + std::to_wstring(GetTickCount64()) + L"_" +
                            std::to_wstring(++renderSeq);
        fs::path inJson = tmpDir / (stem + L".json");
        fs::path outPcm = tmpDir / (stem + L".pcm");
        fs::path outMeta = tmpDir / (stem + L".meta");

        {
            std::ofstream ofs(inJson, std::ios::binary);
            if (!ofs) {
                res.httpStatus = 500;
                res.body = "{\"error\":\"Failed to write vocal render payload file\"}";
                return res;
            }
            ofs.write(jsonBody.data(), static_cast<std::streamsize>(jsonBody.size()));
        }

        std::wstring args = L"-X utf8 \"" + scriptPath_.wstring() +
                            L"\" --render-once \"" + inJson.wstring() + L"\" \"" + outPcm.wstring() +
                            L"\" \"" + outMeta.wstring() + L"\"";

        std::string workerOut;
        DWORD exitCode = 1;
        const bool finished = runCommandCapture(py.pythonExe, args, jobHandle_, workerOut, exitCode, 120000);
        if (!finished && exitCode == 124) {
            res.httpStatus = 504;
            res.body = "{\"error\":\"DiffSinger render timed out\"}";
        } else if (finished && exitCode == 0 && fs::is_regular_file(outPcm)) {
            res.httpStatus = 200;
            res.contentType = "application/octet-stream";
            res.body = readFileBytes(outPcm);
            std::string meta = readFileBytes(outMeta);
            JsonVal mv;
            JsonParser mp(meta);
            if (mp.parse(mv) && mv.isObject()) {
                if (auto it = mv.oVal.find("sampleRate"); it != mv.oVal.end() && it->second.isNumber())
                    res.sampleRate = static_cast<int>(it->second.nVal);
                if (auto it = mv.oVal.find("provider"); it != mv.oVal.end() && it->second.isString())
                    res.provider = it->second.sVal;
                if (auto it = mv.oVal.find("summary"); it != mv.oVal.end() && it->second.isString())
                    res.summary = it->second.sVal;
            }
            addLog("DiffSinger", "Rendered phrase (" + std::to_string(res.body.size()) + " bytes, " + res.provider + ")");
        } else {
            std::string errMeta = readFileBytes(outMeta);
            if (workerOut.size() > 600) workerOut = workerOut.substr(workerOut.size() - 600);
            addLog("DiffSinger", "Worker failed (finished=" + std::to_string(finished ? 1 : 0) +
                   ", exit=" + std::to_string(exitCode) + "): " +
                   (errMeta.empty() ? workerOut : errMeta), "error");
            res.httpStatus = 500;
            if (!errMeta.empty()) {
                res.body = errMeta;
            } else {
                res.body = "{\"error\":\"DiffSinger worker exit=" + std::to_string(exitCode) +
                           ": " + jsonEscape(workerOut) + "\"}";
            }
        }

        std::error_code ec;
        fs::remove(inJson, ec);
        fs::remove(outPcm, ec);
        fs::remove(outMeta, ec);
        return res;
    }

private:
    fs::path exeDir_;
    fs::path studioLinkDir_;
    fs::path webDir_;
    fs::path configPath_;
    fs::path scriptPath_;

    EmbeddedBridgeHost bridge_;
    std::string gpuName_;
    std::string hostName_;
    HANDLE jobHandle_{nullptr};

    mutable std::mutex stateMutex_;
    StudioLinkConfig config_;
    std::vector<NetAddressEntry> ips_;
    std::vector<VoicebankInfo> voicebanks_;
    std::vector<VocoderInfo> vocoders_;
    PythonRuntimeProbe pyProbe_;
    std::string lastScanTime_;
    bool usbConnected_{false};
    std::vector<std::string> usbDevices_;

    mutable std::mutex logMutex_;
    std::deque<LogItem> logs_;
    std::atomic<HWND> uiHwnd_{nullptr};

    // In-process HTTP/1.1 Control Server
    std::atomic<bool> httpRunning_{false};
    SOCKET httpSock_{INVALID_SOCKET};
    std::thread httpThread_;

    void notifyUi() {
        HWND h = uiHwnd_.load();
        if (h && IsWindow(h)) {
            PostMessageW(h, kWmRefreshUi, 0, 0);
        }
    }

    StudioLinkConfig getConfigCopy() const {
        std::lock_guard<std::mutex> lk(stateMutex_);
        return config_;
    }

    static EmbeddedBridgeConfig toBridgeConfig(const StudioLinkConfig& c) {
        EmbeddedBridgeConfig b{};
        b.tcpPort = static_cast<uint16_t>(c.bridgePort);
        b.udpPort = static_cast<uint16_t>(c.bridgePort + 1);
        b.enableUdp = c.udpDiscoveryEnabled;
        b.scanClap = c.clapEnabled;
        b.scanVst3 = c.vst3Enabled;
        b.extraClapDirs = c.clapDirs;
        b.extraVst3Dirs = c.vst3Dirs;
        return b;
    }

    void loadConfig() {
        std::string txt = readFileBytes(configPath_);
        if (txt.empty()) return;
        JsonVal root;
        JsonParser p(txt);
        if (!p.parse(root) || !root.isObject()) return;
        auto rdBool = [&](const char* k, bool& dst) {
            if (auto it = root.oVal.find(k); it != root.oVal.end() && it->second.isBool()) dst = it->second.bVal;
        };
        auto rdInt = [&](const char* k, int& dst) {
            if (auto it = root.oVal.find(k); it != root.oVal.end() && it->second.isNumber()) dst = static_cast<int>(it->second.nVal);
        };
        auto rdStr = [&](const char* k, std::string& dst) {
            if (auto it = root.oVal.find(k); it != root.oVal.end() && it->second.isString()) dst = it->second.sVal;
        };
        auto rdVec = [&](const char* k, std::vector<std::string>& dst) {
            if (auto it = root.oVal.find(k); it != root.oVal.end() && it->second.isArray()) {
                dst.clear();
                for (const auto& item : it->second.aVal) {
                    if (item.isString() && !item.sVal.empty()) dst.push_back(item.sVal);
                }
            }
        };
        rdBool("pluginBridgeEnabled", config_.pluginBridgeEnabled);
        rdBool("clapEnabled", config_.clapEnabled);
        rdBool("vst3Enabled", config_.vst3Enabled);
        rdBool("udpDiscoveryEnabled", config_.udpDiscoveryEnabled);
        rdInt("bridgePort", config_.bridgePort);
        rdInt("controlPort", config_.controlPort);
        rdVec("clapDirs", config_.clapDirs);
        rdVec("vst3Dirs", config_.vst3Dirs);
        rdBool("vocalRenderEnabled", config_.vocalRenderEnabled);
        rdStr("voicebanksDir", config_.voicebanksDir);
        rdStr("vocodersDir", config_.vocodersDir);
        rdStr("devicePreference", config_.devicePreference);
        rdStr("language", config_.language);
        rdStr("theme", config_.theme);
    }

    void saveConfigLocked() {
        std::error_code ec;
        fs::create_directories(configPath_.parent_path(), ec);
        std::ostringstream oss;
        oss << "{\n"
            << "  \"pluginBridgeEnabled\": " << (config_.pluginBridgeEnabled ? "true" : "false") << ",\n"
            << "  \"clapEnabled\": " << (config_.clapEnabled ? "true" : "false") << ",\n"
            << "  \"vst3Enabled\": " << (config_.vst3Enabled ? "true" : "false") << ",\n"
            << "  \"udpDiscoveryEnabled\": " << (config_.udpDiscoveryEnabled ? "true" : "false") << ",\n"
            << "  \"bridgePort\": " << config_.bridgePort << ",\n"
            << "  \"controlPort\": " << config_.controlPort << ",\n"
            << "  \"clapDirs\": [";
        for (size_t i = 0; i < config_.clapDirs.size(); ++i) {
            if (i) oss << ", ";
            oss << "\"" << jsonEscape(config_.clapDirs[i]) << "\"";
        }
        oss << "],\n  \"vst3Dirs\": [";
        for (size_t i = 0; i < config_.vst3Dirs.size(); ++i) {
            if (i) oss << ", ";
            oss << "\"" << jsonEscape(config_.vst3Dirs[i]) << "\"";
        }
        oss << "],\n"
            << "  \"vocalRenderEnabled\": " << (config_.vocalRenderEnabled ? "true" : "false") << ",\n"
            << "  \"voicebanksDir\": \"" << jsonEscape(config_.voicebanksDir) << "\",\n"
            << "  \"vocodersDir\": \"" << jsonEscape(config_.vocodersDir) << "\",\n"
            << "  \"devicePreference\": \"" << jsonEscape(config_.devicePreference) << "\",\n"
            << "  \"language\": \"" << jsonEscape(config_.language) << "\",\n"
            << "  \"theme\": \"" << jsonEscape(config_.theme) << "\"\n"
            << "}\n";
        std::ofstream ofs(configPath_, std::ios::binary | std::ios::trunc);
        const std::string data = oss.str();
        ofs.write(data.data(), static_cast<std::streamsize>(data.size()));
    }

    void startHttpServer() {
        int port = controlPort();
        SOCKET s = ::socket(AF_INET, SOCK_STREAM, 0);
        if (s == INVALID_SOCKET) {
            addLog("HTTP", "Failed to create HTTP socket", "error");
            return;
        }
        int reuse = 1;
        ::setsockopt(s, SOL_SOCKET, SO_REUSEADDR, reinterpret_cast<const char*>(&reuse), sizeof(reuse));
        sockaddr_in addr{};
        addr.sin_family = AF_INET;
        addr.sin_addr.s_addr = htonl(INADDR_ANY);
        addr.sin_port = htons(static_cast<u_short>(port));
        if (::bind(s, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) != 0 || ::listen(s, 32) != 0) {
            closesocket(s);
            addLog("HTTP", "Failed to bind HTTP control port " + std::to_string(port), "error");
            return;
        }
        httpSock_ = s;
        httpRunning_.store(true);
        addLog("HTTP", "Morandi Web Dashboard & API ready: http://127.0.0.1:" + std::to_string(port));

        httpThread_ = std::thread([this, s]() {
            while (httpRunning_.load()) {
                fd_set rfds;
                FD_ZERO(&rfds);
                FD_SET(s, &rfds);
                timeval tv{0, 150000};
                if (::select(static_cast<int>(s) + 1, &rfds, nullptr, nullptr, &tv) <= 0) continue;
                SOCKET cli = ::accept(s, nullptr, nullptr);
                if (cli == INVALID_SOCKET) continue;
                std::thread(&StudioLinkController::handleHttpClient, this, cli).detach();
            }
        });
    }

    void stopHttpServer() {
        httpRunning_.store(false);
        if (httpSock_ != INVALID_SOCKET) {
            closesocket(httpSock_);
            httpSock_ = INVALID_SOCKET;
        }
        if (httpThread_.joinable()) httpThread_.join();
    }

    static void sendHttpResponse(SOCKET cli, int status, const char* statusText,
                                 const std::string& contentType, const std::string& body,
                                 const std::vector<std::pair<std::string, std::string>>& extraHeaders = {}) {
        std::ostringstream oss;
        oss << "HTTP/1.1 " << status << " " << statusText << "\r\n"
            << "Access-Control-Allow-Origin: *\r\n"
            << "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
            << "Access-Control-Allow-Headers: Content-Type, Accept\r\n"
            << "Content-Type: " << contentType << "\r\n"
            << "Content-Length: " << body.size() << "\r\n"
            << "Cache-Control: no-store\r\n"
            << "Connection: close\r\n";
        for (const auto& [k, v] : extraHeaders) {
            oss << k << ": " << v << "\r\n";
        }
        oss << "\r\n";
        std::string hdr = oss.str();
        ::send(cli, hdr.data(), static_cast<int>(hdr.size()), 0);
        size_t sent = 0;
        while (sent < body.size()) {
            int n = ::send(cli, body.data() + sent, static_cast<int>(std::min<size_t>(body.size() - sent, 65536)), 0);
            if (n <= 0) break;
            sent += static_cast<size_t>(n);
        }
    }

    void handleHttpClient(SOCKET cli) {
        DWORD timeoutMs = 5000;
        ::setsockopt(cli, SOL_SOCKET, SO_RCVTIMEO, reinterpret_cast<const char*>(&timeoutMs), sizeof(timeoutMs));

        std::string req;
        char buf[4096];
        size_t headerEnd = std::string::npos;
        size_t contentLength = 0;

        while (req.size() < 32 * 1024 * 1024) {
            int n = ::recv(cli, buf, sizeof(buf), 0);
            if (n <= 0) break;
            req.append(buf, static_cast<size_t>(n));
            if (headerEnd == std::string::npos) {
                headerEnd = req.find("\r\n\r\n");
                if (headerEnd != std::string::npos) {
                    std::string hdrs = req.substr(0, headerEnd);
                    std::istringstream iss(hdrs);
                    std::string line;
                    while (std::getline(iss, line)) {
                        if (toLowerAscii(line).rfind("content-length:", 0) == 0) {
                            contentLength = static_cast<size_t>(std::strtoull(line.c_str() + 15, nullptr, 10));
                        }
                    }
                    if (req.size() >= headerEnd + 4 + contentLength) break;
                }
            } else if (req.size() >= headerEnd + 4 + contentLength) {
                break;
            }
        }

        if (headerEnd == std::string::npos) {
            closesocket(cli);
            return;
        }

        std::string firstLine = req.substr(0, req.find("\r\n"));
        std::istringstream fl(firstLine);
        std::string method, fullPath;
        fl >> method >> fullPath;
        std::string path = fullPath;
        if (auto q = path.find('?'); q != std::string::npos) path = path.substr(0, q);
        std::string body = (req.size() > headerEnd + 4) ? req.substr(headerEnd + 4, contentLength) : "";

        if (method == "OPTIONS") {
            sendHttpResponse(cli, 204, "No Content", "text/plain", "");
        } else if (method == "GET") {
            if (path == "/api/status") {
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", buildStatusJson());
            } else if (path == "/api/vocal/voicebanks") {
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", buildVocalVoicebanksJson());
            } else if (path == "/favicon.ico") {
                const std::string svg =
                    "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 64 64\">"
                    "<rect width=\"64\" height=\"64\" rx=\"16\" fill=\"#1E1E22\"/>"
                    "<path d=\"M12 38 C20 18, 28 48, 36 26 C42 12, 48 44, 54 28\" "
                    "stroke=\"#879ED1\" stroke-width=\"5\" stroke-linecap=\"round\" fill=\"none\"/></svg>";
                sendHttpResponse(cli, 200, "OK", "image/svg+xml", svg);
            } else {
                std::string rel = (path == "/" || path == "/index.html") ? "index.html" : path.substr(1);
                if (rel.find("..") != std::string::npos || rel.find('/') != std::string::npos || rel.find('\\') != std::string::npos) {
                    sendHttpResponse(cli, 404, "Not Found", "application/json", "{\"error\":\"Not found\"}");
                } else {
                    fs::path fp = webDir_ / utf8ToWide(rel);
                    std::error_code ec;
                    if (!fs::is_regular_file(fp, ec)) {
                        sendHttpResponse(cli, 404, "Not Found", "application/json", "{\"error\":\"Not found\"}");
                    } else {
                        std::string ctype = "application/octet-stream";
                        std::string low = toLowerAscii(rel);
                        auto endsWith = [&](const char* ext) {
                            const size_t elen = std::strlen(ext);
                            return low.size() >= elen && low.compare(low.size() - elen, elen, ext) == 0;
                        };
                        if (endsWith(".html")) ctype = "text/html; charset=utf-8";
                        else if (endsWith(".css")) ctype = "text/css; charset=utf-8";
                        else if (endsWith(".js")) ctype = "application/javascript; charset=utf-8";
                        else if (endsWith(".png")) ctype = "image/png";
                        else if (endsWith(".svg")) ctype = "image/svg+xml";
                        else if (endsWith(".ico")) ctype = "image/x-icon";
                        else if (endsWith(".jpg") || endsWith(".jpeg")) ctype = "image/jpeg";
                        else if (endsWith(".webp")) ctype = "image/webp";
                        else if (endsWith(".json")) ctype = "application/json; charset=utf-8";
                        sendHttpResponse(cli, 200, "OK", ctype, readFileBytes(fp));
                    }
                }
            }
        } else if (method == "POST") {
            if (path == "/api/config") {
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", applyConfigPatchJson(body));
            } else if (path == "/api/rescan") {
                rescanAll();
                if (getConfigCopy().pluginBridgeEnabled) startOrRestartBridge();
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", buildStatusJson());
            } else if (path == "/api/bridge/restart") {
                startOrRestartBridge();
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", buildStatusJson());
            } else if (path == "/api/logs/clear") {
                clearLogs();
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", "{\"ok\":true}");
            } else if (path == "/api/usb/connect") {
                auto r = connectUsbAdb();
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", buildUsbConnectJson(r));
            } else if (path == "/api/shutdown") {
                sendHttpResponse(cli, 200, "OK", "application/json; charset=utf-8", "{\"ok\":true}");
                closesocket(cli);
                requestShutdownFromWeb();
                return;
            } else if (path == "/api/vocal/render") {
                auto r = handleVocalRender(body);
                std::vector<std::pair<std::string, std::string>> hdrs;
                if (r.httpStatus == 200) {
                    hdrs.push_back({"X-Sample-Rate", std::to_string(r.sampleRate)});
                    hdrs.push_back({"X-Engine-Summary", r.summary.empty() ? "DiffSinger PC" : r.summary});
                    hdrs.push_back({"X-Provider", r.provider.empty() ? "CPUExecutionProvider" : r.provider});
                }
                const char* stText = (r.httpStatus == 200) ? "OK" : (r.httpStatus == 503 ? "Service Unavailable" : "Error");
                sendHttpResponse(cli, r.httpStatus, stText, r.contentType, r.body, hdrs);
            } else {
                sendHttpResponse(cli, 404, "Not Found", "application/json", "{\"error\":\"Endpoint not found\"}");
            }
        } else {
            sendHttpResponse(cli, 405, "Method Not Allowed", "application/json", "{\"error\":\"Method not allowed\"}");
        }

        closesocket(cli);
    }
};

// =============================================================================
// Minimalist Morandi Service Status Card + Windows System Tray Service
// (Zero msedge.exe / ShellExecuteW spawning -> never conflicts with elevated Edge!)
// =============================================================================
constexpr COLORREF kColBg = RGB(22, 24, 29);
constexpr COLORREF kColCard = RGB(31, 34, 42);
constexpr COLORREF kColBorder = RGB(52, 57, 70);
constexpr COLORREF kColAccentBlue = RGB(135, 158, 209);
constexpr COLORREF kColAccentSage = RGB(136, 168, 155);
constexpr COLORREF kColAccentRose = RGB(200, 146, 154);
constexpr COLORREF kColTextPrimary = RGB(234, 237, 244);
constexpr COLORREF kColTextSecondary = RGB(154, 162, 178);
constexpr COLORREF kColBtnBg = RGB(43, 47, 57);
constexpr COLORREF kColBtnPressed = RGB(56, 61, 74);

struct TrayState {
    StudioLinkController* ctrl{nullptr};
    HICON appIcon{nullptr};
    HFONT fontTitle{nullptr};
    HFONT fontBold{nullptr};
    HFONT fontRegular{nullptr};
    HFONT fontMono{nullptr};
    HBRUSH brushBg{nullptr};
    HWND btnCopy{nullptr};
    HWND btnUsb{nullptr};
    HWND btnHide{nullptr};
    HWND btnQuit{nullptr};
    NOTIFYICONDATAW nid{};
    bool trayAdded{false};
    UINT wmTaskbarCreated{0};
    ULONGLONG lastActionTick{0};
    int dpi{96};
    std::wstring statusHint{L"已自动复制网址 — 请在浏览器新标签页 Ctrl+V 打开网页控制台"};

    int sc(int px) const { return MulDiv(px, dpi, 96); }
};

TrayState gTray;

void copyTextToClipboard(HWND hwnd, const std::wstring& text) {
    if (!OpenClipboard(hwnd)) return;
    EmptyClipboard();
    const size_t bytes = (text.size() + 1) * sizeof(wchar_t);
    HGLOBAL hg = GlobalAlloc(GMEM_MOVEABLE, bytes);
    if (hg) {
        if (void* p = GlobalLock(hg)) {
            std::memcpy(p, text.c_str(), bytes);
            GlobalUnlock(hg);
        }
        SetClipboardData(CF_UNICODETEXT, hg);
    }
    CloseClipboard();
}

void drawRoundedRect(HDC hdc, RECT rc, int radius, COLORREF fill, COLORREF stroke) {
    HBRUSH br = CreateSolidBrush(fill);
    HPEN pen = CreatePen(PS_SOLID, 1, stroke);
    HGDIOBJ oldBr = SelectObject(hdc, br);
    HGDIOBJ oldPen = SelectObject(hdc, pen);
    RoundRect(hdc, rc.left, rc.top, rc.right, rc.bottom, radius, radius);
    SelectObject(hdc, oldBr);
    SelectObject(hdc, oldPen);
    DeleteObject(br);
    DeleteObject(pen);
}

void showTrayBalloon(const std::wstring& title, const std::wstring& message, bool isError = false);

void bringMiniCardToFront(HWND hwnd) {
    ShowWindow(hwnd, SW_SHOW);
    if (IsIconic(hwnd)) ShowWindow(hwnd, SW_RESTORE);
    SetForegroundWindow(hwnd);
    InvalidateRect(hwnd, nullptr, TRUE);
}

void notifyDashboardUrlReady(HWND hwnd, int port, bool revealWindow = true) {
    const ULONGLONG now = GetTickCount64();
    if (now - gTray.lastActionTick < 400) return;
    gTray.lastActionTick = now;
    const std::wstring url = L"http://127.0.0.1:" + std::to_wstring(port);
    copyTextToClipboard(hwnd, url);
    gTray.statusHint = L"✓ 已复制网址！请在浏览器新建标签页按 Ctrl+V 打开控制台";
    if (revealWindow) {
        bringMiniCardToFront(hwnd);
    } else {
        InvalidateRect(hwnd, nullptr, TRUE);
    }
}

void addTrayIcon(HWND hwnd) {
    gTray.nid = {};
    gTray.nid.cbSize = sizeof(NOTIFYICONDATAW);
    gTray.nid.hWnd = hwnd;
    gTray.nid.uID = 1;
    gTray.nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    gTray.nid.uCallbackMessage = kWmTrayIcon;
    gTray.nid.hIcon = gTray.appIcon;
    wcscpy_s(gTray.nid.szTip, L"IridesStudioLink — CLAP/VST3 + DiffSinger");
    gTray.trayAdded = Shell_NotifyIconW(NIM_ADD, &gTray.nid) == TRUE;
}

void showTrayBalloon(const std::wstring& title, const std::wstring& message, bool isError) {
    if (!gTray.trayAdded) return;
    NOTIFYICONDATAW info = gTray.nid;
    info.uFlags = NIF_INFO;
    info.dwInfoFlags = isError ? NIIF_WARNING : NIIF_INFO;
    wcsncpy_s(info.szInfoTitle, title.c_str(), _TRUNCATE);
    wcsncpy_s(info.szInfo, message.c_str(), _TRUNCATE);
    Shell_NotifyIconW(NIM_MODIFY, &info);
}

void showTrayMenu(HWND hwnd) {
    HMENU menu = CreatePopupMenu();
    AppendMenuW(menu, MF_STRING, kMenuShowCard, L"显示服务状态卡片");
    AppendMenuW(menu, MF_STRING, kMenuCopyUrl, L"复制控制台网址 (http://127.0.0.1:24861)");
    AppendMenuW(menu, MF_STRING, kMenuUsbConnect, L"一键建立 USB-C 直连 (ADB Reverse)");
    AppendMenuW(menu, MF_STRING, kMenuRescan, L"重新扫描插件与声库");
    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendMenuW(menu, MF_STRING, kMenuExit, L"退出 IridesStudioLink");
    SetMenuDefaultItem(menu, kMenuShowCard, FALSE);

    POINT pt{};
    GetCursorPos(&pt);
    SetForegroundWindow(hwnd);
    TrackPopupMenu(menu, TPM_RIGHTBUTTON | TPM_BOTTOMALIGN, pt.x, pt.y, 0, hwnd, nullptr);
    PostMessageW(hwnd, WM_NULL, 0, 0);
    DestroyMenu(menu);
}

void layoutMiniCard(HWND hwnd) {
    RECT cr{};
    GetClientRect(hwnd, &cr);
    const int w = cr.right - cr.left;
    const int h = cr.bottom - cr.top;
    const int pad = gTray.sc(18);
    const int gap = gTray.sc(8);
    const int btnH = gTray.sc(34);
    const int btnY = h - pad - btnH;
    const int availW = std::max(240, w - pad * 2);

    const int w1 = static_cast<int>(availW * 0.30);
    const int w2 = static_cast<int>(availW * 0.25);
    const int w3 = static_cast<int>(availW * 0.24);
    const int w4 = availW - w1 - w2 - w3 - gap * 3;

    int x = pad;
    MoveWindow(gTray.btnCopy, x, btnY, w1, btnH, TRUE); x += w1 + gap;
    MoveWindow(gTray.btnUsb, x, btnY, w2, btnH, TRUE); x += w2 + gap;
    MoveWindow(gTray.btnHide, x, btnY, w3, btnH, TRUE); x += w3 + gap;
    MoveWindow(gTray.btnQuit, x, btnY, std::max(60, w4), btnH, TRUE);
}

void paintMiniCard(HWND hwnd) {
    PAINTSTRUCT ps{};
    HDC hdc = BeginPaint(hwnd, &ps);
    RECT cr{};
    GetClientRect(hwnd, &cr);
    const int w = cr.right - cr.left;
    const int pad = gTray.sc(18);

    FillRect(hdc, &cr, gTray.brushBg);
    SetBkMode(hdc, TRANSPARENT);

    // Header row: icon + title + live status pill
    if (gTray.appIcon) {
        DrawIconEx(hdc, pad, pad, gTray.appIcon, gTray.sc(36), gTray.sc(36), 0, nullptr, DI_NORMAL);
    }

    SelectObject(hdc, gTray.fontTitle);
    SetTextColor(hdc, kColTextPrimary);
    RECT titleRc{pad + gTray.sc(46), pad - gTray.sc(1), w - pad - gTray.sc(150), pad + gTray.sc(21)};
    DrawTextW(hdc, L"IridesStudioLink 本地服务", -1, &titleRc, DT_LEFT | DT_SINGLELINE | DT_VCENTER);

    SelectObject(hdc, gTray.fontRegular);
    SetTextColor(hdc, kColTextSecondary);
    RECT subRc{pad + gTray.sc(46), pad + gTray.sc(20), w - pad, pad + gTray.sc(38)};
    std::wstring subTxt = L"CLAP / VST3 桥接 + 云端 DiffSinger · 网页端控制";
    DrawTextW(hdc, subTxt.c_str(), -1, &subRc, DT_LEFT | DT_SINGLELINE | DT_VCENTER);

    const bool running = gTray.ctrl && gTray.ctrl->isBridgeRunning();
    auto counts = gTray.ctrl ? gTray.ctrl->pluginCounts() : std::pair<size_t, size_t>{0, 0};
    const size_t totalPlugs = counts.first + counts.second;
    RECT pillRc{w - pad - gTray.sc(146), pad + gTray.sc(4), w - pad, pad + gTray.sc(28)};
    drawRoundedRect(hdc, pillRc, gTray.sc(12), kColCard, running ? kColAccentSage : kColAccentBlue);
    SelectObject(hdc, gTray.fontBold);
    SetTextColor(hdc, running ? kColAccentSage : kColAccentBlue);
    std::wstring pillTxt = running
        ? (L"● 运行中 · " + std::to_wstring(totalPlugs) + L" 插件")
        : L"● 正在启动…";
    DrawTextW(hdc, pillTxt.c_str(), -1, &pillRc, DT_CENTER | DT_SINGLELINE | DT_VCENTER);

    // URL card
    const int port = gTray.ctrl ? gTray.ctrl->controlPort() : 24861;
    RECT urlBox{pad, pad + gTray.sc(48), w - pad, pad + gTray.sc(104)};
    drawRoundedRect(hdc, urlBox, gTray.sc(12), kColCard, kColBorder);

    SelectObject(hdc, gTray.fontMono);
    SetTextColor(hdc, kColAccentBlue);
    RECT urlRc{urlBox.left + gTray.sc(14), urlBox.top + gTray.sc(8), urlBox.right - gTray.sc(14), urlBox.top + gTray.sc(30)};
    std::wstring urlTxt = L"http://127.0.0.1:" + std::to_wstring(port);
    DrawTextW(hdc, urlTxt.c_str(), -1, &urlRc, DT_LEFT | DT_SINGLELINE | DT_VCENTER);

    SelectObject(hdc, gTray.fontRegular);
    SetTextColor(hdc, kColTextSecondary);
    RECT hintRc{urlBox.left + gTray.sc(14), urlBox.top + gTray.sc(30), urlBox.right - gTray.sc(14), urlBox.bottom - gTray.sc(6)};
    DrawTextW(hdc, gTray.statusHint.c_str(), -1, &hintRc, DT_LEFT | DT_SINGLELINE | DT_VCENTER | DT_END_ELLIPSIS);

    EndPaint(hwnd, &ps);
}

void drawMiniButton(const DRAWITEMSTRUCT* dis) {
    const bool isPrimary = (dis->CtlID == kBtnCopyUrl);
    const bool isDanger = (dis->CtlID == kBtnQuitApp);
    const bool isPressed = (dis->itemState & ODS_SELECTED) != 0;
    COLORREF bg = isPrimary ? (isPressed ? RGB(114, 136, 186) : kColAccentBlue)
                            : (isPressed ? kColBtnPressed : kColBtnBg);
    COLORREF border = isPrimary ? kColAccentBlue : (isDanger ? kColAccentRose : kColBorder);
    COLORREF txt = isPrimary ? RGB(18, 22, 30) : (isDanger ? kColAccentRose : kColTextPrimary);

    drawRoundedRect(dis->hDC, dis->rcItem, gTray.sc(10), bg, border);
    wchar_t text[128]{};
    GetWindowTextW(dis->hwndItem, text, 128);
    SetBkMode(dis->hDC, TRANSPARENT);
    SetTextColor(dis->hDC, txt);
    SelectObject(dis->hDC, isPrimary ? gTray.fontBold : gTray.fontRegular);
    RECT rc = dis->rcItem;
    DrawTextW(dis->hDC, text, -1, &rc, DT_CENTER | DT_SINGLELINE | DT_VCENTER);
}

LRESULT CALLBACK trayHostWndProc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    if (gTray.wmTaskbarCreated != 0 && msg == gTray.wmTaskbarCreated) {
        addTrayIcon(hwnd);
        return 0;
    }

    switch (msg) {
        case WM_CREATE: {
            BOOL dark = TRUE;
            DwmSetWindowAttribute(hwnd, 20, &dark, sizeof(dark));
            DwmSetWindowAttribute(hwnd, 19, &dark, sizeof(dark));

            HINSTANCE hInst = GetModuleHandleW(nullptr);
            auto makeBtn = [&](const wchar_t* label, int id) {
                return CreateWindowExW(0, L"BUTTON", label,
                                       WS_CHILD | WS_VISIBLE | BS_OWNERDRAW,
                                       0, 0, 100, 32, hwnd,
                                       reinterpret_cast<HMENU>(static_cast<intptr_t>(id)),
                                       hInst, nullptr);
            };
            gTray.btnCopy = makeBtn(L"复制控制台网址", kBtnCopyUrl);
            gTray.btnUsb = makeBtn(L"USB-C 直连", kBtnUsbDirect);
            gTray.btnHide = makeBtn(L"隐藏到托盘", kBtnHideTray);
            gTray.btnQuit = makeBtn(L"退出服务", kBtnQuitApp);

            addTrayIcon(hwnd);
            layoutMiniCard(hwnd);
            return 0;
        }

        case WM_SIZE:
            if (wp != SIZE_MINIMIZED) layoutMiniCard(hwnd);
            return 0;

        case WM_DRAWITEM: {
            auto* dis = reinterpret_cast<DRAWITEMSTRUCT*>(lp);
            if (dis && dis->CtlType == ODT_BUTTON) {
                drawMiniButton(dis);
                return TRUE;
            }
            break;
        }

        case WM_PAINT:
            paintMiniCard(hwnd);
            return 0;

        case kWmRefreshUi:
            InvalidateRect(hwnd, nullptr, TRUE);
            return 0;

        case kWmOpenWeb:
            if (gTray.ctrl) {
                notifyDashboardUrlReady(hwnd, gTray.ctrl->controlPort(), true);
            }
            return 0;

        case WM_COMMAND: {
            const int id = LOWORD(wp);
            if (!gTray.ctrl) break;
            if (id == kMenuShowCard) {
                bringMiniCardToFront(hwnd);
            } else if (id == kBtnCopyUrl || id == kMenuCopyUrl) {
                notifyDashboardUrlReady(hwnd, gTray.ctrl->controlPort(), id == kBtnCopyUrl);
            } else if (id == kBtnUsbDirect || id == kMenuUsbConnect) {
                gTray.statusHint = L"正在建立 USB-C 直连 (adb reverse)…";
                InvalidateRect(hwnd, nullptr, TRUE);
                std::thread([hwnd]() {
                    if (!gTray.ctrl) return;
                    auto res = gTray.ctrl->connectUsbAdb();
                    gTray.statusHint = utf8ToWide(res.message);
                    PostMessageW(hwnd, kWmRefreshUi, 0, 0);
                    showTrayBalloon(
                        res.ok ? L"IridesStudioLink USB-C 直连成功" : L"IridesStudioLink USB-C 直连提示",
                        utf8ToWide(res.message),
                        !res.ok
                    );
                }).detach();
            } else if (id == kBtnHideTray) {
                ShowWindow(hwnd, SW_HIDE);
            } else if (id == kMenuRescan) {
                std::thread([hwnd]() {
                    if (!gTray.ctrl) return;
                    gTray.ctrl->rescanAll();
                    if (gTray.ctrl->isBridgeRunning()) gTray.ctrl->startOrRestartBridge();
                    gTray.statusHint = L"已完成插件与 DiffSinger 声库重新扫描";
                    PostMessageW(hwnd, kWmRefreshUi, 0, 0);
                }).detach();
            } else if (id == kBtnQuitApp || id == kMenuExit) {
                PostMessageW(hwnd, WM_CLOSE, 0, 0);
            }
            return 0;
        }

        case kWmTrayIcon:
            if (lp == WM_LBUTTONUP || lp == WM_LBUTTONDBLCLK) {
                bringMiniCardToFront(hwnd);
            } else if (lp == WM_RBUTTONUP || lp == WM_CONTEXTMENU) {
                showTrayMenu(hwnd);
            }
            return 0;

        case WM_CLOSE:
            DestroyWindow(hwnd);
            return 0;

        case WM_DESTROY:
            if (gTray.trayAdded) {
                Shell_NotifyIconW(NIM_DELETE, &gTray.nid);
                gTray.trayAdded = false;
            }
            PostQuitMessage(0);
            return 0;

        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}

} // namespace

int WINAPI wWinMain(HINSTANCE hInstance, HINSTANCE, PWSTR lpCmdLine, int nCmdShow) {
    // Single-instance guard: relaunching while running brings the mini card to front & copies URL
    HANDLE singleMutex = CreateMutexW(nullptr, TRUE, L"Local\\IridesStudioLink_SingleInstance_v1");
    if (singleMutex && GetLastError() == ERROR_ALREADY_EXISTS) {
        HWND existing = FindWindowW(L"IridesStudioLinkMainWnd", nullptr);
        if (existing) {
            PostMessageW(existing, kWmOpenWeb, 0, 0);
        }
        CloseHandle(singleMutex);
        return 0;
    }

    const bool startHidden = (lpCmdLine && (wcsstr(lpCmdLine, L"--no-browser") != nullptr ||
                                            wcsstr(lpCmdLine, L"--minimized") != nullptr));

    SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOOPENFILEERRORBOX);
    const HRESULT comHr = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    WSADATA wsa{};
    WSAStartup(MAKEWORD(2, 2), &wsa);

    HDC screenDc = GetDC(nullptr);
    gTray.dpi = screenDc ? GetDeviceCaps(screenDc, LOGPIXELSX) : 96;
    if (screenDc) ReleaseDC(nullptr, screenDc);

    gTray.appIcon = LoadIconW(hInstance, MAKEINTRESOURCEW(kIdAppIcon));
    if (!gTray.appIcon) gTray.appIcon = LoadIconW(nullptr, IDI_APPLICATION);
    gTray.brushBg = CreateSolidBrush(kColBg);
    auto makeFont = [&](int pt, int weight, const wchar_t* face) {
        return CreateFontW(-MulDiv(pt, gTray.dpi, 72), 0, 0, 0, weight, FALSE, FALSE, FALSE,
                           DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
                           CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_SWISS, face);
    };
    gTray.fontTitle = makeFont(12, FW_SEMIBOLD, L"Microsoft YaHei UI");
    gTray.fontBold = makeFont(9, FW_SEMIBOLD, L"Microsoft YaHei UI");
    gTray.fontRegular = makeFont(9, FW_NORMAL, L"Microsoft YaHei UI");
    gTray.fontMono = makeFont(11, FW_SEMIBOLD, L"Consolas");
    gTray.wmTaskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");

    StudioLinkController controller;
    gTray.ctrl = &controller;

    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(wc);
    wc.style = CS_HREDRAW | CS_VREDRAW;
    wc.lpfnWndProc = trayHostWndProc;
    wc.hInstance = hInstance;
    wc.hIcon = gTray.appIcon;
    wc.hIconSm = gTray.appIcon;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hbrBackground = gTray.brushBg;
    wc.lpszClassName = L"IridesStudioLinkMainWnd";
    RegisterClassExW(&wc);

    const DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX;
    RECT rc{0, 0, gTray.sc(490), gTray.sc(178)};
    AdjustWindowRect(&rc, style, FALSE);
    const int winW = rc.right - rc.left;
    const int winH = rc.bottom - rc.top;
    const int scrW = GetSystemMetrics(SM_CXSCREEN);
    const int scrH = GetSystemMetrics(SM_CYSCREEN);

    HWND hwnd = CreateWindowExW(
        0,
        L"IridesStudioLinkMainWnd",
        L"IridesStudioLink",
        style,
        std::max(0, (scrW - winW) / 2),
        std::max(0, (scrH - winH) / 2),
        winW, winH,
        nullptr, nullptr, hInstance, nullptr
    );

    if (hwnd) {
        controller.setUiHwnd(hwnd);
        if (!startHidden) {
            ShowWindow(hwnd, nCmdShow);
            UpdateWindow(hwnd);
        }

        // Start HTTP control server + in-process CLAP/VST3 bridge asynchronously
        std::thread([&controller, autoCopy = !startHidden]() {
            controller.startup(autoCopy);
        }).detach();

        MSG msg{};
        while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
    }

    controller.setUiHwnd(nullptr);
    controller.shutdown();
    gTray.ctrl = nullptr;

    DeleteObject(gTray.fontTitle);
    DeleteObject(gTray.fontBold);
    DeleteObject(gTray.fontRegular);
    DeleteObject(gTray.fontMono);
    DeleteObject(gTray.brushBg);

    WSACleanup();
    if (SUCCEEDED(comHr)) CoUninitialize();
    if (singleMutex) CloseHandle(singleMutex);
    return 0;
}
