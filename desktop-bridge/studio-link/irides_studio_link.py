#!/usr/bin/env python3
"""
IridesStudioLink — Unified PC Companion Backend for IridesWave DAW

Provides:
  1. Lifecycle manager for native C++17 IridesBridgeServer (CLAP v1.2 + VST3 host)
     with independent toggles for Plugin Bridge, CLAP, VST3, and UDP Auto-Discovery.
  2. Multi-stage OpenUtau DiffSinger ONNX Cloud Vocal Renderer (CUDA / DirectML / CPU)
     streaming 16-bit mono PCM back to Android IridesWave over LAN, Virtual LAN
     (ZeroTier / Tailscale / WireGuard), or USB-C (`adb reverse`).
  3. ReveriePaint Morandi Liquid-Glass Web Control UI served from ./web/.

Zero mandatory third-party Python dependencies (pure stdlib HTTP/JSON/subprocess).
Optional packages for Cloud DiffSinger GPU/CPU vocal rendering:
  pip install onnxruntime-gpu numpy pyyaml   (NVIDIA CUDA)
  pip install onnxruntime-directml numpy     (DirectML GPU)
  pip install onnxruntime numpy              (CPU fallback)
"""

from __future__ import annotations

import argparse
import atexit
import collections
import dataclasses
import datetime
import ipaddress
import json
import math
import mimetypes
import os
import platform
import re
import signal
import socket
import struct
import subprocess
import sys
import threading
import time
import traceback
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import urlparse

try:
    import numpy as np  # type: ignore
    NUMPY_AVAILABLE = True
except Exception:
    np = None  # type: ignore
    NUMPY_AVAILABLE = False

try:
    import onnxruntime as ort  # type: ignore
    ONNX_AVAILABLE = True
except Exception:
    ort = None  # type: ignore
    ONNX_AVAILABLE = False

try:
    import yaml  # type: ignore
    YAML_AVAILABLE = True
except Exception:
    yaml = None  # type: ignore
    YAML_AVAILABLE = False


APP_VERSION = "0.4.0"
BASE_DIR = Path(__file__).resolve().parent
WEB_DIR = BASE_DIR / "web"
CONFIG_PATH = BASE_DIR / "studio_link_config.json"
BRIDGE_DIR = BASE_DIR.parent
HEAD_FRAMES = 8
TAIL_FRAMES = 8


# =============================================================================
# Logging Ring Buffer
# =============================================================================
class LogRing:
    def __init__(self, maxlen: int = 250) -> None:
        self._lock = threading.Lock()
        self._items: collections.deque = collections.deque(maxlen=maxlen)

    def add(self, source: str, message: str, level: str = "info") -> None:
        ts = datetime.datetime.now().strftime("%H:%M:%S")
        entry = {
            "ts": ts,
            "level": level,
            "source": source,
            "message": message.strip(),
        }
        with self._lock:
            self._items.append(entry)
        try:
            print(f"[{ts}] [{source}] {entry['message']}", flush=True)
        except Exception:
            pass

    def list(self) -> List[Dict[str, str]]:
        with self._lock:
            return list(self._items)

    def clear(self) -> None:
        with self._lock:
            self._items.clear()


LOGS = LogRing()


# =============================================================================
# Network Interface Enumeration (LAN Wi-Fi, Virtual LAN, USB-C adb reverse)
# =============================================================================
def _classify_ipv4(ip_str: str, iface_hint: str = "") -> Tuple[str, str]:
    hint_low = iface_hint.lower()
    if any(k in hint_low for k in ("zerotier", "tailscale", "wireguard", "wintun", "wg", "tun", "tap", "vpn", "radmin", "hamachi", "clash", "mihomo", "easytier")):
        return "vlan", f"Virtual LAN ({iface_hint})" if iface_hint else "Virtual LAN"
    try:
        addr = ipaddress.IPv4Address(ip_str)
    except Exception:
        return "lan", iface_hint or "Network"
    if addr.is_loopback:
        return "usb", "USB-C (adb reverse)"
    # CGNAT 100.64.0.0/10 (Tailscale / EasyTier / Virtual LANs)
    if addr in ipaddress.IPv4Network("100.64.0.0/10"):
        return "vlan", f"Virtual LAN / Tailscale ({iface_hint})" if iface_hint else "Virtual LAN (100.x)"
    # 10.0.0.0/8 (ZeroTier / WireGuard / Corp LAN)
    if addr in ipaddress.IPv4Network("10.0.0.0/8"):
        return "vlan", f"Virtual LAN / 10.x ({iface_hint})" if iface_hint else "Virtual LAN / 10.x"
    if addr in ipaddress.IPv4Network("192.168.0.0/16") or addr in ipaddress.IPv4Network("172.16.0.0/12"):
        return "lan", f"LAN ({iface_hint})" if iface_hint else "Wi-Fi / LAN"
    return "lan", iface_hint or "Network"


def enumerate_network_addresses() -> List[Dict[str, str]]:
    found: Dict[str, Dict[str, str]] = {}

    # 1. Windows `ipconfig` gives adapter names alongside IPv4s (identifies ZeroTier/Tailscale/Wi-Fi)
    if platform.system() == "Windows":
        try:
            creation = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            out = subprocess.check_output(
                ["ipconfig"],
                stderr=subprocess.DEVNULL,
                timeout=3,
                creationflags=creation,
            )
            text = out.decode("utf-8", errors="ignore")
            if "IPv4" not in text:
                text = out.decode("gbk", errors="ignore")
            cur_iface = ""
            for raw_line in text.splitlines():
                line = raw_line.rstrip()
                if line and not line[0].isspace() and line.endswith(":"):
                    cur_iface = line.rstrip(":").strip()
                    # Shorten verbose Windows adapter prefixes
                    for prefix in ("Wireless LAN adapter ", "Ethernet adapter ", "Unknown adapter ", "无线局域网适配器 ", "以太网适配器 ", "未知适配器 "):
                        if cur_iface.startswith(prefix):
                            cur_iface = cur_iface[len(prefix):].strip()
                elif "IPv4" in line or "IP Address" in line:
                    m = re.search(r"(\d{1,3}(?:\.\d{1,3}){3})", line)
                    if m:
                        ip = m.group(1)
                        try:
                            a = ipaddress.IPv4Address(ip)
                            if a.is_link_local or a.is_unspecified or a.is_loopback:
                                continue
                        except Exception:
                            continue
                        kind, label = _classify_ipv4(ip, cur_iface)
                        if ip not in found:
                            found[ip] = {"ip": ip, "kind": kind, "label": label, "interface": cur_iface}
        except Exception:
            pass

    # 2. Fallback / cross-platform socket enumeration
    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET):
            ip = info[4][0]
            try:
                a = ipaddress.IPv4Address(ip)
                if a.is_link_local or a.is_unspecified or a.is_loopback:
                    continue
            except Exception:
                continue
            if ip not in found:
                kind, label = _classify_ipv4(ip)
                found[ip] = {"ip": ip, "kind": kind, "label": label, "interface": ""}
    except Exception:
        pass

    # 3. Primary outbound route probe (no packet sent for UDP connect)
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
            if ip and not ip.startswith("127.") and ip not in found:
                kind, label = _classify_ipv4(ip, "Primary")
                found[ip] = {"ip": ip, "kind": kind, "label": label, "interface": "Primary"}
    except Exception:
        pass

    # Order: LAN first, then Virtual LAN, then USB-C Loopback
    ordered = sorted(found.values(), key=lambda x: (0 if x["kind"] == "lan" else 1, x["ip"]))
    ordered.append({
        "ip": "127.0.0.1",
        "kind": "usb",
        "label": "USB-C (adb reverse)",
        "interface": "Loopback",
    })
    return ordered


def detect_gpu_name() -> str:
    try:
        creation = getattr(subprocess, "CREATE_NO_WINDOW", 0) if platform.system() == "Windows" else 0
        out = subprocess.check_output(
            ["nvidia-smi", "--query-gpu=name", "--format=csv,noheader"],
            stderr=subprocess.DEVNULL,
            timeout=2,
            creationflags=creation,
        )
        name = out.decode("utf-8", errors="ignore").strip().splitlines()
        if name and name[0].strip():
            return name[0].strip()
    except Exception:
        pass
    return ""


# =============================================================================
# OpenUtau DiffSinger Config / Dict / G2P (Matches Android DiffSingerModels.kt)
# =============================================================================
def _strip_yaml_comment(line: str) -> str:
    in_single = False
    in_double = False
    for i, c in enumerate(line):
        if c == "'" and not in_double:
            in_single = not in_single
        elif c == '"' and not in_single:
            in_double = not in_double
        elif c == "#" and not in_single and not in_double:
            return line[:i]
    return line


@dataclasses.dataclass
class DiffSingerConfig:
    phonemes: str = "phonemes.txt"
    languages: str = ""
    acoustic: str = "acoustic.onnx"
    vocoder: str = ""
    speakers: List[str] = dataclasses.field(default_factory=list)
    hidden_size: int = 256
    use_key_shift_embed: bool = False
    use_speed_embed: bool = False
    use_energy_embed: bool = False
    use_breathiness_embed: bool = False
    use_voicing_embed: bool = False
    use_tension_embed: bool = False
    key_shift_min: float = -5.0
    key_shift_max: float = 5.0
    use_continuous_acceleration: bool = False
    use_lang_id: bool = False
    use_variable_depth: bool = False
    max_depth: float = 1.0
    dur: str = ""
    linguistic: str = ""
    pitch: str = ""
    variance: str = ""
    predict_dur: bool = False
    predict_pitch: bool = False
    predict_energy: bool = False
    predict_breathiness: bool = False
    predict_voicing: bool = False
    predict_tension: bool = False
    sample_rate: int = 44100
    hop_size: int = 512
    win_size: int = 2048
    fft_size: int = 2048
    num_mel_bins: int = 128
    mel_base: str = "10"

    @property
    def frame_ms(self) -> float:
        return 1000.0 * self.hop_size / max(8000, self.sample_rate)

    @property
    def effective_max_depth(self) -> float:
        if self.use_continuous_acceleration:
            return max(0.05, min(1.0, self.max_depth))
        return max(0.05, min(1.0, self.max_depth / 1000.0 if self.max_depth > 1.5 else self.max_depth))


@dataclasses.dataclass
class DiffSingerVocoderConfig:
    name: str = "nsf_hifigan"
    model: str = "model.onnx"
    sample_rate: int = 44100
    hop_size: int = 512
    num_mel_bins: int = 128
    mel_base: str = "10"
    pitch_controllable: bool = False


def parse_ds_config(yaml_text: str) -> DiffSingerConfig:
    if YAML_AVAILABLE and yaml is not None:
        try:
            raw = yaml.safe_load(yaml_text) or {}
            if isinstance(raw, dict):
                low = {str(k).lower(): v for k, v in raw.items()}

                def b(*keys: str, default: bool = False) -> bool:
                    for k in keys:
                        if k in low and low[k] is not None:
                            return bool(low[k]) if isinstance(low[k], bool) else str(low[k]).lower() in ("true", "1", "yes")
                    return default

                def i(key: str, default: int) -> int:
                    try:
                        return int(low.get(key, default))
                    except Exception:
                        return default

                def f(key: str, default: float) -> float:
                    try:
                        return float(low.get(key, default))
                    except Exception:
                        return default

                def s(key: str, default: str = "") -> str:
                    v = low.get(key)
                    return str(v).strip() if v is not None else default

                ks_min, ks_max = -5.0, 5.0
                rps = low.get("random_pitch_shifting") or low.get("augmentation_args")
                if isinstance(rps, dict):
                    rng = rps.get("range")
                    if isinstance(rng, list) and len(rng) >= 2:
                        try:
                            ks_min, ks_max = float(rng[0]), float(rng[1])
                        except Exception:
                            pass
                spks = low.get("speakers")
                speakers = [str(x).strip() for x in spks] if isinstance(spks, list) else []
                use_cont = b("use_continuous_acceleration", "usecontinuousacceleration")
                return DiffSingerConfig(
                    phonemes=s("phonemes", "phonemes.txt"),
                    languages=s("languages", ""),
                    acoustic=s("acoustic", "acoustic.onnx"),
                    vocoder=s("vocoder", ""),
                    speakers=speakers,
                    hidden_size=i("hidden_size", i("hiddensize", 256)),
                    use_key_shift_embed=b("use_key_shift_embed", "usekeyshiftembed"),
                    use_speed_embed=b("use_speed_embed", "usespeedembed"),
                    use_energy_embed=b("use_energy_embed", "useenergyembed"),
                    use_breathiness_embed=b("use_breathiness_embed", "usebreathinessembed"),
                    use_voicing_embed=b("use_voicing_embed", "usevoicingembed"),
                    use_tension_embed=b("use_tension_embed", "usetensionembed"),
                    key_shift_min=ks_min,
                    key_shift_max=ks_max,
                    use_continuous_acceleration=use_cont,
                    use_lang_id=b("use_lang_id"),
                    use_variable_depth=b("use_variable_depth", "use_shallow_diffusion"),
                    max_depth=f("max_depth", 1.0 if use_cont else 1000.0),
                    dur=s("dur", ""),
                    linguistic=s("linguistic", ""),
                    pitch=s("pitch", ""),
                    variance=s("variance", ""),
                    predict_dur=b("predict_dur"),
                    predict_pitch=b("predict_pitch"),
                    predict_energy=b("predict_energy"),
                    predict_breathiness=b("predict_breathiness"),
                    predict_voicing=b("predict_voicing"),
                    predict_tension=b("predict_tension"),
                    sample_rate=i("sample_rate", 44100),
                    hop_size=i("hop_size", 512),
                    win_size=i("win_size", 2048),
                    fft_size=i("fft_size", 2048),
                    num_mel_bins=i("num_mel_bins", 128),
                    mel_base=s("mel_base", "10") or "10",
                )
        except Exception:
            pass

    # Dependency-free YAML fallback
    kv: Dict[str, str] = {}
    speakers: List[str] = []
    in_speakers = False
    ks_min, ks_max = -5.0, 5.0
    for raw in yaml_text.splitlines():
        cleaned = _strip_yaml_comment(raw).strip()
        if not cleaned:
            continue
        if in_speakers:
            if cleaned.startswith("-"):
                item = cleaned[1:].strip().strip("\"'")
                if item:
                    speakers.append(item)
                continue
            elif not raw[0].isspace():
                in_speakers = False
        if cleaned.startswith("range:"):
            m = re.search(r"\[\s*(-?[0-9.]+)\s*,\s*(-?[0-9.]+)\s*\]", cleaned)
            if m:
                ks_min, ks_max = float(m.group(1)), float(m.group(2))
            continue
        if ":" not in cleaned:
            continue
        k, v = cleaned.split(":", 1)
        k = k.strip().lower()
        v = v.strip().strip("\"'")
        if k == "speakers":
            if v.startswith("[") and v.endswith("]"):
                speakers = [x.strip().strip("\"'") for x in v[1:-1].split(",") if x.strip()]
            else:
                in_speakers = True
            continue
        if v:
            kv[k] = v

    def b(*keys: str, default: bool = False) -> bool:
        for k in keys:
            if k in kv:
                return kv[k].lower() in ("true", "1", "yes")
        return default

    def i(key: str, default: int) -> int:
        try:
            return int(kv[key])
        except Exception:
            return default

    def f(key: str, default: float) -> float:
        try:
            return float(kv[key])
        except Exception:
            return default

    use_cont = b("use_continuous_acceleration", "usecontinuousacceleration")
    return DiffSingerConfig(
        phonemes=kv.get("phonemes", "phonemes.txt"),
        languages=kv.get("languages", ""),
        acoustic=kv.get("acoustic", "acoustic.onnx"),
        vocoder=kv.get("vocoder", ""),
        speakers=speakers,
        hidden_size=i("hidden_size", i("hiddensize", 256)),
        use_key_shift_embed=b("use_key_shift_embed", "usekeyshiftembed"),
        use_speed_embed=b("use_speed_embed", "usespeedembed"),
        use_energy_embed=b("use_energy_embed", "useenergyembed"),
        use_breathiness_embed=b("use_breathiness_embed", "usebreathinessembed"),
        use_voicing_embed=b("use_voicing_embed", "usevoicingembed"),
        use_tension_embed=b("use_tension_embed", "usetensionembed"),
        key_shift_min=ks_min,
        key_shift_max=ks_max,
        use_continuous_acceleration=use_cont,
        use_lang_id=b("use_lang_id"),
        use_variable_depth=b("use_variable_depth", "use_shallow_diffusion"),
        max_depth=f("max_depth", 1.0 if use_cont else 1000.0),
        dur=kv.get("dur", ""),
        linguistic=kv.get("linguistic", ""),
        pitch=kv.get("pitch", ""),
        variance=kv.get("variance", ""),
        predict_dur=b("predict_dur"),
        predict_pitch=b("predict_pitch"),
        predict_energy=b("predict_energy"),
        predict_breathiness=b("predict_breathiness"),
        predict_voicing=b("predict_voicing"),
        predict_tension=b("predict_tension"),
        sample_rate=i("sample_rate", 44100),
        hop_size=i("hop_size", 512),
        win_size=i("win_size", 2048),
        fft_size=i("fft_size", 2048),
        num_mel_bins=i("num_mel_bins", 128),
        mel_base=kv.get("mel_base", "10") or "10",
    )


def parse_vocoder_config(yaml_text: str) -> DiffSingerVocoderConfig:
    kv: Dict[str, str] = {}
    for raw in yaml_text.splitlines():
        cleaned = _strip_yaml_comment(raw).strip()
        if ":" not in cleaned:
            continue
        k, v = cleaned.split(":", 1)
        k = k.strip().lower()
        v = v.strip().strip("\"'")
        if v:
            kv[k] = v

    def i(key: str, default: int) -> int:
        try:
            return int(kv[key])
        except Exception:
            return default

    return DiffSingerVocoderConfig(
        name=kv.get("name", "nsf_hifigan"),
        model=kv.get("model", "model.onnx"),
        sample_rate=i("sample_rate", 44100),
        hop_size=i("hop_size", 512),
        num_mel_bins=i("num_mel_bins", 128),
        mel_base=kv.get("mel_base", "10") or "10",
        pitch_controllable=kv.get("pitch_controllable", "").lower() in ("true", "1", "yes"),
    )


def parse_phonemes_txt(text: str) -> Dict[str, int]:
    s = text.strip()
    if s.startswith("{"):
        try:
            obj = json.loads(s)
            if isinstance(obj, dict):
                return {str(k): int(v) for k, v in obj.items()}
        except Exception:
            pass
    out: Dict[str, int] = {}
    for idx, line in enumerate(text.splitlines()):
        raw = line.strip().lstrip("\ufeff")
        if not raw:
            continue
        parts = raw.split()
        if len(parts) >= 2 and parts[1].isdigit():
            out[parts[0]] = int(parts[1])
        else:
            out[raw] = idx
    return out


def parse_languages_json(text: str) -> Dict[str, int]:
    try:
        obj = json.loads(text)
        if isinstance(obj, dict):
            return {str(k): int(v) for k, v in obj.items()}
    except Exception:
        pass
    return {}


def parse_ds_dict(text: str) -> Tuple[set, Dict[str, List[str]]]:
    vowels = {"SP", "AP"}
    entries: Dict[str, List[str]] = {}
    if YAML_AVAILABLE and yaml is not None:
        try:
            doc = yaml.safe_load(text)
            if isinstance(doc, dict):
                for sym in doc.get("symbols") or []:
                    if isinstance(sym, dict):
                        t = str(sym.get("type", "")).lower()
                        name = str(sym.get("symbol", "")).strip()
                        if t in ("vowel", "semivowel") and name:
                            vowels.add(name)
                for ent in doc.get("entries") or []:
                    if isinstance(ent, dict):
                        g = str(ent.get("grapheme", "")).strip().lower()
                        phs = ent.get("phonemes")
                        if g and isinstance(phs, list):
                            entries[g] = [str(p).strip() for p in phs if str(p).strip()]
                if entries:
                    return vowels, entries
        except Exception:
            pass

    section = ""
    cur_sym = ""
    cur_g = ""
    cur_p: List[str] = []

    def flush() -> None:
        nonlocal cur_g, cur_p
        if cur_g and cur_p:
            entries[cur_g.lower()] = list(cur_p)
        cur_g = ""
        cur_p = []

    for raw in text.splitlines():
        t = _strip_yaml_comment(raw).strip()
        if not t:
            continue
        if not raw[0].isspace():
            if t.startswith("symbols:"):
                flush()
                section = "symbols"
                continue
            if t.startswith("entries:"):
                flush()
                section = "entries"
                continue
        if section == "symbols":
            line = t.lstrip("-").strip()
            if line.startswith("symbol:"):
                cur_sym = line[7:].strip().strip("\"'")
            elif line.startswith("type:"):
                tp = line[5:].strip().strip("\"'").lower()
                if tp in ("vowel", "semivowel") and cur_sym:
                    vowels.add(cur_sym)
        elif section == "entries":
            if t.startswith("-"):
                rest = t[1:].strip()
                if rest.startswith("grapheme:"):
                    flush()
                    cur_g = rest[9:].strip().strip("\"'")
                elif cur_g and ":" not in rest:
                    ph = rest.strip("\"'")
                    if ph:
                        cur_p.append(ph)
            elif t.startswith("grapheme:"):
                flush()
                cur_g = t[9:].strip().strip("\"'")
            elif t.startswith("phonemes:"):
                rest = t[9:].strip()
                if rest.startswith("[") and rest.endswith("]"):
                    cur_p.extend([x.strip().strip("\"'") for x in rest[1:-1].split(",") if x.strip()])
                    flush()
        elif "\t" in t:
            k, v = t.split("\t", 1)
            phs = v.strip().split()
            if k.strip() and phs:
                entries[k.strip().lower()] = phs
    flush()
    return vowels, entries


DEFAULT_VOWELS = {
    "SP", "AP", "a", "e", "i", "o", "u", "v", "E", "En", "i0", "ir", "er",
    "ai", "ao", "an", "ang", "ei", "en", "eng", "ou", "ong",
    "ia", "ie", "iao", "iou", "iu", "ian", "in", "iang", "ing", "iong",
    "ua", "uo", "uai", "uei", "ui", "uan", "uen", "un", "uang", "ueng",
    "ve", "van", "vn", "ue", "N", "aa", "ae", "ah", "aw", "ay", "eh", "ey", "ih", "iy", "ow", "oy", "uh", "uw",
}

MANDARIN_INITIALS = [
    "zh", "ch", "sh", "b", "p", "m", "f", "d", "t", "n", "l",
    "g", "k", "h", "j", "q", "x", "z", "c", "s", "r", "y", "w",
]

PHONEME_ALIASES = {
    "ir": ["i0", "ih", "i"],
    "i0": ["ir", "ih", "i"],
    "v": ["yu", "y", "u"],
    "ve": ["ue", "ie", "e"],
    "van": ["uan", "an"],
    "vn": ["un", "in"],
    "iou": ["iu", "ou"],
    "uei": ["ui", "ei"],
    "uen": ["un", "en"],
    "E": ["ie", "eh", "e"],
    "N": ["n", "ng", "en"],
}


def _resolve_token(ph: str, phoneme_tokens: Dict[str, int], lang_prefix: str) -> Optional[str]:
    if ph in phoneme_tokens:
        return ph
    if lang_prefix and f"{lang_prefix}/{ph}" in phoneme_tokens:
        return f"{lang_prefix}/{ph}"
    for a in PHONEME_ALIASES.get(ph, []):
        if a in phoneme_tokens:
            return a
        if lang_prefix and f"{lang_prefix}/{a}" in phoneme_tokens:
            return f"{lang_prefix}/{a}"
    low = ph.lower()
    pref_low = f"{lang_prefix}/{low}" if lang_prefix else ""
    for k in phoneme_tokens:
        kl = k.lower()
        if kl == low or (pref_low and kl == pref_low):
            return k
    return None


def _detect_lang_prefix(raw: str, phoneme_tokens: Dict[str, int]) -> str:
    if not any("/" in k for k in phoneme_tokens):
        return ""
    if raw:
        cp = ord(raw[0])
        if 0x3040 <= cp <= 0x30FF:
            return "ja"
        if 0x4E00 <= cp <= 0x9FFF:
            return "zh"
    for p in ("zh", "ja", "en"):
        if any(k.startswith(f"{p}/") for k in phoneme_tokens):
            return p
    return ""


def lyric_to_phonemes(
    lyric: str,
    phoneme_tokens: Dict[str, int],
    default_entries: Dict[str, List[str]],
    by_lang: Dict[str, Dict[str, List[str]]],
) -> List[str]:
    raw = (lyric or "").strip()
    if not raw or raw in ("-", "+"):
        return []
    if raw.upper() in ("SP", "AP"):
        tok = _resolve_token(raw.upper(), phoneme_tokens, "")
        return [tok] if tok else []

    lower = raw.lower()
    lang = _detect_lang_prefix(raw, phoneme_tokens)
    lang_dict = by_lang.get(lang) if lang else None
    match = (lang_dict or {}).get(lower) or default_entries.get(lower)
    if match:
        res = [t for p in match if (t := _resolve_token(p, phoneme_tokens, lang))]
        if res:
            return res

    direct = _resolve_token(lower, phoneme_tokens, lang)
    if direct:
        return [direct]

    # Mandarin OpenCpop split
    special = {
        "zhi": ["zh", "ir"], "chi": ["ch", "ir"], "shi": ["sh", "ir"], "ri": ["r", "ir"],
        "zi": ["z", "i0"], "ci": ["c", "i0"], "si": ["s", "i0"],
    }
    if lower in special:
        parts = special[lower]
    else:
        init = next((c for c in MANDARIN_INITIALS if lower.startswith(c) and len(lower) > len(c)), None)
        if init:
            fin = lower[len(init):]
            if init in ("j", "q", "x"):
                fin = {"u": "v", "ue": "ve", "uan": "van", "un": "vn"}.get(fin, fin)
            fin = {"iu": "iou", "ui": "uei", "un": "uen"}.get(fin, fin)
            parts = [init, fin]
        else:
            parts = [lower]

    res = [t for p in parts if (t := _resolve_token(p, phoneme_tokens, lang))]
    if res:
        return res

    for v in ("a", "e", "i", "o", "u"):
        tok = _resolve_token(v, phoneme_tokens, lang)
        if tok:
            return [tok]
    for k in phoneme_tokens:
        if k not in ("SP", "AP"):
            return [k]
    return ["SP"]


def durations_ms_to_frames(durations_ms: List[float], frame_ms: float) -> List[int]:
    out: List[int] = []
    acc_ms = 0.0
    prev_frame = 0
    for d in durations_ms:
        acc_ms += max(0.0, d)
        frame = int(round(acc_ms / frame_ms + 0.5))
        dur = max(1, frame - prev_frame)
        out.append(dur)
        prev_frame += dur
    return out


def apply_variance_delta(kind: str, predicted: float, user_norm01: float) -> float:
    user_curve = (max(0.0, min(1.0, user_norm01)) - 0.5) * 200.0
    if kind in ("energy", "breathiness", "voicing"):
        return max(-96.0, min(0.0, predicted + user_curve * 12.0 / 100.0))
    if kind == "tension":
        return max(-10.0, min(10.0, predicted + user_curve / 20.0))
    return predicted


def sample_curve(pts: List[Tuple[float, float]], beat: float) -> Optional[float]:
    if not pts:
        return None
    if beat <= pts[0][0]:
        return pts[0][1]
    if beat >= pts[-1][0]:
        return pts[-1][1]
    for idx in range(1, len(pts)):
        b0, v0 = pts[idx - 1]
        b1, v1 = pts[idx]
        if b0 <= beat <= b1:
            span = b1 - b0
            if span <= 1e-6:
                return v1
            t = (beat - b0) / span
            return v0 + (v1 - v0) * t
    return pts[-1][1]


# =============================================================================
# DiffSinger PC ONNX Engine (CUDA -> DirectML -> CPU)
# =============================================================================
class DiffSingerPcEngine:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self._acoustic_cache: Optional[Tuple[str, float, str, Any]] = None
        self._vocoder_cache: Optional[Tuple[str, float, str, Any]] = None
        self._active_provider: str = self._resolve_providers("auto")[0]
        self.render_count: int = 0

    def available_providers(self) -> List[str]:
        if not ONNX_AVAILABLE or ort is None:
            return []
        try:
            return list(ort.get_available_providers())
        except Exception:
            return []

    def _resolve_providers(self, pref: str, is_vocoder: bool = True) -> List[str]:
        if not ONNX_AVAILABLE or ort is None:
            return ["Unavailable"]
        avail = self.available_providers()
        pref_low = (pref or "auto").lower()
        if pref_low == "cpu":
            wanted = ["CPUExecutionProvider"]
        elif pref_low == "cuda":
            wanted = ["CUDAExecutionProvider", "CPUExecutionProvider"]
        elif pref_low == "dml":
            wanted = ["DmlExecutionProvider", "CPUExecutionProvider"]
        else:
            if "CUDAExecutionProvider" in avail:
                wanted = ["CUDAExecutionProvider", "CPUExecutionProvider"]
            elif is_vocoder:
                wanted = ["DmlExecutionProvider", "CPUExecutionProvider"]
            else:
                # DirectML raises E_INVALIDARG (80070057) on dynamic-shape Conv1D inside DiffSinger diffusion Loop ops;
                # run acoustic/pitch/variance/linguistic on fast multi-core PC CPU and vocoder on DirectML GPU.
                wanted = ["CPUExecutionProvider"]
        chosen = [p for p in wanted if p in avail]
        return chosen or (avail if avail else ["CPUExecutionProvider"])

    def active_provider_label(self, pref: str) -> str:
        if not ONNX_AVAILABLE or not NUMPY_AVAILABLE:
            missing = []
            if not ONNX_AVAILABLE:
                missing.append("onnxruntime")
            if not NUMPY_AVAILABLE:
                missing.append("numpy")
            return f"Unavailable (missing {', '.join(missing)})"
        provs = self._resolve_providers(pref)
        return provs[0] if provs else "CPUExecutionProvider"

    def _create_session(self, onnx_path: Path, pref: str, is_vocoder: bool = False) -> Tuple[Any, str]:
        assert ort is not None
        opts = ort.SessionOptions()
        opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
        providers = self._resolve_providers(pref, is_vocoder=is_vocoder)
        sess = ort.InferenceSession(str(onnx_path), sess_options=opts, providers=providers)
        active = sess.get_providers()[0] if sess.get_providers() else providers[0]
        self._active_provider = active
        return sess, active

    def _get_cached_session(self, onnx_path: Path, is_vocoder: bool, pref: str) -> Tuple[Any, str]:
        p_str = str(onnx_path)
        mtime = onnx_path.stat().st_mtime
        cache = self._vocoder_cache if is_vocoder else self._acoustic_cache
        if cache and cache[0] == p_str and cache[1] == mtime and cache[2] == pref:
            return cache[3], self._active_provider
        sess, active = self._create_session(onnx_path, pref, is_vocoder=is_vocoder)
        if is_vocoder:
            self._vocoder_cache = (p_str, mtime, pref, sess)
        else:
            self._acoustic_cache = (p_str, mtime, pref, sess)
        return sess, active

    def _run_with_cpu_fallback(
        self,
        onnx_path: Path,
        is_vocoder: bool,
        pref: str,
        feeds: Dict[str, Any],
    ) -> Tuple[List[Any], str]:
        sess, active_prov = self._get_cached_session(onnx_path, is_vocoder=is_vocoder, pref=pref)
        try:
            return sess.run(None, feeds), active_prov
        except Exception:
            if active_prov == "CPUExecutionProvider":
                raise
            # DirectML / GPU fallback for DiffSinger diffusion Loop/Conv1D ops unsupported on DML
            cpu_sess, cpu_prov = self._get_cached_session(onnx_path, is_vocoder=is_vocoder, pref="cpu")
            return cpu_sess.run(None, feeds), cpu_prov

    def scan_vocoders(self, vocoders_dir: str, voicebanks_dir: str) -> List[Dict[str, Any]]:
        roots: List[Path] = []
        if vocoders_dir:
            roots.append(Path(vocoders_dir))
        if voicebanks_dir:
            shared = Path(voicebanks_dir) / "_shared_vocoders"
            if shared not in roots:
                roots.append(shared)

        seen_paths: set = set()
        results: List[Dict[str, Any]] = []
        for root in roots:
            if not root.is_dir():
                continue
            for entry in sorted(root.iterdir(), key=lambda p: p.name.lower()):
                if entry.is_dir():
                    yaml_file = self._find_file(entry, "vocoder.yaml", max_depth=3)
                    if yaml_file:
                        vdir = yaml_file.parent
                        cfg = parse_vocoder_config(yaml_file.read_text("utf-8", errors="ignore"))
                        onnx = vdir / cfg.model
                        if not onnx.is_file():
                            onnx = next((f for f in vdir.glob("*.onnx") if f.is_file()), None)  # type: ignore
                        if onnx and onnx.is_file() and str(onnx.resolve()) not in seen_paths:
                            seen_paths.add(str(onnx.resolve()))
                            results.append({
                                "id": entry.name,
                                "name": cfg.name or entry.name,
                                "path": str(onnx),
                                "dirPath": str(vdir),
                                "sampleRate": cfg.sample_rate,
                                "hopSize": cfg.hop_size,
                                "numMelBins": cfg.num_mel_bins,
                                "melBase": cfg.mel_base,
                                "fileSizeMb": round(onnx.stat().st_size / (1024 * 1024), 1),
                            })
                    else:
                        onnx = self._find_ext(entry, ".onnx", max_depth=3)
                        if onnx and str(onnx.resolve()) not in seen_paths:
                            seen_paths.add(str(onnx.resolve()))
                            results.append({
                                "id": entry.name,
                                "name": entry.name,
                                "path": str(onnx),
                                "dirPath": str(onnx.parent),
                                "sampleRate": 44100,
                                "hopSize": 512,
                                "numMelBins": 128,
                                "melBase": "10",
                                "fileSizeMb": round(onnx.stat().st_size / (1024 * 1024), 1),
                            })
                elif entry.is_file() and entry.suffix.lower() == ".onnx":
                    if str(entry.resolve()) not in seen_paths:
                        seen_paths.add(str(entry.resolve()))
                        results.append({
                            "id": entry.stem,
                            "name": entry.stem,
                            "path": str(entry),
                            "dirPath": str(entry.parent),
                            "sampleRate": 44100,
                            "hopSize": 512,
                            "numMelBins": 128,
                            "melBase": "10",
                            "fileSizeMb": round(entry.stat().st_size / (1024 * 1024), 1),
                        })
        return results

    def scan_voicebanks(self, voicebanks_dir: str) -> List[Dict[str, Any]]:
        if not voicebanks_dir:
            return []
        root = Path(voicebanks_dir)
        if not root.is_dir():
            return []
        banks: List[Dict[str, Any]] = []
        for entry in sorted(root.iterdir(), key=lambda p: p.name.lower()):
            if not entry.is_dir() or entry.name.startswith("_") or entry.name.startswith("."):
                continue
            ac_cfg_file = self._find_acoustic_dsconfig(entry)
            ac_dir = ac_cfg_file.parent if ac_cfg_file else entry
            cfg = parse_ds_config(ac_cfg_file.read_text("utf-8", errors="ignore")) if ac_cfg_file else DiffSingerConfig()
            ac_onnx = self._find_acoustic_onnx(entry, ac_dir, cfg)
            if not ac_onnx:
                continue
            langs: List[str] = []
            if cfg.languages:
                lf = ac_dir / cfg.languages
                if not lf.is_file():
                    lf = self._find_file(entry, "languages.json", max_depth=3)  # type: ignore
                if lf and lf.is_file():
                    langs = list(parse_languages_json(lf.read_text("utf-8", errors="ignore")).keys())
            has_pitch = bool(cfg.pitch) or self._find_module_dsconfig(entry, "dspitch") is not None
            has_var = bool(cfg.variance) or self._find_module_dsconfig(entry, "dsvariance") is not None
            banks.append({
                "name": entry.name,
                "path": str(entry),
                "acousticFile": str(ac_onnx),
                "vocoderHint": cfg.vocoder,
                "sampleRate": cfg.sample_rate,
                "languages": langs,
                "hasPitch": has_pitch,
                "hasVariance": has_var,
            })
        return banks

    def _find_file(self, root: Path, exact_name: str, max_depth: int = 3) -> Optional[Path]:
        target = exact_name.lower()
        root_depth = len(root.parts)
        for cur, dirs, files in os.walk(root):
            cur_p = Path(cur)
            if len(cur_p.parts) - root_depth > max_depth:
                dirs[:] = []
                continue
            for fn in files:
                if fn.lower() == target:
                    return cur_p / fn
        return None

    def _find_ext(self, root: Path, suffix: str, max_depth: int = 3) -> Optional[Path]:
        root_depth = len(root.parts)
        for cur, dirs, files in os.walk(root):
            cur_p = Path(cur)
            if len(cur_p.parts) - root_depth > max_depth:
                dirs[:] = []
                continue
            for fn in files:
                if fn.lower().endswith(suffix):
                    return cur_p / fn
        return None

    def _find_acoustic_dsconfig(self, root: Path) -> Optional[Path]:
        direct = root / "dsconfig.yaml"
        if direct.is_file() and "acoustic" in direct.read_text("utf-8", errors="ignore").lower():
            return direct
        root_depth = len(root.parts)
        fallback = None
        for cur, dirs, files in os.walk(root):
            cur_p = Path(cur)
            if len(cur_p.parts) - root_depth > 4:
                dirs[:] = []
                continue
            for fn in files:
                if fn.lower() == "dsconfig.yaml":
                    fp = cur_p / fn
                    if fallback is None:
                        fallback = fp
                    if "acoustic" in fp.read_text("utf-8", errors="ignore").lower():
                        return fp
        return fallback

    def _find_module_dsconfig(self, root: Path, hint: str) -> Optional[Path]:
        hint_l = hint.lower()
        root_depth = len(root.parts)
        for cur, dirs, files in os.walk(root):
            cur_p = Path(cur)
            if len(cur_p.parts) - root_depth > 3:
                dirs[:] = []
                continue
            if hint_l in cur_p.name.lower():
                for fn in files:
                    if fn.lower() == "dsconfig.yaml":
                        return cur_p / fn
        return None

    def _find_acoustic_onnx(self, root: Path, ac_dir: Path, cfg: DiffSingerConfig) -> Optional[Path]:
        cand = ac_dir / cfg.acoustic
        if cand.is_file():
            return cand
        f = self._find_file(root, "acoustic.onnx", max_depth=4)
        if f:
            return f
        root_depth = len(root.parts)
        for cur, dirs, files in os.walk(root):
            cur_p = Path(cur)
            if len(cur_p.parts) - root_depth > 4:
                dirs[:] = []
                continue
            for fn in files:
                low = fn.lower()
                if low.endswith(".onnx") and not any(x in low for x in ("vocoder", "hifigan", "nsf", "dur", "pitch", "variance", "linguistic")):
                    return cur_p / fn
        return None

    def _load_dicts(self, root: Path, ac_dir: Path) -> Tuple[set, Dict[str, List[str]], Dict[str, Dict[str, List[str]]]]:
        all_vowels = set(DEFAULT_VOWELS)
        default_entries: Dict[str, List[str]] = {}
        by_lang: Dict[str, Dict[str, List[str]]] = {}
        seen: set = set()
        dict_files: List[Path] = []
        for search_dir, depth in ((ac_dir, 1), (root, 3)):
            root_depth = len(search_dir.parts)
            for cur, dirs, files in os.walk(search_dir):
                cur_p = Path(cur)
                if len(cur_p.parts) - root_depth > depth:
                    dirs[:] = []
                    continue
                for fn in files:
                    low = fn.lower()
                    if low.startswith("dsdict") and low.endswith(".yaml"):
                        fp = cur_p / fn
                        rp = str(fp.resolve())
                        if rp not in seen:
                            seen.add(rp)
                            dict_files.append(fp)
        for fp in dict_files:
            v, e = parse_ds_dict(fp.read_text("utf-8", errors="ignore"))
            all_vowels.update(v)
            stem = fp.stem.lower()
            if stem == "dsdict":
                default_entries.update(e)
            elif stem.startswith("dsdict-"):
                lang_key = stem[len("dsdict-"):].split("-")[0]
                by_lang.setdefault(lang_key, {}).update(e)
        return all_vowels, default_entries, by_lang

    def _resolve_vocoder(self, bank_root: Path, cfg: DiffSingerConfig, vocoders: List[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
        # 1. Embedded vocoder inside voicebank
        local_yaml = self._find_file(bank_root, "vocoder.yaml", max_depth=4)
        if local_yaml:
            vdir = local_yaml.parent
            vcfg = parse_vocoder_config(local_yaml.read_text("utf-8", errors="ignore"))
            onnx = vdir / vcfg.model
            if not onnx.is_file():
                onnx = next((f for f in vdir.glob("*.onnx") if f.is_file()), None)  # type: ignore
            if onnx and onnx.is_file():
                return {
                    "name": vcfg.name,
                    "path": str(onnx),
                    "sampleRate": vcfg.sample_rate,
                    "hopSize": vcfg.hop_size,
                    "numMelBins": vcfg.num_mel_bins,
                    "melBase": vcfg.mel_base,
                }
        if not vocoders:
            return None
        wanted = cfg.vocoder.strip().lower()
        if wanted:
            for v in vocoders:
                if v["name"].lower() == wanted or v["id"].lower() == wanted:
                    return v
            for v in vocoders:
                if wanted in v["name"].lower() or v["name"].lower() in wanted:
                    return v
        for v in vocoders:
            if v["sampleRate"] == cfg.sample_rate and v["hopSize"] == cfg.hop_size and v["numMelBins"] == cfg.num_mel_bins:
                return v
        return vocoders[0]

    def _load_speaker_embed(self, root: Path, mod_dir: Path, cfg: DiffSingerConfig, total_frames: int) -> Any:
        h = max(16, min(1024, cfg.hidden_size))
        single = np.zeros((h,), dtype=np.float32)
        if cfg.speakers:
            spk = cfg.speakers[0]
            cands = [
                mod_dir / f"{spk}.emb", mod_dir / spk,
                root / f"{spk}.emb", root / spk,
                mod_dir.parent / f"{spk}.emb", mod_dir.parent / spk,
            ]
            for c in cands:
                if c.is_file():
                    raw = c.read_bytes()
                    cnt = min(h, len(raw) // 4)
                    if cnt > 0:
                        single[:cnt] = np.frombuffer(raw[: cnt * 4], dtype="<f4")
                    break
        return np.broadcast_to(single[None, None, :], (1, total_frames, h)).copy()

    def _run_linguistic(
        self,
        root: Path,
        mod_dir: Path,
        cfg: DiffSingerConfig,
        ling_file: Path,
        segments: List[Tuple[str, float, int, int]],
        ph_dur: Any,
        pref: str,
    ) -> Optional[Any]:
        ph_file = mod_dir / cfg.phonemes
        if not ph_file.is_file():
            ph_file = self._find_file(root, "phonemes.txt", max_depth=3)  # type: ignore
        if not ph_file or not ph_file.is_file():
            return None
        ph_tokens = parse_phonemes_txt(ph_file.read_text("utf-8", errors="ignore"))
        sp_id = ph_tokens.get("SP", 0)
        token_ids = np.array([[ph_tokens.get(seg[0], sp_id) for seg in segments]], dtype=np.int64)

        lang_ids_map: Dict[str, int] = {}
        if cfg.use_lang_id and cfg.languages:
            lf = mod_dir / cfg.languages
            if lf.is_file():
                lang_ids_map = parse_languages_json(lf.read_text("utf-8", errors="ignore"))
        lang_by_ph = np.array(
            [[lang_ids_map.get(seg[0].split("/", 1)[0] if "/" in seg[0] else "", 0) for seg in segments]],
            dtype=np.int64,
        )

        sess, _ = self._create_session(ling_file, pref)
        in_names = {x.name for x in sess.get_inputs()}
        feeds: Dict[str, Any] = {}
        if "tokens" in in_names:
            feeds["tokens"] = token_ids
        if "word_div" in in_names and "word_dur" in in_names:
            w_div: List[int] = []
            w_dur: List[int] = []
            idx = 0
            dur_list = ph_dur[0].tolist()
            while idx < len(segments):
                n_idx = segments[idx][2]
                cnt = 0
                d_sum = 0
                while idx < len(segments) and segments[idx][2] == n_idx:
                    cnt += 1
                    d_sum += int(dur_list[idx])
                    idx += 1
                    if n_idx < 0:
                        break
                w_div.append(cnt)
                w_dur.append(d_sum)
            feeds["word_div"] = np.array([w_div], dtype=np.int64)
            feeds["word_dur"] = np.array([w_dur], dtype=np.int64)
        elif "ph_dur" in in_names:
            feeds["ph_dur"] = ph_dur
        if "languages" in in_names:
            feeds["languages"] = lang_by_ph

        out_names = [x.name for x in sess.get_outputs()]
        outs = sess.run(None, feeds)
        if "encoder_out" in out_names:
            return outs[out_names.index("encoder_out")]
        return outs[0]

    def _run_pitch_predictor(
        self,
        root: Path,
        ac_dir: Path,
        ds_cfg: DiffSingerConfig,
        segments: List[Tuple[str, float, int, int]],
        ph_dur: Any,
        note_entries: List[Tuple[float, float, bool]],
        aligned_note_dur: List[int],
        init_pitch_midi: Any,
        total_frames: int,
        steps: int,
        pref: str,
    ) -> Optional[Any]:
        p_cfg_file = self._find_module_dsconfig(root, "dspitch")
        if p_cfg_file is None and ds_cfg.pitch:
            cand = ac_dir / "dsconfig.yaml"
            p_cfg_file = cand if cand.is_file() else None
        if not p_cfg_file:
            return None
        p_dir = p_cfg_file.parent
        p_cfg = parse_ds_config(p_cfg_file.read_text("utf-8", errors="ignore"))
        if not p_cfg.pitch or not p_cfg.linguistic:
            return None
        ling_file = p_dir / p_cfg.linguistic
        pitch_file = p_dir / p_cfg.pitch
        if not ling_file.is_file() or not pitch_file.is_file():
            return None
        try:
            enc_out = self._run_linguistic(root, p_dir, p_cfg, ling_file, segments, ph_dur, pref)
            if enc_out is None:
                return None
            sess, _ = self._create_session(pitch_file, pref)
            in_names = {x.name for x in sess.get_inputs()}
            note_dur = aligned_note_dur
            feeds: Dict[str, Any] = {}
            if "encoder_out" in in_names:
                feeds["encoder_out"] = enc_out.astype(np.float32)
            if "ph_dur" in in_names:
                feeds["ph_dur"] = ph_dur
            if "note_midi" in in_names:
                feeds["note_midi"] = np.array([[e[1] for e in note_entries]], dtype=np.float32)
            if "note_dur" in in_names:
                feeds["note_dur"] = np.array([note_dur], dtype=np.int64)
            if "note_rest" in in_names:
                feeds["note_rest"] = np.array([[e[2] for e in note_entries]], dtype=np.bool_)
            if "pitch" in in_names:
                feeds["pitch"] = np.asarray(init_pitch_midi, dtype=np.float32).reshape(1, total_frames)
            if "expr" in in_names:
                feeds["expr"] = np.full((1, total_frames), 0.72, dtype=np.float32)
            if "retake" in in_names:
                feeds["retake"] = np.ones((1, total_frames), dtype=np.bool_)
            if "depth" in in_names:
                feeds["depth"] = np.array([1.0], dtype=np.float32)
            if "steps" in in_names:
                feeds["steps"] = np.array([steps], dtype=np.int64)
            elif "speedup" in in_names:
                sp = max(1, 1000 // steps)
                while 1000 % sp != 0 and sp > 1:
                    sp -= 1
                feeds["speedup"] = np.array([sp], dtype=np.int64)
            if "spk_embed" in in_names:
                feeds["spk_embed"] = self._load_speaker_embed(root, p_dir, p_cfg, total_frames)
            outs = sess.run(None, feeds)
            return np.asarray(outs[0], dtype=np.float32).reshape(-1)
        except Exception as exc:
            LOGS.add("DiffSinger", f"Optional pitch predictor skipped: {exc}", "warn")
            return None

    def _run_variance_predictor(
        self,
        root: Path,
        ac_dir: Path,
        ds_cfg: DiffSingerConfig,
        segments: List[Tuple[str, float, int, int]],
        ph_dur: Any,
        pitch_midi: Any,
        total_frames: int,
        steps: int,
        pref: str,
    ) -> Optional[Dict[str, Any]]:
        v_cfg_file = self._find_module_dsconfig(root, "dsvariance")
        if v_cfg_file is None and ds_cfg.variance:
            cand = ac_dir / "dsconfig.yaml"
            v_cfg_file = cand if cand.is_file() else None
        if not v_cfg_file:
            return None
        v_dir = v_cfg_file.parent
        v_cfg = parse_ds_config(v_cfg_file.read_text("utf-8", errors="ignore"))
        if not v_cfg.variance or not v_cfg.linguistic:
            return None
        ling_file = v_dir / v_cfg.linguistic
        var_file = v_dir / v_cfg.variance
        if not ling_file.is_file() or not var_file.is_file():
            return None
        try:
            enc_out = self._run_linguistic(root, v_dir, v_cfg, ling_file, segments, ph_dur, pref)
            if enc_out is None:
                return None
            sess, _ = self._create_session(var_file, pref)
            in_names = {x.name for x in sess.get_inputs()}
            feeds: Dict[str, Any] = {}
            if "encoder_out" in in_names:
                feeds["encoder_out"] = enc_out.astype(np.float32)
            if "ph_dur" in in_names:
                feeds["ph_dur"] = ph_dur
            if "pitch" in in_names:
                feeds["pitch"] = pitch_midi.reshape(1, total_frames).astype(np.float32)
            zeros = np.zeros((1, total_frames), dtype=np.float32)
            num_var = 0
            for flag, key in (
                (v_cfg.predict_energy, "energy"),
                (v_cfg.predict_breathiness, "breathiness"),
                (v_cfg.predict_voicing, "voicing"),
                (v_cfg.predict_tension, "tension"),
            ):
                if flag and key in in_names:
                    feeds[key] = zeros.copy()
                    num_var += 1
            if "retake" in in_names and num_var > 0:
                feeds["retake"] = np.ones((1, total_frames, num_var), dtype=np.bool_)
            if "depth" in in_names:
                feeds["depth"] = np.array([1.0], dtype=np.float32)
            if "steps" in in_names:
                feeds["steps"] = np.array([steps], dtype=np.int64)
            elif "speedup" in in_names:
                sp = max(1, 1000 // steps)
                while 1000 % sp != 0 and sp > 1:
                    sp -= 1
                feeds["speedup"] = np.array([sp], dtype=np.int64)
            if "spk_embed" in in_names:
                feeds["spk_embed"] = self._load_speaker_embed(root, v_dir, v_cfg, total_frames)
            out_names = [x.name for x in sess.get_outputs()]
            outs = sess.run(None, feeds)
            res: Dict[str, Any] = {}
            for name, arr in zip(out_names, outs):
                res[name] = np.asarray(arr, dtype=np.float32).reshape(-1)
            return res
        except Exception as exc:
            LOGS.add("DiffSinger", f"Optional variance predictor skipped: {exc}", "warn")
            return None

    def render_pcm16(
        self,
        payload: Dict[str, Any],
        voicebanks: List[Dict[str, Any]],
        vocoders: List[Dict[str, Any]],
        device_pref: str,
    ) -> Tuple[bytes, int, str, str]:
        """
        Returns (pcm16_le_bytes, sample_rate, engine_summary, provider_name).
        Raises KeyError (404) or ValueError (400) or RuntimeError (503/500).
        """
        if not ONNX_AVAILABLE or not NUMPY_AVAILABLE:
            raise RuntimeError("onnxruntime/numpy not installed on PC Studio Link")

        vb_name = str(payload.get("voicebankName") or "").strip()
        notes_raw = payload.get("notes") or []
        if not notes_raw:
            raise ValueError("No notes provided")

        # Match requested voicebank by exact name, case-insensitive, or fallback to first if empty
        target_bank = None
        if vb_name:
            for b in voicebanks:
                if b["name"] == vb_name or b["name"].lower() == vb_name.lower():
                    target_bank = b
                    break
            if target_bank is None:
                for b in voicebanks:
                    if vb_name.lower() in b["name"].lower() or b["name"].lower() in vb_name.lower():
                        target_bank = b
                        break
        elif voicebanks:
            target_bank = voicebanks[0]
        if target_bank is None:
            raise KeyError(f"Voicebank not found: {vb_name or '(none)'}")

        bpm = max(40.0, min(240.0, float(payload.get("bpm") or 120.0)))
        target_sr = max(8000, min(192000, int(payload.get("sampleRate") or 44100)))
        steps = max(4, min(50, int(payload.get("steps") or 10)))
        p_obj = payload.get("params") or {}
        p_breath = float(p_obj.get("breath", 0.20))
        p_gender = float(p_obj.get("gender", 0.0))
        p_tension = float(p_obj.get("tension", 0.45))
        p_vib_depth = float(p_obj.get("vibratoDepth", 0.30))
        p_vib_rate = float(p_obj.get("vibratoRateHz", 5.4))

        envs_raw = payload.get("envelopes") or {}

        def parse_env(key: str) -> List[Tuple[float, float]]:
            pts = envs_raw.get(key) or []
            out: List[Tuple[float, float]] = []
            for pt in pts:
                if isinstance(pt, (list, tuple)) and len(pt) >= 2:
                    out.append((float(pt[0]), max(0.0, min(1.0, float(pt[1])))))
            out.sort(key=lambda x: x[0])
            return out

        env_pitch_bend = parse_env("PITCH_BEND")
        env_dynamics = parse_env("VOCAL_DYNAMICS")
        env_breath = parse_env("VOCAL_BREATH")
        env_gender = parse_env("VOCAL_GENDER")
        env_tension = parse_env("VOCAL_TENSION")
        env_vibrato = parse_env("VOCAL_VIBRATO")
        env_vib_rate = parse_env("VOCAL_VIB_RATE")

        notes = sorted(
            [
                {
                    "startBeat": float(n.get("startBeat", 0.0)),
                    "durationBeats": max(0.0625, float(n.get("durationBeats", 0.5))),
                    "pitch": int(n.get("pitch", 60)),
                    "velocity": float(n.get("velocity", 0.8)),
                    "lyric": str(n.get("lyric") or "a").strip() or "a",
                    "pinyin": str(n.get("pinyin") or "").strip().lower(),
                }
                for n in notes_raw
            ],
            key=lambda x: x["startBeat"],
        )

        with self._lock:
            t_start = time.perf_counter()
            bank_root = Path(target_bank["path"])
            ac_cfg_file = self._find_acoustic_dsconfig(bank_root)
            ac_dir = ac_cfg_file.parent if ac_cfg_file else bank_root
            ds_cfg = parse_ds_config(ac_cfg_file.read_text("utf-8", errors="ignore")) if ac_cfg_file else DiffSingerConfig()
            ac_file = self._find_acoustic_onnx(bank_root, ac_dir, ds_cfg)
            if not ac_file or not ac_file.is_file():
                raise KeyError(f"acoustic.onnx not found in {target_bank['name']}")

            resolved_voc = self._resolve_vocoder(bank_root, ds_cfg, vocoders)
            if not resolved_voc:
                raise KeyError(f"Matching neural vocoder not found (requires {ds_cfg.vocoder or 'nsf_hifigan'})")

            ph_file = ac_dir / ds_cfg.phonemes
            if not ph_file.is_file():
                ph_file = self._find_file(bank_root, "phonemes.txt", max_depth=3) or self._find_file(bank_root, "phonemes.json", max_depth=3)  # type: ignore
            phoneme_tokens = (
                parse_phonemes_txt(ph_file.read_text("utf-8", errors="ignore"))
                if (ph_file and ph_file.is_file())
                else {"SP": 0, "AP": 1, "a": 2, "e": 3, "i": 4, "o": 5, "u": 6}
            )
            lang_ids_map: Dict[str, int] = {}
            if ds_cfg.use_lang_id and ds_cfg.languages:
                lf = ac_dir / ds_cfg.languages
                if not lf.is_file():
                    lf = self._find_file(bank_root, "languages.json", max_depth=3)  # type: ignore
                if lf and lf.is_file():
                    lang_ids_map = parse_languages_json(lf.read_text("utf-8", errors="ignore"))

            vowels, def_entries, by_lang = self._load_dicts(bank_root, ac_dir)

            ms_per_beat = 60_000.0 / bpm
            frame_ms = ds_cfg.frame_ms
            first_beat = notes[0]["startBeat"]

            # Build phoneme & note timelines with exact phoneme-to-note grouping
            first_pitch = int(notes[0]["pitch"])
            segments: List[Tuple[str, float, int, int]] = [("SP", HEAD_FRAMES * frame_ms, -1, first_pitch)]
            note_entries: List[Tuple[float, float, bool]] = [(HEAD_FRAMES * frame_ms, float(first_pitch), True)]
            note_ph_counts: List[int] = [1]

            cursor_beat = first_beat
            for n_idx, n in enumerate(notes):
                gap_beats = n["startBeat"] - cursor_beat
                if gap_beats > 0.04:
                    gap_ms = gap_beats * ms_per_beat
                    segments.append(("SP", gap_ms, -1, n["pitch"]))
                    note_entries.append((gap_ms, float(n["pitch"]), True))
                    note_ph_counts.append(1)
                note_ms = max(frame_ms * 2.0, n["durationBeats"] * ms_per_beat)
                note_entries.append((note_ms, float(n["pitch"]), False))

                # Prefer Android ICU-resolved pinyin when lyric is CJK so all 20,992+ Hanzi render accurately on PC too!
                eff_token = n["pinyin"] if (n.get("pinyin") and any("\u3400" <= ch <= "\u9fff" for ch in n["lyric"])) else n["lyric"]
                phones = lyric_to_phonemes(eff_token, phoneme_tokens, def_entries, by_lang)
                if len(phones) == 1:
                    segments.append((phones[0], note_ms, n_idx, n["pitch"]))
                    note_ph_counts.append(1)
                else:
                    v_idx = next(
                        (idx for idx, p in enumerate(phones) if (p in vowels or p.split("/")[-1] in vowels)),
                        len(phones) - 1,
                    )
                    non_v = max(1, len(phones) - 1)
                    cons_ms = max(frame_ms, min(82.0, (note_ms * 0.36) / non_v))
                    vowel_ms = max(frame_ms * 2.0, note_ms - cons_ms * non_v)
                    for pi, ph in enumerate(phones):
                        segments.append((ph, vowel_ms if pi == v_idx else cons_ms, n_idx, n["pitch"]))
                    note_ph_counts.append(len(phones))
                cursor_beat = max(cursor_beat, n["startBeat"] + n["durationBeats"])

            segments.append(("SP", TAIL_FRAMES * frame_ms, -1, notes[-1]["pitch"]))
            note_entries.append((TAIL_FRAMES * frame_ms, float(notes[-1]["pitch"]), True))
            note_ph_counts.append(1)

            sp_id = phoneme_tokens.get("SP", 0)
            token_ids = np.array([[phoneme_tokens.get(s[0], sp_id) for s in segments]], dtype=np.int64)
            ph_durs_list = durations_ms_to_frames([s[1] for s in segments], frame_ms)
            ph_dur = np.array([ph_durs_list], dtype=np.int64)
            total_frames = max(HEAD_FRAMES + TAIL_FRAMES + 4, sum(ph_durs_list))
            aligned_note_dur: List[int] = []
            ph_cursor = 0
            for cnt in note_ph_counts:
                s_frames = sum(ph_durs_list[ph_cursor : ph_cursor + cnt])
                ph_cursor += cnt
                aligned_note_dur.append(max(1, int(s_frames)))
            lang_by_ph = np.array(
                [[lang_ids_map.get(s[0].split("/", 1)[0] if "/" in s[0] else "", 0) for s in segments]],
                dtype=np.int64,
            )

            base_midi = np.zeros((total_frames,), dtype=np.float32)
            fc = 0
            for seg, flen in zip(segments, ph_durs_list):
                end = min(total_frames, fc + flen)
                if end > fc:
                    base_midi[fc:end] = float(seg[3])
                fc += flen
            smoothed = base_midi.copy()
            if total_frames > 4:
                smoothed[2:-2] = (
                    base_midi[:-4] + base_midi[1:-3] * 2.0 + base_midi[2:-2] * 4.0 +
                    base_midi[3:-1] * 2.0 + base_midi[4:]
                ) / 10.0

            pred_midi = self._run_pitch_predictor(
                bank_root, ac_dir, ds_cfg, segments, ph_dur, note_entries, aligned_note_dur, smoothed, total_frames, min(steps, 12), device_pref
            )

            # Conservative Pitch Guardrail (prevents sudden flat/low pitch collapses on sustained notes)
            is_transition = [False] * total_frames
            for t in range(1, total_frames):
                if abs(float(base_midi[t]) - float(base_midi[t - 1])) > 0.25:
                    for j in range(max(0, t - 4), min(total_frames, t + 5)):
                        is_transition[j] = True
            pitch_auto_blend = 0.45

            head_offset_beats = (HEAD_FRAMES * frame_ms) / ms_per_beat
            phrase_start_padded = first_beat - head_offset_beats
            final_midi = np.zeros((total_frames,), dtype=np.float32)
            f0_hz = np.zeros((total_frames,), dtype=np.float32)
            vib_phase = 0.0
            dt_sec = frame_ms / 1000.0
            for t in range(total_frames):
                song_beat = phrase_start_padded + (t * frame_ms) / ms_per_beat
                pb_v = sample_curve(env_pitch_bend, song_beat)
                bend_semis = ((pb_v - 0.5) * 24.0) if pb_v is not None else 0.0
                vib_d = sample_curve(env_vibrato, song_beat)
                vib_depth = vib_d if vib_d is not None else p_vib_depth
                vr_v = sample_curve(env_vib_rate, song_beat)
                vib_rate = (3.5 + vr_v * 4.0) if vr_v is not None else p_vib_rate
                vib_phase += 2.0 * math.pi * vib_rate * dt_sec
                vib_semis = math.sin(vib_phase) * vib_depth * 0.42
                ref_p = float(smoothed[t])
                if pred_midi is not None and t < len(pred_midi) and math.isfinite(float(pred_midi[t])):
                    raw_delta = float(pred_midi[t]) - float(base_midi[t])
                    if abs(raw_delta) > 5.5:
                        base_p = ref_p
                    else:
                        max_dev = 3.2 if is_transition[t] else 1.8
                        clamped_pred = float(base_midi[t]) + max(-max_dev, min(max_dev, raw_delta))
                        base_p = ref_p + (clamped_pred - ref_p) * pitch_auto_blend
                else:
                    base_p = ref_p
                midi = max(24.0, min(108.0, base_p + bend_semis + vib_semis))
                final_midi[t] = midi
                f0_hz[t] = 440.0 * (2.0 ** ((midi - 69.0) / 12.0))

            needs_var = ds_cfg.use_energy_embed or ds_cfg.use_breathiness_embed or ds_cfg.use_voicing_embed or ds_cfg.use_tension_embed
            var_pred = (
                self._run_variance_predictor(
                    bank_root, ac_dir, ds_cfg, segments, ph_dur, final_midi, total_frames, min(steps, 10), device_pref
                )
                if needs_var
                else None
            )

            # Acoustic inference
            ac_sess, active_prov = self._get_cached_session(ac_file, is_vocoder=False, pref=device_pref)
            ac_in_names = {x.name for x in ac_sess.get_inputs()}
            feeds: Dict[str, Any] = {}
            if "tokens" in ac_in_names:
                feeds["tokens"] = token_ids
            if "durations" in ac_in_names:
                feeds["durations"] = ph_dur
            if "f0" in ac_in_names:
                feeds["f0"] = f0_hz.reshape(1, total_frames)
            if "languages" in ac_in_names:
                feeds["languages"] = lang_by_ph

            if ds_cfg.use_continuous_acceleration or ("steps" in ac_in_names and "speedup" not in ac_in_names):
                if "depth" in ac_in_names:
                    feeds["depth"] = np.array([max(0.1, min(1.0, ds_cfg.effective_max_depth))], dtype=np.float32)
                if "steps" in ac_in_names:
                    feeds["steps"] = np.array([steps], dtype=np.int64)
            else:
                if ds_cfg.use_variable_depth and "depth" in ac_in_names:
                    int_depth = max(100, min(1000, int(round(ds_cfg.effective_max_depth * 1000.0))))
                    speedup = max(1, int_depth // steps)
                    int_depth = (int_depth // speedup) * speedup
                    feeds["depth"] = np.array([int_depth], dtype=np.int64)
                else:
                    speedup = max(1, 1000 // steps)
                    while 1000 % speedup != 0 and speedup > 1:
                        speedup -= 1
                if "speedup" in ac_in_names:
                    feeds["speedup"] = np.array([speedup], dtype=np.int64)

            if "spk_embed" in ac_in_names:
                feeds["spk_embed"] = self._load_speaker_embed(bank_root, ac_dir, ds_cfg, total_frames)

            if "gender" in ac_in_names:
                g_arr = np.zeros((1, total_frames), dtype=np.float32)
                for t in range(total_frames):
                    sb = phrase_start_padded + (t * frame_ms) / ms_per_beat
                    gv = sample_curve(env_gender, sb)
                    g_norm = (gv * 2.0 - 1.0) if gv is not None else p_gender
                    g_arr[0, t] = max(ds_cfg.key_shift_min, min(ds_cfg.key_shift_max, -g_norm * 5.0))
                feeds["gender"] = g_arr

            if "velocity" in ac_in_names:
                feeds["velocity"] = np.ones((1, total_frames), dtype=np.float32)

            if "energy" in ac_in_names:
                pred_e = (var_pred or {}).get("energy_pred")
                arr = np.zeros((1, total_frames), dtype=np.float32)
                for t in range(total_frames):
                    sb = phrase_start_padded + (t * frame_ms) / ms_per_beat
                    ud = sample_curve(env_dynamics, sb)
                    base = float(pred_e[t]) if (pred_e is not None and t < len(pred_e)) else -14.0
                    arr[0, t] = apply_variance_delta("energy", base, ud if ud is not None else 0.5)
                feeds["energy"] = arr

            if "breathiness" in ac_in_names:
                pred_b = (var_pred or {}).get("breathiness_pred")
                arr = np.zeros((1, total_frames), dtype=np.float32)
                for t in range(total_frames):
                    sb = phrase_start_padded + (t * frame_ms) / ms_per_beat
                    ub = sample_curve(env_breath, sb)
                    base = float(pred_b[t]) if (pred_b is not None and t < len(pred_b)) else -26.0
                    arr[0, t] = apply_variance_delta("breathiness", base, ub if ub is not None else (p_breath * 0.5 + 0.25))
                feeds["breathiness"] = arr

            if "voicing" in ac_in_names:
                pred_v = (var_pred or {}).get("voicing_pred")
                arr = np.zeros((1, total_frames), dtype=np.float32)
                for t in range(total_frames):
                    base = float(pred_v[t]) if (pred_v is not None and t < len(pred_v)) else -6.0
                    arr[0, t] = max(-96.0, min(0.0, base))
                feeds["voicing"] = arr

            if "tension" in ac_in_names:
                pred_t = (var_pred or {}).get("tension_pred")
                arr = np.zeros((1, total_frames), dtype=np.float32)
                for t in range(total_frames):
                    sb = phrase_start_padded + (t * frame_ms) / ms_per_beat
                    ut = sample_curve(env_tension, sb)
                    base = float(pred_t[t]) if (pred_t is not None and t < len(pred_t)) else 0.0
                    arr[0, t] = apply_variance_delta("tension", base, ut if ut is not None else p_tension)
                feeds["tension"] = arr

            ac_out, active_prov = self._run_with_cpu_fallback(ac_file, is_vocoder=False, pref=device_pref, feeds=feeds)
            mel = np.asarray(ac_out[0], dtype=np.float32)
            v_base = str(resolved_voc.get("melBase", "10"))
            a_base = str(ds_cfg.mel_base)
            if v_base != a_base:
                if v_base == "e" and a_base == "10":
                    mel = mel * np.float32(2.302585)
                elif v_base == "10" and a_base == "e":
                    mel = mel * np.float32(0.43429448)

            # Neural Vocoder inference (prefers GPU DirectML/CUDA, auto-falls back to CPU if needed)
            voc_path = Path(resolved_voc["path"])
            voc_sess, voc_prov = self._get_cached_session(voc_path, is_vocoder=True, pref=device_pref)
            voc_in_names = [x.name for x in voc_sess.get_inputs()]
            mel_key = next((k for k in voc_in_names if "mel" in k.lower()), voc_in_names[0])
            f0_key = next((k for k in voc_in_names if ("f0" in k.lower() or "pitch" in k.lower())), None)
            voc_feeds: Dict[str, Any] = {mel_key: mel}
            if f0_key:
                voc_feeds[f0_key] = f0_hz.reshape(1, total_frames)
            voc_out, voc_prov = self._run_with_cpu_fallback(voc_path, is_vocoder=True, pref=device_pref, feeds=voc_feeds)
            raw_audio = np.asarray(voc_out[0], dtype=np.float32).reshape(-1)

            voc_sr = int(resolved_voc.get("sampleRate", 44100))
            voc_hop = int(resolved_voc.get("hopSize", 512))
            head_samples = max(0, min(max(0, len(raw_audio) - 64), HEAD_FRAMES * voc_hop))
            trimmed = raw_audio[head_samples:] if head_samples > 0 else raw_audio

            if voc_sr != target_sr and len(trimmed) > 1:
                ratio = voc_sr / float(target_sr)
                out_len = max(1, int(len(trimmed) / ratio))
                x_new = np.arange(out_len, dtype=np.float64) * ratio
                x_old = np.arange(len(trimmed), dtype=np.float64)
                audio = np.interp(x_new, x_old, trimmed).astype(np.float32)
            else:
                audio = trimmed

            peak = float(np.max(np.abs(audio))) if len(audio) > 0 else 0.001
            peak = max(0.001, peak)
            norm_gain = max(0.6, min(2.2, 0.88 / peak))
            audio = np.tanh(audio * norm_gain)
            pcm16 = np.clip(audio * 32767.0, -32768.0, 32767.0).astype("<i2").tobytes()

            elapsed_ms = int((time.perf_counter() - t_start) * 1000)
            self.render_count += 1
            prov = voc_prov or active_prov
            summary = f"Remote PC DiffSinger ({prov}, {resolved_voc['name']}, {len(notes)} notes, {steps} steps, {elapsed_ms}ms)"
            LOGS.add("DiffSinger", f"Rendered '{target_bank['name']}' -> {len(audio)} frames @ {target_sr}Hz in {elapsed_ms}ms ({prov})")
            return pcm16, target_sr, summary, prov


# =============================================================================
# Unified StudioLink Controller (Config + IridesBridgeServer + DiffSinger)
# =============================================================================
def _default_voicebanks_dir() -> str:
    # Auto-detect existing OpenUtau Singers folder if present, else local ./voicebanks
    docs_ou = Path.home() / "Documents" / "OpenUtau" / "Singers"
    if docs_ou.is_dir():
        return str(docs_ou)
    return str(BASE_DIR / "voicebanks")


def _default_vocoders_dir() -> str:
    return str(BASE_DIR / "vocoders")


class StudioLinkManager:
    def __init__(
        self,
        start_bridge_on_init: bool = True,
        override_control_port: Optional[int] = None,
        scan_plugins_on_init: bool = True,
    ) -> None:
        self._lock = threading.RLock()
        self.host_name = socket.gethostname() or "PC-Studio"
        self.os_name = platform.system()
        self.gpu_name = detect_gpu_name()
        self.bridge_exe = self._locate_bridge_exe()
        self.bridge_proc: Optional[subprocess.Popen] = None
        self.vocal_engine = DiffSingerPcEngine()

        self.config: Dict[str, Any] = self._load_config()
        if override_control_port is not None:
            self.config["controlPort"] = int(override_control_port)

        self.plugins: List[Dict[str, Any]] = []
        self.voicebanks: List[Dict[str, Any]] = []
        self.vocoders: List[Dict[str, Any]] = []
        self.last_scan_time: str = ""

        # Ensure local default folders exist if user hasn't pointed elsewhere
        for key in ("voicebanksDir", "vocodersDir"):
            p = Path(self.config.get(key, ""))
            if str(p).startswith(str(BASE_DIR)):
                try:
                    p.mkdir(parents=True, exist_ok=True)
                except Exception:
                    pass

        if scan_plugins_on_init:
            self.rescan_all()
        else:
            self.rescan_vocals()
        if start_bridge_on_init and self.config.get("pluginBridgeEnabled", True):
            self.start_bridge()

    def _locate_bridge_exe(self) -> Optional[Path]:
        names = ["IridesBridgeServer.exe", "IridesBridgeServer"] if platform.system() == "Windows" else ["IridesBridgeServer", "IridesBridgeServer.exe"]
        for base in (BRIDGE_DIR, BASE_DIR):
            for nm in names:
                cand = base / nm
                if cand.is_file():
                    return cand
        return None

    def _default_config(self) -> Dict[str, Any]:
        return {
            "pluginBridgeEnabled": True,
            "clapEnabled": True,
            "vst3Enabled": True,
            "udpDiscoveryEnabled": True,
            "vocalRenderEnabled": True,
            "bridgePort": 24860,
            "controlPort": 24861,
            "clapDirs": [],
            "vst3Dirs": [],
            "voicebanksDir": _default_voicebanks_dir(),
            "vocodersDir": _default_vocoders_dir(),
            "devicePreference": "auto",
            "language": "zh",
            "theme": "dark",
        }

    def _load_config(self) -> Dict[str, Any]:
        cfg = self._default_config()
        if CONFIG_PATH.is_file():
            try:
                loaded = json.loads(CONFIG_PATH.read_text("utf-8"))
                if isinstance(loaded, dict):
                    cfg.update(loaded)
            except Exception as exc:
                LOGS.add("Config", f"Failed to parse studio_link_config.json, using defaults: {exc}", "warn")
        self._save_config(cfg)
        return cfg

    def _save_config(self, cfg: Dict[str, Any]) -> None:
        try:
            CONFIG_PATH.write_text(json.dumps(cfg, indent=2, ensure_ascii=False), "utf-8")
        except Exception as exc:
            LOGS.add("Config", f"Failed to save config: {exc}", "error")

    def _bridge_cli_args(self, list_only: bool = False) -> List[str]:
        if not self.bridge_exe:
            return []
        args = [str(self.bridge_exe)]
        if not list_only:
            bridge_port = int(self.config.get("bridgePort", 24860))
            args += ["--port", str(bridge_port), "--udp-port", str(bridge_port + 1)]
            if not self.config.get("udpDiscoveryEnabled", True):
                args.append("--no-udp")
        else:
            args.append("--list-only")
        if not self.config.get("clapEnabled", True):
            args.append("--no-clap")
        if not self.config.get("vst3Enabled", True):
            args.append("--no-vst3")
        for d in self.config.get("clapDirs") or []:
            if str(d).strip():
                args += ["--clap-dir", str(d).strip()]
        for d in self.config.get("vst3Dirs") or []:
            if str(d).strip():
                args += ["--vst3-dir", str(d).strip()]
        return args

    def is_bridge_running(self) -> bool:
        with self._lock:
            return self.bridge_proc is not None and self.bridge_proc.poll() is None

    def start_bridge(self) -> bool:
        with self._lock:
            if self.is_bridge_running():
                return True
            self.bridge_exe = self._locate_bridge_exe()
            if not self.bridge_exe:
                LOGS.add("Bridge", "IridesBridgeServer.exe not found in desktop-bridge/.", "error")
                return False
            args = self._bridge_cli_args(list_only=False)
            try:
                creation = getattr(subprocess, "CREATE_NO_WINDOW", 0) if platform.system() == "Windows" else 0
                proc = subprocess.Popen(
                    args,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT,
                    cwd=str(self.bridge_exe.parent),
                    creationflags=creation,
                )
                self.bridge_proc = proc
                LOGS.add("Bridge", f"Started IridesBridgeServer (PID {proc.pid}) on TCP :{self.config['bridgePort']}")
                threading.Thread(target=self._pump_bridge_logs, args=(proc,), daemon=True).start()
                return True
            except Exception as exc:
                LOGS.add("Bridge", f"Failed to start IridesBridgeServer: {exc}", "error")
                return False

    def _pump_bridge_logs(self, proc: subprocess.Popen) -> None:
        if not proc.stdout:
            return
        try:
            for raw in iter(proc.stdout.readline, b""):
                if not raw:
                    break
                line = raw.decode("utf-8", errors="replace").strip()
                if line:
                    LOGS.add("Bridge", line)
        except Exception:
            pass
        rc = proc.poll()
        LOGS.add("Bridge", f"IridesBridgeServer exited (code={rc})", "warn" if rc else "info")

    def stop_bridge(self) -> None:
        with self._lock:
            proc = self.bridge_proc
            self.bridge_proc = None
        if proc is None:
            return
        if proc.poll() is None:
            try:
                proc.terminate()
                proc.wait(timeout=3.0)
            except Exception:
                try:
                    proc.kill()
                    proc.wait(timeout=2.0)
                except Exception:
                    pass
            LOGS.add("Bridge", f"Stopped IridesBridgeServer (PID {proc.pid})")

    def restart_bridge(self) -> bool:
        self.stop_bridge()
        if self.config.get("pluginBridgeEnabled", True):
            return self.start_bridge()
        return False

    def rescan_plugins(self) -> List[Dict[str, Any]]:
        self.bridge_exe = self._locate_bridge_exe()
        if not self.bridge_exe:
            LOGS.add("Scan", "Cannot scan plugins: IridesBridgeServer.exe missing.", "warn")
            self.plugins = []
            return []
        args = self._bridge_cli_args(list_only=True)
        try:
            creation = getattr(subprocess, "CREATE_NO_WINDOW", 0) if platform.system() == "Windows" else 0
            res = subprocess.run(
                args,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                cwd=str(self.bridge_exe.parent),
                timeout=45,
                creationflags=creation,
            )
            if res.returncode == 0 and res.stdout:
                data = json.loads(res.stdout.decode("utf-8", errors="replace"))
                if data.get("hostName"):
                    self.host_name = str(data["hostName"])
                plugs = data.get("plugins") or []
                with self._lock:
                    self.plugins = plugs
                clap_c = sum(1 for p in plugs if p.get("format") == "CLAP")
                vst3_c = sum(1 for p in plugs if p.get("format") == "VST3")
                LOGS.add("Scan", f"Discovered {len(plugs)} plugin(s): {clap_c} CLAP, {vst3_c} VST3")
                return plugs
            err_txt = res.stderr.decode("utf-8", errors="replace").strip()
            LOGS.add("Scan", f"Plugin scan returned code {res.returncode}: {err_txt[:200]}", "warn")
        except Exception as exc:
            LOGS.add("Scan", f"Plugin scan failed: {exc}", "error")
        return self.plugins

    def rescan_vocals(self) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
        vb_dir = str(self.config.get("voicebanksDir", ""))
        voc_dir = str(self.config.get("vocodersDir", ""))
        vbs = self.vocal_engine.scan_voicebanks(vb_dir)
        vocs = self.vocal_engine.scan_vocoders(voc_dir, vb_dir)
        with self._lock:
            self.voicebanks = vbs
            self.vocoders = vocs
        LOGS.add("Scan", f"Discovered {len(vbs)} DiffSinger voicebank(s), {len(vocs)} vocoder(s)")
        return vbs, vocs

    def rescan_all(self) -> None:
        self.rescan_plugins()
        self.rescan_vocals()
        self.last_scan_time = datetime.datetime.now().strftime("%H:%M:%S")

    def update_config(self, patch: Dict[str, Any]) -> Dict[str, Any]:
        bridge_keys = {
            "pluginBridgeEnabled", "clapEnabled", "vst3Enabled",
            "udpDiscoveryEnabled", "bridgePort", "clapDirs", "vst3Dirs",
        }
        plugin_scan_keys = {"clapEnabled", "vst3Enabled", "clapDirs", "vst3Dirs"}
        vocal_scan_keys = {"voicebanksDir", "vocodersDir"}

        need_bridge_sync = False
        need_plugin_scan = False
        need_vocal_scan = False

        with self._lock:
            for k, v in patch.items():
                if k not in self.config:
                    continue
                if k in ("bridgePort", "controlPort"):
                    try:
                        v = max(1024, min(65535, int(v)))
                    except Exception:
                        continue
                elif k in ("clapDirs", "vst3Dirs"):
                    if isinstance(v, str):
                        v = [line.strip() for line in v.splitlines() if line.strip()]
                    elif isinstance(v, list):
                        v = [str(x).strip() for x in v if str(x).strip()]
                    else:
                        continue
                elif k in ("pluginBridgeEnabled", "clapEnabled", "vst3Enabled", "udpDiscoveryEnabled", "vocalRenderEnabled"):
                    v = bool(v)
                elif k == "devicePreference":
                    v = str(v).lower() if str(v).lower() in ("auto", "cuda", "dml", "cpu") else "auto"
                else:
                    v = str(v).strip()

                if self.config.get(k) != v:
                    self.config[k] = v
                    if k in bridge_keys:
                        need_bridge_sync = True
                    if k in plugin_scan_keys:
                        need_plugin_scan = True
                    if k in vocal_scan_keys:
                        need_vocal_scan = True

            # Keep controlPort paired when bridgePort changes and controlPort wasn't explicitly set
            if "bridgePort" in patch and "controlPort" not in patch:
                self.config["controlPort"] = int(self.config["bridgePort"]) + 1

            self._save_config(self.config)

        if need_plugin_scan:
            self.rescan_plugins()
        if need_vocal_scan:
            self.rescan_vocals()
        if need_bridge_sync:
            if self.config.get("pluginBridgeEnabled", True):
                self.restart_bridge()
            else:
                self.stop_bridge()

        return self.status_dict()

    def status_dict(self) -> Dict[str, Any]:
        with self._lock:
            clap_count = sum(1 for p in self.plugins if p.get("format") == "CLAP")
            vst3_count = sum(1 for p in self.plugins if p.get("format") == "VST3")
            pref = str(self.config.get("devicePreference", "auto"))
            return {
                "appName": "IridesStudioLink",
                "version": APP_VERSION,
                "hostName": self.host_name,
                "osName": self.os_name,
                "gpuName": self.gpu_name,
                "bridgePort": int(self.config.get("bridgePort", 24860)),
                "controlPort": int(self.config.get("controlPort", 24861)),
                "ips": enumerate_network_addresses(),
                "bridgeBinaryFound": self.bridge_exe is not None,
                "bridgeBinaryPath": str(self.bridge_exe) if self.bridge_exe else "",
                "pluginBridgeEnabled": bool(self.config.get("pluginBridgeEnabled", True)),
                "pluginBridgeRunning": self.is_bridge_running(),
                "pluginBridgePid": self.bridge_proc.pid if self.is_bridge_running() and self.bridge_proc else None,
                "clapEnabled": bool(self.config.get("clapEnabled", True)),
                "vst3Enabled": bool(self.config.get("vst3Enabled", True)),
                "udpDiscoveryEnabled": bool(self.config.get("udpDiscoveryEnabled", True)),
                "clapDirs": list(self.config.get("clapDirs") or []),
                "vst3Dirs": list(self.config.get("vst3Dirs") or []),
                "vocalRenderEnabled": bool(self.config.get("vocalRenderEnabled", True)),
                "voicebanksDir": str(self.config.get("voicebanksDir", "")),
                "vocodersDir": str(self.config.get("vocodersDir", "")),
                "devicePreference": pref,
                "vocalProvider": self.vocal_engine.active_provider_label(pref),
                "availableProviders": self.vocal_engine.available_providers(),
                "onnxAvailable": ONNX_AVAILABLE,
                "numpyAvailable": NUMPY_AVAILABLE,
                "language": str(self.config.get("language", "zh")),
                "theme": str(self.config.get("theme", "dark")),
                "lastScanTime": self.last_scan_time,
                "plugins": list(self.plugins),
                "voicebanks": list(self.voicebanks),
                "vocoders": list(self.vocoders),
                "logs": LOGS.list(),
                "stats": {
                    "clapCount": clap_count,
                    "vst3Count": vst3_count,
                    "totalPlugins": len(self.plugins),
                    "voicebankCount": len(self.voicebanks),
                    "vocoderCount": len(self.vocoders),
                    "vocalRendersCount": self.vocal_engine.render_count,
                },
            }


# =============================================================================
# HTTP Request Handler (API + Static Web Control Panel)
# =============================================================================
def make_handler(manager: StudioLinkManager):
    class StudioLinkHandler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, format: str, *args: Any) -> None:
            # Suppress noisy per-poll access logs
            pass

        def _send_cors_headers(self) -> None:
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.send_header("Access-Control-Allow-Headers", "Content-Type, Accept")

        def _send_json(self, obj: Any, status: int = 200) -> None:
            body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self._send_cors_headers()
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def _send_bytes(self, data: bytes, content_type: str, status: int = 200, extra_headers: Optional[Dict[str, str]] = None) -> None:
            self.send_response(status)
            self._send_cors_headers()
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            if extra_headers:
                for k, v in extra_headers.items():
                    self.send_header(k, v)
            self.end_headers()
            self.wfile.write(data)

        def _read_json_body(self) -> Dict[str, Any]:
            cl = int(self.headers.get("Content-Length", "0") or "0")
            if cl <= 0:
                return {}
            if cl > 32 * 1024 * 1024:
                raise ValueError("Request body exceeds 32 MiB limit")
            raw = self.rfile.read(cl)
            return json.loads(raw.decode("utf-8"))

        def do_OPTIONS(self) -> None:
            self.send_response(HTTPStatus.NO_CONTENT)
            self._send_cors_headers()
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_GET(self) -> None:
            parsed = urlparse(self.path)
            path = parsed.path

            if path == "/api/status":
                self._send_json(manager.status_dict())
                return

            if path == "/api/vocal/voicebanks":
                st = manager.status_dict()
                self._send_json({
                    "voicebanks": st["voicebanks"],
                    "vocoders": st["vocoders"],
                    "vocalRenderEnabled": st["vocalRenderEnabled"],
                    "vocalProvider": st["vocalProvider"],
                    "onnxAvailable": st["onnxAvailable"],
                })
                return

            if path == "/favicon.ico":
                svg = (
                    b'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">'
                    b'<rect width="64" height="64" rx="16" fill="#1E1E22"/>'
                    b'<path d="M12 38 C20 18, 28 48, 36 26 C42 12, 48 44, 54 28" '
                    b'stroke="#879ED1" stroke-width="5" stroke-linecap="round" fill="none"/>'
                    b'</svg>'
                )
                self._send_bytes(svg, "image/svg+xml")
                return

            # Static UI files inside ./web/
            rel = "index.html" if path in ("/", "/index.html") else path.lstrip("/")
            if ".." in rel or "/" in rel or "\\" in rel:
                self._send_json({"error": "Not found"}, 404)
                return
            file_path = WEB_DIR / rel
            if not file_path.is_file():
                self._send_json({"error": "Not found"}, 404)
                return
            ctype, _ = mimetypes.guess_type(str(file_path))
            if file_path.suffix == ".css":
                ctype = "text/css; charset=utf-8"
            elif file_path.suffix == ".js":
                ctype = "application/javascript; charset=utf-8"
            elif file_path.suffix == ".html":
                ctype = "text/html; charset=utf-8"
            self._send_bytes(file_path.read_bytes(), ctype or "application/octet-stream")

        def do_POST(self) -> None:
            parsed = urlparse(self.path)
            path = parsed.path

            if path == "/api/config":
                try:
                    patch = self._read_json_body()
                    st = manager.update_config(patch)
                    self._send_json(st)
                except Exception as exc:
                    self._send_json({"error": str(exc)}, 400)
                return

            if path == "/api/rescan":
                manager.rescan_all()
                if manager.config.get("pluginBridgeEnabled", True):
                    manager.restart_bridge()
                self._send_json(manager.status_dict())
                return

            if path == "/api/bridge/restart":
                manager.restart_bridge()
                self._send_json(manager.status_dict())
                return

            if path == "/api/logs/clear":
                LOGS.clear()
                self._send_json({"ok": True})
                return

            if path == "/api/vocal/render":
                if not manager.config.get("vocalRenderEnabled", True):
                    self._send_json({"error": "Cloud DiffSinger vocal renderer is disabled"}, 503)
                    return
                if not ONNX_AVAILABLE or not NUMPY_AVAILABLE:
                    self._send_json(
                        {"error": "onnxruntime/numpy not installed on PC Studio Link"},
                        503,
                    )
                    return
                try:
                    payload = self._read_json_body()
                except Exception as exc:
                    self._send_json({"error": f"Invalid JSON payload: {exc}"}, 400)
                    return
                try:
                    pcm16, out_sr, summary, prov = manager.vocal_engine.render_pcm16(
                        payload=payload,
                        voicebanks=manager.voicebanks,
                        vocoders=manager.vocoders,
                        device_pref=str(manager.config.get("devicePreference", "auto")),
                    )
                    self._send_bytes(
                        pcm16,
                        content_type="application/octet-stream",
                        status=200,
                        extra_headers={
                            "X-Sample-Rate": str(out_sr),
                            "X-Engine-Summary": summary,
                            "X-Provider": prov,
                        },
                    )
                except KeyError as exc:
                    LOGS.add("DiffSinger", f"404: {exc}", "warn")
                    self._send_json({"error": str(exc)}, 404)
                except ValueError as exc:
                    LOGS.add("DiffSinger", f"400: {exc}", "warn")
                    self._send_json({"error": str(exc)}, 400)
                except RuntimeError as exc:
                    LOGS.add("DiffSinger", f"503: {exc}", "warn")
                    self._send_json({"error": str(exc)}, 503)
                except Exception as exc:
                    LOGS.add("DiffSinger", f"Render failed: {exc}\n{traceback.format_exc(limit=3)}", "error")
                    self._send_json({"error": f"Render failed: {exc}"}, 500)
                return

            self._send_json({"error": "Endpoint not found"}, 404)

    return StudioLinkHandler


class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True


def main() -> int:
    parser = argparse.ArgumentParser(description="IridesStudioLink — Unified PC Companion for IridesWave DAW")
    parser.add_argument("--host", default="0.0.0.0", help="Bind address (default: 0.0.0.0)")
    parser.add_argument("--port", type=int, default=None, help="HTTP control & vocal API port (default: config controlPort / 24861)")
    parser.add_argument("--no-bridge", action="store_true", help="Do not auto-start IridesBridgeServer child process on boot")
    parser.add_argument("--render-once", nargs=3, metavar=("IN_JSON", "OUT_PCM", "OUT_META"), help="One-shot DiffSinger render mode invoked on-demand by native IridesStudioLink.exe")
    args = parser.parse_args()

    if args.render_once:
        in_json, out_pcm, out_meta = args.render_once
        try:
            manager = StudioLinkManager(start_bridge_on_init=False, scan_plugins_on_init=False)
            payload = json.loads(Path(in_json).read_text(encoding="utf-8-sig"))
            pcm16, out_sr, summary, prov = manager.vocal_engine.render_pcm16(
                payload=payload,
                voicebanks=manager.voicebanks,
                vocoders=manager.vocoders,
                device_pref=str(manager.config.get("devicePreference", "auto")),
            )
            Path(out_pcm).write_bytes(pcm16)
            Path(out_meta).write_text(
                json.dumps({"sampleRate": out_sr, "summary": summary, "provider": prov}, ensure_ascii=False),
                encoding="utf-8",
            )
            return 0
        except Exception as exc:
            err_msg = f"{exc}\n{traceback.format_exc(limit=4)}".encode("utf-8", errors="replace").decode("utf-8", errors="replace")
            print(f"[render-once ERROR] {err_msg}", file=sys.stderr, flush=True)
            try:
                Path(out_meta).write_text(json.dumps({"error": err_msg}, ensure_ascii=False), encoding="utf-8")
            except Exception as wexc:
                print(f"[render-once META-WRITE ERROR] {wexc}", file=sys.stderr, flush=True)
            return 1

    LOGS.add("StudioLink", f"Booting IridesStudioLink v{APP_VERSION} on {platform.system()} ({socket.gethostname()})")
    manager = StudioLinkManager(start_bridge_on_init=not args.no_bridge, override_control_port=args.port)
    control_port = int(args.port if args.port is not None else manager.config.get("controlPort", 24861))

    server = ReusableThreadingHTTPServer((args.host, control_port), make_handler(manager))

    def shutdown_clean(*_a: Any) -> None:
        LOGS.add("StudioLink", "Shutting down services...")
        manager.stop_bridge()
        threading.Thread(target=server.shutdown, daemon=True).start()

    atexit.register(manager.stop_bridge)
    try:
        signal.signal(signal.SIGINT, shutdown_clean)
        signal.signal(signal.SIGTERM, shutdown_clean)
    except Exception:
        pass

    LOGS.add("StudioLink", f"Control UI & Cloud Vocal API listening on http://{args.host}:{control_port}")
    LOGS.add("StudioLink", f"Open locally at http://127.0.0.1:{control_port}")
    if manager.gpu_name:
        LOGS.add("StudioLink", f"Detected GPU: {manager.gpu_name} | ONNX Provider: {manager.vocal_engine.active_provider_label(manager.config.get('devicePreference', 'auto'))}")

    try:
        server.serve_forever(poll_interval=0.4)
    except KeyboardInterrupt:
        pass
    finally:
        manager.stop_bridge()
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
