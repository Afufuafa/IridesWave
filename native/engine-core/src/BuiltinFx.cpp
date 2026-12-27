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

// ============================================================================
// StereoPhaserNode (6-stage quadrature allpass phaser with bipolar feedback)
// ============================================================================
void StereoPhaserNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void StereoPhaserNode::reset() noexcept {
    for (int32_t s = 0; s < kStages; ++s) {
        apStateL_[s] = 0.0f;
        apStateR_[s] = 0.0f;
    }
    fbL_ = fbR_ = 0.0f;
    lfoPhase_ = 0.0;
}

void StereoPhaserNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float srF = static_cast<float>(sr);
    const float maxFreq = srF * 0.42f;

    const float rateNorm = std::clamp(rate_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float depth = std::clamp(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float feedback = std::clamp(feedback_.load(std::memory_order_relaxed), -0.9f, 0.9f);
    const float centerNorm = std::clamp(center_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float rateHz = 0.08f * std::pow(75.0f, rateNorm); // 0.08Hz .. 6.0Hz
    const float centerHz = 180.0f * std::pow(4200.0f / 180.0f, centerNorm); // 180Hz .. 4200Hz
    const double phaseInc = static_cast<double>(rateHz) / sr;
    const float dry = 1.0f - mix;

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float angle = static_cast<float>(static_cast<double>(kTwoPi) * lfoPhase_);
        const float lfoL = std::sin(angle);
        const float lfoR = std::cos(angle); // 90 deg quadrature stereo spread

        lfoPhase_ += phaseInc;
        if (lfoPhase_ >= 1.0) lfoPhase_ -= 1.0;

        const float freqL = std::clamp(centerHz * std::pow(2.0f, lfoL * depth * 2.2f), 60.0f, maxFreq);
        const float freqR = std::clamp(centerHz * std::pow(2.0f, lfoR * depth * 2.2f), 60.0f, maxFreq);
        const float tL = std::tan(kPi * freqL / srF);
        const float tR = std::tan(kPi * freqR / srF);
        const float aL = std::clamp((1.0f - tL) / (1.0f + tL), -0.98f, 0.98f);
        const float aR = std::clamp((1.0f - tR) / (1.0f + tR), -0.98f, 0.98f);

        float xL = softClipTanh(inL + fbL_ * feedback);
        float xR = softClipTanh(inR + fbR_ * feedback);

        for (int32_t s = 0; s < kStages; ++s) {
            const float yL = aL * xL + apStateL_[s];
            apStateL_[s] = xL - aL * yL;
            xL = yL;

            const float yR = aR * xR + apStateR_[s];
            apStateR_[s] = xR - aR * yR;
            xR = yR;
        }

        if (!std::isfinite(xL) || std::fabs(xL) > 16.0f) {
            xL = 0.0f;
            for (int32_t s = 0; s < kStages; ++s) apStateL_[s] = 0.0f;
        }
        if (!std::isfinite(xR) || std::fabs(xR) > 16.0f) {
            xR = 0.0f;
            for (int32_t s = 0; s < kStages; ++s) apStateR_[s] = 0.0f;
        }

        fbL_ = softClipTanh(xL);
        fbR_ = softClipTanh(xR);

        audio.left[i]  = std::clamp(inL * dry + xL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + xR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor StereoPhaserNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kRate:     return {kRate,     "Rate",     "Phaser",  0.0f,  1.0f, 0.32f, "Hz"};
        case kDepth:    return {kDepth,    "Depth",    "Phaser",  0.0f,  1.0f, 0.68f, "%"};
        case kFeedback: return {kFeedback, "Feedback", "Phaser", -0.9f,  0.9f, 0.45f, "%"};
        case kCenter:   return {kCenter,   "Center",   "Phaser",  0.0f,  1.0f, 0.48f, "Hz"};
        case kMix:      return {kMix,      "Mix",      "Phaser",  0.0f,  1.0f, 0.50f, "%"};
        default:        return {};
    }
}

void StereoPhaserNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kRate:     rate_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDepth:    depth_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kFeedback: feedback_.store(std::clamp(value, -0.9f, 0.9f), std::memory_order_relaxed); break;
        case kCenter:   center_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:      mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StereoPhaserNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kRate:     return rate_.load(std::memory_order_relaxed);
        case kDepth:    return depth_.load(std::memory_order_relaxed);
        case kFeedback: return feedback_.load(std::memory_order_relaxed);
        case kCenter:   return center_.load(std::memory_order_relaxed);
        case kMix:      return mix_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// StereoFlangerNode (Cubic-interpolated stereo tape/jet flanger)
// ============================================================================
void StereoFlangerNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const size_t maxSamples = static_cast<size_t>(sampleRate_ * 0.04) + 64; // 40ms (>= 30ms)
    bufL_.assign(maxSamples, 0.0f);
    bufR_.assign(maxSamples, 0.0f);
    reset();
}

void StereoFlangerNode::reset() noexcept {
    std::fill(bufL_.begin(), bufL_.end(), 0.0f);
    std::fill(bufR_.begin(), bufR_.end(), 0.0f);
    writePos_ = 0;
    lfoPhase_ = 0.0;
}

void StereoFlangerNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right || bufL_.size() < 64) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const int32_t bufSize = static_cast<int32_t>(bufL_.size());

    const float rateNorm = std::clamp(rate_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float depth = std::clamp(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float feedback = std::clamp(feedback_.load(std::memory_order_relaxed), -0.88f, 0.88f);
    const float manualNorm = std::clamp(manual_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float rateHz = 0.05f * std::pow(100.0f, rateNorm); // 0.05Hz .. 5.0Hz
    const float baseMs = 0.3f + manualNorm * 7.7f;           // 0.3ms .. 8.0ms
    const float sweepMs = depth * 6.5f;
    const double phaseInc = static_cast<double>(rateHz) / sr;
    const float dry = 1.0f - mix;
    const float maxDelaySamples = static_cast<float>(bufSize - 4);

    auto readCubic = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const float d = std::clamp(delaySamples, 1.5f, maxDelaySamples);
        float rPos = static_cast<float>(writePos_) - d;
        while (rPos < 0.0f) rPos += static_cast<float>(bufSize);
        const int32_t i1 = static_cast<int32_t>(rPos) % bufSize;
        const float frac = rPos - std::floor(rPos);
        const int32_t i0 = (i1 + bufSize - 1) % bufSize;
        const int32_t i2 = (i1 + 1) % bufSize;
        const int32_t i3 = (i1 + 2) % bufSize;

        const float y0 = buf[static_cast<size_t>(i0)];
        const float y1 = buf[static_cast<size_t>(i1)];
        const float y2 = buf[static_cast<size_t>(i2)];
        const float y3 = buf[static_cast<size_t>(i3)];

        // 4-point Catmull-Rom cubic interpolation
        const float c0 = y1;
        const float c1 = 0.5f * (y2 - y0);
        const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        return ((c3 * frac + c2) * frac + c1) * frac + c0;
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float lfoL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhase_));
        // 120-degree stereo LFO phase offset
        const float lfoR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * (lfoPhase_ + 1.0 / 3.0)));

        lfoPhase_ += phaseInc;
        if (lfoPhase_ >= 1.0) lfoPhase_ -= 1.0;

        const float dL = static_cast<float>((baseMs + sweepMs * 0.5f * (lfoL + 1.0f)) * 0.001 * sr);
        const float dR = static_cast<float>((baseMs + sweepMs * 0.5f * (lfoR + 1.0f)) * 0.001 * sr);

        const float wetL = readCubic(bufL_, dL);
        const float wetR = readCubic(bufR_, dR);

        bufL_[static_cast<size_t>(writePos_)] = softClipTanh(inL + wetL * feedback);
        bufR_[static_cast<size_t>(writePos_)] = softClipTanh(inR + wetR * feedback);

        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);

        if (++writePos_ >= bufSize) writePos_ = 0;
    }
}

ParameterDescriptor StereoFlangerNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kRate:     return {kRate,     "Rate",     "Flanger",  0.0f,   1.0f, 0.26f, "Hz"};
        case kDepth:    return {kDepth,    "Depth",    "Flanger",  0.0f,   1.0f, 0.62f, "%"};
        case kFeedback: return {kFeedback, "Feedback", "Flanger", -0.88f, 0.88f, 0.52f, "%"};
        case kManual:   return {kManual,   "Delay",    "Flanger",  0.0f,   1.0f, 0.28f, "ms"};
        case kMix:      return {kMix,      "Mix",      "Flanger",  0.0f,   1.0f, 0.50f, "%"};
        default:        return {};
    }
}

void StereoFlangerNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kRate:     rate_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDepth:    depth_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kFeedback: feedback_.store(std::clamp(value, -0.88f, 0.88f), std::memory_order_relaxed); break;
        case kManual:   manual_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:      mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StereoFlangerNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kRate:     return rate_.load(std::memory_order_relaxed);
        case kDepth:    return depth_.load(std::memory_order_relaxed);
        case kFeedback: return feedback_.load(std::memory_order_relaxed);
        case kManual:   return manual_.load(std::memory_order_relaxed);
        case kMix:      return mix_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// AutoPanTremoloNode (Click-free Auto-Pan & Tremolo with sine-to-gate shape)
// ============================================================================
void AutoPanTremoloNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void AutoPanTremoloNode::reset() noexcept {
    lfoPhase_ = 0.0;
    smoothedDepth_ = std::clamp(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    smoothedPhase_ = std::clamp(phase_.load(std::memory_order_relaxed), 0.0f, 1.0f);
}

void AutoPanTremoloNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float rateNorm = std::clamp(rate_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float targetDepth = std::clamp(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float targetPhase = std::clamp(phase_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float shape = std::clamp(shape_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float rateHz = 0.25f * std::pow(56.0f, rateNorm); // 0.25Hz .. 14.0Hz
    const double phaseInc = static_cast<double>(rateHz) / sr;
    const float shapeDrive = 1.0f + shape * 14.0f;
    const float invNorm = 1.0f / std::max(std::tanh(shapeDrive), 0.1f);
    const float smoothAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.005 * sr))), 0.001f, 0.2f);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        smoothedDepth_ += (targetDepth - smoothedDepth_) * smoothAlpha;
        smoothedPhase_ += (targetPhase - smoothedPhase_) * smoothAlpha;

        const float sL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhase_));
        const float sR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * (lfoPhase_ + smoothedPhase_ * 0.5)));

        lfoPhase_ += phaseInc;
        if (lfoPhase_ >= 1.0) lfoPhase_ -= 1.0;

        const float gL = std::tanh(sL * shapeDrive) * invNorm;
        const float gR = std::tanh(sR * shapeDrive) * invNorm;
        const float waveL = 0.5f * ((sL + (gL - sL) * shape) + 1.0f);
        const float waveR = 0.5f * ((sR + (gR - sR) * shape) + 1.0f);

        const float modL = 1.0f - smoothedDepth_ * (1.0f - waveL);
        const float modR = 1.0f - smoothedDepth_ * (1.0f - waveR);
        const float gainL = 1.0f + (modL - 1.0f) * mix;
        const float gainR = 1.0f + (modR - 1.0f) * mix;

        audio.left[i]  = std::clamp(inL * gainL, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * gainR, -4.0f, 4.0f);
    }
}

ParameterDescriptor AutoPanTremoloNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kRate:  return {kRate,  "Rate",   "Tremolo", 0.0f, 1.0f, 0.40f, "Hz"};
        case kDepth: return {kDepth, "Depth",  "Tremolo", 0.0f, 1.0f, 0.65f, "%"};
        case kPhase: return {kPhase, "Stereo", "Tremolo", 0.0f, 1.0f, 0.50f, "°"};
        case kShape: return {kShape, "Shape",  "Tremolo", 0.0f, 1.0f, 0.20f, "%"};
        case kMix:   return {kMix,   "Mix",    "Tremolo", 0.0f, 1.0f, 1.0f,  "%"};
        default:     return {};
    }
}

void AutoPanTremoloNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kRate:  rate_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kDepth: depth_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kPhase: phase_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kShape: shape_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kMix:   mix_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float AutoPanTremoloNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kRate:  return rate_.load(std::memory_order_relaxed);
        case kDepth: return depth_.load(std::memory_order_relaxed);
        case kPhase: return phase_.load(std::memory_order_relaxed);
        case kShape: return shape_.load(std::memory_order_relaxed);
        case kMix:   return mix_.load(std::memory_order_relaxed);
        default:     return 0.0f;
    }
}

// ============================================================================
// ShimmerReverbNode (6-comb stereo reverb + octave-up Hann pitch shifter)
// ============================================================================
ShimmerReverbNode::ShimmerReverbNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.38f, std::memory_order_relaxed);
}

void ShimmerReverbNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const double scale = sampleRate_ / 44100.0;

    constexpr int32_t combLengthsL[kNumCombs] = {1117, 1217, 1327, 1453, 1579, 1699};
    constexpr int32_t combLengthsR[kNumCombs] = {1151, 1249, 1361, 1487, 1609, 1733};
    constexpr int32_t apLengthsL[kNumAllpasses] = {557, 443};
    constexpr int32_t apLengthsR[kNumAllpasses] = {599, 479};

    for (int32_t i = 0; i < kNumCombs; ++i) {
        combL_[i].buf.assign(static_cast<size_t>(std::max(32, static_cast<int32_t>(combLengthsL[i] * scale))), 0.0f);
        combR_[i].buf.assign(static_cast<size_t>(std::max(32, static_cast<int32_t>(combLengthsR[i] * scale))), 0.0f);
    }
    for (int32_t i = 0; i < kNumAllpasses; ++i) {
        apL_[i].buf.assign(static_cast<size_t>(std::max(32, static_cast<int32_t>(apLengthsL[i] * scale))), 0.0f);
        apR_[i].buf.assign(static_cast<size_t>(std::max(32, static_cast<int32_t>(apLengthsR[i] * scale))), 0.0f);
    }

    // ~64ms dual-head Hann-window pitch shifter buffers
    const size_t pitchSamples = static_cast<size_t>(std::max(512, static_cast<int32_t>(sampleRate_ * 0.064)));
    pitchBufL_.assign(pitchSamples, 0.0f);
    pitchBufR_.assign(pitchSamples, 0.0f);
    reset();
}

void ShimmerReverbNode::reset() noexcept {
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
    std::fill(pitchBufL_.begin(), pitchBufL_.end(), 0.0f);
    std::fill(pitchBufR_.begin(), pitchBufR_.end(), 0.0f);
    pitchWritePos_ = 0;
    grainPhaseL_ = 0.0f;
    grainPhaseR_ = 0.25f;
    shimmerFbL_ = shimmerFbR_ = 0.0f;
    hpStateL_ = hpStateR_ = 0.0f;
    toneStateL_ = toneStateR_ = 0.0f;
}

void ShimmerReverbNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right ||
        combL_[0].buf.empty() || pitchBufL_.size() < 64) {
        return;
    }

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float decay = 0.62f + 0.31f * std::clamp(decay_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float shimmerAmt = std::clamp(shimmer_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float damp = 0.08f + 0.72f * std::clamp(damping_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float toneNorm = std::clamp(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float mix = std::clamp(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    const float dry = 1.0f - mix;
    const float shimmerFbGain = shimmerAmt * 0.36f;

    // High-pass (~280Hz) inside shimmer feedback to prevent low-end mud buildup
    const float hpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * 280.0 / sr)), 0.002f, 0.2f);
    // Wet output brightness low-pass (800Hz .. 14kHz)
    const float toneHz = 800.0f * std::pow(17.5f, toneNorm);
    const float toneAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * toneHz / sr)), 0.01f, 0.96f);

    const int32_t pitchSize = static_cast<int32_t>(pitchBufL_.size());
    const float grainSpan = static_cast<float>(pitchSize - 8);
    const float grainInc = 1.0f / std::max(grainSpan, 1.0f);

    auto readLinear = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const float d = std::clamp(delaySamples, 1.0f, static_cast<float>(pitchSize - 3));
        float rPos = static_cast<float>(pitchWritePos_) - d;
        while (rPos < 0.0f) rPos += static_cast<float>(pitchSize);
        const int32_t i0 = static_cast<int32_t>(rPos) % pitchSize;
        const int32_t i1 = (i0 + 1) % pitchSize;
        const float frac = rPos - std::floor(rPos);
        const float s0 = buf[static_cast<size_t>(i0)];
        return s0 + (buf[static_cast<size_t>(i1)] - s0) * frac;
    };

    constexpr float kInvCombs = 1.0f / static_cast<float>(kNumCombs);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float tankInL = (inL + inR * 0.25f) * 0.085f + shimmerFbL_ * shimmerFbGain;
        const float tankInR = (inR + inL * 0.25f) * 0.085f + shimmerFbR_ * shimmerFbGain;

        float sumL = 0.0f;
        float sumR = 0.0f;
        for (int32_t c = 0; c < kNumCombs; ++c) {
            sumL += combL_[c].process(tankInL, decay, damp);
            sumR += combR_[c].process(tankInR, decay, damp);
        }
        sumL *= kInvCombs;
        sumR *= kInvCombs;

        for (int32_t a = 0; a < kNumAllpasses; ++a) {
            sumL = apL_[a].process(sumL);
            sumR = apR_[a].process(sumR);
        }

        // High-pass shimmer input before pitch-shifting
        hpStateL_ += (sumL - hpStateL_) * hpAlpha;
        hpStateR_ += (sumR - hpStateR_) * hpAlpha;
        const float hpL = sumL - hpStateL_;
        const float hpR = sumR - hpStateR_;

        pitchBufL_[static_cast<size_t>(pitchWritePos_)] = softClipTanh(hpL);
        pitchBufR_[static_cast<size_t>(pitchWritePos_)] = softClipTanh(hpR);

        // Dual-tap Hann crossfading +12 semitone (octave-up) read pointers
        const float pLA = grainPhaseL_;
        const float pLB = (pLA >= 0.5f) ? (pLA - 0.5f) : (pLA + 0.5f);
        const float wLA = 0.5f * (1.0f - std::cos(kTwoPi * pLA));
        const float wLB = 1.0f - wLA;
        const float shL = readLinear(pitchBufL_, (1.0f - pLA) * grainSpan + 2.0f) * wLA +
                          readLinear(pitchBufL_, (1.0f - pLB) * grainSpan + 2.0f) * wLB;

        const float pRA = grainPhaseR_;
        const float pRB = (pRA >= 0.5f) ? (pRA - 0.5f) : (pRA + 0.5f);
        const float wRA = 0.5f * (1.0f - std::cos(kTwoPi * pRA));
        const float wRB = 1.0f - wRA;
        const float shR = readLinear(pitchBufR_, (1.0f - pRA) * grainSpan + 2.0f) * wRA +
                          readLinear(pitchBufR_, (1.0f - pRB) * grainSpan + 2.0f) * wRB;

        grainPhaseL_ += grainInc;
        if (grainPhaseL_ >= 1.0f) grainPhaseL_ -= 1.0f;
        grainPhaseR_ += grainInc;
        if (grainPhaseR_ >= 1.0f) grainPhaseR_ -= 1.0f;
        if (++pitchWritePos_ >= pitchSize) pitchWritePos_ = 0;

        // Slight cross-stereo shimmer injection for wide angelic bloom
        shimmerFbL_ = std::isfinite(shR) ? softClipTanh(shR * 0.85f + shL * 0.15f) : 0.0f;
        shimmerFbR_ = std::isfinite(shL) ? softClipTanh(shL * 0.85f + shR * 0.15f) : 0.0f;

        const float rawWetL = sumL * 1.45f + shL * shimmerAmt * 0.55f;
        const float rawWetR = sumR * 1.45f + shR * shimmerAmt * 0.55f;

        toneStateL_ += (rawWetL - toneStateL_) * toneAlpha;
        toneStateR_ += (rawWetR - toneStateR_) * toneAlpha;
        if (!std::isfinite(toneStateL_)) toneStateL_ = 0.0f;
        if (!std::isfinite(toneStateR_)) toneStateR_ = 0.0f;

        const float wetL = softClipTanh(toneStateL_);
        const float wetR = softClipTanh(toneStateR_);

        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor ShimmerReverbNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kDecay:   return {kDecay,   "Decay",   "Shimmer", 0.0f, 1.0f, 0.78f, "%"};
        case kShimmer: return {kShimmer, "Shimmer", "Shimmer", 0.0f, 1.0f, 0.48f, "%"};
        case kDamping: return {kDamping, "Damping", "Shimmer", 0.0f, 1.0f, 0.38f, "%"};
        case kTone:    return {kTone,    "Tone",    "Shimmer", 0.0f, 1.0f, 0.65f, "%"};
        case kMix:     return {kMix,     "Mix",     "Shimmer", 0.0f, 1.0f, 0.38f, "%"};
        default:       return {};
    }
}

void ShimmerReverbNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = std::clamp(value, 0.0f, 1.0f);
    switch (paramId) {
        case kDecay:   decay_.store(v, std::memory_order_relaxed); break;
        case kShimmer: shimmer_.store(v, std::memory_order_relaxed); break;
        case kDamping: damping_.store(v, std::memory_order_relaxed); break;
        case kTone:    tone_.store(v, std::memory_order_relaxed); break;
        case kMix:     mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float ShimmerReverbNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kDecay:   return decay_.load(std::memory_order_relaxed);
        case kShimmer: return shimmer_.load(std::memory_order_relaxed);
        case kDamping: return damping_.load(std::memory_order_relaxed);
        case kTone:    return tone_.load(std::memory_order_relaxed);
        case kMix:     return mix_.load(std::memory_order_relaxed);
        default:       return 0.0f;
    }
}

// ============================================================================
// StereoWidenerNode (M/S width + 2-pole Bass Mono Side HPF + Haas delay)
// ============================================================================
namespace {
BiquadCoeffs makeHighPass(double sr, double freqHz, double q) noexcept {
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.0005, 0.45);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW / (2.0 * std::max(0.2, q));

    const double b0 = (1.0 + cosW) * 0.5;
    const double b1 = -(1.0 + cosW);
    const double b2 = (1.0 + cosW) * 0.5;
    const double a0 = 1.0 + alpha;
    const double a1 = -2.0 * cosW;
    const double a2 = 1.0 - alpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}
} // namespace

void StereoWidenerNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const size_t maxSamples = static_cast<size_t>(sampleRate_ * 0.025) + 16; // 25ms covers 0..18ms Haas
    haasBuf_.assign(maxSamples, 0.0f);
    reset();
}

void StereoWidenerNode::reset() noexcept {
    sideZ1_ = sideZ2_ = 0.0f;
    std::fill(haasBuf_.begin(), haasBuf_.end(), 0.0f);
    haasWritePos_ = 0;
    smoothedHaasSamples_ = static_cast<float>(
        std::clamp(haas_.load(std::memory_order_relaxed), 0.0f, 1.0f) * 0.018 * sampleRate_);
}

void StereoWidenerNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right || haasBuf_.size() < 16) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float width = std::clamp(width_.load(std::memory_order_relaxed), 0.0f, 2.0f);
    const float bassMono = std::clamp(bassMono_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float haasNorm = std::clamp(haas_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float outGain = std::clamp(output_.load(std::memory_order_relaxed), 0.25f, 1.5f);

    const double bassMonoHz = 40.0 * std::pow(7.5, static_cast<double>(bassMono)); // 40Hz .. 300Hz
    const auto hpSide = makeHighPass(sr, bassMonoHz, 0.70710678);
    const int32_t haasBufSize = static_cast<int32_t>(haasBuf_.size());
    const float targetHaasSamples = std::clamp(
        static_cast<float>(haasNorm * 0.018 * sr), 0.0f, static_cast<float>(haasBufSize - 3));
    const float smoothAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.010 * sr))), 0.0005f, 0.1f);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float mid = 0.5f * (inL + inR);
        float side = 0.5f * (inL - inR);

        if (bassMono > 0.005f) {
            side = runBiquad(side, sideZ1_, sideZ2_, hpSide);
        }
        side *= width;

        const float outL = mid + side;
        float outR = mid - side;

        haasBuf_[static_cast<size_t>(haasWritePos_)] = outR;
        smoothedHaasSamples_ += (targetHaasSamples - smoothedHaasSamples_) * smoothAlpha;
        if (smoothedHaasSamples_ > 0.5f) {
            float rPos = static_cast<float>(haasWritePos_) - smoothedHaasSamples_;
            while (rPos < 0.0f) rPos += static_cast<float>(haasBufSize);
            const int32_t i0 = static_cast<int32_t>(rPos) % haasBufSize;
            const int32_t i1 = (i0 + 1) % haasBufSize;
            const float frac = rPos - std::floor(rPos);
            const float s0 = haasBuf_[static_cast<size_t>(i0)];
            outR = s0 + (haasBuf_[static_cast<size_t>(i1)] - s0) * frac;
        }
        if (++haasWritePos_ >= haasBufSize) haasWritePos_ = 0;

        audio.left[i]  = softClipTanh(outL * outGain);
        audio.right[i] = softClipTanh(outR * outGain);
    }
}

ParameterDescriptor StereoWidenerNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kWidth:    return {kWidth,    "Width",     "Imager", 0.0f,  2.0f, 1.25f, "%"};
        case kBassMono: return {kBassMono, "Bass Mono", "Imager", 0.0f,  1.0f, 0.35f, "Hz"};
        case kHaas:     return {kHaas,     "Haas",      "Imager", 0.0f,  1.0f, 0.15f, "ms"};
        case kOutput:   return {kOutput,   "Output",    "Imager", 0.25f, 1.5f, 1.0f,  "x"};
        default:        return {};
    }
}

void StereoWidenerNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kWidth:    width_.store(std::clamp(value, 0.0f, 2.0f), std::memory_order_relaxed); break;
        case kBassMono: bassMono_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kHaas:     haas_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case kOutput:   output_.store(std::clamp(value, 0.25f, 1.5f), std::memory_order_relaxed); break;
        default: break;
    }
}

float StereoWidenerNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kWidth:    return width_.load(std::memory_order_relaxed);
        case kBassMono: return bassMono_.load(std::memory_order_relaxed);
        case kHaas:     return haas_.load(std::memory_order_relaxed);
        case kOutput:   return output_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// Shared RBJ / Sanitization helpers for Pro Studio FX suite (Ordinals 12..17)
// ============================================================================
namespace {
inline float clampFinite(float v, float lo, float hi, float fallback) noexcept {
    if (!std::isfinite(v)) return fallback;
    return std::clamp(v, lo, hi);
}

BiquadCoeffs makeEqLowPass(double sr, double freqHz, double q) noexcept {
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.0001, 0.455);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW / (2.0 * std::max(0.2, q));

    const double b0 = (1.0 - cosW) * 0.5;
    const double b1 = 1.0 - cosW;
    const double b2 = (1.0 - cosW) * 0.5;
    const double a0 = 1.0 + alpha;
    const double a1 = -2.0 * cosW;
    const double a2 = 1.0 - alpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

BiquadCoeffs makeEqHighPass(double sr, double freqHz, double q) noexcept {
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.0001, 0.455);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW / (2.0 * std::max(0.2, q));

    const double b0 = (1.0 + cosW) * 0.5;
    const double b1 = -(1.0 + cosW);
    const double b2 = (1.0 + cosW) * 0.5;
    const double a0 = 1.0 + alpha;
    const double a1 = -2.0 * cosW;
    const double a2 = 1.0 - alpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

BiquadCoeffs makeEqAllPass(double sr, double freqHz, double q) noexcept {
    const double w0 = 6.28318530717958647692 * std::clamp(freqHz / sr, 0.0001, 0.455);
    const double cosW = std::cos(w0);
    const double sinW = std::sin(w0);
    const double alpha = sinW / (2.0 * std::max(0.2, q));

    const double b0 = 1.0 - alpha;
    const double b1 = -2.0 * cosW;
    const double b2 = 1.0 + alpha;
    const double a0 = 1.0 + alpha;
    const double a1 = -2.0 * cosW;
    const double a2 = 1.0 - alpha;
    const double invA0 = 1.0 / std::max(std::fabs(a0), 1e-9);
    return {static_cast<float>(b0 * invA0), static_cast<float>(b1 * invA0),
            static_cast<float>(b2 * invA0), static_cast<float>(a1 * invA0),
            static_cast<float>(a2 * invA0)};
}

inline float readCatmullRom(const std::vector<float>& buf, int32_t writePos, float delaySamples) noexcept {
    const int32_t bufSize = static_cast<int32_t>(buf.size());
    const float d = std::clamp(delaySamples, 1.5f, static_cast<float>(bufSize - 4));
    float rPos = static_cast<float>(writePos) - d;
    while (rPos < 0.0f) rPos += static_cast<float>(bufSize);
    const int32_t i1 = static_cast<int32_t>(rPos) % bufSize;
    const float frac = rPos - std::floor(rPos);
    const int32_t i0 = (i1 + bufSize - 1) % bufSize;
    const int32_t i2 = (i1 + 1) % bufSize;
    const int32_t i3 = (i1 + 2) % bufSize;

    const float y0 = buf[static_cast<size_t>(i0)];
    const float y1 = buf[static_cast<size_t>(i1)];
    const float y2 = buf[static_cast<size_t>(i2)];
    const float y3 = buf[static_cast<size_t>(i3)];

    const float c0 = y1;
    const float c1 = 0.5f * (y2 - y0);
    const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
    const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
    return ((c3 * frac + c2) * frac + c1) * frac + c0;
}
} // namespace

// ============================================================================
// ParametricEq8Node (6-stage RBJ TDF-II Parametric EQ with auto-bypass)
// ============================================================================
void ParametricEq8Node::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void ParametricEq8Node::reset() noexcept {
    hpfSt_.reset();
    lowSt_.reset();
    lmSt_.reset();
    hmSt_.reset();
    highSt_.reset();
    lpfSt_.reset();
}

void ParametricEq8Node::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const double maxFreq = sr * 0.455;

    const float hpfHz   = clampFinite(hpfFreq_.load(std::memory_order_relaxed), 20.0f, 500.0f, 20.0f);
    const float lowDb   = clampFinite(lowGain_.load(std::memory_order_relaxed), -15.0f, 15.0f, 0.0f);
    const float lowHz   = clampFinite(lowFreq_.load(std::memory_order_relaxed), 40.0f, 350.0f, 110.0f);
    const float lmDb    = clampFinite(lmGain_.load(std::memory_order_relaxed), -15.0f, 15.0f, 0.0f);
    const float lmHz    = clampFinite(lmFreq_.load(std::memory_order_relaxed), 180.0f, 1800.0f, 480.0f);
    const float lmQ     = clampFinite(lmQ_.load(std::memory_order_relaxed), 0.35f, 6.0f, 1.2f);
    const float hmDb    = clampFinite(hmGain_.load(std::memory_order_relaxed), -15.0f, 15.0f, 0.0f);
    const float hmHz    = clampFinite(hmFreq_.load(std::memory_order_relaxed), 900.0f, 7500.0f, 2400.0f);
    const float hmQ     = clampFinite(hmQ_.load(std::memory_order_relaxed), 0.35f, 6.0f, 1.2f);
    const float highDb  = clampFinite(highGain_.load(std::memory_order_relaxed), -15.0f, 15.0f, 0.0f);
    const float highHz  = clampFinite(highFreq_.load(std::memory_order_relaxed), 3000.0f, 14000.0f, 7500.0f);
    const float lpfHz   = clampFinite(lpfFreq_.load(std::memory_order_relaxed), 2000.0f, 20000.0f, 20000.0f);

    const bool useHpf  = (hpfHz > 22.0f);
    const bool useLow  = (std::fabs(lowDb) > 0.05f);
    const bool useLm   = (std::fabs(lmDb) > 0.05f);
    const bool useHm   = (std::fabs(hmDb) > 0.05f);
    const bool useHigh = (std::fabs(highDb) > 0.05f);
    const bool useLpf  = (lpfHz < 19500.0f && static_cast<double>(lpfHz) < maxFreq);

    if (!useHpf)  hpfSt_.reset();
    if (!useLow)  lowSt_.reset();
    if (!useLm)   lmSt_.reset();
    if (!useHm)   hmSt_.reset();
    if (!useHigh) highSt_.reset();
    if (!useLpf)  lpfSt_.reset();

    const BiquadCoeffs cHpf  = useHpf  ? makeEqHighPass(sr, std::min<double>(hpfHz, maxFreq), 0.70710678) : BiquadCoeffs{};
    const BiquadCoeffs cLow  = useLow  ? makeLowShelf(sr, std::min<double>(lowHz, maxFreq), lowDb) : BiquadCoeffs{};
    const BiquadCoeffs cLm   = useLm   ? makePeak(sr, std::min<double>(lmHz, maxFreq), lmQ, lmDb) : BiquadCoeffs{};
    const BiquadCoeffs cHm   = useHm   ? makePeak(sr, std::min<double>(hmHz, maxFreq), hmQ, hmDb) : BiquadCoeffs{};
    const BiquadCoeffs cHigh = useHigh ? makeHighShelf(sr, std::min<double>(highHz, maxFreq), highDb) : BiquadCoeffs{};
    const BiquadCoeffs cLpf  = useLpf  ? makeEqLowPass(sr, std::min<double>(lpfHz, maxFreq), 0.70710678) : BiquadCoeffs{};

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        float l = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        float r = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        if (useHpf) {
            l = runBiquad(l, hpfSt_.z1L, hpfSt_.z2L, cHpf);
            r = runBiquad(r, hpfSt_.z1R, hpfSt_.z2R, cHpf);
        }
        if (useLow) {
            l = runBiquad(l, lowSt_.z1L, lowSt_.z2L, cLow);
            r = runBiquad(r, lowSt_.z1R, lowSt_.z2R, cLow);
        }
        if (useLm) {
            l = runBiquad(l, lmSt_.z1L, lmSt_.z2L, cLm);
            r = runBiquad(r, lmSt_.z1R, lmSt_.z2R, cLm);
        }
        if (useHm) {
            l = runBiquad(l, hmSt_.z1L, hmSt_.z2L, cHm);
            r = runBiquad(r, hmSt_.z1R, hmSt_.z2R, cHm);
        }
        if (useHigh) {
            l = runBiquad(l, highSt_.z1L, highSt_.z2L, cHigh);
            r = runBiquad(r, highSt_.z1R, highSt_.z2R, cHigh);
        }
        if (useLpf) {
            l = runBiquad(l, lpfSt_.z1L, lpfSt_.z2L, cLpf);
            r = runBiquad(r, lpfSt_.z1R, lpfSt_.z2R, cLpf);
        }

        audio.left[i]  = std::isfinite(l) ? std::clamp(l, -4.0f, 4.0f) : 0.0f;
        audio.right[i] = std::isfinite(r) ? std::clamp(r, -4.0f, 4.0f) : 0.0f;
    }
}

ParameterDescriptor ParametricEq8Node::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kHpfFreq:  return {kHpfFreq,  "HPF",       "Cut",    20.0f,   500.0f,   20.0f,    "Hz"};
        case kLowGain:  return {kLowGain,  "Low Gain",  "Low",    -15.0f,  15.0f,    0.0f,     "dB"};
        case kLowFreq:  return {kLowFreq,  "Low Freq",  "Low",    40.0f,   350.0f,   110.0f,   "Hz"};
        case kLmGain:   return {kLmGain,   "LM Gain",   "LowMid", -15.0f,  15.0f,    0.0f,     "dB"};
        case kLmFreq:   return {kLmFreq,   "LM Freq",   "LowMid", 180.0f,  1800.0f,  480.0f,   "Hz"};
        case kLmQ:      return {kLmQ,      "LM Q",      "LowMid", 0.35f,   6.0f,     1.2f,     "Q"};
        case kHmGain:   return {kHmGain,   "HM Gain",   "HiMid",  -15.0f,  15.0f,    0.0f,     "dB"};
        case kHmFreq:   return {kHmFreq,   "HM Freq",   "HiMid",  900.0f,  7500.0f,  2400.0f,  "Hz"};
        case kHmQ:      return {kHmQ,      "HM Q",      "HiMid",  0.35f,   6.0f,     1.2f,     "Q"};
        case kHighGain: return {kHighGain, "High Gain", "High",   -15.0f,  15.0f,    0.0f,     "dB"};
        case kHighFreq: return {kHighFreq, "High Freq", "High",   3000.0f, 14000.0f, 7500.0f,  "Hz"};
        case kLpfFreq:  return {kLpfFreq,  "LPF",       "Cut",    2000.0f, 20000.0f, 20000.0f, "Hz"};
        default:        return {};
    }
}

void ParametricEq8Node::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kHpfFreq:  hpfFreq_.store(clampFinite(value, 20.0f, 500.0f, 20.0f), std::memory_order_relaxed); break;
        case kLowGain:  lowGain_.store(clampFinite(value, -15.0f, 15.0f, 0.0f), std::memory_order_relaxed); break;
        case kLowFreq:  lowFreq_.store(clampFinite(value, 40.0f, 350.0f, 110.0f), std::memory_order_relaxed); break;
        case kLmGain:   lmGain_.store(clampFinite(value, -15.0f, 15.0f, 0.0f), std::memory_order_relaxed); break;
        case kLmFreq:   lmFreq_.store(clampFinite(value, 180.0f, 1800.0f, 480.0f), std::memory_order_relaxed); break;
        case kLmQ:      lmQ_.store(clampFinite(value, 0.35f, 6.0f, 1.2f), std::memory_order_relaxed); break;
        case kHmGain:   hmGain_.store(clampFinite(value, -15.0f, 15.0f, 0.0f), std::memory_order_relaxed); break;
        case kHmFreq:   hmFreq_.store(clampFinite(value, 900.0f, 7500.0f, 2400.0f), std::memory_order_relaxed); break;
        case kHmQ:      hmQ_.store(clampFinite(value, 0.35f, 6.0f, 1.2f), std::memory_order_relaxed); break;
        case kHighGain: highGain_.store(clampFinite(value, -15.0f, 15.0f, 0.0f), std::memory_order_relaxed); break;
        case kHighFreq: highFreq_.store(clampFinite(value, 3000.0f, 14000.0f, 7500.0f), std::memory_order_relaxed); break;
        case kLpfFreq:  lpfFreq_.store(clampFinite(value, 2000.0f, 20000.0f, 20000.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float ParametricEq8Node::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kHpfFreq:  return hpfFreq_.load(std::memory_order_relaxed);
        case kLowGain:  return lowGain_.load(std::memory_order_relaxed);
        case kLowFreq:  return lowFreq_.load(std::memory_order_relaxed);
        case kLmGain:   return lmGain_.load(std::memory_order_relaxed);
        case kLmFreq:   return lmFreq_.load(std::memory_order_relaxed);
        case kLmQ:      return lmQ_.load(std::memory_order_relaxed);
        case kHmGain:   return hmGain_.load(std::memory_order_relaxed);
        case kHmFreq:   return hmFreq_.load(std::memory_order_relaxed);
        case kHmQ:      return hmQ_.load(std::memory_order_relaxed);
        case kHighGain: return highGain_.load(std::memory_order_relaxed);
        case kHighFreq: return highFreq_.load(std::memory_order_relaxed);
        case kLpfFreq:  return lpfFreq_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// AutoFilterNode (TPT/ZDF SVF LP/HP/BP/Notch + Comb delay, LFO & Env follower)
// ============================================================================
void AutoFilterNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    // Covers Comb down to <40Hz safely with interpolation headroom
    const size_t combSamples = static_cast<size_t>(sampleRate_ / 30.0) + 32;
    combBufL_.assign(combSamples, 0.0f);
    combBufR_.assign(combSamples, 0.0f);
    reset();
}

void AutoFilterNode::reset() noexcept {
    ic1L_ = ic2L_ = 0.0f;
    ic1R_ = ic2R_ = 0.0f;
    env_ = 0.0f;
    lfoPhase_ = 0.0;
    std::fill(combBufL_.begin(), combBufL_.end(), 0.0f);
    std::fill(combBufR_.begin(), combBufR_.end(), 0.0f);
    combWritePos_ = 0;
}

void AutoFilterNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float srF = static_cast<float>(sr);
    const float maxFreq = srF * 0.43f;

    const int32_t mode = static_cast<int32_t>(std::round(clampFinite(mode_.load(std::memory_order_relaxed), 0.0f, 4.0f, 0.0f)));
    const float cutoffNorm = clampFinite(cutoff_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.62f);
    const float reso = clampFinite(resonance_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.28f);
    const float lfoRateNorm = clampFinite(lfoRate_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.30f);
    const float lfoAmt = clampFinite(lfoAmt_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.25f);
    const float envAmt = clampFinite(envAmt_.load(std::memory_order_relaxed), -1.0f, 1.0f, 0.30f);
    const float drive = clampFinite(drive_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.15f);

    const float baseFreqHz = 40.0f * std::pow(450.0f, cutoffNorm);          // 40Hz .. 18kHz
    const float lfoHz = 0.08f * std::pow(150.0f, lfoRateNorm);              // 0.08Hz .. 12Hz
    const double lfoInc = static_cast<double>(lfoHz) / sr;
    const float k = std::clamp(2.0f - 1.88f * std::min(reso, 0.96f), 0.12f, 2.0f);
    const float preGain = 1.0f + drive * 2.5f;
    const float envAtkCoeff = static_cast<float>(std::exp(-1.0 / (0.003 * sr)));
    const float envRelCoeff = static_cast<float>(std::exp(-1.0 / (0.110 * sr)));

    const bool hasCombBuf = combBufL_.size() >= 32 && combBufR_.size() >= 32;
    const int32_t combSize = static_cast<int32_t>(combBufL_.size());
    const float combFb = std::clamp(0.15f + reso * 0.77f, 0.0f, 0.92f);

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float peak = std::max(std::fabs(inL), std::fabs(inR));
        const float eCoeff = (peak > env_) ? envAtkCoeff : envRelCoeff;
        env_ = eCoeff * env_ + (1.0f - eCoeff) * peak;
        if (!std::isfinite(env_) || env_ > 8.0f) env_ = 0.0f;

        const float lfoL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhase_));
        // 45-degree stereo LFO phase offset (1/8 cycle = 45 deg)
        const float lfoR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * (lfoPhase_ + 0.125)));
        lfoPhase_ += lfoInc;
        if (lfoPhase_ >= 1.0) lfoPhase_ -= 1.0;

        const float envOct = std::min(env_, 2.0f) * envAmt * 4.5f;
        const float freqL = std::clamp(baseFreqHz * std::pow(2.0f, lfoL * lfoAmt * 3.0f + envOct), 40.0f, maxFreq);
        const float freqR = std::clamp(baseFreqHz * std::pow(2.0f, lfoR * lfoAmt * 3.0f + envOct), 40.0f, maxFreq);

        const float drvL = (drive > 0.01f) ? softClipTanh(inL * preGain) : inL;
        const float drvR = (drive > 0.01f) ? softClipTanh(inR * preGain) : inR;

        float outL = drvL;
        float outR = drvR;

        if (mode == 4) {
            if (hasCombBuf) {
                const float dL = std::clamp(srF / freqL, 2.0f, static_cast<float>(combSize - 4));
                const float dR = std::clamp(srF / freqR, 2.0f, static_cast<float>(combSize - 4));
                const float tapL = readCatmullRom(combBufL_, combWritePos_, dL);
                const float tapR = readCatmullRom(combBufR_, combWritePos_, dR);
                const float fbL = softClipTanh(drvL + tapL * combFb);
                const float fbR = softClipTanh(drvR + tapR * combFb);
                combBufL_[static_cast<size_t>(combWritePos_)] = std::isfinite(fbL) ? fbL : 0.0f;
                combBufR_[static_cast<size_t>(combWritePos_)] = std::isfinite(fbR) ? fbR : 0.0f;
                if (++combWritePos_ >= combSize) combWritePos_ = 0;
                outL = 0.65f * drvL + 0.65f * tapL;
                outR = 0.65f * drvR + 0.65f * tapR;
            }
        } else {
            const float gL = std::clamp(std::tan(kPi * freqL / srF), 0.001f, 3.8f);
            const float a1L = 1.0f / (1.0f + gL * (gL + k));
            const float a2L = gL * a1L;
            const float a3L = gL * a2L;

            const float gR = std::clamp(std::tan(kPi * freqR / srF), 0.001f, 3.8f);
            const float a1R = 1.0f / (1.0f + gR * (gR + k));
            const float a2R = gR * a1R;
            const float a3R = gR * a2R;

            const float v3L = drvL - ic2L_;
            const float v1L = a1L * ic1L_ + a2L * v3L;
            const float v2L = ic2L_ + a2L * ic1L_ + a3L * v3L;
            ic1L_ = 2.0f * v1L - ic1L_;
            ic2L_ = 2.0f * v2L - ic2L_;

            const float v3R = drvR - ic2R_;
            const float v1R = a1R * ic1R_ + a2R * v3R;
            const float v2R = ic2R_ + a2R * ic1R_ + a3R * v3R;
            ic1R_ = 2.0f * v1R - ic1R_;
            ic2R_ = 2.0f * v2R - ic2R_;

            if (!std::isfinite(ic1L_) || !std::isfinite(ic2L_) || std::fabs(ic1L_) > 16.0f || std::fabs(ic2L_) > 16.0f) {
                ic1L_ = ic2L_ = 0.0f;
            }
            if (!std::isfinite(ic1R_) || !std::isfinite(ic2R_) || std::fabs(ic1R_) > 16.0f || std::fabs(ic2R_) > 16.0f) {
                ic1R_ = ic2R_ = 0.0f;
            }

            if (mode == 0) { // LP
                outL = v2L;
                outR = v2R;
            } else if (mode == 1) { // HP
                outL = drvL - k * v1L - v2L;
                outR = drvR - k * v1R - v2R;
            } else if (mode == 2) { // BP
                outL = v1L;
                outR = v1R;
            } else { // Notch
                outL = drvL - k * v1L;
                outR = drvR - k * v1R;
            }
        }

        audio.left[i]  = std::isfinite(outL) ? std::clamp(outL, -4.0f, 4.0f) : 0.0f;
        audio.right[i] = std::isfinite(outR) ? std::clamp(outR, -4.0f, 4.0f) : 0.0f;
    }
}

ParameterDescriptor AutoFilterNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kMode:      return {kMode,      "Mode",      "Filter", 0.0f,  4.0f, 0.0f,  ""};
        case kCutoff:    return {kCutoff,    "Cutoff",    "Filter", 0.0f,  1.0f, 0.62f, "Hz"};
        case kResonance: return {kResonance, "Resonance", "Filter", 0.0f,  1.0f, 0.28f, "%"};
        case kLfoRate:   return {kLfoRate,   "LFO Rate",  "Mod",    0.0f,  1.0f, 0.30f, "Hz"};
        case kLfoAmt:    return {kLfoAmt,    "LFO Amt",   "Mod",    0.0f,  1.0f, 0.25f, "%"};
        case kEnvAmt:    return {kEnvAmt,    "Env Amt",   "Mod",    -1.0f, 1.0f, 0.30f, "%"};
        case kDrive:     return {kDrive,     "Drive",     "Tone",   0.0f,  1.0f, 0.15f, "%"};
        default:         return {};
    }
}

void AutoFilterNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kMode:      mode_.store(clampFinite(value, 0.0f, 4.0f, 0.0f), std::memory_order_relaxed); break;
        case kCutoff:    cutoff_.store(clampFinite(value, 0.0f, 1.0f, 0.62f), std::memory_order_relaxed); break;
        case kResonance: resonance_.store(clampFinite(value, 0.0f, 1.0f, 0.28f), std::memory_order_relaxed); break;
        case kLfoRate:   lfoRate_.store(clampFinite(value, 0.0f, 1.0f, 0.30f), std::memory_order_relaxed); break;
        case kLfoAmt:    lfoAmt_.store(clampFinite(value, 0.0f, 1.0f, 0.25f), std::memory_order_relaxed); break;
        case kEnvAmt:    envAmt_.store(clampFinite(value, -1.0f, 1.0f, 0.30f), std::memory_order_relaxed); break;
        case kDrive:     drive_.store(clampFinite(value, 0.0f, 1.0f, 0.15f), std::memory_order_relaxed); break;
        default: break;
    }
}

float AutoFilterNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kMode:      return mode_.load(std::memory_order_relaxed);
        case kCutoff:    return cutoff_.load(std::memory_order_relaxed);
        case kResonance: return resonance_.load(std::memory_order_relaxed);
        case kLfoRate:   return lfoRate_.load(std::memory_order_relaxed);
        case kLfoAmt:    return lfoAmt_.load(std::memory_order_relaxed);
        case kEnvAmt:    return envAmt_.load(std::memory_order_relaxed);
        case kDrive:     return drive_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// GateExpanderNode (Hysteresis Noise Gate / Expander with Hold timer)
// ============================================================================
void GateExpanderNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void GateExpanderNode::reset() noexcept {
    detEnv_ = 0.0f;
    gain_ = 1.0f;
    gateOpen_ = false;
    holdCounter_ = 0;
    reductionDb_.store(0.0f, std::memory_order_relaxed);
}

void GateExpanderNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float openThreshDb = clampFinite(threshold_.load(std::memory_order_relaxed), -60.0f, 0.0f, -36.0f);
    const float closeThreshDb = openThreshDb - 2.5f; // 2.5dB hysteresis
    const float floorDb = clampFinite(floor_.load(std::memory_order_relaxed), -60.0f, 0.0f, -48.0f);
    const float atkNorm = clampFinite(attack_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.08f);
    const float holdNorm = clampFinite(hold_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.25f);
    const float relNorm = clampFinite(release_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.35f);

    const float floorLin = (floorDb <= -59.5f) ? 0.0f : std::pow(10.0f, floorDb / 20.0f);
    const float atkSec = 0.0002f + atkNorm * 0.0498f; // 0.2ms .. 50ms
    const float holdSec = 0.005f + holdNorm * 0.395f; // 5ms .. 400ms
    const float relSec = 0.015f + relNorm * 0.785f;   // 15ms .. 800ms

    const int32_t holdSamples = std::max<int32_t>(1, static_cast<int32_t>(std::round(holdSec * sr)));
    const float atkCoeff = static_cast<float>(std::exp(-1.0 / (atkSec * sr)));
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (relSec * sr)));
    const float detRelCoeff = static_cast<float>(std::exp(-1.0 / (0.015 * sr)));

    float maxReduction = 0.0f;
    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        const float peak = std::max(std::fabs(inL), std::fabs(inR));
        if (peak > detEnv_) {
            detEnv_ = peak;
        } else {
            detEnv_ = detRelCoeff * detEnv_ + (1.0f - detRelCoeff) * peak;
        }
        if (!std::isfinite(detEnv_)) detEnv_ = 0.0f;

        const float detDb = 20.0f * std::log10(std::max(detEnv_, 1e-6f));
        if (!gateOpen_) {
            if (detDb >= openThreshDb) {
                gateOpen_ = true;
                holdCounter_ = holdSamples;
            }
        } else {
            if (detDb >= closeThreshDb) {
                holdCounter_ = holdSamples;
            } else if (holdCounter_ > 0) {
                --holdCounter_;
            } else {
                gateOpen_ = false;
            }
        }

        const float targetGain = gateOpen_ ? 1.0f : floorLin;
        const float coeff = (targetGain > gain_) ? atkCoeff : relCoeff;
        gain_ = coeff * gain_ + (1.0f - coeff) * targetGain;
        if (!std::isfinite(gain_)) gain_ = targetGain;
        gain_ = std::clamp(gain_, 0.0f, 1.0f);

        const float grDb = (gain_ < 0.9999f) ? std::min(60.0f, -20.0f * std::log10(std::max(gain_, 1e-3f))) : 0.0f;
        maxReduction = std::max(maxReduction, grDb);

        audio.left[i]  = std::clamp(inL * gain_, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * gain_, -4.0f, 4.0f);
    }
    reductionDb_.store(maxReduction, std::memory_order_relaxed);
}

ParameterDescriptor GateExpanderNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kThreshold: return {kThreshold, "Threshold", "Gate", -60.0f, 0.0f, -36.0f, "dB"};
        case kFloor:     return {kFloor,     "Floor",     "Gate", -60.0f, 0.0f, -48.0f, "dB"};
        case kAttack:    return {kAttack,    "Attack",    "Env",  0.0f,   1.0f, 0.08f,  "ms"};
        case kHold:      return {kHold,      "Hold",      "Env",  0.0f,   1.0f, 0.25f,  "ms"};
        case kRelease:   return {kRelease,   "Release",   "Env",  0.0f,   1.0f, 0.35f,  "ms"};
        default:         return {};
    }
}

void GateExpanderNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kThreshold: threshold_.store(clampFinite(value, -60.0f, 0.0f, -36.0f), std::memory_order_relaxed); break;
        case kFloor:     floor_.store(clampFinite(value, -60.0f, 0.0f, -48.0f), std::memory_order_relaxed); break;
        case kAttack:    attack_.store(clampFinite(value, 0.0f, 1.0f, 0.08f), std::memory_order_relaxed); break;
        case kHold:      hold_.store(clampFinite(value, 0.0f, 1.0f, 0.25f), std::memory_order_relaxed); break;
        case kRelease:   release_.store(clampFinite(value, 0.0f, 1.0f, 0.35f), std::memory_order_relaxed); break;
        default: break;
    }
}

float GateExpanderNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kThreshold: return threshold_.load(std::memory_order_relaxed);
        case kFloor:     return floor_.load(std::memory_order_relaxed);
        case kAttack:    return attack_.load(std::memory_order_relaxed);
        case kHold:      return hold_.load(std::memory_order_relaxed);
        case kRelease:   return release_.load(std::memory_order_relaxed);
        default:         return 0.0f;
    }
}

// ============================================================================
// BrickwallLimiterNode (2.5ms lookahead mastering limiter + soft clipper)
// ============================================================================
void BrickwallLimiterNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const int32_t lookahead = std::clamp(static_cast<int32_t>(std::round(sampleRate_ * 0.0025)), 8, 1024);
    bufL_.assign(static_cast<size_t>(lookahead), 0.0f);
    bufR_.assign(static_cast<size_t>(lookahead), 0.0f);
    lookaheadSamples_.store(lookahead, std::memory_order_relaxed);
    reset();
}

void BrickwallLimiterNode::reset() noexcept {
    std::fill(bufL_.begin(), bufL_.end(), 0.0f);
    std::fill(bufR_.begin(), bufR_.end(), 0.0f);
    writePos_ = 0;
    envGain_ = 1.0f;
    holdCounter_ = 0;
    reductionDb_.store(0.0f, std::memory_order_relaxed);
}

void BrickwallLimiterNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float gainDb = clampFinite(gain_.load(std::memory_order_relaxed), 0.0f, 18.0f, 3.0f);
    const float ceilingDb = clampFinite(ceiling_.load(std::memory_order_relaxed), -12.0f, 0.0f, -0.3f);
    const float relNorm = clampFinite(release_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.30f);
    const float clipAmt = clampFinite(clip_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.18f);

    const float inGainLin = std::pow(10.0f, gainDb / 20.0f);
    const float ceilingLin = std::pow(10.0f, ceilingDb / 20.0f);
    const float invCeiling = 1.0f / std::max(ceilingLin, 1e-4f);
    const float relSec = 0.015f + relNorm * 0.385f; // 15ms .. 400ms
    const float relCoeff = static_cast<float>(std::exp(-1.0 / (relSec * sr)));

    const int32_t lookahead = static_cast<int32_t>(bufL_.size());
    const bool hasLookahead = (lookahead > 0 && bufR_.size() == bufL_.size());
    const float atkCoeff = hasLookahead
        ? static_cast<float>(std::exp(-1.0 / (std::max(0.00025, static_cast<double>(lookahead) / (sr * 3.5)) * sr)))
        : 0.0f;

    float maxReduction = 0.0f;
    for (int32_t i = 0; i < audio.numFrames; ++i) {
        float xL = (std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f) * inGainLin;
        float xR = (std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f) * inGainLin;

        if (clipAmt > 0.001f) {
            const float satL = ceilingLin * softClipTanh(xL * invCeiling);
            const float satR = ceilingLin * softClipTanh(xR * invCeiling);
            xL += (satL - xL) * clipAmt;
            xR += (satR - xR) * clipAmt;
        }

        const float peak = std::max(std::fabs(xL), std::fabs(xR));
        const float targetGain = (peak > ceilingLin) ? (ceilingLin / peak) : 1.0f;

        if (targetGain < envGain_) {
            envGain_ = hasLookahead ? (atkCoeff * envGain_ + (1.0f - atkCoeff) * targetGain) : targetGain;
            // Guarantee gain reaches target within lookahead window for brickwall transient safety
            if (envGain_ > targetGain && holdCounter_ <= 0) {
                envGain_ = targetGain;
            }
            holdCounter_ = hasLookahead ? lookahead : 0;
        } else if (holdCounter_ > 0) {
            --holdCounter_;
        } else {
            envGain_ = relCoeff * envGain_ + (1.0f - relCoeff) * targetGain;
        }
        if (!std::isfinite(envGain_)) envGain_ = 1.0f;
        envGain_ = std::clamp(envGain_, 0.0f, 1.0f);

        float delL = xL;
        float delR = xR;
        if (hasLookahead) {
            delL = bufL_[static_cast<size_t>(writePos_)];
            delR = bufR_[static_cast<size_t>(writePos_)];
            bufL_[static_cast<size_t>(writePos_)] = xL;
            bufR_[static_cast<size_t>(writePos_)] = xR;
            if (++writePos_ >= lookahead) writePos_ = 0;
        }

        const float outL = delL * envGain_;
        const float outR = delR * envGain_;

        const float grDb = (envGain_ < 0.9999f) ? std::min(60.0f, -20.0f * std::log10(std::max(envGain_, 1e-4f))) : 0.0f;
        maxReduction = std::max(maxReduction, grDb);

        audio.left[i]  = std::isfinite(outL) ? std::clamp(outL, -ceilingLin, ceilingLin) : 0.0f;
        audio.right[i] = std::isfinite(outR) ? std::clamp(outR, -ceilingLin, ceilingLin) : 0.0f;
    }
    reductionDb_.store(maxReduction, std::memory_order_relaxed);
}

ParameterDescriptor BrickwallLimiterNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kGain:    return {kGain,    "Gain",      "Drive",  0.0f,   18.0f, 3.0f,  "dB"};
        case kCeiling: return {kCeiling, "Ceiling",   "Output", -12.0f, 0.0f,  -0.3f, "dB"};
        case kRelease: return {kRelease, "Release",   "Env",    0.0f,   1.0f,  0.30f, "ms"};
        case kClip:    return {kClip,    "Soft Clip", "Drive",  0.0f,   1.0f,  0.18f, "%"};
        default:       return {};
    }
}

void BrickwallLimiterNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kGain:    gain_.store(clampFinite(value, 0.0f, 18.0f, 3.0f), std::memory_order_relaxed); break;
        case kCeiling: ceiling_.store(clampFinite(value, -12.0f, 0.0f, -0.3f), std::memory_order_relaxed); break;
        case kRelease: release_.store(clampFinite(value, 0.0f, 1.0f, 0.30f), std::memory_order_relaxed); break;
        case kClip:    clip_.store(clampFinite(value, 0.0f, 1.0f, 0.18f), std::memory_order_relaxed); break;
        default: break;
    }
}

float BrickwallLimiterNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kGain:    return gain_.load(std::memory_order_relaxed);
        case kCeiling: return ceiling_.load(std::memory_order_relaxed);
        case kRelease: return release_.load(std::memory_order_relaxed);
        case kClip:    return clip_.load(std::memory_order_relaxed);
        default:       return 0.0f;
    }
}

// ============================================================================
// VinylTapeNode (Tape saturation + Wow/Flutter + Xorshift32 vinyl crackle)
// ============================================================================
void VinylTapeNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const size_t maxSamples = std::max<size_t>(256, static_cast<size_t>(sampleRate_ * 0.040) + 16);
    bufL_.assign(maxSamples, 0.0f);
    bufR_.assign(maxSamples, 0.0f);
    reset();
}

void VinylTapeNode::reset() noexcept {
    std::fill(bufL_.begin(), bufL_.end(), 0.0f);
    std::fill(bufR_.begin(), bufR_.end(), 0.0f);
    writePos_ = 0;
    wowPhase_ = 0.0;
    flutterPhase_ = 0.0;
    warmLpL_ = warmLpR_ = 0.0f;
    ageLpL_ = ageLpR_ = 0.0f;
    ageHpL_ = ageHpR_ = 0.0f;
    hissLpL_ = hissLpR_ = 0.0f;
    crackleEnvL_ = crackleEnvR_ = 0.0f;
    crackleSignL_ = crackleSignR_ = 1.0f;
    rngState_ = 0x9E3779B9u;
}

void VinylTapeNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float warmth = clampFinite(warmth_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.45f);
    const float wowFlut = clampFinite(wowFlutter_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.30f);
    const float crackle = clampFinite(crackle_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.22f);
    const float age = clampFinite(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.35f);
    const float mix = clampFinite(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.85f);
    const float dry = 1.0f - mix;

    const bool hasDelayBuf = bufL_.size() >= 64 && bufR_.size() == bufL_.size();
    const int32_t bufSize = static_cast<int32_t>(bufL_.size());
    const double wowInc = 0.55 / sr;
    const double flutterInc = 5.8 / sr;
    const float baseMs = 8.0f;
    const float wowDepthMs = wowFlut * 4.5f;
    const float flutterDepthMs = wowFlut * 0.75f;

    // Tape warmth saturation & gentle HF roll-off
    const float preGain = 1.0f + warmth * 2.8f;
    const float bias = 0.07f * warmth;
    const float biasOffset = softClipTanh(bias);
    const float normScale = 1.0f / std::max(0.5f, softClipTanh(preGain));
    const float warmHz = 18000.0f * std::pow(4500.0f / 18000.0f, warmth);
    const float warmAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * warmHz / sr)), 0.05f, 0.99f);

    // Vintage Age band narrowing (0 = full bandwidth, 1 = old vinyl / radio)
    const float ageLpHz = 19500.0f * std::pow(2600.0f / 19500.0f, age);
    const float ageLpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * ageLpHz / sr)), 0.02f, 0.999f);
    const float ageHpHz = 20.0f + age * 360.0f;
    const float ageHpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * ageHpHz / sr)), 0.0005f, 0.25f);

    // Vinyl crackle / dust noise coefficients
    const float hissAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * 3200.0 / sr)), 0.02f, 0.95f);
    const float crackleDecay = static_cast<float>(std::exp(-1.0 / (0.00045 * sr)));
    const uint32_t popThresh = static_cast<uint32_t>(1600000.0f + crackle * 7500000.0f);

    auto nextRand = [&]() noexcept -> uint32_t {
        uint32_t x = rngState_;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        rngState_ = x;
        return x;
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        float wL = inL;
        float wR = inR;

        // Wow & Flutter pitch drift via cubic-interpolated stereo delay line
        if (hasDelayBuf) {
            bufL_[static_cast<size_t>(writePos_)] = inL;
            bufR_[static_cast<size_t>(writePos_)] = inR;

            if (wowFlut > 0.002f) {
                const float wowL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * wowPhase_));
                const float wowR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * (wowPhase_ + 0.08)));
                const float flutL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * flutterPhase_));
                const float flutR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * (flutterPhase_ + 0.17)));
                const float dL = static_cast<float>((baseMs + wowDepthMs * wowL + flutterDepthMs * flutL) * 0.001 * sr);
                const float dR = static_cast<float>((baseMs + wowDepthMs * wowR + flutterDepthMs * flutR) * 0.001 * sr);
                wL = readCatmullRom(bufL_, writePos_, dL);
                wR = readCatmullRom(bufR_, writePos_, dR);
            }

            wowPhase_ += wowInc;
            if (wowPhase_ >= 1.0) wowPhase_ -= 1.0;
            flutterPhase_ += flutterInc;
            if (flutterPhase_ >= 1.0) flutterPhase_ -= 1.0;

            if (++writePos_ >= bufSize) writePos_ = 0;
        }

        // Tape warmth (even + odd soft saturation + gentle HF damping)
        if (warmth > 0.002f) {
            const float satL = (softClipTanh(wL * preGain + bias) - biasOffset) * normScale;
            const float satR = (softClipTanh(wR * preGain + bias) - biasOffset) * normScale;
            warmLpL_ += (satL - warmLpL_) * warmAlpha;
            warmLpR_ += (satR - warmLpR_) * warmAlpha;
            wL = warmLpL_;
            wR = warmLpR_;
        }

        // Age band-limiting filter
        if (age > 0.002f) {
            ageHpL_ += (wL - ageHpL_) * ageHpAlpha;
            ageHpR_ += (wR - ageHpR_) * ageHpAlpha;
            const float hpL = wL - ageHpL_;
            const float hpR = wR - ageHpR_;
            ageLpL_ += (hpL - ageLpL_) * ageLpAlpha;
            ageLpR_ += (hpR - ageLpR_) * ageLpAlpha;
            wL = ageLpL_;
            wR = ageLpR_;
        }

        // Deterministic stereo vinyl crackle + velvety dust floor
        if (crackle > 0.001f) {
            const uint32_t rL = nextRand();
            const uint32_t rR = nextRand();
            const float whiteL = (static_cast<float>(static_cast<int32_t>(rL)) / 2147483648.0f);
            const float whiteR = (static_cast<float>(static_cast<int32_t>(rR)) / 2147483648.0f);
            hissLpL_ += (whiteL - hissLpL_) * hissAlpha;
            hissLpR_ += (whiteR - hissLpR_) * hissAlpha;

            if (rL < popThresh) {
                crackleEnvL_ = std::max(crackleEnvL_, 0.35f + 0.65f * (static_cast<float>(rL) / static_cast<float>(popThresh)));
                crackleSignL_ = (rL & 1u) ? 1.0f : -1.0f;
            }
            if (rR < popThresh) {
                crackleEnvR_ = std::max(crackleEnvR_, 0.35f + 0.65f * (static_cast<float>(rR) / static_cast<float>(popThresh)));
                crackleSignR_ = (rR & 1u) ? 1.0f : -1.0f;
            }
            const float popL = crackleEnvL_ * crackleSignL_;
            const float popR = crackleEnvR_ * crackleSignR_;
            crackleEnvL_ *= crackleDecay;
            crackleEnvR_ *= crackleDecay;

            wL += hissLpL_ * (crackle * 0.012f) + popL * (crackle * 0.16f);
            wR += hissLpR_ * (crackle * 0.012f) + popR * (crackle * 0.16f);
        }

        if (!std::isfinite(warmLpL_)) warmLpL_ = 0.0f;
        if (!std::isfinite(warmLpR_)) warmLpR_ = 0.0f;
        if (!std::isfinite(ageLpL_))  ageLpL_ = 0.0f;
        if (!std::isfinite(ageLpR_))  ageLpR_ = 0.0f;
        if (!std::isfinite(ageHpL_))  ageHpL_ = 0.0f;
        if (!std::isfinite(ageHpR_))  ageHpR_ = 0.0f;

        const float outL = inL * dry + wL * mix;
        const float outR = inR * dry + wR * mix;
        audio.left[i]  = std::isfinite(outL) ? std::clamp(outL, -4.0f, 4.0f) : 0.0f;
        audio.right[i] = std::isfinite(outR) ? std::clamp(outR, -4.0f, 4.0f) : 0.0f;
    }
}

ParameterDescriptor VinylTapeNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kWarmth:     return {kWarmth,     "Warmth",   "Tape",   0.0f, 1.0f, 0.45f, "%"};
        case kWowFlutter: return {kWowFlutter, "Wow/Flut", "Tape",   0.0f, 1.0f, 0.30f, "%"};
        case kCrackle:    return {kCrackle,    "Crackle",  "Vinyl",  0.0f, 1.0f, 0.22f, "%"};
        case kTone:       return {kTone,       "Age",      "Tone",   0.0f, 1.0f, 0.35f, "%"};
        case kMix:        return {kMix,        "Mix",      "Output", 0.0f, 1.0f, 0.85f, "%"};
        default:          return {};
    }
}

void VinylTapeNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = clampFinite(value, 0.0f, 1.0f, 0.0f);
    switch (paramId) {
        case kWarmth:     warmth_.store(v, std::memory_order_relaxed); break;
        case kWowFlutter: wowFlutter_.store(v, std::memory_order_relaxed); break;
        case kCrackle:    crackle_.store(v, std::memory_order_relaxed); break;
        case kTone:       tone_.store(v, std::memory_order_relaxed); break;
        case kMix:        mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float VinylTapeNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kWarmth:     return warmth_.load(std::memory_order_relaxed);
        case kWowFlutter: return wowFlutter_.load(std::memory_order_relaxed);
        case kCrackle:    return crackle_.load(std::memory_order_relaxed);
        case kTone:       return tone_.load(std::memory_order_relaxed);
        case kMix:        return mix_.load(std::memory_order_relaxed);
        default:          return 0.0f;
    }
}

// ============================================================================
// MultibandOttNode (LR4 24dB/oct 3-band OTT Upward/Downward Compressor)
// ============================================================================
void MultibandOttNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void MultibandOttNode::reset() noexcept {
    lp250_1_.reset();
    lp250_2_.reset();
    hp250_1_.reset();
    hp250_2_.reset();
    ap2800Low_.reset();
    lp2800_1_.reset();
    lp2800_2_.reset();
    hp2800_1_.reset();
    hp2800_2_.reset();
    envLow_ = 0.0f;
    envMid_ = 0.0f;
    envHigh_ = 0.0f;
}

void MultibandOttNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right) return;

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float depth = clampFinite(depth_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.55f);
    const float timeNorm = clampFinite(time_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.45f);
    const float lowDb = clampFinite(lowGain_.load(std::memory_order_relaxed), -12.0f, 12.0f, 1.5f);
    const float midDb = clampFinite(midGain_.load(std::memory_order_relaxed), -12.0f, 12.0f, 0.0f);
    const float highDb = clampFinite(highGain_.load(std::memory_order_relaxed), -12.0f, 12.0f, 2.0f);
    const float outLin = std::pow(10.0f, clampFinite(outGain_.load(std::memory_order_relaxed), -12.0f, 12.0f, 0.0f) / 20.0f);
    const float dry = 1.0f - depth;

    // Phase-coherent LR4 crossover: split at 250Hz, phase-align Low with AP2(2800Hz), split rest at 2800Hz
    constexpr double kButterQ = 0.7071067811865476;
    const BiquadCoeffs cLp250  = makeEqLowPass(sr, 250.0, kButterQ);
    const BiquadCoeffs cHp250  = makeEqHighPass(sr, 250.0, kButterQ);
    const BiquadCoeffs cAp2800 = makeEqAllPass(sr, 2800.0, kButterQ);
    const BiquadCoeffs cLp2800 = makeEqLowPass(sr, 2800.0, kButterQ);
    const BiquadCoeffs cHp2800 = makeEqHighPass(sr, 2800.0, kButterQ);

    const double timeMult = 0.25 + static_cast<double>(timeNorm) * 2.25; // 0.25x .. 2.5x
    const float atkLow  = static_cast<float>(std::exp(-1.0 / (0.015 * timeMult * sr)));
    const float relLow  = static_cast<float>(std::exp(-1.0 / (0.130 * timeMult * sr)));
    const float atkMid  = static_cast<float>(std::exp(-1.0 / (0.010 * timeMult * sr)));
    const float relMid  = static_cast<float>(std::exp(-1.0 / (0.090 * timeMult * sr)));
    const float atkHigh = static_cast<float>(std::exp(-1.0 / (0.006 * timeMult * sr)));
    const float relHigh = static_cast<float>(std::exp(-1.0 / (0.070 * timeMult * sr)));

    auto computeOttGain = [](float& env, float bL, float bR,
                             float atkC, float relC,
                             float downThreshDb, float downRatio,
                             float upThreshDb, float upRatio,
                             float bandGainDb) noexcept -> float {
        const float peak = std::max(std::fabs(bL), std::fabs(bR));
        const float c = (peak > env) ? atkC : relC;
        env = c * env + (1.0f - c) * peak;
        if (!std::isfinite(env)) env = 0.0f;

        if (env < 1e-5f) return 0.0f; // Keep true silence silent (-100dB)
        const float envDb = 20.0f * std::log10(env);

        float gainDb = bandGainDb;
        if (envDb > downThreshDb) {
            const float overDb = envDb - downThreshDb;
            gainDb -= overDb * (1.0f - 1.0f / downRatio);
        } else if (envDb < upThreshDb) {
            // Smooth fade-in above noise floor (-78..-66dB) + strict +18dB upward boost cap
            const float floorFade = std::clamp((envDb + 78.0f) / 12.0f, 0.0f, 1.0f);
            const float belowDb = upThreshDb - envDb;
            gainDb += std::min(18.0f, belowDb * (1.0f - 1.0f / upRatio)) * floorFade;
        }
        return std::pow(10.0f, std::clamp(gainDb, -36.0f, 24.0f) / 20.0f);
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        float lowL = runBiquad(inL, lp250_1_.z1L, lp250_1_.z2L, cLp250);
        lowL       = runBiquad(lowL, lp250_2_.z1L, lp250_2_.z2L, cLp250);
        lowL       = runBiquad(lowL, ap2800Low_.z1L, ap2800Low_.z2L, cAp2800);

        float lowR = runBiquad(inR, lp250_1_.z1R, lp250_1_.z2R, cLp250);
        lowR       = runBiquad(lowR, lp250_2_.z1R, lp250_2_.z2R, cLp250);
        lowR       = runBiquad(lowR, ap2800Low_.z1R, ap2800Low_.z2R, cAp2800);

        float restL = runBiquad(inL, hp250_1_.z1L, hp250_1_.z2L, cHp250);
        restL       = runBiquad(restL, hp250_2_.z1L, hp250_2_.z2L, cHp250);
        float restR = runBiquad(inR, hp250_1_.z1R, hp250_1_.z2R, cHp250);
        restR       = runBiquad(restR, hp250_2_.z1R, hp250_2_.z2R, cHp250);

        float midL = runBiquad(restL, lp2800_1_.z1L, lp2800_1_.z2L, cLp2800);
        midL       = runBiquad(midL, lp2800_2_.z1L, lp2800_2_.z2L, cLp2800);
        float midR = runBiquad(restR, lp2800_1_.z1R, lp2800_1_.z2R, cLp2800);
        midR       = runBiquad(midR, lp2800_2_.z1R, lp2800_2_.z2R, cLp2800);

        float highL = runBiquad(restL, hp2800_1_.z1L, hp2800_1_.z2L, cHp2800);
        highL       = runBiquad(highL, hp2800_2_.z1L, hp2800_2_.z2L, cHp2800);
        float highR = runBiquad(restR, hp2800_1_.z1R, hp2800_1_.z2R, cHp2800);
        highR       = runBiquad(highR, hp2800_2_.z1R, hp2800_2_.z2R, cHp2800);

        const float gLow  = computeOttGain(envLow_,  lowL,  lowR,  atkLow,  relLow,  -20.0f, 4.5f, -34.0f, 4.0f, lowDb);
        const float gMid  = computeOttGain(envMid_,  midL,  midR,  atkMid,  relMid,  -20.0f, 4.5f, -32.0f, 4.0f, midDb);
        const float gHigh = computeOttGain(envHigh_, highL, highR, atkHigh, relHigh, -22.0f, 4.5f, -32.0f, 4.0f, highDb);

        const float wetL = lowL * gLow + midL * gMid + highL * gHigh;
        const float wetR = lowR * gLow + midR * gMid + highR * gHigh;

        const float outL = (inL * dry + wetL * depth) * outLin;
        const float outR = (inR * dry + wetR * depth) * outLin;
        audio.left[i]  = std::isfinite(outL) ? std::clamp(outL, -4.0f, 4.0f) : 0.0f;
        audio.right[i] = std::isfinite(outR) ? std::clamp(outR, -4.0f, 4.0f) : 0.0f;
    }
}

ParameterDescriptor MultibandOttNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kDepth:    return {kDepth,    "Depth",    "OTT",    0.0f,   1.0f,  0.55f, "%"};
        case kTime:     return {kTime,     "Time",     "OTT",    0.0f,   1.0f,  0.45f, "%"};
        case kLowGain:  return {kLowGain,  "Low",      "Bands",  -12.0f, 12.0f, 1.5f,  "dB"};
        case kMidGain:  return {kMidGain,  "Mid",      "Bands",  -12.0f, 12.0f, 0.0f,  "dB"};
        case kHighGain: return {kHighGain, "High",     "Bands",  -12.0f, 12.0f, 2.0f,  "dB"};
        case kOutGain:  return {kOutGain,  "Out Gain", "Output", -12.0f, 12.0f, 0.0f,  "dB"};
        default:        return {};
    }
}

void MultibandOttNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case kDepth:    depth_.store(clampFinite(value, 0.0f, 1.0f, 0.55f), std::memory_order_relaxed); break;
        case kTime:     time_.store(clampFinite(value, 0.0f, 1.0f, 0.45f), std::memory_order_relaxed); break;
        case kLowGain:  lowGain_.store(clampFinite(value, -12.0f, 12.0f, 1.5f), std::memory_order_relaxed); break;
        case kMidGain:  midGain_.store(clampFinite(value, -12.0f, 12.0f, 0.0f), std::memory_order_relaxed); break;
        case kHighGain: highGain_.store(clampFinite(value, -12.0f, 12.0f, 2.0f), std::memory_order_relaxed); break;
        case kOutGain:  outGain_.store(clampFinite(value, -12.0f, 12.0f, 0.0f), std::memory_order_relaxed); break;
        default: break;
    }
}

float MultibandOttNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kDepth:    return depth_.load(std::memory_order_relaxed);
        case kTime:     return time_.load(std::memory_order_relaxed);
        case kLowGain:  return lowGain_.load(std::memory_order_relaxed);
        case kMidGain:  return midGain_.load(std::memory_order_relaxed);
        case kHighGain: return highGain_.load(std::memory_order_relaxed);
        case kOutGain:  return outGain_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// PlateReverbNode (Ordinal 18 — Dattorro Figure-8 Modulated Studio Plate)
// ============================================================================
PlateReverbNode::PlateReverbNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.35f, std::memory_order_relaxed);
}

void PlateReverbNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const double scale = sampleRate_ / 29761.0; // Dattorro canonical reference rate

    auto allocDelay = [&](DelayLine& d, int32_t refLen, int32_t extra = 0) {
        const int32_t len = std::max<int32_t>(32, static_cast<int32_t>(std::ceil(refLen * scale)) + extra);
        d.buf.assign(static_cast<size_t>(len), 0.0f);
        d.idx = 0;
    };

    // Pre-allocate 130ms stereo pre-delay (covers 0..120ms smoothly)
    const size_t preSamples = static_cast<size_t>(std::max<int32_t>(64, static_cast<int32_t>(std::ceil(sampleRate_ * 0.130))));
    preBufL_.assign(preSamples, 0.0f);
    preBufR_.assign(preSamples, 0.0f);
    preWritePos_ = 0;

    // 4-stage prime input diffuser allpasses (Dattorro)
    constexpr int32_t kInApLens[kNumInputAps] = {142, 107, 379, 277};
    for (int32_t i = 0; i < kNumInputAps; ++i) {
        allocDelay(inApL_[i], kInApLens[i]);
        allocDelay(inApR_[i], kInApLens[i] + ((i & 1) ? 11 : 7));
    }

    // Extra headroom for sinusoidal modulation excursion on tank input allpasses
    const int32_t modPad = std::max<int32_t>(32, static_cast<int32_t>(std::ceil(sampleRate_ * 0.0025)) + 8);
    allocDelay(excurApA_, 672, modPad);
    allocDelay(delA1_, 4453);
    allocDelay(ddApA_, 1800);
    allocDelay(delA2_, 3720);

    allocDelay(excurApB_, 908, modPad);
    allocDelay(delB1_, 4217);
    allocDelay(ddApB_, 2656);
    allocDelay(delB2_, 3163);

    // Precompute scaled multi-tap output indices (7 taps per channel)
    auto tapIdx = [&](int32_t refIdx, const DelayLine& d) noexcept -> int32_t {
        const int32_t maxIdx = std::max<int32_t>(0, static_cast<int32_t>(d.buf.size()) - 1);
        return std::clamp(static_cast<int32_t>(std::round(refIdx * scale)), 0, maxIdx);
    };
    tapL_[0] = tapIdx(266,  delB1_);
    tapL_[1] = tapIdx(2974, delB1_);
    tapL_[2] = tapIdx(1913, ddApB_);
    tapL_[3] = tapIdx(1996, delB2_);
    tapL_[4] = tapIdx(1990, delA1_);
    tapL_[5] = tapIdx(187,  ddApA_);
    tapL_[6] = tapIdx(1066, delA2_);

    tapR_[0] = tapIdx(353,  delA1_);
    tapR_[1] = tapIdx(3627, delA1_);
    tapR_[2] = tapIdx(1228, ddApA_);
    tapR_[3] = tapIdx(2673, delA2_);
    tapR_[4] = tapIdx(2111, delB1_);
    tapR_[5] = tapIdx(335,  ddApB_);
    tapR_[6] = tapIdx(121,  delB2_);

    excurBaseA_ = static_cast<float>(std::max<int32_t>(16, static_cast<int32_t>(std::round(672 * scale))));
    excurBaseB_ = static_cast<float>(std::max<int32_t>(16, static_cast<int32_t>(std::round(908 * scale))));
    maxModSamples_ = static_cast<float>(std::max<int32_t>(4, static_cast<int32_t>(std::round(sampleRate_ * 0.0014))));

    reset();
}

void PlateReverbNode::reset() noexcept {
    std::fill(preBufL_.begin(), preBufL_.end(), 0.0f);
    std::fill(preBufR_.begin(), preBufR_.end(), 0.0f);
    preWritePos_ = 0;

    for (int32_t i = 0; i < kNumInputAps; ++i) {
        inApL_[i].reset();
        inApR_[i].reset();
    }
    excurApA_.reset();
    delA1_.reset();
    ddApA_.reset();
    delA2_.reset();

    excurApB_.reset();
    delB1_.reset();
    ddApB_.reset();
    delB2_.reset();

    bwStateL_ = bwStateR_ = 0.0f;
    dampStateA_ = dampStateB_ = 0.0f;
    hpStateA_ = hpStateB_ = 0.0f;
    prevTankA_ = prevTankB_ = 0.0f;
    toneLpL_ = toneLpR_ = 0.0f;
    toneHpL_ = toneHpR_ = 0.0f;
    lfoPhaseA_ = 0.0;
    lfoPhaseB_ = 0.25;
    smoothedPreDelay_ = clampFinite(preDelay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.15f)
                        * static_cast<float>(sampleRate_ * 0.120);
}

void PlateReverbNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right ||
        preBufL_.size() < 32 || delA1_.buf.empty() || delB1_.buf.empty()) {
        return;
    }

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float preNorm  = clampFinite(preDelay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.15f);
    const float decNorm  = clampFinite(decay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.68f);
    const float dampNorm = clampFinite(damping_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.38f);
    const float modNorm  = clampFinite(modDepth_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.32f);
    const float toneNorm = clampFinite(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.62f);
    const float mix      = clampFinite(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.35f);

    const float dry = 1.0f - mix;
    const int32_t preSize = static_cast<int32_t>(preBufL_.size());
    const float targetPre = std::clamp(preNorm * static_cast<float>(sr * 0.120), 0.0f, static_cast<float>(preSize - 4));
    const float preSmooth = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.015 * sr))), 0.0005f, 0.08f);

    // Decay strictly < 1.0 so Figure-8 tank never diverges even at Decay = 1.0
    const float decayGain = std::clamp(0.14f + 0.76f * std::pow(decNorm, 1.15f), 0.14f, 0.90f);
    const float ddGain = std::clamp(decayGain + 0.12f, 0.25f, 0.50f);
    const float modAmp = modNorm * maxModSamples_;

    // Input bandwidth softening LP (4.5kHz .. 16kHz)
    const float bwHz = 4500.0f + 11500.0f * toneNorm;
    const float bwAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * bwHz / sr)), 0.05f, 0.99f);

    // Tank damping LP (14kHz down to 1.3kHz)
    const float dampHz = 14000.0f * std::pow(0.095f, dampNorm);
    const float dampAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * dampHz / sr)), 0.03f, 0.98f);

    // Gentle 80Hz tank HPF to keep low-end crystal clean
    const float hpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * 80.0 / sr)), 0.001f, 0.12f);

    // Output tone shaping (warm EMT-140 <-> bright pop plate)
    const float toneLpHz = 2200.0f * std::pow(8.2f, toneNorm);
    const float toneLpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * toneLpHz / sr)), 0.04f, 0.99f);
    const float toneHpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * 1600.0 / sr)), 0.02f, 0.55f);
    const float airBoost = std::max(0.0f, toneNorm - 0.5f) * 0.65f;

    const double lfoIncA = 0.73 / sr;
    const double lfoIncB = 0.59 / sr;

    constexpr float kInApGains[kNumInputAps] = {0.75f, 0.75f, 0.625f, 0.625f};

    auto readPreLinear = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const int32_t sz = static_cast<int32_t>(buf.size());
        float pos = static_cast<float>(preWritePos_) - delaySamples;
        while (pos < 0.0f) pos += static_cast<float>(sz);
        while (pos >= static_cast<float>(sz)) pos -= static_cast<float>(sz);
        const int32_t i0 = static_cast<int32_t>(pos);
        const int32_t i1 = (i0 + 1 >= sz) ? 0 : (i0 + 1);
        const float frac = pos - static_cast<float>(i0);
        return buf[static_cast<size_t>(i0)] + (buf[static_cast<size_t>(i1)] - buf[static_cast<size_t>(i0)]) * frac;
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        // Stereo pre-delay
        preBufL_[static_cast<size_t>(preWritePos_)] = inL;
        preBufR_[static_cast<size_t>(preWritePos_)] = inR;
        smoothedPreDelay_ += (targetPre - smoothedPreDelay_) * preSmooth;
        const float pdL = readPreLinear(preBufL_, smoothedPreDelay_);
        const float pdR = readPreLinear(preBufR_, smoothedPreDelay_);
        if (++preWritePos_ >= preSize) preWritePos_ = 0;

        // Gentle bandwidth input LP
        bwStateL_ += (pdL - bwStateL_) * bwAlpha;
        bwStateR_ += (pdR - bwStateR_) * bwAlpha;
        if (!std::isfinite(bwStateL_)) bwStateL_ = 0.0f;
        if (!std::isfinite(bwStateR_)) bwStateR_ = 0.0f;

        // 4-stage cascaded Dattorro prime diffusers
        const float midIn = (bwStateL_ + bwStateR_) * 0.5f;
        float diffL = bwStateL_ * 0.35f + midIn * 0.65f;
        float diffR = bwStateR_ * 0.35f + midIn * 0.65f;
        for (int32_t a = 0; a < kNumInputAps; ++a) {
            diffL = inApL_[a].processAllpass(diffL, kInApGains[a]);
            diffR = inApR_[a].processAllpass(diffR, kInApGains[a]);
        }

        // Figure-8 cross-coupled modulated tank
        const float lfoA = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhaseA_));
        const float lfoB = std::cos(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhaseB_));
        lfoPhaseA_ += lfoIncA;
        if (lfoPhaseA_ >= 1.0) lfoPhaseA_ -= 1.0;
        lfoPhaseB_ += lfoIncB;
        if (lfoPhaseB_ >= 1.0) lfoPhaseB_ -= 1.0;

        // Half A
        float sigA = diffL * 0.5f + softClipTanh(prevTankB_ * decayGain);
        sigA = excurApA_.processModAllpass(sigA, excurBaseA_ + lfoA * modAmp, -0.70f);
        sigA = delA1_.processDelay(sigA);
        dampStateA_ += (sigA - dampStateA_) * dampAlpha;
        if (!std::isfinite(dampStateA_)) dampStateA_ = 0.0f;
        hpStateA_ += (dampStateA_ - hpStateA_) * hpAlpha;
        if (!std::isfinite(hpStateA_)) hpStateA_ = 0.0f;
        sigA = softClipTanh((dampStateA_ - hpStateA_) * decayGain);
        sigA = ddApA_.processAllpass(sigA, ddGain);
        const float outA2 = delA2_.processDelay(sigA);

        // Half B
        float sigB = diffR * 0.5f + softClipTanh(prevTankA_ * decayGain);
        sigB = excurApB_.processModAllpass(sigB, excurBaseB_ + lfoB * modAmp, -0.70f);
        sigB = delB1_.processDelay(sigB);
        dampStateB_ += (sigB - dampStateB_) * dampAlpha;
        if (!std::isfinite(dampStateB_)) dampStateB_ = 0.0f;
        hpStateB_ += (dampStateB_ - hpStateB_) * hpAlpha;
        if (!std::isfinite(hpStateB_)) hpStateB_ = 0.0f;
        sigB = softClipTanh((dampStateB_ - hpStateB_) * decayGain);
        sigB = ddApB_.processAllpass(sigB, ddGain);
        const float outB2 = delB2_.processDelay(sigB);

        prevTankA_ = std::isfinite(outA2) ? softClipTanh(outA2) : 0.0f;
        prevTankB_ = std::isfinite(outB2) ? softClipTanh(outB2) : 0.0f;

        // Classic 7-tap decorrelated stereo plate output
        float rawWetL = 0.0f;
        rawWetL += delB1_.readAt(tapL_[0]);
        rawWetL += delB1_.readAt(tapL_[1]);
        rawWetL -= ddApB_.readAt(tapL_[2]);
        rawWetL += delB2_.readAt(tapL_[3]);
        rawWetL -= delA1_.readAt(tapL_[4]);
        rawWetL -= ddApA_.readAt(tapL_[5]);
        rawWetL -= delA2_.readAt(tapL_[6]);

        float rawWetR = 0.0f;
        rawWetR += delA1_.readAt(tapR_[0]);
        rawWetR += delA1_.readAt(tapR_[1]);
        rawWetR -= ddApA_.readAt(tapR_[2]);
        rawWetR += delA2_.readAt(tapR_[3]);
        rawWetR -= delB1_.readAt(tapR_[4]);
        rawWetR -= ddApB_.readAt(tapR_[5]);
        rawWetR -= delB2_.readAt(tapR_[6]);

        rawWetL *= 0.28f;
        rawWetR *= 0.28f;

        // Tone shaping
        toneLpL_ += (rawWetL - toneLpL_) * toneLpAlpha;
        toneLpR_ += (rawWetR - toneLpR_) * toneLpAlpha;
        toneHpL_ += (toneLpL_ - toneHpL_) * toneHpAlpha;
        toneHpR_ += (toneLpR_ - toneHpR_) * toneHpAlpha;
        if (!std::isfinite(toneLpL_) || !std::isfinite(toneHpL_)) toneLpL_ = toneHpL_ = 0.0f;
        if (!std::isfinite(toneLpR_) || !std::isfinite(toneHpR_)) toneLpR_ = toneHpR_ = 0.0f;

        const float wetL = softClipTanh(toneLpL_ + (toneLpL_ - toneHpL_) * airBoost);
        const float wetR = softClipTanh(toneLpR_ + (toneLpR_ - toneHpR_) * airBoost);

        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor PlateReverbNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreDelay: return {kPreDelay, "Pre-Delay", "Space",  0.0f, 1.0f, 0.15f, "ms"};
        case kDecay:    return {kDecay,    "Decay",     "Space",  0.0f, 1.0f, 0.68f, "%"};
        case kDamping:  return {kDamping,  "Damping",   "Tone",   0.0f, 1.0f, 0.38f, "%"};
        case kModDepth: return {kModDepth, "Mod",       "Mod",    0.0f, 1.0f, 0.32f, "%"};
        case kTone:     return {kTone,     "Tone",      "Tone",   0.0f, 1.0f, 0.62f, "%"};
        case kMix:      return {kMix,      "Mix",       "Output", 0.0f, 1.0f, 0.35f, "%"};
        default:        return {};
    }
}

void PlateReverbNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = clampFinite(value, 0.0f, 1.0f, 0.0f);
    switch (paramId) {
        case kPreDelay: preDelay_.store(v, std::memory_order_relaxed); break;
        case kDecay:    decay_.store(v, std::memory_order_relaxed); break;
        case kDamping:  damping_.store(v, std::memory_order_relaxed); break;
        case kModDepth: modDepth_.store(v, std::memory_order_relaxed); break;
        case kTone:     tone_.store(v, std::memory_order_relaxed); break;
        case kMix:      mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float PlateReverbNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreDelay: return preDelay_.load(std::memory_order_relaxed);
        case kDecay:    return decay_.load(std::memory_order_relaxed);
        case kDamping:  return damping_.load(std::memory_order_relaxed);
        case kModDepth: return modDepth_.load(std::memory_order_relaxed);
        case kTone:     return tone_.load(std::memory_order_relaxed);
        case kMix:      return mix_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

// ============================================================================
// SpringReverbNode (Ordinal 19 — Vintage Guitar Amp / Dub Spring Reverb)
// ============================================================================
SpringReverbNode::SpringReverbNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.36f, std::memory_order_relaxed);
}

void SpringReverbNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const double srScale = sampleRate_ / 48000.0;

    // 6-stage stretched dispersion allpass chains (chirp group delay across ~1.4kHz..4.8kHz)
    constexpr int32_t kDispLensL[kNumDispStages] = {5, 7, 9, 11, 13, 17};
    constexpr int32_t kDispLensR[kNumDispStages] = {6, 8, 10, 12, 15, 19};
    for (int32_t s = 0; s < kNumDispStages; ++s) {
        const int32_t lenL = std::clamp(static_cast<int32_t>(std::round(kDispLensL[s] * srScale)), 2, kMaxDispLen - 1);
        const int32_t lenR = std::clamp(static_cast<int32_t>(std::round(kDispLensR[s] * srScale)), 2, kMaxDispLen - 1);
        dispL_[s].len = lenL;
        dispR_[s].len = lenR;
    }

    // Pre-allocate dual spring coil delay tanks (covers up to ~68ms including tension sweep + wobble)
    const size_t tankSamples = static_cast<size_t>(std::max<int32_t>(256, static_cast<int32_t>(std::ceil(sampleRate_ * 0.068))));
    tankL_.assign(tankSamples, 0.0f);
    tankR_.assign(tankSamples, 0.0f);

    reset();
}

void SpringReverbNode::reset() noexcept {
    for (int32_t s = 0; s < kNumDispStages; ++s) {
        dispL_[s].reset();
        dispR_[s].reset();
    }
    std::fill(tankL_.begin(), tankL_.end(), 0.0f);
    std::fill(tankR_.begin(), tankR_.end(), 0.0f);
    writePos_ = 0;
    hpInL_ = hpInR_ = 0.0f;
    hpLoopL_ = hpLoopR_ = 0.0f;
    dampLpL_ = dampLpR_ = 0.0f;
    resZ1L_ = resZ2L_ = resZ1R_ = resZ2R_ = 0.0f;
    toneLpL_ = toneLpR_ = 0.0f;
    lfoPhaseL_ = 0.0;
    lfoPhaseR_ = 0.37;
    const float tension = clampFinite(tension_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.45f);
    smoothedDelayL_ = static_cast<float>(sampleRate_ * (0.049 - 0.018 * tension));
    smoothedDelayR_ = static_cast<float>(sampleRate_ * (0.056 - 0.020 * tension));
}

void SpringReverbNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right || tankL_.size() < 64) {
        return;
    }

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float dwell   = clampFinite(dwell_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.58f);
    const float drip    = clampFinite(drip_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.52f);
    const float tone    = clampFinite(tone_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.55f);
    const float tension = clampFinite(tension_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.45f);
    const float mix     = clampFinite(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.36f);

    const float dry = 1.0f - mix;
    const float driveGain = 1.0f + dwell * 1.5f;
    const float driveNorm = 1.0f / (0.85f + 0.15f * driveGain);
    const float fbGain = std::clamp(0.24f + 0.60f * std::pow(dwell, 0.85f), 0.24f, 0.84f);
    const float dispG = std::clamp(0.22f + 0.46f * drip, 0.22f, 0.68f);

    const int32_t tankSize = static_cast<int32_t>(tankL_.size());
    const float maxDel = static_cast<float>(tankSize - 8);
    // Higher tension = tighter, shorter helical spring delay; lower tension = looser/deeper bounce
    const float targetDelL = std::clamp(static_cast<float>(sr * (0.049 - 0.018 * tension)), 64.0f, maxDel);
    const float targetDelR = std::clamp(static_cast<float>(sr * (0.056 - 0.020 * tension)), 64.0f, maxDel);
    const float delSmooth = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.025 * sr))), 0.0005f, 0.05f);
    const float wobbleAmp = static_cast<float>(sr * (0.00022 + 0.00035 * drip));

    // Gentle 120Hz HPF keeps springs snappy and avoids muddy bass buildup
    const float hpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * 120.0 / sr)), 0.002f, 0.16f);
    // Spring tank damping & tone sweep (dark dub <-> bright surf twang)
    const float dampHz = 1600.0f * std::pow(5.5f, tone);
    const float dampAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * dampHz / sr)), 0.04f, 0.96f);
    const float toneHz = 1400.0f * std::pow(6.8f, tone);
    const float toneAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * toneHz / sr)), 0.04f, 0.97f);

    // Subtle mid-high coil resonance peak inside tank (+0.5..+1.3 dB * fbGain<=0.84 -> strictly < 1.0, never whistles)
    const double peakHz = 1800.0 + 1800.0 * static_cast<double>(tension);
    const BiquadCoeffs coilPeak = makePeak(sr, peakHz, 2.2, 0.5 + 0.8 * static_cast<double>(drip));

    const double lfoIncL = 0.41 / sr;
    const double lfoIncR = 0.63 / sr;

    auto readLinear = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const int32_t sz = static_cast<int32_t>(buf.size());
        float pos = static_cast<float>(writePos_) - delaySamples;
        while (pos < 0.0f) pos += static_cast<float>(sz);
        while (pos >= static_cast<float>(sz)) pos -= static_cast<float>(sz);
        const int32_t i0 = static_cast<int32_t>(pos);
        const int32_t i1 = (i0 + 1 >= sz) ? 0 : (i0 + 1);
        const float frac = pos - static_cast<float>(i0);
        return buf[static_cast<size_t>(i0)] + (buf[static_cast<size_t>(i1)] - buf[static_cast<size_t>(i0)]) * frac;
    };

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        // Input tube warmth + gentle highpass before spring coils
        hpInL_ += (inL - hpInL_) * hpAlpha;
        hpInR_ += (inR - hpInR_) * hpAlpha;
        if (!std::isfinite(hpInL_)) hpInL_ = 0.0f;
        if (!std::isfinite(hpInR_)) hpInR_ = 0.0f;
        const float drvL = softClipTanh((inL - hpInL_) * driveGain) * driveNorm;
        const float drvR = softClipTanh((inR - hpInR_) * driveGain) * driveNorm;

        // Smooth coil delay + subtle organic wobble
        smoothedDelayL_ += (targetDelL - smoothedDelayL_) * delSmooth;
        smoothedDelayR_ += (targetDelR - smoothedDelayR_) * delSmooth;
        const float wobL = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhaseL_)) * wobbleAmp;
        const float wobR = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhaseR_)) * wobbleAmp;
        lfoPhaseL_ += lfoIncL;
        if (lfoPhaseL_ >= 1.0) lfoPhaseL_ -= 1.0;
        lfoPhaseR_ += lfoIncR;
        if (lfoPhaseR_ >= 1.0) lfoPhaseR_ -= 1.0;

        float tapL = readLinear(tankL_, std::clamp(smoothedDelayL_ + wobL, 16.0f, maxDel));
        float tapR = readLinear(tankR_, std::clamp(smoothedDelayR_ + wobR, 16.0f, maxDel));

        // 6-stage stretched dispersion allpass chain -> signature spring "boing/drip" chirp
        float dispOutL = tapL;
        float dispOutR = tapR;
        for (int32_t s = 0; s < kNumDispStages; ++s) {
            const float gStage = dispG * (0.94f + 0.02f * static_cast<float>(s));
            dispOutL = dispL_[s].process(dispOutL, gStage);
            dispOutR = dispR_[s].process(dispOutR, gStage);
        }

        // In-loop 120Hz HPF + coil resonance + tone damping LP
        hpLoopL_ += (dispOutL - hpLoopL_) * hpAlpha;
        hpLoopR_ += (dispOutR - hpLoopR_) * hpAlpha;
        if (!std::isfinite(hpLoopL_)) hpLoopL_ = 0.0f;
        if (!std::isfinite(hpLoopR_)) hpLoopR_ = 0.0f;
        float procL = runBiquad(dispOutL - hpLoopL_, resZ1L_, resZ2L_, coilPeak);
        float procR = runBiquad(dispOutR - hpLoopR_, resZ1R_, resZ2R_, coilPeak);
        dampLpL_ += (procL - dampLpL_) * dampAlpha;
        dampLpR_ += (procR - dampLpR_) * dampAlpha;
        if (!std::isfinite(dampLpL_)) dampLpL_ = 0.0f;
        if (!std::isfinite(dampLpR_)) dampLpR_ = 0.0f;

        // Cross-coupled stereo spring tank feedback (bounded by softClipTanh)
        const float fbL = dampLpL_ * 0.78f + dampLpR_ * 0.22f;
        const float fbR = dampLpR_ * 0.78f + dampLpL_ * 0.22f;
        tankL_[static_cast<size_t>(writePos_)] = softClipTanh(drvL * 0.72f + fbL * fbGain);
        tankR_[static_cast<size_t>(writePos_)] = softClipTanh(drvR * 0.72f + fbR * fbGain);
        if (++writePos_ >= tankSize) writePos_ = 0;

        // Wet tone filter
        const float rawWetL = (dispOutL * 0.86f + dispOutR * 0.14f) * 0.92f;
        const float rawWetR = (dispOutR * 0.86f + dispOutL * 0.14f) * 0.92f;
        toneLpL_ += (rawWetL - toneLpL_) * toneAlpha;
        toneLpR_ += (rawWetR - toneLpR_) * toneAlpha;
        if (!std::isfinite(toneLpL_)) toneLpL_ = 0.0f;
        if (!std::isfinite(toneLpR_)) toneLpR_ = 0.0f;

        const float wetL = softClipTanh(toneLpL_);
        const float wetR = softClipTanh(toneLpR_);
        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor SpringReverbNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kDwell:   return {kDwell,   "Dwell",   "Tank",   0.0f, 1.0f, 0.58f, "%"};
        case kDrip:    return {kDrip,    "Drip",    "Tank",   0.0f, 1.0f, 0.52f, "%"};
        case kTone:    return {kTone,    "Tone",    "Tone",   0.0f, 1.0f, 0.55f, "%"};
        case kTension: return {kTension, "Tension", "Tank",   0.0f, 1.0f, 0.45f, "%"};
        case kMix:     return {kMix,     "Mix",     "Output", 0.0f, 1.0f, 0.36f, "%"};
        default:       return {};
    }
}

void SpringReverbNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = clampFinite(value, 0.0f, 1.0f, 0.0f);
    switch (paramId) {
        case kDwell:   dwell_.store(v, std::memory_order_relaxed); break;
        case kDrip:    drip_.store(v, std::memory_order_relaxed); break;
        case kTone:    tone_.store(v, std::memory_order_relaxed); break;
        case kTension: tension_.store(v, std::memory_order_relaxed); break;
        case kMix:     mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float SpringReverbNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kDwell:   return dwell_.load(std::memory_order_relaxed);
        case kDrip:    return drip_.load(std::memory_order_relaxed);
        case kTone:    return tone_.load(std::memory_order_relaxed);
        case kTension: return tension_.load(std::memory_order_relaxed);
        case kMix:     return mix_.load(std::memory_order_relaxed);
        default:       return 0.0f;
    }
}

// ============================================================================
// CathedralFdnReverbNode (Ordinal 20 — 8-Ch Orthogonal Hadamard Cloud FDN)
// ============================================================================
CathedralFdnReverbNode::CathedralFdnReverbNode(bool wetOnly) {
    mix_.store(wetOnly ? 1.0f : 0.42f, std::memory_order_relaxed);
}

void CathedralFdnReverbNode::prepare(double sampleRate, int32_t /*maxBlockFrames*/) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    const double srScale = sampleRate_ / 48000.0;

    // Pre-allocate 180ms stereo pre-delay (covers 0..160ms smoothly)
    const size_t preSamples = static_cast<size_t>(std::max<int32_t>(64, static_cast<int32_t>(std::ceil(sampleRate_ * 0.180))));
    preBufL_.assign(preSamples, 0.0f);
    preBufR_.assign(preSamples, 0.0f);
    preWritePos_ = 0;

    // 8 mutually prime delay lengths at 48kHz (~31ms .. ~92ms)
    constexpr int32_t kBaseLens[kNumChannels] = {1499, 1789, 2113, 2503, 2909, 3329, 3821, 4409};
    const int32_t modPad = std::max<int32_t>(32, static_cast<int32_t>(std::ceil(sampleRate_ * 0.0035)) + 16);
    for (int32_t c = 0; c < kNumChannels; ++c) {
        const int32_t baseLen = std::max<int32_t>(128, static_cast<int32_t>(std::round(kBaseLens[c] * srScale)));
        baseDelaySamples_[c] = static_cast<float>(baseLen);
        delayBufs_[c].assign(static_cast<size_t>(baseLen + modPad), 0.0f);
        writeIdx_[c] = 0;
    }

    reset();
}

void CathedralFdnReverbNode::reset() noexcept {
    std::fill(preBufL_.begin(), preBufL_.end(), 0.0f);
    std::fill(preBufR_.begin(), preBufR_.end(), 0.0f);
    preWritePos_ = 0;

    const float sizeNorm = clampFinite(size_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.72f);
    smoothedSize_ = 0.30f + 0.70f * sizeNorm;
    smoothedPreDelay_ = clampFinite(preDelay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.22f)
                        * static_cast<float>(sampleRate_ * 0.160);

    for (int32_t c = 0; c < kNumChannels; ++c) {
        std::fill(delayBufs_[c].begin(), delayBufs_[c].end(), 0.0f);
        writeIdx_[c] = 0;
        dampLp_[c] = 0.0f;
        lowCutHp_[c] = 0.0f;
        lfoPhase_[c] = static_cast<double>(c) / static_cast<double>(kNumChannels);
    }
}

void CathedralFdnReverbNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || audio.numFrames <= 0 || !audio.left || !audio.right ||
        preBufL_.size() < 32 || delayBufs_[0].empty()) {
        return;
    }

    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float preNorm    = clampFinite(preDelay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.22f);
    const float decNorm    = clampFinite(decay_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.82f);
    const float sizeNorm   = clampFinite(size_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.72f);
    const float modNorm    = clampFinite(mod_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.42f);
    const float dampNorm   = clampFinite(damping_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.32f);
    const float lowCutNorm = clampFinite(lowCut_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.28f);
    const float mix        = clampFinite(mix_.load(std::memory_order_relaxed), 0.0f, 1.0f, 0.42f);

    const float dry = 1.0f - mix;
    const int32_t preSize = static_cast<int32_t>(preBufL_.size());
    const float targetPre = std::clamp(preNorm * static_cast<float>(sr * 0.160), 0.0f, static_cast<float>(preSize - 4));
    const float preSmooth = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.015 * sr))), 0.0005f, 0.08f);

    const float targetSize = 0.30f + 0.70f * sizeNorm;
    const float sizeSmooth = std::clamp(static_cast<float>(1.0 - std::exp(-1.0 / (0.045 * sr))), 0.0002f, 0.02f);

    // RT60 spans 0.35s (wood room) to ~26s (infinite cloud nebula)
    const float rt60Sec = 0.35f * std::pow(75.0f, decNorm);
    const float modAmp = modNorm * static_cast<float>(sr * 0.0028);

    // Air absorption damping LP (14kHz down to 1.12kHz)
    const float dampHz = 14000.0f * std::pow(0.08f, dampNorm);
    const float dampAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * dampHz / sr)), 0.02f, 0.98f);

    // Per-channel low-cut HPF (40Hz .. 420Hz)
    const float lowCutHz = 40.0f + 380.0f * lowCutNorm;
    const float hpAlpha = std::clamp(static_cast<float>(1.0 - std::exp(-kTwoPi * lowCutHz / sr)), 0.001f, 0.25f);

    // 8 staggered polyphase LFO rates (Hz)
    constexpr double kLfoRates[kNumChannels] = {0.17, 0.23, 0.29, 0.37, 0.43, 0.53, 0.61, 0.71};
    // Exact 1/sqrt(8) orthonormal Hadamard scaling
    constexpr float kHadamardScale = 0.35355339f;

    auto readPreLinear = [&](const std::vector<float>& buf, float delaySamples) noexcept -> float {
        const int32_t sz = static_cast<int32_t>(buf.size());
        float pos = static_cast<float>(preWritePos_) - delaySamples;
        while (pos < 0.0f) pos += static_cast<float>(sz);
        while (pos >= static_cast<float>(sz)) pos -= static_cast<float>(sz);
        const int32_t i0 = static_cast<int32_t>(pos);
        const int32_t i1 = (i0 + 1 >= sz) ? 0 : (i0 + 1);
        const float frac = pos - static_cast<float>(i0);
        return buf[static_cast<size_t>(i0)] + (buf[static_cast<size_t>(i1)] - buf[static_cast<size_t>(i0)]) * frac;
    };

    auto readCubic = [&](int32_t ch, float delaySamples) noexcept -> float {
        const auto& buf = delayBufs_[ch];
        const int32_t sz = static_cast<int32_t>(buf.size());
        float pos = static_cast<float>(writeIdx_[ch]) - delaySamples;
        while (pos < 0.0f) pos += static_cast<float>(sz);
        while (pos >= static_cast<float>(sz)) pos -= static_cast<float>(sz);
        const int32_t i1 = static_cast<int32_t>(pos);
        const int32_t i0 = (i1 == 0) ? (sz - 1) : (i1 - 1);
        const int32_t i2 = (i1 + 1 >= sz) ? 0 : (i1 + 1);
        const int32_t i3 = (i2 + 1 >= sz) ? 0 : (i2 + 1);
        const float t = pos - static_cast<float>(i1);
        const float y0 = buf[static_cast<size_t>(i0)];
        const float y1 = buf[static_cast<size_t>(i1)];
        const float y2 = buf[static_cast<size_t>(i2)];
        const float y3 = buf[static_cast<size_t>(i3)];
        const float c0 = y1;
        const float c1 = 0.5f * (y2 - y0);
        const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        return ((c3 * t + c2) * t + c1) * t + c0;
    };

    // Precompute per-channel feedback gains once per block from targetSize (smooth & RT-safe)
    float chGain[kNumChannels];
    for (int32_t c = 0; c < kNumChannels; ++c) {
        const float delaySec = (baseDelaySamples_[c] * targetSize) / static_cast<float>(sr);
        chGain[c] = std::clamp(std::pow(10.0f, -3.0f * delaySec / std::max(rt60Sec, 0.1f)), 0.10f, 0.988f);
    }

    for (int32_t i = 0; i < audio.numFrames; ++i) {
        const float inL = std::isfinite(audio.left[i]) ? audio.left[i] : 0.0f;
        const float inR = std::isfinite(audio.right[i]) ? audio.right[i] : 0.0f;

        preBufL_[static_cast<size_t>(preWritePos_)] = inL;
        preBufR_[static_cast<size_t>(preWritePos_)] = inR;
        smoothedPreDelay_ += (targetPre - smoothedPreDelay_) * preSmooth;
        const float pdL = readPreLinear(preBufL_, smoothedPreDelay_);
        const float pdR = readPreLinear(preBufR_, smoothedPreDelay_);
        if (++preWritePos_ >= preSize) preWritePos_ = 0;

        smoothedSize_ += (targetSize - smoothedSize_) * sizeSmooth;

        float x[kNumChannels];
        for (int32_t c = 0; c < kNumChannels; ++c) {
            const float lfo = std::sin(static_cast<float>(static_cast<double>(kTwoPi) * lfoPhase_[c]));
            lfoPhase_[c] += kLfoRates[c] / sr;
            if (lfoPhase_[c] >= 1.0) lfoPhase_[c] -= 1.0;

            const float maxSafe = static_cast<float>(delayBufs_[c].size()) - 6.0f;
            const float dSamp = std::clamp(baseDelaySamples_[c] * smoothedSize_ + lfo * modAmp, 16.0f, maxSafe);
            float tap = readCubic(c, dSamp);
            if (!std::isfinite(tap)) tap = 0.0f;

            // Air damping lowpass + low-cut highpass per channel
            dampLp_[c] += (tap - dampLp_[c]) * dampAlpha;
            if (!std::isfinite(dampLp_[c])) dampLp_[c] = 0.0f;
            lowCutHp_[c] += (dampLp_[c] - lowCutHp_[c]) * hpAlpha;
            if (!std::isfinite(lowCutHp_[c])) lowCutHp_[c] = 0.0f;

            x[c] = (dampLp_[c] - lowCutHp_[c]) * chGain[c];
        }

        // Fast multiplier-free 8x8 Fast Walsh-Hadamard Transform (orthogonal energy-preserving mix)
        for (int32_t h = 0; h < kNumChannels; h += 2) {
            const float a = x[h], b = x[h + 1];
            x[h] = a + b;
            x[h + 1] = a - b;
        }
        for (int32_t h = 0; h < kNumChannels; h += 4) {
            for (int32_t k = 0; k < 2; ++k) {
                const float a = x[h + k], b = x[h + k + 2];
                x[h + k] = a + b;
                x[h + k + 2] = a - b;
            }
        }
        for (int32_t k = 0; k < 4; ++k) {
            const float a = x[k], b = x[k + 4];
            x[k] = (a + b) * kHadamardScale;
            x[k + 4] = (a - b) * kHadamardScale;
        }

        // Decorrelated stereo input injection across 8 channels
        const float inj[kNumChannels] = {
            +pdL, +pdR, -pdL, +pdR, +pdL, -pdR, -pdL, -pdR
        };
        for (int32_t c = 0; c < kNumChannels; ++c) {
            const int32_t w = writeIdx_[c];
            const int32_t sz = static_cast<int32_t>(delayBufs_[c].size());
            const float nextVal = x[c] + inj[c] * kHadamardScale;
            delayBufs_[c][static_cast<size_t>(w)] = std::isfinite(nextVal) ? softClipTanh(nextVal) : 0.0f;
            writeIdx_[c] = (w + 1 >= sz) ? 0 : (w + 1);
        }

        // Stereo output spread: even channels -> Left, odd channels -> Right (wide cinematic image)
        const float rawWetL = (x[0] - x[2] + x[4] - x[6]) * 0.56f + (x[1] - x[5]) * 0.14f;
        const float rawWetR = (x[1] - x[3] + x[5] - x[7]) * 0.56f + (x[2] - x[6]) * 0.14f;
        const float wetL = softClipTanh(rawWetL);
        const float wetR = softClipTanh(rawWetR);

        audio.left[i]  = std::clamp(inL * dry + wetL * mix, -4.0f, 4.0f);
        audio.right[i] = std::clamp(inR * dry + wetR * mix, -4.0f, 4.0f);
    }
}

ParameterDescriptor CathedralFdnReverbNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case kPreDelay: return {kPreDelay, "Pre-Delay", "Space",  0.0f, 1.0f, 0.22f, "ms"};
        case kDecay:    return {kDecay,    "Decay",     "Space",  0.0f, 1.0f, 0.82f, "%"};
        case kSize:     return {kSize,     "Size",      "Space",  0.0f, 1.0f, 0.72f, "%"};
        case kMod:      return {kMod,      "Mod",       "Mod",    0.0f, 1.0f, 0.42f, "%"};
        case kDamping:  return {kDamping,  "Air Damp",  "Tone",   0.0f, 1.0f, 0.32f, "%"};
        case kLowCut:   return {kLowCut,   "Low Cut",   "Tone",   0.0f, 1.0f, 0.28f, "Hz"};
        case kMix:      return {kMix,      "Mix",       "Output", 0.0f, 1.0f, 0.42f, "%"};
        default:        return {};
    }
}

void CathedralFdnReverbNode::setParameter(int32_t paramId, float value) noexcept {
    const float v = clampFinite(value, 0.0f, 1.0f, 0.0f);
    switch (paramId) {
        case kPreDelay: preDelay_.store(v, std::memory_order_relaxed); break;
        case kDecay:    decay_.store(v, std::memory_order_relaxed); break;
        case kSize:     size_.store(v, std::memory_order_relaxed); break;
        case kMod:      mod_.store(v, std::memory_order_relaxed); break;
        case kDamping:  damping_.store(v, std::memory_order_relaxed); break;
        case kLowCut:   lowCut_.store(v, std::memory_order_relaxed); break;
        case kMix:      mix_.store(v, std::memory_order_relaxed); break;
        default: break;
    }
}

float CathedralFdnReverbNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case kPreDelay: return preDelay_.load(std::memory_order_relaxed);
        case kDecay:    return decay_.load(std::memory_order_relaxed);
        case kSize:     return size_.load(std::memory_order_relaxed);
        case kMod:      return mod_.load(std::memory_order_relaxed);
        case kDamping:  return damping_.load(std::memory_order_relaxed);
        case kLowCut:   return lowCut_.load(std::memory_order_relaxed);
        case kMix:      return mix_.load(std::memory_order_relaxed);
        default:        return 0.0f;
    }
}

} // namespace irideswave
