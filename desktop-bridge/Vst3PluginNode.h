#pragma once

/**
 * Self-Contained C++17 VST3 COM Binary ABI Host for IridesBridgeServer
 *
 * Implements the Steinberg VST3 binary COM vtable specification directly with
 * zero external SDK dependencies:
 *  - FUnknown, IPluginBase, IPluginFactory, IPluginFactory2, IPluginFactory3
 *  - IComponent, IAudioProcessor, IEditController, IComponentHandler
 *  - IPlugView, IPlugFrame, IParameterChanges, IParamValueQueue, IEventList
 *  - IHostApplication, IBStream, IConnectionPoint
 *
 * Supports scanning both Windows VST3 bundle folders (`*.vst3\Contents\x86_64-win\*.vst3`)
 * and single-file `.vst3` DLLs, stereo float32 audio processing, MIDI NoteOn/NoteOff,
 * parameter automation, and native Win32 HWND editor views.
 */

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

// ============================================================================
// Minimal Binary-Compatible Steinberg VST3 COM ABI Definitions
// ============================================================================
namespace vst3abi {

#if defined(_WIN32)
#define VST3_COM_COMPATIBLE 1
#if defined(_MSC_VER) || defined(__MINGW32__)
#define VST3_API __stdcall
#else
#define VST3_API
#endif
#else
#define VST3_COM_COMPATIBLE 0
#define VST3_API
#endif

using int8   = int8_t;
using uint8  = uint8_t;
using int16  = int16_t;
using uint16 = uint16_t;
using int32  = int32_t;
using uint32 = uint32_t;
using int64  = int64_t;
using uint64 = uint64_t;
using TBool  = uint8_t;
using char8  = char;
using char16 = char16_t;
using TUID   = int8[16];
using tresult = int32;

using FIDString = const char8*;
using ParamID = uint32;
using ParamValue = double;
using UnitID = int32;
using MediaType = int32;
using BusDirection = int32;
using BusType = int32;
using IoMode = int32;
using SpeakerArrangement = uint64;
using SampleRate = double;
using TSamples = int64;
using TQuarterNotes = double;

#if VST3_COM_COMPATIBLE
constexpr tresult kNoInterface     = static_cast<tresult>(0x80004002L);
constexpr tresult kResultOk        = static_cast<tresult>(0x00000000L);
constexpr tresult kResultTrue      = kResultOk;
constexpr tresult kResultFalse     = static_cast<tresult>(0x00000001L);
constexpr tresult kInvalidArgument = static_cast<tresult>(0x80070057L);
constexpr tresult kNotImplemented  = static_cast<tresult>(0x80004001L);
constexpr tresult kInternalError   = static_cast<tresult>(0x80004005L);
constexpr tresult kNotInitialized  = static_cast<tresult>(0x8000FFFFL);
constexpr tresult kOutOfMemory     = static_cast<tresult>(0x8007000EL);
#else
constexpr tresult kNoInterface     = -1;
constexpr tresult kResultOk        = 0;
constexpr tresult kResultTrue      = kResultOk;
constexpr tresult kResultFalse     = 1;
constexpr tresult kInvalidArgument = 2;
constexpr tresult kNotImplemented  = 3;
constexpr tresult kInternalError   = 4;
constexpr tresult kNotInitialized  = 5;
constexpr tresult kOutOfMemory     = 6;
#endif

constexpr std::array<int8, 16> makeUid(uint32 l1, uint32 l2, uint32 l3, uint32 l4) noexcept {
#if VST3_COM_COMPATIBLE
    return {
        static_cast<int8>((l1 & 0x000000FFu)      ),
        static_cast<int8>((l1 & 0x0000FF00u) >>  8),
        static_cast<int8>((l1 & 0x00FF0000u) >> 16),
        static_cast<int8>((l1 & 0xFF000000u) >> 24),
        static_cast<int8>((l2 & 0x00FF0000u) >> 16),
        static_cast<int8>((l2 & 0xFF000000u) >> 24),
        static_cast<int8>((l2 & 0x000000FFu)      ),
        static_cast<int8>((l2 & 0x0000FF00u) >>  8),
        static_cast<int8>((l3 & 0xFF000000u) >> 24),
        static_cast<int8>((l3 & 0x00FF0000u) >> 16),
        static_cast<int8>((l3 & 0x0000FF00u) >>  8),
        static_cast<int8>((l3 & 0x000000FFu)      ),
        static_cast<int8>((l4 & 0xFF000000u) >> 24),
        static_cast<int8>((l4 & 0x00FF0000u) >> 16),
        static_cast<int8>((l4 & 0x0000FF00u) >>  8),
        static_cast<int8>((l4 & 0x000000FFu)      )
    };
#else
    return {
        static_cast<int8>((l1 & 0xFF000000u) >> 24),
        static_cast<int8>((l1 & 0x00FF0000u) >> 16),
        static_cast<int8>((l1 & 0x0000FF00u) >>  8),
        static_cast<int8>((l1 & 0x000000FFu)      ),
        static_cast<int8>((l2 & 0xFF000000u) >> 24),
        static_cast<int8>((l2 & 0x00FF0000u) >> 16),
        static_cast<int8>((l2 & 0x0000FF00u) >>  8),
        static_cast<int8>((l2 & 0x000000FFu)      ),
        static_cast<int8>((l3 & 0xFF000000u) >> 24),
        static_cast<int8>((l3 & 0x00FF0000u) >> 16),
        static_cast<int8>((l3 & 0x0000FF00u) >>  8),
        static_cast<int8>((l3 & 0x000000FFu)      ),
        static_cast<int8>((l4 & 0xFF000000u) >> 24),
        static_cast<int8>((l4 & 0x00FF0000u) >> 16),
        static_cast<int8>((l4 & 0x0000FF00u) >>  8),
        static_cast<int8>((l4 & 0x000000FFu)      )
    };
#endif
}

inline bool uidEqual(const TUID a, const std::array<int8, 16>& b) noexcept {
    for (size_t i = 0; i < 16; ++i) {
        if (a[i] != b[i]) return false;
    }
    return true;
}

inline bool uidEqualRaw(const TUID a, const TUID b) noexcept {
    for (size_t i = 0; i < 16; ++i) {
        if (a[i] != b[i]) return false;
    }
    return true;
}

// Standard Steinberg VST3 Interface IDs
inline constexpr auto kIID_FUnknown          = makeUid(0x00000000, 0x00000000, 0xC0000000, 0x00000046);
inline constexpr auto kIID_IPluginBase       = makeUid(0x22888DDB, 0x156E45AE, 0x8358B348, 0x08190625);
inline constexpr auto kIID_IPluginFactory    = makeUid(0x7A4D811C, 0x52114A1F, 0xAED9D2EE, 0x0B43BF9F);
inline constexpr auto kIID_IPluginFactory2   = makeUid(0x0007B650, 0xF24B4C0B, 0xA464EDB9, 0xF00B2ABB);
inline constexpr auto kIID_IPluginFactory3   = makeUid(0x4555A2AB, 0xC1234E57, 0x9B122910, 0x36878931);
inline constexpr auto kIID_IComponent        = makeUid(0xE831FF31, 0xF2D54301, 0x928EBBEE, 0x25697802);
inline constexpr auto kIID_IAudioProcessor   = makeUid(0x42043F99, 0xB7DA453C, 0xA569E79D, 0x9AAEC33D);
inline constexpr auto kIID_IEditController   = makeUid(0xDCD7BBE3, 0x7742448D, 0xA874AACC, 0x979C759E);
inline constexpr auto kIID_IComponentHandler = makeUid(0x93A0BEA3, 0x0BD045DB, 0x8E890B0C, 0xC1E46AC6);
inline constexpr auto kIID_IPlugView         = makeUid(0x5BC32507, 0xD06049EA, 0xA6151B52, 0x2B755B29);
inline constexpr auto kIID_IPlugFrame        = makeUid(0x367FAF01, 0xAFA94693, 0x8D4DA2A0, 0xED0882A3);
inline constexpr auto kIID_IParameterChanges = makeUid(0xA4779663, 0x0BB64A56, 0xB44384A8, 0x466FEB9D);
inline constexpr auto kIID_IParamValueQueue  = makeUid(0x01263A18, 0xED074F6F, 0x98C9D356, 0x4686F9BA);
inline constexpr auto kIID_IEventList        = makeUid(0x3A2C4214, 0x346349FE, 0xB2C4F397, 0xB9695A44);
inline constexpr auto kIID_IHostApplication  = makeUid(0x58E595CC, 0xDB2D4969, 0x8B6AAF8C, 0x36A664E5);
inline constexpr auto kIID_IBStream          = makeUid(0xC3BF6EA2, 0x30994EF5, 0x9B6BF990, 0x1EE33E9B);
inline constexpr auto kIID_IConnectionPoint  = makeUid(0x70A4156F, 0x6E6E4026, 0x989148BF, 0xAA60D8D1);

constexpr MediaType kAudio = 0;
constexpr MediaType kEvent = 1;
constexpr BusDirection kInput  = 0;
constexpr BusDirection kOutput = 1;
constexpr BusType kMain = 0;
constexpr BusType kAux  = 1;
constexpr int32 kRealtime = 0;
constexpr int32 kPrefetch = 1;
constexpr int32 kOffline  = 2;
constexpr int32 kSample32 = 0;
constexpr int32 kSample64 = 1;
constexpr SpeakerArrangement kSpeakerStereo = 0x3ULL; // kSpeakerL | kSpeakerR
constexpr SpeakerArrangement kSpeakerMono   = 0x1ULL;

constexpr uint32 kParamIsReadOnly = 1u << 1;
constexpr uint32 kParamIsHidden   = 1u << 4;

constexpr const char* kVstAudioEffectClass = "Audio Module Class";
constexpr const char* kViewTypeEditor      = "editor";
constexpr const char* kPlatformTypeHWND    = "HWND";

// Base COM interface — NO virtual destructor!
class FUnknown {
public:
    virtual tresult VST3_API queryInterface(const TUID _iid, void** obj) = 0;
    virtual uint32  VST3_API addRef() = 0;
    virtual uint32  VST3_API release() = 0;
};

class IPluginBase : public FUnknown {
public:
    virtual tresult VST3_API initialize(FUnknown* context) = 0;
    virtual tresult VST3_API terminate() = 0;
};

struct PFactoryInfo {
    char8 vendor[64];
    char8 url[256];
    char8 email[128];
    int32 flags;
};

struct PClassInfo {
    TUID cid;
    int32 cardinality;
    char8 category[32];
    char8 name[64];
};

struct PClassInfo2 {
    TUID cid;
    int32 cardinality;
    char8 category[32];
    char8 name[64];
    uint32 classFlags;
    char8 subCategories[128];
    char8 vendor[64];
    char8 version[64];
    char8 sdkVersion[64];
};

struct PClassInfoW {
    TUID cid;
    int32 cardinality;
    char8 category[32];
    char16 name[64];
    uint32 classFlags;
    char8 subCategories[128];
    char16 vendor[64];
    char16 version[64];
    char16 sdkVersion[64];
};

class IPluginFactory : public FUnknown {
public:
    virtual tresult VST3_API getFactoryInfo(PFactoryInfo* info) = 0;
    virtual int32   VST3_API countClasses() = 0;
    virtual tresult VST3_API getClassInfo(int32 index, PClassInfo* info) = 0;
    virtual tresult VST3_API createInstance(FIDString cid, FIDString _iid, void** obj) = 0;
};

class IPluginFactory2 : public IPluginFactory {
public:
    virtual tresult VST3_API getClassInfo2(int32 index, PClassInfo2* info) = 0;
};

class IPluginFactory3 : public IPluginFactory2 {
public:
    virtual tresult VST3_API getClassInfoUnicode(int32 index, PClassInfoW* info) = 0;
    virtual tresult VST3_API setHostContext(FUnknown* context) = 0;
};

class IBStream : public FUnknown {
public:
    enum IStreamSeekMode { kIBSeekSet = 0, kIBSeekCur = 1, kIBSeekEnd = 2 };
    virtual tresult VST3_API read(void* buffer, int32 numBytes, int32* numBytesRead = nullptr) = 0;
    virtual tresult VST3_API write(void* buffer, int32 numBytes, int32* numBytesWritten = nullptr) = 0;
    virtual tresult VST3_API seek(int64 pos, int32 mode, int64* result = nullptr) = 0;
    virtual tresult VST3_API tell(int64* pos) = 0;
};

struct BusInfo {
    MediaType mediaType;
    BusDirection direction;
    int32 channelCount;
    char16 name[128];
    BusType busType;
    uint32 flags;
};

struct RoutingInfo {
    MediaType mediaType;
    int32 busIndex;
    int32 channel;
};

class IComponent : public IPluginBase {
public:
    virtual tresult VST3_API getControllerClassId(TUID classId) = 0;
    virtual tresult VST3_API setIoMode(IoMode mode) = 0;
    virtual int32   VST3_API getBusCount(MediaType type, BusDirection dir) = 0;
    virtual tresult VST3_API getBusInfo(MediaType type, BusDirection dir, int32 index, BusInfo& bus) = 0;
    virtual tresult VST3_API getRoutingInfo(RoutingInfo& inInfo, RoutingInfo& outInfo) = 0;
    virtual tresult VST3_API activateBus(MediaType type, BusDirection dir, int32 index, TBool state) = 0;
    virtual tresult VST3_API setActive(TBool state) = 0;
    virtual tresult VST3_API setState(IBStream* state) = 0;
    virtual tresult VST3_API getState(IBStream* state) = 0;
};

struct ProcessSetup {
    int32 processMode;
    int32 symbolicSampleSize;
    int32 maxSamplesPerBlock;
    SampleRate sampleRate;
};

struct AudioBusBuffers {
    int32 numChannels;
    uint64 silenceFlags;
    union {
        float** channelBuffers32;
        double** channelBuffers64;
    };
};

class IParamValueQueue : public FUnknown {
public:
    virtual ParamID VST3_API getParameterId() = 0;
    virtual int32   VST3_API getPointCount() = 0;
    virtual tresult VST3_API getPoint(int32 index, int32& sampleOffset, ParamValue& value) = 0;
    virtual tresult VST3_API addPoint(int32 sampleOffset, ParamValue value, int32& index) = 0;
};

class IParameterChanges : public FUnknown {
public:
    virtual int32             VST3_API getParameterCount() = 0;
    virtual IParamValueQueue* VST3_API getParameterData(int32 index) = 0;
    virtual IParamValueQueue* VST3_API addParameterData(const ParamID& id, int32& index) = 0;
};

struct NoteOnEvent {
    int16 channel;
    int16 pitch;
    float tuning;
    float velocity;
    int32 length;
    int32 noteId;
};

struct NoteOffEvent {
    int16 channel;
    int16 pitch;
    float velocity;
    int32 noteId;
    float tuning;
};

struct DataEvent {
    uint32 size;
    uint32 type;
    const uint8* bytes;
};

struct PolyPressureEvent {
    int16 channel;
    int16 pitch;
    float pressure;
    int32 noteId;
};

struct NoteExpressionValueEvent {
    uint32 typeId;
    int32 noteId;
    double value;
};

struct NoteExpressionTextEvent {
    uint32 typeId;
    int32 noteId;
    uint32 textLen;
    const char16* text;
};

struct LegacyMIDICCOutEvent {
    uint8 controlNumber;
    int8 channel;
    int8 value;
    int8 value2;
};

struct Event {
    enum EventTypes : uint16 {
        kNoteOnEvent = 0,
        kNoteOffEvent = 1,
        kDataEvent = 2,
        kPolyPressureEvent = 3,
        kNoteExpressionValueEvent = 4,
        kNoteExpressionTextEvent = 5,
        kChordEvent = 6,
        kScaleEvent = 7,
        kLegacyMIDICCOutEvent = 65535
    };
    enum EventFlags : uint16 {
        kIsLive = 1 << 0
    };

    int32 busIndex;
    int32 sampleOffset;
    TQuarterNotes ppqPosition;
    uint16 flags;
    uint16 type;
    union {
        NoteOnEvent noteOn;
        NoteOffEvent noteOff;
        DataEvent data;
        PolyPressureEvent polyPressure;
        NoteExpressionValueEvent noteExpressionValue;
        NoteExpressionTextEvent noteExpressionText;
        LegacyMIDICCOutEvent midiCCOut;
    };
};

class IEventList : public FUnknown {
public:
    virtual int32   VST3_API getEventCount() = 0;
    virtual tresult VST3_API getEvent(int32 index, Event& e) = 0;
    virtual tresult VST3_API addEvent(Event& e) = 0;
};

struct Chord {
    uint8 keyNote;
    uint8 rootNote;
    int16 chordMask;
};

struct FrameRate {
    uint32 framesPerSecond;
    uint32 flags;
};

struct VstProcessContext {
    enum StatesAndFlags : uint32 {
        kPlaying        = 1u << 1,
        kSystemTimeValid = 1u << 8,
        kContTimeValid  = 1u << 17,
        kProjectTimeMusicValid = 1u << 9,
        kTempoValid     = 1u << 10,
        kTimeSigValid   = 1u << 13
    };
    uint32 state;
    double sampleRate;
    TSamples projectTimeSamples;
    int64 systemTime;
    TSamples continousTimeSamples;
    TQuarterNotes projectTimeMusic;
    TQuarterNotes barPositionMusic;
    TQuarterNotes cycleStartMusic;
    TQuarterNotes cycleEndMusic;
    double tempo;
    int32 timeSigNumerator;
    int32 timeSigDenominator;
    Chord chord;
    int32 smpteOffsetSubframes;
    FrameRate frameRate;
    int32 samplesToNextClock;
};

struct ProcessData {
    int32 processMode;
    int32 symbolicSampleSize;
    int32 numSamples;
    int32 numInputs;
    int32 numOutputs;
    AudioBusBuffers* inputs;
    AudioBusBuffers* outputs;
    IParameterChanges* inputParameterChanges;
    IParameterChanges* outputParameterChanges;
    IEventList* inputEvents;
    IEventList* outputEvents;
    VstProcessContext* processContext;
};

class IAudioProcessor : public FUnknown {
public:
    virtual tresult VST3_API setBusArrangements(SpeakerArrangement* inputs, int32 numIns,
                                                SpeakerArrangement* outputs, int32 numOuts) = 0;
    virtual tresult VST3_API getBusArrangement(BusDirection dir, int32 index, SpeakerArrangement& arr) = 0;
    virtual tresult VST3_API canProcessSampleSize(int32 symbolicSampleSize) = 0;
    virtual uint32  VST3_API getLatencySamples() = 0;
    virtual tresult VST3_API setupProcessing(ProcessSetup& setup) = 0;
    virtual tresult VST3_API setProcessing(TBool state) = 0;
    virtual tresult VST3_API process(ProcessData& data) = 0;
    virtual uint32  VST3_API getTailSamples() = 0;
};

struct ParameterInfo {
    ParamID id;
    char16 title[128];
    char16 shortTitle[128];
    char16 units[128];
    int32 stepCount;
    ParamValue defaultNormalizedValue;
    UnitID unitId;
    int32 flags;
};

struct ViewRect {
    int32 left{0};
    int32 top{0};
    int32 right{0};
    int32 bottom{0};
    int32 getWidth() const noexcept { return right - left; }
    int32 getHeight() const noexcept { return bottom - top; }
};

class IPlugFrame;

class IPlugView : public FUnknown {
public:
    virtual tresult VST3_API isPlatformTypeSupported(FIDString type) = 0;
    virtual tresult VST3_API attached(void* parent, FIDString type) = 0;
    virtual tresult VST3_API removed() = 0;
    virtual tresult VST3_API onWheel(float distance) = 0;
    virtual tresult VST3_API onKeyDown(char16 key, int16 keyCode, int16 modifiers) = 0;
    virtual tresult VST3_API onKeyUp(char16 key, int16 keyCode, int16 modifiers) = 0;
    virtual tresult VST3_API getSize(ViewRect* size) = 0;
    virtual tresult VST3_API onSize(ViewRect* newSize) = 0;
    virtual tresult VST3_API onFocus(TBool state) = 0;
    virtual tresult VST3_API setFrame(IPlugFrame* frame) = 0;
    virtual tresult VST3_API canResize() = 0;
    virtual tresult VST3_API checkSizeConstraint(ViewRect* rect) = 0;
};

class IPlugFrame : public FUnknown {
public:
    virtual tresult VST3_API resizeView(IPlugView* view, ViewRect* newSize) = 0;
};

class IComponentHandler : public FUnknown {
public:
    virtual tresult VST3_API beginEdit(ParamID id) = 0;
    virtual tresult VST3_API performEdit(ParamID id, ParamValue valueNormalized) = 0;
    virtual tresult VST3_API endEdit(ParamID id) = 0;
    virtual tresult VST3_API restartComponent(int32 flags) = 0;
};

class IEditController : public IPluginBase {
public:
    virtual tresult    VST3_API setComponentState(IBStream* state) = 0;
    virtual tresult    VST3_API setState(IBStream* state) = 0;
    virtual tresult    VST3_API getState(IBStream* state) = 0;
    virtual int32      VST3_API getParameterCount() = 0;
    virtual tresult    VST3_API getParameterInfo(int32 paramIndex, ParameterInfo& info) = 0;
    virtual tresult    VST3_API getParamStringByValue(ParamID id, ParamValue valueNormalized, char16 string[128]) = 0;
    virtual tresult    VST3_API getParamValueByString(ParamID id, char16* string, ParamValue& valueNormalized) = 0;
    virtual ParamValue VST3_API normalizedParamToPlain(ParamID id, ParamValue valueNormalized) = 0;
    virtual ParamValue VST3_API plainParamToNormalized(ParamID id, ParamValue plainValue) = 0;
    virtual ParamValue VST3_API getParamNormalized(ParamID id) = 0;
    virtual tresult    VST3_API setParamNormalized(ParamID id, ParamValue value) = 0;
    virtual tresult    VST3_API setComponentHandler(IComponentHandler* handler) = 0;
    virtual IPlugView* VST3_API createView(FIDString name) = 0;
};

class IHostApplication : public FUnknown {
public:
    virtual tresult VST3_API getName(char16 name[128]) = 0;
    virtual tresult VST3_API createInstance(TUID cid, TUID _iid, void** obj) = 0;
};

class IConnectionPoint : public FUnknown {
public:
    virtual tresult VST3_API connect(IConnectionPoint* other) = 0;
    virtual tresult VST3_API disconnect(IConnectionPoint* other) = 0;
    virtual tresult VST3_API notify(FUnknown* message) = 0;
};

} // namespace vst3abi

// ============================================================================
// High-Level VST3 Scanner & AudioNode Host
// ============================================================================

struct Vst3PluginInfo {
    std::string filePath;
    std::string pluginId;      // "vst3:<32-hex-cid>"
    std::array<int8_t, 16> cid{};
    std::string name;
    std::string vendor;
    std::string version;
    std::string subCategories;
    bool isInstrument{false};
    bool hasGui{true};
};

class Vst3Scanner {
public:
    static std::vector<Vst3PluginInfo> scanBinaryFile(const std::string& filePath, std::string* outError = nullptr);
    static std::vector<std::string> collectVst3BinariesInDir(const std::string& rootDir);
};

class Vst3PluginNode final : public AudioNode {
public:
    static constexpr size_t kMaxCachedParams = 128;
    static constexpr size_t kMaxBlockEvents  = 512;

    Vst3PluginNode();
    ~Vst3PluginNode() override;

    bool load(const std::string& filePath, const std::array<int8_t, 16>& cid,
              const std::string& displayName, bool isInstrumentHint, std::string* outError = nullptr);
    bool isLoaded() const noexcept { return component_ != nullptr && processor_ != nullptr; }
    bool hasNativeGui() const noexcept { return controller_ != nullptr; }

    // Create a VST3 IPlugView for native Win32 HWND embedding (caller must call removed()+release())
    vst3abi::IPlugView* createEditorView() const;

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

    std::vector<uint8_t> saveState() const override;
    bool loadState(const uint8_t* data, size_t size) override;

    struct ModuleHandle;

private:
    struct ParamSlot {
        ParameterDescriptor desc;
        vst3abi::ParamID vstParamId{0};
        std::atomic<float> value{0.0f};
    };

    struct PendingParamEvent {
        vst3abi::ParamID vstParamId{0};
        double value{0.0};
    };

    class HostAppImpl;
    class ComponentHandlerImpl;
    class EventListImpl;
    class ParamChangesImpl;

    void deactivateIfNeeded();
    void onControllerPerformEdit(vst3abi::ParamID id, double normalizedValue);

    std::shared_ptr<ModuleHandle> module_;
    std::unique_ptr<HostAppImpl> hostApp_;
    std::unique_ptr<ComponentHandlerImpl> componentHandler_;
    std::unique_ptr<EventListImpl> inputEvents_;
    std::unique_ptr<EventListImpl> outputEvents_;
    std::unique_ptr<ParamChangesImpl> inputParamChanges_;
    std::unique_ptr<ParamChangesImpl> outputParamChanges_;

    vst3abi::IComponent* component_{nullptr};
    vst3abi::IAudioProcessor* processor_{nullptr};
    vst3abi::IEditController* controller_{nullptr};
    bool controllerIsSameAsComponent_{false};
    bool connectionLinked_{false};

    std::string filePath_;
    std::string pluginId_;
    std::string name_{"VST3 Plugin"};
    NodeKind kind_{NodeKind::Instrument};
    bool active_{false};
    bool processing_{false};
    double sampleRate_{kDefaultSampleRate};
    int32_t maxBlockFrames_{kMaxBlockFrames};
    int32_t latencySamples_{0};
    int64_t samplePos_{0};
    int32_t numAudioInputs_{0};
    int32_t numAudioOutputs_{0};

    std::vector<std::unique_ptr<ParamSlot>> params_;
    std::unordered_map<uint32_t, size_t> paramIdToIndex_;
    LockFreeRingBuffer<PendingParamEvent, 256> pendingParamQueue_;

    // Pre-allocated audio scratch buffers (RT-safe, up to 8 channels for plugins with multi-channel main bus)
    static constexpr size_t kMaxBusChannels = 8;
    std::array<std::array<float, kMaxBlockFrames>, kMaxBusChannels> inBufs_{};
    std::array<std::array<float, kMaxBlockFrames>, kMaxBusChannels> outBufs_{};
    std::array<float*, kMaxBusChannels> inPtrs_{};
    std::array<float*, kMaxBusChannels> outPtrs_{};
    std::vector<vst3abi::AudioBusBuffers> inBusArr_;
    std::vector<vst3abi::AudioBusBuffers> outBusArr_;
};

} // namespace irideswave
