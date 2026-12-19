# IridesWave UI 设计与交互统一性规范

> 本文档为 IridesWave 后续所有 UI / 交互开发的强制约束基准。所有新增界面、组件改造与弹窗设计均须遵守以下规范。

---

## 1. 视觉色彩与材质层级（Theme Tokens）

- **禁止硬编码颜色**：除音轨调色板、音频波形/电平语义色及透明黑遮罩外，所有背景、边框、文字与强调色必须取自 `LocalStudioPalette.current`。
- **表面层级梯度**（由底至顶）：
  1. `bgDeepest`：最深底槽、进度/数值凹槽。
  2. `bgCanvas` / `bgCanvasAlt`：编排画布、钢琴卷帘主网格。
  3. `bgPanel`：侧边栏、轨道头、机架卡片、底部状态栏。
  4. `bgElevated` / `bgFloating`：弹窗、菜单、悬浮窗、钢琴浮层。
  5. `bgSurface` / `bgSurfaceHover`：按钮、滑块轨道、可交互标签。
- **玻璃质感与边框**：面板与浮窗使用 `Modifier.glassBorder(shape)` 绘制高光边线，响应 `glassOpacity` 与 `surfaceContrast` 主题设置。

---

## 2. 圆角系统（必须响应主题圆角设置）

- **禁止直接硬编码静态容器圆角**：除圆形（`CircleShape` / `50%` 胶囊按钮）及 1–2dp 极细指示条外，所有面板、卡片、弹窗、按钮、芯片、输入框圆角必须通过 `StudioPalette.scaledRadius(baseDp)` 或 `StudioPalette.roundedShape(baseDp)` 计算。
- **基准圆角梯度**：
  - `4.dp` – `6.dp`：紧凑标签、小型开关、轨道小按钮、片段（Clip）圆角。
  - `8.dp` – `10.dp`：常规按钮、输入框、菜单项、芯片（Chip）、内嵌机架卡片。
  - `12.dp` – `14.dp`：工具栏容器、底部信息栏、侧边面板卡片。
  - `16.dp` – `20.dp`：自由悬浮窗、模态弹窗、设置面板。
- 当用户调整“主题设置 -> 圆角缩放（`cornerRadiusScale`）”时，全应用界面圆角须同步变化。

---

## 3. 动效与过渡规范（必须响应动画速度设置）

- **统一读取 `LocalAnimationSpeed.current`**：所有 `animateDpAsState`、`animateFloatAsState`、`animateColorAsState`、`AnimatedVisibility`、`animateContentSize` 及滚动平滑动画，必须通过 `StudioMotion.durationMs(baseMs, animSpeed)` 计算时长。
- **支持关闭动画**：当 `AnimationSpeed.OFF` 时，时长为 `0ms`（`snap()` / `EnterTransition.None` / `ExitTransition.None`），不得残留不可关闭的强制过渡。
- **滚动平滑动画**：播放中点击“回到开头”与循环播放回卷到循环起点复用同一套平滑滚动动画，并受主题设置中的“播放头回跳平滑动画”开关控制。

---

## 4. 控件尺寸、标题栏与图标统一性

- **触控热区**：所有核心图标按钮、折叠箭头、开关与窗口控制按钮，可见尺寸或扩展触控热区不小于 `28.dp × 28.dp`（高频编辑控件优先 `32.dp+`）。
- **浮窗标题栏按钮统一**：插件自由窗口等悬浮窗的标题栏操作按钮（自适应、外部窗口、置顶/交互模式、最大化、关闭等）统一采用**等尺寸圆角图标按钮**，仅保留清晰语义图标与 tooltip/contentDescription，避免图文混排导致标题栏拥挤变形。
- **信息密度**：信息栏（`StudioInfoBar`）仅呈现简明操作提示与实时性能状态；AI 编曲助手（Irides 编曲助手 / Irides Assistant）保持对话界面清爽，不展示实时上下文胶囊、Token 消耗及余额条。

---

## 5. 菜单、浮层与视口锚定交互

- **菜单不随时间轴漂移**：在开启“跟随播放头”或播放滚动期间，Clip 长按菜单、循环区域菜单等上下文弹窗必须锚定在弹出瞬间的视口坐标或屏幕安全区域，严禁绑定到随时间轴滚动的音符/片段坐标而发生滑移。
- **连续演奏交互**：钢琴窗（钢琴卷帘左侧琴键及演奏键盘）应支持按住持续发声、手指在琴键上滑动时平滑滑奏（Glissando），禁止被外层容器误判为垂直/水平滚动屏幕。
- **多选操作完整性**：音轨复选模式下，只要存在已选且可删除的轨道（遵循至少保留 1 条轨道的安全底线或批量删除规则），批量操作栏必须一致提供“删除所选”等完整操作。

---

## 6. 面板布局与原生插件窗口（AAP）

- **底部面板高度独立**：设备机架与钢琴卷帘支持独立记忆面板高度（受主题设置开关控制），切换底部视图时平滑恢复各自上次调节的高度。
- **内嵌 AAP 插件尺寸与遮罩**：
  - 机架内嵌 AAP 卡片不设过窄死上限，支持自适应占满可用区域并允许用户手动拖拽调节宽度。
  - 当多个插件同时展开内嵌原生画面并超出机架可视区域时，必须对 `SurfaceView` 执行视口裁剪/遮罩，严禁溢出覆盖右侧编曲助手或其它同级面板。
- **自由窗口与浮层共存**：
  - 弹出钢琴浮层时，底部机架内嵌 `SurfaceView` 可暂挂避让，但独立的插件自由悬浮窗**不得暂挂**。
  - 多窗口插件自由窗口采用独立非模态宿主窗口（允许外部交互），支持点击置顶、拖拽、缩放，并在插件设置中提供开关以兼顾多窗效率与低配设备稳定性。

---

## 7. 渲染性能与列表虚拟化

- **超视口音轨懒渲染**：编排视图与轨道列表仅渲染处于当前可见视口（含合理上下缓冲）内的音轨，超出视口较远的音轨跳过重型绘制与子组件组合，确保 32–64+ 轨工程依然流畅。
- **稳定 Key 与节流**：列表项始终使用稳定业务 ID 作为 `key`；高频遥测与参数回读使用节流采样，避免在主线程/UI 线程产生 Binder 或重组风暴。

---

## 8. 文本输入框焦点管理规范

- **避免弹窗/浮层内的单焦点陷阱**：在 Compose `Dialog` 或独立浮层中，如果仅存在单个常驻 `BasicTextField` / `TextField`，调用 `focusManager.clearFocus()` 后 Android 视图焦点系统往往会自动把焦点重新归还给唯一的文本输入节点，导致光标无法消失、软键盘反复弹出或点击外部难以取消输入态。
- **推荐的“显式编辑态 + 焦点吸收容器”模式**：
  1. **显式编辑状态（`isEditing`）**：非编辑态下不常驻可聚焦输入框，或仅展示轻量占位/标签视图；仅在用户明确点击输入区或光标槽位时进入编辑态，并通过 `LaunchedEffect` 请求输入焦点与唤起软键盘。
  2. **焦点吸收宿（Focus Sink）**：在弹窗/页面外层根容器挂载 `Modifier.focusRequester(focusSinkRequester).focusable()`。
  3. **统一失焦函数（`dismissFocus()`）**：失焦时必须按顺序执行：① 提交草稿文本 → ② 退出 `isEditing = false` → ③ 将焦点转移至 `focusSinkRequester.requestFocus()` → ④ 调用 `focusManager.clearFocus(force = true)` → ⑤ 同时调用 `LocalSoftwareKeyboardController.current?.hide()` 与 `InputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)` 确保软键盘立即收起。
- **多路径一致失焦**：点击输入框以外的任意非输入区域（通过 `PointerEventPass.Initial` 监测，不阻断正常按钮点击）、点击输入框内右侧完成按钮（`√`）、按下软/硬键盘的 `Done` / `Enter` / `Escape` 键、切换标签页或关闭弹窗时，均须无条件触发 `dismissFocus()`。
- **标签混合输入框交互**：输入框内含可交互芯片/标签（如和弦按住试听标签）时，禁止在标签内部放置易误触的小型 `×` 删除键，且触摸标签本体不应误触发外层输入框重新抢占焦点；改用标签间隙可定位光标 + 统一尺寸样式的完成（`√`）/ 退格（`⌫`）/ 清空（`×`）工具按钮完成编辑。

---

## 9. 命名与双语一致性

- 所有面向用户的文案统一经 `LocalStrings.current`（`Strings.kt`）提供中英双语支持。
- 固定产品术语：AI 助手统一称 **Irides 编曲助手 / Irides Assistant**；音频时间拉伸统一称 **FlexSync**。

---

## 7. 混音台面板与通道条（0.5.0dev13–dev22 定稿）

- **根容器**：`p.roundedShape(18.dp)` + `clip` + `background(p.bgPanel)` + `glassBorder(shape)`，与编曲窗一致；工具栏下方只用 `0.5.dp` `p.borderHairline` 分隔，禁止任何亮色实线。
- **通道条**：轨道/编组/返回宽 `134.dp`、主输出 `142.dp`，圆角 `StudioRoundedShape(12.dp)`。未选中一律用中性卡底 `p.bgCanvas.copy(alpha = if (p.isLight) 0.7f else 0.55f)`；只有选中才上色 `strip.color.copy(alpha = 0.14f/0.13f)` 并加 `0.9.dp` 彩色描边。编组/返回/主输出只用**顶部 2 dp 强调线**标识身份，禁止常驻填充高亮（选中高光必须再次点击即可取消）。
- **面板内分区**：`StripSection` / `SettingsPanel` 统一为 `bgDeepest.copy(alpha = 0.30f..0.32f)` 底 + `StudioRoundedShape(8..12.dp)` + 标题栏 + `0.5.dp borderHairline` 分隔线。**注意**：`copy(alpha = 0.6f)` 是覆盖而非相乘，会把调色板发丝线画成近白实线，分隔线一律直接用 `p.borderHairline` 或 `Brush.horizontalGradient(Transparent, borderHairline, Transparent)`。
- **控件甲板**：增益/声像旋钮 + M/S + 推子 + dB 读数放在同一块 `bgDeepest 0.32f` 底板里，与上方插入/发送面板同款。旋钮 = 标题（7sp）+ 34dp 盘体 + 读数（8.5sp）；推子刻度与 0 dB 参考线必须走**同一套 dB 映射**（`-60..+3.52 dB` 线性映射到行程），0 dB 用 `accentPrimary`，数字档位 ≥5 档，读数字号 9.5sp 且行高 ≥24dp。
- **选中同步**：混音台选中状态提升到工作区；点音轨通道条即选中该轨道；选中总线/主输出时设备机架展示并编辑其插入链，且编曲窗改选轨道后机架回落。

## 8. 通道设置窗口（0.5.0dev16–dev18 定稿）

- 自定义 `Dialog`：`widthIn(max = 560.dp).fillMaxWidth(0.9f).heightIn(max = 720.dp)`，标题栏 = 通道色条 + 名称 + 类型标签 + 右上关闭；底部固定「完成」胶囊。
- 内容按用途分区，每个分区一个 `SettingsPanel`：**通道**（名称/输入增益）→ **路由与发送** → **插入效果** → **侧链**（检测源 + 驱动本通道压缩器）→ **乐器与插件** → **危险操作**。添加类操作放分区标题栏右侧，空列表显示占位文案「还没有内容」。
- 内容超出可视区时，底部加 `26.dp` 由透明到 `bgElevated` 的渐变遮罩，且只在还能继续滚动时出现。

## 9. 资源库 · 乐器分类（0.5.0dev28–dev34 定稿）

- 四个根分组顺序固定：**导入的 SoundFont 音源 → 真实采样音源库 · GeneralUser GS → 波表合成器 → OpenUtau 歌声合成引擎**。根分组间距必须完全一致：列表 `verticalArrangement = spacedBy(4.dp)`，组 item 内不允许再额外加 `Spacer`（历史 bug：波表组多一个 `Spacer(2.dp)`，导致它与上一组间距多 4 px）。
- 组标题统一用 `InstrumentLayerGroupHeader`（`indentLevel` 0 = 根，1 = 子）。**一个 LazyList item 里输出多个组件时必须用 `Column` 包起来**，否则会叠压、间距异常。
- **置顶入口**统一规范（SoundFont 音源库、DiffSinger 神经声库同为该样式）：`padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 4.dp)` + `StudioRoundedShape(10.dp)` + `accent.copy(alpha = 0.20f)` 底 + 主标题 10.5sp Bold 强调色 + 副标题 9sp `textMuted` + 右侧 15dp 图标。入口**只在所在文件夹展开时显示**，折叠即隐藏。
- 列表行统一用 `IndentedResourceItem`（试听、收藏、备注、改色、拖拽、单击/双击行为完全一致）；禁止为某类资源另写简化行。
- 导入音源文件夹层级：根「导入的 SoundFont 音源」→ 每个 `.sf2` 一个子文件夹（badge 显示体积）→ **该文件自身的预设**（名称 + `音色/鼓组 + program` 副标题）。预设必须来自 SF2 `pdta/phdr`，严禁套用内置 GeneralUser GS 目录的名字或数量。

## 10. 音源管理 / 预设浏览窗口

- 管理窗口沿用 OpenUTAU 声库管理器 / 神经网络模型管理器的设计：强调色图标 + 标题 + 数量副标题 + 关闭按钮 + `0.5.dp` 分隔线 + 胶囊主操作（导入 .sf2）+ 列表卡片（色条、名称、体积/预设数、删除）+ 空态引导 + 删除二次确认。
- 预设窗口内置与导入**同一个窗口、同一种卡片**：`SoundFontPresetBrowserDialog` + 共享 `Sf2PresetCard`（名称 / 副标题 / 试听圆钮 / 当前项打勾高亮）。导入模式：标题为 `音源名（N 个预设）`，副标题注明预设来自该文件，隐藏分类栏，搜索提示同步改为该音源的预设搜索。
- 试听按钮状态必须由稳定的预览 key 驱动：内置 = `sf2_<presetId>`，导入 = `sf2imp_<pathHash>_<bank>_<program>`；`playing = true` 显示暂停图标，加载中显示进度圈。预览只走预览设备，绝不写入工程。

## 11. 浮层钢琴的乐器菜单

- 排序固定：**真实采样音源库 → IridesWave 合成器预设 → 导入的音源**（导入分组带分隔线 + 小标题）。导入音源不能夹在内置采样与合成器之间。
- 「真实采样音源库」入口必须恒定打开内置目录，即使当前轨道正在使用导入音源（用显式来源标记区分，不能凭当前设备推断）；导入入口恒定打开对应音源。
- 菜单内点导入音源 → 走统一预设窗口；左右箭头在同一 `.sf2` 内循环并保留该文件路径；机架卡片标题显示 `<文件名> · <该文件自己的预设名>`。

## 12. 交互与文案一致性

- 试听、应用、删除等操作的行为在所有资源类别中保持一致；试听只在预览设备上发声。
- 导入类操作走系统文件选择器；非法文件（非 RIFF/sfbk）必须拒绝且不留在列表；同名自动加序号，不覆盖内置库。
- 所有用户可见文案接入 `Strings.kt` 双语表，禁止在 Composable 里散落硬编码中文分支。

## 13. 自动化 / 包络编辑（0.5.0dev41 定稿：编曲窗「包络模式」）

- **入口是模式按钮**：编曲窗子工具栏的选择模式组现在是 `手形 / 编辑 / 包络` 三个等尺寸 IconToolButton（与钢琴卷帘的 手形/编辑/铅笔/力度/包络 五模式组同款：25×22 圆角 11 的 IconToolButton、activeColor 分别 accentPrimary / accentPrimary / accentPlay）。包络模式激活时自动退出框选模式；点回手形或编辑会退出包络模式。**不再有底部「包络模式」开关胶囊**，也**不再有独立的「自动化」底部标签页**。
- **参数栏只在包络模式激活时出现**，并且与钢琴卷帘 ENVELOPE 栏**共用同一个 `EnvelopeParamBar` 组件**：0.5dp 分隔线 → 38dp 行 → 左侧 `bgCanvasAlt` 图标块（ShowChart，accentPlay，宽度 = keyAxisWidth / 编曲窗 46dp）→ 参数下拉胶囊（26dp 高，圆角 10，名称 accentPlay 11sp SemiBold + ArrowDropDown）→ `控制点 / 手绘 · <网格>` 分段开关（26dp 高，圆角 13，选中 accentPlay 底 + onAccent 字 10sp）→ 点数读数（等宽 10sp）→ 弹性空白 → 「清除」按钮（仅有点时显示，accentArm 16% 底）。任何一边改动都必须改这个共享组件。
- **参数菜单统一**：由 `EnvParamChoice(id, label, section, hasPoints, accent)` 驱动、`StudioDropdownMenu` 呈现、分段标题（`section`）+ 有点的条目在名称后带 ●。钢琴卷帘列 `片段包络`（EnvelopeParamType 全量，人声轨含 `歌声参数` 段）；编曲窗列 `轨道自动化`（推子 / 声像 / 发送→总线）+ 同样的 `片段包络` 段。id 约定：`clip:<EnvelopeParamType>`、`mix:FADER|PAN|SEND:<busId>`。
- **作用域由所选参数决定**：编曲窗选 `mix:*` 即编辑该轨的 `MixRoute.lanes`（绝对拍，推子 0..1.5 / 声像 -1..1 / 发送 0..1），选 `clip:*` 即编辑各 clip 的 `clip.envelopes`（clip 相对拍，0..1）。钢琴卷帘只编辑所选 clip 的包络。
- **交互**（对齐钢琴卷帘包络）：控制点模式 点空白加点 / 拖动移动点 / 长按删除；手绘模式 按住拖动连续写入（区间外旧曲线保留）；1/8 拍吸附；拖动/手绘期间只改本地草稿，松手才提交一次。包络模式下泳道手势优先用于编辑，关闭模式后恢复正常选择/滚动。
- **写入路径**：通道 → `onChangeTrackLanes` → workspace `engine.syncMixGraph(next)`；片段 → `onChangeClipEnvelopes` → `commitProject` + `engine.syncTrackDevicesInPlace(next, trackIndex)`。
- 尚未支持：任意插件/合成器设备参数（`DeviceModel.parameters`）的自动化——引擎目前只有固定的 clip 包络车道（含合成器 滤波截止/共振/波表形态）；设备参数自动化需要新增原生动控制器通道，列为后续工作。
- 主输出（`masterVolume`）无 `MixRoute`，暂无主输出自动化。

### 13.1 设备参数自动化（0.5.0dev42）

- 参数菜单第三段「设备 · <设备名>」：条目来自 `track.devices[*].parameters`（合成器 / SF2 / 插件），id 约定 `dev:<slotIndex>:<paramId>`。
- 存储：`MixRoute.deviceLanes: List<DeviceParamLane>`（track 级、绝对拍、归一化 0..1，按 deviceSlot+paramId 寻址），与通道车道同在 `MixRoute`，`MixerRouting.valid` 校验点序/值域，`ProjectSerializer` 读写 `deviceLanes`。
- 回放：工作区 16ms 控制周期按播放头采样 → 映射到 `ParameterModel.minValue..maxValue` → `engine.setDeviceParameterWithGroups`（仅变化时写；首点前回退手动值）。
- 片段包络菜单只保留片段固有参数：`clipIntrinsicEnvelopeParams` = PITCH_BEND / CLIP_GAIN / PAN / SEND_DELAY / SEND_REVERB（+人声轨的歌声参数）；FILTER_CUTOFF / FILTER_RESO / WAVETABLE_MORPH 已从片段包络移除，改由设备参数自动化承担。钢琴卷帘默认包络参数改为 CLIP_GAIN，并对不在允许集合的旧选择做回退。
- 通道参数 FADER 的显示名统一为「音量 / Volume」（不再叫「推子」）。
- 包络手势与钢琴卷帘对齐：`awaitEachGesture` 原始循环；双指或 `isMultiTouchSuppressed`（全局双指/快捷键静默窗口）时立刻清空草稿、380ms 冷却且不消费事件（允许双指滚动）；点空白加点、拖动移动点、双击点删除、手绘连续写入（区间外保留）。

## 14. 共享 UI 组件（`UiKit.kt`，0.5.0dev38）

- `PinnedEntryBanner(title, subtitle, accent, icon, onClick)`：库内所有「置顶入口」的唯一实现（padding 10/2/2/4、圆角 10dp、强调色 20% 底、标题 10.5sp Bold、副标题 9sp muted、图标 15dp）。新增入口一律复用它，禁止再手写 Row。
- `ManagerDialogFrame(title, subtitle, icon, accent, onDismiss, content)`：资源管理器弹窗的统一框架（520dp/620dp、图标+标题+副标题+关闭、0.5dp 分隔线、content 为 `ColumnScope`）。新管理器必须使用它。
- `SettingRow(title, caption?, control)`：设置面板内的统一行（左标题 11sp Medium + 副标题 9sp muted，右控件，间距 8dp）。设置项迁移时使用。

## 15. 发布包约束（0.5.0dev38）

- Release 仅构建 `arm64-v8a`（不产 x86_64 与 universal APK）；R8 + 资源收缩保持开启。
- 签名优先级：`keystore.properties` / `IRIDES_KEYSTORE_*` 环境变量 → release 签名；缺省回退 debug 签名。切换签名会导致覆盖安装失败，必须先备份工程再卸载重装。
