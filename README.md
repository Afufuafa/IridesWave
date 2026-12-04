<div align="center">

# IridesWave

**Open-Source Mobile-First & Tablet-Landscape Desktop-Class Modular DAW**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.2%20%28Build%2023%29-7B61FF.svg)](CHANGELOG.md)
[![C++17 RT Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Zero--JUCE%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Kotlin + Compose](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF.svg)](app/build.gradle.kts)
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

**IridesWave** (`com.irideswave.daw`) is an open-source, desktop-class digital audio workstation built from the ground up for **Android tablets (landscape-first) and phones**, using a modular workflow, a **zero-JUCE C++17 real-time audio kernel**, native **CLAP v1.2 + AAP v0.12.2** plugin hosting, **OpenUtau + DiffSinger** singing synthesis, a Windows **VST3/CLAP + GPU vocal companion (`IridesStudioLink`)**, and a BYOK human-first AI co-pilot (**Irides Assistant**).

Maintained by **Afufuafa** and permanently licensed under **GNU GPL v3.0 (`GPL-3.0-only`)**. See [TRUST.md](TRUST.md) for our irrevocable open-source, branding, and ethical-AI commitments.

---

## Highlights

- **Morandi Liquid-Glass UI & Material You Monet Theming**
  - Desktop-class multi-track Arrangement & Session workflow tuned for touch tablets and collapsible down to phone portrait (`40dp` track rail, continuous `24dp–150dp` track height).
  - 7 built-in themes including Android 12+ Material You Monet dynamic wallpaper color extraction, 12 accent colors, and live glass blur/radius/contrast tuning.
- **Zero-JUCE C++17 Real-Time Audio Core**
  - Powered by **Oboe / AAudio** low-latency I/O with a platform-independent C++17 DSP kernel (`native/engine-core`).
  - **49 built-in synthesizer presets** (wavetable + physical modeling) plus **78 real multi-sampled GeneralUser GS v2.0.3 SF2 instruments and 8 drum kits** via a shared `TinySoundFont` 16-bit PCM sample pool.
  - **FlexSync** elastic audio time-stretching & pitch-shifting (including `VOCAL_STUDIO` RT-safe cross-correlation WSOLA), 3-band spectral-flux BPM detection, and 60fps live waveform deformation.
  - **Memory-Safety Guardrails**: lock-free SPSC control ring buffer (`LockFreeRingBuffer`), deferred control-thread reclamation (`DeferredReclaimer`), thread-safe JNI engine handle registry (`std::shared_mutex` + `shared_ptr`), and continuous **ASan + UBSan** CI verification.
- **Native ARM64 CLAP v1.2 + AAP v0.12.2 + `IridesStudioLink` Desktop Bridge**
  - Host native Android ARM64 **CLAP v1.2** plugins (bundled with `Irides PolyAnalog` & `Irides Shimmer Space`) and third-party **AAP v0.12.2** plugins (`Vitaloid`, `Surge`, `sfizz`, `Odin2`, etc.).
  - **IridesStudioLink** Windows companion bridges desktop **VST3** (clean-room C++17 COM ABI host, zero Steinberg SDK code) and **CLAP** plugins over Wi-Fi LAN, private VPN (Tailscale / ZeroTier / WireGuard), or ultra-low-latency **USB-C (`adb reverse`)**, plus optional **CUDA / DirectML / CPU GPU DiffSinger cloud vocal rendering**.
- **OpenUtau Dual-Backend Singing Synthesis**
  - Dedicated `TrackType.VOCAL` tracks supporting both **UTAU (`oto.ini` PSOLA)** and **OpenUtau DiffSinger** multi-stage **ONNX Runtime Mobile** inference (`linguistic` -> `pitch` -> `variance` -> `acoustic` -> neural vocoder), plus built-in voicebanks and an optional in-app open-source voicebank/vocoder download manager.
  - 4-way **MIDI <-> Vocal <-> Audio** conversion with C++ pitch/onset/expression extraction and optional AI lyric alignment.
  - Incremental phrase segmentation, Vocaloid-style clip render progress fill, 200 MB disk LRU cache, and 7 drawable vocal expression curves (pitch bend, dynamics, breathiness, gender, tension, vibrato depth & rate).
- **DSH-Inspired Irides Assistant (Human-First BYOK AI Co-Pilot)**
  - Bring Your Own Key (OpenAI-compatible / multi-protocol / local models) with **zero telemetry** and **zero cloud lock-in**.
  - Live workspace context telemetry & automatic mix/pitch/headroom diagnostics, low-token surgical editing tools (humanize, legato, time-scale, lyric array update, clip gain/split/clone), interactive clarification cards, and custom skills — explicitly designed as a technical co-pilot preserving human artistic ownership.
- **Composition, History & Export**
  - **23 musical scales** with a playable 1-octave animated scale piano, unified Piano Roll root-gradient scale glow, and smooth degree-shift animation.
  - **Git-style persistent project snapshot history** with diff inspection and safe checkout rollback.
  - Full-song or range-sliced export to **WAV, MP3, AAC (M4A), FLAC, and MIDI** (with synchronous frame-accurate desktop bridge rendering).

---

## Build & Verify

### 1. Native C++17 Engine Tests (Linux / macOS / Windows, ASan + UBSan)

Verify the real-time audio kernel, built-in wavetable AAP C-ABI plugin, concurrent control-swap memory safety, and offline WAV rendering without needing the Android NDK:

```bash
# Configure with AddressSanitizer + UndefinedBehaviorSanitizer (Linux / Clang / GCC)
cmake -S . -B build-native -G Ninja \
  -DCMAKE_BUILD_TYPE=Debug \
  -DIRIDES_BUILD_TESTS=ON \
  -DIRIDES_ENABLE_SANITIZERS=ON

cmake --build build-native --target irides_engine_tests
ctest --test-dir build-native --output-on-failure
```

For an optimized Release build (also works with MSVC on Windows):

```bash
cmake -S . -B build-native -G Ninja -DCMAKE_BUILD_TYPE=Release -DIRIDES_BUILD_TESTS=ON
cmake --build build-native
ctest --test-dir build-native --output-on-failure
```

### 2. Android App & Kotlin Core Model Tests (Gradle)

Toolchain versions (aligned with `org.androidaudioplugin:androidaudioplugin:0.12.2`):
- **JDK**: 17 / 21 (Temurin recommended)
- **Android Gradle Plugin**: `9.1.0` (Gradle Wrapper `9.3.1`)
- **Android SDK**: `compileSdk = 37`, `targetSdk = 37`, `minSdk = 29` (Android 10+)
- **Android NDK**: `27.2.12479018` + **CMake**: `3.22.1+`

```bash
# Run pure-Kotlin domain model unit tests (no Android SDK/NDK required)
./gradlew :core-model:test --console=plain

# Build debug APK (arm64-v8a & x86_64)
./gradlew :app:assembleDebug

# Install onto a connected Android tablet/phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 3. Windows Companion (`IridesStudioLink` + `IridesBridgeServer`)

Build the native C++17 desktop plugin bridge (VST3 + CLAP) from `desktop-bridge/`:

```powershell
cd desktop-bridge
cmake -S . -B build-msvc -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_COMPILER=cl
cmake --build build-msvc
```

Launch the Morandi web console & tray companion (Python 3 standard library only; optional ONNX Runtime for GPU/CPU DiffSinger rendering):

```powershell
# Start IridesStudioLink (TCP :24860 plugin bridge, HTTP/UDP :24861 console & vocal API)
.\Start-IridesStudioLink.bat

# Optional: enable PC GPU/CPU DiffSinger cloud vocal rendering
pip install onnxruntime-gpu numpy pyyaml       # NVIDIA CUDA
# pip install onnxruntime-directml numpy pyyaml # AMD / Intel Windows DirectML
# pip install onnxruntime numpy pyyaml          # CPU fallback
```

See [desktop-bridge/README.md](desktop-bridge/README.md) for LAN, VPN, and USB-C (`adb reverse`) setup details.

---

## Project Structure

```text
IridesWave/
├── app/                     # Jetpack Compose Android tablet/mobile DAW UI (:app)
├── core-model/              # Pure-Kotlin immutable project/track/clip/scale domain model (:core-model)
├── core-engine/             # Android Oboe/AAP/CLAP/DiffSinger/JNI host glue (:core-engine)
├── plugin-wavetable-android/# Built-in AAP v0.12.2 wavetable synth service (:plugin-wavetable-android)
├── native/
│   ├── engine-core/         # Platform-independent C++17 RT DAW engine, DSP, CLAP, SF2, Vocal
│   ├── plugin-wavetable/    # Built-in C++17 wavetable synth core
│   ├── plugin-clap-pack/    # Bundled native ARM64/x86_64 CLAP v1.2 plugins
│   └── tests/               # Native C++17 unit, concurrency & WAV render test suite
├── desktop-bridge/          # Windows IridesStudioLink tray/web companion & C++17 VST3/CLAP bridge
└── docs/                    # Architecture design & technical notes
```

---

## Documentation & Governance

- [LICENSE](LICENSE) — Official GNU General Public License v3.0 (`GPL-3.0-only`)
- [TRUST.md](TRUST.md) — Irrevocable GPL-3.0 pledge, brand/artwork reservation & human-first AI charter
- [SECURITY.md](SECURITY.md) — Vulnerability reporting, C++17 RT memory-safety architecture & plugin trust boundaries
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — Open-source attributions, Steinberg VST3 trademark notice & non-bundled vocoder policy
- [CHANGELOG.md](CHANGELOG.md) — Release history and detailed `0.4.2` changelog
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Core architecture and real-time audio design

---

## License & Compliance Note

IridesWave is licensed under **GNU GPL v3.0** ([LICENSE](LICENSE)). The name **"IridesWave"**, package ID `com.irideswave.daw`, and official spiral-wave logo remain reserved by **Afufuafa** (see [TRUST.md](TRUST.md)). Third-party non-commercial community vocoder weights (OpenVPI `CC BY-NC-SA 4.0`) are **not** included in this repository or release APKs; see [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
