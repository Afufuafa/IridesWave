<div align="center">

# IridesWave

**Open-Source Modular Digital Audio Workstation (DAW) for Android Tablets**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.2%20%28Pre--1.0%29-7B61FF.svg)](CHANGELOG.md)
[![Audio Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Oboe%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%28API%2029%2B%29-3DDC84.svg)](gradle/libs.versions.toml)

**English** | [简体中文](README_CN.md)

</div>

---

> [!WARNING]
> **Extremely early-stage project (pre-1.0)**
>
> IridesWave is still in a very early development stage. It is built purely on vibe-coding, and the author cannot guarantee quality, stability, or data safety. Portrait-mode phone layout is still a work in progress. You may run into all kinds of issues — crashes, broken project files, audio glitches, plugin bridge failures.
>
> **Back up your projects before use. Do not rely on it for important work.**
>
> Found a bug or have a suggestion? Issues and PRs are very welcome — that's the best way to help this project grow.

---

**IridesWave** (`com.irideswave.daw`) is an open-source modular digital audio workstation built for **Android tablets (landscape-first)** (with experimental phone support). It combines a multi-track arrangement & device-chain workflow, a **C++17 real-time audio engine (without JUCE)**, native **CLAP v1.2** and **AAP v0.12.2** plugin hosting, **OpenUtau / DiffSinger** singing synthesis, an optional Windows desktop companion (**`IridesStudioLink`**) for VST3/CLAP plugin bridging and PC DiffSinger rendering, and an optional BYOK AI co-pilot (**Irides Assistant**).

Maintained by **Afufuafa** and permanently licensed under **GNU GPL v3.0 (`GPL-3.0-only`)**. See [TRUST.md](TRUST.md) for open-source, trademark/artwork, and ethical-AI commitments.

---

## Audio & Music Capabilities

### 1. Real-Time Audio Engine & Built-In Instruments / FX
- **C++17 Real-Time Kernel (`native/engine-core`)**: Platform-independent audio engine driven by **Oboe / AAudio** on Android, using a lock-free SPSC control ring buffer (`LockFreeRingBuffer`), deferred control-thread reclamation (`DeferredReclaimer`), thread-safe JNI handle management, and CI **ASan + UBSan** native tests.
- **Built-In Sound Sources**:
  - **49 built-in synthesizer presets** (wavetable and lightweight physical-modeling synths).
  - **GeneralUser GS v2.0.3 SoundFont2** bank (78 melodic instruments + 8 drum kits) loaded on demand via `TinySoundFont` using a shared 16-bit PCM pool.
- **Built-In Insert & Return Effects**: Multi-mode filter, 3-band EQ, compressor, chorus, saturation/drive, stereo ping-pong delay, and stereo reverb; plus 2 fixed master return buses (Delay & Reverb).

### 2. Sequencing, Piano Roll & Audio Editing
- **Track Types**: MIDI tracks, Audio tracks, dedicated Vocal tracks (`TrackType.VOCAL`), and logical Group tracks.
- **Piano Roll & Composition Aids**: Touch note editing, velocity & clip-level parameter envelopes, 23 musical scales with scale highlighting/audition, chord/bass/drum pattern generators, and USB/MIDI hardware keyboard input.
- **Audio Clips & FlexSync**: Audio import/recording, **FlexSync** time-stretching and pitch-shifting (including a real-time cross-correlation WSOLA mode for tonal/vocal material), 3-band spectral-flux BPM estimation, and audio-to-MIDI / audio-to-vocal pitch & onset analysis.
- **Project History & Export**: Git-style local project snapshots with rollback; full-song or range export to **WAV, MP3, AAC (M4A), FLAC, and MIDI**.

### 3. Plugin Hosting & Desktop Bridge (`IridesStudioLink`)
- **Native Android ARM64 CLAP v1.2**: Loads local ARM64 `.clap` plugins (ships with two small reference plugins: `Irides PolyAnalog` and `Irides Shimmer Space`) with auto-generated parameter controls.
- **Android Audio Plugin (AAP v0.12.2)**: Discovers and hosts third-party sandboxed AAP plugin APKs (such as `Vitaloid`, `Surge`, `sfizz`, `Odin2`).
- **Windows Companion (`IridesStudioLink`, `desktop-bridge/`)**: Bridges desktop **VST3** (clean-room C++17 COM ABI host, no Steinberg SDK code) and **CLAP** plugins over LAN, private VPN, or **USB-C (`adb reverse`)**, supporting live streaming, desktop plugin GUI opening, and synchronous block-by-block offline rendering during export.

### 4. Singing Synthesis (OpenUtau / DiffSinger)
- **DiffSinger (ONNX Runtime Mobile / PC Offload)**: Multi-stage ONNX inference (`linguistic` → `pitch` → `variance` → `acoustic` → neural vocoder) on device or offloaded to a Windows PC (CUDA / DirectML / CPU) via `IridesStudioLink`.
- **Vocal Workflow**: Phrase segmentation with incremental rendering, 200 MB disk render cache, per-note lyric entry (including CJK Hanzi-to-Pinyin lookup via Android ICU4J), 7 clip-level vocal expression curves (pitch bend, dynamics, breathiness, gender, tension, vibrato depth & rate), and 4-way MIDI / Vocal / Audio conversion.
- **Traditional UTAU (`oto.ini`)**: Basic experimental playback support (see limitations below).

### 5. Optional BYOK AI Co-Pilot (Irides Assistant)
- **Bring Your Own Key (BYOK)**: Connects directly to user-configured OpenAI-compatible or local LLM endpoints; **no telemetry and no required cloud service**.
- **Scope**: Reads current project context (tracks, notes, scale, tempo, simple mix/pitch diagnostics) and proposes structured, undoable DAW edits (note transforms, chord/groove generation, clip/track/mixer actions, lyric updates) or interactive clarification questions.

---

## Current Implementation Status & Known Limitations

IridesWave is an active pre-1.0 work in progress. Below is an honest summary of what is working, what is still incomplete, and what is currently missing:

| Area | Current Status | Known Limitations |
|---|---|---|
| **Core Playback & Sequencing** | Working (early) | Known loop-wrap silence edge case (tracked for `0.4.x`); no track-level automation yet (clip envelopes only); fixed global BPM and time signature (no tempo/meter automation track); no Piano Roll quantize UI yet. |
| **Audio Editing** | Working (basic) | No clip head/tail Fade In / Fade Out or crossfade handles yet; no built-in Sampler or Drum Rack yet; no track freeze / take comping. |
| **Mixing & Routing** | Basic | Group tracks are currently **logical parameter propagation**, not true audio summing buses; only 2 fixed Return buses; no dedicated Mixer View; no sidechain routing; no Plugin Delay Compensation (PDC). |
| **DiffSinger Singing** | Working (functional) | On-device mobile CPU inference is slow on long phrases (PC GPU offload recommended); neural pitch predictor / AI pitch bend can occasionally produce flat pitch dips on certain segments (being tightened in `0.4.x`); community vocoders (`CC BY-NC-SA 4.0`) are not bundled and must be downloaded separately. |
| **Traditional UTAU (`oto.ini`)** | **Early MVP only** | Uses simple linear pitch resampling + ping-pong vowel loop (no true formant-preserving PSOLA/WORLD yet); does not yet support Shift-JIS/GBK encoding fallback, `prefix.map`, `character.yaml`, VCV/CVVC multi-phoneme routing, `.frq` reading, or vocal expression curves. |
| **Plugins & Stability** | Experimental | AAP plugins run out-of-process, but native `.clap` plugins and on-device ONNX inference still run in-process (a third-party crash/OOM can crash the app); PC bridge depends on network/USB stability and desktop plugin compatibility. |
| **Storage, Reliability & Build** | Early | Projects are currently stored only in app-private storage (no custom SD-card/Documents path or `Collect All` asset packaging yet); no crash auto-recovery journal or native crash capture yet; save/exit I/O and 60 Hz playback UI updates can stutter/drop frames; current published APKs are **unsigned Debug builds** (no R8/ABI-split Release build yet). |
| **Phone Portrait Layout** | Experimental / low priority | Designed for landscape tablets first; phone portrait layout remains cramped and incomplete. |

---

## Development Status & Roadmap

Development is currently paused from bumping major minor-versions and focused on **stabilizing `0.4.x`** before starting `0.5.0`:

- **`0.4.x` Stabilization (Current Focus — see [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md))**:
  - Fix critical playback/UX bugs (loop-wrap silence, AI/DiffSinger pitch dips, save/exit main-thread freeze, playback frame drops, search focus, UI/browser/settings cleanup).
  - Add crash auto-recovery + reliable crash logging, backward/forward-compatible `.irides` format improvements, `Collect All` project packaging, configurable storage location (`Documents/IridesWave` / SD card), clip Fade In/Out + crossfade, Piano Roll quantization, and signed/R8-optimized **Release builds**.
  - Late `0.4.x`: upgrade non-DiffSinger UTAU / OpenUtau voicebank support.
- **`0.5.x` Mixing Architecture**: True DAG audio mixing buses, dedicated Mixer View, track-level automation, sidechain routing, and automatic PDC.
- **`0.6.x` Instruments & Sampler**: Built-in multi-sampler & Drum Rack (built on `Collect All`), plus expanded native mixing DSP.
- **`0.7.x` Isolation & Safe Extensibility**: Optional out-of-process isolation for third-party `.clap` plugins and ONNX rendering, plus a permissioned, manifest-driven workflow extension model.

Full long-term roadmap and desktop-DAW gap analysis: **[ROADMAP.md](ROADMAP.md)**.

---

## Build & Verify

### 1. Native C++17 Engine Tests (Linux / macOS / Windows, ASan + UBSan)

Build and run the C++17 audio core tests without the Android NDK:

```bash
# Linux / Clang / GCC with AddressSanitizer + UndefinedBehaviorSanitizer
cmake -S . -B build-native -G Ninja \
  -DCMAKE_BUILD_TYPE=Debug \
  -DIRIDES_BUILD_TESTS=ON \
  -DIRIDES_ENABLE_SANITIZERS=ON

cmake --build build-native --target irides_engine_tests
ctest --test-dir build-native --output-on-failure
```

Release build (also supported on Windows MSVC):

```bash
cmake -S . -B build-native -G Ninja -DCMAKE_BUILD_TYPE=Release -DIRIDES_BUILD_TESTS=ON
cmake --build build-native
ctest --test-dir build-native --output-on-failure
```

### 2. Android App & Kotlin Model Tests (Gradle)

Toolchain versions:
- **JDK**: 17 or 21
- **Android Gradle Plugin**: `9.1.0` (Gradle Wrapper `9.3.1`)
- **Android SDK**: `compileSdk = 37`, `targetSdk = 37`, `minSdk = 29` (Android 10+)
- **Android NDK**: `27.2.12479018` + **CMake**: `3.22.1+`

```bash
# Pure-Kotlin domain model unit tests (no Android SDK/NDK required)
./gradlew :core-model:test --console=plain

# Build Debug APK (arm64-v8a & x86_64)
./gradlew :app:assembleDebug

# Install to a connected Android device
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 3. Windows Companion (`IridesStudioLink` + `IridesBridgeServer`)

Build the C++17 desktop plugin bridge (VST3 + CLAP) from `desktop-bridge/`:

```powershell
cd desktop-bridge
cmake -S . -B build-msvc -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_COMPILER=cl
cmake --build build-msvc
```

Start the local web console & tray companion (Python 3 standard library; optional ONNX Runtime for PC DiffSinger rendering):

```powershell
# TCP :24860 plugin bridge, HTTP/UDP :24861 console & vocal render API
.\Start-IridesStudioLink.bat

# Optional: PC GPU/CPU DiffSinger rendering
pip install onnxruntime-gpu numpy pyyaml       # NVIDIA CUDA
# pip install onnxruntime-directml numpy pyyaml # AMD / Intel Windows DirectML
# pip install onnxruntime numpy pyyaml          # CPU fallback
```

See [desktop-bridge/README.md](desktop-bridge/README.md) for LAN, VPN, and USB-C (`adb reverse`) setup.

---

## Project Structure

```text
IridesWave/
├── app/                      # Jetpack Compose Android DAW UI (:app)
├── core-model/               # Pure-Kotlin immutable project/track/clip/scale model (:core-model)
├── core-engine/              # Android Oboe/AAP/CLAP/DiffSinger/JNI host glue (:core-engine)
├── plugin-wavetable-android/ # Built-in AAP v0.12.2 wavetable synth service
├── native/
│   ├── engine-core/          # Platform-independent C++17 RT DAW engine, DSP, CLAP, SF2, Vocal
│   ├── plugin-wavetable/     # Built-in C++17 wavetable synth core
│   ├── plugin-clap-pack/     # Bundled ARM64/x86_64 CLAP v1.2 reference plugins
│   └── tests/                # Native C++17 unit, concurrency & WAV render test suite
├── desktop-bridge/           # Windows IridesStudioLink companion & C++17 VST3/CLAP bridge
└── docs/                     # Architecture notes & milestone task plans
```

---

## Documentation & Governance

- [ROADMAP.md](ROADMAP.md) — Long-term development roadmap and desktop-DAW gap analysis
- [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md) — Concrete `0.4.x` stabilization tasks and technical proposals
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Layered architecture and real-time audio design
- [CHANGELOG.md](CHANGELOG.md) — Release history
- [LICENSE](LICENSE) — GNU General Public License v3.0 (`GPL-3.0-only`)
- [TRUST.md](TRUST.md) — Open-source pledge, brand/artwork reservation & human-first AI charter
- [SECURITY.md](SECURITY.md) — Vulnerability reporting, memory-safety design & plugin trust boundaries
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — Open-source attributions, Steinberg VST3 trademark notice & non-bundled vocoder policy

---

## License & Compliance Note

IridesWave is licensed under **GNU GPL v3.0** ([LICENSE](LICENSE)). The name **"IridesWave"**, package ID `com.irideswave.daw`, and official spiral-wave logo remain reserved by **Afufuafa** (see [TRUST.md](TRUST.md)). Third-party non-commercial community vocoder weights (OpenVPI `CC BY-NC-SA 4.0`) are **not** included in this repository or release APKs; see [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
