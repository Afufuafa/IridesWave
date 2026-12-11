#pragma once

#include <algorithm>
#include <cstdint>
#include "irideswave/core/Types.h"

namespace irideswave {

/**
 * MIDI 2.0 Universal MIDI Packet (UMP) event representation with sample-accurate
 * block offset, directly compatible with AAP v0.12.2 MIDI 2.0 event buffers.
 *
 * Message Types (MT = top 4 bits of word0):
 *  - 0x2: MIDI 1.0 Channel Voice (32-bit, 1 word)
 *  - 0x4: MIDI 2.0 Channel Voice (64-bit, 2 words)
 *  - 0x0: Utility (JR Timestamp etc., 32-bit)
 */
enum class UmpMessageKind : uint8_t {
    Unknown         = 0,
    NoteOn          = 1,
    NoteOff         = 2,
    ControlChange   = 3,
    PitchBend       = 4,
    ProgramChange   = 5,
    ParamChange     = 6, // Internal / MIDI 2.0 Assignable Controller (32-bit float param)
    PolyAftertouch  = 7, // MIDI Polyphonic Key Pressure (0xAn): noteOrCc=note, value=0..1
    ChannelPressure = 8  // MIDI Channel Pressure / Aftertouch (0xDn): value=0..1
};

struct MidiEvent {
    int32_t sampleOffset{0};   // Frame offset within current audio block [0, numFrames)
    UmpMessageKind kind{UmpMessageKind::Unknown};
    uint8_t channel{0};        // 0..15
    uint8_t noteOrCc{0};       // MIDI note (0..127) or CC number
    float value{0.0f};         // Velocity [0..1], CC [0..1], PitchBend [-1..1], or Param value
    int32_t paramId{-1};       // Used when kind == ParamChange

    static MidiEvent noteOn(int32_t offset, uint8_t ch, uint8_t note, float velocity) noexcept {
        return MidiEvent{offset, UmpMessageKind::NoteOn, static_cast<uint8_t>(ch & 0x0F),
                         static_cast<uint8_t>(note & 0x7F), std::clamp(velocity, 0.0f, 1.0f), -1};
    }

    static MidiEvent noteOff(int32_t offset, uint8_t ch, uint8_t note, float velocity = 0.0f) noexcept {
        return MidiEvent{offset, UmpMessageKind::NoteOff, static_cast<uint8_t>(ch & 0x0F),
                         static_cast<uint8_t>(note & 0x7F), std::clamp(velocity, 0.0f, 1.0f), -1};
    }

    static MidiEvent cc(int32_t offset, uint8_t ch, uint8_t ccNum, float normVal) noexcept {
        return MidiEvent{offset, UmpMessageKind::ControlChange, static_cast<uint8_t>(ch & 0x0F),
                         static_cast<uint8_t>(ccNum & 0x7F), std::clamp(normVal, 0.0f, 1.0f), -1};
    }

    static MidiEvent pitchBend(int32_t offset, uint8_t ch, float bipolar) noexcept {
        return MidiEvent{offset, UmpMessageKind::PitchBend, static_cast<uint8_t>(ch & 0x0F),
                         0, std::clamp(bipolar, -1.0f, 1.0f), -1};
    }

    static MidiEvent param(int32_t offset, int32_t id, float value) noexcept {
        return MidiEvent{offset, UmpMessageKind::ParamChange, 0, 0, value, id};
    }

    static MidiEvent polyAftertouch(int32_t offset, uint8_t ch, uint8_t note, float pressure) noexcept {
        return MidiEvent{offset, UmpMessageKind::PolyAftertouch, static_cast<uint8_t>(ch & 0x0F),
                         static_cast<uint8_t>(note & 0x7F), std::clamp(pressure, 0.0f, 1.0f), -1};
    }

    static MidiEvent channelPressure(int32_t offset, uint8_t ch, float pressure) noexcept {
        return MidiEvent{offset, UmpMessageKind::ChannelPressure, static_cast<uint8_t>(ch & 0x0F),
                         0, std::clamp(pressure, 0.0f, 1.0f), -1};
    }

    /**
     * Encodes this MidiEvent into standard MIDI 2.0 UMP words (Message Type 0x4, 2x uint32_t)
     * ready to write into an AAP v0.12.2 MIDI2 input buffer.
     * Returns number of 32-bit words written (0 or 2).
     */
    int32_t toUmp64(uint32_t* outWords, uint8_t group = 0) const noexcept {
        const uint32_t g = static_cast<uint32_t>(group & 0x0F) << 24;
        const uint32_t ch = static_cast<uint32_t>(channel & 0x0F) << 16;

        switch (kind) {
            case UmpMessageKind::NoteOn: {
                const uint32_t vel16 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 65535.0f);
                outWords[0] = (0x4u << 28) | g | (0x90u << 16) | ch | (static_cast<uint32_t>(noteOrCc & 0x7F) << 8);
                outWords[1] = (vel16 << 16);
                return 2;
            }
            case UmpMessageKind::NoteOff: {
                const uint32_t vel16 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 65535.0f);
                outWords[0] = (0x4u << 28) | g | (0x80u << 16) | ch | (static_cast<uint32_t>(noteOrCc & 0x7F) << 8);
                outWords[1] = (vel16 << 16);
                return 2;
            }
            case UmpMessageKind::ControlChange: {
                const uint32_t val32 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 4294967295.0);
                outWords[0] = (0x4u << 28) | g | (0xB0u << 16) | ch | (static_cast<uint32_t>(noteOrCc & 0x7F) << 8);
                outWords[1] = val32;
                return 2;
            }
            case UmpMessageKind::PitchBend: {
                const double norm = (static_cast<double>(std::clamp(value, -1.0f, 1.0f)) + 1.0) * 0.5;
                const uint32_t val32 = static_cast<uint32_t>(norm * 4294967295.0);
                outWords[0] = (0x4u << 28) | g | (0xE0u << 16) | ch;
                outWords[1] = val32;
                return 2;
            }
            case UmpMessageKind::ParamChange: {
                // MIDI 2.0 Assignable Controller (NRPN, status 0x3n): bank = paramId>>7, index = paramId&0x7F
                const uint32_t bank = static_cast<uint32_t>((paramId >> 7) & 0x7F) << 8;
                const uint32_t idx  = static_cast<uint32_t>(paramId & 0x7F);
                const uint32_t val32 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 4294967295.0);
                outWords[0] = (0x4u << 28) | g | (0x30u << 16) | ch | bank | idx;
                outWords[1] = val32;
                return 2;
            }
            case UmpMessageKind::PolyAftertouch: {
                const uint32_t val32 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 4294967295.0);
                outWords[0] = (0x4u << 28) | g | (0xA0u << 16) | ch | (static_cast<uint32_t>(noteOrCc & 0x7F) << 8);
                outWords[1] = val32;
                return 2;
            }
            case UmpMessageKind::ChannelPressure: {
                const uint32_t val32 = static_cast<uint32_t>(std::clamp(value, 0.0f, 1.0f) * 4294967295.0);
                outWords[0] = (0x4u << 28) | g | (0xD0u << 16) | ch;
                outWords[1] = val32;
                return 2;
            }
            default:
                return 0;
        }
    }

    /**
     * Decodes a MIDI 1.0 or MIDI 2.0 UMP packet into a MidiEvent.
     * Advances wordIndex by the packet's word count (1, 2, or 4).
     */
    static bool fromUmp(const uint32_t* words, int32_t totalWords, int32_t& wordIndex,
                        int32_t sampleOffset, MidiEvent& outEvent) noexcept {
        if (wordIndex >= totalWords) return false;
        const uint32_t w0 = words[wordIndex];
        const uint8_t mt = static_cast<uint8_t>((w0 >> 28) & 0x0F);

        if (mt == 0x2) {
            // MIDI 1.0 Channel Voice (32-bit, 1 word)
            wordIndex += 1;
            const uint8_t status = static_cast<uint8_t>((w0 >> 16) & 0xF0);
            const uint8_t ch     = static_cast<uint8_t>((w0 >> 16) & 0x0F);
            const uint8_t d1     = static_cast<uint8_t>((w0 >> 8) & 0x7F);
            const uint8_t d2     = static_cast<uint8_t>(w0 & 0x7F);
            if (status == 0x90 && d2 > 0) {
                outEvent = noteOn(sampleOffset, ch, d1, static_cast<float>(d2) / 127.0f);
                return true;
            }
            if (status == 0x80 || (status == 0x90 && d2 == 0)) {
                outEvent = noteOff(sampleOffset, ch, d1, static_cast<float>(d2) / 127.0f);
                return true;
            }
            if (status == 0xB0) {
                outEvent = cc(sampleOffset, ch, d1, static_cast<float>(d2) / 127.0f);
                return true;
            }
            if (status == 0xA0) {
                outEvent = polyAftertouch(sampleOffset, ch, d1, static_cast<float>(d2) / 127.0f);
                return true;
            }
            if (status == 0xD0) {
                outEvent = channelPressure(sampleOffset, ch, static_cast<float>(d1) / 127.0f);
                return true;
            }
            if (status == 0xE0) {
                const int32_t raw14 = (static_cast<int32_t>(d2) << 7) | static_cast<int32_t>(d1);
                outEvent = pitchBend(sampleOffset, ch, (static_cast<float>(raw14) - 8192.0f) / 8192.0f);
                return true;
            }
            return false;
        } else if (mt == 0x4) {
            // MIDI 2.0 Channel Voice (64-bit, 2 words)
            if (wordIndex + 1 >= totalWords) {
                wordIndex = totalWords;
                return false;
            }
            const uint32_t w1 = words[wordIndex + 1];
            wordIndex += 2;
            const uint8_t status = static_cast<uint8_t>((w0 >> 16) & 0xF0);
            const uint8_t ch     = static_cast<uint8_t>((w0 >> 16) & 0x0F);
            const uint8_t d1     = static_cast<uint8_t>((w0 >> 8) & 0x7F);
            const uint8_t d2     = static_cast<uint8_t>(w0 & 0x7F);

            if (status == 0x90) {
                const float vel = static_cast<float>(w1 >> 16) / 65535.0f;
                outEvent = (vel > 0.0f) ? noteOn(sampleOffset, ch, d1, vel)
                                        : noteOff(sampleOffset, ch, d1, 0.0f);
                return true;
            }
            if (status == 0x80) {
                const float vel = static_cast<float>(w1 >> 16) / 65535.0f;
                outEvent = noteOff(sampleOffset, ch, d1, vel);
                return true;
            }
            if (status == 0xB0) {
                const float val = static_cast<float>(static_cast<double>(w1) / 4294967295.0);
                outEvent = cc(sampleOffset, ch, d1, val);
                return true;
            }
            if (status == 0xA0) {
                const float val = static_cast<float>(static_cast<double>(w1) / 4294967295.0);
                outEvent = polyAftertouch(sampleOffset, ch, d1, val);
                return true;
            }
            if (status == 0xD0) {
                const float val = static_cast<float>(static_cast<double>(w1) / 4294967295.0);
                outEvent = channelPressure(sampleOffset, ch, val);
                return true;
            }
            if (status == 0xE0) {
                const float bipolar = static_cast<float>((static_cast<double>(w1) / 4294967295.0) * 2.0 - 1.0);
                outEvent = pitchBend(sampleOffset, ch, bipolar);
                return true;
            }
            if (status == 0x30) {
                // MIDI 2.0 Assignable Controller (Parameter change)
                const int32_t paramId = (static_cast<int32_t>(d1) << 7) | static_cast<int32_t>(d2);
                const float val = static_cast<float>(static_cast<double>(w1) / 4294967295.0);
                outEvent = param(sampleOffset, paramId, val);
                return true;
            }
            return false;
        } else if (mt == 0x0 || mt == 0x1) {
            wordIndex += 1;
            return false;
        } else if (mt == 0x3) {
            wordIndex += 2;
            return false;
        } else if (mt == 0x5 || mt == 0xD || mt == 0xF) {
            wordIndex += 4;
            return false;
        } else {
            wordIndex += 1;
            return false;
        }
    }
};

/**
 * Fixed-capacity RT-safe per-block MIDI event list.
 */
struct MidiEventBuffer {
    MidiEvent events[kMaxBlockMidiEvents]{};
    int32_t count{0};

    IRIDES_RT_SAFE void clear() noexcept { count = 0; }

    IRIDES_RT_SAFE bool push(const MidiEvent& ev) noexcept {
        if (count >= kMaxBlockMidiEvents) return false;
        events[count++] = ev;
        return true;
    }

    IRIDES_RT_SAFE void sortBySampleOffset() noexcept {
        // Insertion sort: optimal & zero-allocation for small block event counts
        for (int32_t i = 1; i < count; ++i) {
            MidiEvent key = events[i];
            int32_t j = i - 1;
            while (j >= 0 && events[j].sampleOffset > key.sampleOffset) {
                events[j + 1] = events[j];
                --j;
            }
            events[j + 1] = key;
        }
    }

    /**
     * Serializes all events in this block into a flat UMP uint32_t array (for AAP host).
     * Returns number of uint32_t words written.
     */
    IRIDES_RT_SAFE int32_t encodeToUmp(uint32_t* outWords, int32_t maxWords, uint8_t group = 0) const noexcept {
        int32_t written = 0;
        for (int32_t i = 0; i < count; ++i) {
            if (written + 2 > maxWords) break;
            written += events[i].toUmp64(outWords + written, group);
        }
        return written;
    }
};

} // namespace irideswave
