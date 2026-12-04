# Security Policy

## Supported Versions

Security fixes and memory-safety hardening are maintained on the latest release branch:

| Version | Supported |
| --- | --- |
| `0.4.2` (current) | Yes |
| `< 0.4.2` | No — please upgrade to `0.4.2` |

---

## Reporting a Vulnerability

If you discover a security vulnerability (such as a native memory-safety crash/UAF, remote bridge protocol flaw, path traversal in archive importers, or credential leak):

1. **Preferred — Private Report**: Open a private **GitHub Security Advisory** ("Report a vulnerability") on this repository so the issue can be triaged and patched before public disclosure.
2. **Non-Sensitive Hardening / Bugs**: For non-exploitable hardening suggestions or sanitizer findings without sensitive impact, you may open a regular GitHub Issue.
3. **Never Post Secrets**: Do not include API keys, private tokens, keystore files, or live network credentials in issues, logs, or pull requests.

Please include:
- IridesWave version and build number (e.g., `0.4.2`, Build 23);
- Device / Android version (or desktop OS for `IridesStudioLink`);
- Minimal reproduction steps, crash stack traces, or ASan/UBSan output.

---

## C++17 Real-Time Engine Memory Safety Architecture

IridesWave's audio engine (`native/engine-core` and `core-engine`) operates under strict real-time constraints where audio callbacks must never block, allocate, or race with UI/JNI control threads. As of `0.4.2`, the engine enforces four complementary safety guardrails:

1. **Lock-Free SPSC Control Ring Buffer (`LockFreeRingBuffer`)**
   - Defined in `native/engine-core/include/irideswave/core/LockFreeRingBuffer.h`.
   - Transports parameter changes, transport state updates, and MIDI/UMP events from the control thread to the real-time audio callback without mutex locks or audio-thread heap allocations.
2. **Deferred Control-Thread Reclamation (`DeferredReclaimer`)**
   - Atomic `std::shared_ptr` swaps across `Track` (device chains, audio clips, pitch envelopes), `ArrangementPlayer`, `SessionLauncher`, and `OpenUtauVocalNode` route retired objects into a deferred reclamation queue drained exclusively on the control thread.
   - Prevents `shared_ptr` destructors, memory frees, and plugin teardowns from ever running on the real-time audio callback thread, eliminating cross-thread teardown crashes and audio dropouts.
3. **Opaque Thread-Safe JNI Engine Handle Registry (`IridesEngineJni.cpp`)**
   - Implemented in `core-engine/src/main/cpp/IridesEngineJni.cpp`.
   - Replaces raw native pointer casting across the Kotlin/JNI boundary with a `std::shared_mutex`-protected monotonic handle registry storing `std::shared_ptr` references, preventing Use-After-Free (UAF) races during concurrent engine destruction and lifecycle transitions.
4. **Continuous Native ASan + UBSan Verification in CI**
   - `.github/workflows/ci.yml` compiles and runs the native C++17 engine test suite (`irides_engine_tests`, including concurrent render and control-swap stress tests) with AddressSanitizer (`ASan`) and UndefinedBehaviorSanitizer (`UBSan`) enabled via `-DIRIDES_ENABLE_SANITIZERS=ON` on every push and pull request.

---

## External Native Plugin & Companion Bridge Security Boundary

Audio plugins execute native binary code and represent an explicit trust boundary:

- **In-Process Android ARM64 `.clap` Plugins**: Loaded directly via `dlopen` into IridesWave's process address space. Only import `.clap` binaries from trusted developers.
- **Android Audio Plugins (AAP v0.12.2)**: Run inside separate Android plugin APK service processes, benefiting from Android OS process and UID isolation.
- **Desktop Companion (`IridesStudioLink` / `IridesBridgeServer`)**:
  - Hosts desktop `.vst3` and `.clap` plugins inside a dedicated PC process separate from the mobile device, isolating the Android DAW from desktop plugin crashes or instability.
  - Communicates over TCP port `24860` (binary audio/MIDI bridge), UDP port `24861` (optional LAN discovery), and HTTP port `24861` (web console & optional DiffSinger vocal rendering).
  - **Network Exposure Guidance**: Use `IridesStudioLink` only on trusted private LANs, encrypted private VPNs (e.g., Tailscale, ZeroTier, WireGuard), or **USB-C loopback (`adb reverse` -> `127.0.0.1`)**. Do **not** expose ports `24860` or `24861` directly to the public internet.

## BYOK AI Assistant & Local Data Hygiene

- API keys configured for Irides Assistant are stored locally on the device and transmitted only to the LLM endpoint explicitly chosen by the user.
- Project files, audio stems, and lyrics are never uploaded to any IridesWave-operated server.
