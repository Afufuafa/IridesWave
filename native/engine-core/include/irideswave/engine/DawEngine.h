#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/core/Types.h"
#include "irideswave/dsp/BuiltinFx.h"
#include "irideswave/engine/Metronome.h"
#include "irideswave/engine/Track.h"
#include "irideswave/midi/UmpEvent.h"
#include "irideswave/transport/TransportClock.h"

namespace irideswave {

/**
 * Lock-free commands sent from UI/Control thread to the real-time Audio Thread.
 */
enum class CommandType : uint8_t {
    None = 0,
    Play,
    Stop,
    SetBpm,
    SetQuantize,
    LaunchClip,
    StopTrack,
    LaunchScene,
    StopAllClips,
    RealtimeMidi,
    SetDeviceParam,
    SetMasterVolume,
    SeekBeat,
    SetLoopEnabled,
    SetLoopRange,
    SetMetronome
};

struct EngineCommand {
    CommandType type{CommandType::None};
    int32_t trackIndex{-1};
    int32_t sceneOrSlot{-1};
    int32_t paramId{-1};
    float floatValue{0.0f};
    double doubleValue{0.0};
    double doubleValue2{0.0};
    MidiEvent midiEvent{};
};

/**
 * Thread-safe telemetry snapshot polled at 30-60 Hz by the tablet Compose UI.
 */
struct EngineTelemetry {
    bool playing{false};
    double bpm{kDefaultBpm};
    double beatPosition{0.0};
    int32_t bar{1};
    int32_t beatInBar{1};
    float beatPhase{0.0f};
    bool loopEnabled{true};
    double loopStartBeat{0.0};
    double loopEndBeat{16.0};
    bool metronomeEnabled{false};
    LaunchQuantize quantize{LaunchQuantize::Bar1};
    MeterValues masterMeter{};
    float cpuLoadApprox{0.0f};
};

/**
 * Core Real-Time Ableton-Style DAW Audio Engine.
 * Zero Android dependencies: compiles & tests identically on Windows/Linux/macOS & Android NDK.
 */
class DawEngine {
public:
    DawEngine();
    ~DawEngine() = default;

    // Lifecycle (Control thread)
    IRIDES_CONTROL_THREAD void prepare(double sampleRate, int32_t maxBlockFrames);
    IRIDES_CONTROL_THREAD void reset();

    // Track & Clip setup (Control thread)
    IRIDES_CONTROL_THREAD int32_t addTrack(const std::string& name, uint32_t colorArgb = 0xFF38BDF8u);
    IRIDES_CONTROL_THREAD bool removeTrack(int32_t trackIndex);
    IRIDES_CONTROL_THREAD void clearTracks();
    int32_t getTrackCount() const noexcept { return trackCount_.load(std::memory_order_acquire); }
    Track* getTrack(int32_t trackIndex) noexcept;
    const Track* getTrack(int32_t trackIndex) const noexcept;

    // Lock-free Control API (Safe to call from UI / Kotlin / MIDI callback thread at any time)
    bool play() noexcept;
    bool stop() noexcept;
    bool setBpm(double bpm) noexcept;
    bool setGlobalQuantize(LaunchQuantize q) noexcept;
    bool launchClip(int32_t trackIndex, int32_t sceneIndex) noexcept;
    bool stopTrack(int32_t trackIndex) noexcept;
    bool launchScene(int32_t sceneIndex) noexcept;
    bool stopAllClips() noexcept;
    bool sendRealtimeMidi(int32_t trackIndex, const MidiEvent& ev) noexcept;
    bool setDeviceParameter(int32_t trackIndex, int32_t deviceSlot, int32_t paramId, float value) noexcept;
    bool setMasterVolume(float linearGain) noexcept;
    bool seekToBeat(double beat) noexcept;
    bool setLoopEnabled(bool enabled) noexcept;
    bool setLoopRange(double startBeat, double endBeat) noexcept;
    bool setMetronomeEnabled(bool enabled) noexcept;
    void setMetronomeSoundType(int32_t soundType) noexcept { metronome_.setSoundType(soundType); }

    // Direct Return Bus FX access (Return A = Delay, Return B = Reverb by default)
    AudioNode* getReturnFx(int32_t returnIndex) noexcept;

    /**
     * Real-time audio rendering entry point (invoked by Oboe callback or offline renderer).
     * Renders `numFrames` of interleaved stereo float audio into `outInterleavedStereo`.
     */
    IRIDES_RT_SAFE void renderInterleaved(float* outInterleavedStereo, int32_t numFrames) noexcept;

    /**
     * Planar stereo rendering entry point.
     */
    IRIDES_RT_SAFE void renderPlanar(float* outLeft, float* outRight, int32_t numFrames) noexcept;

    // UI Telemetry polling (lock-free)
    EngineTelemetry getTelemetry() const noexcept;
    ClipPlayState getClipState(int32_t trackIndex, int32_t sceneIndex) const noexcept;
    float getTrackClipPhase(int32_t trackIndex) const noexcept;
    MeterValues getTrackMeter(int32_t trackIndex) const noexcept;

private:
    IRIDES_RT_SAFE void drainCommands() noexcept;

    double sampleRate_{kDefaultSampleRate};
    int32_t maxBlockFrames_{kMaxBlockFrames};

    TransportClock transport_;
    std::atomic<LaunchQuantize> globalQuantize_{LaunchQuantize::Bar1};
    std::atomic<float> masterVolume_{0.90f};

    std::array<std::unique_ptr<Track>, kMaxTracks> tracks_{};
    std::atomic<int32_t> trackCount_{0};
    std::atomic<bool> audioMutedForReconfig_{false};
    std::atomic<int32_t> activeRenderCallbacks_{0};

    // Return buses (Return A: Tempo Delay, Return B: Hall Reverb)
    std::array<StereoBuffer, kMaxReturnBuses> returnBuffers_{};
    std::array<std::unique_ptr<AudioNode>, kMaxReturnBuses> returnFx_{};
    std::array<float, kMaxReturnBuses> returnGains_{0.75f, 0.70f};

    // Master bus scratch & limiter
    StereoBuffer masterBuffer_;
    MasterLimiter masterLimiter_;
    Metronome metronome_;
    bool transportDiscontinuity_{false};

    // Per-block live MIDI buckets (filled while draining RealtimeMidi commands)
    std::array<MidiEventBuffer, kMaxTracks> liveMidiPerTrack_{};

    // Lock-free UI -> Audio command queue
    LockFreeRingBuffer<EngineCommand, 512> commandQueue_;

    // Published atomic telemetry
    std::atomic<bool> telPlaying_{false};
    std::atomic<double> telBpm_{kDefaultBpm};
    std::atomic<double> telBeatPos_{0.0};
    std::atomic<int32_t> telBar_{1};
    std::atomic<int32_t> telBeatInBar_{1};
    std::atomic<float> telBeatPhase_{0.0f};
    std::atomic<bool> telLoopEnabled_{true};
    std::atomic<double> telLoopStart_{0.0};
    std::atomic<double> telLoopEnd_{16.0};
    std::atomic<bool> telMetronome_{false};
    std::atomic<float> telMasterPeakL_{0.0f};
    std::atomic<float> telMasterPeakR_{0.0f};
    std::atomic<float> telMasterRmsL_{0.0f};
    std::atomic<float> telMasterRmsR_{0.0f};
    std::atomic<float> telCpuLoadPercent_{0.0f};
    float smoothedCpuLoad_{0.0f};
};

} // namespace irideswave
