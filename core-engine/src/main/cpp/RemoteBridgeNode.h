#pragma once

#include <array>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>
#include "irideswave/bridge/BridgeProtocol.h"
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave::android {

/**
 * RT-Safe LAN / USB PC Plugin Bridge AudioNode:
 *  - Connects over TCP (TCP_NODELAY) to desktop IridesBridgeServer.
 *  - Real-time playback path:
 *      - Audio thread NEVER blocks on sockets!
 *      - Outgoing MIDI + dry stereo audio blocks are pushed to a lock-free SPSC queue.
 *      - Dedicated worker thread exchanges frames with the PC server and writes wet stereo
 *        audio into a lock-free PCM ring buffer read by the audio thread.
 *      - Smooth fade-out/fade-in prevents clicks on transient Wi-Fi jitter.
 *  - Offline bounce / export path (`offlineSync = true`):
 *      - Executes deterministic synchronous block-by-block RPC so WAV/MP3/M4A/FLAC exports
 *        capture 100% sample-accurate PC VST/CLAP audio with zero latency shift.
 */
class RemoteBridgeNode final : public AudioNode {
public:
    static constexpr size_t kMaxBlockMidi = 128;
    static constexpr size_t kOutRingCapacitySamples = 131072; // 65,536 stereo frames (~1.36s @ 48kHz)
    static constexpr int32_t kFadeFrames = 128;

    RemoteBridgeNode();
    ~RemoteBridgeNode() override;

    bool connect(
        const std::string& host,
        int32_t port,
        const std::string& remotePluginId,
        bool isInstrument,
        double sampleRate,
        int32_t maxBlockFrames,
        bool offlineSync,
        std::string* outError = nullptr
    );

    bool isConnected() const noexcept { return connected_.load(std::memory_order_acquire); }
    bool openRemoteGui();
    int32_t getLastRttMicros() const noexcept { return lastRttUs_.load(std::memory_order_relaxed); }

    const char* getName() const noexcept override { return displayName_.c_str(); }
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
    int32_t getLatencySamples() const noexcept override { return latencySamples_.load(std::memory_order_relaxed); }

private:
    struct ParamSlot {
        ParameterDescriptor desc;
        std::atomic<float> value{0.0f};
    };

    struct PendingParam {
        int32_t paramId{0};
        float value{0.0f};
    };

    struct OutgoingBlock {
        uint32_t numFrames{0};
        uint16_t midiCount{0};
        uint8_t hasDryAudio{0};
        uint8_t transportPlaying{0};
        float sampleRate{48000.0f};
        std::array<bridge::WireMidiEvent, kMaxBlockMidi> midi{};
        std::array<float, kMaxBlockFrames * 2> dryInterleaved{};
    };

    bool sendAll(const uint8_t* data, size_t len);
    bool recvAll(uint8_t* data, size_t len);
    bool sendFrame(bridge::MsgType type, uint16_t sessionId, const void* payload, uint32_t payloadSize);
    bool recvFrame(bridge::FrameHeader& outHeader, std::vector<uint8_t>& outPayload);
    bool processBatchSync(
        uint32_t numFrames,
        float sampleRate,
        uint8_t hasDryAudio,
        uint8_t transportPlaying,
        const bridge::WireMidiEvent* midiEvents,
        uint16_t midiCount,
        const float* dryInterleaved,
        std::vector<float>& outInterleaved
    );
    bool processBlockSync(const OutgoingBlock& blk, std::vector<float>& outInterleaved);
    void appendAllNotesOffEvents(std::vector<bridge::WireMidiEvent>& outMidi);
    void trackSentMidiEvents(const bridge::WireMidiEvent* events, size_t count);
    void workerLoop();
    void closeSocket();

    int sockFd_{-1};
    std::mutex sockMutex_;
    std::atomic<bool> connected_{false};
    std::atomic<bool> stopWorker_{false};
    std::thread workerThread_;
    std::mutex wakeMutex_;
    std::condition_variable wakeCv_;

    std::string host_;
    int32_t port_{bridge::kDefaultBridgeTcpPort};
    std::string pluginId_;
    std::string displayName_{"PC Remote Plugin"};
    NodeKind kind_{NodeKind::Instrument};
    uint16_t sessionId_{0};
    double sampleRate_{kDefaultSampleRate};
    int32_t maxBlockFrames_{kMaxBlockFrames};
    bool offlineSync_{false};
    uint32_t seqCounter_{0};

    std::atomic<int32_t> latencySamples_{0};
    std::atomic<int32_t> lastRttUs_{0};
    std::atomic<int32_t> currentBatchFrames_{512};
    std::atomic<bool> guiRequestPending_{false};
    std::atomic<bool> pendingAllNotesOff_{false};
    std::atomic<bool> pendingResetFlush_{false};

    std::vector<std::unique_ptr<ParamSlot>> params_;
    LockFreeRingBuffer<PendingParam, 256> pendingParams_;
    LockFreeRingBuffer<OutgoingBlock, 64> outgoingBlocks_;
    LockFreeRingBuffer<bridge::WireMidiEvent, 1024> pendingMidi_;

    // Active MIDI note state (owned by worker thread in live mode, audio thread in offlineSync mode)
    std::array<bool, 128> activeNotes_{};
    std::array<uint8_t, 128> activeNoteChannels_{};

    // Audio-thread staging block (avoids 17KB stack allocation in Oboe callback)
    OutgoingBlock rtStagingBlock_{};

    // Lock-free SPSC stereo PCM output ring buffer (interleaved L, R float32)
    std::array<float, kOutRingCapacitySamples> pcmRing_{};
    std::atomic<size_t> pcmWritePos_{0};
    std::atomic<size_t> pcmReadPos_{0};
    bool primed_{false};
    int32_t fadeInRemaining_{0};
    int32_t fadeOutRemaining_{0};
    float fadeOutStartL_{0.0f};
    float fadeOutStartR_{0.0f};
    float lastSampleL_{0.0f};
    float lastSampleR_{0.0f};

    std::vector<uint8_t> scratchTx_;
    std::vector<uint8_t> scratchRx_;
    std::vector<float> syncOutInterleaved_;
};

} // namespace irideswave::android
