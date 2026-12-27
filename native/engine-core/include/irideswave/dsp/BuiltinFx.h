#pragma once

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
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
 * 6-stage stereo quadrature Jet Phaser with soft-limited bipolar feedback.
 */
class StereoPhaserNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kRate     = 0, // 0..1 (0.08Hz .. 6.0Hz)
        kDepth    = 1, // 0..1
        kFeedback = 2, // -0.9 .. +0.9
        kCenter   = 3, // 0..1 (180Hz .. 4200Hz)
        kMix      = 4  // 0..1
    };

    StereoPhaserNode() = default;

    const char* getName() const noexcept override { return "IridesWave Jet Phaser"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:phaser"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 5; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    static constexpr int32_t kStages = 6;
    double sampleRate_{kDefaultSampleRate};
    float apStateL_[kStages]{};
    float apStateR_[kStages]{};
    float fbL_{0.0f};
    float fbR_{0.0f};
    double lfoPhase_{0.0};

    std::atomic<float> rate_{0.32f};
    std::atomic<float> depth_{0.68f};
    std::atomic<float> feedback_{0.45f};
    std::atomic<float> center_{0.48f};
    std::atomic<float> mix_{0.50f};
};

/**
 * Stereo cubic-interpolated Tape / Jet Flanger with 120-deg stereo LFO & bipolar feedback.
 */
class StereoFlangerNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kRate     = 0, // 0..1 (0.05Hz .. 5.0Hz)
        kDepth    = 1, // 0..1
        kFeedback = 2, // -0.88 .. +0.88
        kManual   = 3, // 0..1 (0.3ms .. 8.0ms)
        kMix      = 4  // 0..1
    };

    StereoFlangerNode() = default;

    const char* getName() const noexcept override { return "IridesWave Tape Flanger"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:flanger"; }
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
    std::vector<float> bufL_;
    std::vector<float> bufR_;
    int32_t writePos_{0};
    double lfoPhase_{0.0};

    std::atomic<float> rate_{0.26f};
    std::atomic<float> depth_{0.62f};
    std::atomic<float> feedback_{0.52f};
    std::atomic<float> manual_{0.28f};
    std::atomic<float> mix_{0.50f};
};

/**
 * Smooth click-free Auto-Pan & Tremolo modulator with continuous sine-to-gate morphing.
 */
class AutoPanTremoloNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kRate  = 0, // 0..1 (0.25Hz .. 14.0Hz)
        kDepth = 1, // 0..1
        kPhase = 2, // 0..1 (0 deg mono tremolo .. 180 deg auto-pan)
        kShape = 3, // 0..1 (0 = sine, 1 = soft-gated square)
        kMix   = 4  // 0..1
    };

    AutoPanTremoloNode() = default;

    const char* getName() const noexcept override { return "IridesWave Auto-Pan & Tremolo"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:tremolo"; }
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
    double lfoPhase_{0.0};
    float smoothedDepth_{0.65f};
    float smoothedPhase_{0.50f};

    std::atomic<float> rate_{0.40f};
    std::atomic<float> depth_{0.65f};
    std::atomic<float> phase_{0.50f};
    std::atomic<float> shape_{0.20f};
    std::atomic<float> mix_{1.0f};
};

/**
 * Ethereal 6-comb stereo Shimmer Reverb with feedback +12 semitone dual-tap Hann pitch shifter.
 */
class ShimmerReverbNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kDecay   = 0, // 0..1
        kShimmer = 1, // 0..1 (octave-up feedback injection)
        kDamping = 2, // 0..1
        kTone    = 3, // 0..1 (wet lowpass brightness)
        kMix     = 4  // 0..1
    };

    explicit ShimmerReverbNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Shimmer Reverb"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:shimmer"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 5; }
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
            buf[static_cast<size_t>(idx)] = softClipTanh(in + filterStore * feedback);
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

    static constexpr int32_t kNumCombs = 6;
    static constexpr int32_t kNumAllpasses = 2;
    double sampleRate_{kDefaultSampleRate};
    Comb combL_[kNumCombs];
    Comb combR_[kNumCombs];
    Allpass apL_[kNumAllpasses];
    Allpass apR_[kNumAllpasses];

    // Dual-head Hann-window octave-up (+12 st) pitch shifter buffers (pre-allocated in prepare())
    std::vector<float> pitchBufL_;
    std::vector<float> pitchBufR_;
    int32_t pitchWritePos_{0};
    float grainPhaseL_{0.0f};
    float grainPhaseR_{0.25f};
    float shimmerFbL_{0.0f};
    float shimmerFbR_{0.0f};
    float hpStateL_{0.0f};
    float hpStateR_{0.0f};
    float toneStateL_{0.0f};
    float toneStateR_{0.0f};

    std::atomic<float> decay_{0.78f};
    std::atomic<float> shimmer_{0.48f};
    std::atomic<float> damping_{0.38f};
    std::atomic<float> tone_{0.65f};
    std::atomic<float> mix_{0.38f};
};

/**
 * Mid/Side Stereo Imager with 2-pole Bass Mono high-pass on Side, Haas micro-delay & soft clip.
 */
class StereoWidenerNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kWidth    = 0, // 0.0 .. 2.0 (0 = mono, 1 = unity, 2 = extra wide)
        kBassMono = 1, // 0..1 (40Hz .. 300Hz Side HPF)
        kHaas     = 2, // 0..1 (0 .. 18ms right-channel micro-delay)
        kOutput   = 3  // 0.25 .. 1.5
    };

    StereoWidenerNode() = default;

    const char* getName() const noexcept override { return "IridesWave Stereo Imager"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:widener"; }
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
    float sideZ1_{0.0f}, sideZ2_{0.0f};
    std::vector<float> haasBuf_;
    int32_t haasWritePos_{0};
    float smoothedHaasSamples_{0.0f};

    std::atomic<float> width_{1.25f};
    std::atomic<float> bassMono_{0.35f};
    std::atomic<float> haas_{0.15f};
    std::atomic<float> output_{1.0f};
};

/**
 * 6-stage RBJ Parametric Equalizer (HPF, Low Shelf, LowMid Peak, HiMid Peak, High Shelf, LPF).
 * Neutral defaults (HPF<=22Hz, LPF>=19500Hz, all gains 0dB) auto-bypass for zero coloration.
 */
class ParametricEq8Node final : public AudioNode {
public:
    enum ParamId : int32_t {
        kHpfFreq  = 0,  // 20 .. 500 Hz (<=22Hz auto-bypass)
        kLowGain  = 1,  // -15 .. +15 dB
        kLowFreq  = 2,  // 40 .. 350 Hz
        kLmGain   = 3,  // -15 .. +15 dB
        kLmFreq   = 4,  // 180 .. 1800 Hz
        kLmQ      = 5,  // 0.35 .. 6.0 Q
        kHmGain   = 6,  // -15 .. +15 dB
        kHmFreq   = 7,  // 900 .. 7500 Hz
        kHmQ      = 8,  // 0.35 .. 6.0 Q
        kHighGain = 9,  // -15 .. +15 dB
        kHighFreq = 10, // 3000 .. 14000 Hz
        kLpfFreq  = 11  // 2000 .. 20000 Hz (>=19500Hz auto-bypass)
    };

    ParametricEq8Node() = default;

    const char* getName() const noexcept override { return "IridesWave Pro EQ 8"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:eq8"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 12; }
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
    BiquadState hpfSt_, lowSt_, lmSt_, hmSt_, highSt_, lpfSt_;

    std::atomic<float> hpfFreq_{20.0f};
    std::atomic<float> lowGain_{0.0f};
    std::atomic<float> lowFreq_{110.0f};
    std::atomic<float> lmGain_{0.0f};
    std::atomic<float> lmFreq_{480.0f};
    std::atomic<float> lmQ_{1.2f};
    std::atomic<float> hmGain_{0.0f};
    std::atomic<float> hmFreq_{2400.0f};
    std::atomic<float> hmQ_{1.2f};
    std::atomic<float> highGain_{0.0f};
    std::atomic<float> highFreq_{7500.0f};
    std::atomic<float> lpfFreq_{20000.0f};
};

/**
 * Multi-mode dynamic Auto Filter (LP / HP / BP / Notch via TPT SVF, plus resonant Comb delay).
 * Driven by a 45-deg stereo LFO and a bipolar envelope follower.
 */
class AutoFilterNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kMode      = 0, // 0=LP, 1=HP, 2=BP, 3=Notch, 4=Comb
        kCutoff    = 1, // 0..1 log mapped 40Hz..18kHz
        kResonance = 2, // 0..1
        kLfoRate   = 3, // 0..1 log mapped 0.08Hz..12Hz
        kLfoAmt    = 4, // 0..1 (45-deg stereo LFO phase offset)
        kEnvAmt    = 5, // -1..+1 (bipolar envelope follower -> cutoff)
        kDrive     = 6  // 0..1
    };

    AutoFilterNode() = default;

    const char* getName() const noexcept override { return "IridesWave Auto Filter"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:auto-filter"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 7; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    double sampleRate_{kDefaultSampleRate};
    float ic1L_{0.0f}, ic2L_{0.0f};
    float ic1R_{0.0f}, ic2R_{0.0f};
    float env_{0.0f};
    double lfoPhase_{0.0};

    std::vector<float> combBufL_;
    std::vector<float> combBufR_;
    int32_t combWritePos_{0};

    std::atomic<float> mode_{0.0f};
    std::atomic<float> cutoff_{0.62f};
    std::atomic<float> resonance_{0.28f};
    std::atomic<float> lfoRate_{0.30f};
    std::atomic<float> lfoAmt_{0.25f};
    std::atomic<float> envAmt_{0.30f};
    std::atomic<float> drive_{0.15f};
};

/**
 * Studio Noise Gate / Expander with 2.5dB hysteresis, hold timer, and gain-reduction metering.
 */
class GateExpanderNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kThreshold = 0, // -60 .. 0 dB
        kFloor     = 1, // -60 .. 0 dB
        kAttack    = 2, // 0..1 (0.2ms .. 50ms)
        kHold      = 3, // 0..1 (5ms .. 400ms)
        kRelease   = 4  // 0..1 (15ms .. 800ms)
    };

    GateExpanderNode() = default;
    float gainReductionDb() const noexcept override { return reductionDb_.load(std::memory_order_relaxed); }
    float getGainReductionDb() const noexcept { return reductionDb_.load(std::memory_order_relaxed); }

    const char* getName() const noexcept override { return "IridesWave Noise Gate"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:gate"; }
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
    float detEnv_{0.0f};
    float gain_{1.0f};
    bool gateOpen_{false};
    int32_t holdCounter_{0};
    std::atomic<float> reductionDb_{0.0f};

    std::atomic<float> threshold_{-36.0f};
    std::atomic<float> floor_{-48.0f};
    std::atomic<float> attack_{0.08f};
    std::atomic<float> hold_{0.25f};
    std::atomic<float> release_{0.35f};
};

/**
 * Insert Lookahead Mastering Brickwall Limiter (2.5ms lookahead) with analog soft clipper.
 */
class BrickwallLimiterNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kGain    = 0, // 0 .. 18 dB
        kCeiling = 1, // -12 .. 0 dB
        kRelease = 2, // 0..1 (15ms .. 400ms)
        kClip    = 3  // 0..1 soft-clip blend
    };

    BrickwallLimiterNode() = default;
    float gainReductionDb() const noexcept override { return reductionDb_.load(std::memory_order_relaxed); }
    float getGainReductionDb() const noexcept { return reductionDb_.load(std::memory_order_relaxed); }
    int32_t getLatencySamples() const noexcept override { return lookaheadSamples_.load(std::memory_order_relaxed); }

    const char* getName() const noexcept override { return "IridesWave Mastering Limiter"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:limiter"; }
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
    std::atomic<int32_t> lookaheadSamples_{0};
    float envGain_{1.0f};
    int32_t holdCounter_{0};
    std::atomic<float> reductionDb_{0.0f};

    std::atomic<float> gain_{3.0f};
    std::atomic<float> ceiling_{-0.3f};
    std::atomic<float> release_{0.30f};
    std::atomic<float> clip_{0.18f};
};

/**
 * Analog Tape Saturation + Vinyl Lo-Fi Processor (Wow/Flutter dual-LFO delay, Xorshift32 crackle, Age tone).
 */
class VinylTapeNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kWarmth     = 0, // 0..1 tape saturation + gentle HF roll-off
        kWowFlutter = 1, // 0..1 dual-LFO 0.55Hz + 5.8Hz pitch drift
        kCrackle    = 2, // 0..1 deterministic stereo vinyl pops & dust
        kTone       = 3, // 0..1 vintage age narrowing
        kMix        = 4  // 0..1 dry/wet
    };

    VinylTapeNode() = default;

    const char* getName() const noexcept override { return "IridesWave Tape & Vinyl"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:vinyl-tape"; }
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
    std::vector<float> bufL_;
    std::vector<float> bufR_;
    int32_t writePos_{0};
    double wowPhase_{0.0};
    double flutterPhase_{0.0};
    float warmLpL_{0.0f}, warmLpR_{0.0f};
    float ageLpL_{0.0f}, ageLpR_{0.0f};
    float ageHpL_{0.0f}, ageHpR_{0.0f};
    float hissLpL_{0.0f}, hissLpR_{0.0f};
    float crackleEnvL_{0.0f}, crackleEnvR_{0.0f};
    float crackleSignL_{1.0f}, crackleSignR_{1.0f};
    uint32_t rngState_{0x9E3779B9u};

    std::atomic<float> warmth_{0.45f};
    std::atomic<float> wowFlutter_{0.30f};
    std::atomic<float> crackle_{0.22f};
    std::atomic<float> tone_{0.35f};
    std::atomic<float> mix_{0.85f};
};

/**
 * 3-Band Linkwitz-Riley 24dB/oct OTT Bidirectional Upward/Downward Compressor (250Hz / 2800Hz).
 */
class MultibandOttNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kDepth    = 0, // 0..1 parallel wet/dry depth
        kTime     = 1, // 0..1 attack/release multiplier 0.25x..2.5x
        kLowGain  = 2, // -12 .. +12 dB
        kMidGain  = 3, // -12 .. +12 dB
        kHighGain = 4, // -12 .. +12 dB
        kOutGain  = 5  // -12 .. +12 dB
    };

    MultibandOttNode() = default;

    const char* getName() const noexcept override { return "IridesWave OTT Multiband"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:ott"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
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
    // LR4 250Hz split (2 cascaded Butterworth stages each)
    BiquadState lp250_1_, lp250_2_;
    BiquadState hp250_1_, hp250_2_;
    // Phase-matching 2-pole Butterworth allpass at 2800Hz for Low band
    BiquadState ap2800Low_;
    // LR4 2800Hz split on Mid+High
    BiquadState lp2800_1_, lp2800_2_;
    BiquadState hp2800_1_, hp2800_2_;
    // Per-band envelope followers (linear amplitude)
    float envLow_{0.0f};
    float envMid_{0.0f};
    float envHigh_{0.0f};

    std::atomic<float> depth_{0.55f};
    std::atomic<float> time_{0.45f};
    std::atomic<float> lowGain_{1.5f};
    std::atomic<float> midGain_{0.0f};
    std::atomic<float> highGain_{2.0f};
    std::atomic<float> outGain_{0.0f};
};

/**
 * Classic Dattorro Figure-8 Modulated Studio Plate Reverb (Ordinal 18).
 * Dense 4-stage prime input diffusion + dual cross-coupled modulated tank + 7-tap stereo output.
 */
class PlateReverbNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreDelay = 0, // 0..1 (0..120ms stereo pre-delay)
        kDecay    = 1, // 0..1 (tail decay)
        kDamping  = 2, // 0..1 (high-frequency damping)
        kModDepth = 3, // 0..1 (tank LFO modulation depth)
        kTone     = 4, // 0..1 (warm EMT-140 <-> bright pop plate)
        kMix      = 5  // 0..1 (dry/wet)
    };

    explicit PlateReverbNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Studio Plate"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:plate-reverb"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct DelayLine {
        std::vector<float> buf;
        int32_t idx{0};

        void reset() noexcept {
            std::fill(buf.begin(), buf.end(), 0.0f);
            idx = 0;
        }

        IRIDES_RT_SAFE float processDelay(float in) noexcept {
            const float out = buf[static_cast<size_t>(idx)];
            buf[static_cast<size_t>(idx)] = std::isfinite(in) ? in : 0.0f;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return out;
        }

        IRIDES_RT_SAFE float processAllpass(float in, float g) noexcept {
            const float delayed = buf[static_cast<size_t>(idx)];
            const float v = in - g * delayed;
            const float safeV = std::isfinite(v) ? v : 0.0f;
            buf[static_cast<size_t>(idx)] = safeV;
            if (++idx >= static_cast<int32_t>(buf.size())) idx = 0;
            return delayed + g * safeV;
        }

        IRIDES_RT_SAFE float processModAllpass(float in, float delaySamples, float g) noexcept {
            const int32_t sz = static_cast<int32_t>(buf.size());
            const float clampedDelay = std::clamp(delaySamples, 1.0f, static_cast<float>(sz - 2));
            float pos = static_cast<float>(idx) - clampedDelay;
            while (pos < 0.0f) pos += static_cast<float>(sz);
            while (pos >= static_cast<float>(sz)) pos -= static_cast<float>(sz);
            const int32_t i0 = static_cast<int32_t>(pos);
            const int32_t i1 = (i0 + 1 >= sz) ? 0 : (i0 + 1);
            const float frac = pos - static_cast<float>(i0);
            const float delayed = buf[static_cast<size_t>(i0)] + (buf[static_cast<size_t>(i1)] - buf[static_cast<size_t>(i0)]) * frac;
            const float v = in - g * delayed;
            const float safeV = std::isfinite(v) ? v : 0.0f;
            buf[static_cast<size_t>(idx)] = safeV;
            if (++idx >= sz) idx = 0;
            return delayed + g * safeV;
        }

        IRIDES_RT_SAFE float readAt(int32_t offset) const noexcept {
            const int32_t sz = static_cast<int32_t>(buf.size());
            int32_t pos = idx - 1 - offset;
            while (pos < 0) pos += sz;
            if (pos >= sz) pos %= sz;
            return buf[static_cast<size_t>(pos)];
        }
    };

    static constexpr int32_t kNumInputAps = 4;
    static constexpr int32_t kNumTaps = 7;

    double sampleRate_{kDefaultSampleRate};
    std::vector<float> preBufL_;
    std::vector<float> preBufR_;
    int32_t preWritePos_{0};
    float smoothedPreDelay_{0.0f};

    std::array<DelayLine, kNumInputAps> inApL_{};
    std::array<DelayLine, kNumInputAps> inApR_{};
    DelayLine excurApA_, delA1_, ddApA_, delA2_;
    DelayLine excurApB_, delB1_, ddApB_, delB2_;

    std::array<int32_t, kNumTaps> tapL_{};
    std::array<int32_t, kNumTaps> tapR_{};
    float excurBaseA_{672.0f};
    float excurBaseB_{908.0f};
    float maxModSamples_{32.0f};

    float bwStateL_{0.0f}, bwStateR_{0.0f};
    float dampStateA_{0.0f}, dampStateB_{0.0f};
    float hpStateA_{0.0f}, hpStateB_{0.0f};
    float prevTankA_{0.0f}, prevTankB_{0.0f};
    float toneLpL_{0.0f}, toneLpR_{0.0f};
    float toneHpL_{0.0f}, toneHpR_{0.0f};
    double lfoPhaseA_{0.0};
    double lfoPhaseB_{0.25};

    std::atomic<float> preDelay_{0.15f};
    std::atomic<float> decay_{0.68f};
    std::atomic<float> damping_{0.38f};
    std::atomic<float> modDepth_{0.32f};
    std::atomic<float> tone_{0.62f};
    std::atomic<float> mix_{0.35f};
};

/**
 * Vintage Guitar Amp / Dub Spring Reverb with 6-stage chirp dispersion chain (Ordinal 19).
 */
class SpringReverbNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kDwell   = 0, // 0..1 (tank excitation drive & decay)
        kDrip    = 1, // 0..1 (dispersion boing/chirp character)
        kTone    = 2, // 0..1 (warm dub <-> bright surf twang)
        kTension = 3, // 0..1 (spring coil tension / delay length)
        kMix     = 4  // 0..1 (dry/wet)
    };

    explicit SpringReverbNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Vintage Spring"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:spring-reverb"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 5; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    static constexpr int32_t kNumDispStages = 6;
    static constexpr int32_t kMaxDispLen = 32;

    struct DispAllpass {
        std::array<float, kMaxDispLen> buf{};
        int32_t len{5};
        int32_t idx{0};

        void reset() noexcept {
            buf.fill(0.0f);
            idx = 0;
        }

        IRIDES_RT_SAFE float process(float in, float g) noexcept {
            int32_t readIdx = idx - len;
            if (readIdx < 0) readIdx += kMaxDispLen;
            const float delayed = buf[static_cast<size_t>(readIdx)];
            const float v = in - g * delayed;
            const float safeV = std::isfinite(v) ? v : 0.0f;
            buf[static_cast<size_t>(idx)] = safeV;
            if (++idx >= kMaxDispLen) idx = 0;
            return delayed + g * safeV;
        }
    };

    double sampleRate_{kDefaultSampleRate};
    std::array<DispAllpass, kNumDispStages> dispL_{};
    std::array<DispAllpass, kNumDispStages> dispR_{};
    std::vector<float> tankL_;
    std::vector<float> tankR_;
    int32_t writePos_{0};
    float smoothedDelayL_{2000.0f};
    float smoothedDelayR_{2300.0f};

    float hpInL_{0.0f}, hpInR_{0.0f};
    float hpLoopL_{0.0f}, hpLoopR_{0.0f};
    float dampLpL_{0.0f}, dampLpR_{0.0f};
    float resZ1L_{0.0f}, resZ2L_{0.0f}, resZ1R_{0.0f}, resZ2R_{0.0f};
    float toneLpL_{0.0f}, toneLpR_{0.0f};
    double lfoPhaseL_{0.0};
    double lfoPhaseR_{0.37};

    std::atomic<float> dwell_{0.58f};
    std::atomic<float> drip_{0.52f};
    std::atomic<float> tone_{0.55f};
    std::atomic<float> tension_{0.45f};
    std::atomic<float> mix_{0.36f};
};

/**
 * 8-Channel Orthogonal Hadamard FDN Cathedral & Cloud Nebula Reverb (Ordinal 20).
 */
class CathedralFdnReverbNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreDelay = 0, // 0..1 (0..160ms stereo pre-delay)
        kDecay    = 1, // 0..1 (0.35s .. 26s+ RT60 cloud tail)
        kSize     = 2, // 0..1 (intimate wood room <-> grand cathedral)
        kMod      = 3, // 0..1 (8-way polyphase LFO modulation)
        kDamping  = 4, // 0..1 (air absorption HF damping)
        kLowCut   = 5, // 0..1 (40..420Hz per-channel HPF)
        kMix      = 6  // 0..1 (dry/wet)
    };

    explicit CathedralFdnReverbNode(bool wetOnly = false);

    const char* getName() const noexcept override { return "IridesWave Cloud FDN Reverb"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:fx:fdn-reverb"; }
    NodeKind getKind() const noexcept override { return NodeKind::AudioEffect; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 7; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    static constexpr int32_t kNumChannels = 8;

    double sampleRate_{kDefaultSampleRate};
    std::vector<float> preBufL_;
    std::vector<float> preBufR_;
    int32_t preWritePos_{0};
    float smoothedPreDelay_{0.0f};
    float smoothedSize_{0.80f};

    std::array<std::vector<float>, kNumChannels> delayBufs_{};
    std::array<int32_t, kNumChannels> writeIdx_{};
    std::array<float, kNumChannels> baseDelaySamples_{};
    std::array<float, kNumChannels> dampLp_{};
    std::array<float, kNumChannels> lowCutHp_{};
    std::array<double, kNumChannels> lfoPhase_{};

    std::atomic<float> preDelay_{0.22f};
    std::atomic<float> decay_{0.82f};
    std::atomic<float> size_{0.72f};
    std::atomic<float> mod_{0.42f};
    std::atomic<float> damping_{0.32f};
    std::atomic<float> lowCut_{0.28f};
    std::atomic<float> mix_{0.42f};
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
