# IridesStudioLink & IridesBridgeServer — IridesWave 电脑端统一算力中心

在 Windows / macOS / Linux 电脑上运行 **IridesStudioLink**（或独立命令行服务端 `IridesBridgeServer.exe`），即可让平板上的 **IridesWave（光波）DAW** 通过 **Wi-Fi 局域网**、**虚拟局域网（ZeroTier / Tailscale / WireGuard）** 或 **USB-C 数据线（`adb reverse`）** 无缝调用电脑端算力：

1. **云端原生插件桥接（CLAP v1.2 + VST3）**：
   - 自动扫描并托管电脑上安装的正版 **CLAP**（如 FabFilter Pro-Q 4、Vital、Surge XT）与 **VST3**（如 Vital、TruePianos、SSDSampler5、Sweetcase EP、Synthesizer V Studio 2 等）插件；
   - 平板实时发送 MIDI / 干声音频 → 电脑原生运行插件并返回立体声浮点 PCM；
   - 平板自动同步插件参数旋钮，并支持一键在电脑桌面弹出插件原厂 GUI 窗口；
   - 离线导出 WAV / MP3 / M4A / FLAC 时同步逐块渲染，零丢音、零错拍。
2. **云端 DiffSinger AI 歌声加速渲染（CUDA GPU / DirectML / CPU）**：
   - 通过 `http://<PC_IP>:24861/api/vocal/render` 接收平板发来的音符、歌词与全部 7 条人声表现力包络曲线；
   - 完整实现 OpenUtau DiffSinger 多阶段 ONNX 推理（`linguistic.onnx` → `pitch.onnx` → `variance.onnx` → `acoustic.onnx` → `NSF-HiFiGAN` / `PC-NSF-HiFiGAN` 神经声码器），优先调度 NVIDIA CUDA（如 RTX 5070）→ DirectML → CPU，大幅缩短渲染耗时。
3. **同源 ReveriePaint 莫兰迪液态玻璃控制面板**：
   - 支持深色 / 浅色双皮肤、中 / 英双语切换；
   - 独立服务开关：插件桥接总开关、CLAP 宿主、VST3 宿主、云端 DiffSinger 渲染、局域网 UDP 自动发现；
   - 一键复制 LAN / 虚拟局域网 / USB-C `adb reverse` 连接地址，实时查看插件库、声库与活动日志。

---

## 快速开始（推荐：一键启动 IridesStudioLink）

### 1. 启动统一伴侣端
双击运行 **`Start-IridesStudioLink.bat`**（或在 PowerShell 执行 `.\Start-IridesStudioLink.ps1`）：

```powershell
.\Start-IridesStudioLink.bat
```

启动后将自动拉起 `IridesBridgeServer.exe`（TCP `:24860` / UDP `:24861`）与控制面板 / 云端 AI 歌声服务（HTTP `:24861`），并以独立桌面窗口打开 `http://127.0.0.1:24861`。

> **可选：启用电脑 GPU / CPU 云端 DiffSinger AI 歌声渲染**
> `IridesStudioLink` 本身仅依赖 Python 3 标准库即可运行；如需开启云端 DiffSinger ONNX 推理，请按显卡类型安装可选依赖：
> ```powershell
> # NVIDIA 显卡（CUDA 加速，推荐 RTX 系列）
> pip install onnxruntime-gpu numpy pyyaml
> # AMD / Intel 显卡（Windows DirectML 加速）
> pip install onnxruntime-directml numpy pyyaml
> # 纯 CPU 渲染
> pip install onnxruntime numpy pyyaml
> ```
> 然后在控制面板「DiffSinger 声库与声码器」页签中指定 OpenUtau `Singers` 目录与声码器目录即可。

### 2. 平板连接方式
- **Wi-Fi 局域网模式（自动发现）**：确保平板与电脑在同一 Wi-Fi 下，打开 IridesWave → **设置 → 插件 / 电脑算力连接 → 扫描局域网电脑**。
- **虚拟局域网模式（ZeroTier / Tailscale / WireGuard，跨网远程编曲）**：在 `IridesStudioLink` 左侧「连接地址」中一键复制 `10.x.x.x` 或 `100.x.x.x` 虚拟局域网 IP，在平板手动输入该 IP（端口 `24860`，控制/AI 端口自动映射为 `24861`）。
- **USB-C 超低延迟直连模式（往返延迟 < 1ms）**：用 USB-C 线连接平板和电脑并执行：
  ```powershell
  adb reverse tcp:24860 tcp:24860 && adb reverse tcp:24861 tcp:24861
  ```
  然后在平板中连接 `127.0.0.1` 端口 `24860`。

---

## 独立使用命令行桥接服务 `IridesBridgeServer.exe`

默认自动扫描：
- **CLAP**：`C:\Program Files\Common Files\CLAP`、`%LOCALAPPDATA%\Programs\Common\CLAP`
- **VST3**：`C:\Program Files\Common Files\VST3`、`%LOCALAPPDATA%\Programs\Common\VST3`

常用命令行参数：
```powershell
# 启动 CLAP + VST3 双格式桥接服务（默认 TCP 24860 / UDP 24861）
.\IridesBridgeServer.exe

# 仅扫描已安装的 CLAP & VST3 插件并以 JSON 输出后退出
.\IridesBridgeServer.exe --list-only

# 仅启用 VST3 并附加自定义插件目录，关闭 UDP 广播
.\IridesBridgeServer.exe --no-clap --no-udp --vst3-dir "D:\AudioPlugins\VST3"

# 自定义端口与额外 CLAP / VST3 路径
.\IridesBridgeServer.exe --port 24860 --clap-dir "D:\AudioPlugins\CLAP" --vst3-dir "D:\AudioPlugins\VST3"
```

### 从源码编译（Windows MSVC + CMake + Ninja）
```powershell
cmake -S . -B build-msvc -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_CXX_COMPILER=cl
cmake --build build-msvc
Copy-Item -Force build-msvc\IridesBridgeServer.exe .\IridesBridgeServer.exe
```

---

## HTTP API 概览（供 IridesWave Android 客户端调用，默认端口 `24861`）

| 端点 | 方法 | 说明 |
| --- | --- | --- |
| `/api/status` | `GET` | 返回主机名、所有 LAN/虚拟局域网/USB 地址、各服务状态、ONNX 算力提供者、已扫描 CLAP/VST3 插件、声库/声码器及实时日志 |
| `/api/config` | `POST` | 更新并持久化 `studio_link_config.json`，按需启停或重启 `IridesBridgeServer.exe` 并重新扫描 |
| `/api/rescan` | `POST` | 重新扫描全部 CLAP/VST3 插件与 DiffSinger 声库/声码器 |
| `/api/vocal/voicebanks` | `GET` | 列出已发现的 DiffSinger 声库与神经声码器 |
| `/api/vocal/render` | `POST` | 执行 OpenUtau DiffSinger ONNX 推理并返回 `application/octet-stream`（little-endian signed 16-bit mono PCM，附带 `X-Sample-Rate`、`X-Engine-Summary`、`X-Provider` 响应头）；未启用或缺少依赖时返回 `503`，声库/声码器缺失返回 `404` |

---

## 开源协议与致谢（Open-Source Attributions）
- **CLAP v1.2 ABI 规范**：基于开源社区 **free-audio/clap**（https://github.com/free-audio/clap ，MIT License）。
- **VST3 二进制 COM 宿主实现**：遵循公开的 **Steinberg VST3** 二进制接口规范，由 IridesWave 独立实现零外部 SDK 依赖的 C++17 COM 宿主。
- **远程插件桥接架构致谢**：远程宿主思路参考开源项目 **AudioGridder**（https://github.com/apohl79/audiogridder ，MIT License）等社区先驱，由 IridesWave 独立编写精简协议与 C++17 实现。
- **DiffSinger 歌声合成推理规范**：遵循 **OpenUtau**（https://github.com/stakira/OpenUtau ，MIT License）与 **OpenVPI DiffSinger / Vocoders**（https://github.com/openvpi/DiffSinger ，Apache-2.0；https://github.com/openvpi/vocoders ）的开放 ONNX 模型规范。
