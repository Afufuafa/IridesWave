#pragma once

#include <atomic>
#include <memory>
#include <vector>
#include "irideswave/core/Types.h"
#include "irideswave/midi/UmpEvent.h"
#include "irideswave/sequencer/MidiClip.h"
#include "irideswave/transport/TransportClock.h"

namespace irideswave {

/**
 * A MIDI Clip placed on the Arrangement Timeline at [startBeat, startBeat + lengthBeats).
 * If lengthBeats > loopLengthBeats and looping == true, the internal pattern loops seamlessly.
 */
struct ArrangementClip {
    double startBeat{0.0};
    double lengthBeats{4.0};
    std::shared_ptr<const MidiClip> clip;
};

using ArrangementClipList = std::vector<ArrangementClip>;

/**
 * Lock-free-swappable per-track Arrangement View MIDI Clip Player.
 *
 * - Supports arbitrary number of timeline clips per track
 * - Atomic snapshot pointer swap from UI/Control thread when editing in Piano Roll
 * - Sample-accurate NoteOn & NoteOff emission
 * - Guaranteed zero stuck notes on Stop, Seek, Loop wrap, or Clip boundary exit
 */
class ArrangementPlayer {
public:
    ArrangementPlayer();

    /**
     * Replaces the track's full arrangement clip list safely from UI/Control thread.
     */
    IRIDES_CONTROL_THREAD void setClips(std::shared_ptr<const ArrangementClipList> clips);
    std::shared_ptr<const ArrangementClipList> getClips() const;

    /**
     * Flushes all currently sounding MIDI notes immediately (called on Stop / Seek / Loop jump).
     */
    IRIDES_RT_SAFE void flushAllActiveNotes(int32_t sampleOffset, MidiEventBuffer& outMidi) noexcept;

    /**
     * Generates sample-accurate MIDI events for [blockStartBeat, blockEndBeat).
     * Automatically detects timeline discontinuities (seek / loop wrap) and flushes active notes.
     */
    IRIDES_RT_SAFE void processRange(double blockStartBeat,
                                   double blockEndBeat,
                                   const TransportClock& clock,
                                   int32_t baseSampleOffset,
                                   int32_t numFrames,
                                   bool isDiscontinuity,
                                   MidiEventBuffer& outMidi) noexcept;

private:
    IRIDES_RT_SAFE void markNoteActive(uint8_t note, uint8_t ch) noexcept;
    IRIDES_RT_SAFE void markNoteInactive(uint8_t note) noexcept;
    IRIDES_RT_SAFE bool isNoteActive(uint8_t note) const noexcept;

    // Shared snapshot protected by atomic_load / atomic_store for lock-free audio reads
    std::shared_ptr<const ArrangementClipList> clips_;

    double lastProcessedBeat_{-1.0};
    uint64_t activeNoteMaskLow_{0};
    uint64_t activeNoteMaskHigh_{0};
    uint8_t activeNoteChannel_[128]{};
};

} // namespace irideswave
