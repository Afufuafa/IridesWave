<div align="center">

# IridesWave（光波）

**开源 · 移动与平板横屏优先的桌面级模块化数字音频工作站（DAW）**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Version](https://img.shields.io/badge/Version-0.4.2%20%28Build%2023%29-7B61FF.svg)](CHANGELOG.md)
[![C++17 RT Core](https://img.shields.io/badge/Audio%20Core-C%2B%2B17%20RT%20%28Zero--JUCE%29-00A896.svg)](docs/ARCHITECTURE.md)
[![Kotlin + Compose](https://img.shields.io/badge/UI-Kotlin%20%2B%20Jetpack%20Compose-7F52FF.svg)](app/build.gradle.kts)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20%28API%2029%2B%29-3DDC84.svg)](gradle/libs.versions.toml)

[English](README.md) | **简体中文**

</div>

---

> [!WARNING]
**本项目处于极早期开发阶段（pre-1.0）**
>
> IridesWave 目前仍在很早期的开发阶段。本项目纯 vibe-coding ，作者本人无法保证质量、稳定性与数据安全。手机竖屏适配仍在继续完善中。你可能会遇到各种问题——崩溃、工程文件损坏、音频异常、插件桥接失败等。
>
> **使用前请务必备份工程，请勿用于重要工作。**
>
> 遇到问题或有建议，欢迎提 Issue / PR，这是帮助这个项目成长最好的方式qwq。

---

**IridesWave（光波）**（`com.irideswave.daw`）是一款从零面向 **Android 大屏平板（横屏优先）与手机** 打造的开源桌面级模块化 DAW。项目采用编曲与横向机架工作流、**零 JUCE 的纯 C++17 实时音频内核**、原生 **CLAP v1.2 + AAP v0.12.2** 插件宿主、**OpenUtau + DiffSinger** 双后端歌声合成、Windows 桌面伴侣 **IridesStudioLink**（VST3 / CLAP 插件桥接 + GPU 云端歌声加速）以及 BYOK 人本理念的 **Irides AI 编曲助手**。

由 **Afufuafa** 维护，遵循 **GNU General Public License v3.0（`GPL-3.0-only`）** 正式开源。永久开源承诺、品牌/图标保留条款与 AI 创作伦理原则请参阅 [TRUST.md](TRUST.md)。

---

## 核心特性

- **莫兰迪液态玻璃界面 & Material You 莫奈动态调色**
  - 兼顾平板横屏桌面级操作与手机竖屏紧凑折叠（左侧轨道栏可一键折叠为 `40dp` 极简色条，轨道高度支持 `24dp–150dp` 连续缩放）。
  - 内置 7 套皮肤（含 Android 12+ 壁纸莫奈动态深/浅色）、12 色自定义强调色，以及毛玻璃透明度、圆角比例与对比度实时调节。
- **零 JUCE 的纯 C++17 实时音频内核**
  - 基于 **Oboe / AAudio** 低延迟音频 I/O 与跨平台无 Android 依赖的 C++17 DSP 引擎（`native/engine-core`）。
  - 内置 **49 款合成器预设**（波表 + 物理建模）及 **78 款 GeneralUser GS v2.0.3 真实多采样 SF2 乐器与 8 套真鼓组**（共享 16-bit PCM `TinySoundFont` 采样池，按需懒加载与释放）。
  - **FlexSync 弹性音频引擎**：实时变调与时间伸缩（含 `VOCAL_STUDIO` 实时安全互相关 WSOLA）、3 频带谱通量自动测速与 60fps 实时波形形变。
  - **C++17 实时内存安全护栏**：无锁 SPSC 控制环形队列（`LockFreeRingBuffer`）、控制线程延迟回收队列（`DeferredReclaimer`）、基于 `std::shared_mutex` + `shared_ptr` 的线程安全 JNI 引擎句柄注册表，以及 CI 持续 **ASan + UBSan** 自动化压测。
- **原生 ARM64 CLAP v1.2 + AAP v0.12.2 + Windows 伴侣 `IridesStudioLink`**
  - 原生加载 Android ARM64 **CLAP v1.2** 插件（随包内置 `Irides PolyAnalog` 与 `Irides Shimmer Space`）并兼容第三方 **AAP v0.12.2** 插件（`Vitaloid`、`Surge`、`sfizz`、`Odin2` 等）。
  - **IridesStudioLink** Windows 伴侣通过零 Steinberg SDK 代码的纯 C++17 COM ABI 宿主桥接桌面 **VST3** 与 **CLAP** 插件，支持 Wi-Fi 局域网、虚拟局域网（Tailscale / ZeroTier / WireGuard）与超低延迟 **USB-C 有线直连（`adb reverse`）**，并集成可选的 **CUDA / DirectML / CPU 云端 DiffSinger 歌声加速渲染**。
- **OpenUtau 双后端歌声合成引擎**
  - 独立 `TrackType.VOCAL` 歌声轨同时支持 **UTAU（`oto.ini` PSOLA）** 与 **OpenUtau DiffSinger** 多阶段 **ONNX Runtime Mobile** 推理（`linguistic` → `pitch` → `variance` → `acoustic` → 神经声码器），内置开箱即唱音色与可选应用内开源声库/声码器下载中心。
  - 支持 **MIDI ↔ 歌声 ↔ 音频** 四向转换（含 C++ 音高/起音/表情提取与可选 AI 歌词识别）。
  - 自动静音乐句分段增量渲染、Vocaloid 风格片段自下而上加载进度条、200MB 磁盘 LRU 缓存，以及 7 条可手绘歌声表现力曲线（弯音、动态、气声、性别、张力、颤音深度与速率）。
- **DSH 风格 Irides AI 编曲助手（人本创作主权 · BYOK）**
  - 自带密钥（BYOK），兼容 OpenAI 协议与本地/自建大模型，**零遥测、零强制云端绑定**。
  - 实时工作区上下文条与工程自动诊断（出调音符、力度呆板度、动态余量等）、低 Token 精细编辑工具（人性化、连奏、时值缩放、仅改歌词、片段增益/分割/克隆）、交互式提问卡片与自定义 Skill，明确定位为技术参谋与编曲助手，始终由人类音乐人主导审美与创作主权。
- **调式创作、快照历史与多格式导出**
  - **23 种调式**，配备可实时弹奏的 1 八度动画调式钢琴、钢琴窗统一根部渐变光效与音级丝滑平移。
  - **Git 风格持久化工程历史快照**，支持差异对比与一键安全检出恢复。
  - 支持全曲或区间选区导出 **WAV、MP3、AAC（M4A）、FLAC 与 MIDI**（电脑桥接插件导出时自动切换同步逐块渲染，零丢音零错拍）。

---

## 构建与验证

### 1. 原生 C++17 音频内核测试（Linux / macOS / Windows，支持 ASan + UBSan）

无需安装 Android NDK，即可在桌面环境完整编译并验证实时音频内核、并发内存安全护栏、AAP C-ABI 波表合成器与离线 WAV 渲染：

```bash
# 启用 AddressSanitizer + UndefinedBehaviorSanitizer（Linux / Clang / GCC）
cmake -S . -B build-native -G Ninja \
  -DCMAKE_BUILD_TYPE=Debug \
  -DIRIDES_BUILD_TESTS=ON \
  -DIRIDES_ENABLE_SANITIZERS=ON

cmake --build build-native --target irides_engine_tests
ctest --test-dir build-native --output-on-failure
```

或执行 Release 优化构建（Windows MSVC 同样适用）：

```bash
cmake -S . -B build-native -G Ninja -DCMAKE_BUILD_TYPE=Release -DIRIDES_BUILD_TESTS=ON
cmake --build build-native
ctest --test-dir build-native --output-on-failure
```

### 2. Android 客户端与 Kotlin 核心模型测试（Gradle）

工具链版本（与 `org.androidaudioplugin:androidaudioplugin:0.12.2` 对齐）：
- **JDK**：17 / 21（推荐 Temurin）
- **Android Gradle Plugin**：`9.1.0`（Gradle Wrapper `9.3.1`）
- **Android SDK**：`compileSdk = 37`，`targetSdk = 37`，`minSdk = 29`（Android 10+）
- **Android NDK**：`27.2.12479018` + **CMake**：`3.22.1+`

```bash
# 运行纯 Kotlin 领域模型单元测试（无需 Android SDK/NDK）
./gradlew :core-model:test --console=plain

# 构建 Debug APK（arm64-v8a & x86_64）
./gradlew :app:assembleDebug

# 安装到已连接的安卓平板或手机
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 3. Windows 电脑伴侣（`IridesStudioLink` + `IridesBridgeServer`）

在 `desktop-bridge/` 目录下从源码编译原生 C++17 VST3/CLAP 插件桥接服务端：

```powershell
cd desktop-bridge
cmake -S . -B build-msvc -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_COMPILER=cl
cmake --build build-msvc
```

一键启动莫兰迪网页控制台与托盘服务（仅需 Python 3 标准库；开启 GPU/CPU DiffSinger 云端渲染时按需安装 ONNX Runtime）：

```powershell
# 启动 IridesStudioLink（TCP :24860 插件桥接，HTTP/UDP :24861 控制台与歌声渲染 API）
.\Start-IridesStudioLink.bat

# 可选：启用电脑 GPU/CPU 云端 DiffSinger AI 歌声渲染
pip install onnxruntime-gpu numpy pyyaml        # NVIDIA CUDA 显卡
# pip install onnxruntime-directml numpy pyyaml # AMD / Intel Windows DirectML
# pip install onnxruntime numpy pyyaml          # 纯 CPU 回退
```

局域网、虚拟局域网及 USB-C（`adb reverse`）详细配置请参阅 [desktop-bridge/README.md](desktop-bridge/README.md)。

---

## 目录结构

```text
IridesWave/
├── app/                     # Jetpack Compose 安卓平板/手机 DAW 界面层 (:app)
├── core-model/              # 纯 Kotlin 不可变工程/音轨/片段/调式领域模型 (:core-model)
├── core-engine/             # Android Oboe / AAP / CLAP / DiffSinger / JNI 宿主桥接 (:core-engine)
├── plugin-wavetable-android/# 内置标准 AAP v0.12.2 波表合成器服务 (:plugin-wavetable-android)
├── native/
│   ├── engine-core/         # 跨平台纯 C++17 实时音频内核、DSP、CLAP、SF2 与歌声引擎
│   ├── plugin-wavetable/    # 内置 C++17 波表合成器核心
│   ├── plugin-clap-pack/    # 随包编译的原生 ARM64/x86_64 CLAP v1.2 插件
│   └── tests/               # 原生 C++17 单元测试、并发安全压测与 WAV 渲染验证套件
├── desktop-bridge/          # Windows IridesStudioLink 伴侣与 C++17 VST3/CLAP 插件桥接服务
└── docs/                    # 架构设计文档与技术调研记录
```

---

## 项目文档与治理

- [LICENSE](LICENSE) — 官方 GNU General Public License v3.0（`GPL-3.0-only`）全文
- [TRUST.md](TRUST.md) — 永久 GPL-3.0 承诺、品牌与图标版权保留条款及人本 AI 理念声明
- [SECURITY.md](SECURITY.md) — 安全漏洞上报指引、C++17 实时内核内存安全架构与插件安全边界
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — 第三方开源许可致谢、Steinberg VST3 商标说明与声码器非捆绑规范
- [CHANGELOG.md](CHANGELOG.md) — 版本更新历史与 `0.4.2` 完整更新日志
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 底层分层架构与实时音频设计

---

## 开源许可与合规声明

IridesWave 采用 **GNU GPL v3.0** 协议开源（见 [LICENSE](LICENSE)）。**“IridesWave”** 名称、应用包名 `com.irideswave.daw` 以及官方光波螺旋图标由作者 **Afufuafa** 保留（修改版分发要求见 [TRUST.md](TRUST.md)）。第三方非商用社区声码器权重（OpenVPI `CC BY-NC-SA 4.0`）**未**内置于本仓库或发行版 APK 中，详情请参阅 [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md)。

*VST is a registered trademark of Steinberg Media Technologies GmbH.*
