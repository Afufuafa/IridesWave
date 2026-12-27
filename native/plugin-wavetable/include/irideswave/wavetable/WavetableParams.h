#pragma once

#include <cstdint>
#include "irideswave/dsp/AudioNode.h"

namespace irideswave::wavetable {

/**
 * Stable Parameter IDs for IridesWavetable (v2).
 * Kept 1:1 synchronized with:
 *   - plugin-wavetable-android/src/main/res/xml/aap_metadata.xml
 *   - IridesWavetableAap.cpp (aap_parameters_extension_t)
 *   - Tablet Compose DeviceRack UI
 */
enum ParamId : int32_t {
    kOsc1Table      = 0,  // 0..9 (10 wavetables)
    kOsc1Morph      = 1,  // 0..1
    kOsc1Unison     = 2,  // 1..7 voices
    kOsc1Detune     = 3,  // 0..1 (cents spread)
    kOsc1Level      = 4,  // 0..1

    kOsc2Table      = 5,  // 0..9 (10 wavetables)
    kOsc2Morph      = 6,  // 0..1
    kOsc2Semitone   = 7,  // -24..+24 semitones
    kOsc2Level      = 8,  // 0..1

    kSubLevel       = 9,  // 0..1 (-1 octave pure sub)

    kFilterType     = 10, // 0=LP, 1=BP, 2=HP
    kFilterCutoff   = 11, // 0..1 normalized (maps logarithmically 40Hz..18kHz)
    kFilterRes      = 12, // 0..1
    kFilterEnvAmt   = 13, // -1..+1

    kAmpAttack      = 14, // 0..1 (0.002s .. 2.0s)
    kAmpDecay       = 15, // 0..1 (0.01s .. 3.0s)
    kAmpSustain     = 16, // 0..1
    kAmpRelease     = 17, // 0..1 (0.01s .. 4.0s)

    kModAttack      = 18, // 0..1
    kModDecay       = 19, // 0..1
    kModSustain     = 20, // 0..1
    kModRelease     = 21, // 0..1

    kLfoRate        = 22, // 0..1 (0.1Hz .. 12Hz)
    kLfoToMorph     = 23, // 0..1
    kLfoToCutoff    = 24, // 0..1

    kChorusMix      = 25, // 0..1
    kMasterGain     = 26, // 0..1
    kPresetIndex    = 27, // 0..9 factory presets (triggers preset recall when changed)

    // v2 parameters
    kOsc1Warp       = 28, // 0..1 (0..0.5 PWM/Bend, 0.5..1.0 Sync/Fold)
    kNoiseLevel     = 29, // 0..1 (stereo filtered noise pre-filter)
    kFilterDrive    = 30, // 0..1 (pre-filter tanh analog saturation)
    kGlideTime      = 31, // 0..1 (0ms .. 600ms exponential portamento)
    kLfoShape       = 32, // 0..3 (0=Sine, 1=Triangle, 2=Saw, 3=S&H)
    kLfoToPitch     = 33, // 0..1 (up to +/- 2 semitones vibrato)
    kUnisonSpread   = 34, // 0..1 (unison stereo pan width)
    kVoiceMode      = 35, // 0..1 (0=Poly, 1=Mono Legato)

    kParamCount     = 36
};

constexpr int32_t kParamCountV1 = 28;

struct ParamSpec {
    int32_t id;
    const char* name;
    const char* group;
    float minVal;
    float maxVal;
    float defaultVal;
    const char* unit;
};

inline const ParamSpec* getParamSpecs() noexcept {
    static constexpr ParamSpec kSpecs[kParamCount] = {
        {kOsc1Table,    "OSC1 Table",     "OSC1",   0.0f,  9.0f, 0.0f,  ""},
        {kOsc1Morph,    "OSC1 Morph",     "OSC1",   0.0f,  1.0f, 0.45f, "%"},
        {kOsc1Unison,   "OSC1 Unison",    "OSC1",   1.0f,  7.0f, 3.0f,  "v"},
        {kOsc1Detune,   "OSC1 Detune",    "OSC1",   0.0f,  1.0f, 0.22f, "%"},
        {kOsc1Level,    "OSC1 Level",     "OSC1",   0.0f,  1.0f, 0.85f, "%"},

        {kOsc2Table,    "OSC2 Table",     "OSC2",   0.0f,  9.0f, 1.0f,  ""},
        {kOsc2Morph,    "OSC2 Morph",     "OSC2",   0.0f,  1.0f, 0.30f, "%"},
        {kOsc2Semitone, "OSC2 Semi",      "OSC2", -24.0f, 24.0f, 0.0f,  "st"},
        {kOsc2Level,    "OSC2 Level",     "OSC2",   0.0f,  1.0f, 0.35f, "%"},

        {kSubLevel,     "Sub Level",      "OSC",    0.0f,  1.0f, 0.25f, "%"},

        {kFilterType,   "Filter Mode",    "Filter", 0.0f,  2.0f, 0.0f,  ""},
        {kFilterCutoff, "Cutoff",         "Filter", 0.0f,  1.0f, 0.68f, "Hz"},
        {kFilterRes,    "Resonance",      "Filter", 0.0f,  1.0f, 0.22f, "%"},
        {kFilterEnvAmt, "Env -> Cutoff",  "Filter", -1.0f, 1.0f, 0.35f, "%"},

        {kAmpAttack,    "Amp Attack",     "Env1",   0.0f,  1.0f, 0.04f, "s"},
        {kAmpDecay,     "Amp Decay",      "Env1",   0.0f,  1.0f, 0.32f, "s"},
        {kAmpSustain,   "Amp Sustain",    "Env1",   0.0f,  1.0f, 0.72f, "%"},
        {kAmpRelease,   "Amp Release",    "Env1",   0.0f,  1.0f, 0.25f, "s"},

        {kModAttack,    "Mod Attack",     "Env2",   0.0f,  1.0f, 0.02f, "s"},
        {kModDecay,     "Mod Decay",      "Env2",   0.0f,  1.0f, 0.28f, "s"},
        {kModSustain,   "Mod Sustain",    "Env2",   0.0f,  1.0f, 0.20f, "%"},
        {kModRelease,   "Mod Release",    "Env2",   0.0f,  1.0f, 0.22f, "s"},

        {kLfoRate,      "LFO Rate",       "LFO1",   0.0f,  1.0f, 0.25f, "Hz"},
        {kLfoToMorph,   "LFO -> Morph",   "LFO1",   0.0f,  1.0f, 0.18f, "%"},
        {kLfoToCutoff,  "LFO -> Cutoff",  "LFO1",   0.0f,  1.0f, 0.08f, "%"},

        {kChorusMix,    "Chorus Mix",     "FX",     0.0f,  1.0f, 0.22f, "%"},
        {kMasterGain,   "Master",         "Global", 0.0f,  1.0f, 0.78f, "%"},
        {kPresetIndex,  "Preset",         "Global", 0.0f,  9.0f, 0.0f,  ""},

        {kOsc1Warp,     "OSC1 Warp",      "OSC1",   0.0f,  1.0f, 0.0f,  "%"},
        {kNoiseLevel,   "Noise",          "OSC",    0.0f,  1.0f, 0.0f,  "%"},
        {kFilterDrive,  "Filter Drive",   "Filter", 0.0f,  1.0f, 0.0f,  "%"},
        {kGlideTime,    "Glide",          "Global", 0.0f,  1.0f, 0.0f,  "s"},
        {kLfoShape,     "LFO Shape",      "LFO1",   0.0f,  3.0f, 0.0f,  ""},
        {kLfoToPitch,   "LFO -> Pitch",   "LFO1",   0.0f,  1.0f, 0.0f,  "%"},
        {kUnisonSpread, "Unison Width",   "OSC1",   0.0f,  1.0f, 0.75f, "%"},
        {kVoiceMode,    "Voice Mode",     "Global", 0.0f,  1.0f, 0.0f,  ""}
    };
    return kSpecs;
}

} // namespace irideswave::wavetable
