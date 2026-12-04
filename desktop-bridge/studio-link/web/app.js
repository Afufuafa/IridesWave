(() => {
  const I18N = {
    zh: {
      subtitle: "IridesWave DAW 电脑端统一算力中心 · CLAP / VST3 + 云端 DiffSinger",
      rescan: "重新扫描",
      servicesTitle: "核心服务开关",
      servicesDesc: "各模块独立启停，配置实时持久化至 studio_link_config.json",
      restartBridge: "重启桥接",
      svcPluginBridge: "云端插件桥接 (CLAP + VST3)",
      svcPluginBridgeDesc: "通过 TCP 实时流式托管电脑原生乐器与效果器",
      svcClap: "CLAP 宿主",
      svcVst3: "VST3 宿主",
      svcVocal: "云端 DiffSinger AI 歌声渲染",
      svcVocalDesc: "利用电脑显卡 / CPU 加速 OpenUtau DiffSinger ONNX 渲染并返回 PCM",
      svcUdp: "局域网 UDP 自动发现",
      svcUdpDesc: "允许平板一键扫描同一 Wi-Fi 下的本机电脑",
      computeDevice: "AI 推理算力设备",
      devAuto: "自动优先 (CUDA → DirectML → CPU)",
      bridgePortLabel: "插件端口",
      controlPortLabel: "控制/AI端口",
      networkTitle: "连接地址 (局域网 / 虚拟局域网 / USB-C)",
      networkDesc: "在平板 IridesWave → 设置 → 电脑算力连接 中输入以下任意地址",
      usbCardTitle: "USB-C 有线直连",
      usbCardDesc: "超低延迟有线通道（< 1ms），无视 Wi-Fi 抖动，推荐实时演奏 VST3 / CLAP",
      usbConnectBtn: "一键建立 USB-C 直连",
      usbConnecting: "正在检测设备…",
      usbStatusIdle: "未建立",
      usbStatusConnected: "已直连",
      usbAndroidTipPrefix: "平板端连接地址：",
      usbConnectedDevicePrefix: "已绑定设备：",
      usbTip: "手动 ADB 转发命令（备用）：",
      quitService: "退出服务",
      quitToast: "正在安全退出 IridesStudioLink 后台服务…",
      quitDone: "服务已安全退出（零后台残留）",
      copy: "复制",
      tabPlugins: "插件库 (CLAP + VST3)",
      tabVocals: "DiffSinger 声库与声码器",
      tabLogs: "实时活动与渲染日志",
      filterAll: "全部",
      filterInst: "乐器",
      filterFx: "效果器",
      searchPlugins: "搜索插件名称或厂商…",
      customPluginDirs: "自定义额外 CLAP / VST3 扫描目录",
      extraClapLabel: "额外 CLAP 目录（每行一个路径）",
      extraVst3Label: "额外 VST3 目录（每行一个路径）",
      saveAndRescan: "保存并重新扫描",
      onnxMissingTitle: "未检测到 Python ONNX Runtime / NumPy",
      onnxMissingDesc: "安装后即可启用电脑 GPU / CPU 云端 DiffSinger 渲染（RTX 显卡推荐安装 onnxruntime-gpu）：",
      voicebanksDirLabel: "DiffSinger 声库目录（支持 OpenUtau Singers 目录）",
      vocodersDirLabel: "神经声码器目录 (NSF-HiFiGAN / .onnx)",
      voicebanksHeading: "已发现声库",
      vocodersHeading: "已发现神经声码器",
      logHint: "实时记录桥接连接、插件扫描与云端 AI 歌声渲染状态",
      clearLogs: "清空日志",
      statusRunning: "桥接运行中",
      statusStopped: "桥接已暂停",
      statusOffline: "服务未连接",
      instTag: "乐器",
      fxTag: "效果器",
      emptyPlugins: "未发现匹配的 CLAP 或 VST3 插件，请检查开关或添加自定义扫描目录。",
      emptyBanks: "未发现 DiffSinger 声库。可将 OpenUtau 声库解压至上方目录后点击扫描。",
      emptyVocoders: "未发现神经声码器（如 NSF-HiFiGAN .onnx / .oudep 解压目录）。",
      copied: "已复制到剪贴板",
      savedToast: "配置已保存并生效",
      rescanToast: "已完成插件与声库重新扫描",
      restartedToast: "已重启 IridesBridgeServer",
      lastScanPrefix: "上次扫描: ",
    },
    en: {
      subtitle: "IridesWave DAW PC Compute Hub · CLAP / VST3 + Cloud DiffSinger",
      rescan: "Rescan",
      servicesTitle: "Service Controls",
      servicesDesc: "Independent switches persisted to studio_link_config.json",
      restartBridge: "Restart Bridge",
      svcPluginBridge: "Cloud Plugin Bridge (CLAP + VST3)",
      svcPluginBridgeDesc: "Real-time TCP audio/MIDI hosting for native desktop instruments & FX",
      svcClap: "CLAP Host",
      svcVst3: "VST3 Host",
      svcVocal: "Cloud DiffSinger Vocal Renderer",
      svcVocalDesc: "Offload OpenUtau DiffSinger ONNX inference to PC GPU / CPU",
      svcUdp: "LAN UDP Auto-Discovery",
      svcUdpDesc: "Let Android tablets auto-discover this PC over local Wi-Fi",
      computeDevice: "ONNX Compute Device",
      devAuto: "Auto (CUDA → DirectML → CPU)",
      bridgePortLabel: "Bridge Port",
      controlPortLabel: "Control/AI",
      networkTitle: "Connection Addresses (LAN / Virtual LAN / USB-C)",
      networkDesc: "Enter any address below in IridesWave Android → Settings → PC Studio Link",
      usbCardTitle: "USB-C Direct Connect",
      usbCardDesc: "Wired ADB tunnel (< 1ms), immune to Wi-Fi jitter — best for live VST3 / CLAP",
      usbConnectBtn: "One-Click USB-C Connect",
      usbConnecting: "Connecting…",
      usbStatusIdle: "Not Linked",
      usbStatusConnected: "Connected",
      usbAndroidTipPrefix: "Android Host:",
      usbConnectedDevicePrefix: "Device:",
      usbTip: "Manual adb reverse command (fallback):",
      quitService: "Quit",
      quitToast: "Shutting down IridesStudioLink background service…",
      quitDone: "Service exited cleanly (0 background processes)",
      copy: "Copy",
      tabPlugins: "Plugins (CLAP + VST3)",
      tabVocals: "DiffSinger Banks & Vocoders",
      tabLogs: "Live Activity & Logs",
      filterAll: "All",
      filterInst: "Instruments",
      filterFx: "Effects",
      searchPlugins: "Search plugins or vendors…",
      customPluginDirs: "Custom Extra CLAP / VST3 Search Folders",
      extraClapLabel: "Extra CLAP Folders (one path per line)",
      extraVst3Label: "Extra VST3 Folders (one path per line)",
      saveAndRescan: "Save & Rescan",
      onnxMissingTitle: "Python ONNX Runtime / NumPy not detected",
      onnxMissingDesc: "Install optional packages to unlock PC GPU / CPU Cloud DiffSinger rendering:",
      voicebanksDirLabel: "DiffSinger Voicebanks Folder (OpenUtau Singers compatible)",
      vocodersDirLabel: "Neural Vocoders Folder (NSF-HiFiGAN / .onnx)",
      voicebanksHeading: "Voicebanks",
      vocodersHeading: "Neural Vocoders",
      logHint: "Live stream of bridge sessions, plugin scans, and DiffSinger renders",
      clearLogs: "Clear Logs",
      statusRunning: "Bridge Online",
      statusStopped: "Bridge Paused",
      statusOffline: "Disconnected",
      instTag: "INST",
      fxTag: "FX",
      emptyPlugins: "No matching CLAP or VST3 plugins found. Check toggles or custom directories.",
      emptyBanks: "No DiffSinger voicebanks discovered yet. Point to your OpenUtau Singers folder and rescan.",
      emptyVocoders: "No neural vocoders found (e.g. NSF-HiFiGAN .onnx / extracted .oudep).",
      copied: "Copied to clipboard",
      savedToast: "Configuration saved",
      rescanToast: "Plugins & voicebanks rescanned",
      restartedToast: "IridesBridgeServer restarted",
      lastScanPrefix: "Last scan: ",
    },
  };

  let state = null;
  let lang = localStorage.getItem("irides_lang") || "zh";
  let theme = localStorage.getItem("irides_theme") || "dark";
  let pluginFilter = "ALL";
  let inputsInitialized = false;
  let toastTimer = null;
  let pollTimer = null;
  let shuttingDown = false;

  const $ = (id) => document.getElementById(id);

  function t(key) {
    return (I18N[lang] && I18N[lang][key]) || I18N.en[key] || key;
  }

  function showToast(msg) {
    const el = $("toast");
    el.textContent = msg;
    el.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove("show"), 2200);
  }

  async function copyText(text) {
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      const ta = document.createElement("textarea");
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      document.body.removeChild(ta);
    }
    showToast(`${t("copied")}: ${text}`);
  }

  function applyTheme(nextTheme) {
    theme = nextTheme === "light" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", theme);
    localStorage.setItem("irides_theme", theme);
    $("themeToggleBtn").textContent = theme === "dark" ? "☀" : "☾";
  }

  function applyLanguage(nextLang) {
    lang = nextLang === "en" ? "en" : "zh";
    localStorage.setItem("irides_lang", lang);
    document.documentElement.lang = lang === "zh" ? "zh-CN" : "en";
    $("langToggleBtn").textContent = lang === "zh" ? "EN" : "中";
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      const k = el.getAttribute("data-i18n");
      if (k) el.textContent = t(k);
    });
    document.querySelectorAll("[data-i18n-placeholder]").forEach((el) => {
      const k = el.getAttribute("data-i18n-placeholder");
      if (k) el.setAttribute("placeholder", t(k));
    });
    if (state) renderState(state);
  }

  async function apiGet(url) {
    const resp = await fetch(url, { cache: "no-store" });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    return resp.json();
  }

  async function apiPost(url, body = {}) {
    const resp = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
    return resp.json();
  }

  function escapeHtml(s) {
    return String(s ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function renderPlugins(plugins) {
    const q = ($("pluginSearchInput").value || "").trim().toLowerCase();
    const list = (plugins || []).filter((p) => {
      if (pluginFilter === "CLAP" && p.format !== "CLAP") return false;
      if (pluginFilter === "VST3" && p.format !== "VST3") return false;
      if (pluginFilter === "INST" && !p.isInstrument) return false;
      if (pluginFilter === "FX" && p.isInstrument) return false;
      if (q) {
        const hay = `${p.name} ${p.vendor} ${p.id} ${p.format}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    const container = $("pluginList");
    if (!list.length) {
      container.innerHTML = `<div class="empty-state">${escapeHtml(t("emptyPlugins"))}</div>`;
      return;
    }

    container.innerHTML = list
      .map((p) => {
        const fmtCls = p.format === "VST3" ? "amber" : "sky";
        const kindCls = p.isInstrument ? "blue" : "sage";
        const kindTxt = p.isInstrument ? t("instTag") : t("fxTag");
        return `
          <div class="item-card">
            <div class="item-main">
              <div class="item-title">
                <span>${escapeHtml(p.name)}</span>
                <span class="badge ${fmtCls}">${escapeHtml(p.format)}</span>
                <span class="badge ${kindCls}">${escapeHtml(kindTxt)}</span>
              </div>
              <div class="item-sub" title="${escapeHtml(p.path || p.id)}">
                ${escapeHtml(p.vendor || "Unknown")} · <code>${escapeHtml(p.id)}</code>
              </div>
            </div>
          </div>`;
      })
      .join("");
  }

  function renderVocals(st) {
    const vbEl = $("voicebankList");
    const vocEl = $("vocoderList");
    const banks = st.voicebanks || [];
    const vocs = st.vocoders || [];
    $("vbCountBadge").textContent = banks.length;
    $("vocCountBadge").textContent = vocs.length;

    if (!st.onnxAvailable || !st.numpyAvailable) {
      $("onnxNotice").classList.remove("hidden");
    } else {
      $("onnxNotice").classList.add("hidden");
    }

    if (!banks.length) {
      vbEl.innerHTML = `<div class="empty-state">${escapeHtml(t("emptyBanks"))}</div>`;
    } else {
      vbEl.innerHTML = banks
        .map((b) => {
          const langs = (b.languages || []).slice(0, 5).map((l) => `<span class="badge neutral">${escapeHtml(l)}</span>`).join("");
          const pitchBadge = b.hasPitch ? `<span class="badge blue">Pitch</span>` : "";
          const varBadge = b.hasVariance ? `<span class="badge sage">Variance</span>` : "";
          return `
            <div class="item-card">
              <div class="item-main">
                <div class="item-title">
                  <span>${escapeHtml(b.name)}</span>
                  ${pitchBadge}${varBadge}${langs}
                </div>
                <div class="item-sub" title="${escapeHtml(b.path)}">${escapeHtml(b.vocoderHint || b.path)}</div>
              </div>
            </div>`;
        })
        .join("");
    }

    if (!vocs.length) {
      vocEl.innerHTML = `<div class="empty-state">${escapeHtml(t("emptyVocoders"))}</div>`;
    } else {
      vocEl.innerHTML = vocs
        .map(
          (v) => `
          <div class="item-card">
            <div class="item-main">
              <div class="item-title">
                <span>${escapeHtml(v.name)}</span>
                <span class="badge sage">${escapeHtml(v.sampleRate)} Hz</span>
                <span class="badge neutral">${escapeHtml(v.fileSizeMb)} MB</span>
              </div>
              <div class="item-sub" title="${escapeHtml(v.path)}">hop ${escapeHtml(v.hopSize)} · ${escapeHtml(v.numMelBins)} bins · mel_base=${escapeHtml(v.melBase)}</div>
            </div>
          </div>`
        )
        .join("");
    }
  }

  function renderUsbDirect(st) {
    const bp = st.bridgePort || 24860;
    const usbCard = $("usbDirectCard");
    const pill = $("usbStatusPill");
    const statusText = $("usbStatusText");
    const metaEl = $("usbDeviceMeta");
    const addrEl = $("usbAndroidAddr");
    if (addrEl) addrEl.textContent = `127.0.0.1:${bp}`;

    const devices = Array.isArray(st.usbDevices) ? st.usbDevices : [];
    const connected = !!st.usbConnected && devices.length > 0;

    if (usbCard) usbCard.classList.toggle("connected", connected);
    if (pill) pill.classList.toggle("connected", connected);
    if (statusText) {
      statusText.textContent = connected
        ? `${t("usbStatusConnected")} · ${devices[0]}`
        : t("usbStatusIdle");
    }
    if (metaEl) {
      metaEl.textContent = connected
        ? `${t("usbConnectedDevicePrefix")} ${devices.join(", ")} · ${t("usbAndroidTipPrefix")} 127.0.0.1:${bp}`
        : t("usbCardDesc");
    }
  }

  function renderIps(st) {
    const list = st.ips || [];
    const bp = st.bridgePort || 24860;
    const cp = st.controlPort || bp + 1;
    $("adbCmdText").textContent = `adb reverse tcp:${bp} tcp:${bp} && adb reverse tcp:${cp} tcp:${cp}`;
    renderUsbDirect(st);

    $("ipList").innerHTML = list
      .map((item) => {
        const badgeCls = item.kind === "vlan" ? "amber" : item.kind === "usb" ? "sage" : "blue";
        const kindLabel = item.kind === "vlan" ? "Virtual LAN" : item.kind === "usb" ? "USB-C" : "LAN";
        return `
          <div class="ip-row">
            <div class="ip-meta">
              <div class="ip-addr">${escapeHtml(item.ip)}</div>
              <div class="ip-label">
                <span class="badge ${badgeCls}">${kindLabel}</span>
                <span>${escapeHtml(item.label || "")}</span>
              </div>
            </div>
            <button class="pill-btn subtle copy-ip-btn" data-ip="${escapeHtml(item.ip)}">${escapeHtml(t("copy"))}</button>
          </div>`;
      })
      .join("");

    document.querySelectorAll(".copy-ip-btn").forEach((btn) => {
      btn.addEventListener("click", () => copyText(btn.getAttribute("data-ip")));
    });
  }

  function renderLogs(logs) {
    const el = $("logConsole");
    const arr = logs || [];
    $("tabLogCount").textContent = arr.length;
    el.innerHTML = arr
      .map(
        (l) => `
        <div class="log-line">
          <span class="log-ts">${escapeHtml(l.ts)}</span>
          <span class="log-src">[${escapeHtml(l.source)}]</span>
          <span class="log-msg ${escapeHtml(l.level || "info")}">${escapeHtml(l.message)}</span>
        </div>`
      )
      .join("");
    el.scrollTop = el.scrollHeight;
  }

  function renderState(st) {
    state = st;
    $("versionPill").textContent = `v${st.version || "0.4.0"}`;
    $("hostPill").textContent = `${st.hostName || "PC"} · ${st.osName || ""}`;

    if (st.gpuName) {
      $("gpuPill").textContent = st.gpuName;
      $("gpuPill").classList.remove("hidden");
    } else {
      $("gpuPill").classList.add("hidden");
    }

    const chip = $("bridgeStatusChip");
    chip.classList.remove("online", "stopped");
    if (st.pluginBridgeRunning) {
      chip.classList.add("online");
      $("bridgeStatusLabel").textContent = `${t("statusRunning")} (PID ${st.pluginBridgePid || "-"})`;
    } else {
      chip.classList.add("stopped");
      $("bridgeStatusLabel").textContent = t("statusStopped");
    }

    $("togglePluginBridge").checked = !!st.pluginBridgeEnabled;
    $("toggleClap").checked = !!st.clapEnabled;
    $("toggleVst3").checked = !!st.vst3Enabled;
    $("toggleUdp").checked = !!st.udpDiscoveryEnabled;
    $("toggleVocalRender").checked = !!st.vocalRenderEnabled;

    const stats = st.stats || {};
    $("clapCountBadge").textContent = stats.clapCount ?? 0;
    $("vst3CountBadge").textContent = stats.vst3Count ?? 0;
    $("tabPluginCount").textContent = stats.totalPlugins ?? (st.plugins || []).length;
    $("tabVocalCount").textContent = `${stats.voicebankCount ?? 0} / ${stats.vocoderCount ?? 0}`;

    $("bridgePortBadge").textContent = `TCP :${st.bridgePort}`;
    $("udpPortBadge").textContent = `UDP :${(st.bridgePort || 24860) + 1}`;
    $("controlPortDisplay").value = String(st.controlPort || 24861);

    const provBadge = $("vocalProviderBadge");
    const provStr = st.vocalProvider || "--";
    provBadge.textContent = provStr.replace("ExecutionProvider", "");
    provBadge.className = "badge " + (provStr.includes("CUDA") ? "sage" : provStr.includes("Dml") ? "amber" : st.onnxAvailable ? "blue" : "rose");

    if (st.lastScanTime) {
      $("lastScanLabel").textContent = `${t("lastScanPrefix")}${st.lastScanTime}`;
    }

    if (!inputsInitialized) {
      $("bridgePortInput").value = String(st.bridgePort || 24860);
      $("devicePrefSelect").value = st.devicePreference || "auto";
      $("extraClapDirs").value = (st.clapDirs || []).join("\n");
      $("extraVst3Dirs").value = (st.vst3Dirs || []).join("\n");
      $("voicebanksDirInput").value = st.voicebanksDir || "";
      $("vocodersDirInput").value = st.vocodersDir || "";
      inputsInitialized = true;
    }

    renderIps(st);
    renderPlugins(st.plugins);
    renderVocals(st);
    renderLogs(st.logs);
  }

  async function savePatch(patch, toastMsg = null) {
    try {
      const updated = await apiPost("/api/config", patch);
      renderState(updated);
      if (toastMsg) showToast(toastMsg);
    } catch (err) {
      showToast(`Error: ${err.message}`);
    }
  }

  async function refreshStatus() {
    try {
      const st = await apiGet("/api/status");
      renderState(st);
    } catch {
      const chip = $("bridgeStatusChip");
      chip.classList.remove("online", "stopped");
      $("bridgeStatusLabel").textContent = t("statusOffline");
    }
  }

  function wireEvents() {
    $("langToggleBtn").addEventListener("click", () => {
      const next = lang === "zh" ? "en" : "zh";
      applyLanguage(next);
      savePatch({ language: next });
    });

    $("themeToggleBtn").addEventListener("click", () => {
      const next = theme === "dark" ? "light" : "dark";
      applyTheme(next);
      savePatch({ theme: next });
    });

    $("rescanBtn").addEventListener("click", async () => {
      $("rescanBtn").disabled = true;
      try {
        const st = await apiPost("/api/rescan");
        renderState(st);
        showToast(t("rescanToast"));
      } finally {
        $("rescanBtn").disabled = false;
      }
    });

    $("restartBridgeBtn").addEventListener("click", async () => {
      const st = await apiPost("/api/bridge/restart");
      renderState(st);
      showToast(t("restartedToast"));
    });

    $("togglePluginBridge").addEventListener("change", (e) => savePatch({ pluginBridgeEnabled: e.target.checked }, t("savedToast")));
    $("toggleClap").addEventListener("change", (e) => savePatch({ clapEnabled: e.target.checked }, t("savedToast")));
    $("toggleVst3").addEventListener("change", (e) => savePatch({ vst3Enabled: e.target.checked }, t("savedToast")));
    $("toggleUdp").addEventListener("change", (e) => savePatch({ udpDiscoveryEnabled: e.target.checked }, t("savedToast")));
    $("toggleVocalRender").addEventListener("change", (e) => savePatch({ vocalRenderEnabled: e.target.checked }, t("savedToast")));
    $("devicePrefSelect").addEventListener("change", (e) => savePatch({ devicePreference: e.target.value }, t("savedToast")));

    $("bridgePortInput").addEventListener("change", (e) => {
      const val = parseInt(e.target.value, 10);
      if (val >= 1024 && val <= 65534) {
        savePatch({ bridgePort: val }, t("savedToast"));
      }
    });

    $("copyAdbBtn").addEventListener("click", () => copyText($("adbCmdText").textContent));
    $("copyPipBtn").addEventListener("click", () => copyText($("pipInstallCmd").textContent));
    $("copyUsbAddrBtn").addEventListener("click", () => copyText($("usbAndroidAddr").textContent));

    $("usbConnectBtn").addEventListener("click", async () => {
      const btn = $("usbConnectBtn");
      btn.disabled = true;
      const origText = btn.textContent;
      btn.textContent = t("usbConnecting");
      try {
        const res = await apiPost("/api/usb/connect");
        showToast(res.message || (res.ok ? t("usbStatusConnected") : "USB-C connect failed"));
        await refreshStatus();
      } catch (err) {
        showToast(`USB-C Error: ${err.message}`);
      } finally {
        btn.disabled = false;
        btn.textContent = t("usbConnectBtn") || origText;
      }
    });

    $("quitServiceBtn").addEventListener("click", async () => {
      if (shuttingDown) return;
      shuttingDown = true;
      const btn = $("quitServiceBtn");
      btn.disabled = true;
      showToast(t("quitToast"));
      if (pollTimer) {
        clearInterval(pollTimer);
        pollTimer = null;
      }
      try {
        await apiPost("/api/shutdown");
      } catch {
        // Expected if socket closes immediately after server exits
      }
      const chip = $("bridgeStatusChip");
      chip.classList.remove("online", "stopped");
      $("bridgeStatusLabel").textContent = t("quitDone");
      showToast(t("quitDone"));
    });

    $("savePluginDirsBtn").addEventListener("click", () => {
      savePatch(
        {
          clapDirs: $("extraClapDirs").value,
          vst3Dirs: $("extraVst3Dirs").value,
        },
        t("rescanToast")
      );
    });

    $("saveVocalDirsBtn").addEventListener("click", () => {
      savePatch(
        {
          voicebanksDir: $("voicebanksDirInput").value.trim(),
          vocodersDir: $("vocodersDirInput").value.trim(),
        },
        t("rescanToast")
      );
    });

    $("clearLogsBtn").addEventListener("click", async () => {
      await apiPost("/api/logs/clear");
      refreshStatus();
    });

    document.querySelectorAll(".tab-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = btn.getAttribute("data-tab");
        document.querySelectorAll(".tab-btn").forEach((b) => b.classList.toggle("active", b === btn));
        document.querySelectorAll(".tab-pane").forEach((p) => p.classList.toggle("active", p.id === `pane-${target}`));
      });
    });

    document.querySelectorAll(".filter-pill").forEach((btn) => {
      btn.addEventListener("click", () => {
        pluginFilter = btn.getAttribute("data-pfilter") || "ALL";
        document.querySelectorAll(".filter-pill").forEach((b) => b.classList.toggle("active", b === btn));
        if (state) renderPlugins(state.plugins);
      });
    });

    $("pluginSearchInput").addEventListener("input", () => {
      if (state) renderPlugins(state.plugins);
    });
  }

  applyTheme(theme);
  applyLanguage(lang);
  wireEvents();
  refreshStatus();
  pollTimer = setInterval(() => {
    if (!shuttingDown) refreshStatus();
  }, 4000);
})();
