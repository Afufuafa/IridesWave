#include "Vst3PluginNode.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <mutex>

#if defined(_WIN32)
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <dlfcn.h>
#endif

namespace fs = std::filesystem;

namespace irideswave {

using namespace vst3abi;

// ============================================================================
// String / TUID Helpers
// ============================================================================
namespace {

std::string toLowerCopy(const std::string& s) {
    std::string out = s;
    std::transform(out.begin(), out.end(), out.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return out;
}

std::string utf16ToUtf8(const char16* src, size_t maxLen = 128) {
    if (!src) return {};
    std::string out;
    out.reserve(maxLen);
    for (size_t i = 0; i < maxLen && src[i] != 0; ++i) {
        uint32_t cp = static_cast<uint16_t>(src[i]);
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < maxLen) {
            uint32_t lo = static_cast<uint16_t>(src[i + 1]);
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000u + (((cp - 0xD800u) << 10) | (lo - 0xDC00u));
                ++i;
            }
        }
        if (cp < 0x80u) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800u) {
            out.push_back(static_cast<char>(0xC0u | (cp >> 6)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        } else if (cp < 0x10000u) {
            out.push_back(static_cast<char>(0xE0u | (cp >> 12)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        } else {
            out.push_back(static_cast<char>(0xF0u | (cp >> 18)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
        }
    }
    return out;
}

std::string cidToHexString(const int8_t cid[16]) {
    static constexpr char kHex[] = "0123456789abcdef";
    std::string out;
    out.reserve(32);
    for (int i = 0; i < 16; ++i) {
        uint8_t b = static_cast<uint8_t>(cid[i]);
        out.push_back(kHex[b >> 4]);
        out.push_back(kHex[b & 0x0Fu]);
    }
    return out;
}

bool subCategoriesIsInstrument(const std::string& subCats) {
    const std::string low = toLowerCopy(subCats);
    if (low.find("instrument") != std::string::npos ||
        low.find("synth") != std::string::npos ||
        low.find("sampler") != std::string::npos ||
        low.find("drum") != std::string::npos ||
        low.find("piano") != std::string::npos ||
        low.find("generator") != std::string::npos) {
        return true;
    }
    return false;
}

#if defined(_WIN32)
std::wstring utf8ToWide(const std::string& utf8) {
    if (utf8.empty()) return {};
    const int n = MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), nullptr, 0);
    if (n <= 0) return std::wstring(utf8.begin(), utf8.end());
    std::wstring out(static_cast<size_t>(n), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, utf8.c_str(), static_cast<int>(utf8.size()), out.data(), n);
    return out;
}
#endif

// ============================================================================
// In-Memory IBStream for state serialization & controller sync
// ============================================================================
class MemoryBStream final : public IBStream {
public:
    MemoryBStream() = default;
    explicit MemoryBStream(std::vector<uint8_t> initial) : data_(std::move(initial)) {}

    tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
        if (!obj) return kInvalidArgument;
        if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IBStream)) {
            addRef();
            *obj = static_cast<IBStream*>(this);
            return kResultOk;
        }
        *obj = nullptr;
        return kNoInterface;
    }
    uint32 VST3_API addRef() override { return ++refCount_; }
    uint32 VST3_API release() override { return --refCount_; } // stack/unique_ptr owned

    tresult VST3_API read(void* buffer, int32 numBytes, int32* numBytesRead) override {
        if (!buffer || numBytes < 0) return kInvalidArgument;
        const size_t avail = pos_ < data_.size() ? (data_.size() - pos_) : 0;
        const size_t toRead = std::min<size_t>(avail, static_cast<size_t>(numBytes));
        if (toRead > 0) {
            std::memcpy(buffer, data_.data() + pos_, toRead);
            pos_ += toRead;
        }
        if (numBytesRead) *numBytesRead = static_cast<int32>(toRead);
        return kResultOk;
    }

    tresult VST3_API write(void* buffer, int32 numBytes, int32* numBytesWritten) override {
        if (!buffer || numBytes < 0) return kInvalidArgument;
        const size_t n = static_cast<size_t>(numBytes);
        if (pos_ + n > data_.size()) {
            data_.resize(pos_ + n);
        }
        if (n > 0) {
            std::memcpy(data_.data() + pos_, buffer, n);
            pos_ += n;
        }
        if (numBytesWritten) *numBytesWritten = numBytes;
        return kResultOk;
    }

    tresult VST3_API seek(int64 pos, int32 mode, int64* result) override {
        int64 next = static_cast<int64>(pos_);
        if (mode == kIBSeekSet) next = pos;
        else if (mode == kIBSeekCur) next = static_cast<int64>(pos_) + pos;
        else if (mode == kIBSeekEnd) next = static_cast<int64>(data_.size()) + pos;
        if (next < 0) next = 0;
        pos_ = static_cast<size_t>(next);
        if (result) *result = next;
        return kResultOk;
    }

    tresult VST3_API tell(int64* pos) override {
        if (!pos) return kInvalidArgument;
        *pos = static_cast<int64>(pos_);
        return kResultOk;
    }

    const std::vector<uint8_t>& bytes() const noexcept { return data_; }
    void rewind() noexcept { pos_ = 0; }

private:
    std::atomic<uint32> refCount_{1};
    std::vector<uint8_t> data_;
    size_t pos_{0};
};

} // namespace

// ============================================================================
// Ref-counted VST3 Module Cache (InitDll / GetPluginFactory / ExitDll)
// ============================================================================
struct Vst3PluginNode::ModuleHandle {
    using InitDllFn = bool (*)();
    using ExitDllFn = bool (*)();
    using GetFactoryFn = IPluginFactory* (VST3_API*)();

    std::string path;
#if defined(_WIN32)
    HMODULE lib{nullptr};
#else
    void* lib{nullptr};
#endif
    InitDllFn initFn{nullptr};
    ExitDllFn exitFn{nullptr};
    IPluginFactory* factory{nullptr};
    bool inited{false};

    ~ModuleHandle() {
        if (factory) {
            factory->release();
            factory = nullptr;
        }
        if (inited && exitFn) {
            exitFn();
        }
#if defined(_WIN32)
        if (lib) FreeLibrary(lib);
#else
        if (lib) dlclose(lib);
#endif
    }
};

namespace {

std::mutex gVst3ModuleMutex;
std::unordered_map<std::string, std::weak_ptr<Vst3PluginNode::ModuleHandle>> gVst3Modules;

std::shared_ptr<Vst3PluginNode::ModuleHandle> acquireVst3Module(
    const std::string& filePath,
    std::string* outError
) {
    std::lock_guard<std::mutex> lock(gVst3ModuleMutex);
    auto it = gVst3Modules.find(filePath);
    if (it != gVst3Modules.end()) {
        if (auto existing = it->second.lock()) {
            return existing;
        }
    }

    auto mod = std::make_shared<Vst3PluginNode::ModuleHandle>();
    mod->path = filePath;

#if defined(_WIN32)
    const std::wstring wpath = utf8ToWide(filePath);
    mod->lib = LoadLibraryExW(wpath.c_str(), nullptr, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!mod->lib) {
        mod->lib = LoadLibraryW(wpath.c_str());
    }
    if (!mod->lib) {
        if (outError) *outError = "LoadLibraryExW failed (err=" + std::to_string(GetLastError()) + ")";
        return nullptr;
    }
    mod->initFn = reinterpret_cast<Vst3PluginNode::ModuleHandle::InitDllFn>(GetProcAddress(mod->lib, "InitDll"));
    mod->exitFn = reinterpret_cast<Vst3PluginNode::ModuleHandle::ExitDllFn>(GetProcAddress(mod->lib, "ExitDll"));
    auto getFactory = reinterpret_cast<Vst3PluginNode::ModuleHandle::GetFactoryFn>(
        GetProcAddress(mod->lib, "GetPluginFactory"));
#else
    mod->lib = dlopen(filePath.c_str(), RTLD_LOCAL | RTLD_NOW);
    if (!mod->lib) {
        const char* err = dlerror();
        if (outError) *outError = err ? std::string(err) : "dlopen failed";
        return nullptr;
    }
    auto getFactory = reinterpret_cast<Vst3PluginNode::ModuleHandle::GetFactoryFn>(
        dlsym(mod->lib, "GetPluginFactory"));
#endif

    if (!getFactory) {
        if (outError) *outError = "Missing exported symbol 'GetPluginFactory'";
        return nullptr;
    }
    if (mod->initFn) {
        if (!mod->initFn()) {
            if (outError) *outError = "InitDll() returned false";
            return nullptr;
        }
        mod->inited = true;
    }

    mod->factory = getFactory();
    if (!mod->factory) {
        if (outError) *outError = "GetPluginFactory() returned nullptr";
        return nullptr;
    }

    gVst3Modules[filePath] = mod;
    return mod;
}

} // namespace

// ============================================================================
// Vst3Scanner
// ============================================================================
std::vector<std::string> Vst3Scanner::collectVst3BinariesInDir(const std::string& rootDir) {
    std::vector<std::string> binaries;
    std::error_code ec;
    fs::path root(rootDir);
    if (!fs::exists(root, ec)) return binaries;

    for (auto it = fs::recursive_directory_iterator(
             root, fs::directory_options::skip_permission_denied, ec);
         !ec && it != fs::recursive_directory_iterator();
         it.increment(ec)) {
        const auto& entry = *it;
        const std::string extLower = toLowerCopy(entry.path().extension().string());
        if (extLower != ".vst3") continue;

        if (entry.is_directory(ec)) {
            // Standard VST3 bundle folder: Foo.vst3/Contents/x86_64-win/*.vst3
            it.disable_recursion_pending();
#if defined(_WIN32)
            fs::path archDir = entry.path() / "Contents" / "x86_64-win";
#elif defined(__APPLE__)
            fs::path archDir = entry.path() / "Contents" / "MacOS";
#else
            fs::path archDir = entry.path() / "Contents" / "x86_64-linux";
#endif
            if (fs::exists(archDir, ec) && fs::is_directory(archDir, ec)) {
                for (const auto& sub : fs::directory_iterator(archDir, ec)) {
                    if (ec) break;
                    if (!sub.is_regular_file(ec)) continue;
#if defined(_WIN32)
                    if (toLowerCopy(sub.path().extension().string()) == ".vst3") {
                        binaries.push_back(sub.path().string());
                    }
#else
                    binaries.push_back(sub.path().string());
#endif
                }
            }
        } else if (entry.is_regular_file(ec)) {
            // Single-file .vst3 DLL
            binaries.push_back(entry.path().string());
        }
    }
    return binaries;
}

std::vector<Vst3PluginInfo> Vst3Scanner::scanBinaryFile(const std::string& filePath, std::string* outError) {
    std::vector<Vst3PluginInfo> result;
    auto mod = acquireVst3Module(filePath, outError);
    if (!mod || !mod->factory) return result;

    PFactoryInfo fInfo{};
    std::string factoryVendor;
    if (mod->factory->getFactoryInfo(&fInfo) == kResultOk) {
        fInfo.vendor[sizeof(fInfo.vendor) - 1] = '\0';
        factoryVendor = fInfo.vendor;
    }

    IPluginFactory2* factory2 = nullptr;
    if (mod->factory->queryInterface(kIID_IPluginFactory2.data(), reinterpret_cast<void**>(&factory2)) != kResultOk) {
        factory2 = nullptr;
    }

    const int32 count = mod->factory->countClasses();
    for (int32 i = 0; i < count && i < 256; ++i) {
        Vst3PluginInfo info{};
        info.filePath = filePath;
        bool validAudioClass = false;

        if (factory2) {
            PClassInfo2 ci2{};
            if (factory2->getClassInfo2(i, &ci2) == kResultOk) {
                ci2.category[sizeof(ci2.category) - 1] = '\0';
                ci2.name[sizeof(ci2.name) - 1] = '\0';
                ci2.subCategories[sizeof(ci2.subCategories) - 1] = '\0';
                ci2.vendor[sizeof(ci2.vendor) - 1] = '\0';
                ci2.version[sizeof(ci2.version) - 1] = '\0';
                if (std::strcmp(ci2.category, kVstAudioEffectClass) == 0) {
                    validAudioClass = true;
                    std::memcpy(info.cid.data(), ci2.cid, 16);
                    info.name = ci2.name;
                    info.vendor = ci2.vendor[0] ? std::string(ci2.vendor) : factoryVendor;
                    info.version = ci2.version;
                    info.subCategories = ci2.subCategories;
                    info.isInstrument = subCategoriesIsInstrument(info.subCategories);
                }
            }
        }

        if (!validAudioClass && !factory2) {
            PClassInfo ci{};
            if (mod->factory->getClassInfo(i, &ci) == kResultOk) {
                ci.category[sizeof(ci.category) - 1] = '\0';
                ci.name[sizeof(ci.name) - 1] = '\0';
                if (std::strcmp(ci.category, kVstAudioEffectClass) == 0) {
                    validAudioClass = true;
                    std::memcpy(info.cid.data(), ci.cid, 16);
                    info.name = ci.name;
                    info.vendor = factoryVendor;
                    info.isInstrument = false;
                }
            }
        }

        if (validAudioClass) {
            if (info.name.empty()) {
                info.name = fs::path(filePath).stem().string();
            }
            if (info.vendor.empty()) {
                info.vendor = "VST3";
            }
            info.pluginId = "vst3:" + cidToHexString(info.cid.data());
            info.hasGui = true;
            result.push_back(std::move(info));
        }
    }

    if (factory2) {
        factory2->release();
    }
    return result;
}

// ============================================================================
// Internal COM Host Implementations (HostApp, ComponentHandler, EventList, ParamChanges)
// ============================================================================
class Vst3PluginNode::HostAppImpl final : public IHostApplication {
public:
    tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
        if (!obj) return kInvalidArgument;
        if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IHostApplication)) {
            addRef();
            *obj = static_cast<IHostApplication*>(this);
            return kResultOk;
        }
        *obj = nullptr;
        return kNoInterface;
    }
    uint32 VST3_API addRef() override { return ++refCount_; }
    uint32 VST3_API release() override { return --refCount_; }

    tresult VST3_API getName(char16 name[128]) override {
        static constexpr char16 kHostName[] = u"IridesBridgeServer";
        constexpr size_t n = sizeof(kHostName) / sizeof(char16);
        std::memcpy(name, kHostName, n * sizeof(char16));
        return kResultOk;
    }

    tresult VST3_API createInstance(TUID cid, TUID _iid, void** obj) override {
        (void)cid;
        (void)_iid;
        if (obj) *obj = nullptr;
        return kNotImplemented;
    }

private:
    std::atomic<uint32> refCount_{1};
};

class Vst3PluginNode::ComponentHandlerImpl final : public IComponentHandler {
public:
    explicit ComponentHandlerImpl(Vst3PluginNode* owner) : owner_(owner) {}

    tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
        if (!obj) return kInvalidArgument;
        if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IComponentHandler)) {
            addRef();
            *obj = static_cast<IComponentHandler*>(this);
            return kResultOk;
        }
        *obj = nullptr;
        return kNoInterface;
    }
    uint32 VST3_API addRef() override { return ++refCount_; }
    uint32 VST3_API release() override { return --refCount_; }

    tresult VST3_API beginEdit(ParamID id) override { (void)id; return kResultOk; }
    tresult VST3_API performEdit(ParamID id, ParamValue valueNormalized) override {
        if (owner_) owner_->onControllerPerformEdit(id, valueNormalized);
        return kResultOk;
    }
    tresult VST3_API endEdit(ParamID id) override { (void)id; return kResultOk; }
    tresult VST3_API restartComponent(int32 flags) override { (void)flags; return kResultOk; }

private:
    std::atomic<uint32> refCount_{1};
    Vst3PluginNode* owner_{nullptr};
};

class Vst3PluginNode::EventListImpl final : public IEventList {
public:
    tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
        if (!obj) return kInvalidArgument;
        if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IEventList)) {
            addRef();
            *obj = static_cast<IEventList*>(this);
            return kResultOk;
        }
        *obj = nullptr;
        return kNoInterface;
    }
    uint32 VST3_API addRef() override { return ++refCount_; }
    uint32 VST3_API release() override { return --refCount_; }

    int32 VST3_API getEventCount() override { return static_cast<int32>(count_); }
    tresult VST3_API getEvent(int32 index, Event& e) override {
        if (index < 0 || static_cast<size_t>(index) >= count_) return kInvalidArgument;
        e = events_[static_cast<size_t>(index)];
        return kResultOk;
    }
    tresult VST3_API addEvent(Event& e) override {
        if (count_ >= events_.size()) return kOutOfMemory;
        events_[count_++] = e;
        return kResultOk;
    }

    void clear() noexcept { count_ = 0; }

private:
    std::atomic<uint32> refCount_{1};
    std::array<Event, kMaxBlockEvents> events_{};
    size_t count_{0};
};

class Vst3PluginNode::ParamChangesImpl final : public IParameterChanges {
public:
    class Queue final : public IParamValueQueue {
    public:
        tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
            if (!obj) return kInvalidArgument;
            if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IParamValueQueue)) {
                addRef();
                *obj = static_cast<IParamValueQueue*>(this);
                return kResultOk;
            }
            *obj = nullptr;
            return kNoInterface;
        }
        uint32 VST3_API addRef() override { return ++refCount_; }
        uint32 VST3_API release() override { return --refCount_; }

        ParamID VST3_API getParameterId() override { return paramId_; }
        int32 VST3_API getPointCount() override { return static_cast<int32>(count_); }
        tresult VST3_API getPoint(int32 index, int32& sampleOffset, ParamValue& value) override {
            if (index < 0 || static_cast<size_t>(index) >= count_) return kInvalidArgument;
            sampleOffset = points_[static_cast<size_t>(index)].offset;
            value = points_[static_cast<size_t>(index)].value;
            return kResultOk;
        }
        tresult VST3_API addPoint(int32 sampleOffset, ParamValue value, int32& index) override {
            if (count_ >= points_.size()) {
                index = static_cast<int32>(count_ - 1);
                points_[count_ - 1] = {sampleOffset, value};
                return kResultOk;
            }
            index = static_cast<int32>(count_);
            points_[count_++] = {sampleOffset, value};
            return kResultOk;
        }

        void reset(ParamID id) noexcept {
            paramId_ = id;
            count_ = 0;
        }

    private:
        struct Pt { int32 offset; ParamValue value; };
        std::atomic<uint32> refCount_{1};
        ParamID paramId_{0};
        std::array<Pt, 16> points_{};
        size_t count_{0};
    };

    tresult VST3_API queryInterface(const TUID _iid, void** obj) override {
        if (!obj) return kInvalidArgument;
        if (uidEqual(_iid, kIID_FUnknown) || uidEqual(_iid, kIID_IParameterChanges)) {
            addRef();
            *obj = static_cast<IParameterChanges*>(this);
            return kResultOk;
        }
        *obj = nullptr;
        return kNoInterface;
    }
    uint32 VST3_API addRef() override { return ++refCount_; }
    uint32 VST3_API release() override { return --refCount_; }

    int32 VST3_API getParameterCount() override { return static_cast<int32>(queueCount_); }
    IParamValueQueue* VST3_API getParameterData(int32 index) override {
        if (index < 0 || static_cast<size_t>(index) >= queueCount_) return nullptr;
        return &queues_[static_cast<size_t>(index)];
    }
    IParamValueQueue* VST3_API addParameterData(const ParamID& id, int32& index) override {
        for (size_t i = 0; i < queueCount_; ++i) {
            if (queues_[i].getParameterId() == id) {
                index = static_cast<int32>(i);
                return &queues_[i];
            }
        }
        if (queueCount_ >= queues_.size()) {
            index = -1;
            return nullptr;
        }
        index = static_cast<int32>(queueCount_);
        queues_[queueCount_].reset(id);
        return &queues_[queueCount_++];
    }

    void clear() noexcept { queueCount_ = 0; }

private:
    std::atomic<uint32> refCount_{1};
    std::array<Queue, 64> queues_{};
    size_t queueCount_{0};
};

// ============================================================================
// Vst3PluginNode Implementation
// ============================================================================
Vst3PluginNode::Vst3PluginNode()
    : hostApp_(std::make_unique<HostAppImpl>()),
      componentHandler_(std::make_unique<ComponentHandlerImpl>(this)),
      inputEvents_(std::make_unique<EventListImpl>()),
      outputEvents_(std::make_unique<EventListImpl>()),
      inputParamChanges_(std::make_unique<ParamChangesImpl>()),
      outputParamChanges_(std::make_unique<ParamChangesImpl>()) {
    for (size_t c = 0; c < kMaxBusChannels; ++c) {
        inPtrs_[c] = inBufs_[c].data();
        outPtrs_[c] = outBufs_[c].data();
    }
}

Vst3PluginNode::~Vst3PluginNode() {
    release();
}

void Vst3PluginNode::deactivateIfNeeded() {
    if (processing_ && processor_) {
        processor_->setProcessing(0);
        processing_ = false;
    }
    if (active_ && component_) {
        component_->setActive(0);
        active_ = false;
    }
}

bool Vst3PluginNode::load(const std::string& filePath, const std::array<int8_t, 16>& cid,
                          const std::string& displayName, bool isInstrumentHint, std::string* outError) {
    release();

    auto mod = acquireVst3Module(filePath, outError);
    if (!mod || !mod->factory) return false;

    // Optional IPluginFactory3 host context injection
    IPluginFactory3* factory3 = nullptr;
    if (mod->factory->queryInterface(kIID_IPluginFactory3.data(), reinterpret_cast<void**>(&factory3)) == kResultOk && factory3) {
        factory3->setHostContext(static_cast<IHostApplication*>(hostApp_.get()));
        factory3->release();
    }

    IComponent* comp = nullptr;
    const tresult createRes = mod->factory->createInstance(
        reinterpret_cast<FIDString>(cid.data()),
        reinterpret_cast<FIDString>(kIID_IComponent.data()),
        reinterpret_cast<void**>(&comp));
    if (createRes != kResultOk || !comp) {
        if (outError) *outError = "IPluginFactory::createInstance(IComponent) failed";
        return false;
    }

    if (comp->initialize(static_cast<IHostApplication*>(hostApp_.get())) != kResultOk) {
        comp->release();
        if (outError) *outError = "IComponent::initialize() failed";
        return false;
    }

    IAudioProcessor* proc = nullptr;
    if (comp->queryInterface(kIID_IAudioProcessor.data(), reinterpret_cast<void**>(&proc)) != kResultOk || !proc) {
        comp->terminate();
        comp->release();
        if (outError) *outError = "Plugin does not implement IAudioProcessor";
        return false;
    }

    // Obtain IEditController (either single-component or separate controller class)
    IEditController* ctrl = nullptr;
    bool sameObj = false;
    if (comp->queryInterface(kIID_IEditController.data(), reinterpret_cast<void**>(&ctrl)) == kResultOk && ctrl) {
        sameObj = true;
    } else {
        TUID ctrlCid{};
        if (comp->getControllerClassId(ctrlCid) == kResultOk) {
            if (mod->factory->createInstance(
                    reinterpret_cast<FIDString>(ctrlCid),
                    reinterpret_cast<FIDString>(kIID_IEditController.data()),
                    reinterpret_cast<void**>(&ctrl)) == kResultOk && ctrl) {
                if (ctrl->initialize(static_cast<IHostApplication*>(hostApp_.get())) != kResultOk) {
                    ctrl->release();
                    ctrl = nullptr;
                }
            }
        }
    }

    module_ = std::move(mod);
    component_ = comp;
    processor_ = proc;
    controller_ = ctrl;
    controllerIsSameAsComponent_ = sameObj;
    filePath_ = filePath;
    pluginId_ = "vst3:" + cidToHexString(cid.data());
    name_ = displayName.empty() ? "VST3 Plugin" : displayName;

    // Connect split component <-> controller & sync initial state
    if (controller_) {
        controller_->setComponentHandler(componentHandler_.get());
        if (!controllerIsSameAsComponent_) {
            IConnectionPoint* compCp = nullptr;
            IConnectionPoint* ctrlCp = nullptr;
            if (component_->queryInterface(kIID_IConnectionPoint.data(), reinterpret_cast<void**>(&compCp)) == kResultOk &&
                controller_->queryInterface(kIID_IConnectionPoint.data(), reinterpret_cast<void**>(&ctrlCp)) == kResultOk &&
                compCp && ctrlCp) {
                compCp->connect(ctrlCp);
                ctrlCp->connect(compCp);
                connectionLinked_ = true;
            }
            if (compCp) compCp->release();
            if (ctrlCp) ctrlCp->release();

            MemoryBStream stateStream;
            if (component_->getState(&stateStream) == kResultOk && !stateStream.bytes().empty()) {
                stateStream.rewind();
                controller_->setComponentState(&stateStream);
            }
        }
    }

    // Inspect audio & event buses
    numAudioInputs_ = std::max<int32>(0, component_->getBusCount(kAudio, kInput));
    numAudioOutputs_ = std::max<int32>(0, component_->getBusCount(kAudio, kOutput));
    const int32 numEventInputs = std::max<int32>(0, component_->getBusCount(kEvent, kInput));

    // Refine instrument vs FX classification using actual bus topology if ambiguous
    if (isInstrumentHint || (numAudioInputs_ == 0 && numEventInputs > 0)) {
        kind_ = NodeKind::Instrument;
    } else {
        kind_ = NodeKind::AudioEffect;
    }

    // Activate main audio buses + main event input bus
    for (int32 i = 0; i < numAudioInputs_; ++i) {
        component_->activateBus(kAudio, kInput, i, i == 0 ? 1 : 0);
    }
    for (int32 i = 0; i < numAudioOutputs_; ++i) {
        component_->activateBus(kAudio, kOutput, i, i == 0 ? 1 : 0);
    }
    if (numEventInputs > 0) {
        component_->activateBus(kEvent, kInput, 0, 1);
    }

    // Cache exposed normalized parameters from IEditController
    params_.clear();
    paramIdToIndex_.clear();
    if (controller_) {
        const int32 totalParams = controller_->getParameterCount();
        for (int32 i = 0; i < totalParams && params_.size() < kMaxCachedParams; ++i) {
            ParameterInfo pi{};
            if (controller_->getParameterInfo(i, pi) != kResultOk) continue;
            if ((pi.flags & kParamIsHidden) != 0 || (pi.flags & kParamIsReadOnly) != 0) continue;

            auto slot = std::make_unique<ParamSlot>();
            slot->vstParamId = pi.id;
            slot->desc.id = static_cast<int32_t>(pi.id);
            slot->desc.name = utf16ToUtf8(pi.title, 128);
            if (slot->desc.name.empty()) {
                slot->desc.name = "Param " + std::to_string(i + 1);
            }
            slot->desc.group = "VST3";
            slot->desc.unit = utf16ToUtf8(pi.units, 128);
            slot->desc.minValue = 0.0f;
            slot->desc.maxValue = 1.0f;
            slot->desc.defaultValue = static_cast<float>(std::clamp(pi.defaultNormalizedValue, 0.0, 1.0));
            const double curVal = controller_->getParamNormalized(pi.id);
            slot->value.store(static_cast<float>(std::clamp(curVal, 0.0, 1.0)), std::memory_order_relaxed);

            paramIdToIndex_[pi.id] = params_.size();
            params_.push_back(std::move(slot));
        }
    }

    return true;
}

void Vst3PluginNode::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = sampleRate > 8000.0 ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp<int32_t>(maxBlockFrames, 32, kMaxBlockFrames);
    if (!component_ || !processor_) return;

    deactivateIfNeeded();

    // Configure stereo bus arrangement on main input/output buses
    std::vector<SpeakerArrangement> inArr(static_cast<size_t>(std::max(0, numAudioInputs_)), kSpeakerStereo);
    std::vector<SpeakerArrangement> outArr(static_cast<size_t>(std::max(0, numAudioOutputs_)), kSpeakerStereo);
    processor_->setBusArrangements(
        inArr.empty() ? nullptr : inArr.data(), static_cast<int32>(inArr.size()),
        outArr.empty() ? nullptr : outArr.data(), static_cast<int32>(outArr.size()));

    ProcessSetup setup{};
    setup.processMode = kRealtime;
    setup.symbolicSampleSize = kSample32;
    setup.maxSamplesPerBlock = maxBlockFrames_;
    setup.sampleRate = sampleRate_;
    processor_->setupProcessing(setup);

    // Pre-allocate AudioBusBuffers descriptors for RT processing
    inBusArr_.resize(static_cast<size_t>(std::max(0, numAudioInputs_)));
    for (int32 i = 0; i < numAudioInputs_; ++i) {
        BusInfo bi{};
        int32 ch = 2;
        if (component_->getBusInfo(kAudio, kInput, i, bi) == kResultOk && bi.channelCount > 0) {
            ch = std::min<int32>(bi.channelCount, static_cast<int32>(kMaxBusChannels));
        }
        inBusArr_[static_cast<size_t>(i)].numChannels = ch;
        inBusArr_[static_cast<size_t>(i)].silenceFlags = 0;
        inBusArr_[static_cast<size_t>(i)].channelBuffers32 = inPtrs_.data();
    }

    outBusArr_.resize(static_cast<size_t>(std::max(0, numAudioOutputs_)));
    for (int32 i = 0; i < numAudioOutputs_; ++i) {
        BusInfo bi{};
        int32 ch = 2;
        if (component_->getBusInfo(kAudio, kOutput, i, bi) == kResultOk && bi.channelCount > 0) {
            ch = std::min<int32>(bi.channelCount, static_cast<int32>(kMaxBusChannels));
        }
        outBusArr_[static_cast<size_t>(i)].numChannels = ch;
        outBusArr_[static_cast<size_t>(i)].silenceFlags = 0;
        outBusArr_[static_cast<size_t>(i)].channelBuffers32 = outPtrs_.data();
    }

    if (component_->setActive(1) == kResultOk) {
        active_ = true;
    }
    if (processor_->setProcessing(1) == kResultOk) {
        processing_ = true;
    }
    latencySamples_ = static_cast<int32_t>(processor_->getLatencySamples());
    samplePos_ = 0;
}

void Vst3PluginNode::reset() noexcept {
    samplePos_ = 0;
}

void Vst3PluginNode::release() {
    deactivateIfNeeded();
    if (controller_) {
        if (connectionLinked_ && component_) {
            IConnectionPoint* compCp = nullptr;
            IConnectionPoint* ctrlCp = nullptr;
            if (component_->queryInterface(kIID_IConnectionPoint.data(), reinterpret_cast<void**>(&compCp)) == kResultOk &&
                controller_->queryInterface(kIID_IConnectionPoint.data(), reinterpret_cast<void**>(&ctrlCp)) == kResultOk &&
                compCp && ctrlCp) {
                compCp->disconnect(ctrlCp);
                ctrlCp->disconnect(compCp);
            }
            if (compCp) compCp->release();
            if (ctrlCp) ctrlCp->release();
            connectionLinked_ = false;
        }
        controller_->setComponentHandler(nullptr);
        if (!controllerIsSameAsComponent_) {
            controller_->terminate();
        }
        controller_->release();
        controller_ = nullptr;
    }
    if (processor_) {
        processor_->release();
        processor_ = nullptr;
    }
    if (component_) {
        component_->terminate();
        component_->release();
        component_ = nullptr;
    }
    controllerIsSameAsComponent_ = false;
    params_.clear();
    paramIdToIndex_.clear();
    module_.reset();
}

IPlugView* Vst3PluginNode::createEditorView() const {
    if (!controller_) return nullptr;
    return controller_->createView(kViewTypeEditor);
}

ParameterDescriptor Vst3PluginNode::getParameterDescriptor(int32_t index) const {
    if (index < 0 || static_cast<size_t>(index) >= params_.size()) return {};
    return params_[static_cast<size_t>(index)]->desc;
}

void Vst3PluginNode::onControllerPerformEdit(ParamID id, double normalizedValue) {
    const float clamped = static_cast<float>(std::clamp(normalizedValue, 0.0, 1.0));
    auto it = paramIdToIndex_.find(id);
    if (it != paramIdToIndex_.end()) {
        params_[it->second]->value.store(clamped, std::memory_order_relaxed);
    }
    pendingParamQueue_.push(PendingParamEvent{id, static_cast<double>(clamped)});
}

void Vst3PluginNode::setParameter(int32_t paramId, float value) noexcept {
    const uint32_t uid = static_cast<uint32_t>(paramId);
    const float clamped = std::clamp(value, 0.0f, 1.0f);
    auto it = paramIdToIndex_.find(uid);
    if (it != paramIdToIndex_.end()) {
        params_[it->second]->value.store(clamped, std::memory_order_relaxed);
    }
    pendingParamQueue_.push(PendingParamEvent{uid, static_cast<double>(clamped)});
}

float Vst3PluginNode::getParameter(int32_t paramId) const noexcept {
    const uint32_t uid = static_cast<uint32_t>(paramId);
    auto it = paramIdToIndex_.find(uid);
    if (it == paramIdToIndex_.end()) return 0.0f;
    return params_[it->second]->value.load(std::memory_order_relaxed);
}

void Vst3PluginNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || !processor_ || !audio.left || !audio.right || audio.numFrames <= 0) {
        return;
    }

    const int32_t n = std::min<int32_t>(audio.numFrames, maxBlockFrames_);
    const size_t bytes = static_cast<size_t>(n) * sizeof(float);

    // Prepare dry audio input buffers (zero unused channels)
    std::memcpy(inBufs_[0].data(), audio.left, bytes);
    std::memcpy(inBufs_[1].data(), audio.right, bytes);
    for (size_t c = 2; c < kMaxBusChannels; ++c) {
        std::memset(inBufs_[c].data(), 0, bytes);
    }
    for (size_t c = 0; c < kMaxBusChannels; ++c) {
        std::memset(outBufs_[c].data(), 0, bytes);
    }

    // Drain pending parameter automation events into IParameterChanges
    inputParamChanges_->clear();
    outputParamChanges_->clear();
    PendingParamEvent pev{};
    while (pendingParamQueue_.pop(pev)) {
        int32 qIdx = 0;
        if (auto* q = inputParamChanges_->addParameterData(pev.vstParamId, qIdx)) {
            int32 ptIdx = 0;
            q->addPoint(0, pev.value, ptIdx);
        }
    }

    // Translate MIDI events into VST3 IEventList
    inputEvents_->clear();
    outputEvents_->clear();
    if (ctx.midiIn) {
        const int32_t evCount = ctx.midiIn->count;
        for (int32_t i = 0; i < evCount; ++i) {
            const auto& me = ctx.midiIn->events[i];
            Event ev{};
            ev.busIndex = 0;
            ev.sampleOffset = std::clamp<int32>(me.sampleOffset, 0, n - 1);
            ev.ppqPosition = ctx.beatPosition;
            ev.flags = Event::kIsLive;

            if (me.kind == UmpMessageKind::NoteOn && me.value > 0.0f) {
                ev.type = Event::kNoteOnEvent;
                ev.noteOn.channel = static_cast<int16>(me.channel);
                ev.noteOn.pitch = static_cast<int16>(me.noteOrCc);
                ev.noteOn.tuning = 0.0f;
                ev.noteOn.velocity = std::clamp(me.value, 0.0f, 1.0f);
                ev.noteOn.length = 0;
                ev.noteOn.noteId = (static_cast<int32>(me.channel) << 8) | static_cast<int32>(me.noteOrCc);
                inputEvents_->addEvent(ev);
            } else if (me.kind == UmpMessageKind::NoteOff ||
                       (me.kind == UmpMessageKind::NoteOn && me.value <= 0.0f)) {
                ev.type = Event::kNoteOffEvent;
                ev.noteOff.channel = static_cast<int16>(me.channel);
                ev.noteOff.pitch = static_cast<int16>(me.noteOrCc);
                ev.noteOff.velocity = 0.0f;
                ev.noteOff.noteId = (static_cast<int32>(me.channel) << 8) | static_cast<int32>(me.noteOrCc);
                ev.noteOff.tuning = 0.0f;
                inputEvents_->addEvent(ev);
            }
        }
    }

    VstProcessContext vstCtx{};
    vstCtx.state = VstProcessContext::kTempoValid | VstProcessContext::kTimeSigValid |
                   VstProcessContext::kProjectTimeMusicValid | VstProcessContext::kContTimeValid;
    if (ctx.transportPlaying) {
        vstCtx.state |= VstProcessContext::kPlaying;
    }
    vstCtx.sampleRate = ctx.sampleRate > 8000.0 ? ctx.sampleRate : sampleRate_;
    vstCtx.projectTimeSamples = samplePos_;
    vstCtx.continousTimeSamples = samplePos_;
    vstCtx.projectTimeMusic = ctx.beatPosition;
    vstCtx.tempo = ctx.bpm > 20.0 ? ctx.bpm : 120.0;
    vstCtx.timeSigNumerator = 4;
    vstCtx.timeSigDenominator = 4;

    for (auto& bus : inBusArr_) bus.silenceFlags = 0;
    for (auto& bus : outBusArr_) bus.silenceFlags = 0;

    ProcessData data{};
    data.processMode = kRealtime;
    data.symbolicSampleSize = kSample32;
    data.numSamples = n;
    data.numInputs = static_cast<int32>(inBusArr_.size());
    data.numOutputs = static_cast<int32>(outBusArr_.size());
    data.inputs = inBusArr_.empty() ? nullptr : inBusArr_.data();
    data.outputs = outBusArr_.empty() ? nullptr : outBusArr_.data();
    data.inputParameterChanges = inputParamChanges_.get();
    data.outputParameterChanges = outputParamChanges_.get();
    data.inputEvents = inputEvents_.get();
    data.outputEvents = outputEvents_.get();
    data.processContext = &vstCtx;

    processor_->process(data);
    samplePos_ += n;

    if (!outBusArr_.empty()) {
        std::memcpy(audio.left, outBufs_[0].data(), bytes);
        if (outBusArr_[0].numChannels >= 2) {
            std::memcpy(audio.right, outBufs_[1].data(), bytes);
        } else {
            std::memcpy(audio.right, outBufs_[0].data(), bytes);
        }
    }
}

std::vector<uint8_t> Vst3PluginNode::saveState() const {
    if (!component_) return {};
    MemoryBStream stream;
    if (component_->getState(&stream) != kResultOk) return {};
    return stream.bytes();
}

bool Vst3PluginNode::loadState(const uint8_t* data, size_t size) {
    if (!component_ || !data || size == 0) return false;
    MemoryBStream stream(std::vector<uint8_t>(data, data + size));
    if (component_->setState(&stream) != kResultOk) return false;
    if (controller_ && !controllerIsSameAsComponent_) {
        stream.rewind();
        controller_->setComponentState(&stream);
    }
    return true;
}

} // namespace irideswave
