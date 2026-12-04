#include "irideswave/sequencer/ArrangementPlayer.h"
#include "irideswave/core/DeferredReclaimer.h"
#include <algorithm>
#include <cmath>

namespace irideswave {

ArrangementPlayer::ArrangementPlayer()
    : clips_(std::make_shared<ArrangementClipList>()) {}

void ArrangementPlayer::setClips(std::shared_ptr<const ArrangementClipList> clips) {
    if (!clips) {
        clips = std::make_shared<ArrangementClipList>();
    }
    retireSwap(clips_, std::move(clips));
}

std::shared_ptr<const ArrangementClipList> ArrangementPlayer::getClips() const {
    return std::atomic_load_explicit(&clips_, std::memory_order_acquire);
}

void ArrangementPlayer::markNoteActive(uint8_t note, uint8_t ch) noexcept {
    const uint8_t n = note & 0x7F;
    activeNoteChannel_[n] = ch & 0x0F;
    if (n < 64) activeNoteMaskLow_ |= (1ULL << n);
    else activeNoteMaskHigh_ |= (1ULL << (n - 64));
}

void ArrangementPlayer::markNoteInactive(uint8_t note) noexcept {
    const uint8_t n = note & 0x7F;
    if (n < 64) activeNoteMaskLow_ &= ~(1ULL << n);
    else activeNoteMaskHigh_ &= ~(1ULL << (n - 64));
}

bool ArrangementPlayer::isNoteActive(uint8_t note) const noexcept {
    const uint8_t n = note & 0x7F;
    if (n < 64) return (activeNoteMaskLow_ & (1ULL << n)) != 0;
    return (activeNoteMaskHigh_ & (1ULL << (n - 64))) != 0;
}

void ArrangementPlayer::flushAllActiveNotes(int32_t sampleOffset, MidiEventBuffer& outMidi) noexcept {
    if (activeNoteMaskLow_ == 0 && activeNoteMaskHigh_ == 0) {
        lastProcessedBeat_ = -1.0;
        return;
    }
    for (uint8_t n = 0; n < 64; ++n) {
        if (activeNoteMaskLow_ & (1ULL << n)) {
            outMidi.push(MidiEvent::noteOff(sampleOffset, activeNoteChannel_[n], n, 0.0f));
        }
    }
    for (uint8_t n = 0; n < 64; ++n) {
        if (activeNoteMaskHigh_ & (1ULL << n)) {
            const uint8_t p = static_cast<uint8_t>(n + 64);
            outMidi.push(MidiEvent::noteOff(sampleOffset, activeNoteChannel_[p], p, 0.0f));
        }
    }
    activeNoteMaskLow_ = 0;
    activeNoteMaskHigh_ = 0;
    lastProcessedBeat_ = -1.0;
}

void ArrangementPlayer::processRange(double blockStartBeat,
                                     double blockEndBeat,
                                     const TransportClock& clock,
                                     int32_t baseSampleOffset,
                                     int32_t numFrames,
                                     bool isDiscontinuity,
                                     MidiEventBuffer& outMidi) noexcept {
    if (numFrames <= 0 || blockEndBeat <= blockStartBeat) return;

    const bool jumped = isDiscontinuity ||
                        (lastProcessedBeat_ >= 0.0 && std::fabs(blockStartBeat - lastProcessedBeat_) > 1e-3);
    if (jumped) {
        flushAllActiveNotes(baseSampleOffset, outMidi);
    }

    const bool includeStart = (lastProcessedBeat_ < 0.0) || jumped;
    const auto list = std::atomic_load_explicit(&clips_, std::memory_order_acquire);
    if (!list || list->empty()) {
        lastProcessedBeat_ = blockEndBeat;
        return;
    }

    const int32_t maxOffset = baseSampleOffset + numFrames - 1;
    auto beatToSample = [&](double beat) noexcept -> int32_t {
        const double delta = std::max(0.0, beat - blockStartBeat);
        const int32_t off = baseSampleOffset + static_cast<int32_t>(std::llround(clock.beatsToSamples(delta)));
        return std::clamp(off, baseSampleOffset, maxOffset);
    };

    auto inWindow = [&](double t, bool incStart) noexcept -> bool {
        return incStart ? (t >= blockStartBeat - 1e-9 && t < blockEndBeat - 1e-9)
                        : (t > blockStartBeat - 1e-9 && t < blockEndBeat - 1e-9);
    };

    for (const auto& ac : *list) {
        if (!ac.clip || ac.clip->empty() || ac.lengthBeats <= 0.0) continue;

        const double clipStart = ac.startBeat;
        const double clipEnd   = ac.startBeat + ac.lengthBeats;

        // Skip clips completely outside this audio block
        if (clipEnd < blockStartBeat - 1e-6 || clipStart >= blockEndBeat + 1e-6) {
            continue;
        }

        const double loopLen = std::max(0.25, ac.clip->loopLengthBeats);
        const double cycleLimit = ac.clip->looping ? loopLen : ac.lengthBeats;
        const int32_t maxCycles = ac.clip->looping
            ? static_cast<int32_t>(std::ceil(ac.lengthBeats / loopLen))
            : 1;

        // 0. MIDI Note Chasing: when starting playback or seeking into the middle of sustained notes,
        // immediately trigger any note whose [absStart, absEnd) straddles blockStartBeat!
        if (includeStart) {
            for (int32_t cycle = 0; cycle < maxCycles; ++cycle) {
                const double cycleOrigin = clipStart + static_cast<double>(cycle) * loopLen;
                if (cycleOrigin >= clipEnd) break;
                if (cycleOrigin >= blockStartBeat - 1e-9) break;

                for (const auto& note : ac.clip->notes) {
                    if (note.startBeat >= cycleLimit) continue;
                    const double absStart = cycleOrigin + note.startBeat;
                    if (absStart >= clipEnd || absStart >= blockStartBeat - 1e-9) continue;
                    const double absEnd = std::min(clipEnd, absStart + std::max(0.01, note.durationBeats));
                    if (absEnd > blockStartBeat + 1e-6) {
                        const uint8_t pitch = static_cast<uint8_t>(std::clamp(note.pitch, 0, 127));
                        if (!isNoteActive(pitch)) {
                            outMidi.push(MidiEvent::noteOn(baseSampleOffset, note.channel, pitch, note.velocity));
                            markNoteActive(pitch, note.channel);
                        }
                    }
                }
            }
        }

        // 1. Emit NoteOffs first (clean retrigger when adjacent notes touch)
        for (int32_t cycle = 0; cycle < maxCycles; ++cycle) {
            const double cycleOrigin = clipStart + static_cast<double>(cycle) * loopLen;
            if (cycleOrigin >= clipEnd) break;
            if (cycleOrigin >= blockEndBeat + 1e-6) break;

            for (const auto& note : ac.clip->notes) {
                if (note.startBeat >= cycleLimit) continue;
                const double absStart = cycleOrigin + note.startBeat;
                if (absStart >= clipEnd) continue;
                const double absEnd = std::min(clipEnd, absStart + std::max(0.01, note.durationBeats));

                if (inWindow(absEnd, false)) {
                    const uint8_t pitch = static_cast<uint8_t>(std::clamp(note.pitch, 0, 127));
                    outMidi.push(MidiEvent::noteOff(beatToSample(absEnd), note.channel, pitch, 0.0f));
                    markNoteInactive(pitch);
                }
            }
        }

        // 2. Emit NoteOns
        for (int32_t cycle = 0; cycle < maxCycles; ++cycle) {
            const double cycleOrigin = clipStart + static_cast<double>(cycle) * loopLen;
            if (cycleOrigin >= clipEnd) break;
            if (cycleOrigin + cycleLimit < blockStartBeat - 1e-6) continue;
            if (cycleOrigin >= blockEndBeat + 1e-6) break;

            for (const auto& note : ac.clip->notes) {
                if (note.startBeat >= cycleLimit) continue;
                const double absStart = cycleOrigin + note.startBeat;
                if (absStart >= clipEnd) continue;

                if (inWindow(absStart, includeStart)) {
                    const uint8_t pitch = static_cast<uint8_t>(std::clamp(note.pitch, 0, 127));
                    outMidi.push(MidiEvent::noteOn(beatToSample(absStart), note.channel, pitch, note.velocity));
                    markNoteActive(pitch, note.channel);
                }
            }
        }
    }

    lastProcessedBeat_ = blockEndBeat;
}

} // namespace irideswave
