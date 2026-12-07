<div align="center">

<img src="docs/irideswave_icon.png" width="128" alt="IridesWave Logo" />

# IridesWave（光波）

**开源 · 面向 Android 平板的模块化数字音频工作站（DAW）**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.4%20%28Pre--1.0%29-7B61FF.svg)](CHANGELOG.md)
[![Audio Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Oboe%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%28API%2029%2B%29-3DDC84.svg)](gradle/libs.versions.toml)

**简体中文** | [English](README_EN.md)

</div>

---

> [!WARNING]
> **本项目处于极早期开发阶段（pre-1.0）**
>
> IridesWave 目前仍在很早期的开发阶段。本项目纯 vibe-coding，作者本人无法保证质量、稳定性与数据安全。手机竖屏适配仍在继续完善中。你可能会遇到各种问题——崩溃、工程文件损坏、音频异常、插件桥接失败等。
>
> **使用前请务必备份工程，请勿用于重要工作。**
>
> 遇到问题或有建议，欢迎提 Issue / PR，这是帮助这个项目成长最好的方式qwq。

> [!CAUTION]
> **高风险实验性功能警示（`v0.4.3` 插件极不稳定警告）**
>
> 以下模块在 `v0.4.3` 中**仍属于实验性功能（Beta / Experimental）**，存在大量已知缺陷与严重不稳定性，**严禁用于严肃音乐制作或重要工程交付**：
>
> - **AAP / CLAP 插件宿主与电脑桥接〔极不稳定〕**：在 `v0.4.3` 版本中，**AAP（Android Audio Plugin）等第三方插件宿主功能仍处于极不稳定状态**，使用过程中极易出现**音频爆音/破音、参数调节无响应、参数状态丢失或重置、原厂界面显示异常/无法交互、内存溢出（OOM）及宿主闪退**等问题。
> - **歌声合成（OpenUtau / DiffSinger / 传统 UTAU）〔实验性〕**：移动端推理开销高、易触发 OOM 或卡顿，存在音高/八度偏移、弯音不稳定、音素拼接瑕疵、声库兼容不全及渲染爆音等问题。
> - **音频转 MIDI / 音频转歌声 / 歌词识别 / 神经音频处理（本地 ONNX 模型中心）〔实验性〕**：音高与起音提取容易出现八度误判、漏音/多音与节奏漂移，歌词识别与去噪/分离效果受原素材与混响影响较大，仅适合草稿辅助与参考。
>
> 使用或测试上述功能前，请务必提前保存并导出 `.irsp` 工程归档备份。

---

**IridesWave（光波）**（`com.irideswave.daw`）是一款面向 **Android 大屏平板（横屏优先）** 开发的开源模块化 DAW（含实验性手机适配）。项目采用多轨编曲时间线与横向效果器机架工作流，包含**零 JUCE 的纯 C++17 实时音频内核**、5 标签层级资源库、单文件夹工程与 `.irsp` 归档、多格式专业音频导出、实验性 **CLAP v1.2 + AAP v0.12.2** 插件宿主与 **OpenUtau / DiffSinger / UTAU** 歌声合成、分类本地 ONNX 音频识别与处理模型中心、可选 Windows 桌面伴侣 **IridesStudioLink**，以及可选的 BYOK **Irides 编曲助手**。

由 **Afufuafa** 维护，遵循 **GNU General Public License v3.0（`GPL-3.0-only`）** 开源。永久开源承诺、品牌/图标保留条款与 AI 创作伦理原则请参阅 [TRUST.md](TRUST.md)。

---

## 界面预览（`v0.4.3` 平板实机参考截图）

| 多轨编曲时间线与 5 标签层级资源库 | 横向效果器机架与 BYOK Irides 编曲助手 |
| :---: | :---: |
| ![多轨编曲时间线与资源库](docs/screenshots/01_arrangement_library.jpg) | ![横向效果器机架与编曲助手](docs/screenshots/02_device_rack_assistant.jpg) |
| **DiffSinger 歌声合成轨、波形/音高与动态（DYN）包络** | **0–127 全音域钢琴窗与参数/弯音包络曲线** |
| ![歌声合成与动态包络](docs/screenshots/03_vocal_synthesis_pianoroll.jpg) | ![钢琴窗与弯音包络](docs/screenshots/04_pianoroll_automation.jpg) |

> *以上截图均截取自 Android 平板横屏实机运行 `v0.4.3` 的真实界面（点击图片可查看大图）。*

---

## 音乐制作与音频功能

### 1. 实时音频内核与内置音源 / 效果器
- **纯 C++17 实时音频引擎（`native/engine-core`）**：Android 端通过 **Oboe / AAudio** 驱动低延迟音频 I/O，核心层与平台解耦；采用无锁 SPSC 控制队列（`LockFreeRingBuffer`）、控制线程延迟回收（`DeferredReclaimer`）、线程安全 JNI 句柄表，并在 CI 中持续运行 **ASan + UBSan** 原生测试。
- **内置音源**：
  - **49 款内置合成器预设**（波表合成与轻量物理建模合成器）。
  - 内置 **GeneralUser GS v2.0.3 SoundFont2** 音色库（78 款旋律采样乐器 + 8 套鼓组），基于 `TinySoundFont` 共享 16-bit PCM 池按需加载。
- **内置效果器**：多模式滤波器、3 段均衡器、压缩器、合唱、过载/失真、乒乓延迟与立体声混响；主母线内置 2 路固定发送返回（Delay / Reverb）。

### 2. 编曲音序、钢琴窗、88 键触控钢琴与音频编辑
- **轨道类型**：MIDI 轨、音频轨、独立歌声轨（`TrackType.VOCAL`）与逻辑编组轨。
- **全音域钢琴窗（MIDI 0–127）、实时参数包络与 88 键触控钢琴**：
  - 钢琴窗支持完整 **0–127** MIDI 音高范围（`C-1`–`G9`）、单指抓手平移、触控音符编辑、音符量化（`1/4`–`1/32` 及三连音、量化强度与摇摆度 Swing）、23 种调式高亮、和弦/贝斯/鼓组进行生成器。
  - 支持弯音与 7 项普通参数包络曲线（片段增益、声像、滤波截止/共振、波表形态、延迟/混响发送）在 C++17 实时引擎中生效，采用严格前向控制点语义与双指/三指防误触护栏。
  - 内置可滑奏的 **88 键平板触控钢琴**，并支持外接 USB MIDI 键盘输入。
- **音频片段、Fade In/Out 与 FlexSync**：
  - 异步非阻塞本地音频导入与麦克风录音、片段首尾**淡入淡出（Clip Fade In / Fade Out）**曲线控制与同轨重叠自动等功率（Equal-Power）交叉淡化。
  - **FlexSync** 实时变速变调（含面向人声/旋律素材的实时互相关 WSOLA 模式）与 3 频带谱通量自动测速。
- **5 标签层级资源库**：横向 5 标签（**工程 / 乐器 / 效果 / 插件 / 音频**），支持多级文件夹树、拖拽进出文件夹、试听预览进度条、当前页作用域搜索、仅看收藏（`★`）、自定义颜色与批量多选操作，默认启动直入创作室并恢复上次工程。

### 3. 工程架构、崩溃自动恢复与专业多格式导出
- **单文件夹工程与 `.irsp` 归档**：本地工程采用 `projects/<ProjectName>/` 单文件夹结构（含 Schema v5 前后向兼容的 `project.irides`、相对路径 `samples/`、`snapshots/` 与 `preview.wav`）；内置 `Collect All` 资源归集、公共/私有音频引用安全审计、SAF 自定义存储路径，以及自包含 `.irsp` 归档包导入/导出与 Git 风格工程历史快照。
- **崩溃自动恢复与必达日志**：内置 4 秒防抖自动恢复快照与后台异步重启恢复、异步信号安全 POSIX Native 崩溃日志（`native_crash.log`）、JVM 同步刷盘日志与 Android 11+ 进程退出原因记录。
- **多格式音频与 MIDI 导出**：支持全曲、区间或单轨导出 **WAV**（`16/24/32-bit Float`）、**MP3**（`128–320k`）、**M4A**（支持切换 **AAC-LC / HE-AAC / Apple Lossless ALAC**）、**FLAC**（`16/24-bit`）与 **MIDI（`.mid`）**；支持自定义采样率（`44.1k / 48k / 88.2k / 96k`）、位深、码率与完整 UTF-8 元数据写入。

### 4. 插件宿主与 Windows 伴侣（`IridesStudioLink`）〔极不稳定 / Experimental〕
> **再次提醒**：本版本中 **AAP / CLAP / 桥接插件功能仍处于极不稳定状态**，随时可能发生**爆音/破音、参数调节无响应、参数值丢失或重置、原生插件 UI 无法渲染以及宿主崩溃**，目前仅建议用于功能尝鲜与问题反馈。

- **原生 Android ARM64 CLAP v1.2**：支持加载本地 ARM64 `.clap` 插件（随包附带两个示例插件：`Irides PolyAnalog` 与 `Irides Shimmer Space`），自动映射插件参数控件。
- **Android Audio Plugin（AAP v0.12.2）**：可发现并挂载第三方独立进程的 AAP 插件 APK（如 `Vitaloid`、`Surge`、`sfizz`、`Odin2`、`Dexed` 等），支持参数映射与基于 `SurfaceControlViewHost` 的内嵌/外部原生界面承载（极不稳定）。
- **Windows 电脑伴侣（`IridesStudioLink`，位于 `desktop-bridge/`）**：通过零 Steinberg SDK 代码的纯 C++17 COM ABI 宿主桥接桌面 **VST3** 与 **CLAP** 插件，支持 Wi-Fi 局域网、虚拟局域网及 **USB-C 有线直连（`adb reverse`）**，支持实时串流、打开电脑端插件界面与离线逐块渲染。

### 5. 歌声合成与分类本地 ONNX 模型中心〔Beta / 实验性〕
- **DiffSinger 神经歌声合成（ONNX Runtime Mobile / 电脑端加速）**：支持多阶段 ONNX 推理（`linguistic` → `pitch` → `variance` → `acoustic` → 神经声码器），可在移动设备本地推理或通过 `IridesStudioLink` 卸载至 Windows PC（CUDA / DirectML / CPU）。
- **传统 UTAU（`oto.ini`）**：支持 `Shift-JIS / GBK / UTF-8 / UTF-16` 编码识别、`prefix.map` / `character.yaml` / `.frq` 读取与保共振峰 TD-PSOLA 合成（仍属早期实验性功能）。
- **分类本地 ONNX 识别与音频处理模型中心**：内置按需下载模型中心，覆盖 **转 MIDI（Basic Pitch）**、**歌声基频（SwiftF0 / CREPE-Tiny / PESTO / FCPE）**、**离线歌词 ASR（SenseVoice-Small / Paraformer-ZH）** 以及 **音频处理（GTCRN / DPDFNet2 48kHz 去噪、UVR MDX-Net 去混响与人声提取）**。

### 6. 可选 BYOK 编曲助手（Irides 编曲助手）
- **自带密钥（BYOK）**：直连用户自行配置的 OpenAI 兼容或本地大模型接口，**无遥测、无强制云端服务**。
- **功能边界**：读取当前工程上下文（音轨、音符、调式、BPM 与基础诊断信息），输出可撤销的结构化编辑动作（音符变换、和弦/节奏草稿、轨/片段/混音操作、歌词编辑）或澄清选项，保持人类创作者的主导权。

---

## 当前实现情况与已知限制

为便于评估是否适合试用，以下如实说明当前 **`v0.4.3`** 的实际成熟度与限制：

| 模块 | 实现状态 | 当前限制与已知问题 |
|---|---|---|
| **音序、钢琴窗与 88 键键盘** | 可用（早期） | 已修复循环回绕无声，支持 0–127 全音域、单指抓手、量化、7 通道片段级参数包络实时生效与 88 键触控钢琴；暂无独立轨道级自动化轨；全局 BPM/拍号固定，暂无速度/拍号变化轨。 |
| **音频编辑与采样** | 基础可用 | 已支持异步导入、引用安全审计、Clip Fade In/Out、等功率自动交叉淡化与 FlexSync；暂无内置多采样器与鼓机（Drum Rack）；暂无冻结轨与录音多遍 Comping。 |
| **混音与路由** | 初级 | 当前编组轨仅为**参数逻辑联动**，并非真正的音频合流混音总线；Return 仅固定 2 路；暂无独立混音台视图（Mixer View）；不支持侧链路由与插件延迟补偿（PDC）。 |
| **工程存储、恢复与导出** | 已落地（早期） | 已支持单文件夹工程、`.irsp` 归档、SAF 自定义目录、异步崩溃自动恢复、5 标签层级资源库（含拖拽与试听进度条）及 WAV/MP3/M4A(AAC-LC/HE-AAC/ALAC)/FLAC/MIDI 多参数导出；部分长工程迁移与导出边界仍需持续实测打磨。 |
| **AAP / CLAP 插件宿主与桥接** | **极不稳定（Beta / Experimental）** | **AAP 等第三方插件在 `v0.4.3` 仍处于极不稳定状态，极易发生爆音/破音、参数调节无响应、参数丢失/重置、原厂界面无法显示或异常闪退**；原生 `.clap` 仍在宿主同进程运行，崩溃或 OOM 会直接导致 App 退出。严禁用于严肃工程。 |
| **歌声合成（OpenUtau / DiffSinger / UTAU）** | **Beta / 实验性（不稳定）** | 移动端推理耗时长、易触发 OOM，存在音高/八度异常、弯音不稳、音素衔接瑕疵及声库兼容不全；第三方非商用声码器（`CC BY-NC-SA 4.0`）不随包分发，需自行导入。 |
| **音频转 MIDI / 转歌声 / 歌词识别 / 神经音频处理** | **Beta / 实验性（低精度）** | 依赖本地 ONNX 模型中心或 DSP 分析，普遍存在八度误判、漏音/错音、节拍偏移、歌词识别错误或处理残留伪影，仅可作为草稿辅助，不可直接用于成品制作。 |
| **手机竖屏布局** | 实验性（低优先级） | 以平板横屏为主要设计目标，手机竖屏界面仍有拥挤与未完善处。 |

---

## 开发状态与后续计划

当前集中精力推进 **`0.4.x` 稳定化与基础补全**，待核心编曲、工程与稳定性达标后再进入 `0.5.0`：

- **`0.4.x` 稳定化阶段（当前重点，详见 [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md)）**：
  - 持续打磨单文件夹工程 / `.irsp`、多格式导出、5 标签资源库、Clip 淡入淡出、0–127 钢琴窗、88 键触控钢琴、崩溃恢复与 Release 构建。
  - 收敛 Beta 模块（AAP/CLAP 插件宿主、歌声合成、音频/歌词识别）的崩溃、内存占用与音高准确性问题。
- **`0.5.x` 真正混音架构**：DAG 音频混音总线与自定义 Return、独立混音台视图（Mixer View）、轨道级自动化、侧链路由与自动插件延迟补偿（PDC）。
- **`0.6.x` 采样器与内置乐器扩充**：依托 `Collect All` 落地多采样器与鼓机（Drum Rack），补齐常用混音 DSP（频谱 EQ、卷积混响等）。
- **`0.7.x` 进程隔离与安全扩展**：为外部 `.clap` 与 ONNX 推理提供选择性子进程崩溃隔离，并探索安全模块化工作流扩展。

完整长期规划与桌面 DAW 差距对照表见 **[ROADMAP.md](ROADMAP.md)**。

---

## 构建与验证

### 1. 原生 C++17 音频内核测试（Linux / macOS / Windows，支持 ASan + UBSan）

无需安装 Android NDK，即可在桌面环境编译并验证音频内核、并发内存安全护栏与离线 WAV 渲染：

```bash
# Linux / Clang / GCC（开启 AddressSanitizer + UndefinedBehaviorSanitizer）
cmake -S . -B build-native -G Ninja \
  -DCMAKE_BUILD_TYPE=Debug \
  -DIRIDES_BUILD_TESTS=ON \
  -DIRIDES_ENABLE_SANITIZERS=ON

cmake --build build-native --target irides_engine_tests
ctest --test-dir build-native --output-on-failure
```

或执行 Release 构建（Windows MSVC 同样适用）：

```bash
cmake -S . -B build-native -G Ninja -DCMAKE_BUILD_TYPE=Release -DIRIDES_BUILD_TESTS=ON
cmake --build build-native
ctest --test-dir build-native --output-on-failure
```

### 2. Android 客户端与 Kotlin 核心模型测试（Gradle）

工具链版本：
- **JDK**：17 或 21
- **Android Gradle Plugin**：`9.1.0`（Gradle Wrapper `9.3.1`）
- **Android SDK**：`compileSdk = 37`，`targetSdk = 37`，`minSdk = 29`（Android 10+）
- **Android NDK**：`27.2.12479018` + **CMake**：`3.22.1+`

```bash
# 运行纯 Kotlin 领域模型单元测试（无需 Android SDK/NDK）
./gradlew :core-model:test --console=plain

# 构建 Release APK（arm64-v8a / x86_64 / universal 分包）
./gradlew :app:assembleRelease

# 安装到已连接的 ARM64 安卓平板/设备
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

### 3. Windows 电脑伴侣（`IridesStudioLink` + `IridesBridgeServer`）

在 `desktop-bridge/` 目录下编译原生 C++17 VST3 / CLAP 插件桥接服务：

```powershell
cd desktop-bridge
cmake -S . -B build-msvc -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_COMPILER=cl
cmake --build build-msvc
```

启动本地网页控制台与托盘服务（仅需 Python 3 标准库；开启 PC 端 DiffSinger 渲染时按需安装 ONNX Runtime）：

```powershell
# TCP :24860 插件桥接，HTTP/UDP :24861 控制台与歌声渲染 API
.\Start-IridesStudioLink.bat

# 可选：启用电脑 GPU/CPU DiffSinger 歌声渲染
pip install onnxruntime-gpu numpy pyyaml        # NVIDIA CUDA
# pip install onnxruntime-directml numpy pyyaml # AMD / Intel Windows DirectML
# pip install onnxruntime numpy pyyaml          # 纯 CPU 回退
```

局域网、虚拟局域网及 USB-C（`adb reverse`）配置说明见 [desktop-bridge/README.md](desktop-bridge/README.md)。

---

## 目录结构

```text
IridesWave/
├── app/                      # Jetpack Compose Android DAW 界面层 (:app)
├── core-model/               # 纯 Kotlin 不可变工程/音轨/片段/调式模型 (:core-model)
├── core-engine/              # Android Oboe / AAP / CLAP / DiffSinger / JNI 宿主桥接 (:core-engine)
├── plugin-wavetable-android/ # 内置 AAP v0.12.2 波表合成器服务
├── native/
│   ├── engine-core/          # 跨平台纯 C++17 实时音频内核、DSP、CLAP、SF2 与歌声引擎
│   ├── plugin-wavetable/     # 内置 C++17 波表合成器核心
│   ├── plugin-clap-pack/     # 随包编译的 ARM64/x86_64 CLAP v1.2 参考插件
│   └── tests/                # 原生 C++17 单元测试、并发安全压测与 WAV 渲染验证
├── desktop-bridge/           # Windows IridesStudioLink 伴侣与 C++17 VST3/CLAP 桥接服务
└── docs/                     # 架构设计文档、图标资源与里程碑任务清单
```

---

## 项目文档与治理

- [ROADMAP.md](ROADMAP.md) — 长期开发路线图与桌面 DAW 功能差距对照
- [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md) — `0.4.x` 稳定化任务清单与技术提案
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 底层分层架构与实时音频设计
- [CHANGELOG.md](CHANGELOG.md) — 版本更新历史
- [LICENSE](LICENSE) — 官方 GNU General Public License v3.0（`GPL-3.0-only`）全文
- [TRUST.md](TRUST.md) — 永久 GPL-3.0 承诺、品牌与图标版权保留条款及人本 AI 声明
- [SECURITY.md](SECURITY.md) — 安全漏洞上报指引、C++17 实时内核内存安全架构与插件安全边界
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — 第三方开源许可致谢、Steinberg VST3 商标说明与声码器非捆绑规范

---

## 开源许可与合规声明

IridesWave 采用 **GNU GPL v3.0（`GPL-3.0-only`）** 协议开源（见 [LICENSE](LICENSE)）。**“IridesWave”** 名称、应用包名 `com.irideswave.daw` 以及官方光波螺旋图标由作者 **Afufuafa** 保留（修改版分发要求见 [TRUST.md](TRUST.md)）。第三方非商用社区声码器权重（OpenVPI `CC BY-NC-SA 4.0`）**未**内置于本仓库或发行版 APK 中，详情请参阅 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
