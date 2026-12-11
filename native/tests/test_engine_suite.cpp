#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <iostream>
#include <memory>
#include <thread>
#include <vector>

#include "irideswave/core/DeferredReclaimer.h"
#include "irideswave/core/LockFreeRingBuffer.h"
#include "irideswave/dsp/BuiltinFx.h"
#include "irideswave/engine/DawEngine.h"
#include "irideswave/engine/WavWriter.h"
#include "irideswave/midi/UmpEvent.h"
#include "irideswave/transport/TransportClock.h"
#include "irideswave/wavetable/AapPluginAbi.h"
#include "irideswave/wavetable/LocalAapNode.h"
#include "irideswave/wavetable/WavetableSynth.h"

using namespace irideswave;
using namespace irideswave::wavetable;

static int gFailures = 0;

#define EXPECT_TRUE(cond) do { \
    if (!(cond)) { \
        std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__ << " -> " #cond << "\n"; \
        ++gFailures; \
    } \
} while (0)

#define EXPECT_NEAR(a, b, eps) do { \
    if (std::fabs((a) - (b)) > (eps)) { \
        std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__ << " -> " << (a) << " vs " << (b) << "\n"; \
        ++gFailures; \
    } \
} while (0)

// 1. Lock-free SPSC RingBuffer FIFO & capacity test
static void testLockFreeRingBuffer() {
    LockFreeRingBuffer<int32_t, 8> rb;
    EXPECT_TRUE(rb.empty());
    for (int32_t i = 0; i < 7; ++i) {
        EXPECT_TRUE(rb.push(i * 10));
    }
    EXPECT_TRUE(!rb.push(999)); // Full (Capacity - 1 usable)

    for (int32_t i = 0; i < 7; ++i) {
        int32_t v = -1;
        EXPECT_TRUE(rb.pop(v));
        EXPECT_TRUE(v == i * 10);
    }
    EXPECT_TRUE(rb.empty());
    std::cout << "[PASS] LockFreeRingBuffer\n";
}

// 2. MIDI 2.0 UMP roundtrip (NoteOn, NoteOff, CC, PitchBend, Assignable Controller Param)
static void testMidi2UmpRoundtrip() {
    MidiEventBuffer buf;
    buf.push(MidiEvent::noteOn(0, 2, 64, 0.85f));
    buf.push(MidiEvent::noteOff(12, 2, 64, 0.0f));
    buf.push(MidiEvent::cc(24, 1, 74, 0.6f));
    buf.push(MidiEvent::pitchBend(32, 0, -0.5f));
    buf.push(MidiEvent::param(40, kFilterCutoff, 0.73f));
    buf.push(MidiEvent::polyAftertouch(44, 0, 60, 0.8f));
    buf.push(MidiEvent::channelPressure(48, 0, 0.65f));

    uint32_t words[32]{};
    const int32_t wordCount = buf.encodeToUmp(words, 32);
    EXPECT_TRUE(wordCount == 14);

    int32_t idx = 0;
    MidiEvent decoded[7];
    for (int i = 0; i < 7; ++i) {
        EXPECT_TRUE(MidiEvent::fromUmp(words, wordCount, idx, 0, decoded[i]));
    }
    EXPECT_TRUE(decoded[0].kind == UmpMessageKind::NoteOn && decoded[0].noteOrCc == 64 && decoded[0].channel == 2);
    EXPECT_NEAR(decoded[0].value, 0.85f, 0.001f);
    EXPECT_TRUE(decoded[1].kind == UmpMessageKind::NoteOff && decoded[1].noteOrCc == 64);
    EXPECT_TRUE(decoded[2].kind == UmpMessageKind::ControlChange && decoded[2].noteOrCc == 74);
    EXPECT_NEAR(decoded[2].value, 0.6f, 0.001f);
    EXPECT_TRUE(decoded[3].kind == UmpMessageKind::PitchBend);
    EXPECT_NEAR(decoded[3].value, -0.5f, 0.001f);
    EXPECT_TRUE(decoded[4].kind == UmpMessageKind::ParamChange && decoded[4].paramId == kFilterCutoff);
    EXPECT_NEAR(decoded[4].value, 0.73f, 0.001f);
    EXPECT_TRUE(decoded[5].kind == UmpMessageKind::PolyAftertouch && decoded[5].noteOrCc == 60);
    EXPECT_NEAR(decoded[5].value, 0.8f, 0.001f);
    EXPECT_TRUE(decoded[6].kind == UmpMessageKind::ChannelPressure);
    EXPECT_NEAR(decoded[6].value, 0.65f, 0.001f);

    std::cout << "[PASS] Midi2UmpRoundtrip\n";
}

// 3. TransportClock & Ableton 1-Bar Quantize boundary detection
static void testTransportQuantization() {
    TransportClock clock;
    clock.prepare(48000.0);
    clock.setBpm(120.0); // 2 beats/sec -> 24000 samples per beat -> 96000 samples per bar
    clock.setPlaying(true);

    // Advance 3.99 beats (95760 samples)
    for (int i = 0; i < 374; ++i) {
        (void)clock.beginBlock(256);
        clock.endBlock(256);
    }
    // Now at 95744 samples -> 3.98933 beats. Next 512-sample block crosses beat 4.0 (Bar 2!)
    const auto snap = clock.beginBlock(512);
    int32_t sampleOff = -1;
    double boundaryBeat = -1.0;
    const bool hit = clock.findQuantizeBoundaryInBlock(
        snap.beatPosition, snap.blockEndBeat, 512, LaunchQuantize::Bar1, sampleOff, boundaryBeat);

    EXPECT_TRUE(hit);
    EXPECT_NEAR(boundaryBeat, 4.0, 1e-6);
    EXPECT_TRUE(sampleOff == 256); // 96000 - 95744 == 256 exact!
    std::cout << "[PASS] TransportQuantization (exact bar boundary sampleOff=" << sampleOff << ")\n";
}

// 4. IridesWavetable AAP v0.12.2 C-ABI lifecycle + LocalAapNode + State Save/Restore
static void testIridesWavetableAapAbi() {
    AndroidAudioPluginFactory* factory = GetAndroidAudioPluginFactory();
    EXPECT_TRUE(factory != nullptr);

    auto aapNode = std::make_shared<LocalAapNode>(
        factory, WavetableSynth::kPluginId, "IridesWavetable AAP", NodeKind::Instrument);
    EXPECT_TRUE(aapNode->isValid());
    EXPECT_TRUE(aapNode->getParameterCount() == kParamCount);

    aapNode->prepare(48000.0, 256);
    aapNode->setParameter(kPresetIndex, static_cast<float>(FactoryPreset::SupersawLead));
    aapNode->setParameter(kFilterCutoff, 0.80f);

    // Render 8 blocks with a C4 chord through genuine AAP process() + MIDI 2.0 UMP
    StereoBuffer buf;
    MidiEventBuffer midi;
    midi.push(MidiEvent::noteOn(0, 0, 60, 0.9f));
    midi.push(MidiEvent::noteOn(0, 0, 64, 0.85f));
    midi.push(MidiEvent::noteOn(0, 0, 67, 0.85f));

    double energy = 0.0;
    bool allFinite = true;
    for (int block = 0; block < 16; ++block) {
        auto view = buf.view(256);
        view.clear();
        ProcessContext ctx;
        ctx.sampleRate = 48000.0;
        ctx.numFrames = 256;
        ctx.midiIn = (block == 0) ? &midi : nullptr;
        aapNode->process(view, ctx);

        for (int i = 0; i < 256; ++i) {
            if (!std::isfinite(view.left[i]) || !std::isfinite(view.right[i])) allFinite = false;
            energy += view.left[i] * view.left[i] + view.right[i] * view.right[i];
        }
    }

    EXPECT_TRUE(allFinite);
    EXPECT_TRUE(energy > 1.0);

    // Test AAP State extension save & restore roundtrip
    const auto saved = aapNode->saveState();
    EXPECT_TRUE(saved.size() > 16);
    EXPECT_TRUE(aapNode->loadState(saved.data(), saved.size()));

    std::cout << "[PASS] IridesWavetableAapAbi (energy=" << energy << ", stateBytes=" << saved.size() << ")\n";
}

// 5. Full End-to-End 4-Track Ableton Session View Render (with quantized Scene 0 -> Scene 1 switch!)
static void testEndToEndAbletonSessionRender() {
    constexpr int32_t kSr = 48000;
    constexpr int32_t kBlock = 256;
    constexpr double kBpm = 124.0;
    constexpr int32_t kTotalBars = 4;
    const double seconds = (60.0 / kBpm) * 4.0 * kTotalBars;
    const int32_t totalFrames = static_cast<int32_t>(seconds * kSr);

    DawEngine engine;
    engine.prepare(static_cast<double>(kSr), kBlock);
    engine.setBpm(kBpm);
    engine.setGlobalQuantize(LaunchQuantize::Bar1);

    // Track 0: Deep Sub Bass (Direct WavetableSynth)
    const int32_t tBass = engine.addTrack("Sub Bass", 0xFFEF4444u);
    auto bassSynth = std::make_shared<WavetableSynth>();
    bassSynth->loadFactoryPreset(FactoryPreset::DeepSubBass);
    engine.getTrack(tBass)->setDevice(0, bassSynth);
    engine.getTrack(tBass)->setVolume(0.92f);
    engine.getTrack(tBass)->setSendLevel(0, 0.08f);

    // Track 1: Supersaw Chords (Loaded via genuine AAP v0.12.2 C-ABI LocalAapNode!)
    const int32_t tChords = engine.addTrack("Vital Chords (AAP)", 0xFF38BDF8u);
    auto chordsAap = std::make_shared<LocalAapNode>(
        GetAndroidAudioPluginFactory(), WavetableSynth::kPluginId, "IridesWavetable AAP", NodeKind::Instrument);
    engine.getTrack(tChords)->setDevice(0, chordsAap);
    engine.getTrack(tChords)->setVolume(0.75f);
    engine.getTrack(tChords)->setSendLevel(1, 0.38f); // Hall Reverb send
    engine.setDeviceParameter(tChords, 0, kPresetIndex, static_cast<float>(FactoryPreset::FormantPad));

    // Track 2: Glass Pluck Arp (with inline Delay + Reverb send)
    const int32_t tPluck = engine.addTrack("Glass Arp", 0xFF34D399u);
    auto pluckSynth = std::make_shared<WavetableSynth>();
    pluckSynth->loadFactoryPreset(FactoryPreset::GlassPluck);
    engine.getTrack(tPluck)->setDevice(0, pluckSynth);
    engine.getTrack(tPluck)->setVolume(0.78f);
    engine.getTrack(tPluck)->setPan(0.22f);
    engine.getTrack(tPluck)->setSendLevel(0, 0.42f); // Dotted-8th Delay send
    engine.getTrack(tPluck)->setSendLevel(1, 0.25f);

    // Build Scene 0 (Intro groove: Am -> F)
    auto bassClip0 = std::make_shared<MidiClip>();
    bassClip0->name = "Bass Intro";
    bassClip0->loopLengthBeats = 4.0;
    bassClip0->notes = {
        {33, 0.0, 0.75, 0.95f, 0}, {33, 1.0, 0.75, 0.85f, 0},
        {33, 2.0, 0.75, 0.90f, 0}, {36, 3.0, 0.75, 0.88f, 0}
    };
    engine.getTrack(tBass)->launcher().setClip(0, bassClip0);

    auto chordClip0 = std::make_shared<MidiClip>();
    chordClip0->name = "Am9 Pad";
    chordClip0->loopLengthBeats = 8.0;
    chordClip0->notes = {
        {57, 0.0, 3.8, 0.75f, 0}, {60, 0.0, 3.8, 0.75f, 0}, {64, 0.0, 3.8, 0.75f, 0}, {71, 0.0, 3.8, 0.70f, 0},
        {53, 4.0, 3.8, 0.75f, 0}, {57, 4.0, 3.8, 0.75f, 0}, {60, 4.0, 3.8, 0.75f, 0}, {64, 4.0, 3.8, 0.70f, 0}
    };
    engine.getTrack(tChords)->launcher().setClip(0, chordClip0);

    auto pluckClip0 = std::make_shared<MidiClip>();
    pluckClip0->name = "Arp A";
    pluckClip0->loopLengthBeats = 4.0;
    const int arpNotes0[8] = {69, 72, 76, 79, 76, 72, 69, 64};
    for (int i = 0; i < 8; ++i) {
        pluckClip0->notes.push_back({arpNotes0[i], i * 0.5, 0.35, 0.82f, 0});
    }
    engine.getTrack(tPluck)->launcher().setClip(0, pluckClip0);

    // Build Scene 1 (Drop variation queued mid-bar and launched quantized at Bar 3!)
    auto bassClip1 = std::make_shared<MidiClip>();
    bassClip1->name = "Bass Drop";
    bassClip1->loopLengthBeats = 4.0;
    bassClip1->notes = {
        {38, 0.0, 0.45, 1.0f, 0}, {38, 0.5, 0.45, 0.85f, 0}, {41, 1.5, 0.45, 0.90f, 0},
        {40, 2.0, 0.75, 0.95f, 0}, {36, 3.0, 0.75, 0.92f, 0}
    };
    engine.getTrack(tBass)->launcher().setClip(1, bassClip1);
    engine.getTrack(tChords)->launcher().setClip(1, chordClip0);
    engine.getTrack(tPluck)->launcher().setClip(1, pluckClip0);

    // Launch Scene 0!
    engine.launchScene(0);

    std::vector<float> interleaved(static_cast<size_t>(totalFrames) * 2, 0.0f);
    bool queuedScene1 = false;
    bool observedQueuedState = false;
    bool observedScene1Playing = false;

    for (int32_t pos = 0; pos < totalFrames; pos += kBlock) {
        const int32_t n = std::min(kBlock, totalFrames - pos);
        engine.renderInterleaved(interleaved.data() + static_cast<size_t>(pos) * 2, n);

        const auto tel = engine.getTelemetry();
        // Queue Scene 1 during Bar 2 Beat 2 -> should wait until Bar 3 Beat 1!
        if (!queuedScene1 && tel.bar == 2 && tel.beatInBar == 2) {
            engine.launchScene(1);
            queuedScene1 = true;
        }
        if (queuedScene1 && engine.getClipState(tBass, 1) == ClipPlayState::Queued) {
            observedQueuedState = true;
        }
        if (tel.bar >= 3 && engine.getClipState(tBass, 1) == ClipPlayState::Playing) {
            observedScene1Playing = true;
        }
    }

    EXPECT_TRUE(observedQueuedState);
    EXPECT_TRUE(observedScene1Playing);

    // Verify audio quality metrics: non-silent, finite, safe peak <= 1.0
    float maxPeak = 0.0f;
    double sumSq = 0.0;
    bool finiteOk = true;
    for (float s : interleaved) {
        if (!std::isfinite(s)) finiteOk = false;
        maxPeak = std::max(maxPeak, std::fabs(s));
        sumSq += static_cast<double>(s) * static_cast<double>(s);
    }
    const double rms = std::sqrt(sumSq / static_cast<double>(interleaved.size()));
    EXPECT_TRUE(finiteOk);
    EXPECT_TRUE(rms > 0.02);
    EXPECT_TRUE(maxPeak <= 1.001f);

    const bool wroteWav = WavWriter::writeStereo16("demo_session_render.wav", interleaved.data(), totalFrames, kSr);
    EXPECT_TRUE(wroteWav);

    std::cout << "[PASS] EndToEndAbletonSessionRender (" << totalFrames
              << " frames @ 48kHz, RMS=" << rms << ", Peak=" << maxPeak
              << ", WAV=demo_session_render.wav)\n";
}

// 6. Arrangement Timeline + Loop Wrap + Seek + Metronome test
static void testArrangementTimelineAndLoop() {
    DawEngine engine;
    engine.prepare(48000.0, 256);
    engine.setBpm(120.0); // 2 beats/sec -> 4 beats = 2.0 sec = 96000 frames
    engine.setLoopRange(0.0, 4.0);
    engine.setLoopEnabled(true);
    engine.setMetronomeEnabled(true);

    const int32_t t0 = engine.addTrack("Lead", 0xFF38BDF8u);
    auto synth = std::make_shared<WavetableSynth>();
    synth->loadFactoryPreset(FactoryPreset::GlassPluck);
    engine.getTrack(t0)->setDevice(0, synth);

    auto clip = std::make_shared<MidiClip>();
    clip->name = "Bar1 Melody";
    clip->loopLengthBeats = 4.0;
    clip->notes = {
        {60, 0.0, 0.5, 0.9f, 0}, {64, 1.0, 0.5, 0.9f, 0},
        {67, 2.0, 0.5, 0.9f, 0}, {72, 3.0, 0.5, 0.9f, 0}
    };
    auto list = std::make_shared<ArrangementClipList>();
    list->push_back(ArrangementClip{0.0, 4.0, clip});
    engine.getTrack(t0)->arrangement().setClips(list);

    engine.play();
    std::vector<float> buf(256 * 2, 0.0f);
    double energyLoop1 = 0.0;
    double energyLoop2 = 0.0;
    bool wrapped = false;

    // Render 3.0 seconds (6 beats -> must wrap cleanly back to beat 0 at 2.0s!)
    for (int i = 0; i < 562; ++i) {
        engine.renderInterleaved(buf.data(), 256);
        const auto tel = engine.getTelemetry();
        double e = 0.0;
        for (float s : buf) e += s * s;
        if (i < 375) {
            energyLoop1 += e;
        } else {
            energyLoop2 += e;
            if (tel.beatPosition < 2.5) wrapped = true;
        }
    }
    EXPECT_TRUE(wrapped);
    EXPECT_TRUE(energyLoop1 > 1.0);
    EXPECT_TRUE(energyLoop2 > 1.0);

    // Seek test
    engine.seekToBeat(2.0);
    engine.renderInterleaved(buf.data(), 256);
    EXPECT_NEAR(engine.getTelemetry().beatPosition, 2.0, 0.05);
    std::cout << "[PASS] ArrangementTimelineAndLoop (loop1E=" << energyLoop1 << ", loop2E=" << energyLoop2 << ")\n";
}

// 7. Guardrail 1: DeferredReclaimer guarantees zero audio-thread shared_ptr destructors
static void testDeferredReclaimerSafety() {
    struct TrackedObj {
        std::atomic<int32_t>* destroyedCounter;
        explicit TrackedObj(std::atomic<int32_t>* c) : destroyedCounter(c) {}
        ~TrackedObj() {
            destroyedCounter->fetch_add(1, std::memory_order_acq_rel);
        }
    };

    // Drain any prior retired objects so pendingCount() starts at 0
    DeferredReclaimer::instance().collect();
    EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 0);

    std::atomic<int32_t> destroyed{0};
    std::shared_ptr<TrackedObj> slot = std::make_shared<TrackedObj>(&destroyed);

    {
        // Simulate audio thread acquiring a lock-free snapshot
        auto audioSnapshot = std::atomic_load_explicit(&slot, std::memory_order_acquire);
        EXPECT_TRUE(audioSnapshot != nullptr);

        // Control thread swaps out the old object via retireSwap
        retireSwap(slot, std::make_shared<TrackedObj>(&destroyed));
        EXPECT_TRUE(destroyed.load(std::memory_order_acquire) == 0);
        EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 1);

        // Collecting while audio thread still holds audioSnapshot must NOT destroy it
        const size_t reclaimedEarly = DeferredReclaimer::instance().collect();
        EXPECT_TRUE(reclaimedEarly == 0);
        EXPECT_TRUE(destroyed.load(std::memory_order_acquire) == 0);
        EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 1);

        // Audio thread finishes processBlock() and drops its snapshot
    }

    // Critical RT invariant: dropping the audio-thread copy must NOT run ~TrackedObj()!
    EXPECT_TRUE(destroyed.load(std::memory_order_acquire) == 0);
    EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 1);

    // Control thread collects retired objects and destroys the old TrackedObj cleanly
    const size_t reclaimed = DeferredReclaimer::instance().collect();
    EXPECT_TRUE(reclaimed == 1);
    EXPECT_TRUE(destroyed.load(std::memory_order_acquire) == 1);
    EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 0);

    // Clean up replacement object in slot
    retireSwap(slot, std::shared_ptr<TrackedObj>{});
    DeferredReclaimer::instance().collect();
    EXPECT_TRUE(destroyed.load(std::memory_order_acquire) == 2);
    EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 0);

    std::cout << "[PASS] DeferredReclaimerSafety (0 audio-thread destructors, clean control-thread reclaim)\n";
}

// 8. Guardrail 1+3: Concurrent audio-thread renderInterleaved + control-thread retireSwap stress
static void testConcurrentAudioRenderAndControlSwaps() {
    DawEngine engine;
    engine.prepare(48000.0, 256);
    engine.setBpm(128.0);
    engine.setLoopRange(0.0, 8.0);
    engine.setLoopEnabled(true);

    const int32_t t0 = engine.addTrack("Stress Track", 0xFF38BDF8u);
    auto* track = engine.getTrack(t0);
    EXPECT_TRUE(track != nullptr);

    auto initSynth = std::make_shared<WavetableSynth>();
    initSynth->loadFactoryPreset(FactoryPreset::GlassPluck);
    track->setDevice(0, std::move(initSynth));

    auto initClip = std::make_shared<MidiClip>();
    initClip->name = "Init";
    initClip->loopLengthBeats = 4.0;
    initClip->notes = {{60, 0.0, 0.5, 0.85f, 0}, {67, 1.0, 0.5, 0.85f, 0}};
    track->launcher().setClip(0, std::move(initClip));
    engine.launchClip(t0, 0);
    engine.play();

    std::atomic<bool> renderDone{false};
    std::atomic<bool> allFinite{true};
    std::atomic<int32_t> blocksRendered{0};

    std::thread audioThread([&]() {
        std::vector<float> buf(256 * 2, 0.0f);
        for (int i = 0; i < 120; ++i) {
            engine.renderInterleaved(buf.data(), 256);
            for (float s : buf) {
                if (!std::isfinite(s)) {
                    allFinite.store(false, std::memory_order_relaxed);
                }
            }
            blocksRendered.fetch_add(1, std::memory_order_relaxed);
        }
        renderDone.store(true, std::memory_order_release);
    });

    // Control thread rapidly swaps devices, audio clips, arrangement clips, and session clips
    int swapIter = 0;
    while ((!renderDone.load(std::memory_order_acquire) || swapIter < 40) && swapIter < 200) {
        if ((swapIter & 1) == 0) {
            track->setDevice(1, std::make_shared<StudioFilterNode>());
        } else {
            track->setDevice(1, std::make_shared<StereoDelayNode>(false));
        }

        auto audioClips = std::make_shared<std::vector<AudioClipData>>();
        AudioClipData ac;
        ac.startBeat = 0.0;
        ac.lengthBeats = 4.0;
        ac.sampleRate = 48000.0;
        ac.left = std::make_shared<std::vector<int16_t>>(256, static_cast<int16_t>(1000));
        ac.right = std::make_shared<std::vector<int16_t>>(256, static_cast<int16_t>(1000));
        audioClips->push_back(std::move(ac));
        track->setAudioClips(std::move(audioClips));

        auto midiClip = std::make_shared<MidiClip>();
        midiClip->name = "Swap";
        midiClip->loopLengthBeats = 4.0;
        midiClip->notes = {{60 + (swapIter % 12), 0.0, 0.4, 0.8f, 0}, {64 + (swapIter % 7), 2.0, 0.4, 0.8f, 0}};

        auto arrList = std::make_shared<ArrangementClipList>();
        arrList->push_back(ArrangementClip{0.0, 8.0, midiClip});
        track->arrangement().setClips(std::move(arrList));

        track->launcher().setClip(0, std::move(midiClip));

        if ((swapIter & 7) == 0) {
            DeferredReclaimer::instance().collect();
        }
        ++swapIter;
        std::this_thread::yield();
    }

    audioThread.join();

    engine.clearTracks();
    DeferredReclaimer::instance().collect();

    EXPECT_TRUE(blocksRendered.load(std::memory_order_relaxed) == 120);
    EXPECT_TRUE(allFinite.load(std::memory_order_relaxed));
    EXPECT_TRUE(DeferredReclaimer::instance().pendingCount() == 0);

    std::cout << "[PASS] ConcurrentAudioRenderAndControlSwaps (blocks="
              << blocksRendered.load() << ", swaps=" << swapIter << ", pending=0)\n";
}

// 9. T1 Regression: Multi-BPM & Multi-Block-Size Loop Wrap Continuity (never goes silent after wrap!)
static void testLoopWrapMultiBpmAndBlockSizes() {
    const double testBpms[] = { 97.3, 120.0, 123.7, 138.25 };
    const int32_t testBlockSizes[] = { 96, 128, 192, 256, 384, 512 };

    for (double bpm : testBpms) {
        for (int32_t blockSize : testBlockSizes) {
            DawEngine engine;
            engine.prepare(48000.0, std::max(blockSize, 256));
            engine.setBpm(bpm);
            engine.setLoopRange(0.0, 4.0);
            engine.setLoopEnabled(true);

            const int32_t t0 = engine.addTrack("LoopMidi", 0xFF38BDF8u);
            auto synth = std::make_shared<WavetableSynth>();
            synth->loadFactoryPreset(FactoryPreset::GlassPluck);
            engine.getTrack(t0)->setDevice(0, synth);

            auto clip = std::make_shared<MidiClip>();
            clip->name = "4BeatLoop";
            clip->loopLengthBeats = 4.0;
            clip->notes = {
                {60, 0.0, 0.5, 0.9f, 0},
                {64, 1.0, 0.5, 0.9f, 0},
                {67, 2.0, 0.5, 0.9f, 0},
                {72, 3.0, 0.5, 0.9f, 0}
            };
            auto list = std::make_shared<ArrangementClipList>();
            list->push_back(ArrangementClip{0.0, 4.0, clip});
            engine.getTrack(t0)->arrangement().setClips(list);

            engine.play();

            const double samplesPerLoop = (4.0 * 60.0 / bpm) * 48000.0;
            constexpr int kPasses = 6;
            const int64_t totalSamplesNeeded = static_cast<int64_t>(std::ceil(samplesPerLoop * kPasses));
            double passEnergy[kPasses] = {0.0};
            std::vector<float> buf(static_cast<size_t>(blockSize) * 2, 0.0f);

            int64_t rendered = 0;
            while (rendered < totalSamplesNeeded) {
                engine.renderInterleaved(buf.data(), blockSize);
                const auto tel = engine.getTelemetry();
                EXPECT_TRUE(tel.beatPosition >= -1e-4 && tel.beatPosition <= 4.05);

                const int passIdx = std::min(kPasses - 1, static_cast<int>(rendered / samplesPerLoop));
                double e = 0.0;
                for (float s : buf) {
                    EXPECT_TRUE(std::isfinite(s));
                    e += static_cast<double>(s) * static_cast<double>(s);
                }
                passEnergy[passIdx] += e;
                rendered += blockSize;
            }

            for (int p = 0; p < kPasses; ++p) {
                EXPECT_TRUE(passEnergy[p] > 0.5);
            }
        }
    }
    std::cout << "[PASS] LoopWrapMultiBpmAndBlockSizes (4 BPMs x 6 block sizes x 6 passes all audible)\n";
}

// 10. T7 Regression: Audio Clip Fade In/Out and Automatic Equal-Power Crossfade
static void testAudioClipFadesAndCrossfade() {
    DawEngine engine;
    engine.prepare(48000.0, 256);
    engine.setBpm(120.0); // 1 beat = 0.5s = 24000 samples
    engine.setLoopEnabled(false);

    const int32_t t0 = engine.addTrack("FadeAudio", 0xFF88A89Bu);
    engine.getTrack(t0)->setVolume(1.0f);

    // Constant DC-like 1kHz sine wave audio clip (2 seconds = 96000 samples)
    auto pcm = std::make_shared<std::vector<int16_t>>(96000);
    for (size_t i = 0; i < pcm->size(); ++i) {
        const double ph = 2.0 * 3.141592653589793 * 440.0 * static_cast<double>(i) / 48000.0;
        (*pcm)[i] = static_cast<int16_t>(std::sin(ph) * 20000.0);
    }

    auto clips = std::make_shared<std::vector<AudioClipData>>();
    AudioClipData ac;
    ac.startBeat = 0.0;
    ac.lengthBeats = 4.0;
    ac.sampleRate = 48000.0;
    ac.gain = 1.0f;
    ac.fadeInBeats = 1.0;
    ac.fadeOutBeats = 1.0;
    ac.left = pcm;
    ac.right = pcm;
    clips->push_back(ac);
    engine.getTrack(t0)->setAudioClips(clips);

    engine.play();
    std::vector<float> buf(256 * 2, 0.0f);
    double earlyEnergy = 0.0;  // beat 0.0..0.1
    double midEnergy = 0.0;    // beat 1.5..2.5
    double lateEnergy = 0.0;   // beat 3.9..4.0

    for (int b = 0; b < 375; ++b) {
        engine.renderInterleaved(buf.data(), 256);
        const double beat = (static_cast<double>(b) * 256.0) / 24000.0;
        double e = 0.0;
        for (float s : buf) e += static_cast<double>(s) * static_cast<double>(s);
        if (beat < 0.1) earlyEnergy += e;
        else if (beat >= 1.5 && beat <= 2.5) midEnergy += e;
        else if (beat >= 3.9 && beat < 4.0) lateEnergy += e;
    }

    EXPECT_TRUE(midEnergy > 10.0);
    EXPECT_TRUE(earlyEnergy < midEnergy * 0.05);
    EXPECT_TRUE(lateEnergy < midEnergy * 0.05);
    std::cout << "[PASS] AudioClipFadesAndCrossfade (earlyE=" << earlyEnergy
              << ", midE=" << midEnergy << ", lateE=" << lateEnergy << ")\n";
}

void testOrdinaryParameterAutomationEnvelopes() {
    DawEngine engine;
    engine.prepare(48000.0, 256);
    engine.setBpm(120.0); // 2 beats/sec -> 24000 samples/beat
    engine.setLoopEnabled(false);

    int32_t t0 = engine.addTrack("AutoTest", 0xFF38BDF8u);
    auto* trk = engine.getTrack(t0);
    EXPECT_TRUE(trk != nullptr);
    trk->setVolume(1.0f);
    trk->setPan(0.0f);

    // 1. Unit check: sampleLane MUST return false before the first point ("before point is untouched")
    auto autoSet = std::make_shared<TrackAutomationSet>();
    autoSet->lanes[TrackAutomationSet::kClipGain] = {
        {1.0, 0.0f}, // mute from beat 1.0..2.0
        {2.0, 0.0f},
        {2.05, 1.0f} // 2.0x boost from beat 2.05 onward
    };
    autoSet->lanes[TrackAutomationSet::kPan] = {
        {1.0, 1.0f} // hard right from beat 1.0 onward
    };
    autoSet->lanes[TrackAutomationSet::kFilterCutoff] = {
        {1.0, 0.05f} // dark lowpass from beat 1.0 onward
    };

    float sampled = -1.0f;
    EXPECT_TRUE(!autoSet->sampleLane(TrackAutomationSet::kClipGain, 0.0, sampled));
    EXPECT_TRUE(!autoSet->sampleLane(TrackAutomationSet::kClipGain, 0.99, sampled));
    EXPECT_TRUE(autoSet->sampleLane(TrackAutomationSet::kClipGain, 1.0, sampled) && std::fabs(sampled - 0.0f) < 1e-4f);
    EXPECT_TRUE(autoSet->sampleLane(TrackAutomationSet::kClipGain, 2.5, sampled) && std::fabs(sampled - 1.0f) < 1e-4f);

    // 2. End-to-end audio verification: steady 440Hz + 4400Hz stereo tone across 3 beats
    auto pcm = std::make_shared<std::vector<int16_t>>(48000 * 2, 0);
    for (size_t i = 0; i < pcm->size(); ++i) {
        const double s = 0.35 * std::sin(2.0 * 3.1415926535 * 440.0 * static_cast<double>(i) / 48000.0)
                       + 0.35 * std::sin(2.0 * 3.1415926535 * 4400.0 * static_cast<double>(i) / 48000.0);
        (*pcm)[i] = static_cast<int16_t>(s * 24000.0);
    }
    auto clips = std::make_shared<std::vector<AudioClipData>>();
    AudioClipData ac;
    ac.startBeat = 0.0;
    ac.lengthBeats = 3.0;
    ac.sampleRate = 48000.0;
    ac.gain = 1.0f;
    ac.left = pcm;
    ac.right = pcm;
    clips->push_back(ac);
    trk->setAudioClips(clips);

    // Verify CLIP_GAIN & PAN automation: beat 0.2..0.8 (untouched, balanced L==R, audible),
    // beat 1.3..1.8 (muted by CLIP_GAIN=0), beat 2.3..2.8 (boosted & panned hard right: R >> L)
    auto gainPanAuto = std::make_shared<TrackAutomationSet>();
    gainPanAuto->lanes[TrackAutomationSet::kClipGain] = {{1.0, 0.0f}, {2.0, 0.0f}, {2.05, 1.0f}};
    gainPanAuto->lanes[TrackAutomationSet::kPan] = {{2.0, 1.0f}};
    trk->setTrackAutomation(gainPanAuto);

    engine.play();
    std::vector<float> buf(256 * 2, 0.0f);
    double e0L = 0.0, e0R = 0.0;
    double eMuted = 0.0;
    double e2L = 0.0, e2R = 0.0;

    for (int b = 0; b < 280; ++b) {
        engine.renderInterleaved(buf.data(), 256);
        const double beat = (static_cast<double>(b) * 256.0) / 24000.0;
        double sL = 0.0, sR = 0.0;
        for (int i = 0; i < 256; ++i) {
            sL += static_cast<double>(buf[i * 2]) * buf[i * 2];
            sR += static_cast<double>(buf[i * 2 + 1]) * buf[i * 2 + 1];
        }
        if (beat >= 0.25 && beat <= 0.75) { e0L += sL; e0R += sR; }
        else if (beat >= 1.30 && beat <= 1.80) { eMuted += sL + sR; }
        else if (beat >= 2.30 && beat <= 2.80) { e2L += sL; e2R += sR; }
    }

    EXPECT_TRUE(e0L > 1.0 && e0R > 1.0 && std::fabs(e0L - e0R) < e0L * 0.05);
    EXPECT_TRUE(eMuted < (e0L + e0R) * 0.02);
    EXPECT_TRUE(e2R > e0R * 1.4 && e2L < e2R * 0.05);
    std::cout << "[PASS] OrdinaryParameterAutomationEnvelopes (e0L=" << e0L
              << ", eMuted=" << eMuted << ", e2L=" << e2L << ", e2R=" << e2R << ")\n";
}

// 12. Dynamic Track Growth Beyond 16 & Parallel Worker Rendering
static void testDynamicTrackGrowthBeyond16() {
    DawEngine engine;
    engine.prepare(48000.0, 256);
    engine.setParallelProcessingEnabled(true);
    engine.setBpm(120.0);

    // Add 72 tracks (exceeds both old 16 limit and kInitialTrackCapacity=64 to test dynamic vector resize!)
    constexpr int32_t kNumTestTracks = 72;
    for (int32_t i = 0; i < kNumTestTracks; ++i) {
        const int32_t idx = engine.addTrack("Track " + std::to_string(i), 0xFF38BDF8u);
        EXPECT_TRUE(idx == i);
    }
    EXPECT_TRUE(engine.getTrackCount() == kNumTestTracks);

    // Attach synth to track 71 (well past 16 and 64) and play a note
    auto* lastTrk = engine.getTrack(kNumTestTracks - 1);
    EXPECT_TRUE(lastTrk != nullptr);
    auto synth = std::make_shared<WavetableSynth>();
    synth->loadFactoryPreset(FactoryPreset::GlassPluck);
    lastTrk->setDevice(0, synth);

    engine.sendRealtimeMidi(kNumTestTracks - 1, MidiEvent::noteOn(0, 0, 64, 0.9f));
    std::vector<float> buf(256 * 2, 0.0f);
    double energy = 0.0;
    for (int b = 0; b < 8; ++b) {
        engine.renderInterleaved(buf.data(), 256);
        for (float s : buf) {
            EXPECT_TRUE(std::isfinite(s));
            energy += static_cast<double>(s) * s;
        }
    }
    EXPECT_TRUE(energy > 0.01);

    std::vector<MeterValues> meters;
    engine.copyTrackMeters(meters);
    EXPECT_TRUE(static_cast<int32_t>(meters.size()) == kNumTestTracks);
    EXPECT_TRUE(meters[kNumTestTracks - 1].peakL > 0.01f || meters[kNumTestTracks - 1].peakR > 0.01f);

    // Verify track removal shifts indices properly
    EXPECT_TRUE(engine.removeTrack(10));
    EXPECT_TRUE(engine.getTrackCount() == kNumTestTracks - 1);
    EXPECT_TRUE(engine.getTrack(kNumTestTracks - 2)->getIndex() == kNumTestTracks - 2);

    engine.setParallelProcessingEnabled(false);
    std::cout << "[PASS] DynamicTrackGrowthBeyond16 (tracks=" << kNumTestTracks << ", energy=" << energy << ")\n";
}

// v0.4.5 reference: dry stereo + isolated echo/reverb tails from the same short clip.
// Golden window energies are captured on the unmodified legacy engine (before graph work).
static void testLegacyMixerBaseline() {
    for (int mode = 0; mode < 5; ++mode) {
        DawEngine engine;
        engine.prepare(48000.0, 256);
        engine.setLoopEnabled(false);
        auto* tr = engine.getTrack(engine.addTrack("Reference", 0));
        tr->setVolume(0.8f);
        tr->setPan(-0.25f);
        tr->setSendLevel(0, mode == 1 ? 0.6f : 0.0f);
        tr->setSendLevel(1, mode == 2 ? 0.6f : 0.0f);
        if (mode == 3) {
            auto env = std::make_shared<TrackAutomationSet>();
            env->lanes[TrackAutomationSet::kSendDelay] = {{0.0, 0.6f}};
            tr->setTrackAutomation(env);
        }
        if (mode == 4) {
            engine.getTrack(engine.addTrack("Solo silent source", 0))->setSolo(true);
        }
        auto pcm = std::make_shared<std::vector<int16_t>>(2048);
        for (size_t i = 0; i < pcm->size(); ++i) (*pcm)[i] = (i % 96 < 48) ? 3200 : -3200;
        AudioClipData clip;
        clip.startBeat = 0; clip.lengthBeats = 2048.0 / 24000; clip.sampleRate = 48000;
        clip.left = pcm; clip.right = pcm; clip.gain = 1;
        tr->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1, clip));
        engine.play();
        double l = 0, r = 0, tail = 0;
        float buf[512];
        for (int b = 0; b < 200; ++b) {
            engine.renderInterleaved(buf, 256);
            for (int i = 0; i < 256; ++i) {
                double a = buf[2*i], c = buf[2*i+1];
                if (b < 8) { l += a*a; r += c*c; }
                if (b >= 12) tail += a*a+c*c;
            }
        }
        std::cout << "LegacyReference " << mode << ": " << l << " " << r << " " << tail << "\n";
        constexpr double reference[][3] = {
            {6.53263, 2.95688, 0.0}, {6.53263, 2.95688, 2.30905},
            {6.44345, 2.95280, 0.0718556}, {6.53263, 2.95688, 2.30905},
            {0.0166372, 0.0166372, 0.0}
        };
        EXPECT_TRUE(std::isfinite(l+r+tail));
        EXPECT_NEAR(l, reference[mode][0], 0.0005);
        EXPECT_NEAR(r, reference[mode][1], 0.0005);
        EXPECT_NEAR(tail, reference[mode][2], 0.0002);
    }
}

static std::vector<float> renderNestedMix(bool group, bool mute, bool workers, int sendMode = 0) {
    DawEngine e; e.prepare(48000, 256); e.setLoopEnabled(false); e.setParallelProcessingEnabled(workers);
    for (int i=0;i<2;++i) {
        auto* t=e.getTrack(e.addTrack("Source",0));
        auto pcm=std::make_shared<std::vector<int16_t>>(8192);
        for (size_t f=0; f<pcm->size(); ++f) (*pcm)[f]=((f%64)<32?1:-1)*(i+1)*700;
        AudioClipData clip; clip.startBeat=0; clip.lengthBeats=1; clip.sampleRate=48000; clip.left=pcm; clip.right=pcm;
        t->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1,clip));
        t->setVolume(sendMode ? 0.f : 1.f);
    }
    if (group) {
        auto graph=std::make_unique<MixGraph>(); graph->tracks.resize(2); graph->buses.resize(2);
        for (auto& route:graph->tracks) {route.output=0; if(sendMode) route.sends.push_back({1,1.f,sendMode==1});}
        graph->buses[0].route.output=1; graph->buses[0].mute=mute;
        EXPECT_TRUE(e.setMixGraph(std::move(graph)));
        auto bad=std::make_unique<MixGraph>(); bad->tracks.resize(2); bad->buses.resize(1); bad->buses[0].route.output=0;
        EXPECT_TRUE(!e.setMixGraph(std::move(bad)));
    }
    e.play(); std::vector<float> samples(8192*2); for(int i=0;i<8192;i+=256)e.renderInterleaved(samples.data()+i*2,256);
    return samples;
}

static void testNestedMix() {
    auto direct=renderNestedMix(false,false,false);
    auto grouped=renderNestedMix(true,false,false);
    auto parallel=renderNestedMix(true,false,true);
    auto muted=renderNestedMix(true,true,false);
    auto pre=renderNestedMix(true,true,false,1), post=renderNestedMix(true,true,false,2);
    double preEnergy=0, postEnergy=0, dryEnergy=0;
    for(size_t i=2048;i<direct.size();++i){
        EXPECT_NEAR(direct[i],grouped[i],1e-6); EXPECT_NEAR(direct[i],parallel[i],1e-6);
        EXPECT_NEAR(muted[i],0.f,1e-6); dryEnergy+=direct[i]*direct[i];
        preEnergy+=pre[i]*pre[i]; postEnergy+=post[i]*post[i];
    }
    EXPECT_TRUE(dryEnergy>1.0 && preEnergy>1.0 && postEnergy<0.00001);
}

static void testReturnSoloIsolation() {
    // Two tracks feed Master. Soloing a return must keep its feeder's send,
    // not its dry signal or a sibling source. A downstream group must pass it once.
    MixGraph g; g.buses.resize(3); g.buses[0].solo=true; g.buses[0].route.output=2;
    g.buffers.resize(3);g.prepareSolo();g.prepareLive();
    StereoBuffer output; auto master=output.view(16);
    MixRouteSpec route;route.sends={{0,.5f,false},{1,.75f,false}};
    StereoBuffer src;auto v=src.view(16);v.left[0]=1;v.right[0]=-1;
    EXPECT_TRUE(!g.allowEdge(-1,false));g.send(route,false,v);
    ProcessContext ctx;ctx.numFrames=16;g.processBuses(master,ctx);
    EXPECT_NEAR(master.left[0],.5f,1e-7);EXPECT_NEAR(master.right[0],-.5f,1e-7);
}

static void testRebuildKeepsInsertTails() {
    DawEngine e;e.prepare(48000,256);e.setLoopEnabled(false);
    auto* tr=e.getTrack(e.addTrack("src",0));
    auto pcm=std::make_shared<std::vector<int16_t>>(128,0);(*pcm)[32]=16000;
    AudioClipData c;c.startBeat=0;c.lengthBeats=.125;c.sampleRate=48000;c.left=pcm;c.right=pcm;
    tr->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1,c));
    auto build=[&](const char* id,float send){
        auto g=std::make_unique<MixGraph>();g->tracks.resize(1);g->tracks[0].output=0;g->tracks[0].sends.push_back({1,send,false});
        g->buses.resize(2);g->buses[0].inserts.push_back(std::make_shared<StereoDelayNode>(true));return g;
    };
    EXPECT_TRUE(e.setMixGraph(build("a",.5f)));e.play();float audio[512];
    for(int i=0;i<4;++i)e.renderInterleaved(audio,256);
    // Same plugin in the same slot on a rebuilt graph must keep ringing.
    EXPECT_TRUE(e.setMixGraph(build("b",.5f)));EXPECT_TRUE(e.setMixBusControls(0,1,0,1,false,true));
    float tail=0;for(int i=0;i<200;++i){e.renderInterleaved(audio,256);tail=std::max(tail,e.mixerMeters()[1].peakL);}
    EXPECT_TRUE(tail>.001f);
    // A different plugin in that slot legitimately starts empty.
    auto other=build("c",.5f);other->buses[0].inserts[0]=std::make_shared<SimpleReverbNode>(true);
    EXPECT_TRUE(e.setMixGraph(std::move(other)));float fresh=0;
    for(int i=0;i<200;++i){e.renderInterleaved(audio,256);fresh=std::max(fresh,e.mixerMeters()[1].peakL);}
    EXPECT_TRUE(fresh<.0001f);
}

static void testSendControlsLive() {
    MixGraph g; g.tracks.resize(1); g.buses.resize(2); g.buffers.resize(2);
    g.tracks[0].output=0; g.tracks[0].sends.push_back({1,1.f,false});
    g.prepareLive(); g.prepareSolo();
    StereoBuffer out; auto master=out.view(16);
    StereoBuffer src; auto v=src.view(16);
    auto feed=[&]{ g.clearInputs(16); master.clear(); v.clear(); v.left[15]=1; v.right[15]=1; g.send(g.tracks[0],false,v); };
    feed();
    EXPECT_NEAR(g.buffers[1].view(16).left[15],1.f,1e-6); EXPECT_NEAR(g.buffers[1].view(16).right[15],1.f,1e-6);
    auto& s=g.tracks[0].sends[0];
    EXPECT_TRUE(s.ctl!=nullptr);
    // Balance acts on the sent copy only, and the ramp lands exactly on the new gains by block end.
    s.ctl->gain.store(.5f); s.ctl->pan.store(-1.f); feed();
    EXPECT_NEAR(g.buffers[1].view(16).left[15],.5f,1e-6); EXPECT_NEAR(g.buffers[1].view(16).right[15],0.f,1e-6);
    EXPECT_NEAR(g.buffers[1].view(16).left[0],0.f,1e-6);
    s.ctl->gain.store(0.f); feed();
    EXPECT_NEAR(g.buffers[1].view(16).left[15],0.f,1e-6);
    // Engine surface: range and index checks, no rebuild required.
    DawEngine e; e.prepare(48000,256); e.addTrack("t");
    auto gr=std::make_unique<MixGraph>(); gr->tracks.resize(1); gr->buses.resize(1); gr->tracks[0].sends.push_back({0,1.f,false});
    EXPECT_TRUE(e.setMixGraph(std::move(gr)));
    EXPECT_TRUE(!e.setMixSendControls(0,true,0,2.f,0.f));
    EXPECT_TRUE(!e.setMixSendControls(0,true,0,.5f,1.5f));
    EXPECT_TRUE(!e.setMixSendControls(0,true,1,.5f,0.f));
    EXPECT_TRUE(e.setMixSendControls(0,true,0,.5f,-1.f));
    EXPECT_TRUE(!e.setMixSendControls(7,true,0,.5f,0.f));
}

static void testBusTailAcrossFaderChange() {
    DawEngine engine; engine.prepare(48000,256);
    auto* track=engine.getTrack(engine.addTrack("impulse",0));
    auto pcm=std::make_shared<std::vector<int16_t>>(128,0); (*pcm)[32]=16000;
    AudioClipData clip;clip.startBeat=0;clip.lengthBeats=.125;clip.sampleRate=48000;clip.left=pcm;clip.right=pcm;
    track->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1,clip));
    auto graph=std::make_unique<MixGraph>();graph->tracks.resize(1);graph->tracks[0].output=0;graph->buses.resize(1);
    graph->buses[0].inserts.push_back(std::make_shared<StereoDelayNode>(true));
    EXPECT_TRUE(engine.setMixGraph(std::move(graph)));engine.play();float audio[512];engine.renderInterleaved(audio,256);
    EXPECT_TRUE(engine.setMixBusControls(0,.6f,0,1,false,false));
    float tail=0;for(int i=0;i<300;++i){engine.renderInterleaved(audio,256);auto meters=engine.mixerMeters();EXPECT_TRUE(meters.size()==3);tail=std::max(tail,meters[1].peakL);}
    EXPECT_TRUE(tail>.001f);
}

static std::vector<float> automationStem(int tap,float masterGain,bool workers) {
    DawEngine e;e.prepare(48000,128);e.setBpm(120);e.setMasterVolume(masterGain);e.setLoopEnabled(false);
    for(int t=0;t<2;t++){
        auto* tr=e.getTrack(e.addTrack("src",0));auto pcm=std::make_shared<std::vector<int16_t>>(48000);
        for(size_t i=0;i<pcm->size();i++)(*pcm)[i]=(i%64<32?1:-1)*3000;
        AudioClipData c;c.startBeat=0;c.lengthBeats=2;c.sampleRate=48000;c.left=pcm;c.right=pcm;
        tr->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1,c));
    }
    auto g=std::make_unique<MixGraph>();g->tracks.resize(2);g->buses.resize(2);
    g->tracks[0].output=0;g->tracks[1].output=1;
    g->buses[0].route.fader.points={{.25,1.f},{.5,0.f},{1.,0.f}};
    EXPECT_TRUE(e.setMixGraph(std::move(g)));EXPECT_TRUE(!e.selectOfflineTap(123));EXPECT_TRUE(e.selectOfflineTap(tap));
    e.setParallelProcessingEnabled(workers);e.play();std::vector<float> out(32768*2);
    for(int i=0;i<32768;i+=128)e.renderInterleaved(out.data()+2*i,128);return out;
}
static void testOfflineTapAndAutomation() {
    auto stem=automationStem(0,0,false), live=automationStem(0,1,true), other=automationStem(1,0,false);
    double early=0,late=0,sibling=0;
    for(int i=0;i<32768;i++){EXPECT_NEAR(stem[2*i],live[2*i],1e-6f);if(i>1024&&i<4096)early+=std::abs(stem[2*i]);if(i>16000){late+=std::abs(stem[2*i]);sibling+=std::abs(other[2*i]);}}
    EXPECT_TRUE(early>1 && late<.0001 && sibling>1);
}

static void testExternalDetector() {
    StudioCompressorNode comp; comp.prepare(48000,128); comp.setParameter(0,-24); comp.setParameter(1,8); comp.setParameter(2,0); comp.setParameter(4,0);
    StereoBuffer main, key; auto v=main.view(128), k=key.view(128); ProcessContext ctx; ctx.numFrames=128;ctx.detector=&k;
    std::fill_n(k.left,128,1.f);std::fill_n(k.right,128,-1.f);
    for(int b=0;b<16;++b) comp.process(v,ctx);
    EXPECT_TRUE(comp.gainReductionDb()>15); EXPECT_NEAR(v.left[127],0,1e-9); EXPECT_NEAR(v.right[127],0,1e-9);
    std::fill_n(v.left,128,.02f);std::fill_n(v.right,128,.02f);comp.process(v,ctx);EXPECT_TRUE(v.left[127]>0 && v.left[127]<.005f);
    comp.reset();ctx.detector=nullptr;std::fill_n(v.left,128,.02f);std::fill_n(v.right,128,.02f);comp.process(v,ctx);EXPECT_NEAR(v.left[127],.02f,1e-6);
}

// Explicit algorithmic latency, unlike a musical echo whose delay is intentional.
class FixedLatencyProbe final : public AudioNode {
    int d_, pos_{0}; std::vector<float> ring_;
public:
    explicit FixedLatencyProbe(int frames):d_(frames),ring_(frames){}
    int getLatencySamples() const noexcept override{return d_;}
    const char* getName() const noexcept override{return "Test latency";}
    const char* getPluginId() const noexcept override{return "test:latency";}
    NodeKind getKind() const noexcept override{return NodeKind::AudioEffect;}
    void prepare(double,int32_t) override{}
    void process(StereoBufferView& a,const ProcessContext&) noexcept override{for(int i=0;i<a.numFrames;++i){std::swap(a.left[i],ring_[pos_]);pos_=(pos_+1)%d_;}}
};
static void testLatencyRefreshOnBypass() {
    DawEngine e;e.prepare(48000,128);e.setLoopEnabled(false);
    auto delay=std::make_shared<FixedLatencyProbe>(17);
    for(int t=0;t<2;++t){auto* tr=e.getTrack(e.addTrack("test"));auto pcm=std::make_shared<std::vector<int16_t>>(8192);
        for(size_t i=0;i<pcm->size();++i)(*pcm)[i]=((i%64<32)?3000:-3000)*(t?1:-1);
        AudioClipData c;c.startBeat=0;c.lengthBeats=2;c.sampleRate=48000;c.left=pcm;c.right=std::make_shared<std::vector<int16_t>>(8192,0);
        tr->setAudioClips(std::make_shared<std::vector<AudioClipData>>(1,c));if(t==0)tr->setDevice(1,delay);
    }
    EXPECT_TRUE(e.refreshMixLatency());e.play();float a[256];
    for(int phase=0;phase<2;++phase){
        if(phase){delay->setBypassed(true);EXPECT_TRUE(e.refreshMixLatency());}
        for(int i=0;i<20;++i){e.renderInterleaved(a,128);if(i>14)for(float x:a)EXPECT_TRUE(std::abs(x)<.0001f);}
    }
}
static void testPdcImpulseAndDetector() {
    MixGraph g;g.tracks.resize(2);g.buses.resize(2);g.buffers.resize(2);
    g.tracks[0].output=0;g.buses[0].route.output=1;
    g.buses[0].inserts.push_back(std::make_shared<FixedLatencyProbe>(17));
    g.buses[1].inserts.push_back(std::make_shared<FixedLatencyProbe>(3));
    auto comp=std::make_shared<StudioCompressorNode>();g.buses[1].inserts.push_back(comp);
    comp->setBypassed(true); // inspect the key independently of gain reduction
    g.tracks[1].detectors.push_back({1,1,1,true});g.prepareLive();g.prepareSolo();
    EXPECT_TRUE(g.preparePdc({0,0}));EXPECT_TRUE(g.masterArrival==20);
    int absolute=0;for(int n:{7,5,11,13}){
        StereoBuffer a,b,m;auto wet=a.view(n),dry=b.view(n),out=m.view(n);g.clearInputs(n);
        if(absolute==0){wet.left[0]=1;dry.left[0]=-1;}
        g.tracks[0].direct.add(g.destination(0,out),wet,1,1);g.tracks[1].direct.add(out,dry,1,1);
        g.send(g.tracks[1],true,dry);ProcessContext ctx;ctx.numFrames=n;g.processBuses(out,ctx);
        for(int i=0;i<n;++i){EXPECT_NEAR(out.left[i],0,1e-8);EXPECT_NEAR(g.keys[1][1]->left[i],absolute+i==20?-1.f:0.f,1e-8);}absolute+=n;
    }
    EXPECT_TRUE(!g.preparePdc({262145,0}));
}

static void testBusDetectorRouting() {
    MixGraph g;g.tracks.resize(1);g.buses.resize(2);g.buffers.resize(2);
    auto comp=std::make_shared<StudioCompressorNode>();comp->prepare(48000,256);comp->setParameter(2,0);
    g.buses[1].inserts.push_back(comp);g.tracks[0].detectors.push_back({1,0,1,true});
    EXPECT_TRUE(g.valid());g.prepareLive();g.prepareSolo();
    StereoBuffer src,out;auto source=src.view(256), dest=out.view(256);std::fill_n(source.left,256,1.f);
    ProcessContext ctx;ctx.numFrames=256;
    for(int i=0;i<8;++i){g.clearInputs(256);g.send(g.tracks[0],true,source);g.processBuses(dest,ctx);}
    EXPECT_TRUE(comp->gainReductionDb()>5);EXPECT_NEAR(dest.left[127],0,1e-8);
    g.clearInputs(256);EXPECT_NEAR(g.keys[1][0]->left[127],0,1e-8);
    g.buses[1].route.detectors.push_back({1,0,1,true});EXPECT_TRUE(!g.valid());
}

static void testPrepareWhileRendering() {
    DawEngine e; e.prepare(48000,256);e.addTrack("source");e.addTrack("second");e.setParallelProcessingEnabled(true);e.play();
    std::atomic<int> blocks{0};std::atomic<bool> done{false}, finite{true};
    std::thread render([&]{float audio[512];while(!done.load()){e.renderInterleaved(audio,256);for(float x:audio) if(!std::isfinite(x)) finite=false;++blocks;}});
    while(!blocks.load())std::this_thread::yield();
    for(int i=0;i<64;++i){e.prepare(i%2?48000:44100,256);auto g=std::make_unique<MixGraph>();g->tracks.resize(2);g->buses.resize(1);g->tracks[0].output=0;EXPECT_TRUE(e.setMixGraph(std::move(g)));}
    done=true;render.join(); EXPECT_TRUE(finite.load());
}

int main() {
    testLatencyRefreshOnBypass();testOfflineTapAndAutomation();testPdcImpulseAndDetector();testExternalDetector();testBusDetectorRouting();testPrepareWhileRendering();
    testReturnSoloIsolation();
    testRebuildKeepsInsertTails();
    testSendControlsLive();
    testBusTailAcrossFaderChange();
    testNestedMix();
    testLegacyMixerBaseline();
    std::cout << "=== IridesWave Core Engine Verification Suite ===\n";
    testLockFreeRingBuffer();
    testMidi2UmpRoundtrip();
    testTransportQuantization();
    testIridesWavetableAapAbi();
    testEndToEndAbletonSessionRender();
    testArrangementTimelineAndLoop();
    testDeferredReclaimerSafety();
    testConcurrentAudioRenderAndControlSwaps();
    testLoopWrapMultiBpmAndBlockSizes();
    testAudioClipFadesAndCrossfade();
    testOrdinaryParameterAutomationEnvelopes();
    testDynamicTrackGrowthBeyond16();

    if (gFailures == 0) {
        std::cout << "=== ALL TESTS PASSED (0 failures) ===\n";
        return 0;
    }
    std::cerr << "=== FAILED: " << gFailures << " assertion(s) failed ===\n";
    return 1;
}
