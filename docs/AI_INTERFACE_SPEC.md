# IridesWave AI 编曲助手 · 接口设计规范

> 适用范围：`core-model/.../DawAiProtocol.kt`（协议、上下文、执行器）以及 `app/.../AiCopilotSheet.kt`（动作展示）。本规范约束新增/修改 AI 能力的实现方式。

## 1. 分层与职责

| 层 | 位置 | 职责 |
|---|---|---|
| 动作定义 | `sealed interface DawAiAction` | 每个可执行动作一个 data class，只描述参数与默认值 |
| 解析 | `DawAiProtocol.parsePlanFromLlmText` | 把 LLM 的 JSON 容错解析为 `DawAiPlan`/`DawAiAction`，不可解析的动作返回 null 被丢弃 |
| 系统提示 | `DawAiProtocol.buildSystemPrompt` | 告诉模型有哪些动作、参数格式、工作流约束 |
| 上下文 | `DawAiContextBuilder.buildPromptContext` | 把工程状态序列化为紧凑文本（CTX / LIVE / MIX / SF2_IMPORT / TRK / SEL_*） |
| 执行 | `DawAiCommandExecutor.applyPlan` | 纯函数：`DawProjectModel -> DawAiApplyResult`，不触碰引擎与 UI |
| 展示 | `presentAiAction`（AiCopilotSheet） | 把动作翻译成卡片上的分类、图标、摘要；**新增动作必须补分支**（when 无 else，编译期强制） |

约束：
- 协议层（core-model）不得依赖 Android / Compose / 引擎 API。
- `applyPlan` 只做不可变工程变换，返回 `DawAiApplyResult`；UI 负责提交、引擎同步与撤销。
- 动作必须幂等或可确定重放：同样的 context + 动作序列得到同样的工程。

## 2. 上下文格式（喂给模型的文本）

```
CTX:bpm=120 sig=4/4 scale=C_MAJOR pos=0.0 loop=0..32
LIVE:play=OFF bar=1.1 metro=OFF masterVol=0.90 cpu=3% ... peak=-12.3/-12.1 gr=[Drums:-3.2dB]  （可选，实时工作区状态；peak 为主输出峰值 dBFS，gr 为总线压缩器增益衰减）
MIX:
bus#<busId> <name>[G v=0.90 p=0.0 trim=1.00 out=master] sends=[<busId>:<level><pre|post>[:p<pan>]] det=[<busId>#<slot>@<gain>] fx=[s<slot>:<pluginShort>[ (off)]]
SF2_IMPORT:
font "<导入音源显示名>" presets=<N> ["<预设名>"(<bank>/<program>), ...最多8个]
TRK:
*#0 <name>[M v=0.85 p=0.0 trim=1.00 out=master] d=[<slot>:<pluginShort>] c=[<clip>] sends=[...] det=[...]
SEL_PARAMS(#i): … （选中轨设备参数）
```

规则：
- 总线 ID 以 `bus#<id>` 给出；动作里的 `bus` 字段同时接受 ID 与名称（不区分大小写），由 `findBus` 解析。
- 轨道路由摘要 `trim/out/sends/det` 必须出现在每一条 `TRK` 行；缺失会让模型无法判断当前路由。
- 导入音源以 `SF2_IMPORT` 段落给出，最多列 8 个预设示例；完整预设由 UI 的选择器提供给用户，不塞进提示词。
- 上下文按内容哈希去重（`[CTX_UNCHANGED]`），因此新增字段必须保持确定性排序（buses 按 `mixBuses` 顺序，tracks 按 `index`）。

## 3. 动作清单

### 3.1 已有（轨道/片段/设备）
`replace_clip_notes`、`append_clip_notes`、`add_clip`、`modify_clip_notes`(别名 `transform_notes`/`set_vocal_lyrics`)、`update_clip_options`、`duplicate_clip`、`split_clip`、`delete_clip`、`replace_clip_notes`、`create_midi_track`、`delete_track`、`set_device_params`、`add_fx`、`remove_device`、`toggle_device_bypass`、`set_track_mixer`、`set_clip_automation`、`clear_clip_automation`、`set_project_meta`、`seek_playhead`、`generate_chords`、`generate_bassline`、`generate_drum_pattern`。

### 3.2 混音台 / 总线 / 路由 / 侧链（0.5.0dev36 新增）

| type | 主要字段 | 语义 | 校验 |
|---|---|---|---|
| `create_bus` | `kind` = `group`(默认) / `return`，`name` | 新建总线，默认名 `Group N` / `Return N`，ID 为 `bus_<nanoTime>` | 名称截断 20 字 |
| `update_bus` | `bus`(id 或名称)，`newName`，`volume`，`pan`，`trim`，`muted`，`solo`，`output` = `master` 或总线 | 改总线推子/声像/输入增益/静音独奏/输出去向 | 目标总线必须存在；输出不得指向自身；**变更后必须通过 `MixerRouting.orderedBuses` 检测**，成环则整条动作跳过 |
| `delete_bus` | `bus` | 删除总线，指向它的 output/send/detector 用 `MixerRouting.withoutTarget` 回退/移除 | 同上 |
| `set_track_route` | `trackIndex`，`output`，`trim`，`sendBus`，`sendLevel`，`sendPan`，`sendPreFader`，`addSend`，`removeSend` | 设置轨道输出、输入增益；增/改/删一条发送 | 同 `update_bus`；发送量 0..1，声像 -1..1，trim 0..4 |
| `set_sidechain` | `bus`(目标总线)，`slot`(0..7)，`sourceTrack` 或 `sourceBus`，`gain`，`preFader`，`remove` | 把源通道（轨道或总线）接到目标总线上指定槽位压缩器的检测输入；`remove=true` 移除 | 目标总线必须在 `slot` 上存在内置压缩器（`MixerRouting.orderedBuses` 的 `valid` 会校验）；成环则跳过 |
| `add_bus_fx` | `bus`，`fx`(filter/eq3/comp/chorus/drive/reverb/delay)，`params` | 给总线加内置效果（已存在同插件则更新参数），槽位取 0..7 最小空闲 | 总线必须存在；无空槽跳过 |
| `set_bus_device_params` | `bus`，`slot`，`params` | 改总线插入参数（`id`/`name` + `norm`/`value`，见 `AiParamSpec`） | 参数匹配规则同 `set_device_params` |
| `toggle_bus_device_bypass` | `bus`，`slot`，`bypassed` | 旁通/启用总线设备 | — |
| `remove_bus_device` | `bus`，`slot` | 删除总线设备 | — |

### 3.3 混音自动化（dev38）

| type | 主要字段 | 语义 | 校验 |
|---|---|---|---|
| `set_mix_automation` | `trackIndex` 或 `bus`/`busId`，`parameter` = `fader`(默认)/`pan`/`send`，`sendBus`，`points`（`[[beat,value],...]` 或 `[{b,v},...]`），`enabled` | 替换该通道指定参数（+发送）的整条自动化曲线；曲线在首个点之前回退为手动值 | 点按拍升序去重；`MixLane.valid`：时值唯一递增、值域 fader 0..1.5 / pan -1..1 / send 0..1；整条候选工程再过 `MixerRouting.orderedBuses` |
| `clear_mix_automation` | `trackIndex` 或 `bus`/`busId`，`parameter` = `fader`/`pan`/`send`/`all`(默认)，`sendBus` | 删除匹配的自动化曲线；参数省略即全部删除 | 无变化则跳过 |

自动化曲线在 UI 上由底部「自动化」标签页的时间线泳道编辑（0.5.0dev39 起；通道设置窗口只显示摘要）。

`CTX` 的 `TRK` / `MIX` 行在存在自动化时追加 `auto=[FADER:n, PAN:n, SEND:<busId>:n]`，停用的曲线带 `x` 后缀（如 `FADER:3x`）。

### 3.4 轨道与导入音源

| type | 主要字段 | 语义 |
|---|---|---|
| `create_track` | `trackType` = `midi`(默认)/`audio`/`vocal`，`name`，`instrument`，`presetIndex` | 新建指定类型轨道；midi/vocal 用 `createInstrumentDeviceFromKey` 解析乐器键；audio 为无乐器空轨；受 `maxTrackLimit` 约束 |
| `set_soundfont` | `trackIndex`，`font` = 导入音源显示名 或 `builtin`/省略，`bank`，`program` | 替换该轨的 SoundFont 乐器：`font` 匹配 `SF2_IMPORT` 列表时保留 `sourcePath`（导入文件），否则用内置 GeneralUser GS；显示名 `文件名 · 该文件预设名` |

`set_device_params` 依旧可以改 SoundFont 设备的 bank/program 参数；**`set_soundfont` 是切换整套音源（含导入文件）的推荐动作**，因为它同时写入 `sourcePath` 并重建设备。

## 4. 执行器约定

- 每个分支以 `continue` 跳过非法动作，并把原因写进 `descriptions`（例如 `skip <bus>: routing would create a cycle`），方便 UI 展示与排错。
- 任何混音台/路由/音源类改动都把 `fullReload = true`，由 UI 走全量 `loadProject`，避免控制线程同步遗漏。
- 轨道改动必须登记 `modifiedTracks`；新建轨道设置 `newSelTrack`。
- 路由类动作必须用 `cur.copy(...)` 构造候选工程并调用 `MixerRouting.orderedBuses(candidate.mixBuses, candidate.tracks.map { it.mixRoute })`，返回 null 即放弃该动作（不修改 `cur`）。
- 总线解析统一走 `findBus(cur, busId, busName)` / `resolveBusRef(...)`，同时支持 ID 与名称。
- 参数校验范围：音量 0..1.5、声像 -1..1、trim 0..4、发送量 0..1、检测增益 0..4、槽位 0..7、bank 0..128、program 0..127。

## 5. 系统提示词规范

- 动作说明必须给出**可复制的 JSON 示例**，并标明取值范围与别名。
- 混音工作流必须写清顺序：`create_bus` → `set_track_route`（output = 总线名）→ `add_bus_fx` → `set_sidechain`；每次创建/删除总线后要重新读 `CTX MIX`。
- 导入音源必须写明：从 `SF2_IMPORT` 取 `font`，`set_soundfont` 保留 `.sf2` 文件；不要虚构不存在的音源名。

## 6. 新增动作的固定流程

1. `DawAiAction` 增加 data class（所有字段给默认值）。
2. `parsePlanFromLlmText` 的 `when(type)` 增加分支 + 参数裁剪/收敛。
3. `applyPlan` 增加 `is DawAiAction.Xxx ->` 分支 + `descriptions.add(...)` + `fullReload`/`modifiedTracks`。
4. `buildSystemPrompt` 的动作列表加编号示例，`buildPromptContext` 如需要补充上下文段。
5. `presentAiAction`（AiCopilotSheet）补展示分支（编译期强制）。
6. 在 `DawModelsTest` 加解析 + 执行测试；`./gradlew :core-model:test` 必须全绿。

## 7. 测试清单（新增能力）

- 解析：未知 type 返回 null；缺必填字段返回 null；别名可用。
- 执行：创建总线后 `mixBuses` 增加且名称正确；`set_track_route` 输出接到总线；成环被拒绝且工程不变；`set_sidechain` 写入源通道 `detectors`；`set_soundfont` 保留 `sourcePath`；`create_track` 三种类型。
