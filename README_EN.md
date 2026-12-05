<div align="center">

<img src="docs/irideswave_icon.png" width="128" alt="IridesWave Logo" />

# IridesWave

**Open-Source Modular Digital Audio Workstation (DAW) for Android Tablets**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.3%20%28Pre--1.0%29-7B61FF.svg)](CHANGELOG.md)
[![Audio Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Oboe%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%28API%2029%2B%29-3DDC84.svg)](gradle/libs.versions.toml)

[简体中文](README.md) | **English**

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

> [!CAUTION]
> **Serious Warning (`v0.4.3` Extremely Unstable Plugins & Experimental Subsystems)**
>
> The following subsystems in `v0.4.3` remain **Beta / Experimental** with severe known defects. **Do NOT rely on them for serious music production or critical projects:**
>
> - **AAP / CLAP Plugin Hosting (& Desktop Bridge) [EXTREMELY UNSTABLE]**: In `v0.4.3`, **AAP (Android Audio Plugin) and external plugin hosting remain extremely unstable**. You may frequently encounter **audio popping/crackling, unresponsive parameter controls, parameter state loss or unexpected resets, broken/unusable native UIs, out-of-memory (OOM) terminations, and host crashes**.
> - **Singing Synthesis (OpenUtau / DiffSinger / Traditional UTAU) [Experimental]**: High mobile CPU/RAM overhead with frequent OOM or long stalls, pitch/octave errors, unstable pitch bends, phoneme transition artifacts, incomplete voicebank compatibility, and audio glitches.
> - **Audio-to-MIDI / Audio-to-Vocal / Lyrics ASR / Neural Audio Processing (Local ONNX Model Hub) [Experimental]**: Pitch and onset detection frequently suffer from octave errors, missed or spurious notes, and timing drift; lyrics recognition and denoise/separation output depend heavily on source quality and reverb. Use for rough draft reference only.
>
> Always save and export a `.irsp` project archive backup before testing any of these features.

---

**IridesWave** (`com.irideswave.daw`) is an open-source modular digital audio workstation built for **Android tablets (landscape-first)** (with experimental phone support). It combines a multi-track arrangement & device-chain workflow, a **C++17 real-time audio engine (without JUCE)**, a 5-tab hierarchical Library, single-folder projects with `.irsp` archives, multi-format audio/MIDI export, experimental **CLAP v1.2** and **AAP v0.12.2** plugin hosting, experimental **OpenUtau / DiffSinger / UTAU** singing synthesis and categorized local ONNX audio recognition & processing model hub, an optional Windows desktop companion (**`IridesStudioLink`**), and an optional BYOK AI co-pilot (**Irides Assistant**).

Maintained by **Afufuafa** and permanently licensed under **GNU GPL v3.0 (`GPL-3.0-only`)**. See [TRUST.md](TRUST.md) for open-source, trademark/artwork, and ethical-AI commitments.

---

## Screenshots (`v0.4.3` Real Android Tablet Captures)

| Multi-Track Arrangement & 5-Tab Hierarchical Library | Horizontal Device Rack & BYOK Irides Assistant |
| :---: | :---: |
| ![Arrangement & Library](docs/screenshots/01_arrangement_library.jpg) | ![Device Rack & Irides Assistant](docs/screenshots/02_device_rack_assistant.jpg) |
| **DiffSinger Vocal Track, Rendered Pitch & Dynamics (DYN) Curve** | **Full 0–127 Piano Roll & Pitch/Parameter Automation** |
| ![DiffSinger Vocal Synthesis](docs/screenshots/03_vocal_synthesis_pianoroll.jpg) | ![Piano Roll & Automation](docs/screenshots/04_pianoroll_automation.jpg) |

> *Captured directly on a landscape Android tablet running `v0.4.3` (click any image to view full resolution).*

---

## Audio & Music Capabilities

### 1. Real-Time Audio Engine & Built-In Instruments / FX
- **C++17 Real-Time Kernel (`native/engine-core`)**: Platform-independent audio engine driven by **Oboe / AAudio** on Android, using a lock-free SPSC control ring buffer (`LockFreeRingBuffer`), deferred control-thread reclamation (`DeferredReclaimer`), thread-safe JNI handle management, and CI **ASan + UBSan** native tests.
- **Built-In Sound Sources**:
  - **49 built-in synthesizer presets** (wavetable and lightweight physical-modeling synths).
  - **GeneralUser GS v2.0.3 SoundFont2** bank (78 melodic instruments + 8 drum kits) loaded on demand via `TinySoundFont` using a shared 16-bit PCM pool.
- **Built-In Insert & Return Effects**: Multi-mode filter, 3-band EQ, compressor, chorus, saturation/drive, stereo ping-pong delay, and stereo reverb; plus 2 fixed master return buses (Delay & Reverb).

### 2. Sequencing, Piano Roll, 88-Key Touch Piano & Audio Editing
- **Track Types**: MIDI tracks, Audio tracks, dedicated Vocal tracks (`TrackType.VOCAL`), and logical Group tracks.
- **Full-Range Piano Roll (MIDI 0–127), Live Automation Envelopes & 88-Key Touch Piano**:
  - Full **0–127** MIDI pitch range (`C-1`–`G9`), single-finger Hand/Pan mode, touch note editing, note quantization (`1/4`–`1/32`, triplets, strength & swing), 23 musical scales with highlighting, and chord/bass/drum pattern generators.
  - Pitch Bend plus 7 ordinary parameter automation envelopes (Clip Gain, Pan, Filter Cutoff/Resonance, Wavetable Morph, Delay/Reverb Sends) live in the C++17 DSP engine with forward-only breakpoint semantics and strict 2/3-finger rejection.
  - Built-in playable **88-key tablet touch piano** plus external USB MIDI hardware keyboard input.
- **Audio Clips, Fade In/Out & FlexSync**:
  - Async non-blocking audio import and microphone recording, per-clip **Fade In / Fade Out** handles and curves, plus automatic Equal-Power crossfade on overlapping same-track audio clips.
  - **FlexSync** real-time time-stretching and pitch-shifting (including a real-time cross-correlation WSOLA mode for tonal/vocal material) and 3-band spectral-flux BPM estimation.
- **5-Tab Hierarchical Library**: Five horizontal tabs (**Projects / Instruments / Effects / Plugins / Audio**) with nested folder trees, drag-to-folder organization, seekable preview scrubbers, tab-scoped search, favorites filter (`★`), custom item colors, and multi-select batch actions; defaults to launching directly into the Studio with the last project restored.

### 3. Project Storage, Crash Auto-Recovery & Multi-Format Export
- **Single-Folder Projects & `.irsp` Archives**: Local projects use a `projects/<ProjectName>/` folder structure (`project.irides` with forward/backward-compatible Schema v5, relative `samples/`, `snapshots/`, and `preview.wav`), with `Collect All` asset gathering, public/private audio usage audits, SAF custom storage directory support, self-contained `.irsp` ZIP archives, and Git-style project history snapshots.
- **Crash Auto-Recovery & Persistent Crash Logs**: 4-second debounced recovery snapshots with async restart recovery, async-signal-safe POSIX native crash logging (`native_crash.log`), synchronous JVM crash log flushing, and Android 11+ process exit reason tracking.
- **Multi-Format Audio & MIDI Export**: Full-song, range, or single-track export to **WAV** (`16/24/32-bit Float`), **MP3** (`128–320k`), **M4A** (**AAC-LC / HE-AAC / Apple Lossless ALAC**), **FLAC** (`16/24-bit`), and **MIDI (`.mid`)**, with configurable sample rate (`44.1k / 48k / 88.2k / 96k`), bit depth, bitrate, and full UTF-8 metadata.

### 4. Plugin Hosting & Windows Companion (`IridesStudioLink`) [EXTREMELY UNSTABLE]
> **Reminder**: In `v0.4.3`, **AAP / CLAP / bridged plugin hosting remain extremely unstable** and may cause **audio popping/crackling, unresponsive parameter controls, parameter loss/reset, broken native GUIs, or crashes**. Treat plugin hosting strictly as an experimental preview.

- **Native Android ARM64 CLAP v1.2**: Loads local ARM64 `.clap` plugins (ships with two small reference plugins: `Irides PolyAnalog` and `Irides Shimmer Space`) with auto-generated parameter controls.
- **Android Audio Plugin (AAP v0.12.2)**: Discovers and hosts third-party sandboxed AAP plugin APKs (such as `Vitaloid`, `Surge`, `sfizz`, `Odin2`, `Dexed`) with parameter mapping and embedded (`SurfaceControlViewHost`) / external Activity native GUI hosting (extremely unstable).
- **Windows Companion (`IridesStudioLink`, `desktop-bridge/`)**: Bridges desktop **VST3** (clean-room C++17 COM ABI host, no Steinberg SDK code) and **CLAP** plugins over LAN, private VPN, or **USB-C (`adb reverse`)**, supporting live streaming, desktop plugin GUI opening, and synchronous block-by-block offline rendering during export.

### 5. Singing Synthesis & Categorized Local ONNX Model Hub [Beta / Experimental]
- **DiffSinger (ONNX Runtime Mobile / PC Offload)**: Multi-stage ONNX inference (`linguistic` → `pitch` → `variance` → `acoustic` → neural vocoder) on device or offloaded to a Windows PC (CUDA / DirectML / CPU) via `IridesStudioLink`.
- **Traditional UTAU (`oto.ini`)**: Experimental support for `Shift-JIS / GBK / UTF-8 / UTF-16` encoding detection, `prefix.map` / `character.yaml` / `.frq` parsing, and formant-preserving TD-PSOLA synthesis.
- **Categorized Local ONNX Recognition & Audio Processing Model Hub**: On-demand downloadable models covering **Audio-to-MIDI (Basic Pitch)**, **Vocal Pitch (SwiftF0 / CREPE-Tiny / PESTO / FCPE)**, **Offline Lyrics ASR (SenseVoice-Small / Paraformer-ZH)**, and **Audio Processing (GTCRN / DPDFNet2 48kHz Denoise, UVR MDX-Net De-reverb & Vocal Extraction)**.

### 6. Optional BYOK AI Co-Pilot (Irides Assistant)
- **Bring Your Own Key (BYOK)**: Connects directly to user-configured OpenAI-compatible or local LLM endpoints; **no telemetry and no required cloud service**.
- **Scope**: Reads current project context (tracks, notes, scale, tempo, simple mix/pitch diagnostics) and proposes structured, undoable DAW edits (note transforms, chord/groove generation, clip/track/mixer actions, lyric updates) or interactive clarification questions.

---

## Current Implementation Status & Known Limitations

IridesWave is an active pre-1.0 work in progress. Below is an honest summary of **`v0.4.3`**:

| Area | Current Status | Known Limitations |
|---|---|---|
| **Sequencing, Piano Roll & 88-Key Piano** | Working (early) | Loop-wrap silence fixed; full 0–127 Piano Roll, Hand/Pan mode, Quantize, 7-lane clip parameter automation in C++17 DSP, and 88-key touch piano implemented; no dedicated track-level automation lanes yet; fixed global BPM and time signature. |
| **Audio Editing & Sampling** | Working (basic) | Async audio loading, media usage audits, Clip Fade In/Out, automatic Equal-Power crossfade, and FlexSync implemented; no built-in Sampler or Drum Rack yet; no track freeze or take comping. |
| **Mixing & Routing** | Basic | Group tracks are currently **logical parameter propagation**, not true audio summing buses; only 2 fixed Return buses; no dedicated Mixer View; no sidechain routing; no Plugin Delay Compensation (PDC). |
| **Project Storage, Recovery & Export** | Implemented (early) | Single-folder projects, `.irsp` archives, SAF custom storage, async crash auto-recovery, 5-tab Library (with drag-to-folder & preview scrubbers), and WAV/MP3/M4A(AAC-LC/HE-AAC/ALAC)/FLAC/MIDI export are live; edge cases in long-project migration and export still require field testing. |
| **AAP / CLAP Plugins & Desktop Bridge** | **EXTREMELY UNSTABLE (Beta / Experimental)** | **AAP and external plugins remain extremely unstable in `v0.4.3` — audio popping/crackling, unresponsive parameter controls, parameter state loss/reset, broken native UIs, and crashes occur frequently.** Native `.clap` plugins still run in-process (third-party crash/OOM takes down the app). Not suitable for serious production. |
| **Singing Synthesis (OpenUtau / DiffSinger / UTAU)** | **Beta / Experimental (Unstable)** | Heavy mobile CPU/RAM usage with frequent OOM or long stalls, pitch/octave errors, unstable pitch bends, phoneme transition artifacts, and partial voicebank compatibility; community vocoders (`CC BY-NC-SA 4.0`) are not bundled. |
| **Audio-to-MIDI / Vocal / Lyrics / Audio Processing** | **Beta / Experimental (Low Accuracy)** | Powered by the local ONNX model hub and DSP analysis; prone to octave errors, missed/spurious notes, timing drift, inaccurate lyrics, and separation artifacts. Draft reference only. |
| **Phone Portrait Layout** | Experimental / low priority | Designed for landscape tablets first; phone portrait layout remains cramped and incomplete. |

---

## Development Status & Roadmap

Development is focused on **stabilizing `0.4.x`** before starting `0.5.0`:

- **`0.4.x` Stabilization (Current Focus — see [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md))**:
  - Continue hardening single-folder projects / `.irsp` archives, multi-format export, 5-tab Library, Clip Fade In/Out, 0–127 Piano Roll, 88-key touch piano, crash auto-recovery, and signed/R8-optimized Release builds.
  - Stabilize Beta subsystems (AAP/CLAP hosting, singing synthesis, audio/lyrics recognition) for crash safety, memory usage, and pitch accuracy.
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

# Build Release APKs (arm64-v8a / x86_64 / universal splits)
./gradlew :app:assembleRelease

# Install to a connected ARM64 Android tablet/device
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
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
└── docs/                     # Architecture notes, icon assets & milestone task plans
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

IridesWave is licensed under **GNU GPL v3.0 (`GPL-3.0-only`)** ([LICENSE](LICENSE)). The name **"IridesWave"**, package ID `com.irideswave.daw`, and official spiral-wave logo remain reserved by **Afufuafa** (see [TRUST.md](TRUST.md)). Third-party non-commercial community vocoder weights (OpenVPI `CC BY-NC-SA 4.0`) are **not** included in this repository or release APKs; see [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
