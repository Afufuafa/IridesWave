#pragma once

#include "irideswave/dsp/AudioNode.h"
#include <atomic>
#include <memory>
#include <string>
#include <vector>

struct tsf;

namespace irideswave {

/**
 * Process-wide immutable SoundFont2 (.sf2) sample bank pool backed by TinySoundFont (MIT).
 * Loads the ~31 MB GeneralUser-GS.sf2 sample PCM data ONCE into memory and hands out
 * lightweight voice-independent tsf_copy() clones to every track & offline render engine.
 */
class SoundFontBankPool {
public:
    static bool loadDefaultBank(const std::string& sf2FilePath);
    /** Loads a user-imported .sf2 into [slot] (1..kMaxSlots-1). Slot 0 is the bundled bank. */
    static bool loadBankAt(int slot, const std::string& sf2FilePath);
    static bool isLoaded() noexcept;
    static bool isSlotLoaded(int slot) noexcept;
    static std::string loadedPath();
    static std::string slotPath(int slot);
    static tsf* cloneDefaultBank() noexcept;
    static tsf* cloneBankAt(int slot) noexcept;
    static void releaseClone(tsf* clone) noexcept;
    static bool unloadIfUnused() noexcept;
    /** Frees a slot whose banks are no longer cloned by any node (used by the LRU evictor). */
    static bool unloadBankAt(int slot) noexcept;
    static bool isSlotInUse(int slot) noexcept;
    static constexpr int kMaxSlots = 64;
};

/**
 * Real Multi-Sampled SoundFont2 Instrument AudioNode (RT-safe).
 * Parameters:
 *   0 = Bank (0 = GM/GS Melodic, 128 = Percussion Drum Kits)
 *   1 = Program (0..127 GM/GS Instrument Program)
 *   2 = Brightness (0..1 post-sampler 1-pole warmth/air LP filter)
 *   3 = Attack (0..1 optional swell envelope; 0 = natural instant transient)
 *   4 = Width (0..1 stereo M/S width; 0.5 = natural stereo)
 *   5 = Gain (0..1 output presence trim)
 *   6 = Bank Slot (0 = bundled GeneralUser GS, 1..15 = user-imported .sf2 files; hidden from the UI)
 */
class SoundFontNode final : public AudioNode {
public:
    SoundFontNode();
    ~SoundFontNode() override;

    const char* getName() const noexcept override { return "Irides Real Sampler (SF2)"; }
    const char* getPluginId() const noexcept override { return "urn:irideswave:instrument:soundfont-sampler"; }
    NodeKind getKind() const noexcept override { return NodeKind::Instrument; }

    void prepare(double sampleRate, int32_t maxBlockFrames) override;
    void reset() noexcept override;
    IRIDES_RT_SAFE void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept override;

    int32_t getParameterCount() const noexcept override { return 7; }
    ParameterDescriptor getParameterDescriptor(int32_t index) const override;
    IRIDES_RT_SAFE void setParameter(int32_t paramId, float value) noexcept override;
    IRIDES_RT_SAFE float getParameter(int32_t paramId) const noexcept override;

private:
    void ensureInstance() noexcept;
    void applyPresetIfChanged() noexcept;

    tsf* inst_ = nullptr;
    double sampleRate_ = kDefaultSampleRate;
    int32_t maxBlockFrames_ = 512;
    std::vector<float> interleavedScratch_;

    std::atomic<float> bank_{0.0f};
    std::atomic<float> program_{0.0f};
    std::atomic<float> brightness_{0.82f};
    std::atomic<float> attack_{0.0f};
    std::atomic<float> width_{0.55f};
    std::atomic<float> gain_{0.78f};
    std::atomic<float> bankSlot_{0.0f};

    int32_t appliedBank_ = -1;
    int32_t appliedProgram_ = -1;
    int32_t appliedSlot_ = -1;

    float lpStateL_ = 0.0f;
    float lpStateR_ = 0.0f;
    float swellEnv_ = 1.0f;
    int32_t heldNotes_ = 0;
    float channelPressure_ = 0.0f;
    float modWheel_ = 0.0f;
    float brightnessCc_ = 0.0f;
    double vibPhase_ = 0.0;
};

} // namespace irideswave
