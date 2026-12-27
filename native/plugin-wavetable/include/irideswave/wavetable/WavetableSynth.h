#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <vector>
#include "irideswave/dsp/AudioNode.h"
#include "irideswave/wavetable/WavetableBank.h"
#include "irideswave/wavetable/WavetableParams.h"

namespace irideswave::wavetable {

constexpr int32_t kMaxPolyphony      = 16;
constexpr int32_t kMaxUnisonVoices   = 7;
constexpr int32_t kNumFactoryPresets = 10;

enum class FactoryPreset : int32_t {
    InitSaw        = 0,
    SupersawLead   = 1,
    DeepSubBass    = 2,
    FormantPad     = 3,
    GlassPluck     = 4,
    HyperSawAnthem = 5,
    Acid303Bass    = 6,
    EtherealChoir  = 7,
    CrystalFmBell  = 8,
    MonoGlideLead  = 9
};

/**
 * Vital-inspired 16-voice polyphonic Wavetable Synthesizer (v2).
 * Band-limited mipmapped wavetables, phase warp, stereo noise, filter drive,
 * portamento/mono legato, multi-shape LFO, CC64 sustain, and non-destructive CC1 mod wheel.
 * Zero heap allocation during process(), full parameter automation & v1/v2 state support.
 */
class WavetableSynth final : public AudioNode {
public:
    static constexpr const char* kPluginId = "urn:irideswave:instrument:wavetable";

    WavetableSynth();

    const char* getName() const noexcept override { return "IridesWave Synth"; }
    const char* getPluginId() const noexcept override { return kPluginId; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return kParamCount; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

    // Normalized [0..1] helpers for AAP MIDI 2.0 32-bit parameter transport
    IRIDES_RT_SAFE void setParameterNormalized(int32_t paramId, float norm01) noexcept;
    IRIDES_RT_SAFE float getParameterNormalized(int32_t paramId) const noexcept;

    void loadFactoryPreset(FactoryPreset preset) noexcept;
    int32_t getActiveVoiceCount() const noexcept;

    std::vector<uint8_t> saveState() const override;
    bool loadState(const uint8_t* data, size_t size) override;

private:
    struct Adsr {
        enum class Stage : uint8_t { Idle, Attack, Decay, Sustain, Release };
        Stage stage{Stage::Idle};
        float value{0.0f};

        IRIDES_RT_SAFE void noteOn() noexcept { stage = Stage::Attack; }
        IRIDES_RT_SAFE void noteOff() noexcept {
            if (stage != Stage::Idle) stage = Stage::Release;
        }
        IRIDES_RT_SAFE void reset() noexcept {
            stage = Stage::Idle;
            value = 0.0f;
        }
        IRIDES_RT_SAFE float next(float attackSec, float decaySec, float sustain, float releaseSec, float invSr) noexcept;
        bool isActive() const noexcept { return stage != Stage::Idle; }
    };

    // Zero-Delay Feedback (TPT) 12 dB/oct State-Variable Filter (stereo)
    struct ZdfSvf {
        float ic1L{0.0f}, ic2L{0.0f};
        float ic1R{0.0f}, ic2R{0.0f};
        IRIDES_RT_SAFE void reset() noexcept { ic1L = ic2L = ic1R = ic2R = 0.0f; }
        IRIDES_RT_SAFE void processStereo(float& l, float& r, float cutoffHz, float res,
                                          int32_t mode, float sampleRate) noexcept;
    };

    struct HeldNote {
        uint8_t channel{0};
        uint8_t note{0};
        float velocity{0.0f};
    };

    struct Voice {
        bool active{false};
        bool keyHeld{false};
        bool sustained{false};
        int32_t note{-1};
        float currentNote{60.0f};
        uint8_t channel{0};
        float velocity{0.0f};
        float aftertouch{0.0f};
        uint64_t age{0};
        float osc1Phase[kMaxUnisonVoices]{};
        float osc2Phase{0.0f};
        float subPhase{0.0f};
        uint32_t rngL{0x12345678u};
        uint32_t rngR{0x87654321u};
        float noiseLpL{0.0f};
        float noiseLpR{0.0f};
        Adsr ampEnv;
        Adsr modEnv;
        ZdfSvf filter;
    };

    IRIDES_RT_SAFE void handleMidiEvent(const MidiEvent& ev) noexcept;
    IRIDES_RT_SAFE void noteOn(uint8_t channel, uint8_t note, float velocity) noexcept;
    IRIDES_RT_SAFE void noteOff(uint8_t channel, uint8_t note) noexcept;
    IRIDES_RT_SAFE void pushMonoNote(uint8_t channel, uint8_t note, float velocity) noexcept;
    IRIDES_RT_SAFE void removeMonoNote(uint8_t channel, uint8_t note) noexcept;
    IRIDES_RT_SAFE void releaseSustainedVoices() noexcept;
    IRIDES_RT_SAFE void renderSlice(StereoBufferView& audio, int32_t startFrame, int32_t endFrame) noexcept;

    double sampleRate_{kDefaultSampleRate};
    float invSampleRate_{1.0f / 48000.0f};
    uint64_t voiceAgeCounter_{0};
    float lastPlayedNote_{-1.0f};

    float pitchBendSemitones_{0.0f};
    float channelPressure_{0.0f};
    float cc74Brightness_{0.0f};
    float modWheel_{0.0f};
    bool sustainPedal_{false};

    float lfoPhase_{0.0f};
    float lfoShValue_{0.0f};
    uint32_t lfoRngState_{0xA341316Cu};

    std::array<Voice, kMaxPolyphony> voices_{};
    std::array<HeldNote, kMaxPolyphony> monoStack_{};
    int32_t monoStackSize_{0};

    std::array<std::atomic<float>, kParamCount> params_{};

    // Lightweight stereo chorus delay line
    static constexpr int32_t kChorusBufSize = 4096;
    float chorusBufL_[kChorusBufSize]{};
    float chorusBufR_[kChorusBufSize]{};
    int32_t chorusWritePos_{0};
    float chorusLfoPhase_{0.0f};
};

} // namespace irideswave::wavetable
