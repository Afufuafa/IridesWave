#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

/**
 * 100% Original Copyright-Free Physical-Modeling & Modal Struck-String Piano Engine:
 *   Presets: 0=Concert Grand, 1=Felt Upright, 2=Warm Rhodes EP, 3=Crystal Bell EP, 4=Bright Stage
 *   Features multi-harmonic string partial bank with slight piano inharmonicity, velocity-sensitive
 *   felt/hard hammer transient burst, damper release envelope, and stereo keyboard panning.
 */
class GrandPianoNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset    = 0, // 0..4
        kTone      = 1, // 0..1 brightness
        kHammer    = 2, // 0..1 attack click/felt
        kResonance = 3, // 0..1 body / tine shimmer
        kRelease   = 4, // 0..1 damper release
        kStereo    = 5  // 0..1 stereo width
    };

    GrandPianoNode() = default;

    const char* getName() const noexcept override { return "IridesWave Grand Piano"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:grand-piano"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        double ageSec{0.0};
        double phase1{0.0};
        double phase2{0.0};
        double phase3{0.0};
        double phase4{0.0};
        double phase5{0.0};
        float env{0.0f};
        float hammerEnv{0.0f};
        float lpState{0.0f};
        float aftertouch{0.0f};
        uint32_t rng{1234567u};
    };

    static constexpr int32_t kMaxVoices = 16;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> tone_{0.64f};
    std::atomic<float> hammer_{0.55f};
    std::atomic<float> resonance_{0.46f};
    std::atomic<float> release_{0.42f};
    std::atomic<float> stereo_{0.72f};
};

/**
 * 100% Original Copyright-Free GM-Mapped Synthesized Studio Drum Machine & Acoustic Kit:
 *   Kits: 0=Acoustic Studio, 1=808 Trap, 2=909 House, 3=Lo-Fi Vinyl
 *   GM Mapping (any octave modulo-friendly + standard C1=36..D#2=51):
 *     35/36: Kick | 37: Rimshot | 38/40: Snare | 39: Hand Clap
 *     42/44: Closed Hi-Hat | 46: Open Hi-Hat
 *     41/43: Low Tom | 45/47: Mid Tom | 48/50: High Tom
 *     49/52/55/57: Crash Cymbal | 51/53/59: Ride Cymbal | 54/56+: Perc/Cowbell
 */
class StudioDrumKitNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kKit   = 0, // 0..3
        kTune  = 1, // -1..+1 (+/- 12 semitones)
        kPunch = 2, // 0..1 transient snap
        kDecay = 3, // 0..1 decay scale
        kDrive = 4, // 0..1 bus saturation
        kRoom  = 5  // 0..1 ambient stereo room
    };

    StudioDrumKitNode() = default;

    const char* getName() const noexcept override { return "IridesWave Studio Drum Kit"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:drum-kit"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    enum DrumPart : uint8_t {
        kKick = 0, kSnare, kClap, kClosedHat, kOpenHat,
        kLowTom, kMidTom, kHighTom, kCrash, kRide, kRim, kCowbell
    };

    struct DrumVoice {
        bool active{false};
        DrumPart part{kKick};
        float velocity{0.9f};
        float ageSec{0.0f};
        double phase{0.0};
        double phase2{0.0};
        double phase3{0.0};
        float hpState{0.0f};
        float bpState1{0.0f};
        float bpState2{0.0f};
        float pan{0.0f};
        uint32_t rng{2468135u};
    };

    static DrumPart mapNoteToPart(uint8_t note) noexcept;

    static constexpr int32_t kMaxVoices = 16;
    std::array<DrumVoice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};

    std::atomic<float> kit_{0.0f};
    std::atomic<float> tune_{0.0f};
    std::atomic<float> punch_{0.62f};
    std::atomic<float> decay_{0.55f};
    std::atomic<float> drive_{0.14f};
    std::atomic<float> room_{0.36f};
};

/**
 * 100% Original Copyright-Free Symphonic Orchestra & Acoustic Ensemble Synthesizer:
 *   Sections: 0=Lush Strings, 1=Solo Cello, 2=Warm French Horn, 3=Orchestral Brass,
 *             4=Pizzicato Strings, 5=Concert Flute
 *   Multi-voice bowed/blown oscillator ensemble + resonant orchestral body formants + vibrato LFO.
 */
class OrchestraEnsembleNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kSection    = 0, // 0..5
        kAttack     = 1, // 0..1
        kRelease    = 2, // 0..1
        kBrightness = 3, // 0..1
        kVibrato    = 4, // 0..1
        kEnsemble   = 5  // 0..1 stereo detune spread
    };

    OrchestraEnsembleNode() = default;

    const char* getName() const noexcept override { return "IridesWave Symphonic Orchestra"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:orchestra"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        double p1{0.0}, p2{0.0}, p3{0.0};
        double vibPhase{0.0};
        float env{0.0f};
        float lpL{0.0f}, lpR{0.0f};
        float form1L{0.0f}, form2L{0.0f};
        float aftertouch{0.0f};
        uint32_t rng{9876543u};
    };

    static constexpr int32_t kMaxVoices = 16;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> section_{0.0f};
    std::atomic<float> attack_{0.38f};
    std::atomic<float> release_{0.52f};
    std::atomic<float> brightness_{0.58f};
    std::atomic<float> vibrato_{0.35f};
    std::atomic<float> ensemble_{0.68f};
};

/**
 * 100% Original Copyright-Free 2-Operator + Sub FM Bass, Mallet & Lead Synth:
 *   Presets: 0=Deep Sub 808, 1=FM Electric Bass, 2=Glass Marimba, 3=Pluck Harp, 4=Acid FM Lead
 */
class FmSynthNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset   = 0, // 0..4
        kRatio    = 1, // 0..1 mapped to musical harmonic ratios
        kIndex    = 2, // 0..1 FM modulation depth
        kModDecay = 3, // 0..1 modulator envelope decay
        kCutoff   = 4, // 0..1 output LP filter
        kRelease  = 5  // 0..1 amp release
    };

    FmSynthNode() = default;

    const char* getName() const noexcept override { return "IridesWave FM Bass & Lead"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:fm-synth"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.85f};
        double carPhase{0.0};
        double modPhase{0.0};
        double subPhase{0.0};
        float ampEnv{0.0f};
        float modEnv{0.0f};
        float lastMod{0.0f};
        float lpState{0.0f};
        float aftertouch{0.0f};
    };

    static constexpr int32_t kMaxVoices = 16;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> ratio_{0.25f};
    std::atomic<float> index_{0.55f};
    std::atomic<float> modDecay_{0.42f};
    std::atomic<float> cutoff_{0.78f};
    std::atomic<float> release_{0.26f};
};

/**
 * 100% Original Copyright-Free Vowel-Formant Choir & Atmospheric Shimmer Pad:
 *   Presets: 0=Ethereal Choir, 1=Warm Strings Pad, 2=Celestial Glass, 3=Dark Drone
 */
class ChoirPadNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset  = 0, // 0..3
        kVowel   = 1, // 0..1 morphs formant resonances (Oo -> Ah -> Eh -> Ee)
        kShimmer = 2, // 0..1 +12st ethereal shimmer harmonic
        kDetune  = 3, // 0..1 stereo chorus spread
        kAttack  = 4, // 0..1 slow swell
        kRelease = 5  // 0..1 lush tail
    };

    ChoirPadNode() = default;

    const char* getName() const noexcept override { return "IridesWave Choir & Pad"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:choir-pad"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        double p1{0.0}, p2{0.0}, pShim{0.0};
        float env{0.0f};
        float f1Ic1{0.0f}, f1Ic2{0.0f};
        float f2Ic1{0.0f}, f2Ic2{0.0f};
        float aftertouch{0.0f};
    };

    static constexpr int32_t kMaxVoices = 12;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> vowel_{0.35f};
    std::atomic<float> shimmer_{0.42f};
    std::atomic<float> detune_{0.48f};
    std::atomic<float> attack_{0.48f};
    std::atomic<float> release_{0.64f};
};

/**
 * 100% Original Copyright-Free Physical Waveguide Plucked Guitar & Bass Engine (Karplus-Strong):
 *   Presets: 0=Steel Acoustic, 1=Nylon Classical, 2=Clean Electric, 3=Jazz Hollow, 4=Finger Bass
 */
class GuitarPluckNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset     = 0, // 0..4
        kBrightness = 1, // 0..1 string brightness
        kPluck      = 2, // 0..1 pick bite / position
        kDamping    = 3, // 0..1 sustain / decay
        kBody       = 4, // 0..1 acoustic body resonance
        kStereo     = 5  // 0..1 stereo width
    };

    GuitarPluckNode() = default;

    const char* getName() const noexcept override { return "IridesWave Guitar & Pluck"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:guitar-pluck"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    static constexpr int32_t kMaxDelay = 2048;
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        std::array<float, kMaxDelay> ring{};
        int32_t writeIdx{0};
        float delaySamples{200.0f};
        float lpState{0.0f};
        float bodyState1{0.0f};
        float bodyState2{0.0f};
        float env{0.0f};
        float energy{0.0f};
        uint32_t rng{314159u};
    };

    static constexpr int32_t kMaxVoices = 12;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> brightness_{0.68f};
    std::atomic<float> pluck_{0.58f};
    std::atomic<float> damping_{0.62f};
    std::atomic<float> body_{0.46f};
    std::atomic<float> stereo_{0.60f};
};

/**
 * 100% Original Copyright-Free Vintage Electric Piano & Tonewheel/Pipe Organ Engine:
 *   Presets: 0=Warm Rhodes, 1=Wurli Reed, 2=Crystal FM EP, 3=Jazz Organ, 4=Pipe Organ
 */
class VintageKeysNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset   = 0, // 0..4
        kTine     = 1, // 0..1 tine bell / drawbar upper harmonics
        kBark     = 2, // 0..1 warm amp overdrive
        kTremRate = 3, // 0..1 stereo tremolo / rotary speed
        kTremDep  = 4, // 0..1 stereo autopan / rotary depth
        kRelease  = 5  // 0..1 damper release
    };

    VintageKeysNode() = default;

    const char* getName() const noexcept override { return "IridesWave Vintage Keys & Organ"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:electric-piano"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        double ageSec{0.0};
        double p1{0.0}, p2{0.0}, p3{0.0}, p4{0.0};
        float env{0.0f};
        float aftertouch{0.0f};
    };

    static constexpr int32_t kMaxVoices = 16;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    double tremPhase_{0.0};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> tine_{0.55f};
    std::atomic<float> bark_{0.24f};
    std::atomic<float> tremRate_{0.38f};
    std::atomic<float> tremDep_{0.32f};
    std::atomic<float> release_{0.40f};
};

/**
 * 100% Original Copyright-Free World & Chinese Folk Acoustic Modeling Engine:
 *   Presets: 0=Guzheng (古筝), 1=Pipa (琵琶), 2=Bamboo Dizi (竹笛), 3=Erhu (二胡), 4=Marimba & Kalimba
 */
class WorldEthnicNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset    = 0, // 0..4
        kTone      = 1, // 0..1 brightness
        kExpress   = 2, // 0..1 breath / bow / pluck articulation
        kVibrato   = 3, // 0..1 pitch vibrato depth
        kResonance = 4, // 0..1 wood / bamboo body resonance
        kRelease   = 5  // 0..1 release tail
    };

    WorldEthnicNode() = default;

    const char* getName() const noexcept override { return "IridesWave World & Folk"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:ethnic-wind"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    static constexpr int32_t kMaxDelay = 2048;
    struct Voice {
        bool active{false};
        bool held{false};
        uint8_t note{60};
        float velocity{0.8f};
        double ageSec{0.0};
        double p1{0.0}, p2{0.0}, p3{0.0}, vibPhase{0.0};
        std::array<float, kMaxDelay> ring{};
        int32_t writeIdx{0};
        float delaySamples{200.0f};
        float lpState{0.0f};
        float bodyState{0.0f};
        float env{0.0f};
        float aftertouch{0.0f};
        uint32_t rng{9876543u};
    };

    static constexpr int32_t kMaxVoices = 12;
    std::array<Voice, kMaxVoices> voices_{};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};
    bool sustainPedal_{false};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> tone_{0.65f};
    std::atomic<float> express_{0.52f};
    std::atomic<float> vibrato_{0.35f};
    std::atomic<float> resonance_{0.55f};
    std::atomic<float> release_{0.50f};
};

/**
 * 100% Original Copyright-Free Modern 808 & Sub Bass Engine (with Pitch-Drop Punch & Glide):
 *   Presets: 0=Trap 808, 1=Saturated 808, 2=Deep Sub, 3=Reese Bass, 4=Acid 303
 */
class Sub808BassNode final : public AudioNode {
public:
    enum ParamId : int32_t {
        kPreset = 0, // 0..4
        kPunch  = 1, // 0..1 pitch-drop kick transient
        kDrive  = 2, // 0..1 asymmetric tube saturation
        kDecay  = 3, // 0..1 808 tail decay
        kCutoff = 4, // 0..1 low-pass cutoff
        kGlide  = 5  // 0..1 portamento glide time
    };

    Sub808BassNode() = default;

    const char* getName() const noexcept override { return "IridesWave 808 & Sub Bass"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:sub-808"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 6; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    bool active_{false};
    bool held_{false};
    uint8_t targetNote_{36};
    float currentNote_{36.0f};
    float velocity_{0.9f};
    double ageSec_{0.0};
    double phase1_{0.0};
    double phase2_{0.0};
    float env_{0.0f};
    float lpIc1_{0.0f};
    float lpIc2_{0.0f};
    double sampleRate_{kDefaultSampleRate};
    float pitchBendSemis_{0.0f};
    float channelPressure_{0.0f};
    float modWheel_{0.0f};
    float brightnessCc_{0.0f};

    std::atomic<float> preset_{0.0f};
    std::atomic<float> punch_{0.62f};
    std::atomic<float> drive_{0.36f};
    std::atomic<float> decay_{0.68f};
    std::atomic<float> cutoff_{0.72f};
    std::atomic<float> glide_{0.18f};
};

} // namespace irideswave
