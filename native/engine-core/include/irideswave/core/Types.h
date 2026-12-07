#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace irideswave {

// ============================================================================
// Engine compile-time capacity limits (pre-allocated for strict RT-safety)
// ============================================================================
constexpr int32_t kMaxBlockFrames      = 2048;
constexpr int32_t kInitialTrackCapacity = 64;
constexpr int32_t kMaxTracks           = 256; // Soft legacy constant; DawEngine grows dynamically without hard cap
constexpr int32_t kMaxScenes           = 16;
constexpr int32_t kMaxDevicesPerTrack  = 8;
constexpr int32_t kMaxReturnBuses      = 2;
constexpr int32_t kMaxBlockMidiEvents  = 256;
constexpr int32_t kMaxClipNotes        = 1024;
constexpr double  kDefaultSampleRate   = 48000.0;
constexpr double  kDefaultBpm          = 120.0;
constexpr int32_t kPpqn                = 960; // Ticks per quarter note

constexpr float kPi    = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

// Real-time safety documentation markers
#define IRIDES_RT_SAFE
#define IRIDES_CONTROL_THREAD

// ============================================================================
// Non-owning stereo planar audio buffer view (zero allocation on audio thread)
// ============================================================================
struct StereoBufferView {
    float* left{nullptr};
    float* right{nullptr};
    int32_t numFrames{0};

    IRIDES_RT_SAFE void clear() noexcept {
        if (left && numFrames > 0) {
            std::memset(left, 0, static_cast<size_t>(numFrames) * sizeof(float));
        }
        if (right && numFrames > 0) {
            std::memset(right, 0, static_cast<size_t>(numFrames) * sizeof(float));
        }
    }

    IRIDES_RT_SAFE void copyFrom(const StereoBufferView& src) noexcept {
        const int32_t n = std::min(numFrames, src.numFrames);
        if (n <= 0) return;
        std::memcpy(left, src.left, static_cast<size_t>(n) * sizeof(float));
        std::memcpy(right, src.right, static_cast<size_t>(n) * sizeof(float));
    }

    IRIDES_RT_SAFE void addFrom(const StereoBufferView& src, float gainL, float gainR) noexcept {
        const int32_t n = std::min(numFrames, src.numFrames);
        for (int32_t i = 0; i < n; ++i) {
            left[i]  += src.left[i] * gainL;
            right[i] += src.right[i] * gainR;
        }
    }

    IRIDES_RT_SAFE void sanitize() noexcept {
        for (int32_t i = 0; i < numFrames; ++i) {
            if (!std::isfinite(left[i]))  left[i]  = 0.0f;
            if (!std::isfinite(right[i])) right[i] = 0.0f;
            left[i]  = std::clamp(left[i], -4.0f, 4.0f);
            right[i] = std::clamp(right[i], -4.0f, 4.0f);
        }
    }
};

// ============================================================================
// Fixed-capacity owning stereo planar buffer (allocated once in prepare())
// ============================================================================
struct StereoBuffer {
    float left[kMaxBlockFrames]{};
    float right[kMaxBlockFrames]{};

    IRIDES_RT_SAFE StereoBufferView view(int32_t numFrames) noexcept {
        return StereoBufferView{left, right, std::min(numFrames, kMaxBlockFrames)};
    }
};

// ============================================================================
// Audio math helpers
// ============================================================================
inline float midiNoteToHz(int32_t note) noexcept {
    return 440.0f * std::pow(2.0f, (static_cast<float>(note) - 69.0f) / 12.0f);
}

inline float dbToLinear(float db) noexcept {
    if (db <= -96.0f) return 0.0f;
    return std::pow(10.0f, db * 0.05f);
}

inline float linearToDb(float lin) noexcept {
    if (lin <= 1e-5f) return -96.0f;
    return 20.0f * std::log10(lin);
}

inline float softClipTanh(float x) noexcept {
    // Fast smooth limiter ceiling around +/-1.0
    if (x > 3.0f) return 1.0f;
    if (x < -3.0f) return -1.0f;
    const float x2 = x * x;
    return x * (27.0f + x2) / (27.0f + 9.0f * x2);
}

// ============================================================================
// Equal-power stereo pan law (-3 dB center)
// ============================================================================
inline void computeEqualPowerPan(float pan, float& gainL, float& gainR) noexcept {
    const float clamped = std::clamp(pan, -1.0f, 1.0f);
    const float angle = (clamped + 1.0f) * 0.25f * kPi; // [0, pi/2]
    gainL = std::cos(angle);
    gainR = std::sin(angle);
}

// ============================================================================
// Metering snapshot (lock-free atomic publication from audio thread to UI)
// ============================================================================
struct MeterValues {
    float peakL{0.0f};
    float peakR{0.0f};
    float rmsL{0.0f};
    float rmsR{0.0f};
};

// ============================================================================
// Ableton-style Global Launch Quantization grid
// ============================================================================
enum class LaunchQuantize : int32_t {
    None     = 0,  // Immediate launch
    Beat1_4  = 1,  // Next quarter note (1 beat)
    Bar1_2   = 2,  // Next half bar (2 beats in 4/4)
    Bar1     = 3,  // Next bar boundary (Ableton default: 1 Bar)
    Bar2     = 4,  // Next 2-bar boundary
    Bar4     = 5   // Next 4-bar boundary
};

enum class ClipPlayState : int32_t {
    Empty    = 0,
    Stopped  = 1,
    Queued   = 2,  // Blinking green in Ableton: waiting for quantize boundary
    Playing  = 3,  // Solid green with phase progress
    Stopping = 4   // Blinking stop: waiting for quantize boundary to stop
};

} // namespace irideswave
