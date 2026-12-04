#pragma once

#include <cstdint>
#include <cstring>

namespace irideswave::bridge {

constexpr uint16_t kDefaultBridgeTcpPort = 24860;
constexpr uint16_t kDefaultBridgeUdpPort = 24861;
constexpr uint32_t kBridgeProtocolVersion = 1;
constexpr uint32_t kMaxPayloadBytes = 4 * 1024 * 1024; // 4 MiB safety cap

// 4-byte frame magic "IRBG"
constexpr uint8_t kMagic0 = 'I';
constexpr uint8_t kMagic1 = 'R';
constexpr uint8_t kMagic2 = 'B';
constexpr uint8_t kMagic3 = 'G';

enum class MsgType : uint8_t {
    HelloReq          = 0x01,
    HelloResp         = 0x02,
    PingReq           = 0x03,
    PongResp          = 0x04,
    ListPluginsReq    = 0x05,
    ListPluginsResp   = 0x06,
    CreateSessionReq  = 0x07,
    CreateSessionResp = 0x08,
    DestroySessionReq = 0x09,
    DestroySessionResp= 0x0A,
    SetParamReq       = 0x0B,
    ProcessBlockReq   = 0x0C,
    ProcessBlockResp  = 0x0D,
    OpenGuiReq        = 0x0E,
    OpenGuiResp       = 0x0F,
    ErrorResp         = 0x7F
};

// Fixed 12-byte little-endian frame header
struct FrameHeader {
    uint8_t magic[4]{kMagic0, kMagic1, kMagic2, kMagic3};
    uint8_t type{0};
    uint8_t flags{0};
    uint16_t sessionId{0};
    uint32_t payloadSize{0};
};

// Wire MIDI event (8 bytes, little-endian)
struct WireMidiEvent {
    uint32_t sampleOffset{0};
    uint8_t status{0}; // 0x90 NoteOn, 0x80 NoteOff, 0xB0 CC, 0xE0 PitchBend
    uint8_t data1{0};
    uint8_t data2{0};
    uint8_t reserved{0};
};

// Wire ProcessBlockReq header (16 bytes)
struct WireProcessReqHeader {
    uint32_t seq{0};
    float sampleRate{48000.0f};
    uint32_t numFrames{256};
    uint16_t midiCount{0};
    uint8_t hasDryAudio{0}; // 0 = instrument (no dry audio sent), 1 = FX (interleaved stereo float32 follows MIDI)
    uint8_t transportPlaying{0};
};

// Wire ProcessBlockResp header (12 bytes) followed by numFrames * 2 * float32 interleaved stereo PCM
struct WireProcessRespHeader {
    uint32_t seq{0};
    uint32_t numFrames{0};
    uint32_t procTimeUs{0};
};

// Wire SetParamReq payload (8 bytes)
struct WireSetParamPayload {
    uint32_t paramId{0};
    float value{0.0f};
};

inline void encodeHeader(const FrameHeader& h, uint8_t out[12]) noexcept {
    out[0] = kMagic0;
    out[1] = kMagic1;
    out[2] = kMagic2;
    out[3] = kMagic3;
    out[4] = h.type;
    out[5] = h.flags;
    out[6] = static_cast<uint8_t>(h.sessionId & 0xFFu);
    out[7] = static_cast<uint8_t>((h.sessionId >> 8) & 0xFFu);
    out[8] = static_cast<uint8_t>(h.payloadSize & 0xFFu);
    out[9] = static_cast<uint8_t>((h.payloadSize >> 8) & 0xFFu);
    out[10] = static_cast<uint8_t>((h.payloadSize >> 16) & 0xFFu);
    out[11] = static_cast<uint8_t>((h.payloadSize >> 24) & 0xFFu);
}

inline bool decodeHeader(const uint8_t in[12], FrameHeader& out) noexcept {
    if (in[0] != kMagic0 || in[1] != kMagic1 || in[2] != kMagic2 || in[3] != kMagic3) {
        return false;
    }
    out.magic[0] = in[0];
    out.magic[1] = in[1];
    out.magic[2] = in[2];
    out.magic[3] = in[3];
    out.type = in[4];
    out.flags = in[5];
    out.sessionId = static_cast<uint16_t>(in[6]) | (static_cast<uint16_t>(in[7]) << 8);
    out.payloadSize = static_cast<uint32_t>(in[8]) |
                      (static_cast<uint32_t>(in[9]) << 8) |
                      (static_cast<uint32_t>(in[10]) << 16) |
                      (static_cast<uint32_t>(in[11]) << 24);
    return out.payloadSize <= kMaxPayloadBytes;
}

} // namespace irideswave::bridge
