# Third-Party Open-Source Licenses & Sound Bank Attributions

IridesWave (`com.irideswave.daw`, licensed under GNU GPL v3.0) incorporates or interoperates with the following open-source libraries, freely distributable sound banks, and open audio standards.

---

## 1. TinySoundFont (`tsf.h`) — MIT License
- **Author**: Bernhard Schelling (based on SFZero by Steve Folta)
- **Repository**: https://github.com/schellingb/TinySoundFont
- **License**: MIT License

```text
Copyright (C) 2017-2023 Bernhard Schelling (Based on SFZero, Copyright (C) 2012 Steve Folta)

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal in
the Software without restriction, including without limitation the rights to
use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies
of the Software, and to permit persons to whom the Software is furnished to do
so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
```

---

## 2. GeneralUser GS v2.0.3 (`GeneralUser-GS.sf2`) — GeneralUser GS License v2.0
- **Author**: S. Christian Collins
- **Website**: https://www.schristiancollins.com
- **Repository**: https://github.com/mrbumpy409/GeneralUser-GS
- **License Summary**: Provided free of charge for private and commercial music creation and explicitly permitted for bundling and redistribution inside open-source and commercial software projects.

```text
GeneralUser GS v2.0.3 — License v2.0
You may use GeneralUser GS without restriction for your own music creation,
private or commercial. This SoundFont bank is provided to the community free of
charge. Please feel free to use it in your software projects, and to modify the
SoundFont bank or its packaging to suit your needs.
```

---

## 3. Oboe — Apache License 2.0
- **Author**: Google LLC
- **Repository**: https://github.com/google/oboe
- **Usage in IridesWave**: Low-latency Android AAudio / OpenSL ES real-time audio I/O driver (`com.google.oboe:oboe`).

---

## 4. Android Audio Plugin (AAP) — MIT License
- **Author**: Atsushi Eno & contributors
- **Repository**: https://github.com/atsushieno/aap-core
- **Usage in IridesWave**: Standard AAP v0.12.2 plugin hosting, Compose UI integration, and built-in wavetable synth plugin service (`org.androidaudioplugin:androidaudioplugin`, `androidaudioplugin-ui-compose`).

---

## 5. `libcxx-provider` — MIT License
- **Author**: Atsushi Eno
- **Artifact**: `dev.atsushieno:libcxx-provider`
- **Repository**: https://github.com/atsushieno/libcxx-provider
- **Usage in IridesWave**: Supplies a unified Android NDK `libc++_shared.so` runtime aligned with `aap-core` v0.12.2 Prefab native binaries.

---

## 6. CLAP (Clever Audio Plugin) API Specification v1.2 — MIT License
- **Authors**: Alexandre Bique, Urs Heckmann (u-he), Bitwig GmbH & free-audio contributors
- **Repository**: https://github.com/free-audio/clap
- **Usage in IridesWave**: `native/engine-core/include/irideswave/clap/clap_abi.h` implements the open CLAP v1.2 C ABI specification so IridesWave can host native ARM64 CLAP plugins on Android and desktop CLAP plugins via `IridesBridgeServer`. CLAP is an open industry standard created by the `free-audio` community, not a proprietary IridesWave invention.

```text
Copyright (c) 2021-present Alexandre Bique and CLAP contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
```

---

## 7. Jump3r (Java LAME MP3 Encoder) — LGPL v2.1 or later (LGPL-2.1+)
- **Artifact**: `de.sciss:jump3r`
- **Repository**: https://github.com/Sciss/jump3r
- **Usage in IridesWave**: On-device MP3 audio export encoder.

---

## 8. OkHttp — Apache License 2.0
- **Author**: Square, Inc.
- **Repository**: https://github.com/square/okhttp
- **Usage in IridesWave**: HTTP client for the BYOK Irides Assistant, `IridesStudioLink` companion API, and optional user-initiated vocal resource downloads.

---

## 9. ONNX Runtime Mobile (`onnxruntime-android`) — MIT License
- **Author**: Microsoft Corporation & contributors
- **Repository**: https://github.com/microsoft/onnxruntime
- **Usage in IridesWave**: Powers on-device neural inference for user-imported OpenUtau DiffSinger (`.onnx` + `dsconfig.yaml`) singing voicebanks.

---

## 10. Kotlin, Kotlinx Coroutines, AndroidX & Jetpack Compose — Apache License 2.0
- **Authors**: JetBrains s.r.o. (Kotlin & `kotlinx.coroutines`) and Google LLC / The Android Open Source Project (AndroidX & Jetpack Compose)
- **Repositories**:
  - https://github.com/JetBrains/kotlin
  - https://github.com/Kotlin/kotlinx.coroutines
  - https://github.com/androidx/androidx
- **Usage in IridesWave**: Application language runtime, structured concurrency, core Android libraries, and the declarative Compose Material 3 tablet/mobile UI.

---

## Trademark & Clean-Room Compatibility Notices

### Steinberg VST3 Trademark Notice
- `IridesBridgeServer` / `IridesStudioLink` implements a clean-room C++17 COM binary ABI host (`desktop-bridge/Vst3PluginNode.h` and `desktop-bridge/Vst3PluginNode.cpp`) containing **zero Steinberg SDK source code**.
- **VST is a registered trademark of Steinberg Media Technologies GmbH.**

---

## Architectural Acknowledgements & Non-Bundled Community Assets

- **OpenUtau Voicebank Format & DiffSinger ONNX Singing Synthesis Ecosystem** (`stakira/OpenUtau`, https://github.com/stakira/OpenUtau, MIT License; `openvpi/DiffSinger`, https://github.com/openvpi/DiffSinger, Apache-2.0; `MoonInTheRiver/DiffSinger`, https://github.com/MoonInTheRiver/DiffSinger, MIT License; UTAU `oto.ini` specification by Ameya/Ayame):
  IridesWave's OpenUtau-compatible vocal track, `.zip`/`.oudep` importer, Mandarin/Japanese/English G2P phonemizer, and multi-stage ONNX Runtime Mobile DiffSinger inference engine (`linguistic.onnx` / `pitch.onnx` / `variance.onnx` / `acoustic.onnx` + `vocoder.onnx`) are built to interoperate with the open-source OpenUtau / OpenVPI DiffSinger ecosystem. All credit for these standards and upstream models belongs to their original authors and community.

- **OpenVPI DiffSinger Community Vocoders (`CC BY-NC-SA 4.0`) — NOT Bundled**:
  > **Important Compliance Notice**: OpenVPI DiffSinger Community Vocoder model weights (`NSF-HiFiGAN`, `PC-NSF-HiFiGAN`, licensed under **Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International — `CC BY-NC-SA 4.0`**) are **NOT bundled** in this Git repository or in any IridesWave APK / release binary (`desktop-bridge/studio-link/vocoders/` and `*.onnx` are excluded by `.gitignore`). Users who wish to use community neural vocoders or DiffSinger voicebanks download them optionally and directly from their upstream repositories under each project's own license terms:
  - **OpenVPI NSF-HiFiGAN / PC-NSF-HiFiGAN Vocoders** (`CC BY-NC-SA 4.0`): https://github.com/openvpi/vocoders (OpenVPI Community)
  - **Kouon NSF-HiFiGAN Vocoder**: https://github.com/Kouon-Vocoder-Project/Kouon_Vocoder
  - **Chiaki Multilingual DiffSinger Voicebank**: https://huggingface.co/chiakic/chiaki-diffsinger (`chiakic`)
  - **SPORE DiffSinger Voicebank**: https://github.com/knoxstation/SPORE (`knoxstation`)

- **IridesBridge / IridesStudioLink (LAN / USB-C PC Plugin Bridge)**:
  Our clean-room C++17 TCP/UDP remote plugin bridge (`BridgeProtocol.h`, `RemoteBridgeNode`, `IridesBridgeServer`) draws conceptual inspiration from open-source remote plugin hosting projects such as **AudioGridder** (https://github.com/apohl79/audiogridder, MIT License), implemented independently from scratch for IridesWave's mobile-to-PC workflow.
