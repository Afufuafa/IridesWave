package com.irideswave.model

/**
 * Unified Synthesizer Preset Catalog (49 hand-audited presets across 8 categories)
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
        chorus: Float
    ): List<ParameterModel> = listOf(
        ParameterModel(0, "OSC1 Table", "OSC1", 0f, 4f, table),
        ParameterModel(1, "OSC1 Morph", "OSC1", 0f, 1f, morph, "%"),
        ParameterModel(2, "Unison", "OSC1", 1f, 7f, unison, "v"),
        ParameterModel(3, "Detune", "OSC1", 0f, 1f, detune, "%"),
        ParameterModel(11, "Cutoff", "Filter", 0f, 1f, cutoff, "Hz"),
        ParameterModel(12, "Resonance", "Filter", 0f, 1f, res, "%"),
        ParameterModel(13, "Env -> Cut", "Filter", -1f, 1f, envCut, "%"),
        ParameterModel(14, "Attack", "Env1", 0f, 1f, attack, "s"),
        ParameterModel(17, "Release", "Env1", 0f, 1f, release, "s"),
        ParameterModel(22, "LFO Rate", "LFO1", 0f, 1f, lfoRate, "Hz"),
        ParameterModel(23, "LFO -> Morph", "LFO1", 0f, 1f, lfoMorph, "%"),
        ParameterModel(25, "Chorus", "FX", 0f, 1f, chorus, "%"),
        ParameterModel(27, "Preset", "Global", 0f, 4f, presetIdx.coerceIn(0, 4).toFloat())
    )

    val allPresets: List<SynthPresetSpec> = listOf(
        // ---- 1. WAVETABLE SYNTH (8 audited presets) ----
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

        // ---- 2. SYNTH KEYS & ORGAN (8 non-overlapping audited presets) ----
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

        // ---- 3. GUITAR & PLUCKED WAVEGUIDE (5 audited presets) ----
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

        // ---- 4. SYNTH ORCHESTRA (6 audited presets) ----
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

        // ---- 5. WORLD & FOLK PHYSICAL MODELING (5 audited presets) ----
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

        // ---- 6. 808 & SUB BASS (5 audited presets) ----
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

        // ---- 7. FM & ATMOSPHERIC PAD (8 non-overlapping audited presets) ----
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

        // ---- 8. SYNTH DRUM KITS (4 audited kits) ----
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
        if (device.backend == DeviceBackend.BUILTIN_WAVETABLE_AAP) {
            val byName = allPresets.firstOrNull {
                it.enginePluginId == DemoProjectFactory.IRIDES_WAVETABLE_PLUGIN_ID &&
                    (it.enName.equals(device.displayName, ignoreCase = true) || it.zhName == device.displayName)
            }
            if (byName != null) return byName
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
        SoundFontPresetSpec("sf2_grand_piano", SoundFontCategory.PIANO_KEYS, 0, 0, "真实立体声大钢琴", "Stereo Grand Piano", 0xFFCBB590L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_bright_piano", SoundFontCategory.PIANO_KEYS, 0, 1, "真实明亮原声钢琴", "Bright Acoustic Piano", 0xFFCBB590L),
        SoundFontPresetSpec("sf2_honky_tonk", SoundFontCategory.PIANO_KEYS, 0, 3, "复古酒吧钢琴", "Honky-Tonk Piano", 0xFFCBB590L),
        SoundFontPresetSpec("sf2_rhodes_ep", SoundFontCategory.PIANO_KEYS, 0, 4, "真实罗兹电钢琴", "Rhodes Electric Piano", 0xFFD4A76AL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_fm_ep", SoundFontCategory.PIANO_KEYS, 0, 5, "真实电钢琴 2", "Chorused E.Piano", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_harpsichord", SoundFontCategory.PIANO_KEYS, 0, 6, "真实羽管键琴", "Harpsichord", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_clavinet", SoundFontCategory.PIANO_KEYS, 0, 7, "真实古钢琴 Clavinet", "Clavinet", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_celesta", SoundFontCategory.PIANO_KEYS, 0, 8, "真实钢片琴", "Celesta", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_drawbar_organ", SoundFontCategory.PIANO_KEYS, 0, 16, "真实电风琴", "Drawbar Organ", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_church_organ", SoundFontCategory.PIANO_KEYS, 0, 19, "真实教堂管风琴", "Church Pipe Organ", 0xFFD4A76AL),
        SoundFontPresetSpec("sf2_accordion", SoundFontCategory.PIANO_KEYS, 0, 21, "真实手风琴", "Accordion", 0xFFD4A76AL),

        // 2. REAL GUITAR & BASS (12)
        SoundFontPresetSpec("sf2_nylon_guitar", SoundFontCategory.GUITAR_BASS, 0, 24, "真实古典尼龙吉他", "Nylon Classical Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_steel_guitar", SoundFontCategory.GUITAR_BASS, 0, 25, "真实民谣钢弦吉他", "Steel Acoustic Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_jazz_guitar", SoundFontCategory.GUITAR_BASS, 0, 26, "真实爵士电吉他", "Jazz Electric Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_clean_guitar", SoundFontCategory.GUITAR_BASS, 0, 27, "真实清音电吉他", "Clean Electric Guitar", 0xFFC99B84L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_muted_guitar", SoundFontCategory.GUITAR_BASS, 0, 28, "真实闷音电吉他", "Muted Electric Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_overdrive_guitar", SoundFontCategory.GUITAR_BASS, 0, 29, "真实过载电吉他", "Overdrive Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_distortion_guitar", SoundFontCategory.GUITAR_BASS, 0, 30, "真实失真摇滚吉他", "Distortion Guitar", 0xFFC99B84L),
        SoundFontPresetSpec("sf2_acoustic_bass", SoundFontCategory.GUITAR_BASS, 0, 32, "真实原声低音提琴", "Acoustic Upright Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_finger_bass", SoundFontCategory.GUITAR_BASS, 0, 33, "真实指弹电贝斯", "Fingered Electric Bass", 0xFFB87E8EL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_pick_bass", SoundFontCategory.GUITAR_BASS, 0, 34, "真实拨片电贝斯", "Picked Electric Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_fretless_bass", SoundFontCategory.GUITAR_BASS, 0, 35, "真实无品电贝斯", "Fretless Bass", 0xFFB87E8EL),
        SoundFontPresetSpec("sf2_slap_bass", SoundFontCategory.GUITAR_BASS, 0, 36, "真实击弦贝斯", "Slap Bass", 0xFFB87E8EL),

        // 3. REAL STRINGS & HARP (10)
        SoundFontPresetSpec("sf2_violin", SoundFontCategory.STRINGS, 0, 40, "真实独奏小提琴", "Solo Violin", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_viola", SoundFontCategory.STRINGS, 0, 41, "真实独奏中提琴", "Solo Viola", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_cello", SoundFontCategory.STRINGS, 0, 42, "真实独奏大提琴", "Solo Cello", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_contrabass", SoundFontCategory.STRINGS, 0, 43, "真实低音提琴", "Contrabass", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_tremolo_strings", SoundFontCategory.STRINGS, 0, 44, "真实颤音弦乐", "Tremolo Strings", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_pizz_strings", SoundFontCategory.STRINGS, 0, 45, "真实弦乐拨奏", "Pizzicato Strings", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_harp", SoundFontCategory.STRINGS, 0, 46, "真实管弦竖琴", "Orchestral Harp", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_timpani", SoundFontCategory.STRINGS, 0, 47, "真实定音鼓", "Timpani", 0xFF88A89BL),
        SoundFontPresetSpec("sf2_strings_ens", SoundFontCategory.STRINGS, 0, 48, "真实交响弦乐群", "String Ensemble", 0xFF88A89BL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_slow_strings", SoundFontCategory.STRINGS, 0, 49, "真实慢起交响弦乐", "Slow Strings", 0xFF88A89BL),

        // 4. REAL BRASS (6)
        SoundFontPresetSpec("sf2_trumpet", SoundFontCategory.BRASS, 0, 56, "真实独奏小号", "Trumpet", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_trombone", SoundFontCategory.BRASS, 0, 57, "真实长号", "Trombone", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_tuba", SoundFontCategory.BRASS, 0, 58, "真实大号", "Tuba", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_muted_trumpet", SoundFontCategory.BRASS, 0, 59, "真实弱音小号", "Muted Trumpet", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_french_horn", SoundFontCategory.BRASS, 0, 60, "真实交响圆号", "French Horn", 0xFFD9A066L),
        SoundFontPresetSpec("sf2_brass_section", SoundFontCategory.BRASS, 0, 61, "真实交响铜管组", "Brass Section", 0xFFD9A066L, featuredInBrowser = true),

        // 5. REAL WOODWINDS & SAX (13)
        SoundFontPresetSpec("sf2_soprano_sax", SoundFontCategory.WOODWINDS, 0, 64, "真实高音萨克斯", "Soprano Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_alto_sax", SoundFontCategory.WOODWINDS, 0, 65, "真实中音萨克斯", "Alto Sax", 0xFF7FA8B4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_tenor_sax", SoundFontCategory.WOODWINDS, 0, 66, "真实次中音萨克斯", "Tenor Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_bari_sax", SoundFontCategory.WOODWINDS, 0, 67, "真实上低音萨克斯", "Baritone Sax", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_oboe", SoundFontCategory.WOODWINDS, 0, 68, "真实双簧管", "Oboe", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_english_horn", SoundFontCategory.WOODWINDS, 0, 69, "真实英国管", "English Horn", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_bassoon", SoundFontCategory.WOODWINDS, 0, 70, "真实巴松管", "Bassoon", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_clarinet", SoundFontCategory.WOODWINDS, 0, 71, "真实单簧管", "Clarinet", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_piccolo", SoundFontCategory.WOODWINDS, 0, 72, "真实短笛", "Piccolo", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_flute", SoundFontCategory.WOODWINDS, 0, 73, "真实音乐会长笛", "Concert Flute", 0xFF7FA8B4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_recorder", SoundFontCategory.WOODWINDS, 0, 74, "真实竖笛", "Recorder", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_pan_flute", SoundFontCategory.WOODWINDS, 0, 75, "真实排箫", "Pan Flute", 0xFF7FA8B4L),
        SoundFontPresetSpec("sf2_shakuhachi", SoundFontCategory.WOODWINDS, 0, 77, "真实尺八", "Shakuhachi", 0xFF7FA8B4L),

        // 6. REAL CHOIR & VOICE (4)
        SoundFontPresetSpec("sf2_choir_aahs", SoundFontCategory.CHOIR_VOX, 0, 52, "真实人声合唱 Aahs", "Choir Aahs", 0xFFA596C4L, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_voice_oohs", SoundFontCategory.CHOIR_VOX, 0, 53, "真实人声合唱 Oohs", "Voice Oohs", 0xFFA596C4L),
        SoundFontPresetSpec("sf2_synth_voice", SoundFontCategory.CHOIR_VOX, 0, 54, "采样人声垫", "Sampled Vox Pad", 0xFFA596C4L),
        SoundFontPresetSpec("sf2_orch_hit", SoundFontCategory.CHOIR_VOX, 0, 55, "真实管弦齐奏重击", "Orchestra Hit", 0xFFA596C4L),

        // 7. REAL WORLD & MALLET PERCUSSION (14)
        SoundFontPresetSpec("sf2_glockenspiel", SoundFontCategory.WORLD_MALLET, 0, 9, "真实钟琴", "Glockenspiel", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_vibraphone", SoundFontCategory.WORLD_MALLET, 0, 11, "真实颤音琴", "Vibraphone", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_marimba", SoundFontCategory.WORLD_MALLET, 0, 12, "真实木琴马林巴", "Marimba", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_xylophone", SoundFontCategory.WORLD_MALLET, 0, 13, "真实高音木琴", "Xylophone", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_tubular_bells", SoundFontCategory.WORLD_MALLET, 0, 14, "真实管钟", "Tubular Bells", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_dulcimer", SoundFontCategory.WORLD_MALLET, 0, 15, "真实扬琴", "Dulcimer", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_sitar", SoundFontCategory.WORLD_MALLET, 0, 104, "真实西塔琴", "Sitar", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_banjo", SoundFontCategory.WORLD_MALLET, 0, 105, "真实班卓琴", "Banjo", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_shamisen", SoundFontCategory.WORLD_MALLET, 0, 106, "真实三味线", "Shamisen", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_koto", SoundFontCategory.WORLD_MALLET, 0, 107, "真实古筝/十三弦", "Koto", 0xFF7FA68EL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_kalimba", SoundFontCategory.WORLD_MALLET, 0, 108, "真实拇指琴卡林巴", "Kalimba", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_fiddle", SoundFontCategory.WORLD_MALLET, 0, 110, "真实民谣提琴", "Fiddle", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_steel_drums", SoundFontCategory.WORLD_MALLET, 0, 114, "真实加勒比钢鼓", "Steel Drums", 0xFF7FA68EL),
        SoundFontPresetSpec("sf2_taiko", SoundFontCategory.WORLD_MALLET, 0, 116, "真实太鼓", "Taiko Drum", 0xFF7FA68EL),

        // 8. REAL RECORDED DRUM KITS (Bank 128 — 8 kits!)
        SoundFontPresetSpec("sf2_drum_standard", SoundFontCategory.DRUMS, 128, 0, "真实原声架子鼓", "Standard Acoustic Kit", 0xFFC8929AL, featuredInBrowser = true),
        SoundFontPresetSpec("sf2_drum_room", SoundFontCategory.DRUMS, 128, 8, "真实录音室空间鼓", "Room Acoustic Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_power", SoundFontCategory.DRUMS, 128, 16, "真实摇滚力量鼓", "Power Rock Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_electronic", SoundFontCategory.DRUMS, 128, 24, "采样电子鼓组", "Electronic Drum Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_808", SoundFontCategory.DRUMS, 128, 25, "真实采样 TR-808", "Sampled TR-808 Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_jazz", SoundFontCategory.DRUMS, 128, 32, "真实爵士套鼓", "Jazz Acoustic Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_brush", SoundFontCategory.DRUMS, 128, 40, "真实爵士鼓刷套鼓", "Jazz Brush Kit", 0xFFC8929AL),
        SoundFontPresetSpec("sf2_drum_orchestra", SoundFontCategory.DRUMS, 128, 48, "真实交响打击乐组", "Orchestra Percussion", 0xFFC8929AL)
    )

    val featuredBrowserPresets: List<SoundFontPresetSpec> = allPresets.filter { it.featuredInBrowser }

    fun findByBankProgram(bank: Int, program: Int): SoundFontPresetSpec {
        val normBank = if (bank >= 64) 128 else 0
        return allPresets.firstOrNull { it.bank == normBank && it.program == program }
            ?: allPresets.firstOrNull { it.bank == normBank }
            ?: allPresets.first()
    }
}
