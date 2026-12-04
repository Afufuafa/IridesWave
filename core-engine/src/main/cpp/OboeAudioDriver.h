#pragma once

#include <atomic>
#include <memory>
#include <mutex>
#include <oboe/Oboe.h>
#include "irideswave/engine/DawEngine.h"

namespace irideswave::android {

/**
 * Low-latency Oboe (AAudio Exclusive) audio driver wrapping irideswave::DawEngine.
 * Handles headphone/USB-DAC hot-plug restarts transparently off the audio thread.
 */
class OboeAudioDriver final : public oboe::AudioStreamDataCallback,
                              public oboe::AudioStreamErrorCallback {
public:
    explicit OboeAudioDriver(DawEngine& engine);
    ~OboeAudioDriver() override;

    bool start();
    void stop();
    bool restart();
    void setBufferMultiplier(int32_t mult) noexcept;
    bool setOutputDeviceId(int32_t deviceId);
    int32_t getOutputDeviceId() const noexcept { return outputDeviceId_.load(std::memory_order_relaxed); }
    int32_t getBufferMultiplier() const noexcept { return bufferMultiplier_.load(std::memory_order_relaxed); }

    int32_t getSampleRate() const noexcept { return sampleRate_.load(std::memory_order_relaxed); }
    int32_t getFramesPerBurst() const noexcept { return framesPerBurst_.load(std::memory_order_relaxed); }
    int32_t getBufferSizeInFrames() const noexcept { return bufferSizeFrames_.load(std::memory_order_relaxed); }
    bool isRunning() const noexcept { return running_.load(std::memory_order_relaxed); }

    // oboe::AudioStreamDataCallback
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream,
                                          void* audioData,
                                          int32_t numFrames) override;

    // oboe::AudioStreamErrorCallback
    void onErrorAfterClose(oboe::AudioStream* stream, oboe::Result error) override;

private:
    bool openAndStartLocked();

    DawEngine& engine_;
    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<int32_t> sampleRate_{48000};
    std::atomic<int32_t> framesPerBurst_{192};
    std::atomic<int32_t> bufferSizeFrames_{384};
    std::atomic<int32_t> bufferMultiplier_{2};
    std::atomic<int32_t> outputDeviceId_{0}; // 0 = oboe::kUnspecified (system default)
    std::atomic<bool> running_{false};
};

} // namespace irideswave::android
