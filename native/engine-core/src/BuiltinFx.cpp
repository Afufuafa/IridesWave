#include "irideswave/dsp/BuiltinFx.h"
#include <algorithm>
#include <cmath>

namespace irideswave {

// ============================================================================
// StereoDelayNode
// ============================================================================
StereoDelayNode::StereoDelayNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.30f, std::memory_order_relaxed);
}

void StereoDelayNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxDelaySamples_ = static_cast<int32_t>(sampleRate_ * 2.5); // Up to 2.5 seconds
    bufL_.assign(static_cast<size_t>(maxDelaySamples_), 0.0f);
    bufR_.assign(static_cast<size_t>(maxDelaySamples_), 0.0f);
    reset();
}

void StereoDelayNode::reset() noexcept {
    std::fill(bufL_.begin(), bufL_.end(), 0.0f);
    std::fill(bufR_.begin(), bufR_.end(), 0.0f);
    writePos_ = 0;
    lpStateL_ = 0.0f;
    lpStateR_ = 0.0f;
}

void StereoDelayNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || maxDelaySamples_ <= 4) return;

    const float beats = std::clamp(timeBeats_.load(std::memory_order_relaxed), 0.125f, 2.0f);
    const float fb    = std::clamp(feedback_.load(std::memory_order_relaxed), 0.0f, 0.88f);
    const float damp  = std::clamp(damping_.load(std::memory_order_relaxed), 0.0f, 0.92f);
    const float mix   = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const double bpm = std::clamp(ctx.bpm, 40.0, 260.0);
    const int32_t delayL = std::clamp(
        static_cast<int32_t>((60.0 / bpm) * static_cast<double>(beats) * sampleRate_),
        16, maxDelaySamples_ - 2);
    // Slight stereo ping-pong offset on right channel
    const int32_t delayR = std::clamp(
        static_cast<int32_t>(static_cast<double>(delayL) * 0.6667),
        16, maxDelaySamples_ - 2);

    const float dry = 1.0f - mix;
    for (int32_t i = 0; i < audio.numFrames; ++i) {
        int32_t readL = writePos_ - delayL;
        if (readL < 0) readL += maxDelaySamples_;
        int32_t readR = writePos_ - delayR;
        if (readR < 0) readR += maxDelaySamples_;

        const float tapL = bufL_[static_cast<size_t>(readL)];
        const float tapR = bufR_[static_cast<size_t>(readR)];

        lpStateL_ = tapL * (1.0f - damp) + lpStateL_ * damp;
        lpStateR_ = tapR * (1.0f - damp) + lpStateR_ * damp;

        const float inL = audio.left[i];
        const float inR = audio.right[i];

        // Cross-feedback ping-pong
        bufL_[static_cast<size_t>(writePos_)] = inL + lpStateR_ * fb;
        bufR_[static_cast<size_t>(writePos_)] = inR + lpStateL_ * fb;

        audio.left[i]  = inL * dry + tapL * mix;
        audio.right[i] = inR * dry + tapR * mix;

        if (++writePos_ >= maxDelaySamples_) writePos_ = 0;
    }
}

ParameterDescriptor StereoDelayNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kTimeBeats: return {kTimeBeats, "Time", "Delay", 0.125f, 2.0f, 0.75f, "beats"};
        case kFeedback:  return {kFeedback,  "Feedback", "Delay", 0.0f, 0.88f, 0.42f, "%"};
        case kDamping:   return {kDamping,   "Damping", "Delay", 0.0f, 0.92f, 0.35f, "%"};
        case kMix:       return {kMix,       "Dry/Wet", "Delay", 0.0f, 1.0f, 0.30f, "%"};
        default:         return {};
    }
}

void StereoDelayNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kTimeBeats: timeBeats_.store(std::clamp(value, 0.125f, 2.0f), std::memory_order_relaxed); break;
        case kFeedback:  feedback_.store(std::clamp(value, 0.0f, 0.88f), std::memory_order_relaxed); break;
        case kDamping:   damping_.store(std::clamp(value, 0.0f, 0.92f), std::memory_order_relaxed); break;
        case kMix:       mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StereoDelayNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kTimeBeats: return timeBeats_.load(std::memory_order_relaxed);
        case kFeedback:  return feedback_.load(std::memory_order_relaxed);
        case kDamping:   return damping_.load(std::memory_order_relaxed);
        case kMix:       return mix_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// SimpleReverbNode
// ============================================================================
SimpleReverbNode::SimpleReverbNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.35f, std::memory_order_relaxed);
}

void SimpleReverbNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    const double scale = ((sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate) / 44100.0;
    constexpr int32_t combLengths[kNumCombs] = {1116, 1188, 1277, 1356};
    constexpr int32_t apLengths[kNumAllpasses] = {556, 441};
    constexpr int32_t stereoSpread = 23;

    for (int32_t i = 0; i < kNumCombs; ++i) {
        combL_[i].buf.assign(static_cast<size_t>(std::max(16, static_cast<int32_t>(combLengths[i] * scale))), 0.0f);
        combR_[i].buf.assign(static_cast<size_t>(std::max(16, static_cast<int32_t>((combLengths[i] + stereoSpread) * scale))), 0.0f);
    }
    for (int32_t i = 0; i < kNumAllpasses; ++i) {
        apL_[i].buf.assign(static_cast<size_t>(std::max(16, static_cast<int32_t>(apLengths[i] * scale))), 0.0f);
        apR_[i].buf.assign(static_cast<size_t>(std::max(16, static_cast<int32_t>((apLengths[i] + stereoSpread) * scale))), 0.0f);
    }
    reset();
}

void SimpleReverbNode::reset() noexcept {
    for (int32_t i = 0; i < kNumCombs; ++i) {
        std::fill(combL_[i].buf.begin(), combL_[i].buf.end(), 0.0f);
        std::fill(combR_[i].buf.begin(), combR_[i].buf.end(), 0.0f);
        combL_[i].idx = combR_[i].idx = 0;
        combL_[i].filterStore = combR_[i].filterStore = 0.0f;
    }
    for (int32_t i = 0; i < kNumAllpasses; ++i) {
        std::fill(apL_[i].buf.begin(), apL_[i].buf.end(), 0.0f);
        std::fill(apR_[i].buf.begin(), apR_[i].buf.end(), 0.0f);
        apL_[i].idx = apR_[i].idx = 0;
    }
}

void SimpleReverbNode::process(StereoBufferView& audio, const ProcessContext& /*ctx*/) noexcept {
    if (bypassed_ || combL_[0].buf.empty()) return;

    const float room = 0.55f + 0.38f * std::clamp(roomSize_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float damp = 0.1f + 0.7f * std::clamp(damping_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float width = std::clamp(width_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float dry = 1.0f - mix;
    const float wet1 = mix * (width * 0.5f + 0.5f);
    const float wet2 = mix * ((1.0f - width) * 0.5f);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float monoIn = (audio.left[i] + audio.right[i]) * 0.015f;
        float outL = 0.0f;
        float outR = 0.0f;

        for (int32_t c = 0; c < kNumCombs; ++c) {
            outL += combL_[c].process(monoIn, room, damp);
            outR += combR_[c].process(monoIn, room, damp);
        }
        for (int32_t a = 0; a < kNumAllpasses; ++a) {
            outL = apL_[a].process(outL);
            outR = apR_[a].process(outR);
        }

        const float inL = audio.left[i];
        const float inR = audio.right[i];
        audio.left[i]  = inL * dry + outL * wet1 + outR * wet2;
        audio.right[i] = inR * dry + outR * wet1 + outL * wet2;
    }
}

ParameterDescriptor SimpleReverbNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kRoomSize: return {kRoomSize, "Room Size", "Reverb", 0.0f, 1.0f, 0.72f, "%"};
        case kDamping:  return {kDamping,  "Damping",   "Reverb", 0.0f, 1.0f, 0.40f, "%"};
        case kWidth:    return {kWidth,    "Width",     "Reverb", 0.0f, 1.0f, 0.85f, "%"};
        case kMix:      return {kMix,      "Dry/Wet",   "Reverb", 0.0f, 1.0f, 0.35f, "%"};
        default:        return {};
    }
}

void SimpleReverbNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = std::clamp(value, 0.0f, 1.0f);
    switch (paramId) {
        case kRoomSize: roomSize_.store(v, std::memory_order_relaxed); break;
        case kDamping:  damping_.store(v, std::memory_order_relaxed); break;
        case kWidth:    width_.store(v, std::memory_order_relaxed); break;
        case kMix:      mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float SimpleReverbNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kRoomSize: return roomSize_.load(std::memory_order_relaxed);
        case kDamping:  return damping_.load(std::memory_order_relaxed);
        case kWidth:    return width_.load(std::memory_order_relaxed);
        case kMix:      return mix_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// StudioFilterNode (Cytomic / TPT SVF: LP / HP / BP + Soft Drive + Dry/Wet)
// ============================================================================
void StudioFilterNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void StudioFilterNode::reset() noexcept {
    ic1L_ = ic2L_ = 0.0f;
    ic1R_ = ic2R_ = 0.0f;
    smoothedCutoff_ = std::clamp(cutoff_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    smoothedReso_ = std::clamp(resonance_.load(std::memory_order_relaxed), 0.0f, 0.92f);
}

void StudioFilterNode::process(StereoBufferView& audio, const ProcessContext& /*ctx*/) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const int32_t mode = static_cast<int32_t>(std::round(mode_.load(std::memory_order_relaxed)));
    const float targetCut = std::clamp(cutoff_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float targetReso = std::clamp(resonance_.load(std::memory_order_relaxed), 0.0f, 0.92f);
    const float drive = std::clamp(drive_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    // Smooth per block to prevent zipper noise & filter state blow-up during rapid knob sweeps
    smoothedCutoff_ += (targetCut - smoothedCutoff_) * 0.25f;
    smoothedReso_ += (targetReso - smoothedReso_) * 0.25f;

    const double sr = (sampleRate_ > 8000.0) ? sampleRate_ : kDefaultSampleRate;
    const float freqHz = std::clamp(
        static_cast<float>(40.0 * std::pow(420.0, static_cast<double>(smoothedCutoff_))),
        40.0f,
        static_cast<float>(sr * 0.42));
    const float g = std::clamp(std::tan(3.14159265359f * freqHz / static_cast<float>(sr)), 0.001f, 3.8f);
    const float k = std::clamp(2.0f - 1.88f * smoothedReso_, 0.14f, 2.0f);
    const float a1 = 1.0f / (1.0f + g * (g + k));
    const float a2 = g * a1;
    const float a3 = g * a2;
    const float preGain = 1.0f + drive * 2.2f;
    const float dry = 1.0f - mix;

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;
        const float drvL = (drive > 0.01f) ? softClipTanh(inL * preGain) : inL;
        const float drvR = (drive > 0.01f) ? softClipTanh(inR * preGain) : inR;

        const float v3L = drvL - ic2L_;
        const float v1L = a1 * ic1L_ + a2 * v3L;
        const float v2L = ic2L_ + a2 * ic1L_ + a3 * v3L;
        ic1L_ = 2.0f * v1L - ic1L_;
        ic2L_ = 2.0f * v2L - ic2L_;

        const float v3R = drvR - ic2R_;
        const float v1R = a1 * ic1R_ + a2 * v3R;
        const float v2R = ic2R_ + a2 * ic1R_ + a3 * v3R;
        ic1R_ = 2.0f * v1R - ic1R_;
        ic2R_ = 2.0f * v2R - ic2R_;

        if (!std::isfinite(ic1L_) || !std::isfinite(ic2L_) || std::fabs(ic1L_) > 16.0f || std::fabs(ic2L_) > 16.0f) {
            ic1L_ = ic2L_ = 0.0f;
        }
        if (!std::isfinite(ic1R_) || !std::isfinite(ic2R_) || std::fabs(ic1R_) > 16.0f || std::fabs(ic2R_) > 16.0f) {
            ic1R_ = ic2R_ = 0.0f;
        }

        float wetL = v2L;
        float wetR = v2R;
        if (mode == 1) { // Highpass
            wetL = drvL - k * v1L - v2L;
            wetR = drvR - k * v1R - v2R;
        } else if (mode == 2) { // Bandpass
            wetL = v1L;
            wetR = v1R;
        }

        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor StudioFilterNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kMode:      return {kMode,      "Mode",      "Filter", 0.0f, 2.0f, 0.0f, ""};
        case kCutoff:    return {kCutoff,    "Cutoff",    "Filter", 0.0f, 1.0f, 0.68f, "Hz"};
        case kResonance: return {kResonance, "Resonance", "Filter", 0.0f, 1.0f, 0.24f, "%"};
        case kDrive:     return {kDrive,     "Drive",     "Filter", 0.0f, 1.0f, 0.12f, "%"};
        case kMix:       return {kMix,       "Mix",       "Filter", 0.0f, 1.0f, 1.0f, "%"};
        default:         return {};
    }
}

void StudioFilterNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kMode:      mode_.store(std::clamp(value, 0.0f, 2.0f), std::memory_order_relaxed); break;
        case kCutoff:    cutoff_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kResonance: resonance_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDrive:     drive_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:       mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StudioFilterNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kMode:      return mode_.load(std::memory_order_relaxed);
        case kCutoff:    return cutoff_.load(std::memory_order_relaxed);
        case kResonance: return resonance_.load(std::memory_order_relaxed);
        case kDrive:     return drive_.load(std::memory_order_relaxed);
        case kMix:       return mix_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// MasterLimiter
// ============================================================================
void MasterLimiter::prepare(double sampleRate) noexcept {
    const double sr = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    // ~80ms release envelope
    releaseCoeff_ = static_cast<float>(std::exp(-1.0 / (0.080 * sr)));
    reset();
}

void MasterLimiter::reset() noexcept {
    dcPrevInL_ = dcPrevOutL_ = 0.0f;
    dcPrevInR_ = dcPrevOutR_ = 0.0f;
    env_ = 0.0f;
}

void MasterLimiter::process(StereoBufferView& audio, float masterGain) noexcept {
    constexpr float kDcCoeff = 0.995f;
    constexpr float kThreshold = 0.92f;

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        // High-pass DC blocker
        float l = audio.left[i] * masterGain;
        float r = audio.right[i] * masterGain;
        const float hpL = l - dcPrevInL_ + kDcCoeff * dcPrevOutL_;
        dcPrevInL_ = l;
        dcPrevOutL_ = hpL;

        const float hpR = r - dcPrevInR_ + kDcCoeff * dcPrevOutR_;
        dcPrevInR_ = r;
        dcPrevOutR_ = hpR;

        const float peak = std::max(std::fabs(hpL), std::fabs(hpR));
        if (peak > env_) {
            env_ = peak;
        } else {
            env_ = env_ * releaseCoeff_ + peak * (1.0f - releaseCoeff_);
        }

        float gain = 1.0f;
        if (env_ > kThreshold) {
            gain = kThreshold / env_;
        }

        audio.left[i]  = softClipTanh(hpL * gain);
        audio.right[i] = softClipTanh(hpR * gain);
    }
}

// ============================================================================
// ParametricEq3Node (RBJ 3-Band Biquad EQ)
// ============================================================================
namespace {
struct BiquadCoeffs {
    float b0{1.0f}, b1{0.0f}, b2{0.0f}, a1{0.0f}, a2{0.0f};
};

BiquadCoeffs makeLowShelf(double sr, double freqHz, double gainDb) noexcept {
    const double A = std::pow(10.0, gainDb / 40.0);
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.001, 0.45);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW * 0.70710678;
    const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

    const double b0 = A * ((A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha);
    const double b1 = 2.0 * A * ((A - 1.0) - (A + 1.0) * cosW);
    const double b2 = A * ((A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha);
    const double a0 = (A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha;
    const double a1 = -2.0 * ((A - 1.0) + (A + 1.0) * cosW);
    const double a2 = (A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

BiquadCoeffs makeHighShelf(double sr, double freqHz, double gainDb) noexcept {
    const double A = std::pow(10.0, gainDb / 40.0);
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.001, 0.45);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW * 0.70710678;
    const double twoSqrtAAlpha = 2.0 * std::sqrt(A) * alpha;

    const double b0 = A * ((A + 1.0) + (A - 1.0) * cosW + twoSqrtAAlpha);
    const double b1 = -2.0 * A * ((A - 1.0) + (A + 1.0) * cosW);
    const double b2 = A * ((A + 1.0) + (A - 1.0) * cosW - twoSqrtAAlpha);
    const double a0 = (A + 1.0) - (A - 1.0) * cosW + twoSqrtAAlpha;
    const double a1 = 2.0 * ((A - 1.0) - (A + 1.0) * cosW);
    const double a2 = (A + 1.0) - (A - 1.0) * cosW - twoSqrtAAlpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

BiquadCoeffs makePeak(double sr, double freqHz, double q, double gainDb) noexcept {
    const double A = std::pow(10.0, gainDb / 40.0);
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.001, 0.45);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW / (2.0 * std::max(0.2, q));

    const double b0 = 1.0 + alpha * A;
    const double b1 = -2.0 * cosW;
    const double b2 = 1.0 - alpha * A;
    const double a0 = 1.0 + alpha / A;
    const double a1 = -2.0 * cosW;
    const double a2 = 1.0 - alpha / A;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

inline float runBiquad(float in, float& z1, float& z2, const BiquadCoeffs& c) noexcept {
    const float out = c.b0 * in + z1;
    z1 = c.b1 * in - c.a1 * out + z2;
    z2 = c.b2 * in - c.a2 * out;
    if (!std::isfinite(z1) || !std::isfinite(z2) || std::fabs(z1) > 16.0f) {
        z1 = z2 = 0.0f;
        return in;
    }
    return out;
}
} // namespace

void ParametricEq3Node::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void ParametricEq3Node::reset() noexcept {
    lowSt_.reset();
    midSt_.reset();
    highSt_.reset();
}

void ParametricEq3Node::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float lDb = std::clamp(lowDb_.load(std::memory_order_relaxed), -12.0f, 12.0f);
    const float mDb = std::clamp(midDb_.load(std::memory_order_relaxed), -12.0f, 12.0f);
    const float mNorm = std::clamp(midFreq_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float hDb = std::clamp(highDb_.load(std::memory_order_relaxed), -12.0f, 12.0f);

    const double midHz = 220.0 * std::pow(25.0, static_cast<double>(mNorm));
    const auto cLow  = makeLowShelf(sr, 125.0, lDb);
    const auto cMid  = makePeak(sr, midHz, 1.1, mDb);
    const auto cHigh = makeHighShelf(sr, 6400.0, hDb);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        float l = audio.left[i];
        float r = audio.right[i];
        if (std::fabs(lDb) > 0.05f) {
            l = runBiquad(l, lowSt_.z1L, lowSt_.z2L, cLow);
            r = runBiquad(r, lowSt_.z1R, lowSt_.z2R, cLow);
        }
        if (std::fabs(mDb) > 0.05f) {
            l = runBiquad(l, midSt_.z1L, midSt_.z2L, cMid);
            r = runBiquad(r, midSt_.z1R, midSt_.z2R, cMid);
        }
        if (std::fabs(hDb) > 0.05f) {
            l = runBiquad(l, highSt_.z1L, highSt_.z2L, cHigh);
            r = runBiquad(r, highSt_.z1R, highSt_.z2R, cHigh);
        }
        audio.left[i]  = std::clamp(l, -4.0f, 4.0f);
        audio.right[i] = std::clamp(r, -4.0f, 4.0f);
    }
}

ParameterDescriptor ParametricEq3Node::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kLowDb:   return {kLowDb,   "Low",      "EQ", -12.0f, 12.0f, 0.0f, "dB"};
        case kMidDb:   return {kMidDb,   "Mid",      "EQ", -12.0f, 12.0f, 0.0f, "dB"};
        case kMidFreq: return {kMidFreq, "Mid Freq", "EQ", 0.0f,   1.0f,  0.48f, "Hz"};
        case kHighDb:  return {kHighDb,  "High",     "EQ", -12.0f, 12.0f, 0.0f, "dB"};
        default:       return {};
    }
}

void ParametricEq3Node::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kLowDb:   lowDb_.store(std::clamp(value, -12.0f, 12.0f), std::memory_order_relaxed); break;
        case kMidDb:   midDb_.store(std::clamp(value, -12.0f, 12.0f), std::memory_order_relaxed); break;
        case kMidFreq: midFreq_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kHighDb:  highDb_.store(std::clamp(value, -12.0f, 12.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float ParametricEq3Node::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kLowDb:   return lowDb_.load(std::memory_order_relaxed);
        case kMidDb:   return midDb_.load(std::memory_order_relaxed);
        case kMidFreq: return midFreq_.load(std::memory_order_relaxed);
        case kHighDb:  return highDb_.load(std::memory_order_relaxed);
        default:       return 0.0f;
    }
}

// ============================================================================
// StudioCompressorNode
// ============================================================================
void StudioCompressorNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void StudioCompressorNode::reset() noexcept {
    reductionDb_.store(0.f,std::memory_order_relaxed);
    envDb_ = -60.0f;
}

void StudioCompressorNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float thresh = std::clamp(thresholdDb_.load(std::memory_order_relaxed), -36.0f, 0.0f);
    const float ratio = std::clamp(ratio_.load(std::memory_order_relaxed), 1.0f, 12.0f);
    const float atkNorm = std::clamp(attack_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float relNorm = std::clamp(release_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float makeupLin = std::pow(10.0f, std::clamp(makeupDb_.load(std::memory_order_relaxed), 0.0f, 18.0f) / 20.0f);

    const float atkSec = 0.001f + atkNorm * 0.079f;
    const float relSec = 0.030f + relNorm * 0.570f;
    const float atkCoeff = static_cast<float>(std::exp(-1.0 / (atkSec * sr)));
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (relSec * sr)));
    const float slope = 1.0f - (1.0f / ratio);
    const auto& key = ctx.detector ? *ctx.detector : audio;
    float maxReduction = 0.f;
    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float peak = i < key.numFrames && key.left && key.right ? std::max(std::fabs(key.left[i]), std::fabs(key.right[i])) : 0.f;
        const float inDb = 20.0f * std::log10(std::max(peak, 1e-4f));
        const float coeff = (inDb > envDb_) ? atkCoeff : relCoeff;
        envDb_ = coeff * envDb_ + (1.0f - coeff) * inDb;
        if (!std::isfinite(envDb_)) envDb_ = -60.0f;

        const float overDb = std::max(0.0f, envDb_ - thresh);
        const float grDb = -overDb * slope;
        maxReduction = std::max(maxReduction,-grDb);
        const float gain = std::pow(10.0f, grDb / 20.0f) * makeupLin;

        audio.left[i]  = std::clamp(audio.left[i] * gain, -4.0f, 4.0f);
        audio.right[i] = std::clamp(audio.right[i] * gain, -4.0f, 4.0f);
    }
    reductionDb_.store(maxReduction,std::memory_order_relaxed);
}

ParameterDescriptor StudioCompressorNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kThresholdDb: return {kThresholdDb, "Thresh",  "Comp", -36.0f, 0.0f,  -14.0f, "dB"};
        case kRatio:       return {kRatio,       "Ratio",   "Comp", 1.0f,   12.0f, 4.0f,   ":1"};
        case kAttack:      return {kAttack,      "Attack",  "Comp", 0.0f,   1.0f,  0.22f,  "ms"};
        case kRelease:     return {kRelease,     "Release", "Comp", 0.0f,   1.0f,  0.35f,  "ms"};
        case kMakeupDb:    return {kMakeupDb,    "Makeup",  "Comp", 0.0f,   18.0f, 3.0f,   "dB"};
        default:           return {};
    }
}

void StudioCompressorNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kThresholdDb: thresholdDb_.store(std::clamp(value, -36.0f, 0.0f), std::memory_order_relaxed); break;
        case kRatio:       ratio_.store(std::clamp(value, 1.0f, 12.0f), std::memory_order_relaxed); break;
        case kAttack:      attack_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kRelease:     release_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMakeupDb:    makeupDb_.store(std::clamp(value, 0.0f, 18.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StudioCompressorNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kThresholdDb: return thresholdDb_.load(std::memory_order_relaxed);
        case kRatio:       return ratio_.load(std::memory_order_relaxed);
        case kAttack:      return attack_.load(std::memory_order_relaxed);
        case kRelease:     return release_.load(std::memory_order_relaxed);
        case kMakeupDb:    return makeupDb_.load(std::memory_order_relaxed);
        default:           return 0.0f;
    }
}

// ============================================================================
// ChorusEnsembleNode
// ============================================================================
void ChorusEnsembleNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const size_t maxSamples = static_cast<size_t>(sampleRate_ * 0.06) + 64;
    bufL_.assign(maxSamples, 0.0f);
    bufR_.assign(maxSamples, 0.0f);
    writePos_ = 0;
    lfoPhase_ = 0.0;
}

void ChorusEnsembleNode::reset() noexcept {
    std::fill(bufL_.begin(), bufL_.end(), 0.0f);
    std::fill(bufR_.begin(), bufR_.end(), 0.0f);
    writePos_ = 0;
    lfoPhase_ = 0.0;
}

void ChorusEnsembleNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bufL_.size() < 64) return;
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float rateHz = 0.15f + std::clamp(rate_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 5.0f;
    const float depthMs = std::clamp(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 8.0f;
    const float baseMs = 4.0f + std::clamp(delay_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 18.0f;
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float dry = 1.0f - mix * 0.5f;
    const int32_t bufSize = static_cast<int32_t>(bufL_.size());

    auto readInterp = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const float d = std::clamp(delaySamples, 1.0f, static_cast<float>(bufSize - 3));
        float rPos = static_cast<float>(writePos_) - d;
        while (rPos < 0.0f) rPos += static_cast<float>(bufSize);
        const int32_t i0 = static_cast<int32_t>(rPos) % bufSize;
        const int32_t i1 = (i0 + 1) % bufSize;
        const float frac = rPos - std::floor(rPos);
        return buf[static_cast<size_t>(i0)] + (buf[static_cast<size_t>(i1)] - buf[static_cast<size_t>(i0)]) * frac;
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = audio.left[i];
        const float inR = audio.right[i];
        bufL_[static_cast<size_t>(writePos_)] = inL;
        bufR_[static_cast<size_t>(writePos_)] = inR;

        lfoPhase_ += static_cast<double>(rateHz) / sr;
        if (lfoPhase_ >= 1.0) lfoPhase_ -= 1.0;

        const float lfoL = std::sin(static_cast<float>(6.28318530717958647692 * lfoPhase_));
        const float lfoR = std::cos(static_cast<float>(6.28318530717958647692 * lfoPhase_)); // 90° quadrature stereo spread!
        const float dL = static_cast<float>((baseMs + depthMs * 0.5f * (lfoL + 1.0f)) * 0.001 * sr);
        const float dR = static_cast<float>((baseMs + depthMs * 0.5f * (lfoR + 1.0f)) * 0.001 * sr);

        const float wetL = readInterp(bufL_, dL);
        const float wetR = readInterp(bufR_, dR);
        audio.left[i]  = inL * dry + wetL * mix;
        audio.right[i] = inR * dry + wetR * mix;

        if (++writePos_ >= bufSize) writePos_ = 0;
    }
}

ParameterDescriptor ChorusEnsembleNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kRate:  return {kRate,  "Rate",  "Chorus", 0.0f, 1.0f, 0.28f, "Hz"};
        case kDepth: return {kDepth, "Depth", "Chorus", 0.0f, 1.0f, 0.48f, "%"};
        case kDelay: return {kDelay, "Delay", "Chorus", 0.0f, 1.0f, 0.38f, "ms"};
        case kMix:   return {kMix,   "Mix",   "Chorus", 0.0f, 1.0f, 0.42f, "%"};
        default:     return {};
    }
}

void ChorusEnsembleNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kRate:  rate_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDepth: depth_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDelay: delay_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:   mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float ChorusEnsembleNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kRate:  return rate_.load(std::memory_order_relaxed);
        case kDepth: return depth_.load(std::memory_order_relaxed);
        case kDelay: return delay_.load(std::memory_order_relaxed);
        case kMix:   return mix_.load(std::memory_order_relaxed);
        default:     return 0.0f;
    }
}

// ============================================================================
// TubeOverdriveNode
// ============================================================================
void TubeOverdriveNode::prepare(double, int32_t) {
    reset();
}

void TubeOverdriveNode::reset() noexcept {
    lpL_ = lpR_ = holdL_ = holdR_ = holdCounter_ = 0.0f;
}

void TubeOverdriveNode::process(StereoBufferView& audio, const ProcessContext&) noexcept {
    const float drive = std::clamp(drive_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float tone = std::clamp(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float crush = std::clamp(crush_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float dry = 1.0f - mix;

    const float preGain = 1.0f + drive * 14.0f;
    const float lpAlpha = std::clamp(0.06f + tone * 0.88f, 0.05f, 0.96f);
    const float holdStep = 1.0f + crush * 14.0f;
    const float quantLevels = 256.0f - crush * 246.0f; // down to ~10 steps for vintage lo-fi

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = audio.left[i];
        const float inR = audio.right[i];

        // Asymmetric warm tube saturation
        float wL = softClipTanh(inL * preGain + 0.08f * drive) - softClipTanh(0.08f * drive);
        float wR = softClipTanh(inR * preGain + 0.08f * drive) - softClipTanh(0.08f * drive);

        if (crush > 0.02f) {
            holdCounter_ += 1.0f;
            if (holdCounter_ >= holdStep) {
                holdCounter_ -= holdStep;
                holdL_ = std::round(wL * quantLevels) / quantLevels;
                holdR_ = std::round(wR * quantLevels) / quantLevels;
            }
            wL = holdL_;
            wR = holdR_;
        }

        lpL_ += (wL - lpL_) * lpAlpha;
        lpR_ += (wR - lpR_) * lpAlpha;

        audio.left[i]  = std::clamp(inL * dry + lpL_ * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + lpR_ * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor TubeOverdriveNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kDrive: return {kDrive, "Drive", "Drive", 0.0f, 1.0f, 0.42f, "%"};
        case kTone:  return {kTone,  "Tone",  "Drive", 0.0f, 1.0f, 0.68f, "Hz"};
        case kCrush: return {kCrush, "Crush", "Drive", 0.0f, 1.0f, 0.0f,  "%"};
        case kMix:   return {kMix,   "Mix",   "Drive", 0.0f, 1.0f, 0.65f, "%"};
        default:     return {};
    }
}

void TubeOverdriveNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kDrive: drive_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kTone:  tone_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kCrush: crush_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:   mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float TubeOverdriveNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kDrive: return drive_.load(std::memory_order_relaxed);
        case kTone:  return tone_.load(std::memory_order_relaxed);
        case kCrush: return crush_.load(std::memory_order_relaxed);
        case kMix:   return mix_.load(std::memory_order_relaxed);
        default:     return 0.0f;
    }
}

} // namespace irideswave
