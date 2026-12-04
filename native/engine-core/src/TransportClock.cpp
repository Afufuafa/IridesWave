#include "irideswave/transport/TransportClock.h"
#include <algorithm>
#include <cmath>

namespace irideswave {

void TransportClock::prepare(double sampleRate) noexcept {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
}

void TransportClock::setBpm(double bpm) noexcept {
    bpm_ = std::clamp(bpm, 20.0, 300.0);
}

void TransportClock::setTimeSignature(int32_t numerator, int32_t denominator) noexcept {
    timeSigNum_ = std::clamp(numerator, 1, 16);
    timeSigDen_ = (denominator == 2 || denominator == 4 || denominator == 8 || denominator == 16)
                  ? denominator : 4;
}

void TransportClock::setPlaying(bool playing) noexcept {
    playing_ = playing;
}

void TransportClock::resetPosition() noexcept {
    samplePosition_ = 0;
    beatPosition_ = 0.0;
}

void TransportClock::seekToBeat(double beat) noexcept {
    beatPosition_ = std::max(0.0, beat);
    samplePosition_ = static_cast<int64_t>(std::llround(beatsToSamples(beatPosition_)));
}

void TransportClock::setLoopEnabled(bool enabled) noexcept {
    loopEnabled_ = enabled;
}

void TransportClock::setLoopRange(double startBeat, double endBeat) noexcept {
    const double s = std::max(0.0, startBeat);
    const double e = std::max(s + 1.0, endBeat);
    loopStartBeat_ = s;
    loopEndBeat_ = e;
}

double TransportClock::beatsToSamples(double beats) const noexcept {
    return beats * (60.0 / bpm_) * sampleRate_;
}

double TransportClock::samplesToBeats(double samples) const noexcept {
    return (samples / sampleRate_) * (bpm_ / 60.0);
}

double TransportClock::quantizeGridBeats(LaunchQuantize q) const noexcept {
    const double barBeats = static_cast<double>(timeSigNum_);
    switch (q) {
        case LaunchQuantize::None:    return 0.0;
        case LaunchQuantize::Beat1_4: return 1.0;
        case LaunchQuantize::Bar1_2:  return std::max(1.0, barBeats * 0.5);
        case LaunchQuantize::Bar1:    return barBeats;
        case LaunchQuantize::Bar2:    return barBeats * 2.0;
        case LaunchQuantize::Bar4:    return barBeats * 4.0;
        default:                      return barBeats;
    }
}

TransportSnapshot TransportClock::beginBlock(int32_t numFrames) noexcept {
    TransportSnapshot snap;
    snap.playing = playing_;
    snap.bpm = bpm_;
    snap.timeSigNumerator = timeSigNum_;
    snap.timeSigDenominator = timeSigDen_;
    snap.sampleRate = sampleRate_;
    snap.samplePosition = samplePosition_;
    snap.beatPosition = beatPosition_;

    if (playing_ && numFrames > 0) {
        snap.blockEndBeat = beatPosition_ + samplesToBeats(static_cast<double>(numFrames));
    } else {
        snap.blockEndBeat = beatPosition_;
    }

    const double barBeats = static_cast<double>(timeSigNum_);
    const int64_t totalBeats = static_cast<int64_t>(std::floor(std::max(0.0, beatPosition_)));
    snap.bar = static_cast<int32_t>(totalBeats / timeSigNum_) + 1;
    snap.beatInBar = static_cast<int32_t>(totalBeats % timeSigNum_) + 1;
    const double frac = beatPosition_ - std::floor(beatPosition_);
    snap.beatPhase = static_cast<float>(std::clamp(frac, 0.0, 0.9999));
    (void)barBeats;
    return snap;
}

void TransportClock::endBlock(int32_t numFrames) noexcept {
    if (playing_ && numFrames > 0) {
        samplePosition_ += numFrames;
        beatPosition_ += samplesToBeats(static_cast<double>(numFrames));
    }
}

bool TransportClock::findQuantizeBoundaryInBlock(double blockStartBeat,
                                                 double blockEndBeat,
                                                 int32_t numFrames,
                                                 LaunchQuantize q,
                                                 int32_t& outSampleOffset,
                                                 double& outBoundaryBeat) const noexcept {
    if (numFrames <= 0 || blockEndBeat <= blockStartBeat) {
        return false;
    }

    const double grid = quantizeGridBeats(q);
    if (grid <= 0.0) {
        outSampleOffset = 0;
        outBoundaryBeat = blockStartBeat;
        return true;
    }

    // Small epsilon to handle floating-point exact alignment on bar/beat boundaries
    constexpr double kEps = 1e-9;
    const double k = std::ceil((blockStartBeat - kEps) / grid);
    const double boundary = k * grid;

    if (boundary >= blockStartBeat - kEps && boundary < blockEndBeat - kEps) {
        const double beatDelta = std::max(0.0, boundary - blockStartBeat);
        const int32_t offset = static_cast<int32_t>(std::llround(beatsToSamples(beatDelta)));
        outSampleOffset = std::clamp(offset, 0, numFrames - 1);
        outBoundaryBeat = boundary;
        return true;
    }

    return false;
}

} // namespace irideswave
