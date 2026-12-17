#include "irideswave/dsp/SoundFontNode.h"

#include <algorithm>
#include <cmath>
#include <map>
#include <mutex>
#if defined(__ANDROID__)
#include <malloc.h>
#endif

#if defined(__clang__) || defined(__GNUC__)
#pragma GCC diagnostic push
#pragma GCC diagnostic ignored "-Wunused-function"
#pragma GCC diagnostic ignored "-Wsign-compare"
#pragma GCC diagnostic ignored "-Wmissing-field-initializers"
#if defined(__clang__)
#pragma clang diagnostic ignored "-Wnull-pointer-subtraction"
#endif
#endif

#define TSF_INT16_SAMPLES
#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"

#if defined(__clang__) || defined(__GNUC__)
#pragma GCC diagnostic pop
#endif

namespace irideswave {

namespace {
std::mutex g_sf2Mutex;
// Slot 0 is the bundled GeneralUser GS bank; 1..SoundFontBankPool::kMaxSlots-1 hold user imports.
std::map<int, tsf*> g_banks;
std::map<int, std::string> g_bankPaths;
std::map<int, int> g_slotClones;   // live tsf clones per slot
std::map<tsf*, int> g_cloneSlot;   // clone -> slot, so releaseClone can decrement
int32_t g_liveCloneCount = 0;

void purgeNativeHeapIfSupported() noexcept {
#if defined(__ANDROID__) && defined(M_PURGE)
    mallopt(M_PURGE, 0);
#endif
}
} // namespace

bool SoundFontBankPool::loadDefaultBank(const std::string& sf2FilePath) {
    return loadBankAt(0, sf2FilePath);
}

bool SoundFontBankPool::loadBankAt(int slot, const std::string& sf2FilePath) {
    if (sf2FilePath.empty() || slot < 0 || slot >= kMaxSlots) return false;
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto existing = g_banks.find(slot);
    if (existing != g_banks.end()) {
        // A slot is bound to one file for the whole session: replacing it would free samples that
        // live tsf copies still point at.
        return g_bankPaths.find(slot) != g_bankPaths.end() && g_bankPaths[slot] == sf2FilePath;
    }
    tsf* loaded = tsf_load_filename(sf2FilePath.c_str());
    if (!loaded) {
        return false;
    }
    g_banks[slot] = loaded;
    g_bankPaths[slot] = sf2FilePath;
    return true;
}

bool SoundFontBankPool::isLoaded() noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    return !g_banks.empty();
}

bool SoundFontBankPool::isSlotLoaded(int slot) noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    return g_banks.find(slot) != g_banks.end();
}

std::string SoundFontBankPool::loadedPath() {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto it = g_bankPaths.find(0);
    return it == g_bankPaths.end() ? std::string() : it->second;
}

std::string SoundFontBankPool::slotPath(int slot) {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto it = g_bankPaths.find(slot);
    return it == g_bankPaths.end() ? std::string() : it->second;
}

tsf* SoundFontBankPool::cloneDefaultBank() noexcept {
    return cloneBankAt(0);
}

tsf* SoundFontBankPool::cloneBankAt(int slot) noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto it = g_banks.find(slot);
    if (it == g_banks.end() || it->second == nullptr) return nullptr;
    tsf* copy = tsf_copy(it->second);
    if (copy) {
        ++g_liveCloneCount;
        ++g_slotClones[slot];
        g_cloneSlot[copy] = slot;
    }
    return copy;
}

void SoundFontBankPool::releaseClone(tsf* clone) noexcept {
    if (!clone) return;
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto slotIt = g_cloneSlot.find(clone);
    if (slotIt != g_cloneSlot.end()) {
        auto countIt = g_slotClones.find(slotIt->second);
        if (countIt != g_slotClones.end() && countIt->second > 0) --countIt->second;
        g_cloneSlot.erase(slotIt);
    }
    tsf_close(clone);
    if (g_liveCloneCount > 0) {
        --g_liveCloneCount;
    }
}

bool SoundFontBankPool::isSlotInUse(int slot) noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    auto it = g_slotClones.find(slot);
    return it != g_slotClones.end() && it->second > 0;
}

bool SoundFontBankPool::unloadBankAt(int slot) noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    if (slot <= 0 || slot >= kMaxSlots) return false;  // slot 0 is the bundled bank
    auto clones = g_slotClones.find(slot);
    if (clones != g_slotClones.end() && clones->second > 0) return false;
    auto bank = g_banks.find(slot);
    if (bank == g_banks.end() || bank->second == nullptr) return false;
    tsf_close(bank->second);
    g_banks.erase(bank);
    g_bankPaths.erase(slot);
    g_slotClones.erase(slot);
    purgeNativeHeapIfSupported();
    return true;
}

bool SoundFontBankPool::unloadIfUnused() noexcept {
    std::lock_guard<std::mutex> lock(g_sf2Mutex);
    if (g_liveCloneCount > 0 || g_banks.empty()) {
        return false;
    }
    for (auto& entry : g_banks) {
        if (entry.second) tsf_close(entry.second);
    }
    g_banks.clear();
    g_bankPaths.clear();
    g_slotClones.clear();
    g_cloneSlot.clear();
    purgeNativeHeapIfSupported();
    return true;
}

// ============================================================================
// SoundFontNode
// ============================================================================

SoundFontNode::SoundFontNode() {
    interleavedScratch_.resize(2048, 0.0f);
    ensureInstance();
}

SoundFontNode::~SoundFontNode() {
    if (inst_) {
        SoundFontBankPool::releaseClone(inst_);
        inst_ = nullptr;
    }
}

void SoundFontNode::ensureInstance() noexcept {
    const int32_t wantSlot = std::clamp(static_cast<int32_t>(std::lround(bankSlot_.load(std::memory_order_relaxed))),
                                        0, SoundFontBankPool::kMaxSlots - 1);
    if (inst_ && wantSlot == appliedSlot_) return;
    if (inst_) {
        SoundFontBankPool::releaseClone(inst_);
        inst_ = nullptr;
    }
    appliedSlot_ = wantSlot;
    inst_ = SoundFontBankPool::cloneBankAt(wantSlot);
    if (!inst_ && wantSlot != 0) {
        // The imported bank is not registered (yet): fall back to the bundled bank so the track
        // still makes sound instead of going silent.
        appliedSlot_ = 0;
        inst_ = SoundFontBankPool::cloneBankAt(0);
    }
    if (inst_) {
        tsf_set_output(inst_, TSF_STEREO_INTERLEAVED, static_cast<int>(sampleRate_), -2.0f);
        tsf_set_max_voices(inst_, 64);
        tsf_channel_set_volume(inst_, 0, 1.0f);
        tsf_channel_set_pan(inst_, 0, 0.5f);
        appliedBank_ = -1;
        appliedProgram_ = -1;
        applyPresetIfChanged();
    }
}

void SoundFontNode::applyPresetIfChanged() noexcept {
    if (!inst_) return;
    const int32_t b = (bank_.load(std::memory_order_relaxed) >= 64.0f) ? 128 : 0;
    const int32_t p = std::clamp(static_cast<int32_t>(std::lround(program_.load(std::memory_order_relaxed))), 0, 127);
    if (b == appliedBank_ && p == appliedProgram_) return;

    appliedBank_ = b;
    appliedProgram_ = p;
    const int isDrums = (b == 128) ? 1 : 0;
    tsf_channel_set_bank_preset(inst_, 0, b, p);
    if (tsf_get_presetindex(inst_, b, p) < 0) {
        // Fallback safely to bank 0 or standard drum kit 0 if bank/program missing
        tsf_channel_set_presetnumber(inst_, 0, isDrums ? 0 : p, isDrums);
    }
}

void SoundFontNode::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::max(maxBlockFrames, 256);
    const size_t needed = static_cast<size_t>(std::max(maxBlockFrames_, 1024)) * 2u;
    if (interleavedScratch_.size() < needed) {
        interleavedScratch_.assign(needed, 0.0f);
    }
    ensureInstance();
    if (inst_) {
        tsf_set_output(inst_, TSF_STEREO_INTERLEAVED, static_cast<int>(sampleRate_), -2.0f);
        tsf_set_max_voices(inst_, 64);
    }
    reset();
}

void SoundFontNode::reset() noexcept {
    if (inst_) {
        tsf_reset(inst_);
        tsf_channel_set_volume(inst_, 0, 1.0f);
        tsf_channel_set_pan(inst_, 0, 0.5f);
        appliedBank_ = -1;
        appliedProgram_ = -1;
        applyPresetIfChanged();
    }
    lpStateL_ = 0.0f;
    lpStateR_ = 0.0f;
    swellEnv_ = 1.0f;
    heldNotes_ = 0;
    channelPressure_ = 0.0f;
    modWheel_ = 0.0f;
    brightnessCc_ = 0.0f;
    vibPhase_ = 0.0;
}

void SoundFontNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    ensureInstance();
    if (!inst_) return;
    applyPresetIfChanged();

    const int32_t numFrames = audio.numFrames;
    if (numFrames <= 0) return;

    const int32_t maxScratchFrames = static_cast<int32_t>(interleavedScratch_.size() / 2u);
    const double sr = (ctx.sampleRate > 8000.0) ? ctx.sampleRate : sampleRate_;
    const float bright = std::clamp(brightness_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float atkParam = std::clamp(attack_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float width = std::clamp(width_.load(std::memory_order_relaxed), 0.0f, 1.0f);
    const float gainParam = std::clamp(gain_.load(std::memory_order_relaxed), 0.0f, 1.0f);

    // Post-sampler 1-pole warmth/brightness filter (bypassed near 1.0 for sparkling highs)
    const float exprBright = std::max(channelPressure_, brightnessCc_);
    const float effBright = std::clamp(bright * (0.78f + 0.22f * (1.0f - exprBright)) + exprBright * 0.35f, 0.0f, 1.0f);
    const float cutoffHz = 850.0f * std::pow(22.0f, effBright);
    const float lpAlpha = (effBright >= 0.96f)
        ? 1.0f
        : std::clamp(1.0f - std::exp(-6.2831853f * cutoffHz / static_cast<float>(sr)), 0.02f, 1.0f);
    const float widthScale = width * 2.0f; // 0.5 -> 1.0 natural stereo
    const float outGain = (0.45f + gainParam * 1.45f) * (1.0f + channelPressure_ * 0.28f);
    const float swellStep = (atkParam > 0.015f)
        ? static_cast<float>(1.0 / (sr * (0.012 + atkParam * atkParam * 1.25)))
        : 1.0f;

    const int32_t evCount = ctx.midiIn ? ctx.midiIn->count : 0;
    int32_t evIdx = 0;
    int32_t cursor = 0;

    while (cursor < numFrames) {
        // Dispatch all MIDI events at or before current sample cursor
        while (evIdx < evCount && ctx.midiIn->events[evIdx].sampleOffset <= cursor) {
            const auto& ev = ctx.midiIn->events[evIdx++];
            if (ev.kind == UmpMessageKind::NoteOn && ev.value > 0.0f) {
                const float vel = std::clamp(ev.value, 0.02f, 1.0f);
                if (heldNotes_ == 0 && atkParam > 0.015f) {
                    swellEnv_ = 0.0f;
                }
                ++heldNotes_;
                tsf_channel_note_on(inst_, 0, ev.noteOrCc, vel);
            } else if (ev.kind == UmpMessageKind::NoteOff || (ev.kind == UmpMessageKind::NoteOn && ev.value <= 0.0f)) {
                heldNotes_ = std::max(0, heldNotes_ - 1);
                tsf_channel_note_off(inst_, 0, ev.noteOrCc);
            } else if (ev.kind == UmpMessageKind::PitchBend) {
                const int pw = std::clamp(static_cast<int>(8192.0f + ev.value * 8191.0f), 0, 16383);
                tsf_channel_set_pitchwheel(inst_, 0, pw);
            } else if (ev.kind == UmpMessageKind::ChannelPressure || ev.kind == UmpMessageKind::PolyAftertouch) {
                channelPressure_ = std::clamp(ev.value, 0.0f, 1.0f);
                const int exprVal = std::clamp(static_cast<int>(std::lround((0.82f + 0.18f * channelPressure_) * 127.0f)), 0, 127);
                tsf_channel_midi_control(inst_, 0, 11, exprVal);
            } else if (ev.kind == UmpMessageKind::ControlChange) {
                const int cc = static_cast<int>(ev.noteOrCc);
                if (cc == 1) {
                    modWheel_ = std::clamp(ev.value, 0.0f, 1.0f);
                } else if (cc == 74) {
                    brightnessCc_ = std::clamp(ev.value, 0.0f, 1.0f);
                } else if (cc == 64 || cc == 66 || cc == 67 || cc == 120 || cc == 123) {
                    const int ccVal = std::clamp(static_cast<int>(std::lround(ev.value * 127.0f)), 0, 127);
                    tsf_channel_midi_control(inst_, 0, cc, ccVal);
                    if (cc == 120 || cc == 123) {
                        channelPressure_ = 0.0f;
                        modWheel_ = 0.0f;
                        brightnessCc_ = 0.0f;
                    }
                }
            }
        }

        int32_t nextEventFrame = numFrames;
        if (evIdx < evCount) {
            nextEventFrame = std::clamp(ctx.midiIn->events[evIdx].sampleOffset, cursor, numFrames);
        }
        int32_t chunk = std::min(nextEventFrame - cursor, maxScratchFrames);
        if (chunk <= 0) {
            if (evIdx < evCount) continue;
            break;
        }

        tsf_render_float(inst_, interleavedScratch_.data(), chunk, 0);

        for (int32_t i = 0; i < chunk; ++i) {
            float l = interleavedScratch_[i * 2];
            float r = interleavedScratch_[i * 2 + 1];

            if (lpAlpha < 0.999f) {
                lpStateL_ += lpAlpha * (l - lpStateL_);
                lpStateR_ += lpAlpha * (r - lpStateR_);
                l = lpStateL_;
                r = lpStateR_;
            }

            if (swellStep < 1.0f) {
                swellEnv_ = std::min(1.0f, swellEnv_ + swellStep);
                l *= swellEnv_;
                r *= swellEnv_;
            }

            const float mid = 0.5f * (l + r);
            const float side = 0.5f * (l - r) * widthScale;
            const float finL = std::tanh((mid + side) * outGain);
            const float finR = std::tanh((mid - side) * outGain);

            audio.left[cursor + i] += finL;
            audio.right[cursor + i] += finR;
        }

        cursor += chunk;
    }
}

ParameterDescriptor SoundFontNode::getParameterDescriptor(int32_t index) const {
    switch (index) {
        case 0: return {0, "Bank", "SF2", 0.0f, 128.0f, 0.0f, ""};
        case 1: return {1, "Program", "SF2", 0.0f, 127.0f, 0.0f, ""};
        case 2: return {2, "Bright", "SF2", 0.0f, 1.0f, 0.84f, "%"};
        case 3: return {3, "Attack", "SF2", 0.0f, 1.0f, 0.0f, "s"};
        case 4: return {4, "Width", "SF2", 0.0f, 1.0f, 0.55f, "%"};
        case 6: return {6, "Bank Slot", "SF2", 0.0f, static_cast<float>(SoundFontBankPool::kMaxSlots - 1), 0.0f, ""};
        default: return {5, "Gain", "SF2", 0.0f, 1.0f, 0.78f, "%"};
    }
}

void SoundFontNode::setParameter(int32_t paramId, float value) noexcept {
    switch (paramId) {
        case 0: bank_.store(value, std::memory_order_relaxed); break;
        case 1: program_.store(std::clamp(value, 0.0f, 127.0f), std::memory_order_relaxed); break;
        case 2: brightness_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case 3: attack_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case 4: width_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case 5: gain_.store(std::clamp(value, 0.0f, 1.0f), std::memory_order_relaxed); break;
        case 6: bankSlot_.store(std::clamp(std::round(value), 0.0f, static_cast<float>(SoundFontBankPool::kMaxSlots - 1)), std::memory_order_relaxed); break;
        default: break;
    }
}

float SoundFontNode::getParameter(int32_t paramId) const noexcept {
    switch (paramId) {
        case 0: return bank_.load(std::memory_order_relaxed);
        case 1: return program_.load(std::memory_order_relaxed);
        case 2: return brightness_.load(std::memory_order_relaxed);
        case 3: return attack_.load(std::memory_order_relaxed);
        case 4: return width_.load(std::memory_order_relaxed);
        case 5: return gain_.load(std::memory_order_relaxed);
        default: return 0.0f;
    }
}

} // namespace irideswave
