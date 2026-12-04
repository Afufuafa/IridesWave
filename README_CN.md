<div align="center">

# IridesWave（光波）

**开源 · 面向 Android 平板的模块化数字音频工作站（DAW）**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.2%20%28Pre--1.0%29-7B61FF.svg)](CHANGELOG.md)
[![Audio Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Oboe%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%28API%2029%2B%29-3DDC84.svg)](gradle/libs.versions.toml)

[English](README.md) | **简体中文**

</div>

---

> [!WARNING]
> **本项目处于极早期开发阶段（pre-1.0）**
>
> IridesWave 目前仍在很早期的开发阶段。本项目纯 vibe-coding ，作者本人无法保证质量、稳定性与数据安全。手机竖屏适配仍在继续完善中。你可能会遇到各种问题——崩溃、工程文件损坏、音频异常、插件桥接失败等。
>
> **使用前请务必备份工程，请勿用于重要工作。**
>
> 遇到问题或有建议，欢迎提 Issue / PR，这是帮助这个项目成长最好的方式qwq。

---

**IridesWave（光波）**（`com.irideswave.daw`）是一款面向 **Android 大屏平板（横屏优先）** 开发的开源模块化 DAW（含实验性手机适配）。项目采用多轨编曲时间线与横向效果器机架工作流，包含**零 JUCE 的纯 C++17 实时音频内核**、原生 **CLAP v1.2 + AAP v0.12.2** 插件宿主、**OpenUtau / DiffSinger** 歌声合成、可选的 Windows 桌面伴侣 **IridesStudioLink**（VST3 / CLAP 插件桥接 + 电脑端 DiffSinger 加速渲染），以及可选的 BYOK **Irides 编曲助手**。

由 **Afufuafa** 维护，遵循 **GNU General Public License v3.0（`GPL-3.0-only`）** 开源。永久开源承诺、品牌/图标保留条款与 AI 创作伦理原则请参阅 [TRUST.md](TRUST.md)。

---

## 音乐制作与音频功能

### 1. 实时音频内核与内置音源 / 效果器
- **纯 C++17 实时音频引擎（`native/engine-core`）**：Android 端通过 **Oboe / AAudio** 驱动低延迟音频 I/O，核心层与平台解耦；采用无锁 SPSC 控制队列（`LockFreeRingBuffer`）、控制线程延迟回收（`DeferredReclaimer`）、线程安全 JNI 句柄表，并在 CI 中持续运行 **ASan + UBSan** 原生测试。
- **内置音源**：
  - **49 款内置合成器预设**（波表合成与轻量物理建模合成器）。
  - 内置 **GeneralUser GS v2.0.3 SoundFont2** 音色库（78 款旋律采样乐器 + 8 套鼓组），基于 `TinySoundFont` 共享 16-bit PCM 池按需加载。
- **内置效果器**：多模式滤波器、3 段均衡器、压缩器、合唱、过载/失真、乒乓延迟与立体声混响；主母线内置 2 路固定发送返回（Delay / Reverb）。

### 2. 编曲音序、钢琴窗与音频处理
- **轨道类型**：MIDI 轨、音频轨、独立歌声轨（`TrackType.VOCAL`）与逻辑编组轨。
- **钢琴窗与辅助创作**：触控音符编辑、力度与片段内参数包络、23 种调式高亮与单八度试听键盘、前端和弦/贝斯/鼓组进行生成器，以及外接 USB MIDI 键盘输入。
- **音频片段与 FlexSync 弹性伸缩**：本地音频导入与麦克风录音、**FlexSync** 实时变速变调（含面向人声/旋律素材的实时互相关 WSOLA 模式）、3 频带谱通量自动测速，以及音频转 MIDI / 音频转歌声的音高与起音提取。
- **工程快照与导出**：本地 Git 风格工程历史快照与回滚；支持全曲或区间导出 **WAV、MP3、AAC（M4A）、FLAC 与 MIDI**。

### 3. 插件宿主与 Windows 伴侣（`IridesStudioLink`）
- **原生 Android ARM64 CLAP v1.2**：支持加载本地 ARM64 `.clap` 插件（随包附带两个示例插件：`Irides PolyAnalog` 与 `Irides Shimmer Space`），自动映射插件参数控件。
- **Android Audio Plugin（AAP v0.12.2）**：可发现并挂载第三方独立进程的 AAP 插件 APK（如 `Vitaloid`、`Surge`、`sfizz`、`Odin2` 等）。
- **Windows 电脑伴侣（`IridesStudioLink`，位于 `desktop-bridge/`）**：通过零 Steinberg SDK 代码的纯 C++17 COM ABI 宿主桥接桌面 **VST3** 与 **CLAP** 插件，支持 Wi-Fi 局域网、虚拟局域网及 **USB-C 有线直连（`adb reverse`）**，支持实时音频/MIDI 串流、在电脑端打开插件原厂界面以及导出时的同步逐块渲染。

### 4. 歌声合成（OpenUtau / DiffSinger）
- **DiffSinger 神经歌声合成（ONNX Runtime Mobile / 电脑端加速）**：支持多阶段 ONNX 推理（`linguistic` → `pitch` → `variance` → `acoustic` → 神经声码器），可在移动设备本地推理或通过 `IridesStudioLink` 卸载至 Windows PC（CUDA / DirectML / CPU）。
- **歌声工作流**：按乐句自动分段增量渲染、200MB 磁盘渲染缓存、单字/批量填词（中文通过 Android ICU4J 映射拼音）、7 条片段级歌声表现力曲线（弯音、动态、气声、性别、张力、颤音深度与速率），以及 MIDI / 歌声 / 音频四向转换。
- **传统 UTAU（`oto.ini`）**：目前仅具备极早期实验性发声能力（详见下方限制说明）。

### 5. 可选 BYOK 编曲助手（Irides 编曲助手）
- **自带密钥（BYOK）**：直连用户自行配置的 OpenAI 兼容或本地大模型接口，**无遥测、无强制云端服务**。
- **功能边界**：读取当前工程上下文（音轨、音符、调式、BPM 与基础诊断信息），输出可撤销的结构化编辑动作（音符变换、和弦/节奏草稿、轨/片段/混音操作、歌词编辑）或澄清选项，保持人类创作者的主导权。

---

## 当前实现情况与已知限制

为便于评估是否适合试用，以下如实说明当前 `v0.4.2` 的实际成熟度与限制：

| 模块 | 实现状态 | 当前限制与已知问题 |
|---|---|---|
| **音序与回放** | 基本可用（早期） | 存在开启循环播放回绕后偶发/必然无声的边界 Bug（`0.4.x` 优先修复）；暂无轨道级自动化（仅支持 Clip 内包络）；全局 BPM/拍号固定，暂无速度/拍号变化轨；钢琴窗尚无音符量化功能。 |
| **音频编辑与采样** | 基础可用 | 暂无片段首尾淡入淡出（Fade In/Out）与交叉淡化；暂无内置多采样器与鼓机（Drum Rack）；暂无冻结轨与录音多遍 Comping。 |
| **混音与路由** | 初级 | 当前编组轨仅为**参数逻辑联动**，并非真正的音频合流混音总线；Return 仅固定 2 路；暂无独立混音台视图（Mixer View）；不支持侧链路由与插件延迟补偿（PDC）。 |
| **DiffSinger 歌声** | 功能可用 | 移动端纯 CPU 推理长乐句耗时较长（建议配合 PC GPU 加速）；音高预测器与 AI 弯音在部分乐段可能出现音高骤降跑调（`0.4.x` 重点收敛）；第三方非商用声码器（`CC BY-NC-SA 4.0`）不随包分发，需自行下载导入。 |
| **传统 UTAU（`oto.ini`）** | **极早期 MVP** | 当前仅用线性插值变速变调 + 乒乓循环（尚无真正保共振峰的 PSOLA / WORLD）；暂不支持 Shift-JIS/GBK 编码回退、`prefix.map`、`character.yaml`、VCV/CVVC 多音素拼接、`.frq` 读取及表现力曲线。 |
| **插件与进程稳定性** | 实验性 | AAP 运行在独立进程，但原生 `.clap` 与本地 ONNX 仍在宿主同进程内运行，第三方插件崩溃或 OOM 会导致宿主退出；电脑桥接受限于网络/USB 稳定性与各插件兼容性。 |
| **存储、可靠与发行** | 早期 | 工程目前仅存在应用私有目录，尚不支持自定义 SD 卡/`Documents` 路径与 `Collect All` 资源打包；尚无崩溃自动恢复与 Native 崩溃日志落盘；保存/退出工程与播放时动画存在卡顿/掉帧；当前发布的 APK 为 **Debug 构建**，尚未发布签名且经 R8/分包优化的 Release 版。 |
| **手机竖屏布局** | 实验性（低优先级） | 以平板横屏为主要设计目标，手机竖屏界面仍有拥挤与未完善处。 |

---

## 开发状态与后续计划

当前已暂停继续推进大版本号，集中精力先完成 **`0.4.x` 稳定化与基础补全**，再进入 `0.5.0`：

- **`0.4.x` 稳定化阶段（当前重点，详见 [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md)）**：
  - 修复高优先级问题：循环回绕无声、AI/DiffSinger 弯音骤降跑调、保存与退出卡顿冻结、播放动画掉帧、主页搜索框焦点、资源浏览器与设置分组整理、底栏进度承接与菜单命名歧义。
  - 补齐数据安全与基础能力：崩溃自动恢复与必达日志、`.irides` 工程前后向兼容优化、`Collect All` 工程打包、自定义存储路径（评估默认 `Documents/IridesWave/`）、片段 Fade In/Out 与交叉淡化、钢琴窗音符量化、正式签名优化的 **Release 构建**。
  - `0.4.x` 后期：系统增强非 DiffSinger 的传统 UTAU / OpenUtau 声库支持。
- **`0.5.x` 真正混音架构**：DAG 音频混音总线与自定义 Return、独立混音台视图（Mixer View）、轨道级自动化、侧链路由与自动插件延迟补偿（PDC）。
- **`0.6.x` 采样器与内置乐器扩充**：依托 `Collect All` 落地多采样器与鼓机（Drum Rack），补齐常用混音 DSP（频谱 EQ、卷积混响等）。
- **`0.7.x` 进程隔离与安全扩展**：为外部 `.clap` 与 ONNX 推理提供选择性子进程崩溃隔离，并探索参考 DSH 权限模型的安全模块化工作流扩展。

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

# 构建 Debug APK（arm64-v8a & x86_64）
./gradlew :app:assembleDebug

# 安装到已连接的安卓设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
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
└── docs/                     # 架构设计文档与里程碑任务清单
```

---

## 项目文档与治理

- [ROADMAP.md](ROADMAP.md) — 长期开发路线图与桌面 DAW 功能差距对照
- [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md) — `0.4.x` 稳定化任务清单与初步技术提案
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 底层分层架构与实时音频设计
- [CHANGELOG.md](CHANGELOG.md) — 版本更新历史
- [LICENSE](LICENSE) — 官方 GNU General Public License v3.0（`GPL-3.0-only`）全文
- [TRUST.md](TRUST.md) — 永久 GPL-3.0 承诺、品牌与图标版权保留条款及人本 AI 声明
- [SECURITY.md](SECURITY.md) — 安全漏洞上报指引、C++17 实时内核内存安全架构与插件安全边界
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — 第三方开源许可致谢、Steinberg VST3 商标说明与声码器非捆绑规范

---

## 开源许可与合规声明

IridesWave 采用 **GNU GPL v3.0** 协议开源（见 [LICENSE](LICENSE)）。**“IridesWave”** 名称、应用包名 `com.irideswave.daw` 以及官方光波螺旋图标由作者 **Afufuafa** 保留（修改版分发要求见 [TRUST.md](TRUST.md)）。第三方非商用社区声码器权重（OpenVPI `CC BY-NC-SA 4.0`）**未**内置于本仓库或发行版 APK 中，详情请参阅 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
