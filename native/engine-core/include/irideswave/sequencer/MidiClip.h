#pragma once

#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>
#include "irideswave/core/Types.h"

namespace irideswave {

struct MidiNote {
    int32_t pitch{60};        // 0..127
    double startBeat{0.0};    // Relative to clip start [0, loopLengthBeats)
    double durationBeats{0.5};
    float velocity{0.8f};     // [0..1]
    uint8_t channel{0};
};

/**
 * Immutable-snapshot-friendly MIDI Clip (Ableton Session or Arrangement clip).
 * Replaced atomically via shared_ptr swap on control thread or pre-loaded slots.
 */
struct MidiClip {
    std::string name{"Clip"};
    uint32_t colorArgb{0xFF34D399u};
    double loopLengthBeats{4.0}; // Default: 1 bar in 4/4
    bool looping{true};
    std::vector<MidiNote> notes;

    void sortNotes() {
        std::sort(notes.begin(), notes.end(), [](const MidiNote& a, const MidiNote& b) {
            if (a.startBeat != b.startBeat) return a.startBeat < b.startBeat;
            return a.pitch < b.pitch;
        });
    }

    bool empty() const noexcept { return notes.empty() || loopLengthBeats <= 0.0; }
};

} // namespace irideswave
