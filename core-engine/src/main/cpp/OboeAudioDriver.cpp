#include "OboeAudioDriver.h"
#include <android/log.h>

#define LOG_TAG "IridesOboeDriver"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace irideswave::android {

OboeAudioDriver::OboeAudioDriver(DawEngine& engine) : engine_(engine) {}

OboeAudioDriver::~OboeAudioDriver() {
    stop();
}

bool OboeAudioDriver::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    return openAndStartLocked();
}

bool OboeAudioDriver::restart() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    return openAndStartLocked();
}

bool OboeAudioDriver::setOutputDeviceId(int32_t deviceId) {
    const int32_t normalized = (deviceId > 0) ? deviceId : oboe::kUnspecified;
    const int32_t prev = outputDeviceId_.exchange(normalized, std::memory_order_relaxed);
    if (prev == normalized && running_.load(std::memory_order_acquire)) {
        return true;
    }
    if (!running_.load(std::memory_order_acquire)) {
        return true;
    }
    std::lock_guard<std::mutex> lock(streamMutex_);
    return openAndStartLocked();
}

void OboeAudioDriver::setBufferMultiplier(int32_t mult) noexcept {
    const int32_t clamped = std::clamp(mult, 1, 4);
    bufferMultiplier_.store(clamped, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (stream_) {
        const int32_t burst = stream_->getFramesPerBurst();
        auto res = stream_->setBufferSizeInFrames(burst * clamped);
        if (res) {
            bufferSizeFrames_.store(res.value(), std::memory_order_relaxed);
        }
    }
}

void OboeAudioDriver::stop() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    running_.store(false, std::memory_order_release);
    if (stream_) {
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }
}

bool OboeAudioDriver::openAndStartLocked() {
    if (stream_) {
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }

    oboe::AudioStreamBuilder builder;
    const int32_t targetDevId = outputDeviceId_.load(std::memory_order_relaxed);
    if (targetDevId > 0) {
        builder.setDeviceId(targetDevId);
    }
    builder.setDirection(oboe::Direction::Output)
           ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
           ->setSharingMode(oboe::SharingMode::Exclusive)
           ->setFormat(oboe::AudioFormat::Float)
           ->setChannelCount(oboe::ChannelCount::Stereo)
           ->setUsage(oboe::Usage::Media)
           ->setContentType(oboe::ContentType::Music)
           ->setDataCallback(this)
           ->setErrorCallback(this);

    oboe::Result res = builder.openStream(stream_);
    if ((res != oboe::Result::OK || !stream_) && targetDevId > 0) {
        // Selected output device may have disconnected -> fall back safely to system default!
        LOGE("Preferred output device %d unavailable (%s); falling back to default", targetDevId, oboe::convertToText(res));
        outputDeviceId_.store(oboe::kUnspecified, std::memory_order_relaxed);
        builder.setDeviceId(oboe::kUnspecified);
        res = builder.openStream(stream_);
    }
    if (res != oboe::Result::OK || !stream_) {
        LOGE("Failed to open Oboe stream: %s", oboe::convertToText(res));
        return false;
    }

    const int32_t sr = stream_->getSampleRate();
    const int32_t burst = stream_->getFramesPerBurst();
    const int32_t mult = std::clamp(bufferMultiplier_.load(std::memory_order_relaxed), 1, 4);
    auto bufRes = stream_->setBufferSizeInFrames(burst * mult);

    sampleRate_.store(sr, std::memory_order_relaxed);
    framesPerBurst_.store(burst, std::memory_order_relaxed);
    bufferSizeFrames_.store(bufRes ? bufRes.value() : (burst * mult), std::memory_order_relaxed);

    engine_.prepare(static_cast<double>(sr), std::max(burst * 4, 512));
    engine_.setParallelProcessingEnabled(true);

    res = stream_->requestStart();
    if (res != oboe::Result::OK) {
        LOGE("Failed to start Oboe stream: %s", oboe::convertToText(res));
        stream_->close();
        stream_.reset();
        return false;
    }

    running_.store(true, std::memory_order_release);
    LOGI("Oboe stream started: SR=%d Hz, burst=%d frames, API=%d",
         sr, burst, static_cast<int>(stream_->getAudioApi()));
    return true;
}

oboe::DataCallbackResult OboeAudioDriver::onAudioReady(oboe::AudioStream*,
                                                       void* audioData,
                                                       int32_t numFrames) {
    auto* out = static_cast<float*>(audioData);
    engine_.renderInterleaved(out, numFrames);
    return oboe::DataCallbackResult::Continue;
}

void OboeAudioDriver::onErrorAfterClose(oboe::AudioStream*, oboe::Result error) {
    if (error == oboe::Result::ErrorDisconnected && running_.load(std::memory_order_acquire)) {
        LOGI("Audio device disconnected; reopening Oboe stream...");
        std::lock_guard<std::mutex> lock(streamMutex_);
        openAndStartLocked();
    }
}

} // namespace irideswave::android
