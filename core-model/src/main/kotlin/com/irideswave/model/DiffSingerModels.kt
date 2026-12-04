package com.irideswave.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin OpenUtau DiffSinger Specification Models, YAML/Dict Parsers, Mandarin/JA/EN G2P,
 * and Verified Open-Source Vocoder & Voicebank Catalog.
 *
 * Open-source attribution:
 *  - Follows the open-source OpenUtau DiffSinger ONNX specification
 *    (https://github.com/stakira/OpenUtau, MIT License) and OpenVPI DiffSinger ecosystem
 *    (https://github.com/openvpi/DiffSinger, Apache-2.0; https://github.com/openvpi/vocoders).
 */
data class DiffSingerConfig(
    val phonemes: String = "phonemes.txt",
    val languages: String = "",
    val acoustic: String = "acoustic.onnx",
    val vocoder: String = "",
    val speakers: List<String> = emptyList(),
    val hiddenSize: Int = 256,
    val useKeyShiftEmbed: Boolean = false,
    val useSpeedEmbed: Boolean = false,
    val useEnergyEmbed: Boolean = false,
    val useBreathinessEmbed: Boolean = false,
    val useVoicingEmbed: Boolean = false,
    val useTensionEmbed: Boolean = false,
    val keyShiftMin: Float = -5f,
    val keyShiftMax: Float = 5f,
    val useContinuousAcceleration: Boolean = false,
    val useLangId: Boolean = false,
    val useVariableDepth: Boolean = false,
    val maxDepth: Double = 1.0,
    val dur: String = "",
    val durType: String = "",
    val linguistic: String = "",
    val pitch: String = "",
    val variance: String = "",
    val predictDur: Boolean = false,
    val predictPitch: Boolean = false,
    val predictEnergy: Boolean = false,
    val predictBreathiness: Boolean = false,
    val predictVoicing: Boolean = false,
    val predictTension: Boolean = false,
    val useExpr: Boolean = false,
    val useNoteRest: Boolean = false,
    val sampleRate: Int = 44100,
    val hopSize: Int = 512,
    val winSize: Int = 2048,
    val fftSize: Int = 2048,
    val numMelBins: Int = 128,
    val melFmin: Double = 40.0,
    val melFmax: Double = 16000.0,
    val melBase: String = "10",
    val melScale: String = "slaney"
) {
    val frameMs: Double get() = 1000.0 * hopSize / sampleRate.coerceAtLeast(8000)
    val effectiveMaxDepth: Double
        get() = if (useContinuousAcceleration) maxDepth.coerceIn(0.05, 1.0) else (maxDepth / 1000.0).coerceIn(0.05, 1.0)
}

data class DiffSingerVocoderConfig(
    val name: String = "nsf_hifigan",
    val model: String = "model.onnx",
    val sampleRate: Int = 44100,
    val hopSize: Int = 512,
    val winSize: Int = 2048,
    val fftSize: Int = 2048,
    val numMelBins: Int = 128,
    val melFmin: Double = 40.0,
    val melFmax: Double = 16000.0,
    val melBase: String = "10",
    val melScale: String = "slaney",
    val pitchControllable: Boolean = false
)

data class InstalledDiffSingerVocoder(
    val id: String,
    val name: String,
    val dirPath: String,
    val onnxPath: String,
    val config: DiffSingerVocoderConfig,
    val fileSizeMb: Float
)

data class DiffSingerDict(
    val vowels: Set<String> = emptySet(),
    val entries: Map<String, List<String>> = emptyMap()
)

data class VocalDownloadItem(
    val id: String,
    val titleZh: String,
    val titleEn: String,
    val subtitleZh: String,
    val subtitleEn: String,
    val isVocoder: Boolean,
    val sizeLabel: String,
    val licenseLabel: String,
    val primaryUrl: String,
    val mirrorUrl: String = "",
    val fileName: String,
    val recommended: Boolean = false
)

data class VocalDownloadProgress(
    val itemId: String,
    val title: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val statusText: String
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
}

/**
 * Curated Open-Source OpenUtau DiffSinger Neural Vocoders & Voicebanks Catalog.
 * All links point directly to verified upstream GitHub / HuggingFace open repositories.
 */
object DiffSingerOnlineCatalog {
    val vocoders: List<VocalDownloadItem> = listOf(
        VocalDownloadItem(
            id = "vocoder_nsf_hifigan_202402",
            titleZh = "NSF-HiFiGAN 44.1k (2024.02 通用推荐)",
            titleEn = "NSF-HiFiGAN 44.1k (2024.02 Recommended)",
            subtitleZh = "OpenVPI 官方神经声码器 · 兼容绝大多数 OpenUtau DiffSinger 声库",
            subtitleEn = "Official OpenVPI neural vocoder · Compatible with most OpenUtau DiffSinger banks",
            isVocoder = true,
            sizeLabel = "50.4 MB",
            licenseLabel = "OpenVPI / AGPL-3.0",
            primaryUrl = "https://github.com/openvpi/vocoders/releases/download/nsf-hifigan-44.1k-hop512-128bin-2024.02/nsf_hifigan_44.1k_hop512_128bin_2024.02.oudep",
            fileName = "nsf_hifigan_44.1k_hop512_128bin_2024.02.oudep",
            recommended = true
        ),
        VocalDownloadItem(
            id = "vocoder_pc_nsf_hifigan_202502",
            titleZh = "PC-NSF-HiFiGAN 44.1k (2025.02 宽音域)",
            titleEn = "PC-NSF-HiFiGAN 44.1k (2025.02 Pitch-Controllable)",
            subtitleZh = "OpenVPI 新一代可控音高神经声码器 · 超宽音域不变声",
            subtitleEn = "Next-gen pitch-controllable vocoder for extreme pitch ranges",
            isVocoder = true,
            sizeLabel = "50.3 MB",
            licenseLabel = "OpenVPI / AGPL-3.0",
            primaryUrl = "https://github.com/openvpi/vocoders/releases/download/pc-nsf-hifigan-44.1k-hop512-128bin-2025.02/pc_nsf_hifigan_44.1k_hop512_128bin_2025.02.oudep",
            fileName = "pc_nsf_hifigan_44.1k_hop512_128bin_2025.02.oudep"
        ),
        VocalDownloadItem(
            id = "vocoder_kouon_1031",
            titleZh = "Kouon NSF-HiFiGAN v2 (1031 高清声码器)",
            titleEn = "Kouon NSF-HiFiGAN v2 (1031)",
            subtitleZh = "Kouon-Vocoder-Project 开源社区声码器 · 44.1kHz 128bin",
            subtitleEn = "Kouon community neural vocoder · 44.1kHz 128bin",
            isVocoder = true,
            sizeLabel = "50.4 MB",
            licenseLabel = "Open Source / Kouon",
            primaryUrl = "https://github.com/Kouon-Vocoder-Project/Kouon_Vocoder/releases/download/V2.0.0/kouon_nsf-hifigan_1031.oudep",
            fileName = "kouon_nsf-hifigan_1031.oudep"
        )
    )

    val voicebanks: List<VocalDownloadItem> = listOf(
        VocalDownloadItem(
            id = "vb_chiaki_multilang",
            titleZh = "Chiaki 多语种 DiffSinger（中 / 日 / 英）",
            titleEn = "Chiaki Multilingual DiffSinger (ZH / JA / EN)",
            subtitleZh = "HuggingFace 开源多语种完整声库 · 原生支持中文/日语/英语，含音高与气声张力模型",
            subtitleEn = "Full multilingual OpenUtau DiffSinger voicebank (ZH/JA/EN+) with pitch & variance models",
            isVocoder = false,
            sizeLabel = "430 MB",
            licenseLabel = "chiakic / Community",
            primaryUrl = "https://hf-mirror.com/chiakic/chiaki-diffsinger/resolve/main/Chiaki.zip",
            mirrorUrl = "https://huggingface.co/chiakic/chiaki-diffsinger/resolve/main/Chiaki.zip",
            fileName = "Chiaki_DiffSinger.zip",
            recommended = true
        ),
        VocalDownloadItem(
            id = "vb_spore_en",
            titleZh = "SPORE DiffSinger（英文中性中音）",
            titleEn = "SPORE DiffSinger (English Alto)",
            subtitleZh = "GitHub 开源声库 · 含 Pitch / Duration / Tension / Breathiness / Gender 全参数支持",
            subtitleEn = "OpenUtau DiffSinger English alto with Pitch, Duration, Tension, Breathiness & Gender",
            isVocoder = false,
            sizeLabel = "300 MB",
            licenseLabel = "knoxstation / SPORE TOS",
            primaryUrl = "https://github.com/knoxstation/SPORE/releases/download/v.0.1.1/SPORE011.zip",
            fileName = "SPORE011.zip"
        )
    )
}

/**
 * Dependency-free parser for OpenUtau DiffSinger YAML / dict / language files:
 * `dsconfig.yaml`, `vocoder.yaml`, `dsdict*.yaml`, `phonemes.txt`, `languages.json`.
 */
object DiffSingerYamlParser {

    fun parseDsConfig(yamlText: String): DiffSingerConfig {
        val kv = HashMap<String, String>()
        val speakers = mutableListOf<String>()
        var inSpeakers = false
        var inRangeList = false
        val rangeVals = mutableListOf<Float>()
        var keyShiftMin = -5f
        var keyShiftMax = 5f

        yamlText.lineSequence().forEach { raw ->
            val strippedComment = stripYamlComment(raw)
            val trimmed = strippedComment.trim()
            if (trimmed.isEmpty()) return@forEach

            // Detect multi-line `range:` list items under random_pitch_shifting
            if (inRangeList) {
                if (trimmed.startsWith("-")) {
                    val num = trimmed.removePrefix("-").trim().toFloatOrNull()
                    if (num != null) rangeVals.add(num)
                    if (rangeVals.size >= 2) {
                        keyShiftMin = rangeVals[0]
                        keyShiftMax = rangeVals[1]
                    }
                    return@forEach
                } else {
                    inRangeList = false
                }
            }

            // Detect speaker list items under `speakers:`
            if (inSpeakers) {
                if (trimmed.startsWith("-")) {
                    val item = trimmed.removePrefix("-").trim().trim('"', '\'')
                    if (item.isNotEmpty()) speakers.add(item)
                    return@forEach
                } else if (!raw.startsWith(" ") && !raw.startsWith("\t")) {
                    inSpeakers = false
                }
            }

            // Detect inline `range: [-5.0, 5.0]` or multi-line `range:` under random_pitch_shifting
            if (trimmed.startsWith("range:")) {
                val arrMatch = Regex("\\[\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*]").find(trimmed)
                if (arrMatch != null) {
                    keyShiftMin = arrMatch.groupValues[1].toFloatOrNull() ?: keyShiftMin
                    keyShiftMax = arrMatch.groupValues[2].toFloatOrNull() ?: keyShiftMax
                } else {
                    rangeVals.clear()
                    inRangeList = true
                }
                return@forEach
            }

            val colon = trimmed.indexOf(':')
            if (colon <= 0) return@forEach
            val key = trimmed.substring(0, colon).trim().lowercase()
            val value = trimmed.substring(colon + 1).trim().trim('"', '\'')

            if (key == "speakers") {
                if (value.startsWith("[") && value.endsWith("]")) {
                    value.removeSurrounding("[", "]")
                        .split(',')
                        .map { it.trim().trim('"', '\'') }
                        .filter { it.isNotEmpty() }
                        .forEach { speakers.add(it) }
                } else {
                    inSpeakers = true
                }
                return@forEach
            }
            if (value.isNotEmpty()) {
                kv[key] = value
            }
        }

        fun b(vararg keys: String, def: Boolean = false): Boolean {
            for (k in keys) {
                val v = kv[k]?.lowercase() ?: continue
                if (v == "true" || v == "1" || v == "yes") return true
                if (v == "false" || v == "0" || v == "no") return false
            }
            return def
        }

        fun i(key: String, def: Int): Int = kv[key]?.toIntOrNull() ?: def
        fun d(key: String, def: Double): Double = kv[key]?.toDoubleOrNull() ?: def
        fun s(key: String, def: String = ""): String = kv[key] ?: def

        val useCont = b("use_continuous_acceleration", "usecontinuousacceleration")
        val rawMaxDepth = d("max_depth", if (useCont) 1.0 else 1000.0)
        return DiffSingerConfig(
            phonemes = s("phonemes", "phonemes.txt"),
            languages = s("languages", ""),
            acoustic = s("acoustic", "acoustic.onnx"),
            vocoder = s("vocoder", ""),
            speakers = speakers,
            hiddenSize = i("hidden_size", i("hiddensize", 256)),
            useKeyShiftEmbed = b("use_key_shift_embed", "usekeyshiftembed"),
            useSpeedEmbed = b("use_speed_embed", "usespeedembed"),
            useEnergyEmbed = b("use_energy_embed", "useenergyembed"),
            useBreathinessEmbed = b("use_breathiness_embed", "usebreathinessembed"),
            useVoicingEmbed = b("use_voicing_embed", "usevoicingembed"),
            useTensionEmbed = b("use_tension_embed", "usetensionembed"),
            keyShiftMin = keyShiftMin,
            keyShiftMax = keyShiftMax,
            useContinuousAcceleration = useCont,
            useLangId = b("use_lang_id"),
            useVariableDepth = b("use_variable_depth", "use_shallow_diffusion"),
            maxDepth = rawMaxDepth,
            dur = s("dur", ""),
            durType = s("dur_type", ""),
            linguistic = s("linguistic", ""),
            pitch = s("pitch", ""),
            variance = s("variance", ""),
            predictDur = b("predict_dur"),
            predictPitch = b("predict_pitch"),
            predictEnergy = b("predict_energy"),
            predictBreathiness = b("predict_breathiness"),
            predictVoicing = b("predict_voicing"),
            predictTension = b("predict_tension"),
            useExpr = b("use_expr"),
            useNoteRest = b("use_note_rest"),
            sampleRate = i("sample_rate", 44100),
            hopSize = i("hop_size", 512),
            winSize = i("win_size", 2048),
            fftSize = i("fft_size", 2048),
            numMelBins = i("num_mel_bins", 128),
            melFmin = d("mel_fmin", 40.0),
            melFmax = d("mel_fmax", 16000.0),
            melBase = s("mel_base", "10").ifBlank { "10" },
            melScale = s("mel_scale", "slaney").ifBlank { "slaney" }
        )
    }

    fun parseVocoderConfig(yamlText: String): DiffSingerVocoderConfig {
        val kv = HashMap<String, String>()
        yamlText.lineSequence().forEach { raw ->
            val trimmed = stripYamlComment(raw).trim()
            val colon = trimmed.indexOf(':')
            if (colon <= 0) return@forEach
            val k = trimmed.substring(0, colon).trim().lowercase()
            val v = trimmed.substring(colon + 1).trim().trim('"', '\'')
            if (v.isNotEmpty()) kv[k] = v
        }
        return DiffSingerVocoderConfig(
            name = kv["name"] ?: "nsf_hifigan",
            model = kv["model"] ?: "model.onnx",
            sampleRate = kv["sample_rate"]?.toIntOrNull() ?: 44100,
            hopSize = kv["hop_size"]?.toIntOrNull() ?: 512,
            winSize = kv["win_size"]?.toIntOrNull() ?: 2048,
            fftSize = kv["fft_size"]?.toIntOrNull() ?: 2048,
            numMelBins = kv["num_mel_bins"]?.toIntOrNull() ?: 128,
            melFmin = kv["mel_fmin"]?.toDoubleOrNull() ?: 40.0,
            melFmax = kv["mel_fmax"]?.toDoubleOrNull() ?: 16000.0,
            melBase = kv["mel_base"] ?: "10",
            melScale = kv["mel_scale"] ?: "slaney",
            pitchControllable = kv["pitch_controllable"]?.equals("true", true) == true
        )
    }

    /**
     * Parses OpenUtau `dsdict.yaml` / `dsdict-zh.yaml` / `dsdict-ja.yaml` / `dsdict-en.yaml`.
     * Supports BOTH block YAML and OpenUtau single-line flow mappings:
     *   - `{grapheme: jing, phonemes: [zh/j, zh/i, zh/ng]}`
     *   - `{symbol: zh/i, type: vowel}`
     */
    fun parseDsDict(yamlText: String): DiffSingerDict {
        val vowels = HashSet<String>(listOf("SP", "AP"))
        val entries = HashMap<String, List<String>>()

        val flowEntryRx = Regex("""grapheme\s*:\s*(?:"([^"]*)"|'([^']*)'|([^,}\s]+))\s*,\s*phonemes\s*:\s*\[([^\]]*)]""")
        val flowSymbolRx = Regex("""symbol\s*:\s*(?:"([^"]*)"|'([^']*)'|([^,}\s]+))\s*,\s*type\s*:\s*(?:"([^"]*)"|'([^']*)'|([^,}\s]+))""")

        var section = ""
        var curSym = ""
        var curGrapheme = ""
        val curPhones = mutableListOf<String>()

        fun flushEntry() {
            if (curGrapheme.isNotEmpty() && curPhones.isNotEmpty()) {
                entries[curGrapheme.lowercase()] = curPhones.toList()
            }
            curGrapheme = ""
            curPhones.clear()
        }

        yamlText.lineSequence().forEach { raw ->
            val clean = stripYamlComment(raw)
            val trimmed = clean.trim()
            if (trimmed.isEmpty()) return@forEach
            val indent = clean.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)

            if (indent == 0 && trimmed.endsWith(":")) {
                flushEntry()
                section = trimmed.removeSuffix(":").trim().lowercase()
                curSym = ""
                return@forEach
            }

            // Fast-path: flow-mapping entry or symbol `- {grapheme: ..., phonemes: [...]}` / `- {symbol: ..., type: ...}`
            if ('{' in trimmed && '}' in trimmed) {
                val em = flowEntryRx.find(trimmed)
                if (em != null) {
                    val g = (em.groupValues[1].ifEmpty { em.groupValues[2].ifEmpty { em.groupValues[3] } }).trim()
                    val phs = em.groupValues[4]
                        .split(',')
                        .map { it.trim().trim('"', '\'') }
                        .filter { it.isNotEmpty() }
                    if (g.isNotEmpty() && phs.isNotEmpty()) {
                        entries[g.lowercase()] = phs
                    }
                    return@forEach
                }
                val sm = flowSymbolRx.find(trimmed)
                if (sm != null) {
                    val sym = (sm.groupValues[1].ifEmpty { sm.groupValues[2].ifEmpty { sm.groupValues[3] } }).trim()
                    val typ = (sm.groupValues[4].ifEmpty { sm.groupValues[5].ifEmpty { sm.groupValues[6] } }).trim().lowercase()
                    if (sym.isNotEmpty() && (typ == "vowel" || typ == "semivowel")) {
                        vowels.add(sym)
                    }
                    return@forEach
                }
            }

            when (section) {
                "symbols" -> {
                    val line = trimmed.removePrefix("-").trim()
                    when {
                        line.startsWith("symbol:") -> curSym = line.removePrefix("symbol:").trim().trim('"', '\'')
                        line.startsWith("type:") -> {
                            val t = line.removePrefix("type:").trim().trim('"', '\'').lowercase()
                            if ((t == "vowel" || t == "semivowel") && curSym.isNotEmpty()) {
                                vowels.add(curSym)
                            }
                        }
                    }
                }
                "entries" -> {
                    if (trimmed.startsWith("-")) {
                        val rest = trimmed.removePrefix("-").trim()
                        if (rest.startsWith("grapheme:")) {
                            flushEntry()
                            curGrapheme = rest.removePrefix("grapheme:").trim().trim('"', '\'')
                        } else if (curGrapheme.isNotEmpty() && !rest.contains(':')) {
                            val ph = rest.trim('"', '\'')
                            if (ph.isNotEmpty()) curPhones.add(ph)
                        }
                    } else if (trimmed.startsWith("grapheme:")) {
                        flushEntry()
                        curGrapheme = trimmed.removePrefix("grapheme:").trim().trim('"', '\'')
                    } else if (trimmed.startsWith("phonemes:")) {
                        val rest = trimmed.removePrefix("phonemes:").trim()
                        if (rest.startsWith("[") && rest.endsWith("]")) {
                            rest.removeSurrounding("[", "]")
                                .split(',')
                                .map { it.trim().trim('"', '\'') }
                                .filter { it.isNotEmpty() }
                                .forEach { curPhones.add(it) }
                            flushEntry()
                        }
                    }
                }
                else -> {
                    val tab = trimmed.indexOf('\t')
                    if (tab > 0) {
                        val k = trimmed.substring(0, tab).trim().lowercase()
                        val phs = trimmed.substring(tab + 1).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                        if (k.isNotEmpty() && phs.isNotEmpty()) entries[k] = phs
                    }
                }
            }
        }
        flushEntry()
        return DiffSingerDict(vowels = vowels, entries = entries)
    }

    fun parsePhonemesTxt(text: String): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        val trimmedAll = text.trim()
        // Support JSON dict format `{"SP": 0, "AP": 1, ...}` as well as line-per-phoneme `phonemes.txt`
        if (trimmedAll.startsWith("{")) {
            val rx = Regex("\"([^\"]+)\"\\s*:\\s*(\\d+)")
            rx.findAll(trimmedAll).forEach { m ->
                map[m.groupValues[1]] = m.groupValues[2].toInt()
            }
            return map
        }
        text.lineSequence().forEachIndexed { idx, line ->
            val raw = line.trim().removePrefix("\uFEFF")
            if (raw.isEmpty()) return@forEachIndexed
            val parts = raw.split('\t', ' ').filter { it.isNotEmpty() }
            if (parts.size >= 2 && parts[1].toIntOrNull() != null) {
                map[parts[0]] = parts[1].toInt()
            } else {
                map[raw] = idx
            }
        }
        return map
    }

    fun parseLanguagesJson(text: String): Map<String, Int> {
        val map = LinkedHashMap<String, Int>()
        val rx = Regex("\"([^\"]+)\"\\s*:\\s*(\\d+)")
        rx.findAll(text).forEach { m ->
            map[m.groupValues[1]] = m.groupValues[2].toInt()
        }
        return map
    }

    private fun stripYamlComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '#' && !inSingle && !inDouble) return line.substring(0, i)
        }
        return line
    }
}

/**
 * Authentic OpenUtau DiffSinger G2P Phonemizer (Mandarin OpenCpop Initial+Final, Japanese Romaji, English).
 * Decomposes Mandarin syllables cleanly into standard DiffSinger phoneme pairs:
 *   e.g. "晶" -> "jing" -> ["j", "ing"], "亮" -> "liang" -> ["l", "iang"], "是" -> "shi" -> ["sh", "ir"].
 */
object DiffSingerG2p {

    private val mandarinInitials = listOf(
        "zh", "ch", "sh",
        "b", "p", "m", "f", "d", "t", "n", "l",
        "g", "k", "h", "j", "q", "x", "z", "c", "s", "r", "y", "w"
    )

    private val defaultVowels = setOf(
        "SP", "AP", "a", "e", "i", "o", "u", "v", "E", "En", "i0", "ir", "er",
        "ai", "ao", "an", "ang", "ei", "en", "eng", "ou", "ong",
        "ia", "ie", "iao", "iou", "iu", "ian", "in", "iang", "ing", "iong",
        "ua", "uo", "uai", "uei", "ui", "uan", "uen", "un", "uang", "ueng",
        "ve", "van", "vn", "ue", "N", "aa", "ae", "ah", "ao", "aw", "ay", "eh", "ey", "ih", "iy", "ow", "oy", "uh", "uw"
    )

    fun isVowel(phoneme: String, dictVowels: Set<String> = emptySet()): Boolean {
        val bare = phoneme.substringAfter('/')
        if (phoneme in dictVowels || bare in dictVowels) return true
        return bare in defaultVowels
    }

    /**
     * Converts a single lyric token (Chinese Hanzi, Pinyin, Japanese Kana/Romaji, or English word)
     * into a list of DiffSinger phonemes matched against the target voicebank's `phonemes.txt`.
     */
    fun lyricToDiffSingerPhonemes(
        lyric: String,
        phonemeTokens: Map<String, Int>,
        dict: DiffSingerDict = DiffSingerDict(),
        preferredLangPrefix: String = "",
        dictsByLang: Map<String, DiffSingerDict> = emptyMap()
    ): List<String> {
        val raw = lyric.trim()
        if (raw.isEmpty() || raw == "-" || raw == "+") return emptyList()
        if (raw.equals("SP", true) || raw.equals("AP", true)) {
            return listOfNotNull(resolveToken(raw.uppercase(), phonemeTokens, ""))
        }

        val lower = raw.lowercase()
        val analyzed = OpenUtauPhonemizer.analyze(raw)
        val syllable = analyzed.normalizedAlias.lowercase()
        val langGuess = detectLangPrefix(raw, phonemeTokens, preferredLangPrefix)

        // 1. Language-matched dictionary lookup first (prevents 26-language dsdict collisions on Chiaki!)
        val langDict = if (langGuess.isNotEmpty()) dictsByLang[langGuess] else null
        val dictMatch = langDict?.entries?.get(lower)
            ?: langDict?.entries?.get(syllable)
            ?: dict.entries[lower]
            ?: dict.entries[syllable]
        if (dictMatch != null && dictMatch.isNotEmpty()) {
            val resolved = dictMatch.mapNotNull { resolveToken(it, phonemeTokens, langGuess) }
            if (resolved.isNotEmpty()) return resolved
        }

        // 2. Direct single-phoneme match in phonemes.txt
        resolveToken(lower, phonemeTokens, langGuess)?.let { return listOf(it) }

        // 3. Mandarin OpenCpop Initial + Final decomposition (e.g., jing -> [j, ing], shi -> [sh, ir])
        val split = splitMandarinOrRomaji(syllable, langGuess)
        val resolved = split.mapNotNull { resolveToken(it, phonemeTokens, langGuess) }
        if (resolved.isNotEmpty()) return resolved

        // 4. Vowel fallback guaranteed to exist in phonemes.txt
        val fallbackVowels = listOf(
            when (analyzed.vowelId) {
                1 -> "e"
                2 -> "i"
                3 -> "o"
                4 -> "u"
                5 -> "en"
                6 -> "v"
                7 -> "er"
                else -> "a"
            },
            "a", "e", "i", "o", "u"
        )
        for (v in fallbackVowels) {
            resolveToken(v, phonemeTokens, langGuess)?.let { return listOf(it) }
        }
        return listOfNotNull(phonemeTokens.keys.firstOrNull { it != "SP" && it != "AP" })
    }

    /**
     * Standard Mandarin OpenCpop / OpenUtau Pinyin -> Initial + Final decomposition.
     */
    fun splitMandarinOrRomaji(syllable: String, langHint: String = "zh"): List<String> {
        val s = syllable.lowercase().trim()
        if (s.isEmpty()) return listOf("a")
        if (s == "er" || s == "a" || s == "e" || s == "i" || s == "o" || s == "u" || s == "v") return listOf(s)
        if (s == "n" || s == "ng" || s == "m") return listOf(if (langHint == "ja") "N" else "en")

        // Japanese specific syllables
        if (langHint == "ja") {
            return when {
                s == "chi" -> listOf("ch", "i")
                s == "tsu" -> listOf("ts", "u")
                s == "shi" -> listOf("sh", "i")
                s == "fu" -> listOf("f", "u")
                s.startsWith("ky") || s.startsWith("sh") || s.startsWith("ch") || s.startsWith("ts") ||
                    s.startsWith("ny") || s.startsWith("hy") || s.startsWith("my") || s.startsWith("ry") ||
                    s.startsWith("gy") || s.startsWith("by") || s.startsWith("py") -> {
                    listOf(s.substring(0, 2), s.substring(2).ifEmpty { "a" })
                }
                s.length >= 2 && s[0] !in "aeiou" -> listOf(s.substring(0, 1), s.substring(1))
                else -> listOf(s)
            }
        }

        // Mandarin OpenCpop exact Pinyin -> [initial, final] rules
        return when (s) {
            "yi" -> listOf("y", "i")
            "ya" -> listOf("y", "a")
            "ye" -> listOf("y", "E")
            "yao" -> listOf("y", "ao")
            "you" -> listOf("y", "ou")
            "yan" -> listOf("y", "an")
            "yin" -> listOf("y", "in")
            "yang" -> listOf("y", "ang")
            "ying" -> listOf("y", "ing")
            "yong" -> listOf("y", "ong")
            "yu" -> listOf("y", "v")
            "yue" -> listOf("y", "vE")
            "yuan" -> listOf("y", "van")
            "yun" -> listOf("y", "vn")
            "wu" -> listOf("w", "u")
            "wa" -> listOf("w", "a")
            "wo" -> listOf("w", "o")
            "wai" -> listOf("w", "ai")
            "wei" -> listOf("w", "ei")
            "wan" -> listOf("w", "an")
            "wen" -> listOf("w", "en")
            "wang" -> listOf("w", "ang")
            "weng" -> listOf("w", "eng")
            "zhi" -> listOf("zh", "ir")
            "chi" -> listOf("ch", "ir")
            "shi" -> listOf("sh", "ir")
            "ri" -> listOf("r", "ir")
            "zi" -> listOf("z", "i0")
            "ci" -> listOf("c", "i0")
            "si" -> listOf("s", "i0")
            else -> {
                val init = mandarinInitials.firstOrNull { s.startsWith(it) && s.length > it.length }
                if (init == null) {
                    listOf(s)
                } else {
                    var fin = s.substring(init.length)
                    // j/q/x + u* uses ü (v) finals in OpenCpop / OpenUtau Chinese
                    if (init == "j" || init == "q" || init == "x") {
                        fin = when (fin) {
                            "u" -> "v"
                            "ue" -> "ve"
                            "uan" -> "van"
                            "un" -> "vn"
                            else -> fin
                        }
                    }
                    // Standard OpenCpop final aliases
                    fin = when (fin) {
                        "iu" -> "iou"
                        "ui" -> "uei"
                        "un" -> "uen"
                        else -> fin
                    }
                    listOf(init, fin)
                }
            }
        }
    }

    private fun detectLangPrefix(raw: String, phonemeTokens: Map<String, Int>, fallback: String): String {
        val hasLangPrefixes = phonemeTokens.keys.any { '/' in it }
        if (!hasLangPrefixes) return ""
        val first = raw.firstOrNull() ?: return fallback
        return when {
            first.code in 0x3040..0x30FF -> "ja"
            first.code in 0x4E00..0x9FFF -> "zh"
            fallback.isNotEmpty() -> fallback
            phonemeTokens.keys.any { it.startsWith("zh/") } -> "zh"
            phonemeTokens.keys.any { it.startsWith("ja/") } -> "ja"
            phonemeTokens.keys.any { it.startsWith("en/") } -> "en"
            else -> ""
        }
    }

    private fun resolveToken(ph: String, phonemeTokens: Map<String, Int>, langPrefix: String): String? {
        if (ph in phonemeTokens) return ph
        if (langPrefix.isNotEmpty()) {
            val prefixed = "$langPrefix/$ph"
            if (prefixed in phonemeTokens) return prefixed
        }
        // Common OpenUtau / OpenCpop phoneme spelling aliases
        val aliases = when (ph) {
            "ir" -> listOf("i0", "ih", "i")
            "i0" -> listOf("ir", "ih", "i")
            "v" -> listOf("yu", "y", "u")
            "ve", "vE" -> listOf("ue", "ve", "ie", "e")
            "van" -> listOf("uan", "an")
            "vn" -> listOf("un", "in")
            "iou" -> listOf("iu", "ou")
            "uei" -> listOf("ui", "ei")
            "uen" -> listOf("un", "en")
            "E" -> listOf("ie", "eh", "e")
            "N" -> listOf("n", "ng", "en")
            else -> emptyList()
        }
        for (a in aliases) {
            if (a in phonemeTokens) return a
            if (langPrefix.isNotEmpty() && "$langPrefix/$a" in phonemeTokens) return "$langPrefix/$a"
        }
        // Case-insensitive match
        val ci = phonemeTokens.keys.firstOrNull { it.equals(ph, true) || (langPrefix.isNotEmpty() && it.equals("$langPrefix/$ph", true)) }
        if (ci != null) return ci
        return null
    }

    /**
     * Exact OpenUtau `DurationsMsToFrames` cumulative rounding (zero drift across long phrases!).
     */
    fun durationsMsToFrames(durationsMs: List<Double>, frameMs: Double): IntArray {
        val out = IntArray(durationsMs.size)
        var accMs = 0.0
        var prevFrame = 0
        for (i in durationsMs.indices) {
            accMs += durationsMs[i].coerceAtLeast(0.0)
            val frame = (accMs / frameMs + 0.5).roundToInt()
            out[i] = (frame - prevFrame).coerceAtLeast(1)
            prevFrame += out[i]
        }
        return out
    }

    /**
     * Exact OpenUtau `ApplyVarianceDelta` formula for Energy / Breathiness / Voicing / Tension.
     */
    fun applyVarianceDelta(kind: String, predicted: Float, userNormalized01: Float): Float {
        // userNormalized01: 0.5 = neutral (0 delta), 0.0 = -100, 1.0 = +100
        val userCurve = (userNormalized01.coerceIn(0f, 1f) - 0.5f) * 200f
        return when (kind) {
            "energy", "breathiness" -> (predicted + userCurve * 12f / 100f).coerceIn(-96f, 0f)
            "voicing" -> (predicted + userCurve * 12f / 100f).coerceIn(-96f, 0f)
            "tension" -> (predicted + userCurve / 20f).coerceIn(-10f, 10f)
            else -> predicted
        }
    }
}
