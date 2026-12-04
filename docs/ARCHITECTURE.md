# IridesWave — Android Tablet Ableton-Style DAW 底层架构与可行性设计

## 1. 需求拆解与可行性结论

### 核心目标
打造一款**面向安卓大屏平板（横屏优先）**、采用 **Ableton Live 风格工作流**（Session View Clip 矩阵 + 底部横向 Device Chain 机架 + Mixer + 可扩展 Arrangement View）、支持 **AAP（Audio Plugins For Android, v0.12.2）** 生态，并内置 **Vital 风格开源波表合成器（以标准 AAP 插件形态接入）** 的现代轻量 DAW。

### 开源内核调研与技术选型对比（截至 2026 年底实测）

| 候选内核 | 协议 | Android / AAP 适配现状 | 优势 | 局限与风险 | 结论 |
|---|---|---|---|---|---|
| **Tracktion Engine** (`Tracktion/tracktion_engine`) | GPLv3 / 商业双许可 | 仅实验性移植 (`LMN-3-DAW-Android`、`aap-juce-magda`)，需对 PlayHead 非 RT 原语打补丁 | 桌面 DAW 功能极全 | GPLv3 传染性强；强绑定 JUCE（UI 层不适合现代 Jetpack Compose）；Android 构建链极其沉重 | **不推荐作为主内核** |
| **UAPMD** (`atsushieno/uapmd` + `uapmd-kmp`) | MIT | 原生支持 AAP/VST3/CLAP/LV2/AUv3 + MIDI 2.0 UMP + DAG + 延迟补偿 + Warp | 架构先进、MIT 协议、2026 年极活跃 | 偏传统 Timeline 音序器，无 Ableton Session Clip 实时量化引擎；Android 构建强依赖从源码本地发布 `aap-core`/`aap-ara` 到 MavenLocal，纯 Vibe 迭代门槛偏高 | **可作为二期参考（特别是 ARA/Warp/跨平台桌面扩展）** |
| **Oboe 1.11 + AAP Core 0.12.2 + 自研模块化 C++17 核心**（参考 `meteaurestudios/greenhouse` 宿主模式） | Apache-2.0 / MIT | **Maven Central 直接提供 Prefab AAR** (`com.google.oboe:oboe:1.11.0`, `org.androidaudioplugin:androidaudioplugin:0.12.2`)，开箱即用 | 零 GPL 传染；纯 C++17 音频核跨平台可本地单测；原生适配 Ableton Session View 实时量化架构；与 Jetpack Compose 平板 UI 完美解耦 | 需自建核心音序器与混音图（但结构极清晰，AI 可高质量一次性打牢） | **首选方案（本架构采用）** |

### 关于 Vital / 波表合成器的可行性分析
1. 社区已有 `atsushieno/aap-juce-vital`（"Vitaloid", GPLv3），证明 Vital 的 DSP 可跑在 Android AAP 上。
2. 但 Vitaloid 官方 README 明确指出三大硬伤：
   - **桌面 JUCE GUI 在触屏平板上几乎无法手指操控，且存在裁切与文件对话框崩溃**；
   - **官方预置非开源**，开源编译版无出厂音色；
   - **GPLv3 强传染** + 需维护老旧 JUCE 6.x 补丁栈，纯 Vibe 开发极易卡死在 CMake/JUCE 编译报错上。
3. **最优解（双轨并行）**：
   - **内置一等公民音源：`IridesWavetable`（MIT/自研纯 C++17，Vital 架构启发）** —— 双频带受限 Mipmapped 波表振荡器（Morph 扫描 + 7 声部立体声 Unison + Sub + Noise）+ 零延迟反馈（ZDF/TPT）多模式滤波器 + 双 ADSR + 双 LFO + 调制矩阵 + 内置 Chorus/Stereo Delay。
   - **它本身就是标准 AAP v0.12.2 插件**：完整实现 `GetAndroidAudioPluginFactory()`、`aap_metadata.xml`、`AudioPluginService.V4`、MIDI 2.0 UMP 输入、Parameters 扩展与 State 序列化。在宿主中支持**进程内直连（零 Binder 延迟）**与**跨进程沙箱 AAP 服务**两种挂载模式。
   - **完全兼容第三方 AAP 插件**：宿主内置标准 `AapHostManager` + `AapRemoteProcessor`，用户只要在平板上安装了 `Vitaloid`、`aap-juce-surge`、`aap-juce-odin2`、`aap-juce-vaporizer2`、`aap-lv2-sfizz` 等任意 AAP 插件 APK，即可直接在 Device Chain 中扫描加载并打开其参数面板或原生插件视图。

### 纯 Vibe 开发可行性与预算评估（预算 <= 100 元人民币）
- **结论：完全可行，且 100 元以内绰绰有余做出高质量可运行 Demo！**
- **成本拆解**：
  - 核心架构 + C++ 音频引擎 + 波表合成器 + 测试套件（本阶段由高阶模型一次打牢）：约 10~25 元 Token 消耗；
  - Android Gradle NDK 实机调优 + 平板 UI 打磨（Piano Roll 手势编辑、触控旋钮手感、第三方 AAP UI 嵌入、工程保存/导出 WAV）：使用中档/高性价比模型迭代 20~40 轮，约 20~50 元；
  - 零额外云服务/商业 SDK 费用（全栈 MIT/Apache-2.0 开源）。
- **成功关键**：必须先把**底层实时线程模型、无锁通信、音频图抽象、AAP 插件接口、可本地独立验证的 C++ 核心**设计干净。底层不返工，后续 UI 与功能全都可以低成本并行 Vibe 迭代。

---

## 2. 总体分层架构

```
┌────────────────────────────────────────────────────────────────────────────┐
│ :app (Jetpack Compose — Android Tablet Landscape-First Ableton Live UI)    │
│  ├── Top TransportBar (BPM / Play / Stop / Quantize / CPU / Master Peak)   │
│  ├── Center SessionGrid (Tracks x Scenes Clip Matrix + Mixer Strips)       │
│  ├── Bottom DeviceRack (Horizontal Device Chain + IridesWavetable UI + AAP)  │
│  └── Overlay: PianoRoll Editor / Multitouch Tablet MIDI Keyboard           │
└───────────────────────────────┬────────────────────────────────────────────┘
                                │ StateFlow / Intents (Unidirectional Data Flow)
┌───────────────────────────────▼────────────────────────────────────────────┐
│ :core-model (Pure Kotlin Domain Schema — Immutable Project/Track/Clip)     │
└───────────────────────────────┬────────────────────────────────────────────┘
                                │ JNI Bridge (IridesAudioEngine.kt <-> JNI)
┌───────────────────────────────▼────────────────────────────────────────────┐
│ :core-engine (Android Native Host Glue)                                    │
│  ├── OboeAudioDriver (AAudio LowLatency/Exclusive, Auto-Restart)           │
│  ├── AapHostManager.kt (Service Discovery, Sandboxed Crash Recovery)       │
│  └── AapRemoteProcessor.cpp (aap::PluginClient -> AudioNode Adapter)       │
└───────────────────────────────┬────────────────────────────────────────────┘
                                │ Pure C++17 Interface (Zero Android Deps)
┌───────────────────────────────▼────────────────────────────────────────────┐
│ native/engine-core (Platform-Independent Real-Time DAW Kernel)             │
│  ├── LockFreeRingBuffer<T, N>  (UI/Control -> Audio & Telemetry Back)      │
│  ├── TransportClock            (Sample-accurate PPQN / Bar:Beat / Loop)    │
│  ├── SessionLauncher           (Ableton Quantized Clip & Scene Engine)     │
│  ├── Track & DeviceChain       (Instrument -> Audio FX Chain -> Sends)     │
│  ├── Return Bus & Master Bus   (Stereo Delay/Reverb + Soft-Clip Limiter)   │
│  └── PluginProcessor / LocalAapAdapter (Unified DSP / AAP ABI Host)        │
└───────────────────────────────┬────────────────────────────────────────────┘
                                │ AAP v0.12.2 C ABI / AudioNode
┌───────────────────────────────▼────────────────────────────────────────────┐
│ native/plugin-wavetable (+ :plugin-wavetable-android AAP Service)          │
│  ├── WavetableBank (Band-limited Mipmapped 5-Table Morph Engine)           │
│  ├── WavetableSynth (16-Voice Poly, 2xOSC, Unison, ZDF SVF, 2xADSR, 2xLFO) │
│  └── IridesWavetableAap (GetAndroidAudioPluginFactory + AudioPluginService)  │
└────────────────────────────────────────────────────────────────────────────┘
```

---

## 3. 实时音频安全契约（Real-Time Safety Contract）

音频回调线程（Oboe `onAudioReady`）拥有严格硬实时截止时间（例如 48kHz / 128 frames ≈ **2.66ms**）。本架构强制执行以下铁律：

1. **零锁（No Mutex / No Syscall）**：控制线程与音频线程之间只通过单生产者单消费者无锁队列 `LockFreeRingBuffer` 传递固定大小 `EngineCommand`（播放/停止、BPM 调整、触发 Clip/Scene、实时 MIDI 音符、参数调制、Mute/Solo/Volume/Pan）。
2. **零堆分配（No `new` / `malloc` / `std::vector` 扩容）**：所有音频缓冲、音轨槽位、MIDI 事件队列、合成器 16 个复音均在 `prepare()` 阶段预分配固定容量。
3. **防次正规数抖动（`ScopedNoDenormals`）**：每次音频回调入口自动开启 ARM64 `FPCR.FZ` 或 x86 `MXCSR FTZ+DAZ`，避免滤波器衰减尾部引发 10x CPU 尖峰。
4. **不可信插件输出净化（Output Sanitization）**：来自第三方跨进程 AAP 插件的采样块统一经过 `std::isfinite` 清洗与软削波限幅，防止单个插件输出 NaN/Inf 炸毁整条母线或损伤用户听力。
5. **跨进程插件崩溃隔离**：遵循 AAP 沙箱进程模型，每个 AAP 插件运行在独立 `AudioPluginService` 进程；若插件崩溃，`AapHostManager` 监听断开事件并安全将其槽位旁路（Bypass），DAW 主进程与其余轨道持续播放不中断。

---

## 4. 模块与目录职责

| 目录 / 模块 | 语言 / 构建 | 职责 | 可独立测试 |
|---|---|---|---|
| `native/engine-core` | C++17 / CMake | 跨平台 DAW 核心内核（时钟、Session Launcher、音轨、混音、内置 FX、AAP 适配器） | **是（桌面 CTest）** |
| `native/plugin-wavetable` | C++17 / CMake | Vital 风格波表合成器 DSP + 标准 AAP v0.12.2 C ABI 导出 | **是（桌面 CTest）** |
| `native/tests` | C++17 / CMake | 全链路单测 + 4 小节 Ableton Session 离线渲染 WAV 验证 | **是（直接运行）** |
| `core-model` | Kotlin / Gradle | 不可变工程模型、Clip/Scene/Track/Device Schema、Demo 工程工厂 | **是（JVM JUnit）** |
| `core-engine` | Kotlin + C++ / AGP | Oboe 驱动、AAP v0.12.2 远程宿主、JNI 桥接、响应式 `IridesAudioEngine` | Android NDK |
| `plugin-wavetable-android` | Kotlin + C++ / AGP | 标准 AAP v0.12.2 `AudioPluginService.V4` + `aap_metadata.xml` | Android NDK |
| `app` | Kotlin Compose / AGP | 平板横屏 Ableton Live 风格工作区 UI | Android APK |

---

## 5. 后续扩展路线图（给后续 Agent / 开发者的接入指南）

本架构在设计时已为以下高阶特性预留清晰扩展点：

1. **Arrangement View（编排时间线视图）**：
   - `Track` 已解耦“事件源”与“Device Chain”；新增 `ArrangementLane` 只需在 `DawEngine::renderBlock()` 中按 `TransportClock` 采样位置产生同格式 `UmpEventBlock`，无缝复用全部轨道、插件与混音图。
2. **Audio Clip 与实时 Time-Stretch（音频弹跳/切片）**：
   - 继承 `AudioNode` 实现 `AudioClipPlayerNode`，配合 `dr_wav`（音频解码）与 `signalsmith-stretch`（MIT 协议高质量实时变调变速库）即可支持 Ableton 标志性的音频 Warp。
3. **参数自动化曲线（Automation Lanes）**：
   - 所有插件参数与混音参数均采用标准 32-bit 归一化值并通过 UMP Assignable Controller / `setParameter(paramId, value)` 驱动；新增 `AutomationLane` 在每个 block 切片内插入采样精确参数事件即可。
4. **原生第三方 AAP 插件 UI 嵌入**：
   - `AapHostManager` 已预留 `org.androidaudioplugin.ui.compose` / `SurfaceControlViewHost` 宿主挂载接口，在 `DeviceRack` 中点击插件卡片的 `Open UI` 即可在平板分屏或浮窗中渲染 Vitaloid/Surge/Sfizz 原生界面。
5. **USB / BLE MIDI 硬件控制器与 Ableton Link 同步**：
   - Android `MidiManager`（或 `ktmidi`）收到的 MIDI 字节流直接通过 `UmpEvent::fromMidi1()` 推入 `DawEngine::pushRealtimeMidi()` 无锁队列；Ableton Link (`ableton/link`) 可直接同步 `TransportClock` 的 BPM 与拍相位。
