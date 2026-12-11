#pragma once

#include <atomic>
#include <vector>
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

/**
 * Lightweight stereo ping-pong delay (used on Return A or track FX chain).
 * Supports tempo-synced dotted-8th / 1/4 delay, feedback, damping LP, and dry/wet.
 */
class StereoDelayNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kTimeBeats = 0, // [0.125 .. 2.0] beats
        kFeedback  = 1, // [0.0 .. 0.85]
        kDamping   = 2, // [0.0 .. 1.0]
        kMix       = 3  // [0.0 .. 1.0] (1.0 when used on a Return bus)
    };

    explicit StereoDelayNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Stereo Delay"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:stereo-delay"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 4; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    double sampleRate_{kDefaultSampleRate};
    std::vector<float> bufL_;
    std::vector<float> bufR_;
    int32_t writePos_{0};
    int32_t maxDelaySamples_{0};
    float lpStateL_{0.0f};
    float lpStateR_{0.0f};

    std::atomic<float> timeBeats_{0.75f}; // Dotted 8th default
    std::atomic<float> feedback_{0.42f};
    std::atomic<float> damping_{0.35f};
    std::atomic<float> mix_{0.30f};
};

/**
 * Lightweight Schroeder/Freeverb-style stereo reverb (used on Return B or track FX).
 */
class SimpleReverbNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kRoomSize = 0,
        kDamping  = 1,
        kWidth    = 2,
        kMix      = 3
    };

    explicit SimpleReverbNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Hall Reverb"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:hall-reverb"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 4; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Comb {
        std::vector<float> buf;
        int32_t idx{0};
        float filterStore{0.0f};
        IRIDES_RT_SAFE float process(float in, float feedback, float damp) noexcept {
            const float out = buf[static_cast<size_t>(idx)];
            filterStore = out * (1.0f - damp) + filterStore * damp;
            buf[static_cast<size_t>(idx)] = in + filterStore * feedback;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return out;
        }
    };
    struct Allpass {
        std::vector<float> buf;
        int32_t idx{0};
        IRIDES_RT_SAFE float process(float in) noexcept {
            const float bufOut = buf[static_cast<size_t>(idx)];
            const float out = -in + bufOut;
            buf[static_cast<size_t>(idx)] = in + bufOut * 0.5f;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return out;
        }
    };

    static constexpr int32_t kNumCombs = 4;
    static constexpr int32_t kNumAllpasses = 2;
    Comb combL_[kNumCombs];
    Comb combR_[kNumCombs];
    Allpass apL_[kNumAllpasses];
    Allpass apR_[kNumAllpasses];

    std::atomic<float> roomSize_{0.72f};
    std::atomic<float> damping_{0.4f};
    std::atomic<float> width_{0.85f};
    std::atomic<float> mix_{0.35f};
};

/**
 * RT-safe Stereo State-Variable Filter (Lowpass / Highpass / Bandpass + Drive + Dry/Wet).
 */
class StudioFilterNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kMode      = 0, // 0 = Lowpass, 1 = Highpass, 2 = Bandpass
        kCutoff    = 1, // [0.0 .. 1.0] mapped exponentially 40Hz..18kHz
        kResonance = 2, // [0.0 .. 1.0]
        kDrive     = 3, // [0.0 .. 1.0]
        kMix       = 4  // [0.0 .. 1.0]
    };

    StudioFilterNode() = default;

    const char* getName() const noexcept override { return "IridesWave Studio Filter"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:studio-filter"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 5; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    double sampleRate_{kDefaultSampleRate};
    float ic1L_{0.0f}, ic2L_{0.0f};
    float ic1R_{0.0f}, ic2R_{0.0f};
    float smoothedCutoff_{0.68f};
    float smoothedReso_{0.24f};

    std::atomic<float> mode_{0.0f};
    std::atomic<float> cutoff_{0.68f};
    std::atomic<float> resonance_{0.24f};
    std::atomic<float> drive_{0.12f};
    std::atomic<float> mix_{1.0f};
};

/**
 * 3-Band Parametric Stereo Equalizer (Low Shelf 120Hz, Sweepable Mid Bell, High Shelf 6.5kHz).
 */
class ParametricEq3Node final : public AudioNode {
public:
    enum ParamId : int32_t {
        kLowDb    = 0, // -12 .. +12 dB
        kMidDb    = 1, // -12 .. +12 dB
        kMidFreq  = 2, // 0..1 mapped 220Hz .. 5.5kHz
        kHighDb   = 3  // -12 .. +12 dB
    };

    ParametricEq3Node() = default;

    const char* getName() const noexcept override { return "IridesWave 3-Band EQ"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:eq3"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 4; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct BiquadState {
        float z1L{0.0f}, z2L{0.0f};
        float z1R{0.0f}, z2R{0.0f};
        void reset() noexcept { z1L = z2L = z1R = z2R = 0.0f; }
    };
    double sampleRate_{kDefaultSampleRate};
    BiquadState lowSt_, midSt_, highSt_;

    std::atomic<float> lowDb_{0.0f};
    std::atomic<float> midDb_{0.0f};
    std::atomic<float> midFreq_{0.48f};
    std::atomic<float> highDb_{0.0f};
};

/**
 * Stereo VCA/Optical Bus Compressor (Threshold, Ratio, Attack, Release, Makeup Gain).
 */
class StudioCompressorNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kThresholdDb = 0, // -36 .. 0 dB
        kRatio       = 1, // 1 .. 12 : 1
        kAttack      = 2, // 0 .. 1 (1ms .. 80ms)
        kRelease     = 3, // 0 .. 1 (30ms .. 600ms)
        kMakeupDb    = 4  // 0 .. 18 dB
    };

    StudioCompressorNode() = default;
    bool acceptsDetector() const noexcept override { return true; }
    float gainReductionDb() const noexcept override { return reductionDb_.load(std::memory_order_relaxed); }

    const char* getName() const noexcept override { return "IridesWave Studio Comp"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:compressor"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 5; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    double sampleRate_{kDefaultSampleRate};
    float envDb_{-60.0f};
    std::atomic<float> reductionDb_{0.f};

    std::atomic<float> thresholdDb_{-14.0f};
    std::atomic<float> ratio_{4.0f};
    std::atomic<float> attack_{0.22f};
    std::atomic<float> release_{0.35f};
    std::atomic<float> makeupDb_{3.0f};
};

/**
 * Stereo BBD Chorus / Ensemble Modulator (Rate, Depth, Base Delay, Mix).
 */
class ChorusEnsembleNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kRate  = 0, // 0..1 (0.15Hz .. 5.5Hz)
        kDepth = 1, // 0..1
        kDelay = 2, // 0..1 (3ms .. 24ms)
        kMix   = 3  // 0..1
    };

    ChorusEnsembleNode() = default;

    const char* getName() const noexcept override { return "IridesWave Chorus Ensemble"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:chorus"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 4; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    double sampleRate_{kDefaultSampleRate};
    std::vector<float> bufL_;
    std::vector<float> bufR_;
    int32_t writePos_{0};
    double lfoPhase_{0.0};

    std::atomic<float> rate_{0.28f};
    std::atomic<float> depth_{0.48f};
    std::atomic<float> delay_{0.38f};
    std::atomic<float> mix_{0.42f};
};

/**
 * Warm Asymmetric Tube Overdrive + Lo-Fi Bit/Sample Crush Shaper.
 */
class TubeOverdriveNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kDrive = 0, // 0..1
        kTone  = 1, // 0..1
        kCrush = 2, // 0..1
        kMix   = 3  // 0..1
    };

    TubeOverdriveNode() = default;

    const char* getName() const noexcept override { return "IridesWave Tube Overdrive"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:drive"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 4; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    float lpL_{0.0f}, lpR_{0.0f};
    float holdL_{0.0f}, holdR_{0.0f};
    float holdCounter_{0.0f};

    std::atomic<float> drive_{0.42f};
    std::atomic<float> tone_{0.68f};
    std::atomic<float> crush_{0.0f};
    std::atomic<float> mix_{0.65f};
};

/**
 * Smooth brickwall-ish master bus soft limiter with DC blocker.
 */
class MasterLimiter {
public:
    void prepare(double sampleRate) noexcept;
    void reset() noexcept;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, float masterGain) noexcept;

private:
    float dcPrevInL_{0.0f}, dcPrevOutL_{0.0f};
    float dcPrevInR_{0.0f}, dcPrevOutR_{0.0f};
    float env_{0.0f};
    float releaseCoeff_{0.9995f};
};

} // namespace irideswave
