# IridesWave 开发规划（Development Roadmap）

> 本规划用于指导 IridesWave 从早期原型（`0.4.x`）向可用、稳定的移动/平板模块化 DAW 演进。  
> 原则：**先夯实底层音频正确性、工程数据安全与基础编曲工作流，再推进高阶混音台、采样器与生态扩展；不追求堆砌版本号。**

---

## 一、当前阶段定位（`v0.4.2` 现状评估）

IridesWave 已打通从音频内核、乐器/效果器、插件宿主、歌声合成到 AI 辅助编曲的基本链路，但仍处于 **pre-1.0 极早期阶段**：

- **已有基础**：跨平台 C++17 实时音频内核（Oboe/AAudio）、基础多轨编曲时间线与钢琴窗、内置波表/建模合成器与 GeneralUser GS SF2 音色池、FlexSync 实时伸缩与 WSOLA、原生 ARM64 CLAP v1.2 / AAP v0.12.2 宿主、Windows 伴侣 `IridesStudioLink`（VST3/CLAP 桥接与 GPU DiffSinger 渲染）、OpenUtau/DiffSinger 歌声合成与 BYOK Irides 编曲助手。
- **核心短板**：
  - 早期快速迭代遗留了若干播放、保存卡顿、性能掉帧、崩溃恢复与交互细节缺陷；
  - 尚无正式签名与优化的 `Release` 构建；
  - 缺乏桌面级 DAW 的核心混音与编曲基础设施（见第四节差距清单）。

---

## 二、阶段路线图总览

### Phase 1：`0.4.x` 稳定化与基础补全（当前重点）

> 详细任务清单、代码级根因分析与初步技术提案见 [docs/V0.4_TASKS.md](docs/V0.4_TASKS.md)。

**目标**：暂停盲目扩张大版本，集中补齐 `0.2`（AI 编曲助手）与 `0.3`（歌声合成与插件生态）的遗留短板，达到“日常编曲不丢工程、不卡顿、可发布正式 Release 包”的基线。

- **音频与稳定性**：修复循环播放回绕后无声缺陷；建立完整的崩毁自动恢复机制与必达日志（含 Native 崩溃/ANR 捕获）；将保存与退出 I/O 移出主线程，消除卡顿。
- **工程数据安全与存储**：优化 `.irides` 工程文件格式的前后向兼容性；实现 `Collect All` 资源打包（为后续采样器打基础）；支持自定义存储目录（SD 卡/外置目录）并评估默认置于用户可见的 `Documents/IridesWave/`。
- **基础音乐编辑补全**：钢琴窗音符量化（Quantize）；音频/歌声片段首尾淡入淡出（Fade In/Out）与重叠交叉淡化（Crossfade）；保守且音准可靠的 AI 歌声与弯音曲线生成策略。
- **性能与发行**：隔离 60Hz 遥测重绘以解决播放时动画掉帧；清理资源浏览器与插件设置分组、底部状态栏进度承接、剪贴板菜单命名冲突与主页搜索框焦点问题；落地正式签名 + R8 + ABI 拆分优化的 `Release` 构建。
- **`0.4.x` 后期**：补强非 DiffSinger 的传统 UTAU / OpenUtau 声库支持（编码兼容、`prefix.map`、多音素拼接与真正保共振峰的 PSOLA/重采样方案）。

---

### Phase 2：`0.5.x` 真正混音架构与独立 Mixer 视图

> 0.5.0 发布前审查与 P0/P1/P2 收尾清单见 [docs/V0.5_RELEASE_PLAN.md](docs/V0.5_RELEASE_PLAN.md)。

**目标**：从“逻辑分组联动”升级为“真正的音频总线路由与专业混音工作流”。

1. **真正的音频混音总线（Audio Mixing Buses & Routing）**
   - 当前编组轨（`TrackType.GROUP`）仅在 Kotlin 层将编组音量/声像/发送与效果器下发复制到子轨，并非真正合流后的总线处理（例如压缩器无法对整组鼓/人声做总线 Glue 压缩，发送效果也无法按总线统一处理）。
   - 重构 C++17 `DawEngine` 为 **拓扑排序的 DAG 音频路由图**：支持任意 Audio/MIDI/Vocal 轨道输出路由至 Bus/Group Track、多路可自定义的 Return/Aux 总线（突破当前固定 2 路 Delay/Reverb 限制）、Pre-fader / Post-fader 发送切换，以及**侧链输入（Sidechain Routing）**（如底鼓触发贝斯/Pad 压缩器闪避）。
2. **独立混音台视图（Mixer View）**
   - 专门面向平板横屏设计的竖向通道条混音台：精确 dB 刻度长推子、声像旋钮、Mute/Solo/Record Arm、插入效果器链快捷槽、多路 Send 旋钮、输入/输出路由选择器、Peak/RMS/LUFS 响度表与峰值保持（Peak Hold）。
3. **轨道级自动化与插件延迟补偿（PDC）**
   - 突破当前仅限 Clip 内部的包络局限，引入**轨道级时间线自动化（Track Automation Lanes）**（音量、声像、发送量、任意内置/CLAP/AAP/桥接插件参数，支持 Read/Write/Latch/Touch 录制）。
   - 引入**全链路插件延迟补偿（Automatic Plugin Delay Compensation, PDC）**：采集 CLAP `clap_plugin_latency`、桥接插件与内置线性相位/前瞻 DSP 延迟，在 DAG 路由中自动插入延迟对齐缓冲。

---

### Phase 3：`0.6.x` 采样器、更多内置乐器与音频处理扩展

**目标**：依托 `0.4.x` 的 `Collect All` 资源管理底座，显著丰富开箱即用的音色生产能力。

1. **内置多采样器与鼓机（Sampler & Drum Rack）**
   - **切片与多采样乐器（Irides Sampler）**：支持单采样/多键区映射、循环点（Loop Start/End + Crossfade）、瞬态切片（Transient Slicing）、滤波与多包络调制，并可读取 SFZ 等开源采样格式。
   - **鼓机机架（Drum Rack）**：16-Pad 独立采样槽，每个 Pad 拥有独立音高/滤波/包络/声像/输出子链，可直接拖入本地采样或切片。
   - 与 `Collect All` 深度集成：采样器引用的所有音频样本自动纳入工程资产清单与打包范围，彻底避免跨设备丢采样。
2. **内置乐器与 DSP 效果器扩充**
   - 逐步补齐常用创作型原生 DSP：多段参量均衡器（带实时 FFT 频谱仪）、多段压缩/动态 EQ、卷积混响（支持导入用户 `.wav` IR 脉冲响应）、立体声声场/中侧处理（M/S Utility）、限制器/母带响度表（True Peak + Integrated LUFS）。
   - 持续打磨现有波表/建模合成器的调制路由与音色库质量。

---

### Phase 4：`0.7.x` 进程隔离与安全可扩展架构

**目标**：在不牺牲实时音频低延迟与 Android 平台约束的前提下，提高宿主容错性与可扩展性。

1. **选择性进程隔离（Selective Process Isolation）**
   - **现状**：AAP 插件已运行在独立 `AudioPluginService` 进程中；而原生 ARM64 `.clap` 插件、ONNX Runtime DiffSinger 推理目前与主 DAW 同进程运行，单个第三方 `.clap` 崩溃或 ONNX OOM 会直接带崩整个宿主。
   - **方向**：
     - 对**第三方外部 `.clap` 插件**与 **DiffSinger ONNX 离线推理**采用**可选/默认独立子进程**（Android `android:process=":plugin_sandbox"` / `:vocal_worker` + `ashmem`/`AAudio` 共享内存环形缓冲），内置受信模块（核心引擎、自带乐器/效果器）继续保留在主进程以保证最低延迟与零额外 IPC 开销。
     - 当隔离进程崩溃或被系统 LMK 查杀时，宿主自动旁路对应插件/中止渲染任务并弹窗提示，保证工程不丢、音频主引擎不中断。
2. **参考 DSH 理念的安全模块化插件体系（宿主扩展能力）**
   - 严格区分**音频 DSP 插件**（CLAP / AAP / VST3 桥接）与**工作流扩展插件**（脚本/工具/AI 扩展/导入导出器）：
   - 借鉴 DSH（DeepSeek Harness）的**显式声明能力 + 权限最小化 + 契约化 API** 思想：
     - 扩展模块以声明式 Manifest 注册（如自定义 MIDI 变换工具、和声/节奏生成器、歌声音素词典/G2P 规则、自定义工程导出器、AI Skill 工具包），**禁止直接访问任意文件或网络**，所有操作经由受控的宿主只读/事务 API 审核执行，支持一键启用/禁用、版本兼容校验与零副作用回滚。

---

### Phase 5：低优先级与长期演进项

以下能力已明确纳入长期视野，但在核心稳定性、混音架构与采样器稳定前保持**低优先级**：

- **手机竖屏布局深度适配**（低优先级）：目前以大屏平板横屏为主力交互形态；后续在平板核心交互定型后，再针对手机竖屏精简操作密度与手势流。
- **硬件与专业同步生态**：Ableton Link 无线节拍同步、MIDI 2.0 高精度控制器映射（MIDI Learn）、多通道 USB 音频接口分轨输入/输出路由、时间线节拍/速度变化轨（Tempo & Time-Signature Track）。
- **专业编曲与录音细节**：音频录制多遍 Comping（Take Lanes）、冻结/原地并轨（Freeze / Bounce-in-Place，显著降低复杂插件与桥接轨道的 CPU 占用）、音频瞬态量化与音频编辑（裁切静音、标准化、反转、相位翻转）。
- **工程协作与开放格式互操作**：支持 **DAWproject**（Bitwig / PreSonus 等推动的开放跨 DAW 工程交换格式）导入导出，降低用户锁定风险。

---

## 三、对比成熟桌面 DAW：关键功能差距清单

为避免闭门造车，以下明确列出 IridesWave 距离成熟桌面 DAW（如 Ableton Live / Reaper / Logic / Cubase / FL Studio）仍缺失的核心基础能力，并在上述阶段中分步补齐：

| 类别 | 成熟桌面 DAW 标配能力 | IridesWave 当前状态 | 计划归属 |
|---|---|---|---|
| **基础编辑** | 片段淡入淡出 & 交叉淡化、钢琴窗量化、多轨编组剪辑、音频反转/标准化 | 缺失或仅部分支持 | `0.4.x`（淡入淡出/量化）→ `0.6.x` |
| **工程与资产** | 收集全部文件（Collect All）、缺失文件重定位、自动崩溃恢复、清晰的前后向兼容格式 | 仅有基础 `.irides` 与快照，无 Collect All 与崩溃恢复 | `0.4.x` |
| **混音与路由** | 真正的 Bus/Submix 总线、多路 Aux/Return、侧链路由、独立 Mixer 视图、LUFS/TruePeak 计量 | 仅有伪编组联动与固定 2 路 Return | `0.5.x` |
| **自动化与时序** | 轨道级参数自动化、速度变化轨（Tempo Automation）、节拍变化轨、自动 PDC 延迟补偿 | 仅有 Clip 内包络，固定全局 BPM/拍号，无 PDC | `0.5.x` → 长期 |
| **音频与采样** | 多采样器 / Drum Rack、Freeze 冻结轨、录音 Take/Comping、实时频谱 EQ / 卷积混响 | 仅基础音频剪辑、FlexSync 与基础内置 FX | `0.6.x` → 长期 |
| **稳定性与发行** | 崩溃隔离沙箱、正式优化 Release 分发、完善自动化回归测试 | 无进程隔离（除 AAP），仅 Debug 包 | `0.4.x`（Release）→ `0.7.x`（隔离） |

---

## 四、版本推进原则

1. **先修根因，再加功能**：同一模块的阻塞性 Bug（如循环无声、保存卡顿、音高偏移）优先于新特性排期。
2. **数据安全高于一切**：任何涉及 `.irides` Schema 或存储路径的变更，必须保证旧工程可无损打开，且配备单元测试覆盖回归。
3. **诚实标注能力边界**：实验性或 MVP 级能力（如当前传统 UTAU 支持、手机竖屏布局）在文档与界面中如实说明，不夸大宣传。
