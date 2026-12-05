#include "irideswave/dsp/OpenUtauVocalNode.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace irideswave {

namespace {

struct VowelFormantSet {
    float f[4];
    float bw[4];
    float g[4];
};

// Clear, strongly separated singing vowel formants (F1..F4 Hz, bandwidth Hz, relative gain)
// Base female soprano/mezzo table; scaled smoothly by profile & Gender parameter.
constexpr VowelFormantSet kVocalVowels[8] = {
    // 0: 'a' (啊 / あ) — open, bright low F1 & mid F2
    {{820.0f, 1220.0f, 2850.0f, 3650.0f}, {75.0f, 95.0f, 140.0f, 190.0f}, {1.00f, 0.78f, 0.30f, 0.14f}},
    // 1: 'e' (诶 / え) — mid F1, high front F2
    {{520.0f, 2120.0f, 2880.0f, 3650.0f}, {65.0f, 100.0f, 140.0f, 190.0f}, {0.95f, 0.85f, 0.34f, 0.15f}},
    // 2: 'i' (衣 / い) — very low F1, very high F2 (unmistakable 'ee'!)
    {{310.0f, 2650.0f, 3250.0f, 3900.0f}, {55.0f, 105.0f, 150.0f, 200.0f}, {0.90f, 0.88f, 0.42f, 0.18f}},
    // 3: 'o' (哦 / お) — rounded mid-low F1 & low F2
    {{490.0f, 840.0f, 2680.0f, 3500.0f},  {65.0f, 80.0f, 140.0f, 190.0f},  {1.05f, 0.82f, 0.22f, 0.10f}},
    // 4: 'u' (乌 / う) — very low F1 & very low F2 (dark 'oo'!)
    {{330.0f, 700.0f, 2550.0f, 3400.0f},  {55.0f, 75.0f, 135.0f, 190.0f},  {1.08f, 0.72f, 0.16f, 0.08f}},
    // 5: 'n/ng' (嗯 / ん) — nasal murmur
    {{280.0f, 1150.0f, 2350.0f, 3200.0f}, {65.0f, 140.0f, 170.0f, 210.0f}, {0.95f, 0.30f, 0.12f, 0.06f}},
    // 6: 'ü/yu' (鱼 / 雨) — rounded front vowel (low F1, mid-high F2)
    {{310.0f, 1950.0f, 2450.0f, 3550.0f}, {55.0f, 95.0f, 145.0f, 190.0f},  {0.92f, 0.78f, 0.32f, 0.14f}},
    // 7: 'er' (耳 / 而) — rhotic low F3
    {{510.0f, 1380.0f, 1780.0f, 3400.0f}, {70.0f, 95.0f, 120.0f, 180.0f},  {0.96f, 0.74f, 0.45f, 0.12f}}
};

inline float midiToFreq(int32_t key) noexcept {
    return 440.0f * std::pow(2.0f, (static_cast<float>(key) - 69.0f) / 12.0f);
}

inline float lerpF(float a, float b, float t) noexcept {
    return a + (b - a) * t;
}

} // namespace

// True unit-peak-gain 2-pole resonant bandpass (constant 0 dB peak at center frequency across F1..F4!)
void OpenUtauVocalNode::FormantBiquad::setResonator(float sr, float freqHz, float bandwidthHz) noexcept {
    const float fc = std::clamp(freqHz, 80.0f, sr * 0.44f);
    const float bw = std::clamp(bandwidthHz, 28.0f, fc * 1.1f);
    const float r = std::exp(-kPi * bw / sr);
    const float w0 = kTwoPi * fc / sr;
    b0 = (1.0f - r * r) * 0.5f;
    b2 = -b0;
    a1 = -2.0f * r * std::cos(w0);
    a2 = r * r;
}

OpenUtauVocalNode::OpenUtauVocalNode() {
    params_[0].store(0.0f, std::memory_order_relaxed);  // Voice Profile: 0=Sora Female, 1=Ren Male, 2=Kana Bright
    params_[1].store(0.20f, std::memory_order_relaxed); // Breathiness
    params_[2].store(0.0f, std::memory_order_relaxed);  // Gender (-1..+1)
    params_[3].store(0.48f, std::memory_order_relaxed); // Tension
    params_[4].store(0.30f, std::memory_order_relaxed); // Vibrato Depth
    params_[5].store(5.4f, std::memory_order_relaxed);  // Vibrato Rate Hz
    params_[6].store(1.10f, std::memory_order_relaxed); // Gain (radio-ready level matching synths)
}

void OpenUtauVocalNode::prepare(double sampleRate, int32_t) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    reset();
}

void OpenUtauVocalNode::reset() noexcept {
    for (auto& v : voices_) {
        v = VocalVoice{};
    }
    lastActiveFreq_ = 0.0f;
}

ParameterDescriptor OpenUtauVocalNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case 0: return {0, "Voice", "Voicebank", 0.0f, 2.0f, 0.0f, ""};
        case 1: return {1, "Breath", "Expression", 0.0f, 1.0f, 0.20f, ""};
        case 2: return {2, "Gender", "Expression", -1.0f, 1.0f, 0.0f, ""};
        case 3: return {3, "Tension", "Expression", 0.0f, 1.0f, 0.48f, ""};
        case 4: return {4, "Vibrato", "Pitch", 0.0f, 1.0f, 0.30f, ""};
        case 5: return {5, "Vib Rate", "Pitch", 3.5f, 7.5f, 5.4f, "Hz"};
        case 6: return {6, "Gain", "Output", 0.0f, 2.0f, 1.10f, ""};
        default: return {};
    }
}

void OpenUtauVocalNode::setParameter(int32_t paramId, float value) noexcept {
    if (paramId < 0 || paramId >= 7) return;
    const auto d = getParameterDescriptor(paramId);
    params_[static_cast<size_t>(paramId)].store(std::clamp(value, d.minValue, d.maxValue), std::memory_order_relaxed);
}

float OpenUtauVocalNode::getParameter(int32_t paramId) const noexcept {
    if (paramId < 0 || paramId >= 7) return 0.0f;
    return params_[static_cast<size_t>(paramId)].load(std::memory_order_relaxed);
}

float OpenUtauVocalNode::nextNoise() noexcept {
    rngState_ = rngState_ * 1664525u + 1013904223u;
    return (static_cast<float>(rngState_ >> 8) * (1.0f / 8388608.0f)) - 1.0f;
}

void OpenUtauVocalNode::updateVoiceFormants(VocalVoice& v, int32_t profile, float genderShift, float morph01) noexcept {
    const float sr = static_cast<float>(sampleRate_);
    const float profileScale = (profile == 1) ? 0.80f : ((profile == 2) ? 1.15f : 1.0f);
    const float genScale = std::pow(2.0f, -genderShift * 0.34f);
    const float totalScale = std::clamp(profileScale * genScale, 0.62f, 1.48f);

    const auto& vA = kVocalVowels[v.vowelStartId % 8];
    const auto& vB = kVocalVowels[v.vowelEndId % 8];
    const float m = std::clamp(morph01, 0.0f, 1.0f);

    // If liquid/nasal onset (m/n/l/r/w/y) is active in first 60ms, bend F1/F2 from consonant locus!
    float onsetBlend = 0.0f;
    float locusF1 = vA.f[0], locusF2 = vA.f[1];
    if (v.consonantKind == 3 && v.holdSec < v.consonantDurSec) { // m/n nasal murmur
        onsetBlend = 1.0f - (v.holdSec / std::max(0.01f, v.consonantDurSec));
        locusF1 = 270.0f;
        locusF2 = 1050.0f;
    } else if (v.consonantKind == 4 && v.holdSec < v.consonantDurSec) { // l/r/w/y glide
        onsetBlend = 1.0f - (v.holdSec / std::max(0.01f, v.consonantDurSec));
        locusF1 = 360.0f;
        locusF2 = (v.consonantFreqHz > 2400.0f) ? 1800.0f : 900.0f;
    }

    const float f1Hz = lerpF(lerpF(vA.f[0], vB.f[0], m), locusF1, onsetBlend) * totalScale;
    const float f2Hz = lerpF(lerpF(vA.f[1], vB.f[1], m), locusF2, onsetBlend) * totalScale;
    const float f3Hz = lerpF(vA.f[2], vB.f[2], m) * totalScale;
    const float f4Hz = lerpF(vA.f[3], vB.f[3], m) * totalScale;

    v.f1.setResonator(sr, f1Hz, lerpF(vA.bw[0], vB.bw[0], m));
    v.f2.setResonator(sr, f2Hz, lerpF(vA.bw[1], vB.bw[1], m));
    v.f3.setResonator(sr, f3Hz, lerpF(vA.bw[2], vB.bw[2], m));
    v.f4.setResonator(sr, f4Hz, lerpF(vA.bw[3], vB.bw[3], m));
}

void OpenUtauVocalNode::triggerNoteOn(
    int32_t key, float vel,
    uint8_t vowelStartId, uint8_t vowelEndId,
    uint8_t consonantKind, float consonantFreqHz,
    float expectedDurSec, float prevPitchHz
) noexcept {
    VocalVoice* slot = nullptr;
    for (auto& v : voices_) {
        if (!v.active) { slot = &v; break; }
    }
    if (!slot) {
        slot = &voices_[0];
        for (auto& v : voices_) {
            if (v.age < slot->age) slot = &v;
        }
    }
    const float freq = midiToFreq(key);
    slot->active = true;
    slot->held = true;
    slot->key = key;
    slot->vel = std::clamp(vel, 0.1f, 1.0f);
    slot->targetFreq = freq;
    slot->currentFreq = (prevPitchHz > 50.0f && std::fabs(prevPitchHz - freq) < freq * 0.70f)
        ? (prevPitchHz * 0.42f + freq * 0.58f)
        : (freq * 0.985f);
    slot->phase = 0.0f;
    slot->vibPhase = 0.0f;
    slot->holdSec = 0.0f;
    slot->expectedDurSec = std::clamp(expectedDurSec, 0.08f, 12.0f);
    slot->consonantKind = consonantKind;
    slot->consonantFreqHz = std::clamp(consonantFreqHz, 600.0f, 8000.0f);
    slot->consonantDurSec = [&]() -> float {
        switch (consonantKind) {
            case 1: return 0.088f; // s/sh/x/ch/zh unmistakable sibilant hiss
            case 2: return 0.072f; // h/f clear breathy friction
            case 3: return 0.068f; // m/n nasal murmur onset
            case 4: return 0.062f; // l/r/w/y rapid liquid glide
            case 5: return 0.054f; // p/t/k unvoiced plosive stop+burst
            case 6: return 0.044f; // b/d/g voiced plosive burst
            default: return 0.0f;
        }
    }();
    slot->stage = 1;
    slot->vowelStartId = vowelStartId % 8;
    slot->vowelEndId = vowelEndId % 8;
    slot->age = ++voiceAge_;
    slot->f1.reset();
    slot->f2.reset();
    slot->f3.reset();
    slot->f4.reset();
    slot->consBp.reset();
    slot->consBp.setResonator(static_cast<float>(sampleRate_), slot->consonantFreqHz, slot->consonantFreqHz * 0.38f);
    slot->lastGlottal = 0.0f;

    const int32_t profile = static_cast<int32_t>(std::lround(params_[0].load(std::memory_order_relaxed)));
    const float gender = params_[2].load(std::memory_order_relaxed);
    updateVoiceFormants(*slot, profile, gender, 0.0f);
    lastActiveFreq_ = freq;
}

void OpenUtauVocalNode::triggerNoteOff(int32_t key) noexcept {
    for (auto& v : voices_) {
        if (v.active && v.held && v.key == key) {
            v.held = false;
            v.stage = 3;
        }
    }
}

void OpenUtauVocalNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || ctx.numFrames <= 0) return;

    const int32_t n = std::min(ctx.numFrames, kMaxBlockFrames);
    const float sr = static_cast<float>(sampleRate_);
    const float invSr = 1.0f / sr;

    const int32_t profile = static_cast<int32_t>(std::lround(params_[0].load(std::memory_order_relaxed)));
    float breath = params_[1].load(std::memory_order_relaxed);
    float gender = params_[2].load(std::memory_order_relaxed);
    float tension = params_[3].load(std::memory_order_relaxed);
    float vibDepth = params_[4].load(std::memory_order_relaxed);
    float vibRate = params_[5].load(std::memory_order_relaxed);
    const float baseGain = params_[6].load(std::memory_order_relaxed);
    float dynScale = 1.0f;

    // Sample live song-timeline vocal expression envelopes when playing!
    auto autoSet = std::atomic_load_explicit(&automation_, std::memory_order_acquire);
    if (autoSet && ctx.transportPlaying) {
        float ev = 0.0f;
        if (autoSet->sampleLane(0, ctx.beatPosition, ev)) breath = std::clamp(ev, 0.0f, 1.0f);
        if (autoSet->sampleLane(1, ctx.beatPosition, ev)) gender = std::clamp(ev * 2.0f - 1.0f, -1.0f, 1.0f);
        if (autoSet->sampleLane(2, ctx.beatPosition, ev)) tension = std::clamp(ev, 0.0f, 1.0f);
        if (autoSet->sampleLane(3, ctx.beatPosition, ev)) vibDepth = std::clamp(ev, 0.0f, 1.0f);
        if (autoSet->sampleLane(4, ctx.beatPosition, ev)) vibRate = std::clamp(3.5f + ev * 4.0f, 3.5f, 7.5f);
        if (autoSet->sampleLane(5, ctx.beatPosition, ev)) dynScale = std::clamp(0.15f + ev * 1.50f, 0.15f, 1.65f);
    }

    const float effGain = baseGain * dynScale;

    auto cues = std::atomic_load_explicit(&noteCues_, std::memory_order_acquire);
    auto phrases = std::atomic_load_explicit(&renderedPhrases_, std::memory_order_acquire);
    auto clipGains = std::atomic_load_explicit(&clipGains_, std::memory_order_acquire);
    const bool externalMode = externalVoicebankMode_.load(std::memory_order_relaxed);

    const bool hasRenderedPhrases = (phrases && !phrases->empty());
    // When an external DiffSinger / UTAU voicebank is active during timeline playback,
    // play only rendered segments (streaming in seamlessly as each segment finishes)
    // instead of blasting built-in formant synth over unrendered sections.
    // Live audition when stopped still uses real-time formant preview for immediate pitch feedback.
    const bool suppressFormant = ctx.transportPlaying && (externalMode || hasRenderedPhrases);

    std::memset(audio.left, 0, static_cast<size_t>(n) * sizeof(float));
    std::memset(audio.right, 0, static_cast<size_t>(n) * sizeof(float));

    const double beatsPerSec = std::max(0.1, ctx.bpm / 60.0);
    const double beatsPerSample = beatsPerSec * invSr;
    const double blockStartBeat = ctx.beatPosition;
    const double blockEndBeat = ctx.beatPosition + static_cast<double>(n) * beatsPerSample;

    if (ctx.transportPlaying && hasRenderedPhrases) {
        // Resolve real-time per-clip gain & Fade In/Out envelope (zero re-render when adjusting Clip Gain or Fades!)
        const VocalClipGainSpan* activeSpan = nullptr;
        float clipGain = 1.0f;
        if (clipGains && !clipGains->empty()) {
            const double midBeat = 0.5 * (blockStartBeat + blockEndBeat);
            for (const auto& cg : *clipGains) {
                if (midBeat >= cg.startBeat - 1e-4 && midBeat <= cg.endBeat + 1e-4) {
                    clipGain = cg.gain;
                    activeSpan = &cg;
                    break;
                }
            }
        }

        const float totalScale = effGain * clipGain * 1.45f;
        for (const auto& seg : *phrases) {
            if (seg.left.empty() || seg.bpm <= 10.0) continue;
            if (seg.endBeat < blockStartBeat - 0.05 || seg.startBeat > blockEndBeat + 0.05) continue;

            const bool isMono = seg.right.empty();
            const size_t totalPhraseFrames = isMono ? seg.left.size() : std::min(seg.left.size(), seg.right.size());
            const double phraseSecStart = (blockStartBeat - seg.startBeat) / beatsPerSec;
            for (int32_t i = 0; i < n; ++i) {
                const double sec = phraseSecStart + static_cast<double>(i) * invSr;
                if (sec >= 0.0) {
                    const double srcPos = sec * seg.sampleRate;
                    const size_t idx0 = static_cast<size_t>(srcPos);
                    if (idx0 + 1 < totalPhraseFrames) {
                        const float frac = static_cast<float>(srcPos - static_cast<double>(idx0));
                        const float l = seg.left[idx0] * (1.0f - frac) + seg.left[idx0 + 1] * frac;
                        const float r = isMono ? l : (seg.right[idx0] * (1.0f - frac) + seg.right[idx0 + 1] * frac);
                        audio.left[i] += l;
                        audio.right[i] += r;
                    }
                }
            }
        }
        auto evalVocalFade = [](double t01, float curve) noexcept -> float {
            const float t = static_cast<float>(std::clamp(t01, 0.0, 1.0));
            const float c = std::clamp(curve, -1.0f, 1.0f);
            if (std::fabs(c) < 1e-3f) return t;
            if (c > 0.0f) {
                const float ep = std::sin(t * 1.57079632679f);
                return t + (ep - t) * c;
            }
            return t + (t * t - t) * (-c);
        };
        for (int32_t i = 0; i < n; ++i) {
            float fadeGain = 1.0f;
            if (activeSpan && (activeSpan->fadeInBeats > 1e-6 || activeSpan->fadeOutBeats > 1e-6)) {
                const double bNow = blockStartBeat + static_cast<double>(i) * beatsPerSample;
                const double rel = bNow - activeSpan->startBeat;
                const double rem = activeSpan->endBeat - bNow;
                if (activeSpan->fadeInBeats > 1e-6 && rel < activeSpan->fadeInBeats) {
                    fadeGain *= evalVocalFade(rel / activeSpan->fadeInBeats, activeSpan->fadeInCurve);
                }
                if (activeSpan->fadeOutBeats > 1e-6 && rem < activeSpan->fadeOutBeats) {
                    fadeGain *= evalVocalFade(rem / activeSpan->fadeOutBeats, activeSpan->fadeOutCurve);
                }
            }
            const float s = totalScale * fadeGain;
            audio.left[i] = std::tanh(audio.left[i] * s);
            audio.right[i] = std::tanh(audio.right[i] * s);
        }
    }

    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;
    int32_t evIdx = 0;
    const double secPerBeat = 60.0 / std::max(20.0, ctx.bpm);

    auto findCueForNote = [&](double songBeat, int32_t key,
                              uint8_t& outStartV, uint8_t& outEndV,
                              uint8_t& outCons, float& outConsFreq, float& outDurSec) {
        outStartV = 0;
        outEndV = 0;
        outCons = 0;
        outConsFreq = 3600.0f;
        outDurSec = 0.5f;
        if (!cues || cues->empty()) return;
        double bestDist = ctx.transportPlaying ? 0.65 : 1e9;
        for (const auto& c : *cues) {
            if (c.pitch == key) {
                const double dist = std::fabs(c.startBeat - songBeat);
                if (dist < bestDist) {
                    bestDist = dist;
                    outStartV = c.vowelStartId;
                    outEndV = c.vowelEndId;
                    outCons = c.consonantKind;
                    outConsFreq = c.consonantFreqHz;
                    outDurSec = static_cast<float>(std::max(0.08, (c.endBeat - c.startBeat) * secPerBeat));
                }
            }
        }
    };

    const float atkRate = 1.0f / (0.022f * sr);
    const float relRate = 1.0f / (0.12f * sr);
    const float glideCoeff = 1.0f - std::exp(-1.0f / (0.024f * sr));

    for (int32_t i = 0; i < n; ++i) {
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= i) {
            const MidiEvent& me = ctx.midiIn->events[evIdx++];
            if (me.kind == UmpMessageKind::NoteOn && me.value > 0.0f) {
                if (!suppressFormant) {
                    uint8_t vs = 0, ve = 0, cs = 0;
                    float cf = 3600.0f, durS = 0.5f;
                    findCueForNote(ctx.beatPosition + i * beatsPerSample, me.noteOrCc, vs, ve, cs, cf, durS);
                    triggerNoteOn(me.noteOrCc, me.value, vs, ve, cs, cf, durS, lastActiveFreq_);
                }
            } else if (me.kind == UmpMessageKind::NoteOff || (me.kind == UmpMessageKind::NoteOn && me.value <= 0.0f)) {
                triggerNoteOff(me.noteOrCc);
            } else if (me.kind == UmpMessageKind::PitchBend) {
                // Track::pitchAutomation_ maps [-1..+1] to +/- 12 semitones for full vocal pitch curves!
                pitchBendSemis_ = me.value * 12.0f;
            }
        }

        if (suppressFormant) continue;

        const float bendMult = std::pow(2.0f, pitchBendSemis_ / 12.0f);
        float mixL = 0.0f;
        float mixR = 0.0f;

        for (size_t vi = 0; vi < voices_.size(); ++vi) {
            auto& v = voices_[vi];
            if (!v.active) continue;

            if (v.stage == 1) {
                v.env += atkRate;
                if (v.env >= 1.0f) { v.env = 1.0f; v.stage = 2; }
            } else if (v.stage == 3) {
                v.env -= relRate;
                if (v.env <= 0.0005f) {
                    v.env = 0.0f;
                    v.active = false;
                    v.stage = 0;
                    continue;
                }
            }

            v.holdSec += invSr;
            // Smooth diphthong vowel transition between 40% and 88% of note duration
            const float diphthongMorph = (v.vowelStartId != v.vowelEndId)
                ? std::clamp((v.holdSec - v.expectedDurSec * 0.40f) / std::max(0.06f, v.expectedDurSec * 0.48f), 0.0f, 1.0f)
                : 0.0f;

            // Update resonant formants every 32 samples (~0.6ms) for crisp consonant/diphthong/gender glides
            if ((i & 31) == 0) {
                updateVoiceFormants(v, profile, gender, diphthongMorph);
            }

            v.currentFreq += (v.targetFreq - v.currentFreq) * glideCoeff;

            // Natural singer vibrato ramps in after 0.18s (or immediately when automated high!)
            const float vibDelay = (vibDepth > 0.6f) ? 0.06f : 0.18f;
            const float vibRamp = std::clamp((v.holdSec - vibDelay) / 0.28f, 0.0f, 1.0f);
            v.vibPhase += kTwoPi * vibRate * invSr;
            if (v.vibPhase >= kTwoPi) v.vibPhase -= kTwoPi;
            const float vibSemis = std::sin(v.vibPhase) * (vibDepth * 0.65f) * vibRamp;
            const float instFreq = std::clamp(v.currentFreq * bendMult * std::pow(2.0f, vibSemis / 12.0f), 55.0f, 1800.0f);

            v.phase += instFreq * invSr;
            if (v.phase >= 1.0f) v.phase -= 1.0f;

            // Analytical phase-space LF glottal flow derivative:
            // Constant full-scale harmonic richness across ALL pitches (C2..C6) so F1..F4 ring loudly and clearly!
            const float openPhase = std::clamp(0.60f - tension * 0.22f, 0.30f, 0.65f);
            float glottalDeriv = 0.0f;
            if (v.phase < openPhase) {
                const float t = v.phase / openPhase;
                glottalDeriv = std::sin(t * kPi) * 0.95f;
            } else {
                const float t = (v.phase - openPhase) / (1.0f - openPhase);
                // Crisp vocal fold closure spike (excites F1..F4 like a real singer!)
                glottalDeriv = -2.25f * std::exp(-t * (6.5f + tension * 8.5f));
            }
            // Add subtle fundamental warmth & DC blocker so low/mid notes sit full and loud in the mix
            const float dcAlpha = 0.992f;
            v.lastGlottal = v.lastGlottal * dcAlpha + glottalDeriv * (1.0f - dcAlpha);
            const float voicedSrc = (glottalDeriv - v.lastGlottal) * (1.55f + tension * 0.65f)
                + std::sin(v.phase * kTwoPi) * 0.32f;

            // Tuned consonant articulation!
            const float wn = nextNoise();
            const float tunedConsNoise = v.consBp.tick(wn);
            float consOut = 0.0f;
            float vowelGate = 1.0f;

            if (v.consonantDurSec > 0.0f && v.holdSec < v.consonantDurSec) {
                const float ct = v.holdSec / v.consonantDurSec; // 0..1
                const float bell = std::sin(ct * kPi);
                switch (v.consonantKind) {
                    case 1: // s / sh / x / ch / zh — sharp sibilant onset before vowel opens
                        consOut = tunedConsNoise * (2.60f * bell);
                        vowelGate = std::clamp((ct - 0.52f) / 0.48f, 0.0f, 1.0f);
                        break;
                    case 2: // h / f — clear breathy friction
                        consOut = tunedConsNoise * (2.10f * bell);
                        vowelGate = std::clamp((ct - 0.30f) / 0.70f, 0.12f, 1.0f);
                        break;
                    case 3: // m / n — soft voiced nasal murmur
                        vowelGate = 0.68f + 0.32f * ct;
                        break;
                    case 4: // l / r / w / y — smooth voiced liquid glide
                        vowelGate = 0.86f + 0.14f * ct;
                        break;
                    case 5: // p / t / k — brief silence stop followed by crisp aspiration pop
                        if (ct < 0.32f) {
                            vowelGate = 0.0f;
                        } else {
                            const float bt = (ct - 0.32f) / 0.68f;
                            consOut = tunedConsNoise * (3.20f * std::exp(-bt * 4.0f));
                            vowelGate = std::clamp((ct - 0.50f) / 0.50f, 0.0f, 1.0f);
                        }
                        break;
                    case 6: // b / d / g — voiced stop burst
                        consOut = tunedConsNoise * (2.10f * std::exp(-ct * 4.8f));
                        vowelGate = 0.38f + 0.62f * ct;
                        break;
                    default:
                        break;
                }
            }

            const float tractIn = voicedSrc * vowelGate + wn * (breath * 0.48f * (0.35f + 0.65f * vowelGate));
            const auto& vA = kVocalVowels[v.vowelStartId % 8];
            const auto& vB = kVocalVowels[v.vowelEndId % 8];
            const float g1 = lerpF(vA.g[0], vB.g[0], diphthongMorph);
            const float g2 = lerpF(vA.g[1], vB.g[1], diphthongMorph);
            const float g3 = lerpF(vA.g[2], vB.g[2], diphthongMorph) * (0.72f + tension * 0.78f);
            const float g4 = lerpF(vA.g[3], vB.g[3], diphthongMorph) * (0.64f + tension * 0.72f);

            const float y1 = v.f1.tick(tractIn) * g1;
            const float y2 = v.f2.tick(tractIn) * g2;
            const float y3 = v.f3.tick(tractIn) * g3;
            const float y4 = v.f4.tick(tractIn) * g4;

            // Softer, warmer consonant bursts & less harsh high-Q formant ring for built-in preview mode
            const float rawSum = (y1 * 1.15f + y2 * 0.95f + y3 * 0.62f + y4 * 0.45f) * 2.65f + consOut * 0.48f;
            const float vocal = std::tanh(rawSum) * v.env * (0.35f + 0.65f * v.vel);
            const float panL = (vi % 2 == 0) ? 1.00f : 0.93f;
            const float panR = (vi % 2 == 0) ? 0.93f : 1.00f;
            mixL += vocal * panL;
            mixR += vocal * panR;
        }

        audio.left[i] += std::tanh(mixL * effGain * 0.92f);
        audio.right[i] += std::tanh(mixR * effGain * 0.92f);
    }
}

} // namespace irideswave
