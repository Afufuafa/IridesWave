package com.irideswave.model

/**
 * Unified Synthesizer Preset Catalog (79 hand-audited presets across 8 categories)
 * AND Real Multi-Sampled SoundFont2 Instrument Catalog (76 curated GeneralUser GS v2.0.3 real instruments).
 */

enum class SynthPresetCategory {
    WAVETABLE,
    KEYS,
    GUITAR_PLUCK,
    ORCHESTRA,
    WORLD,
    BASS_808,
    FM_PAD,
    DRUMS
}

data class SynthPresetSpec(
    val id: String,
    val category: SynthPresetCategory,
    val zhName: String,
    val enName: String,
    val enginePluginId: String,
    val enginePresetIndex: Int,
    val accentHex: Long,
    val customWavetableParams: List<ParameterModel>? = null
) {
    fun displayName(lang: AppLanguage): String = if (lang == AppLanguage.ZH_CN) zhName else enName
}

object SynthPresetCatalog {

    private fun wtParams(
        presetIdx: Int,
        table: Float,
        morph: Float,
        unison: Float,
        detune: Float,
        cutoff: Float,
        res: Float,
        envCut: Float,
        attack: Float,
        release: Float,
        lfoRate: Float,
        lfoMorph: Float,
        chorus: Float,
        osc1Level: Float = 0.85f,
        osc2Table: Float = 1f,
        osc2Morph: Float = 0.30f,
        osc2Semi: Float = 0f,
        osc2Level: Float = 0.35f,
        subLevel: Float = 0.25f,
        filterMode: Float = 0f,
        ampDecay: Float = 0.32f,
        ampSustain: Float = 0.72f,
        modAttack: Float = 0.02f,
        modDecay: Float = 0.28f,
        modSustain: Float = 0.20f,
        modRelease: Float = 0.22f,
        lfoCutoff: Float = 0.08f,
        master: Float = 0.78f,
        warp: Float = 0f,
        noise: Float = 0f,
        filterDrive: Float = 0f,
        glide: Float = 0f,
        lfoShape: Float = 0f,
        lfoPitch: Float = 0f,
        unisonWidth: Float = 0.75f,
        voiceMode: Float = 0f
    ): List<ParameterModel> = listOf(
        ParameterModel(0, "OSC1 Table", "OSC1", 0f, 9f, table),
        ParameterModel(1, "OSC1 Morph", "OSC1", 0f, 1f, morph, "%"),
        ParameterModel(2, "Unison", "OSC1", 1f, 7f, unison, "v"),
        ParameterModel(3, "Detune", "OSC1", 0f, 1f, detune, "%"),
        ParameterModel(4, "OSC1 Level", "OSC1", 0f, 1f, osc1Level, "%"),
        ParameterModel(5, "OSC2 Table", "OSC2", 0f, 9f, osc2Table),
        ParameterModel(6, "OSC2 Morph", "OSC2", 0f, 1f, osc2Morph, "%"),
        ParameterModel(7, "OSC2 Semi", "OSC2", -24f, 24f, osc2Semi, "st"),
        ParameterModel(8, "OSC2 Level", "OSC2", 0f, 1f, osc2Level, "%"),
        ParameterModel(9, "Sub Level", "OSC", 0f, 1f, subLevel, "%"),
        ParameterModel(10, "Filter Mode", "Filter", 0f, 2f, filterMode, ""),
        ParameterModel(11, "Cutoff", "Filter", 0f, 1f, cutoff, "Hz"),
        ParameterModel(12, "Resonance", "Filter", 0f, 1f, res, "%"),
        ParameterModel(13, "Env -> Cut", "Filter", -1f, 1f, envCut, "%"),
        ParameterModel(14, "Attack", "Env1", 0f, 1f, attack, "s"),
        ParameterModel(15, "Amp Decay", "Env1", 0f, 1f, ampDecay, "s"),
        ParameterModel(16, "Amp Sustain", "Env1", 0f, 1f, ampSustain, "%"),
        ParameterModel(17, "Release", "Env1", 0f, 1f, release, "s"),
        ParameterModel(18, "Mod Attack", "Env2", 0f, 1f, modAttack, "s"),
        ParameterModel(19, "Mod Decay", "Env2", 0f, 1f, modDecay, "s"),
        ParameterModel(20, "Mod Sustain", "Env2", 0f, 1f, modSustain, "%"),
        ParameterModel(21, "Mod Release", "Env2", 0f, 1f, modRelease, "s"),
        ParameterModel(22, "LFO Rate", "LFO1", 0f, 1f, lfoRate, "Hz"),
        ParameterModel(23, "LFO -> Morph", "LFO1", 0f, 1f, lfoMorph, "%"),
        ParameterModel(24, "LFO -> Cutoff", "LFO1", 0f, 1f, lfoCutoff, "%"),
        ParameterModel(25, "Chorus", "FX", 0f, 1f, chorus, "%"),
        ParameterModel(26, "Master", "Global", 0f, 1f, master, "%"),
        ParameterModel(27, "Preset", "Global", 0f, 9f, presetIdx.coerceIn(0, 9).toFloat()),
        ParameterModel(28, "OSC1 Warp", "OSC1", 0f, 1f, warp, "%"),
        ParameterModel(29, "Noise", "OSC", 0f, 1f, noise, "%"),
        ParameterModel(30, "Filter Drive", "Filter", 0f, 1f, filterDrive, "%"),
        ParameterModel(31, "Glide", "Global", 0f, 1f, glide, "s"),
        ParameterModel(32, "LFO Shape", "LFO1", 0f, 3f, lfoShape, ""),
        ParameterModel(33, "LFO -> Pitch", "LFO1", 0f, 1f, lfoPitch, "%"),
        ParameterModel(34, "Unison Width", "OSC1", 0f, 1f, unisonWidth, "%"),
        ParameterModel(35, "Voice Mode", "Global", 0f, 1f, voiceMode, "")
    )

    /**
     * Re-shapes one of DemoProjectFactory's built-in instrument snapshots into a new studio
     * variation. Starting from the authoritative factory parameter list keeps every parameter
     * id, name and legal range in lock-step with the engine; the overrides only change values.
     */
    private fun tunedBuiltin(
        base: List<ParameterModel>,
        vararg overrides: Pair<Int, Float>
    ): List<ParameterModel> {
        val byId = overrides.toMap()
        return base.map { param ->
            val value = byId[param.id]
            if (value == null) param else param.copy(value = value.coerceIn(param.minValue, param.maxValue))
        }
    }

    val allPresets: List<SynthPresetSpec> = listOf(
        // ---- 1. WAVETABLE SYNTH (22 audited presets: 14 core + 8 studio expansion) ----
        SynthPresetSpec(
            id = "wt_init_saw", category = SynthPresetCategory.WAVETABLE,
            zhName = "原始锯齿波", enName = "Init Saw",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 0,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(0, 0f, 0.50f, 1f, 0.00f, 0.80f, 0.14f, 0.22f, 0.01f, 0.20f, 0.20f, 0.00f, 0.00f)
        ),
        SynthPresetSpec(
            id = "wt_supersaw", category = SynthPresetCategory.WAVETABLE,
            zhName = "极光超锯齿主音", enName = "Irides Supersaw",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 1,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(1, 1f, 0.75f, 7f, 0.36f, 0.74f, 0.26f, 0.38f, 0.02f, 0.28f, 0.28f, 0.20f, 0.34f)
        ),
        SynthPresetSpec(
            id = "wt_analog_sub", category = SynthPresetCategory.WAVETABLE,
            zhName = "模拟深沉低音", enName = "Analog Sub Bass",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 2,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(2, 1f, 0.24f, 2f, 0.10f, 0.30f, 0.28f, 0.48f, 0.01f, 0.18f, 0.15f, 0.08f, 0.04f)
        ),
        SynthPresetSpec(
            id = "wt_formant_pad", category = SynthPresetCategory.WAVETABLE,
            zhName = "共振梦幻铺底", enName = "Formant Dream Pad",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 3,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(3, 3f, 0.42f, 5f, 0.30f, 0.56f, 0.22f, 0.25f, 0.44f, 0.54f, 0.18f, 0.46f, 0.48f)
        ),
        SynthPresetSpec(
            id = "wt_glass_pluck", category = SynthPresetCategory.WAVETABLE,
            zhName = "琉璃晶体拨弦", enName = "Glass Pluck",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 4,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(4, 4f, 0.72f, 3f, 0.18f, 0.42f, 0.25f, 0.68f, 0.005f, 0.24f, 0.34f, 0.14f, 0.28f)
        ),
        SynthPresetSpec(
            id = "wt_future_chord", category = SynthPresetCategory.WAVETABLE,
            zhName = "未来贝斯和弦", enName = "Future Bass Chord",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 1,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(1, 1f, 0.62f, 7f, 0.44f, 0.36f, 0.34f, 0.74f, 0.04f, 0.34f, 0.26f, 0.30f, 0.40f)
        ),
        SynthPresetSpec(
            id = "wt_acid_lead", category = SynthPresetCategory.WAVETABLE,
            zhName = "酸性电音主音", enName = "Acid Electro Lead",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 1,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(1, 2f, 0.84f, 3f, 0.22f, 0.48f, 0.62f, 0.78f, 0.008f, 0.16f, 0.38f, 0.24f, 0.16f)
        ),
        SynthPresetSpec(
            id = "wt_lofi_keys", category = SynthPresetCategory.WAVETABLE,
            zhName = "温暖 Lo-Fi 合成键", enName = "Warm Lo-Fi Keys",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 0,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(0, 0f, 0.32f, 3f, 0.26f, 0.44f, 0.14f, 0.22f, 0.02f, 0.42f, 0.14f, 0.28f, 0.36f)
        ),
        SynthPresetSpec(
            id = "wt_hypersaw_festival", category = SynthPresetCategory.WAVETABLE,
            zhName = "超锯齿音乐节主音", enName = "HyperSaw Festival Lead",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 5,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 5, table = 5f, morph = 0.65f, unison = 7f, detune = 0.48f,
                cutoff = 0.80f, res = 0.24f, envCut = 0.38f, attack = 0.015f, release = 0.30f,
                lfoRate = 0.32f, lfoMorph = 0.22f, chorus = 0.44f,
                osc2Table = 5f, osc2Semi = 12f, osc2Level = 0.32f, subLevel = 0.30f,
                warp = 0.42f, noise = 0.06f, filterDrive = 0.28f, unisonWidth = 0.95f
            )
        ),
        SynthPresetSpec(
            id = "wt_acid_303_squelch", category = SynthPresetCategory.WAVETABLE,
            zhName = "酸性 303 尖啸", enName = "Acid 303 Squelch",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 6,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 6, table = 6f, morph = 0.78f, unison = 1f, detune = 0.08f,
                cutoff = 0.28f, res = 0.78f, envCut = 0.86f, attack = 0.005f, release = 0.14f,
                lfoRate = 0.44f, lfoMorph = 0.20f, chorus = 0.12f,
                osc2Level = 0.15f, subLevel = 0.42f, ampDecay = 0.24f, ampSustain = 0.40f,
                modDecay = 0.20f, modSustain = 0.05f,
                warp = 0.55f, filterDrive = 0.72f, glide = 0.28f, lfoShape = 1f,
                unisonWidth = 0.35f, voiceMode = 1f
            )
        ),
        SynthPresetSpec(
            id = "wt_ethereal_vocal_choir", category = SynthPresetCategory.WAVETABLE,
            zhName = "空灵人声合唱", enName = "Ethereal Vocal Choir",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 7,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 7, table = 7f, morph = 0.44f, unison = 5f, detune = 0.34f,
                cutoff = 0.58f, res = 0.20f, envCut = 0.24f, attack = 0.48f, release = 0.62f,
                lfoRate = 0.22f, lfoMorph = 0.42f, chorus = 0.58f,
                osc2Table = 3f, osc2Morph = 0.52f, osc2Level = 0.42f, subLevel = 0.18f,
                lfoCutoff = 0.14f, noise = 0.08f, lfoPitch = 0.08f, unisonWidth = 0.92f
            )
        ),
        SynthPresetSpec(
            id = "wt_metallic_bell_arp", category = SynthPresetCategory.WAVETABLE,
            zhName = "金属钟琴琶音", enName = "Metallic Bell Arp",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 8,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 8, table = 8f, morph = 0.52f, unison = 3f, detune = 0.16f,
                cutoff = 0.76f, res = 0.28f, envCut = 0.56f, attack = 0.004f, release = 0.45f,
                lfoRate = 0.36f, lfoMorph = 0.22f, chorus = 0.34f,
                osc2Table = 4f, osc2Semi = 12f, osc2Level = 0.40f, subLevel = 0.08f,
                ampDecay = 0.38f, ampSustain = 0.08f, lfoCutoff = 0.24f,
                warp = 0.36f, lfoShape = 2f, unisonWidth = 0.80f
            )
        ),
        SynthPresetSpec(
            id = "wt_glide_mono_lead", category = SynthPresetCategory.WAVETABLE,
            zhName = "滑音单音主奏", enName = "Glide Mono Lead",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 9,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 9, table = 5f, morph = 0.56f, unison = 3f, detune = 0.20f,
                cutoff = 0.68f, res = 0.34f, envCut = 0.44f, attack = 0.01f, release = 0.22f,
                lfoRate = 0.48f, lfoMorph = 0.12f, chorus = 0.26f,
                osc2Table = 6f, osc2Semi = -12f, osc2Level = 0.28f, subLevel = 0.30f,
                warp = 0.32f, filterDrive = 0.38f, glide = 0.42f, lfoShape = 0f,
                lfoPitch = 0.14f, unisonWidth = 0.60f, voiceMode = 1f
            )
        ),
        SynthPresetSpec(
            id = "wt_gospel_drawbar_organ", category = SynthPresetCategory.WAVETABLE,
            zhName = "福音拉杆风琴", enName = "Gospel Drawbar Organ",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 9,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 9, table = 9f, morph = 0.58f, unison = 3f, detune = 0.14f,
                cutoff = 0.70f, res = 0.18f, envCut = 0.12f, attack = 0.01f, release = 0.12f,
                lfoRate = 0.54f, lfoMorph = 0.16f, chorus = 0.52f,
                osc2Table = 9f, osc2Morph = 0.66f, osc2Semi = 12f, osc2Level = 0.38f, subLevel = 0.20f,
                ampSustain = 0.95f, filterDrive = 0.24f, unisonWidth = 0.82f
            )
        ),
        SynthPresetSpec(
            id = "wt_synthwave_brass_stab", category = SynthPresetCategory.WAVETABLE,
            zhName = "合成器铜管切音", enName = "Synthwave Brass Stab",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 5,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 5, table = 5f, morph = 0.52f, unison = 5f, detune = 0.24f,
                cutoff = 0.42f, res = 0.22f, envCut = 0.62f, attack = 0.03f, release = 0.26f,
                lfoRate = 0.28f, lfoMorph = 0.06f, chorus = 0.28f,
                osc2Table = 1f, osc2Morph = 0.60f, osc2Semi = -12f, osc2Level = 0.30f, subLevel = 0.30f,
                ampDecay = 0.24f, ampSustain = 0.70f, modDecay = 0.22f, modSustain = 0.12f,
                modRelease = 0.20f, lfoCutoff = 0.06f,
                warp = 0.22f, noise = 0.03f, filterDrive = 0.34f, glide = 0.05f, lfoShape = 1f,
                lfoPitch = 0.03f, unisonWidth = 0.86f, voiceMode = 0f
            )
        ),
        SynthPresetSpec(
            id = "wt_future_bass_supersaw_chord", category = SynthPresetCategory.WAVETABLE,
            zhName = "未来贝斯宽广和弦", enName = "Future Bass Supersaw Chord",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 5,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 5, table = 5f, morph = 0.72f, unison = 7f, detune = 0.46f,
                cutoff = 0.62f, res = 0.26f, envCut = 0.52f, attack = 0.05f, release = 0.48f,
                lfoRate = 0.24f, lfoMorph = 0.26f, chorus = 0.56f, osc1Level = 0.90f,
                osc2Table = 5f, osc2Morph = 0.64f, osc2Semi = 12f, osc2Level = 0.42f, subLevel = 0.26f,
                ampDecay = 0.42f, ampSustain = 0.80f, modAttack = 0.04f, modDecay = 0.36f,
                modSustain = 0.24f, modRelease = 0.36f, lfoCutoff = 0.10f,
                warp = 0.28f, noise = 0.04f, filterDrive = 0.22f, lfoShape = 0f,
                lfoPitch = 0.04f, unisonWidth = 0.97f, voiceMode = 0f
            )
        ),
        SynthPresetSpec(
            id = "wt_lofi_tape_keys", category = SynthPresetCategory.WAVETABLE,
            zhName = "磁带 Lo-Fi 键盘", enName = "Lo-Fi Tape Keys",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 9,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 9, table = 9f, morph = 0.42f, unison = 3f, detune = 0.26f,
                cutoff = 0.42f, res = 0.12f, envCut = 0.20f, attack = 0.025f, release = 0.40f,
                lfoRate = 0.34f, lfoMorph = 0.22f, chorus = 0.46f, osc1Level = 0.84f,
                osc2Table = 9f, osc2Morph = 0.66f, osc2Semi = -12f, osc2Level = 0.22f, subLevel = 0.28f,
                ampDecay = 0.40f, ampSustain = 0.62f, modAttack = 0.05f, modDecay = 0.34f,
                modSustain = 0.24f, modRelease = 0.32f, lfoCutoff = 0.12f,
                warp = 0.32f, noise = 0.12f, filterDrive = 0.38f, lfoShape = 0f,
                lfoPitch = 0.10f, unisonWidth = 0.68f, voiceMode = 0f
            )
        ),
        SynthPresetSpec(
            id = "wt_cyberpunk_reese_growl", category = SynthPresetCategory.WAVETABLE,
            zhName = "赛博里斯怒吼", enName = "Cyberpunk Reese Growl",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 5,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 5, table = 5f, morph = 0.86f, unison = 5f, detune = 0.38f,
                cutoff = 0.34f, res = 0.40f, envCut = 0.48f, attack = 0.008f, release = 0.22f,
                lfoRate = 0.40f, lfoMorph = 0.22f, chorus = 0.10f, osc1Level = 0.88f,
                osc2Table = 5f, osc2Morph = 0.70f, osc2Semi = -12f, osc2Level = 0.44f, subLevel = 0.52f,
                ampDecay = 0.28f, ampSustain = 0.74f, modDecay = 0.26f, modSustain = 0.18f,
                modRelease = 0.20f, lfoCutoff = 0.18f,
                warp = 0.78f, noise = 0.03f, filterDrive = 0.74f, glide = 0.22f, lfoShape = 1f,
                lfoPitch = 0.05f, unisonWidth = 0.42f, voiceMode = 1f
            )
        ),
        SynthPresetSpec(
            id = "wt_ambient_glass_shimmer", category = SynthPresetCategory.WAVETABLE,
            zhName = "空灵琉璃微光铺底", enName = "Ambient Glass Shimmer Pad",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 7,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 7, table = 7f, morph = 0.38f, unison = 7f, detune = 0.30f,
                cutoff = 0.62f, res = 0.20f, envCut = 0.18f, attack = 0.54f, release = 0.80f,
                lfoRate = 0.14f, lfoMorph = 0.34f, chorus = 0.66f, osc1Level = 0.82f,
                osc2Table = 4f, osc2Morph = 0.62f, osc2Semi = 12f, osc2Level = 0.36f, subLevel = 0.14f,
                ampDecay = 0.55f, ampSustain = 0.88f, modAttack = 0.42f, modDecay = 0.58f,
                modSustain = 0.50f, modRelease = 0.68f, lfoCutoff = 0.12f,
                warp = 0.12f, noise = 0.10f, filterDrive = 0.06f, lfoShape = 0f,
                lfoPitch = 0.06f, unisonWidth = 0.96f, voiceMode = 0f
            )
        ),
        SynthPresetSpec(
            id = "wt_plucked_bell_mallet", category = SynthPresetCategory.WAVETABLE,
            zhName = "金属钟琴拨击", enName = "Plucked Bell Mallet",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 8,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 8, table = 8f, morph = 0.36f, unison = 3f, detune = 0.12f,
                cutoff = 0.72f, res = 0.28f, envCut = 0.60f, attack = 0.003f, release = 0.40f,
                lfoRate = 0.36f, lfoMorph = 0.10f, chorus = 0.30f, osc1Level = 0.88f,
                osc2Table = 4f, osc2Morph = 0.66f, osc2Semi = 12f, osc2Level = 0.32f, subLevel = 0.05f,
                ampDecay = 0.46f, ampSustain = 0.04f, modAttack = 0.002f, modDecay = 0.30f,
                modSustain = 0f, modRelease = 0.30f, lfoCutoff = 0.20f,
                warp = 0.20f, noise = 0.02f, filterDrive = 0.12f, lfoShape = 2f,
                unisonWidth = 0.78f
            )
        ),
        SynthPresetSpec(
            id = "wt_deep_house_organ_bass", category = SynthPresetCategory.WAVETABLE,
            zhName = "深房风琴贝斯", enName = "Deep House Organ Bass",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 9,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 9, table = 9f, morph = 0.50f, unison = 2f, detune = 0.08f,
                cutoff = 0.36f, res = 0.24f, envCut = 0.30f, attack = 0.006f, release = 0.16f,
                lfoRate = 0.40f, lfoMorph = 0.06f, chorus = 0.24f, osc1Level = 0.88f,
                osc2Table = 9f, osc2Morph = 0.70f, osc2Semi = -12f, osc2Level = 0.30f, subLevel = 0.58f,
                ampDecay = 0.26f, ampSustain = 0.58f, modDecay = 0.22f, modSustain = 0.10f,
                modRelease = 0.16f, lfoCutoff = 0.05f,
                warp = 0.06f, filterDrive = 0.34f, glide = 0.08f, unisonWidth = 0.34f, voiceMode = 1f
            )
        ),
        SynthPresetSpec(
            id = "wt_sh_scifi_arpeggio", category = SynthPresetCategory.WAVETABLE,
            zhName = "S&H 科幻琶音", enName = "S&H Sci-Fi Arpeggio",
            enginePluginId = DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID, enginePresetIndex = 6,
            accentHex = 0xFF879ED1L,
            customWavetableParams = wtParams(
                presetIdx = 6, table = 6f, morph = 0.58f, unison = 3f, detune = 0.22f,
                cutoff = 0.50f, res = 0.44f, envCut = 0.52f, attack = 0.004f, release = 0.28f,
                lfoRate = 0.62f, lfoMorph = 0.50f, chorus = 0.42f, osc1Level = 0.86f,
                osc2Table = 8f, osc2Morph = 0.42f, osc2Semi = 12f, osc2Level = 0.30f, subLevel = 0.16f,
                ampDecay = 0.28f, ampSustain = 0.42f, modDecay = 0.26f, modSustain = 0.18f,
                modRelease = 0.24f, lfoCutoff = 0.46f,
                warp = 0.46f, noise = 0.06f, filterDrive = 0.30f, glide = 0.06f, lfoShape = 3f,
                lfoPitch = 0.42f, unisonWidth = 0.84f
            )
        ),

        // ---- 2. SYNTH KEYS & ORGAN (12 audited presets: 8 core + 4 studio expansion) ----
        SynthPresetSpec(
            id = "keys_modal_grand", category = SynthPresetCategory.KEYS,
            zhName = "物理建模三角钢", enName = "Modal Concert Grand",
            enginePluginId = DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFCBB590L
        ),
        SynthPresetSpec(
            id = "keys_felt_upright", category = SynthPresetCategory.KEYS,
            zhName = "毛毡立式钢琴", enName = "Felt Upright Piano",
            enginePluginId = DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFCBB590L
        ),
        SynthPresetSpec(
            id = "keys_bright_stage", category = SynthPresetCategory.KEYS,
            zhName = "明亮舞台钢琴", enName = "Bright Stage Piano",
            enginePluginId = DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFCBB590L
        ),
        SynthPresetSpec(
            id = "keys_intimate_felt_piano", category = SynthPresetCategory.KEYS,
            zhName = "私语毛毡钢琴", enName = "Intimate Felt Piano",
            enginePluginId = DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFCBB590L,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultPianoParams(1),
                1 to 0.28f, 2 to 0.20f, 3 to 0.52f, 4 to 0.50f, 5 to 0.58f
            )
        ),
        SynthPresetSpec(
            id = "keys_sparkling_stage_grand", category = SynthPresetCategory.KEYS,
            zhName = "闪耀舞台三角钢", enName = "Sparkling Stage Grand",
            enginePluginId = DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFCBB590L,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultPianoParams(4),
                1 to 0.94f, 2 to 0.62f, 3 to 0.58f, 4 to 0.40f, 5 to 0.82f
            )
        ),
        SynthPresetSpec(
            id = "keys_warm_rhodes", category = SynthPresetCategory.KEYS,
            zhName = "温暖罗兹电钢", enName = "Warm Rhodes EP",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFD4A76AL
        ),
        SynthPresetSpec(
            id = "keys_wurli_reed", category = SynthPresetCategory.KEYS,
            zhName = "簧片复古电钢", enName = "Wurlitzer Reed EP",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFD4A76AL
        ),
        SynthPresetSpec(
            id = "keys_dx_crystal", category = SynthPresetCategory.KEYS,
            zhName = "水晶 FM 电钢", enName = "DX Crystal FM EP",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFD4A76AL
        ),
        SynthPresetSpec(
            id = "keys_jazz_organ", category = SynthPresetCategory.KEYS,
            zhName = "爵士拉杆风琴", enName = "Jazz Drawbar Organ",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFD4A76AL
        ),
        SynthPresetSpec(
            id = "keys_pipe_organ", category = SynthPresetCategory.KEYS,
            zhName = "教堂管风琴", enName = "Cathedral Pipe Organ",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFD4A76AL
        ),
        SynthPresetSpec(
            id = "keys_dreamy_chorus_rhodes", category = SynthPresetCategory.KEYS,
            zhName = "梦幻合唱罗兹", enName = "Dreamy Chorus Rhodes",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFD4A76AL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultVintageKeysParams(0),
                1 to 0.66f, 2 to 0.16f, 3 to 0.30f, 4 to 0.52f, 5 to 0.56f
            )
        ),
        SynthPresetSpec(
            id = "keys_neo_soul_wurli", category = SynthPresetCategory.KEYS,
            zhName = "新灵魂 Wurli 电钢", enName = "Neo-Soul Wurli",
            enginePluginId = DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFD4A76AL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultVintageKeysParams(1),
                1 to 0.50f, 2 to 0.60f, 3 to 0.46f, 4 to 0.42f, 5 to 0.46f
            )
        ),

        // ---- 3. GUITAR & PLUCKED WAVEGUIDE (6 audited presets: 5 core + 1 studio expansion) ----
        SynthPresetSpec(
            id = "gtr_steel_folk", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "波导钢弦民谣", enName = "Steel Folk Pluck",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFC99B84L
        ),
        SynthPresetSpec(
            id = "gtr_nylon_classic", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "波导尼龙古典", enName = "Nylon Classic Pluck",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFC99B84L
        ),
        SynthPresetSpec(
            id = "gtr_clean_electric", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "波导清音电吉他", enName = "Clean Electric Pluck",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFC99B84L
        ),
        SynthPresetSpec(
            id = "gtr_jazz_hollow", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "波导爵士空心", enName = "Jazz Hollowbody",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFC99B84L
        ),
        SynthPresetSpec(
            id = "gtr_finger_bass", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "波导指弹贝斯", enName = "Fingered Pluck Bass",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFC99B84L
        ),
        SynthPresetSpec(
            id = "gtr_nylon_bossanova", category = SynthPresetCategory.GUITAR_PLUCK,
            zhName = "尼龙波萨诺瓦吉他", enName = "Nylon Bossanova Guitar",
            enginePluginId = DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFC99B84L,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultGuitarParams(1),
                1 to 0.50f, 2 to 0.40f, 3 to 0.58f, 4 to 0.66f, 5 to 0.66f
            )
        ),

        // ---- 4. SYNTH ORCHESTRA (8 audited presets: 6 core + 2 studio expansion) ----
        SynthPresetSpec(
            id = "orch_strings", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成宏大弦乐", enName = "Grand Synth Strings",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_cello", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成独奏大提琴", enName = "Solo Synth Cello",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_horn", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成温暖圆号", enName = "Warm French Horn",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_brass", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成交响铜管", enName = "Brass Fanfare",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_pizz", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成弦乐拨奏", enName = "Strings Pizzicato",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_flute", category = SynthPresetCategory.ORCHESTRA,
            zhName = "合成音乐会长笛", enName = "Synth Concert Flute",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 5, accentHex = 0xFF88A89BL
        ),
        SynthPresetSpec(
            id = "orch_cinematic_brass_swell", category = SynthPresetCategory.ORCHESTRA,
            zhName = "电影铜管渐强", enName = "Cinematic Brass Swell",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFF88A89BL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultOrchestraParams(3),
                1 to 0.48f, 2 to 0.60f, 3 to 0.74f, 4 to 0.28f, 5 to 0.84f
            )
        ),
        SynthPresetSpec(
            id = "orch_chamber_pizzicato", category = SynthPresetCategory.ORCHESTRA,
            zhName = "室内乐弦乐拨奏", enName = "Chamber Pizzicato",
            enginePluginId = DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFF88A89BL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultOrchestraParams(4),
                2 to 0.20f, 3 to 0.66f, 4 to 0.03f, 5 to 0.44f
            )
        ),

        // ---- 5. WORLD & FOLK PHYSICAL MODELING (6 audited presets: 5 core + 1 studio expansion) ----
        SynthPresetSpec(
            id = "world_guzheng", category = SynthPresetCategory.WORLD,
            zhName = "建模古筝", enName = "Guzheng Model",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFF7FA68EL
        ),
        SynthPresetSpec(
            id = "world_pipa", category = SynthPresetCategory.WORLD,
            zhName = "建模琵琶", enName = "Pipa Model",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFF7FA68EL
        ),
        SynthPresetSpec(
            id = "world_dizi", category = SynthPresetCategory.WORLD,
            zhName = "建模竹笛", enName = "Bamboo Dizi",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFF7FA68EL
        ),
        SynthPresetSpec(
            id = "world_erhu", category = SynthPresetCategory.WORLD,
            zhName = "建模二胡", enName = "Bowed Erhu",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFF7FA68EL
        ),
        SynthPresetSpec(
            id = "world_kalimba", category = SynthPresetCategory.WORLD,
            zhName = "建模马林巴/卡林巴", enName = "Marimba & Kalimba",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFF7FA68EL
        ),
        SynthPresetSpec(
            id = "world_bamboo_shakuhachi", category = SynthPresetCategory.WORLD,
            zhName = "竹韵尺八微风", enName = "Bamboo Shakuhachi Breeze",
            enginePluginId = DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFF7FA68EL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultWorldEthnicParams(2),
                1 to 0.58f, 2 to 0.70f, 3 to 0.46f, 4 to 0.62f, 5 to 0.62f
            )
        ),

        // ---- 6. 808 & SUB BASS (8 audited presets: 5 core + 3 studio expansion) ----
        SynthPresetSpec(
            id = "sub_trap_808", category = SynthPresetCategory.BASS_808,
            zhName = "陷阱重击 808", enName = "Trap 808 Boom",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFB87E8EL
        ),
        SynthPresetSpec(
            id = "sub_sat_808", category = SynthPresetCategory.BASS_808,
            zhName = "饱和过载 808", enName = "Saturated 808",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFB87E8EL
        ),
        SynthPresetSpec(
            id = "sub_pure_deep", category = SynthPresetCategory.BASS_808,
            zhName = "深潜纯净 Sub", enName = "Pure Deep Sub",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFB87E8EL
        ),
        SynthPresetSpec(
            id = "sub_reese", category = SynthPresetCategory.BASS_808,
            zhName = "Reese 失谐贝斯", enName = "Reese Detune Bass",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFB87E8EL
        ),
        SynthPresetSpec(
            id = "sub_acid_303", category = SynthPresetCategory.BASS_808,
            zhName = "酸性 303 低音", enName = "Acid 303 Squelch",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFB87E8EL
        ),
        SynthPresetSpec(
            id = "sub_uk_drill_sliding_808", category = SynthPresetCategory.BASS_808,
            zhName = "UK Drill 滑音 808", enName = "UK Drill Sliding 808",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFB87E8EL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultSub808Params(0),
                1 to 0.72f, 2 to 0.48f, 3 to 0.82f, 4 to 0.66f, 5 to 0.58f
            )
        ),
        SynthPresetSpec(
            id = "sub_rumble_cinema", category = SynthPresetCategory.BASS_808,
            zhName = "影院低频轰鸣", enName = "Sub Rumble Cinema",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFB87E8EL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultSub808Params(2),
                1 to 0.22f, 2 to 0.28f, 3 to 0.88f, 4 to 0.36f, 5 to 0.08f
            )
        ),
        SynthPresetSpec(
            id = "sub_acid_303_squelch_sub", category = SynthPresetCategory.BASS_808,
            zhName = "酸性 303 尖啸 Sub", enName = "Acid 303 Squelch Sub",
            enginePluginId = DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFFB87E8EL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultSub808Params(4),
                1 to 0.46f, 2 to 0.72f, 3 to 0.50f, 4 to 0.40f, 5 to 0.38f
            )
        ),

        // ---- 7. FM & ATMOSPHERIC PAD (10 audited presets: 8 core + 2 studio expansion) ----
        SynthPresetSpec(
            id = "fm_bass", category = SynthPresetCategory.FM_PAD,
            zhName = "FM 颗粒电贝斯", enName = "FM Punch Bass",
            enginePluginId = DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFF7FA8B4L
        ),
        SynthPresetSpec(
            id = "fm_marimba", category = SynthPresetCategory.FM_PAD,
            zhName = "FM 水晶马林巴", enName = "Crystal FM Marimba",
            enginePluginId = DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFF7FA8B4L
        ),
        SynthPresetSpec(
            id = "fm_harp", category = SynthPresetCategory.FM_PAD,
            zhName = "FM 竖琴拨弦", enName = "FM Pluck Harp",
            enginePluginId = DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFF7FA8B4L
        ),
        SynthPresetSpec(
            id = "fm_acid_lead", category = SynthPresetCategory.FM_PAD,
            zhName = "FM 金属酸性主音", enName = "Metallic FM Lead",
            enginePluginId = DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, enginePresetIndex = 4, accentHex = 0xFF7FA8B4L
        ),
        SynthPresetSpec(
            id = "fm_dx80s_glass_marimba", category = SynthPresetCategory.FM_PAD,
            zhName = "DX80s 琉璃马林巴", enName = "DX80s Glass Marimba",
            enginePluginId = DemoProjectFactory.BUILTIN_FM_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFF7FA8B4L,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultFmSynthParams(2),
                1 to 0.80f, 2 to 0.52f, 3 to 0.18f, 4 to 0.88f, 5 to 0.40f
            )
        ),
        SynthPresetSpec(
            id = "pad_ethereal_choir", category = SynthPresetCategory.FM_PAD,
            zhName = "空灵共振合唱", enName = "Ethereal Choir Pad",
            enginePluginId = DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFA596C4L
        ),
        SynthPresetSpec(
            id = "pad_warm_strings", category = SynthPresetCategory.FM_PAD,
            zhName = "温暖弦乐氛围垫", enName = "Warm String Pad",
            enginePluginId = DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFA596C4L
        ),
        SynthPresetSpec(
            id = "pad_shimmer", category = SynthPresetCategory.FM_PAD,
            zhName = "天界微光铺底", enName = "Celestial Shimmer",
            enginePluginId = DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFA596C4L
        ),
        SynthPresetSpec(
            id = "pad_drone", category = SynthPresetCategory.FM_PAD,
            zhName = "深邃氛围低鸣", enName = "Deep Ambient Drone",
            enginePluginId = DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFA596C4L
        ),
        SynthPresetSpec(
            id = "pad_cathedral_dark_choir", category = SynthPresetCategory.FM_PAD,
            zhName = "大教堂暗色合唱", enName = "Cathedral Dark Choir",
            enginePluginId = DemoProjectFactory.BUILTIN_PAD_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFA596C4L,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultChoirPadParams(3),
                1 to 0.08f, 2 to 0.12f, 3 to 0.62f, 4 to 0.62f, 5 to 0.84f
            )
        ),

        // ---- 8. SYNTH DRUM KITS (7 audited kits: 4 core + 3 studio expansion) ----
        SynthPresetSpec(
            id = "drum_acoustic_dsp", category = SynthPresetCategory.DRUMS,
            zhName = "原声建模套鼓", enName = "Acoustic DSP Kit",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFC8929AL
        ),
        SynthPresetSpec(
            id = "drum_808_trap", category = SynthPresetCategory.DRUMS,
            zhName = "808 陷阱电子鼓", enName = "808 Trap Kit",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 1, accentHex = 0xFFC8929AL
        ),
        SynthPresetSpec(
            id = "drum_909_house", category = SynthPresetCategory.DRUMS,
            zhName = "909 浩室舞曲鼓", enName = "909 House Kit",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFC8929AL
        ),
        SynthPresetSpec(
            id = "drum_lofi_vinyl", category = SynthPresetCategory.DRUMS,
            zhName = "Lo-Fi 黑胶鼓组", enName = "Lo-Fi Vinyl Kit",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFC8929AL
        ),
        SynthPresetSpec(
            id = "drum_punchy_boom_bap", category = SynthPresetCategory.DRUMS,
            zhName = "重拍 Boom-Bap 鼓组", enName = "Punchy Boom-Bap Kit",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 0, accentHex = 0xFFC8929AL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultDrumKitParams(0),
                1 to -0.12f, 2 to 0.86f, 3 to 0.52f, 4 to 0.42f, 5 to 0.26f
            )
        ),
        SynthPresetSpec(
            id = "drum_crisp_techno_909", category = SynthPresetCategory.DRUMS,
            zhName = "锐利 Techno 909 鼓组", enName = "Crisp Techno 909",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 2, accentHex = 0xFFC8929AL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultDrumKitParams(2),
                1 to 0.06f, 2 to 0.88f, 3 to 0.42f, 4 to 0.30f, 5 to 0.12f
            )
        ),
        SynthPresetSpec(
            id = "drum_warm_tape_lofi", category = SynthPresetCategory.DRUMS,
            zhName = "暖磁带 Lo-Fi 鼓组", enName = "Warm Tape Lo-Fi Drums",
            enginePluginId = DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, enginePresetIndex = 3, accentHex = 0xFFC8929AL,
            customWavetableParams = tunedBuiltin(
                DemoProjectFactory.defaultDrumKitParams(3),
                1 to -0.14f, 2 to 0.58f, 3 to 0.62f, 4 to 0.52f, 5 to 0.32f
            )
        )
    )

    fun createDeviceForPreset(slotIndex: Int, spec: SynthPresetSpec): DeviceModel {
        val base = DemoProjectFactory.createBuiltinInstrumentDevice(slotIndex, spec.enginePluginId, spec.enginePresetIndex)
        return if (spec.customWavetableParams != null) {
            base.copy(displayName = spec.enName, parameters = spec.customWavetableParams)
        } else {
            base.copy(displayName = spec.enName)
        }
    }

    fun findMatchingPreset(device: DeviceModel): SynthPresetSpec {
        // A preset created from this catalog (or saved with its project) carries the preset's
        // human name. Matching that name first lets the studio variations that intentionally
        // share one engine preset index — but own tuned parameter values — resolve to themselves.
        val byName = allPresets.firstOrNull {
            it.enginePluginId == device.pluginId &&
                (it.enName.equals(device.displayName, ignoreCase = true) || it.zhName == device.displayName)
        }
        if (byName != null) return byName
        if (device.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP) {
            val pIdx = device.parameters.firstOrNull { it.id == 27 }?.value?.toInt() ?: 0
            return allPresets.firstOrNull {
                it.enginePluginId == DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID && it.enginePresetIndex == pIdx
            } ?: allPresets.first()
        }
        val pIdx = device.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
        return allPresets.firstOrNull {
            it.enginePluginId == device.pluginId && it.enginePresetIndex == pIdx
        } ?: allPresets.firstOrNull { it.enginePluginId == device.pluginId } ?: allPresets.first()
    }
}

// ============================================================================
// REAL MULTI-SAMPLED SOUNDFONT2 CATALOG (GeneralUser GS v2.0.3 — Real Audio!)
// ============================================================================

enum class SoundFontCategory {
    PIANO_KEYS,
    GUITAR_BASS,
    STRINGS,
    BRASS,
    WOODWINDS,
    CHOIR_VOX,
    WORLD_MALLET,
    DRUMS
}

data class SoundFontPresetSpec(
    val id: String,
    val category: SoundFontCategory,
    val bank: Int,
    val program: Int,
    val zhName: String,
    val enName: String,
    val accentHex: Long,
    val featuredInBrowser: Boolean = false
) {
    val isDrumKit: Boolean get() = bank == 128
    fun displayName(lang: AppLanguage): String = if (lang == AppLanguage.ZH_CN) zhName else enName
}

object SoundFontCatalog {

    val allPresets: List<SoundFontPresetSpec> = listOf(
        // 1. REAL PIANO & KEYS (11)
        SoundFontPresetSpec("sf2_grand_piano", SoundFontCategory.PIANO_KEYS, 0, 0, "立体声大钢琴", "Stereo Grand Piano", 0xFFCBB590L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_bright_piano", SoundFontCategory.PIANO_KEYS, 0, 1, "明亮原声钢琴", "Bright Acoustic Piano", 0xFFCBB590L),
        SoundFontPresetSpec("sf2_honky_tonk", SoundFontCategory.PIANO_KEYS, 0, 3, "复古酒吧钢琴", "Honky-Tonk Piano", 0xFFCBB590L),
        SoundFontPresetSpec("sf2_rhodes_ep", SoundFontCategory.PIANO_KEYS, 0, 4, "罗兹电钢琴", "Rhodes Electric Piano", 0xFFD4A76AL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_fm_ep", SoundFontCategory.PIANO_KEYS, 0, 5, "电钢琴 2", "Chorused E.Piano", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_harpsichord", SoundFontCategory.PIANO_KEYS, 0, 6, "羽管键琴", "Harpsichord", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_clavinet", SoundFontCategory.PIANO_KEYS, 0, 7, "古钢琴 Clavinet", "Clavinet", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_celesta", SoundFontCategory.PIANO_KEYS, 0, 8, "钢片琴", "Celesta", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_drawbar_organ", SoundFontCategory.PIANO_KEYS, 0, 16, "电风琴", "Drawbar Organ", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_church_organ", SoundFontCategory.PIANO_KEYS, 0, 19, "教堂管风琴", "Church Pipe Organ", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_accordion", SoundFontCategory.PIANO_KEYS, 0, 21, "手风琴", "Accordion", 0xFFD4A76AL),

        // 2. REAL GUITAR & BASS (12)
        SoundFontPresetSpec("sf2_nylon_guitar", SoundFontCategory.GUITAR_BASS, 0, 24, "古典尼龙吉他", "Nylon Classical Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_steel_guitar", SoundFontCategory.GUITAR_BASS, 0, 25, "民谣钢弦吉他", "Steel Acoustic Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_jazz_guitar", SoundFontCategory.GUITAR_BASS, 0, 26, "爵士电吉他", "Jazz Electric Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_clean_guitar", SoundFontCategory.GUITAR_BASS, 0, 27, "清音电吉他", "Clean Electric Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_muted_guitar", SoundFontCategory.GUITAR_BASS, 0, 28, "闷音电吉他", "Muted Electric Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_overdrive_guitar", SoundFontCategory.GUITAR_BASS, 0, 29, "过载电吉他", "Overdrive Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_distortion_guitar", SoundFontCategory.GUITAR_BASS, 0, 30, "失真摇滚吉他", "Distortion Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_acoustic_bass", SoundFontCategory.GUITAR_BASS, 0, 32, "原声低音提琴", "Acoustic Upright Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_finger_bass", SoundFontCategory.GUITAR_BASS, 0, 33, "指弹电贝斯", "Fingered Electric Bass", 0xFFB87E8EL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_pick_bass", SoundFontCategory.GUITAR_BASS, 0, 34, "拨片电贝斯", "Picked Electric Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_fretless_bass", SoundFontCategory.GUITAR_BASS, 0, 35, "无品电贝斯", "Fretless Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_slap_bass", SoundFontCategory.GUITAR_BASS, 0, 36, "击弦贝斯", "Slap Bass", 0xFFB87E8EL),

        // 3. REAL STRINGS & HARP (10)
        SoundFontPresetSpec("sf2_violin", SoundFontCategory.STRINGS, 0, 40, "独奏小提琴", "Solo Violin", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_viola", SoundFontCategory.STRINGS, 0, 41, "独奏中提琴", "Solo Viola", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_cello", SoundFontCategory.STRINGS, 0, 42, "独奏大提琴", "Solo Cello", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_contrabass", SoundFontCategory.STRINGS, 0, 43, "低音提琴", "Contrabass", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_tremolo_strings", SoundFontCategory.STRINGS, 0, 44, "颤音弦乐", "Tremolo Strings", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_pizz_strings", SoundFontCategory.STRINGS, 0, 45, "弦乐拨奏", "Pizzicato Strings", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_harp", SoundFontCategory.STRINGS, 0, 46, "管弦竖琴", "Orchestral Harp", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_timpani", SoundFontCategory.STRINGS, 0, 47, "定音鼓", "Timpani", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_strings_ens", SoundFontCategory.STRINGS, 0, 48, "交响弦乐群", "String Ensemble", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_slow_strings", SoundFontCategory.STRINGS, 0, 49, "慢起交响弦乐", "Slow Strings", 0xFF88A89BL),

        // 4. REAL BRASS (6)
        SoundFontPresetSpec("sf2_trumpet", SoundFontCategory.BRASS, 0, 56, "独奏小号", "Trumpet", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_trombone", SoundFontCategory.BRASS, 0, 57, "长号", "Trombone", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_tuba", SoundFontCategory.BRASS, 0, 58, "大号", "Tuba", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_muted_trumpet", SoundFontCategory.BRASS, 0, 59, "弱音小号", "Muted Trumpet", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_french_horn", SoundFontCategory.BRASS, 0, 60, "交响圆号", "French Horn", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_brass_section", SoundFontCategory.BRASS, 0, 61, "交响铜管组", "Brass Section", 0xFFD9A066L, featuredInBrowser = true),

        // 5. REAL WOODWINDS & SAX (13)
        SoundFontPresetSpec("sf2_soprano_sax", SoundFontCategory.WOODWINDS, 0, 64, "高音萨克斯", "Soprano Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_alto_sax", SoundFontCategory.WOODWINDS, 0, 65, "中音萨克斯", "Alto Sax", 0xFF7FA8B4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_tenor_sax", SoundFontCategory.WOODWINDS, 0, 66, "次中音萨克斯", "Tenor Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_bari_sax", SoundFontCategory.WOODWINDS, 0, 67, "上低音萨克斯", "Baritone Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_oboe", SoundFontCategory.WOODWINDS, 0, 68, "双簧管", "Oboe", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_english_horn", SoundFontCategory.WOODWINDS, 0, 69, "英国管", "English Horn", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_bassoon", SoundFontCategory.WOODWINDS, 0, 70, "巴松管", "Bassoon", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_clarinet", SoundFontCategory.WOODWINDS, 0, 71, "单簧管", "Clarinet", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_piccolo", SoundFontCategory.WOODWINDS, 0, 72, "短笛", "Piccolo", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_flute", SoundFontCategory.WOODWINDS, 0, 73, "音乐会长笛", "Concert Flute", 0xFF7FA8B4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_recorder", SoundFontCategory.WOODWINDS, 0, 74, "竖笛", "Recorder", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_pan_flute", SoundFontCategory.WOODWINDS, 0, 75, "排箫", "Pan Flute", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_shakuhachi", SoundFontCategory.WOODWINDS, 0, 77, "尺八", "Shakuhachi", 0xFF7FA8B4L),

        // 6. REAL CHOIR & VOICE (4)
        SoundFontPresetSpec("sf2_choir_aahs", SoundFontCategory.CHOIR_VOX, 0, 52, "人声合唱 Aahs", "Choir Aahs", 0xFFA596C4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_voice_oohs", SoundFontCategory.CHOIR_VOX, 0, 53, "人声合唱 Oohs", "Voice Oohs", 0xFFA596C4L),
        SoundFontPresetSpec("sf2_synth_voice", SoundFontCategory.CHOIR_VOX, 0, 54, "采样人声垫", "Sampled Vox Pad", 0xFFA596C4L),
        SoundFontPresetSpec("sf2_orch_hit", SoundFontCategory.CHOIR_VOX, 0, 55, "管弦齐奏重击", "Orchestra Hit", 0xFFA596C4L),

        // 7. REAL WORLD & MALLET PERCUSSION (14)
        SoundFontPresetSpec("sf2_glockenspiel", SoundFontCategory.WORLD_MALLET, 0, 9, "钟琴", "Glockenspiel", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_vibraphone", SoundFontCategory.WORLD_MALLET, 0, 11, "颤音琴", "Vibraphone", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_marimba", SoundFontCategory.WORLD_MALLET, 0, 12, "木琴马林巴", "Marimba", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_xylophone", SoundFontCategory.WORLD_MALLET, 0, 13, "高音木琴", "Xylophone", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_tubular_bells", SoundFontCategory.WORLD_MALLET, 0, 14, "管钟", "Tubular Bells", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_dulcimer", SoundFontCategory.WORLD_MALLET, 0, 15, "扬琴", "Dulcimer", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_sitar", SoundFontCategory.WORLD_MALLET, 0, 104, "西塔琴", "Sitar", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_banjo", SoundFontCategory.WORLD_MALLET, 0, 105, "班卓琴", "Banjo", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_shamisen", SoundFontCategory.WORLD_MALLET, 0, 106, "三味线", "Shamisen", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_koto", SoundFontCategory.WORLD_MALLET, 0, 107, "古筝/十三弦", "Koto", 0xFF7FA68EL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_kalimba", SoundFontCategory.WORLD_MALLET, 0, 108, "拇指琴卡林巴", "Kalimba", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_fiddle", SoundFontCategory.WORLD_MALLET, 0, 110, "民谣提琴", "Fiddle", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_steel_drums", SoundFontCategory.WORLD_MALLET, 0, 114, "加勒比钢鼓", "Steel Drums", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_taiko", SoundFontCategory.WORLD_MALLET, 0, 116, "太鼓", "Taiko Drum", 0xFF7FA68EL),

        // 8. REAL RECORDED DRUM KITS (Bank 128 — 8 kits!)
        SoundFontPresetSpec("sf2_drum_standard", SoundFontCategory.DRUMS, 128, 0, "原声架子鼓", "Standard Acoustic Kit", 0xFFC8929AL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_drum_room", SoundFontCategory.DRUMS, 128, 8, "录音室空间鼓", "Room Acoustic Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_power", SoundFontCategory.DRUMS, 128, 16, "摇滚力量鼓", "Power Rock Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_electronic", SoundFontCategory.DRUMS, 128, 24, "采样电子鼓组", "Electronic Drum Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_808", SoundFontCategory.DRUMS, 128, 25, "采样 TR-808", "Sampled TR-808 Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_jazz", SoundFontCategory.DRUMS, 128, 32, "爵士套鼓", "Jazz Acoustic Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_brush", SoundFontCategory.DRUMS, 128, 40, "爵士鼓刷套鼓", "Jazz Brush Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_orchestra", SoundFontCategory.DRUMS, 128, 48, "交响打击乐组", "Orchestra Percussion", 0xFFC8929AL)
    )

    val featuredBrowserPresets: List<SoundFontPresetSpec> = allPresets.filter { it.featuredInBrowser }

    fun findByBankProgram(bank: Int, program: Int): SoundFontPresetSpec {
        val normBank = if (bank >= 64) 128 else 0
        return allPresets.firstOrNull { it.bank == normBank && it.program == program }
            ?: allPresets.firstOrNull { it.bank == normBank }
            ?: allPresets.first()
    }
}
