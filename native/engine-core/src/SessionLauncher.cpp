#include "irideswave/sequencer/SessionLauncher.h"
#include "irideswave/core/DeferredReclaimer.h"
#include <algorithm>
#include <cmath>

namespace irideswave {

void TrackSessionLauncher::setClip(int32_t sceneIndex, std::shared_ptr<const MidiClip> clip) {
    if (sceneIndex < 0 || sceneIndex >= kMaxScenes) return;
    retireSwap(slots_[static_cast<size_t>(sceneIndex)], std::move(clip));
}

void TrackSessionLauncher::clearClip(int32_t sceneIndex) {
    if (sceneIndex < 0 || sceneIndex >= kMaxScenes) return;
    retireSwap(slots_[static_cast<size_t>(sceneIndex)], std::shared_ptr<const MidiClip>{});
    if (playingScene_ == sceneIndex) playingScene_ = -1;
    if (queuedScene_ == sceneIndex) queuedScene_ = -1;
}

std::shared_ptr<const MidiClip> TrackSessionLauncher::getClip(int32_t sceneIndex) const {
    if (sceneIndex < 0 || sceneIndex >= kMaxScenes) return nullptr;
    return std::atomic_load_explicit(&slots_[static_cast<size_t>(sceneIndex)], std::memory_order_acquire);
}

void TrackSessionLauncher::markNoteActive(uint8_t note, uint8_t ch) noexcept {
    const uint8_t n = note & 0x7F;
    activeNoteChannel_[n] = ch & 0x0F;
    if (n < 64) {
        activeNoteMaskLow_ |= (1ULL << n);
    } else {
        activeNoteMaskHigh_ |= (1ULL << (n - 64));
    }
}

void TrackSessionLauncher::markNoteInactive(uint8_t note) noexcept {
    const uint8_t n = note & 0x7F;
    if (n < 64) {
        activeNoteMaskLow_ &= ~(1ULL << n);
    } else {
        activeNoteMaskHigh_ &= ~(1ULL << (n - 64));
    }
}

void TrackSessionLauncher::flushActiveNotes(int32_t sampleOffset, MidiEventBuffer& outMidi) noexcept {
    if (activeNoteMaskLow_ == 0 && activeNoteMaskHigh_ == 0) return;

    for (uint8_t n = 0; n < 64; ++n) {
        if (activeNoteMaskLow_ & (1ULL << n)) {
            outMidi.push(MidiEvent::noteOff(sampleOffset, activeNoteChannel_[n], n, 0.0f));
        }
    }
    for (uint8_t n = 0; n < 64; ++n) {
        if (activeNoteMaskHigh_ & (1ULL << n)) {
            const uint8_t pitch = static_cast<uint8_t>(n + 64);
            outMidi.push(MidiEvent::noteOff(sampleOffset, activeNoteChannel_[pitch], pitch, 0.0f));
        }
    }
    activeNoteMaskLow_ = 0;
    activeNoteMaskHigh_ = 0;
}

void TrackSessionLauncher::triggerClip(int32_t sceneIndex, LaunchQuantize quantize, bool transportPlaying) noexcept {
    if (sceneIndex < 0 || sceneIndex >= kMaxScenes) return;

    const auto clip = std::atomic_load_explicit(&slots_[static_cast<size_t>(sceneIndex)], std::memory_order_acquire);
    if (!clip || clip->empty()) {
        // Triggering an empty slot behaves like Ableton's Stop Clip button on that slot
        triggerStop(quantize, transportPlaying);
        return;
    }

    stopQueued_ = false;
    pendingQuantize_ = quantize;

    if (!transportPlaying || quantize == LaunchQuantize::None) {
        queuedScene_ = sceneIndex;
        pendingQuantize_ = LaunchQuantize::None;
    } else {
        queuedScene_ = sceneIndex;
    }
}

void TrackSessionLauncher::triggerStop(LaunchQuantize quantize, bool transportPlaying) noexcept {
    queuedScene_ = -1;
    if (playingScene_ < 0) {
        stopQueued_ = false;
        return;
    }
    stopQueued_ = true;
    pendingQuantize_ = (!transportPlaying) ? LaunchQuantize::None : quantize;
}

void TrackSessionLauncher::immediateStopAll(MidiEventBuffer& outMidi) noexcept {
    flushActiveNotes(0, outMidi);
    playingScene_ = -1;
    queuedScene_ = -1;
    stopQueued_ = false;
    lastClipBeat_ = -1.0;
}

float TrackSessionLauncher::getClipPhaseNormalized() const noexcept {
    if (playingScene_ < 0 || playingScene_ >= kMaxScenes || lastClipBeat_ < 0.0) {
        return 0.0f;
    }
    const auto clip = std::atomic_load_explicit(&slots_[static_cast<size_t>(playingScene_)], std::memory_order_acquire);
    if (!clip || clip->loopLengthBeats <= 0.0) return 0.0f;
    return static_cast<float>(std::clamp(lastClipBeat_ / clip->loopLengthBeats, 0.0, 1.0));
}

ClipPlayState TrackSessionLauncher::getSlotState(int32_t sceneIndex) const noexcept {
    if (sceneIndex < 0 || sceneIndex >= kMaxScenes) return ClipPlayState::Empty;
    const auto clip = std::atomic_load_explicit(&slots_[static_cast<size_t>(sceneIndex)], std::memory_order_acquire);
    if (!clip) return ClipPlayState::Empty;
    if (queuedScene_ == sceneIndex) return ClipPlayState::Queued;
    if (playingScene_ == sceneIndex) {
        return stopQueued_ ? ClipPlayState::Stopping : ClipPlayState::Playing;
    }
    return ClipPlayState::Stopped;
}

void TrackSessionLauncher::emitClipRange(const MidiClip& clip,
                                         double prevClipBeat,
                                         double nextClipBeat,
                                         double rangeStartGlobalBeat,
                                         const TransportClock& clock,
                                         int32_t minSampleOffset,
                                         int32_t maxSampleOffset,
                                         MidiEventBuffer& outMidi) noexcept {
    const double loopLen = clip.loopLengthBeats;
    if (loopLen <= 0.0) return;

    auto inWindow = [](double t, double a, double b, bool includeStart) noexcept -> bool {
        return includeStart ? (t >= a && t < b) : (t > a && t < b);
    };

    const bool includeStart = (prevClipBeat <= 0.0 && lastClipBeat_ < 0.0);

    // Emit NoteOffs slightly ahead of NoteOns at identical timestamps for clean retriggering
    for (const auto& note : clip.notes) {
        const double noteStart = std::fmod(std::max(0.0, note.startBeat), loopLen);
        double noteEnd = noteStart + std::max(0.01, note.durationBeats);
        if (noteEnd >= loopLen) {
            noteEnd = std::fmod(noteEnd, loopLen);
            if (noteEnd < 1e-6) noteEnd = loopLen - 1e-4;
        }

        if (inWindow(noteEnd, prevClipBeat, nextClipBeat, false)) {
            const double deltaBeats = noteEnd - prevClipBeat;
            const int32_t offset = std::clamp(
                minSampleOffset + static_cast<int32_t>(std::llround(clock.beatsToSamples(deltaBeats))),
                minSampleOffset, maxSampleOffset);
            const uint8_t pitch = static_cast<uint8_t>(std::clamp(note.pitch, 0, 127));
            outMidi.push(MidiEvent::noteOff(offset, note.channel, pitch, 0.0f));
            markNoteInactive(pitch);
        }
    }

    for (const auto& note : clip.notes) {
        const double noteStart = std::fmod(std::max(0.0, note.startBeat), loopLen);
        if (inWindow(noteStart, prevClipBeat, nextClipBeat, includeStart)) {
            const double deltaBeats = std::max(0.0, noteStart - prevClipBeat);
            const int32_t offset = std::clamp(
                minSampleOffset + static_cast<int32_t>(std::llround(clock.beatsToSamples(deltaBeats))),
                minSampleOffset, maxSampleOffset);
            const uint8_t pitch = static_cast<uint8_t>(std::clamp(note.pitch, 0, 127));
            outMidi.push(MidiEvent::noteOn(offset, note.channel, pitch, note.velocity));
            markNoteActive(pitch, note.channel);
        }
    }

    (void)rangeStartGlobalBeat;
}

void TrackSessionLauncher::processBlock(const TransportSnapshot& transport,
                                        const TransportClock& clock,
                                        int32_t numFrames,
                                        MidiEventBuffer& outMidi) noexcept {
    if (!transport.playing || numFrames <= 0) {
        return;
    }

    const double blockStart = transport.beatPosition;
    const double blockEnd = transport.blockEndBeat;

    // 1. Check if a pending quantized launch or stop fires inside this block
    bool hasPendingAction = (queuedScene_ >= 0) || stopQueued_;
    int32_t transitionSample = -1;
    double transitionBeat = blockStart;

    if (hasPendingAction) {
        if (clock.findQuantizeBoundaryInBlock(blockStart, blockEnd, numFrames,
                                              pendingQuantize_, transitionSample, transitionBeat)) {
            // Transition occurs at `transitionSample` / `transitionBeat`
        } else {
            transitionSample = -1;
        }
    }

    auto renderSegment = [&](double segStartBeat, double segEndBeat, int32_t segStartSample, int32_t segEndSample) {
        if (playingScene_ < 0 || playingScene_ >= kMaxScenes) return;
        const auto clip = std::atomic_load_explicit(&slots_[static_cast<size_t>(playingScene_)], std::memory_order_acquire);
        if (!clip || clip->empty()) return;
        if (segEndBeat <= segStartBeat) return;

        const double loopLen = clip->loopLengthBeats;
        const double relStart = std::max(0.0, segStartBeat - clipOriginBeat_);
        const double relEnd   = std::max(relStart, segEndBeat - clipOriginBeat_);

        if (!clip->looping && relStart >= loopLen) {
            flushActiveNotes(segStartSample, outMidi);
            playingScene_ = -1;
            lastClipBeat_ = -1.0;
            return;
        }

        const double startInLoop = std::fmod(relStart, loopLen);
        const double segLenBeats = relEnd - relStart;

        if (startInLoop + segLenBeats < loopLen) {
            emitClipRange(*clip, startInLoop, startInLoop + segLenBeats, segStartBeat,
                          clock, segStartSample, segEndSample, outMidi);
            lastClipBeat_ = startInLoop + segLenBeats;
        } else {
            // Segment crosses loop wrap-around boundary
            const double firstPartBeats = loopLen - startInLoop;
            const int32_t wrapSample = std::clamp(
                segStartSample + static_cast<int32_t>(std::llround(clock.beatsToSamples(firstPartBeats))),
                segStartSample, segEndSample);

            emitClipRange(*clip, startInLoop, loopLen, segStartBeat,
                          clock, segStartSample, wrapSample, outMidi);

            if (clip->looping) {
                const double remainder = std::fmod(startInLoop + segLenBeats, loopLen);
                lastClipBeat_ = -1.0; // Allow beat 0.0 notes to fire on wrap
                emitClipRange(*clip, 0.0, remainder, segStartBeat + firstPartBeats,
                              clock, wrapSample, segEndSample, outMidi);
                lastClipBeat_ = remainder;
            } else {
                flushActiveNotes(wrapSample, outMidi);
                playingScene_ = -1;
                lastClipBeat_ = -1.0;
            }
        }
    };

    if (transitionSample < 0) {
        // No state transition in this block: render whole block
        renderSegment(blockStart, blockEnd, 0, numFrames - 1);
        return;
    }

    // Part A: render old playing clip up to transition boundary
    if (transitionSample > 0 && transitionBeat > blockStart) {
        renderSegment(blockStart, transitionBeat, 0, transitionSample - 1);
    }

    // Apply transition at transitionSample
    flushActiveNotes(transitionSample, outMidi);
    if (stopQueued_) {
        playingScene_ = -1;
        stopQueued_ = false;
        lastClipBeat_ = -1.0;
    } else if (queuedScene_ >= 0) {
        playingScene_ = queuedScene_;
        queuedScene_ = -1;
        clipOriginBeat_ = transitionBeat;
        lastClipBeat_ = -1.0;
    }

    // Part B: render new clip from transition boundary to end of block
    if (playingScene_ >= 0 && blockEnd > transitionBeat) {
        renderSegment(transitionBeat, blockEnd, transitionSample, numFrames - 1);
    }
}

} // namespace irideswave
