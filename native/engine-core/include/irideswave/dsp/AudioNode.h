#pragma once
#include <atomic>

#include <cstdint>
#include <string>
#include <vector>
#include "irideswave/core/Types.h"
#include "irideswave/midi/UmpEvent.h"

namespace irideswave {

struct ParameterDescriptor {
    int32_t id{0};
    std::string name;
    std::string group;
    float minValue{0.0f};
    float maxValue{1.0f};
    float defaultValue{0.5f};
    std::string unit;
};

enum class NodeKind : int32_t {
    Instrument = 0,
    AudioEffect = 1,
    MidiEffect = 2
};

/**
 * Unified processing context passed to every AudioNode in the signal chain.
 */
struct ProcessContext {
    double sampleRate{kDefaultSampleRate};
    double bpm{kDefaultBpm};
    int32_t numFrames{0};
    bool transportPlaying{false};
    double beatPosition{0.0};
    const MidiEventBuffer* midiIn{nullptr};
    MidiEventBuffer* midiOut{nullptr};
    // Detector port is read-only, valid only for this call, never summed into main input.
    const StereoBufferView* detector{nullptr};
};

/**
 * Base abstraction for every sound generator, audio effect, and plugin host slot
 * in IridesWave DAW. Designed for zero-overhead extensibility:
 *  - Built-in DSP effects (EQ, Delay, Reverb, Limiter)
 *  - Local AAP C-ABI plugins (IridesWavetable)
 *  - Out-of-process sandboxed Android Audio Plugins (AapRemoteProcessor)
 *  - Future VST3 / CLAP / Audio Clip / Sampler nodes
 */
class AudioNode {
public:
    virtual ~AudioNode() = default;

    virtual const char* getName() const noexcept = 0;
    virtual const char* getPluginId() const noexcept = 0;
    virtual NodeKind getKind() const noexcept = 0;

    virtual void prepare(double sampleRate, int32_t maxBlockFrames) = 0;

    // Control-thread guard: re-preparing an effect at an unchanged rate/size calls reset() and
    // wipes its tail (delay/reverb). A graph rebuild must not do that to untouched inserts.
    void prepareNode(double sampleRate, int32_t maxBlockFrames) {
        if (prepared_ && sampleRate == preparedRate_ && maxBlockFrames == preparedFrames_) return;
        prepare(sampleRate, maxBlockFrames);
        prepared_ = true; preparedRate_ = sampleRate; preparedFrames_ = maxBlockFrames;
    }
    bool isPrepared() const noexcept { return prepared_; }
    virtual void reset() noexcept {}
    virtual void release() {}

    /**
     * Real-time audio processing callback.
     * For Instruments: overwrites or adds synthesized stereo audio into `audio`.
     * For AudioEffects: processes `audio` in-place.
     */
    IRIDES_RT_SAFE virtual void process(StereoBufferView& audio, const ProcessContext& ctx) noexcept = 0;

    // Parameter control (thread-safe / RT-safe normalized or plain values)
    virtual int32_t getParameterCount() const noexcept { return 0; }
    virtual ParameterDescriptor getParameterDescriptor(int32_t index) const { (void)index; return {}; }
    IRIDES_RT_SAFE virtual void setParameter(int32_t paramId, float value) noexcept { (void)paramId; (void)value; }
    IRIDES_RT_SAFE virtual float getParameter(int32_t paramId) const noexcept { (void)paramId; return 0.0f; }

    // Binary state persistence (for presets & project save/load)
    virtual std::vector<uint8_t> saveState() const { return {}; }
    virtual bool loadState(const uint8_t* data, size_t size) { (void)data; (void)size; return false; }

    // Bypass & latency reporting (for future PDC)
    void setBypassed(bool bypassed) noexcept { bypassed_ = bypassed; }
    bool isBypassed() const noexcept { return bypassed_; }
    virtual bool acceptsDetector() const noexcept { return false; }
    virtual float gainReductionDb() const noexcept { return 0.f; }
    virtual int32_t getLatencySamples() const noexcept { return 0; }

protected:
    std::atomic<bool> bypassed_{false};
    bool prepared_{false};
    double preparedRate_{0.0};
    int32_t preparedFrames_{0};
};

} // namespace irideswave
