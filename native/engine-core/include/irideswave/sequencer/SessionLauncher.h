#pragma once

#include <array>
#include <atomic>
#include <memory>
#include "irideswave/core/Types.h"
#include "irideswave/midi/UmpEvent.h"
#include "irideswave/sequencer/MidiClip.h"
#include "irideswave/transport/TransportClock.h"

namespace irideswave {

/**
 * Per-track Ableton Live Session View Clip Launcher state machine.
 *
 * Supports:
 *  - Up to kMaxScenes clip slots per track
 *  - Exclusive single playing clip per track (Ableton Session semantics)
 *  - Quantized Launch & Quantized Stop (None, 1/4, 1/2, 1 Bar, 2 Bar, 4 Bar)
 *  - Clean Note-Off flushing on clip stop / clip switch (no stuck notes!)
 *  - Sample-accurate looped MIDI note playback inside every audio block
 */
class TrackSessionLauncher {
public:
    TrackSessionLauncher() = default;

    IRIDES_CONTROL_THREAD void setClip(int32_t sceneIndex, std::shared_ptr<const MidiClip> clip);
    IRIDES_CONTROL_THREAD void clearClip(int32_t sceneIndex);
    std::shared_ptr<const MidiClip> getClip(int32_t sceneIndex) const;

    IRIDES_RT_SAFE void triggerClip(int32_t sceneIndex, LaunchQuantize quantize, bool transportPlaying) noexcept;
    IRIDES_RT_SAFE void triggerStop(LaunchQuantize quantize, bool transportPlaying) noexcept;
    IRIDES_RT_SAFE void immediateStopAll(MidiEventBuffer& outMidi) noexcept;

    /**
     * Generates sample-accurate MIDI NoteOn/NoteOff events for the current audio block
     * and advances clip playhead + quantized state transitions.
     */
    IRIDES_RT_SAFE void processBlock(const TransportSnapshot& transport,
                                   const TransportClock& clock,
                                   int32_t numFrames,
                                   MidiEventBuffer& outMidi) noexcept;

    int32_t getPlayingScene() const noexcept { return playingScene_; }
    int32_t getQueuedScene() const noexcept { return queuedScene_; }
    bool isStopQueued() const noexcept { return stopQueued_; }
    float getClipPhaseNormalized() const noexcept;
    ClipPlayState getSlotState(int32_t sceneIndex) const noexcept;

private:
    IRIDES_RT_SAFE void flushActiveNotes(int32_t sampleOffset, MidiEventBuffer& outMidi) noexcept;
    IRIDES_RT_SAFE void emitClipRange(const MidiClip& clip,
                                    double prevClipBeat,
                                    double nextClipBeat,
                                    double blockStartBeat,
                                    const TransportClock& clock,
                                    int32_t minSampleOffset,
                                    int32_t maxSampleOffset,
                                    MidiEventBuffer& outMidi) noexcept;

    std::array<std::shared_ptr<const MidiClip>, kMaxScenes> slots_{};

    int32_t playingScene_{-1};
    int32_t queuedScene_{-1};
    bool stopQueued_{false};
    LaunchQuantize pendingQuantize_{LaunchQuantize::Bar1};

    double clipOriginBeat_{0.0};   // Global transport beat when current clip started
    double lastClipBeat_{-1.0};    // Previous beat inside loop [0, loopLength)

    // Bitmask of currently sounding MIDI pitches (0..127) to guarantee zero stuck notes
    uint64_t activeNoteMaskLow_{0};
    uint64_t activeNoteMaskHigh_{0};
    uint8_t activeNoteChannel_[128]{};

    IRIDES_RT_SAFE void markNoteActive(uint8_t note, uint8_t ch) noexcept;
    IRIDES_RT_SAFE void markNoteInactive(uint8_t note) noexcept;
};

} // namespace irideswave
