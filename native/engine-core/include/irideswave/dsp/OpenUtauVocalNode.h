#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <vector>
#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/dsp/AudioNode.h"

namespace irideswave {

/**
 * Per-note lyric phoneme metadata synced from Kotlin OpenUtauPhonemizer.
 * Supports full consonant articulation + diphthong vowel trajectories (F1..F4 morph).
 */
struct VocalNoteCue {
    double startBeat{0.0};
    double endBeat{1.0};
    int32_t pitch{60};
    uint8_t vowelStartId{0};  // 0=a, 1=e, 2=i, 3=o, 4=u, 5=n/hum, 6=yu/v, 7=er
    uint8_t vowelEndId{0};    // Target glide vowel for diphthongs & nasal codas
    uint8_t consonantKind{0}; // 0=none, 1=sibilant, 2=aspirated, 3=nasal, 4=liquid, 5=unvoiced plosive, 6=voiced plosive
    float consonantFreqHz{3600.0f};
};

struct VocalEnvPoint {
    double songBeat{0.0};
    float value{0.5f}; // normalized [0..1]
};

/**
 * Song-timeline automation lanes for all OpenUtau vocal expression parameters.
 * Indices:
 *  0 = VOCAL_BREATH (0..1)
 *  1 = VOCAL_GENDER (0..1 -> -1..+1, 0.5 = center)
 *  2 = VOCAL_TENSION (0..1)
 *  3 = VOCAL_VIBRATO (0..1)
 *  4 = VOCAL_VIB_RATE (0..1 -> 3.5..7.5 Hz)
 *  5 = VOCAL_DYNAMICS (0..1 -> 0.15x..1.65x)
 */
struct VocalAutomationSet {
    static constexpr size_t kLaneCount = 6;
    std::array<std::vector<VocalEnvPoint>, kLaneCount> lanes{};

    bool sampleLane(size_t laneIdx, double songBeat, float& outVal) const noexcept {
        if (laneIdx >= kLaneCount) return false;
        const auto& pts = lanes[laneIdx];
        if (pts.empty()) return false;
        // Control points only affect the curve from the point onward; before the first point stays untouched.
        if (songBeat < pts.front().songBeat - 1e-9) {
            return false;
        }
        if (songBeat >= pts.back().songBeat) {
            outVal = pts.back().value;
            return true;
        }
        for (size_t i = 1; i < pts.size(); ++i) {
            const auto& a = pts[i - 1];
            const auto& b = pts[i];
            if (songBeat >= a.songBeat && songBeat <= b.songBeat) {
                const double span = b.songBeat - a.songBeat;
                if (span <= 1e-6) { outVal = b.value; return true; }
                const float t = static_cast<float>((songBeat - a.songBeat) / span);
                outVal = a.value + (b.value - a.value) * t;
                return true;
            }
        }
        outVal = pts.back().value;
        return true;
    }
};

/**
 * Pre-rendered stereo phrase PCM buffer produced from imported OpenUtau / UTAU (.zip / oto.ini + .wav)
 * or DiffSinger (.onnx) voicebanks. Supports multi-segment incremental streaming playback!
 */
struct VocalRenderedPhrase {
    double startBeat{0.0};
    double endBeat{0.0};
    double bpm{120.0};
    double sampleRate{48000.0};
    std::vector<float> left;
    std::vector<float> right;
};

/**
 * Real-time per-clip gain range applied in C++ without re-rendering DiffSinger / UTAU PCM!
 */
struct VocalClipGainSpan {
    double startBeat{0.0};
    double endBeat{0.0};
    float gain{1.0f};
    double fadeInBeats{0.0};
    double fadeOutBeats{0.0};
    float fadeInCurve{0.0f};
    float fadeOutCurve{0.0f};
};

using VocalNoteCueListPtr = std::shared_ptr<const std::vector<VocalNoteCue>>;
using VocalAutomationPtr = std::shared_ptr<const VocalAutomationSet>;
using VocalPhraseBufferPtr = std::shared_ptr<const VocalRenderedPhrase>;
using VocalPhraseListPtr = std::shared_ptr<const std::vector<VocalRenderedPhrase>>;
using VocalClipGainListPtr = std::shared_ptr<const std::vector<VocalClipGainSpan>>;

/**
 * OpenUtau-Compatible Vocal Synthesis AudioNode (C++17 RT-Safe):
 *  - Mode A (Real-Time Singing Synth): Constant-peak-gain 4-formant vocal tract resonator (F1..F4)
 *    with harmonic glottal source, tuned consonant fricative/plosive/nasal articulation, diphthong
 *    vowel gliding, legato portamento, singer vibrato, and live song-timeline automation curves.
 *  - Mode B (Imported UTAU / DiffSinger Phrase Playback): Lock-free atomic PCM phrase playback
 *    sample-locked to `ctx.beatPosition`, modulated by live dynamics/pitch/breath curves.
 *
 * Open-source attribution: Interoperates with the OpenUtau voicebank standard
 * (https://github.com/stakira/OpenUtau, MIT License) and UTAU oto.ini convention.
 */
class OpenUtauVocalNode final : public AudioNode {
public:
    OpenUtauVocalNode();

    const char* getName() const noexcept override { return "OpenUtau Vocal Engine"; }
    const char* getPluginId() const noexcept override { return "com.irideswave.vocal.openutau"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;

    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    // Parameters:
    //  0 = Voice Profile (0=Sora Female, 1=Ren Male, 2=Kana Bright)
    //  1 = Breathiness (0..1)
    //  2 = Gender / Formant Scale (-1..+1)
    //  3 = Tension / Brightness (0..1)
    //  4 = Vibrato Depth (0..1)
    //  5 = Vibrato Rate (3.5..7.5 Hz)
    //  6 = Gain (0..1.5)
    int32_t getParameterCount() const noexcept override { return 7; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

    IRIDES_CONTROL_THREAD void setVocalNoteCues(VocalNoteCueListPtr cues) {
        retireSwap(noteCues_, std::move(cues));
    }

    IRIDES_CONTROL_THREAD void setVocalAutomation(VocalAutomationPtr autoSet) {
        retireSwap(automation_, std::move(autoSet));
    }

    IRIDES_CONTROL_THREAD void setRenderedPhrase(VocalPhraseBufferPtr phrase) {
        if (!phrase) {
            retireSwap(renderedPhrases_, VocalPhraseListPtr{});
            externalVoicebankMode_.store(false, std::memory_order_relaxed);
            return;
        }
        auto list = std::make_shared<std::vector<VocalRenderedPhrase>>();
        list->push_back(*phrase);
        retireSwap(renderedPhrases_, VocalPhraseListPtr(std::move(list)));
        externalVoicebankMode_.store(true, std::memory_order_relaxed);
    }

    IRIDES_CONTROL_THREAD void setRenderedPhrases(VocalPhraseListPtr phrases, bool externalMode) {
        externalVoicebankMode_.store(externalMode, std::memory_order_relaxed);
        retireSwap(renderedPhrases_, std::move(phrases));
    }

    IRIDES_CONTROL_THREAD void setClipGains(VocalClipGainListPtr gains) {
        retireSwap(clipGains_, std::move(gains));
    }

private:
    struct FormantBiquad {
        float b0{0.0f}, b2{0.0f}, a1{0.0f}, a2{0.0f};
        float z1{0.0f}, z2{0.0f};
        void reset() noexcept { z1 = z2 = 0.0f; }
        void setResonator(float sr, float freqHz, float bandwidthHz) noexcept;
        inline float tick(float x) noexcept {
            const float y = b0 * x + z1;
            z1 = -a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    };

    struct VocalVoice {
        bool active{false};
        bool held{false};
        int32_t key{60};
        float vel{0.85f};
        float currentFreq{261.63f};
        float targetFreq{261.63f};
        float phase{0.0f};
        float vibPhase{0.0f};
        float holdSec{0.0f};
        float expectedDurSec{0.5f};
        float consonantDurSec{0.0f};
        float env{0.0f};
        int32_t stage{0}; // 0=idle,1=atk,2=sus,3=rel
        uint8_t vowelStartId{0};
        uint8_t vowelEndId{0};
        uint8_t consonantKind{0};
        float consonantFreqHz{3600.0f};
        uint64_t age{0};
        FormantBiquad f1, f2, f3, f4, consBp;
        float lastGlottal{0.0f};
    };

    void triggerNoteOn(
        int32_t key, float vel,
        uint8_t vowelStartId, uint8_t vowelEndId,
        uint8_t consonantKind, float consonantFreqHz,
        float expectedDurSec, float prevPitchHz
    ) noexcept;
    void triggerNoteOff(int32_t key) noexcept;
    void updateVoiceFormants(VocalVoice& v, int32_t profile, float genderShift, float morph01) noexcept;
    float nextNoise() noexcept;

    double sampleRate_{kDefaultSampleRate};
    uint32_t rngState_{0x9E3779B9u};
    uint64_t voiceAge_{0};
    float pitchBendSemis_{0.0f};
    float lastActiveFreq_{0.0f};
    std::array<VocalVoice, 8> voices_{};
    std::array<std::atomic<float>, 7> params_{};

    VocalNoteCueListPtr noteCues_;
    VocalAutomationPtr automation_;
    VocalPhraseListPtr renderedPhrases_;
    VocalClipGainListPtr clipGains_;
    std::atomic<bool> externalVoicebankMode_{false};
};

} // namespace irideswave
