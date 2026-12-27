package com.irideswave.model

object DemoProjectFactory {

    const val IRIDES_WAVETABLE_PLUGIN_ID = "urn:irideswave:instrument:wavetable"
    const val BUILTIN_PIANO_PLUGIN_ID      = "urn:irideswave:instrument:grand-piano"
    const val BUILTIN_DRUMS_PLUGIN_ID      = "urn:irideswave:instrument:drum-kit"
    const val BUILTIN_ORCHESTRA_PLUGIN_ID  = "urn:irideswave:instrument:orchestra"
    const val BUILTIN_FM_PLUGIN_ID         = "urn:irideswave:instrument:fm-synth"
    const val BUILTIN_PAD_PLUGIN_ID        = "urn:irideswave:instrument:choir-pad"
    const val BUILTIN_GUITAR_PLUGIN_ID     = "urn:irideswave:instrument:guitar-pluck"
    const val BUILTIN_KEYS_PLUGIN_ID       = "urn:irideswave:instrument:electric-piano"
    const val BUILTIN_WORLD_PLUGIN_ID      = "urn:irideswave:instrument:ethnic-wind"
    const val BUILTIN_SUB808_PLUGIN_ID     = "urn:irideswave:instrument:sub-808"
    const val BUILTIN_SOUNDFONT_PLUGIN_ID  = "urn:irideswave:instrument:soundfont-sampler"
    const val OPENUTAU_VOCAL_PLUGIN_ID     = "com.irideswave.vocal.openutau"

    const val BUILTIN_FILTER_PLUGIN_ID = "urn:irideswave:fx:studio-filter"
    const val BUILTIN_REVERB_PLUGIN_ID = "urn:irideswave:fx:hall-reverb"
    const val BUILTIN_DELAY_PLUGIN_ID  = "urn:irideswave:fx:stereo-delay"
    const val BUILTIN_EQ3_PLUGIN_ID    = "urn:irideswave:fx:eq3"
    const val BUILTIN_COMP_PLUGIN_ID   = "urn:irideswave:fx:compressor"
    const val BUILTIN_CHORUS_PLUGIN_ID = "urn:irideswave:fx:chorus"
    const val BUILTIN_DRIVE_PLUGIN_ID  = "urn:irideswave:fx:drive"
    const val BUILTIN_PHASER_PLUGIN_ID  = "urn:irideswave:fx:phaser"
    const val BUILTIN_FLANGER_PLUGIN_ID = "urn:irideswave:fx:flanger"
    const val BUILTIN_TREMOLO_PLUGIN_ID = "urn:irideswave:fx:tremolo"
    const val BUILTIN_SHIMMER_PLUGIN_ID = "urn:irideswave:fx:shimmer"
    const val BUILTIN_WIDENER_PLUGIN_ID = "urn:irideswave:fx:widener"
    const val BUILTIN_EQ8_PLUGIN_ID        = "urn:irideswave:fx:eq8"
    const val BUILTIN_AUTOFILTER_PLUGIN_ID = "urn:irideswave:fx:auto-filter"
    const val BUILTIN_GATE_PLUGIN_ID       = "urn:irideswave:fx:gate"
    const val BUILTIN_LIMITER_PLUGIN_ID    = "urn:irideswave:fx:limiter"
    const val BUILTIN_VINYL_PLUGIN_ID      = "urn:irideswave:fx:vinyl-tape"
    const val BUILTIN_OTT_PLUGIN_ID        = "urn:irideswave:fx:ott"
    const val BUILTIN_PLATE_REVERB_PLUGIN_ID  = "urn:irideswave:fx:plate-reverb"
    const val BUILTIN_SPRING_REVERB_PLUGIN_ID = "urn:irideswave:fx:spring-reverb"
    const val BUILTIN_FDN_REVERB_PLUGIN_ID    = "urn:irideswave:fx:fdn-reverb"

    fun defaultOpenUtauVocalParams(profileIndex: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Voice", "Voicebank", 0f, 2f, profileIndex.coerceIn(0, 2).toFloat()),
        ParameterModel(1, "Breath", "Expression", 0f, 1f, 0.22f, "%"),
        ParameterModel(2, "Gender", "Expression", -1f, 1f, 0.0f),
        ParameterModel(3, "Tension", "Expression", 0f, 1f, 0.45f, "%"),
        ParameterModel(4, "Vibrato", "Pitch", 0f, 1f, 0.32f, "%"),
        ParameterModel(5, "Vib Rate", "Pitch", 3.5f, 7.5f, 5.4f, "Hz"),
        ParameterModel(6, "Gain", "Output", 0f, 2.0f, 1.10f)
    )

    fun createOpenUtauVocalDevice(
        slotIndex: Int = 0,
        voicebank: OpenUtauVoicebank = OpenUtauBuiltinVoicebanks.bundled.first()
    ): DeviceModel = DeviceModel(
        slotIndex = slotIndex,
        pluginId = OPENUTAU_VOCAL_PLUGIN_ID,
        packageName = voicebank.id,
        sourcePath = voicebank.rootDir,
        displayName = voicebank.name,
        isInstrument = true,
        backend = DeviceBackend.OPENUTAU_VOCAL,
        parameters = defaultOpenUtauVocalParams(voicebank.builtInProfileIndex)
    )

    fun defaultPianoParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "Piano", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "Tone", "Piano", 0f, 1f, when (preset) { 1 -> 0.34f; 2 -> 0.45f; 3 -> 0.82f; 4 -> 0.88f; else -> 0.64f }, "%"),
        ParameterModel(2, "Hammer", "Piano", 0f, 1f, when (preset) { 1 -> 0.25f; 2 -> 0.40f; 3 -> 0.72f; else -> 0.55f }, "%"),
        ParameterModel(3, "Resonance", "Piano", 0f, 1f, when (preset) { 2 -> 0.58f; else -> 0.46f }, "%"),
        ParameterModel(4, "Release", "Piano", 0f, 1f, when (preset) { 3 -> 0.65f; else -> 0.42f }, "s"),
        ParameterModel(5, "Stereo", "Piano", 0f, 1f, 0.72f, "%")
    )

    fun defaultDrumKitParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Kit", "Drums", 0f, 3f, preset.coerceIn(0, 3).toFloat()),
        ParameterModel(1, "Tune", "Drums", -1f, 1f, 0.0f, "st"),
        ParameterModel(2, "Punch", "Drums", 0f, 1f, when (preset) { 1 -> 0.78f; 2 -> 0.82f; else -> 0.62f }, "%"),
        ParameterModel(3, "Decay", "Drums", 0f, 1f, when (preset) { 1 -> 0.72f; 3 -> 0.44f; else -> 0.55f }, "%"),
        ParameterModel(4, "Drive", "Drums", 0f, 1f, when (preset) { 3 -> 0.42f; 1 -> 0.30f; else -> 0.14f }, "%"),
        ParameterModel(5, "Room", "Drums", 0f, 1f, when (preset) { 0 -> 0.36f; 3 -> 0.28f; else -> 0.15f }, "%")
    )

    fun defaultOrchestraParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Section", "Orchestra", 0f, 5f, preset.coerceIn(0, 5).toFloat()),
        ParameterModel(1, "Attack", "Orchestra", 0f, 1f, when (preset) { 4 -> 0.02f; 5 -> 0.16f; 1 -> 0.24f; else -> 0.38f }, "s"),
        ParameterModel(2, "Release", "Orchestra", 0f, 1f, when (preset) { 4 -> 0.28f; else -> 0.52f }, "s"),
        ParameterModel(3, "Brightness", "Orchestra", 0f, 1f, when (preset) { 3 -> 0.78f; 5 -> 0.62f; else -> 0.58f }, "%"),
        ParameterModel(4, "Vibrato", "Orchestra", 0f, 1f, when (preset) { 4 -> 0.05f; else -> 0.35f }, "%"),
        ParameterModel(5, "Ensemble", "Orchestra", 0f, 1f, when (preset) { 1, 5 -> 0.22f; else -> 0.68f }, "%")
    )

    fun defaultFmSynthParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "FM", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "FM Ratio", "FM", 0f, 1f, when (preset) { 0 -> 0.12f; 1 -> 0.25f; 2 -> 0.66f; 3 -> 0.50f; else -> 0.38f }),
        ParameterModel(2, "FM Index", "FM", 0f, 1f, when (preset) { 0 -> 0.28f; 1 -> 0.55f; 2 -> 0.68f; 3 -> 0.42f; else -> 0.76f }, "%"),
        ParameterModel(3, "Mod Decay", "FM", 0f, 1f, when (preset) { 2, 3 -> 0.26f; else -> 0.48f }, "s"),
        ParameterModel(4, "Cutoff", "FM", 0f, 1f, when (preset) { 0 -> 0.42f; else -> 0.78f }, "Hz"),
        ParameterModel(5, "Release", "FM", 0f, 1f, when (preset) { 3 -> 0.55f; else -> 0.26f }, "s")
    )

    fun defaultChoirPadParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "Pad", 0f, 3f, preset.coerceIn(0, 3).toFloat()),
        ParameterModel(1, "Vowel", "Pad", 0f, 1f, when (preset) { 0 -> 0.35f; 1 -> 0.62f; 2 -> 0.85f; else -> 0.15f }),
        ParameterModel(2, "Shimmer", "Pad", 0f, 1f, when (preset) { 2 -> 0.76f; 0 -> 0.42f; else -> 0.28f }, "%"),
        ParameterModel(3, "Detune", "Pad", 0f, 1f, 0.48f, "%"),
        ParameterModel(4, "Attack", "Pad", 0f, 1f, 0.48f, "s"),
        ParameterModel(5, "Release", "Pad", 0f, 1f, 0.64f, "s")
    )

    fun createBuiltinInstrumentDevice(slotIndex: Int, pluginId: String, presetIndex: Int = 0): DeviceModel = when (pluginId) {
        BUILTIN_PIANO_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_PIANO_PLUGIN_ID,
            displayName = "Grand Piano",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultPianoParams(presetIndex)
        )
        BUILTIN_DRUMS_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_DRUMS_PLUGIN_ID,
            displayName = "Studio Drum Kit",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultDrumKitParams(presetIndex)
        )
        BUILTIN_ORCHESTRA_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_ORCHESTRA_PLUGIN_ID,
            displayName = "Symphonic Orchestra",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultOrchestraParams(presetIndex)
        )
        BUILTIN_FM_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_FM_PLUGIN_ID,
            displayName = "FM Bass & Lead",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultFmSynthParams(presetIndex)
        )
        BUILTIN_PAD_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_PAD_PLUGIN_ID,
            displayName = "Choir & Pad",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultChoirPadParams(presetIndex)
        )
        BUILTIN_GUITAR_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_GUITAR_PLUGIN_ID,
            displayName = "Guitar & Pluck",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultGuitarParams(presetIndex)
        )
        BUILTIN_KEYS_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_KEYS_PLUGIN_ID,
            displayName = "Vintage Keys & Organ",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultVintageKeysParams(presetIndex)
        )
        BUILTIN_WORLD_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_WORLD_PLUGIN_ID,
            displayName = "World & Folk",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultWorldEthnicParams(presetIndex)
        )
        BUILTIN_SUB808_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_SUB808_PLUGIN_ID,
            displayName = "808 & Sub Bass",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            parameters = defaultSub808Params(presetIndex)
        )
        BUILTIN_SOUNDFONT_PLUGIN_ID -> createSoundFontDevice(slotIndex, bank = 0, program = presetIndex.coerceIn(0, 127))
        else -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
            displayName = "IridesWave Synth",
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
            parameters = defaultWavetableParams(presetIndex)
        )
    }

    fun defaultGuitarParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "Guitar", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "Tone", "Guitar", 0f, 1f, when (preset) { 1 -> 0.42f; 3 -> 0.46f; 4 -> 0.50f; else -> 0.68f }, "%"),
        ParameterModel(2, "Pluck", "Guitar", 0f, 1f, when (preset) { 1 -> 0.35f; 2 -> 0.72f; else -> 0.58f }, "%"),
        ParameterModel(3, "Sustain", "Guitar", 0f, 1f, when (preset) { 4 -> 0.74f; else -> 0.62f }, "%"),
        ParameterModel(4, "Body", "Guitar", 0f, 1f, when (preset) { 0, 1 -> 0.56f; 2 -> 0.25f; else -> 0.46f }, "%"),
        ParameterModel(5, "Stereo", "Guitar", 0f, 1f, when (preset) { 4 -> 0.20f; else -> 0.60f }, "%")
    )

    fun defaultVintageKeysParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "Keys", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "Tine", "Keys", 0f, 1f, when (preset) { 2 -> 0.82f; 4 -> 0.70f; else -> 0.55f }, "%"),
        ParameterModel(2, "Bark", "Keys", 0f, 1f, when (preset) { 1 -> 0.48f; 3 -> 0.34f; else -> 0.22f }, "%"),
        ParameterModel(3, "Trem Rate", "Keys", 0f, 1f, when (preset) { 3 -> 0.62f; else -> 0.38f }, "Hz"),
        ParameterModel(4, "Tremolo", "Keys", 0f, 1f, when (preset) { 0, 1 -> 0.38f; 4 -> 0.12f; else -> 0.28f }, "%"),
        ParameterModel(5, "Release", "Keys", 0f, 1f, when (preset) { 4 -> 0.65f; 3 -> 0.20f; else -> 0.40f }, "s")
    )

    fun defaultWorldEthnicParams(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "World", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "Tone", "World", 0f, 1f, when (preset) { 1 -> 0.76f; 3 -> 0.58f; else -> 0.65f }, "%"),
        ParameterModel(2, "Express", "World", 0f, 1f, when (preset) { 2, 3 -> 0.62f; else -> 0.52f }, "%"),
        ParameterModel(3, "Vibrato", "World", 0f, 1f, when (preset) { 3 -> 0.56f; 2 -> 0.40f; else -> 0.18f }, "%"),
        ParameterModel(4, "Body", "World", 0f, 1f, 0.55f, "%"),
        ParameterModel(5, "Release", "World", 0f, 1f, when (preset) { 0 -> 0.74f; 1 -> 0.32f; else -> 0.50f }, "s")
    )

    fun defaultSub808Params(preset: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Preset", "808", 0f, 4f, preset.coerceIn(0, 4).toFloat()),
        ParameterModel(1, "Punch", "808", 0f, 1f, when (preset) { 0, 1 -> 0.68f; else -> 0.30f }, "%"),
        ParameterModel(2, "Drive", "808", 0f, 1f, when (preset) { 1 -> 0.78f; 4 -> 0.55f; 2 -> 0.12f; else -> 0.36f }, "%"),
        ParameterModel(3, "Decay", "808", 0f, 1f, when (preset) { 0, 1 -> 0.72f; else -> 0.55f }, "s"),
        ParameterModel(4, "Cutoff", "808", 0f, 1f, when (preset) { 2 -> 0.45f; 4 -> 0.52f; else -> 0.72f }, "Hz"),
        ParameterModel(5, "Glide", "808", 0f, 1f, when (preset) { 0, 3 -> 0.24f; 4 -> 0.32f; else -> 0.10f }, "ms")
    )

    fun defaultSoundFontParams(bank: Int = 0, program: Int = 0): List<ParameterModel> = listOf(
        ParameterModel(0, "Bank", "SF2", 0f, 128f, if (bank >= 64) 128f else 0f),
        ParameterModel(1, "Program", "SF2", 0f, 127f, program.coerceIn(0, 127).toFloat()),
        ParameterModel(2, "Bright", "SF2", 0f, 1f, 0.84f, "%"),
        ParameterModel(3, "Attack", "SF2", 0f, 1f, 0.0f, "s"),
        ParameterModel(4, "Width", "SF2", 0f, 1f, 0.55f, "%"),
        ParameterModel(5, "Gain", "SF2", 0f, 1f, 0.78f, "%")
    )

    fun createSoundFontDevice(
        slotIndex: Int,
        bank: Int = 0,
        program: Int = 0,
        displayName: String? = null,
        /** Set for a user-imported .sf2 so the engine clones that file instead of the bundled bank. */
        sourcePath: String = ""
    ): DeviceModel {
        // The bundled bank snaps to a curated catalog entry; an imported bank must keep the exact
        // bank/program the user picked, otherwise every import plays the built-in preset.
        val spec = SoundFontCatalog.findByBankProgram(bank, program)
        val imported = sourcePath.isNotEmpty()
        return DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_SOUNDFONT_PLUGIN_ID,
            displayName = displayName ?: spec.enName,
            isInstrument = true,
            backend = DeviceBackend.BUILTIN_INSTRUMENT,
            sourcePath = sourcePath,
            parameters = defaultSoundFontParams(
                bank = if (imported) bank else spec.bank,
                program = if (imported) program else spec.program
            )
        )
    }

    fun defaultFilterParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Mode", "Filter", 0f, 2f, 0f),
        ParameterModel(1, "Cutoff", "Filter", 0f, 1f, 0.68f, "Hz"),
        ParameterModel(2, "Resonance", "Filter", 0f, 1f, 0.24f, "%"),
        ParameterModel(3, "Drive", "Filter", 0f, 1f, 0.12f, "%"),
        ParameterModel(4, "Mix", "Filter", 0f, 1f, 1.0f, "%")
    )

    fun defaultReverbParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Room", "Reverb", 0f, 1f, 0.72f, "%"),
        ParameterModel(1, "Damp", "Reverb", 0f, 1f, 0.40f, "%"),
        ParameterModel(2, "Width", "Reverb", 0f, 1f, 0.85f, "%"),
        ParameterModel(3, "Mix", "Reverb", 0f, 1f, 0.35f, "%")
    )

    fun defaultDelayParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Time", "Delay", 0.125f, 2.0f, 0.75f, "B"),
        ParameterModel(1, "Feedback", "Delay", 0f, 0.85f, 0.42f, "%"),
        ParameterModel(2, "Damp", "Delay", 0f, 1f, 0.35f, "%"),
        ParameterModel(3, "Mix", "Delay", 0f, 1f, 0.30f, "%")
    )

    fun defaultEq3Params(): List<ParameterModel> = listOf(
        ParameterModel(0, "Low", "EQ", -12f, 12f, 0f, "dB"),
        ParameterModel(1, "Mid", "EQ", -12f, 12f, 0f, "dB"),
        ParameterModel(2, "Mid Freq", "EQ", 0f, 1f, 0.48f, "Hz"),
        ParameterModel(3, "High", "EQ", -12f, 12f, 0f, "dB")
    )

    fun defaultCompressorParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Thresh", "Comp", -36f, 0f, -14f, "dB"),
        ParameterModel(1, "Ratio", "Comp", 1f, 12f, 4f, ":1"),
        ParameterModel(2, "Attack", "Comp", 0f, 1f, 0.22f, "ms"),
        ParameterModel(3, "Release", "Comp", 0f, 1f, 0.35f, "ms"),
        ParameterModel(4, "Makeup", "Comp", 0f, 18f, 3f, "dB")
    )

    fun defaultChorusParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Rate", "Chorus", 0f, 1f, 0.28f, "Hz"),
        ParameterModel(1, "Depth", "Chorus", 0f, 1f, 0.48f, "%"),
        ParameterModel(2, "Delay", "Chorus", 0f, 1f, 0.38f, "ms"),
        ParameterModel(3, "Mix", "Chorus", 0f, 1f, 0.42f, "%")
    )

    fun defaultDriveParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Drive", "Drive", 0f, 1f, 0.42f, "%"),
        ParameterModel(1, "Tone", "Drive", 0f, 1f, 0.68f, "Hz"),
        ParameterModel(2, "Crush", "Drive", 0f, 1f, 0.0f, "%"),
        ParameterModel(3, "Mix", "Drive", 0f, 1f, 0.65f, "%")
    )

    fun defaultPhaserParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Rate", "Phaser", 0f, 1f, 0.32f, "Hz"),
        ParameterModel(1, "Depth", "Phaser", 0f, 1f, 0.68f, "%"),
        ParameterModel(2, "Feedback", "Phaser", -0.9f, 0.9f, 0.45f, "%"),
        ParameterModel(3, "Center", "Phaser", 0f, 1f, 0.48f, "Hz"),
        ParameterModel(4, "Mix", "Phaser", 0f, 1f, 0.50f, "%")
    )

    fun defaultFlangerParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Rate", "Flanger", 0f, 1f, 0.26f, "Hz"),
        ParameterModel(1, "Depth", "Flanger", 0f, 1f, 0.62f, "%"),
        ParameterModel(2, "Feedback", "Flanger", -0.88f, 0.88f, 0.52f, "%"),
        ParameterModel(3, "Delay", "Flanger", 0f, 1f, 0.28f, "ms"),
        ParameterModel(4, "Mix", "Flanger", 0f, 1f, 0.50f, "%")
    )

    fun defaultTremoloParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Rate", "Tremolo", 0f, 1f, 0.40f, "Hz"),
        ParameterModel(1, "Depth", "Tremolo", 0f, 1f, 0.65f, "%"),
        ParameterModel(2, "Stereo", "Tremolo", 0f, 1f, 0.50f, "°"),
        ParameterModel(3, "Shape", "Tremolo", 0f, 1f, 0.20f, "%"),
        ParameterModel(4, "Mix", "Tremolo", 0f, 1f, 1.0f, "%")
    )

    fun defaultShimmerParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Decay", "Shimmer", 0f, 1f, 0.78f, "%"),
        ParameterModel(1, "Shimmer", "Shimmer", 0f, 1f, 0.48f, "%"),
        ParameterModel(2, "Damping", "Shimmer", 0f, 1f, 0.38f, "%"),
        ParameterModel(3, "Tone", "Shimmer", 0f, 1f, 0.65f, "%"),
        ParameterModel(4, "Mix", "Shimmer", 0f, 1f, 0.38f, "%")
    )

    fun defaultWidenerParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Width", "Imager", 0.0f, 2.0f, 1.25f, "%"),
        ParameterModel(1, "Bass Mono", "Imager", 0f, 1f, 0.35f, "Hz"),
        ParameterModel(2, "Haas", "Imager", 0f, 1f, 0.15f, "ms"),
        ParameterModel(3, "Output", "Imager", 0.25f, 1.5f, 1.0f, "x")
    )

    fun defaultEq8Params(): List<ParameterModel> = listOf(
        ParameterModel(0, "HPF", "Cut", 20f, 500f, 20f, "Hz"),
        ParameterModel(1, "Low Gain", "Low", -15f, 15f, 0f, "dB"),
        ParameterModel(2, "Low Freq", "Low", 40f, 350f, 110f, "Hz"),
        ParameterModel(3, "LM Gain", "LowMid", -15f, 15f, 0f, "dB"),
        ParameterModel(4, "LM Freq", "LowMid", 180f, 1800f, 480f, "Hz"),
        ParameterModel(5, "LM Q", "LowMid", 0.35f, 6.0f, 1.2f, "Q"),
        ParameterModel(6, "HM Gain", "HiMid", -15f, 15f, 0f, "dB"),
        ParameterModel(7, "HM Freq", "HiMid", 900f, 7500f, 2400f, "Hz"),
        ParameterModel(8, "HM Q", "HiMid", 0.35f, 6.0f, 1.2f, "Q"),
        ParameterModel(9, "High Gain", "High", -15f, 15f, 0f, "dB"),
        ParameterModel(10, "High Freq", "High", 3000f, 14000f, 7500f, "Hz"),
        ParameterModel(11, "LPF", "Cut", 2000f, 20000f, 20000f, "Hz")
    )

    fun defaultAutoFilterParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Mode", "Filter", 0f, 4f, 0f, ""),
        ParameterModel(1, "Cutoff", "Filter", 0f, 1f, 0.62f, "Hz"),
        ParameterModel(2, "Resonance", "Filter", 0f, 1f, 0.28f, "%"),
        ParameterModel(3, "LFO Rate", "Mod", 0f, 1f, 0.30f, "Hz"),
        ParameterModel(4, "LFO Amt", "Mod", 0f, 1f, 0.25f, "%"),
        ParameterModel(5, "Env Amt", "Mod", -1f, 1f, 0.30f, "%"),
        ParameterModel(6, "Drive", "Tone", 0f, 1f, 0.15f, "%")
    )

    fun defaultGateParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Threshold", "Gate", -60f, 0f, -36f, "dB"),
        ParameterModel(1, "Floor", "Gate", -60f, 0f, -48f, "dB"),
        ParameterModel(2, "Attack", "Env", 0f, 1f, 0.08f, "ms"),
        ParameterModel(3, "Hold", "Env", 0f, 1f, 0.25f, "ms"),
        ParameterModel(4, "Release", "Env", 0f, 1f, 0.35f, "ms")
    )

    fun defaultLimiterParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Gain", "Drive", 0f, 18f, 3.0f, "dB"),
        ParameterModel(1, "Ceiling", "Output", -12f, 0f, -0.3f, "dB"),
        ParameterModel(2, "Release", "Env", 0f, 1f, 0.30f, "ms"),
        ParameterModel(3, "Soft Clip", "Drive", 0f, 1f, 0.18f, "%")
    )

    fun defaultVinylTapeParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Warmth", "Tape", 0f, 1f, 0.45f, "%"),
        ParameterModel(1, "Wow/Flut", "Tape", 0f, 1f, 0.30f, "%"),
        ParameterModel(2, "Crackle", "Vinyl", 0f, 1f, 0.22f, "%"),
        ParameterModel(3, "Age", "Tone", 0f, 1f, 0.35f, "%"),
        ParameterModel(4, "Mix", "Output", 0f, 1f, 0.85f, "%")
    )

    fun defaultOttParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Depth", "OTT", 0f, 1f, 0.55f, "%"),
        ParameterModel(1, "Time", "OTT", 0f, 1f, 0.45f, "%"),
        ParameterModel(2, "Low", "Bands", -12f, 12f, 1.5f, "dB"),
        ParameterModel(3, "Mid", "Bands", -12f, 12f, 0.0f, "dB"),
        ParameterModel(4, "High", "Bands", -12f, 12f, 2.0f, "dB"),
        ParameterModel(5, "Out Gain", "Output", -12f, 12f, 0.0f, "dB")
    )

    fun defaultPlateReverbParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Pre-Delay", "Space", 0f, 1f, 0.15f, "ms"),
        ParameterModel(1, "Decay", "Space", 0f, 1f, 0.68f, "%"),
        ParameterModel(2, "Damping", "Tone", 0f, 1f, 0.38f, "%"),
        ParameterModel(3, "Mod", "Mod", 0f, 1f, 0.32f, "%"),
        ParameterModel(4, "Tone", "Tone", 0f, 1f, 0.62f, "%"),
        ParameterModel(5, "Mix", "Output", 0f, 1f, 0.35f, "%")
    )

    fun defaultSpringReverbParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Dwell", "Tank", 0f, 1f, 0.58f, "%"),
        ParameterModel(1, "Drip", "Tank", 0f, 1f, 0.52f, "%"),
        ParameterModel(2, "Tone", "Tone", 0f, 1f, 0.55f, "%"),
        ParameterModel(3, "Tension", "Tank", 0f, 1f, 0.45f, "%"),
        ParameterModel(4, "Mix", "Output", 0f, 1f, 0.36f, "%")
    )

    fun defaultFdnReverbParams(): List<ParameterModel> = listOf(
        ParameterModel(0, "Pre-Delay", "Space", 0f, 1f, 0.22f, "ms"),
        ParameterModel(1, "Decay", "Space", 0f, 1f, 0.82f, "%"),
        ParameterModel(2, "Size", "Space", 0f, 1f, 0.72f, "%"),
        ParameterModel(3, "Mod", "Mod", 0f, 1f, 0.42f, "%"),
        ParameterModel(4, "Air Damp", "Tone", 0f, 1f, 0.32f, "%"),
        ParameterModel(5, "Low Cut", "Tone", 0f, 1f, 0.28f, "Hz"),
        ParameterModel(6, "Mix", "Output", 0f, 1f, 0.42f, "%")
    )

    fun createBuiltinFxDevice(slotIndex: Int, pluginId: String): DeviceModel = when (pluginId) {
        BUILTIN_FILTER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_FILTER_PLUGIN_ID,
            displayName = "Studio Filter",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultFilterParams()
        )
        BUILTIN_REVERB_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_REVERB_PLUGIN_ID,
            displayName = "Hall Reverb",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultReverbParams()
        )
        BUILTIN_EQ3_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_EQ3_PLUGIN_ID,
            displayName = "3-Band EQ",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultEq3Params()
        )
        BUILTIN_COMP_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_COMP_PLUGIN_ID,
            displayName = "Studio Comp",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultCompressorParams()
        )
        BUILTIN_CHORUS_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_CHORUS_PLUGIN_ID,
            displayName = "Chorus Ensemble",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultChorusParams()
        )
        BUILTIN_DRIVE_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_DRIVE_PLUGIN_ID,
            displayName = "Tube Overdrive",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultDriveParams()
        )
        BUILTIN_PHASER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_PHASER_PLUGIN_ID,
            displayName = "Jet Phaser",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultPhaserParams()
        )
        BUILTIN_FLANGER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_FLANGER_PLUGIN_ID,
            displayName = "Tape Flanger",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultFlangerParams()
        )
        BUILTIN_TREMOLO_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_TREMOLO_PLUGIN_ID,
            displayName = "Auto-Pan & Tremolo",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultTremoloParams()
        )
        BUILTIN_SHIMMER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_SHIMMER_PLUGIN_ID,
            displayName = "Shimmer Reverb",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultShimmerParams()
        )
        BUILTIN_WIDENER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_WIDENER_PLUGIN_ID,
            displayName = "Stereo Imager",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultWidenerParams()
        )
        BUILTIN_EQ8_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_EQ8_PLUGIN_ID,
            displayName = "Pro EQ 8",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultEq8Params()
        )
        BUILTIN_AUTOFILTER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_AUTOFILTER_PLUGIN_ID,
            displayName = "Auto Filter",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultAutoFilterParams()
        )
        BUILTIN_GATE_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_GATE_PLUGIN_ID,
            displayName = "Noise Gate",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultGateParams()
        )
        BUILTIN_LIMITER_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_LIMITER_PLUGIN_ID,
            displayName = "Mastering Limiter",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultLimiterParams()
        )
        BUILTIN_VINYL_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_VINYL_PLUGIN_ID,
            displayName = "Tape & Vinyl",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultVinylTapeParams()
        )
        BUILTIN_OTT_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_OTT_PLUGIN_ID,
            displayName = "OTT Multiband",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultOttParams()
        )
        BUILTIN_PLATE_REVERB_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_PLATE_REVERB_PLUGIN_ID,
            displayName = "Studio Plate",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultPlateReverbParams()
        )
        BUILTIN_SPRING_REVERB_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_SPRING_REVERB_PLUGIN_ID,
            displayName = "Vintage Spring",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultSpringReverbParams()
        )
        BUILTIN_FDN_REVERB_PLUGIN_ID -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_FDN_REVERB_PLUGIN_ID,
            displayName = "Cloud FDN Reverb",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultFdnReverbParams()
        )
        else -> DeviceModel(
            slotIndex = slotIndex,
            pluginId = BUILTIN_DELAY_PLUGIN_ID,
            displayName = "Stereo Delay",
            isInstrument = false,
            backend = DeviceBackend.BUILTIN_FX,
            parameters = defaultDelayParams()
        )
    }

    fun defaultParamsForPlugin(pluginId: String, presetIndex: Int = 0): List<ParameterModel> = when (pluginId) {
        BUILTIN_PIANO_PLUGIN_ID     -> defaultPianoParams(presetIndex)
        BUILTIN_DRUMS_PLUGIN_ID     -> defaultDrumKitParams(presetIndex)
        BUILTIN_ORCHESTRA_PLUGIN_ID -> defaultOrchestraParams(presetIndex)
        BUILTIN_FM_PLUGIN_ID        -> defaultFmSynthParams(presetIndex)
        BUILTIN_PAD_PLUGIN_ID       -> defaultChoirPadParams(presetIndex)
        BUILTIN_GUITAR_PLUGIN_ID    -> defaultGuitarParams(presetIndex)
        BUILTIN_KEYS_PLUGIN_ID      -> defaultVintageKeysParams(presetIndex)
        BUILTIN_WORLD_PLUGIN_ID     -> defaultWorldEthnicParams(presetIndex)
        BUILTIN_SUB808_PLUGIN_ID    -> defaultSub808Params(presetIndex)
        BUILTIN_SOUNDFONT_PLUGIN_ID -> defaultSoundFontParams(bank = 0, program = presetIndex)
        BUILTIN_FILTER_PLUGIN_ID    -> defaultFilterParams()
        BUILTIN_REVERB_PLUGIN_ID    -> defaultReverbParams()
        BUILTIN_DELAY_PLUGIN_ID     -> defaultDelayParams()
        BUILTIN_EQ3_PLUGIN_ID       -> defaultEq3Params()
        BUILTIN_COMP_PLUGIN_ID      -> defaultCompressorParams()
        BUILTIN_CHORUS_PLUGIN_ID    -> defaultChorusParams()
        BUILTIN_DRIVE_PLUGIN_ID     -> defaultDriveParams()
        BUILTIN_PHASER_PLUGIN_ID    -> defaultPhaserParams()
        BUILTIN_FLANGER_PLUGIN_ID   -> defaultFlangerParams()
        BUILTIN_TREMOLO_PLUGIN_ID   -> defaultTremoloParams()
        BUILTIN_SHIMMER_PLUGIN_ID   -> defaultShimmerParams()
        BUILTIN_WIDENER_PLUGIN_ID   -> defaultWidenerParams()
        BUILTIN_EQ8_PLUGIN_ID       -> defaultEq8Params()
        BUILTIN_AUTOFILTER_PLUGIN_ID -> defaultAutoFilterParams()
        BUILTIN_GATE_PLUGIN_ID      -> defaultGateParams()
        BUILTIN_LIMITER_PLUGIN_ID   -> defaultLimiterParams()
        BUILTIN_VINYL_PLUGIN_ID     -> defaultVinylTapeParams()
        BUILTIN_OTT_PLUGIN_ID       -> defaultOttParams()
        BUILTIN_PLATE_REVERB_PLUGIN_ID  -> defaultPlateReverbParams()
        BUILTIN_SPRING_REVERB_PLUGIN_ID -> defaultSpringReverbParams()
        BUILTIN_FDN_REVERB_PLUGIN_ID    -> defaultFdnReverbParams()
        else -> defaultWavetableParams(presetIndex)
    }

    private var nextNoteId = 1L
    private fun note(pitch: Int, start: Double, dur: Double, vel: Float = 0.85f): MidiNoteModel =
        MidiNoteModel(id = nextNoteId++, pitch = pitch, startBeat = start, durationBeats = dur, velocity = vel)

    fun defaultWavetableParams(presetIndex: Int): List<ParameterModel> = listOf(
        ParameterModel(0, "OSC1 Table", "OSC1", 0f, 9f, when (presetIndex) { 1, 2 -> 1f; 3 -> 3f; 4 -> 4f; 5 -> 5f; 6 -> 6f; 7 -> 7f; 8 -> 8f; 9 -> 9f; else -> 0f }),
        ParameterModel(1, "OSC1 Morph", "OSC1", 0f, 1f, when (presetIndex) { 1 -> 0.75f; 2 -> 0.28f; 3 -> 0.40f; 4 -> 0.72f; 5 -> 0.65f; 6 -> 0.78f; 7 -> 0.44f; 8 -> 0.52f; 9 -> 0.58f; else -> 0.50f }, "%"),
        ParameterModel(2, "Unison", "OSC1", 1f, 7f, when (presetIndex) { 1, 5 -> 7f; 2 -> 2f; 3, 7 -> 5f; 4, 8, 9 -> 3f; else -> 1f }, "v"),
        ParameterModel(3, "Detune", "OSC1", 0f, 1f, when (presetIndex) { 1 -> 0.36f; 2 -> 0.12f; 3 -> 0.30f; 4 -> 0.18f; 5 -> 0.48f; 6 -> 0.10f; 7 -> 0.34f; 8 -> 0.16f; 9 -> 0.14f; else -> 0.10f }, "%"),
        ParameterModel(4, "OSC1 Level", "OSC1", 0f, 1f, 0.85f, "%"),
        ParameterModel(5, "OSC2 Table", "OSC2", 0f, 9f, when (presetIndex) { 5 -> 5f; 7 -> 3f; 8 -> 4f; 9 -> 9f; else -> 1f }),
        ParameterModel(6, "OSC2 Morph", "OSC2", 0f, 1f, 0.30f, "%"),
        ParameterModel(7, "OSC2 Semi", "OSC2", -24f, 24f, when (presetIndex) { 8, 9 -> 12f; else -> 0f }, "st"),
        ParameterModel(8, "OSC2 Level", "OSC2", 0f, 1f, when (presetIndex) { 7, 8, 9 -> 0.40f; else -> 0.35f }, "%"),
        ParameterModel(9, "Sub Level", "OSC", 0f, 1f, when (presetIndex) { 2 -> 0.65f; 6 -> 0.40f; else -> 0.25f }, "%"),
        ParameterModel(10, "Filter Mode", "Filter", 0f, 2f, 0f, ""),
        ParameterModel(11, "Cutoff", "Filter", 0f, 1f, when (presetIndex) { 1 -> 0.72f; 2 -> 0.34f; 3 -> 0.56f; 4 -> 0.42f; 5 -> 0.80f; 6 -> 0.28f; 7 -> 0.58f; 8 -> 0.76f; 9 -> 0.70f; else -> 0.75f }, "Hz"),
        ParameterModel(12, "Resonance", "Filter", 0f, 1f, when (presetIndex) { 6 -> 0.78f; else -> 0.25f }, "%"),
        ParameterModel(13, "Env -> Cut", "Filter", -1f, 1f, when (presetIndex) { 4 -> 0.65f; 2 -> 0.45f; 6 -> 0.86f; else -> 0.35f }, "%"),
        ParameterModel(14, "Attack", "Env1", 0f, 1f, when (presetIndex) { 3 -> 0.42f; 7 -> 0.48f; else -> 0.02f }, "s"),
        ParameterModel(15, "Amp Decay", "Env1", 0f, 1f, 0.32f, "s"),
        ParameterModel(16, "Amp Sustain", "Env1", 0f, 1f, when (presetIndex) { 8 -> 0.12f; 9 -> 0.95f; else -> 0.72f }, "%"),
        ParameterModel(17, "Release", "Env1", 0f, 1f, when (presetIndex) { 3 -> 0.52f; 7 -> 0.62f; 8 -> 0.45f; 9 -> 0.14f; else -> 0.24f }, "s"),
        ParameterModel(18, "Mod Attack", "Env2", 0f, 1f, 0.02f, "s"),
        ParameterModel(19, "Mod Decay", "Env2", 0f, 1f, 0.28f, "s"),
        ParameterModel(20, "Mod Sustain", "Env2", 0f, 1f, 0.20f, "%"),
        ParameterModel(21, "Mod Release", "Env2", 0f, 1f, 0.22f, "s"),
        ParameterModel(22, "LFO Rate", "LFO1", 0f, 1f, when (presetIndex) { 9 -> 0.54f; else -> 0.25f }, "Hz"),
        ParameterModel(23, "LFO -> Morph", "LFO1", 0f, 1f, when (presetIndex) { 3 -> 0.45f; 7 -> 0.42f; else -> 0.18f }, "%"),
        ParameterModel(24, "LFO -> Cutoff", "LFO1", 0f, 1f, when (presetIndex) { 8 -> 0.24f; else -> 0.08f }, "%"),
        ParameterModel(25, "Chorus", "FX", 0f, 1f, when (presetIndex) { 3 -> 0.48f; 5 -> 0.44f; 7 -> 0.58f; 9 -> 0.52f; else -> 0.25f }, "%"),
        ParameterModel(26, "Master", "Global", 0f, 1f, 0.78f, "%"),
        ParameterModel(27, "Preset", "Global", 0f, 9f, presetIndex.coerceIn(0, 9).toFloat()),
        ParameterModel(28, "OSC1 Warp", "OSC1", 0f, 1f, when (presetIndex) { 5 -> 0.42f; 6 -> 0.55f; 8 -> 0.36f; else -> 0f }, "%"),
        ParameterModel(29, "Noise", "OSC", 0f, 1f, when (presetIndex) { 5 -> 0.06f; 7 -> 0.08f; else -> 0f }, "%"),
        ParameterModel(30, "Filter Drive", "Filter", 0f, 1f, when (presetIndex) { 5 -> 0.28f; 6 -> 0.72f; 9 -> 0.24f; else -> 0f }, "%"),
        ParameterModel(31, "Glide", "Global", 0f, 1f, when (presetIndex) { 6 -> 0.28f; else -> 0f }, "s"),
        ParameterModel(32, "LFO Shape", "LFO1", 0f, 3f, when (presetIndex) { 6 -> 1f; 8 -> 2f; else -> 0f }, ""),
        ParameterModel(33, "LFO -> Pitch", "LFO1", 0f, 1f, when (presetIndex) { 7 -> 0.08f; else -> 0f }, "%"),
        ParameterModel(34, "Unison Width", "OSC1", 0f, 1f, when (presetIndex) { 5 -> 0.95f; 7 -> 0.92f; 9 -> 0.82f; else -> 0.75f }, "%"),
        ParameterModel(35, "Voice Mode", "Global", 0f, 1f, when (presetIndex) { 6 -> 1f; else -> 0f }, "")
    )

    fun createNewWavetableTrack(index: Int, name: String, colorHex: Long, presetIndex: Int = 1): TrackModel =
        TrackModel(
            index = index,
            name = name,
            colorHex = colorHex,
            trackUid = "midi_${System.nanoTime()}_$index",
            trackType = TrackType.MIDI,
            volume = 0.80f,
            sendDelay = 0.0f,
            sendReverb = 0.0f,
            clips = emptyList(),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "IridesWave Synth",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(presetIndex)
                )
            )
        )

    fun createNewAudioTrack(index: Int, name: String, colorHex: Long): TrackModel =
        TrackModel(
            index = index,
            name = name,
            colorHex = colorHex,
            trackUid = "aud_${System.nanoTime()}_$index",
            trackType = TrackType.AUDIO,
            volume = 0.85f,
            sendDelay = 0.0f,
            sendReverb = 0.0f,
            clips = emptyList(),
            devices = emptyList()
        )

    fun createNewVocalTrack(
        index: Int,
        name: String,
        colorHex: Long,
        voicebank: OpenUtauVoicebank = OpenUtauBuiltinVoicebanks.bundled.first()
    ): TrackModel =
        TrackModel(
            index = index,
            name = name,
            colorHex = colorHex,
            trackUid = "voc_${System.nanoTime()}_$index",
            trackType = TrackType.VOCAL,
            volume = 0.88f,
            sendDelay = 0.0f,
            sendReverb = 0.0f,
            clips = emptyList(),
            devices = listOf(createOpenUtauVocalDevice(0, voicebank))
        )

    fun createNewGroupTrack(index: Int, name: String, colorHex: Long): TrackModel =
        TrackModel(
            index = index,
            name = name,
            colorHex = colorHex,
            trackUid = "grp_${System.nanoTime()}_$index",
            trackType = TrackType.GROUP,
            volume = 1.0f,
            sendDelay = 0.0f,
            sendReverb = 0.0f,
            clips = emptyList(),
            devices = emptyList()
        )

    fun createStarterSession(): DawProjectModel {
        val bassTrack = TrackModel(
            index = 0,
            name = "Sub Bass",
            colorHex = 0xFFC8929A,
            volume = 0.88f,
            sendDelay = 0.05f,
            sendReverb = 0.05f,
            clips = listOf(
                MidiClipModel(
                    id = "bass_intro", name = "Bass Intro", colorHex = 0xFFC8929A,
                    startBeat = 0.0, lengthBeats = 16.0, loopLengthBeats = 8.0,
                    notes = listOf(
                        note(45, 0.0, 0.75, 0.95f), note(45, 1.0, 0.75, 0.85f),
                        note(45, 2.0, 0.75, 0.90f), note(48, 3.0, 0.75, 0.88f),
                        note(41, 4.0, 0.75, 0.95f), note(41, 5.0, 0.75, 0.85f),
                        note(43, 6.0, 0.75, 0.90f), note(43, 7.0, 0.75, 0.88f)
                    )
                ),
                MidiClipModel(
                    id = "bass_drop", name = "Bass Drop", colorHex = 0xFFBC808A,
                    startBeat = 16.0, lengthBeats = 16.0, loopLengthBeats = 8.0,
                    notes = listOf(
                        note(45, 0.0, 0.45, 1.0f), note(45, 0.5, 0.45, 0.85f), note(48, 1.5, 0.45, 0.90f),
                        note(50, 2.0, 0.75, 0.92f), note(48, 3.0, 0.75, 0.88f),
                        note(41, 4.0, 0.45, 0.98f), note(41, 4.5, 0.45, 0.85f), note(43, 5.5, 0.45, 0.90f),
                        note(43, 6.0, 0.75, 0.94f), note(40, 7.0, 0.75, 0.90f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "Wavetable · Sub",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(2)
                )
            )
        )

        val padTrack = TrackModel(
            index = 1,
            name = "Formant Pad",
            colorHex = 0xFF879ED1,
            volume = 0.74f,
            sendDelay = 0.18f,
            sendReverb = 0.42f,
            clips = listOf(
                MidiClipModel(
                    id = "pad_chords", name = "Am9 - Fmaj7 - G6", colorHex = 0xFF879ED1,
                    startBeat = 0.0, lengthBeats = 32.0, loopLengthBeats = 16.0,
                    notes = listOf(
                        // Bar 1-2: Am9
                        note(57, 0.0, 7.5, 0.75f), note(60, 0.0, 7.5, 0.75f),
                        note(64, 0.0, 7.5, 0.75f), note(71, 0.0, 7.5, 0.70f),
                        // Bar 3: Fmaj7
                        note(53, 8.0, 3.8, 0.75f), note(57, 8.0, 3.8, 0.75f),
                        note(60, 8.0, 3.8, 0.75f), note(64, 8.0, 3.8, 0.70f),
                        // Bar 4: G6
                        note(55, 12.0, 3.8, 0.75f), note(59, 12.0, 3.8, 0.75f),
                        note(62, 12.0, 3.8, 0.75f), note(64, 12.0, 3.8, 0.70f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "Wavetable · Pad",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(3)
                )
            )
        )

        val arpTrack = TrackModel(
            index = 2,
            name = "Glass Arp",
            colorHex = 0xFF88A89B,
            volume = 0.78f,
            pan = 0.22f,
            sendDelay = 0.40f,
            sendReverb = 0.25f,
            clips = listOf(
                MidiClipModel(
                    id = "arp_pattern", name = "Pluck Arp", colorHex = 0xFF88A89B,
                    startBeat = 8.0, lengthBeats = 24.0, loopLengthBeats = 4.0,
                    notes = listOf(69, 72, 76, 79, 76, 72, 69, 64).mapIndexed { i, p ->
                        note(p, i * 0.5, 0.35, 0.82f)
                    }
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "Wavetable · Pluck",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(4)
                )
            )
        )

        val leadTrack = TrackModel(
            index = 3,
            name = "Super Lead",
            colorHex = 0xFFCBB590,
            volume = 0.80f,
            pan = -0.15f,
            armed = true,
            sendDelay = 0.28f,
            sendReverb = 0.30f,
            clips = listOf(
                MidiClipModel(
                    id = "lead_hook", name = "Main Hook", colorHex = 0xFFCBB590,
                    startBeat = 16.0, lengthBeats = 16.0, loopLengthBeats = 8.0,
                    notes = listOf(
                        note(76, 0.0, 1.25, 0.90f),
                        note(79, 1.5, 0.75, 0.88f),
                        note(81, 2.5, 1.25, 0.92f),
                        note(79, 4.0, 1.0, 0.85f),
                        note(76, 5.0, 1.0, 0.85f),
                        note(72, 6.0, 1.75, 0.88f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "Wavetable · Lead",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(1)
                )
            )
        )

        return DawProjectModel(
            name = "Demo Session",
            bpm = 124.0,
            totalBars = 16,
            loopEnabled = true,
            loopStartBeat = 0.0,
            loopEndBeat = 32.0,
            metronomeEnabled = false,
            masterVolume = 0.90f,
            tracks = listOf(bassTrack, padTrack, arpTrack, leadTrack)
        )
    }

    fun createBlankProject(
        name: String = "Untitled",
        firstTrackName: String = "Wavetable 1",
        defaultTrackType: TrackType = TrackType.MIDI,
        defaultVocalVoicebank: OpenUtauVoicebank = OpenUtauBuiltinVoicebanks.bundled.first()
    ): DawProjectModel {
        val firstTrack = when (defaultTrackType) {
            TrackType.AUDIO -> createNewAudioTrack(
                index = 0,
                name = if (firstTrackName == "Wavetable 1") "Audio 1" else firstTrackName,
                colorHex = 0xFFCBB590
            ).copy(armed = true)
            TrackType.VOCAL -> createNewVocalTrack(
                index = 0,
                name = if (firstTrackName == "Wavetable 1") "Vocal 1" else firstTrackName,
                colorHex = 0xFFD492B4,
                voicebank = defaultVocalVoicebank
            ).copy(armed = true)
            else -> createNewWavetableTrack(
                index = 0,
                name = firstTrackName,
                colorHex = 0xFF56B6C2,
                presetIndex = 1
            ).copy(armed = true)
        }
        return DawProjectModel(
            name = name,
            bpm = 120.0,
            totalBars = 16,
            loopEnabled = true,
            loopStartBeat = 0.0,
            loopEndBeat = 16.0,
            metronomeEnabled = false,
            masterVolume = 0.90f,
            tracks = listOf(firstTrack)
        )
    }

    fun createAmbientTemplate(): DawProjectModel {
        val droneTrack = TrackModel(
            index = 0,
            name = "Deep Drone · 极光低频",
            colorHex = 0xFF61AFEF,
            volume = 0.78f,
            sendDelay = 0.20f,
            sendReverb = 0.55f,
            clips = listOf(
                MidiClipModel(
                    id = "amb_drone", name = "Drone Root", colorHex = 0xFF61AFEF,
                    startBeat = 0.0, lengthBeats = 32.0, loopLengthBeats = 16.0,
                    notes = listOf(
                        note(38, 0.0, 7.8, 0.85f),
                        note(45, 0.0, 7.8, 0.65f),
                        note(34, 8.0, 7.8, 0.85f),
                        note(41, 8.0, 7.8, 0.65f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "IridesWave Synth · Sub",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(2)
                )
            )
        )

        val padTrack = TrackModel(
            index = 1,
            name = "Nebula Pad · 星云铺底",
            colorHex = 0xFFC678DD,
            volume = 0.76f,
            armed = true,
            sendDelay = 0.38f,
            sendReverb = 0.72f,
            clips = listOf(
                MidiClipModel(
                    id = "amb_pad", name = "Dm9 - Bbmaj7", colorHex = 0xFFC678DD,
                    startBeat = 0.0, lengthBeats = 32.0, loopLengthBeats = 16.0,
                    notes = listOf(
                        note(62, 0.0, 7.8, 0.72f), note(65, 0.0, 7.8, 0.70f),
                        note(69, 0.0, 7.8, 0.70f), note(76, 0.0, 7.8, 0.66f),
                        note(58, 8.0, 7.8, 0.72f), note(62, 8.0, 7.8, 0.70f),
                        note(65, 8.0, 7.8, 0.70f), note(72, 8.0, 7.8, 0.66f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "IridesWave Synth · Pad",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(3)
                )
            )
        )

        val chimeTrack = TrackModel(
            index = 2,
            name = "Crystal Bell · 晶体音色",
            colorHex = 0xFF2DD4BF,
            volume = 0.68f,
            pan = 0.18f,
            sendDelay = 0.56f,
            sendReverb = 0.62f,
            clips = listOf(
                MidiClipModel(
                    id = "amb_bell", name = "Sparse Plucks", colorHex = 0xFF2DD4BF,
                    startBeat = 4.0, lengthBeats = 28.0, loopLengthBeats = 8.0,
                    notes = listOf(
                        note(74, 0.0, 1.5, 0.78f),
                        note(81, 2.0, 1.5, 0.74f),
                        note(76, 4.5, 1.5, 0.76f),
                        note(72, 6.5, 1.2, 0.70f)
                    )
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = IRIDES_WAVETABLE_PLUGIN_ID,
                    displayName = "IridesWave Synth · Pluck",
                    isInstrument = true,
                    backend = DeviceBackend.BUILTIN_WAVETABLE_AAP,
                    parameters = defaultWavetableParams(4)
                )
            )
        )

        return DawProjectModel(
            name = "Aurora Ambient",
            bpm = 96.0,
            totalBars = 16,
            loopEnabled = true,
            loopStartBeat = 0.0,
            loopEndBeat = 32.0,
            metronomeEnabled = false,
            masterVolume = 0.88f,
            tracks = listOf(droneTrack, padTrack, chimeTrack)
        )
    }
}

data class FxPresetSpec(
    val id: String,
    val pluginId: String,
    val nameZh: String,
    val nameEn: String,
    val subtitleZh: String,
    val subtitleEn: String,
    val paramValues: Map<Int, Float>
)

object ReverbPresetCatalog {
    val allPresets: List<FxPresetSpec> = listOf(
        // --- Studio Plate (4) : 0=Pre-Delay, 1=Decay, 2=Damping, 3=Mod, 4=Tone, 5=Mix ---
        FxPresetSpec(
            id = "plate_vocal_silk",
            pluginId = DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID,
            nameZh = "人声丝绒板",
            nameEn = "Vocal Silk Plate",
            subtitleZh = "清晰预延迟与丝滑高频尾巴",
            subtitleEn = "Clean pre-delay with silky vocal tail",
            paramValues = mapOf(0 to 0.24f, 1 to 0.66f, 2 to 0.34f, 3 to 0.38f, 4 to 0.70f, 5 to 0.30f)
        ),
        FxPresetSpec(
            id = "plate_snare_snap_140",
            pluginId = DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID,
            nameZh = "军鼓瞬态板",
            nameEn = "Snare Snap 140",
            subtitleZh = "高密度短尾凸显军鼓敲击感",
            subtitleEn = "Dense tight splash for punchy drums",
            paramValues = mapOf(0 to 0.08f, 1 to 0.34f, 2 to 0.28f, 3 to 0.20f, 4 to 0.68f, 5 to 0.34f)
        ),
        FxPresetSpec(
            id = "plate_bright_pop",
            pluginId = DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID,
            nameZh = "流行明亮板",
            nameEn = "Bright Pop Plate",
            subtitleZh = "空气感十足的宽广现代金属板",
            subtitleEn = "Airy modern shimmer plate sheen",
            paramValues = mapOf(0 to 0.20f, 1 to 0.72f, 2 to 0.18f, 3 to 0.44f, 4 to 0.88f, 5 to 0.36f)
        ),
        FxPresetSpec(
            id = "plate_dark_velvet_140",
            pluginId = DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID,
            nameZh = "暗暖复古板",
            nameEn = "Dark Velvet 140",
            subtitleZh = "温暖阻尼尾音，贴合钢琴与弦乐",
            subtitleEn = "Warm damped EMT-style tail for keys",
            paramValues = mapOf(0 to 0.16f, 1 to 0.76f, 2 to 0.68f, 3 to 0.36f, 4 to 0.30f, 5 to 0.40f)
        ),

        // --- Vintage Spring (4) : 0=Dwell, 1=Drip, 2=Tone, 3=Tension, 4=Mix ---
        FxPresetSpec(
            id = "spring_surf_guitar",
            pluginId = DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID,
            nameZh = "冲浪吉他弹跳",
            nameEn = "Surf Guitar Drip",
            subtitleZh = "标志性清脆色散滴水弹跳音色",
            subtitleEn = "Iconic bouncy chirp & bright twang",
            paramValues = mapOf(0 to 0.64f, 1 to 0.84f, 2 to 0.78f, 3 to 0.56f, 4 to 0.44f)
        ),
        FxPresetSpec(
            id = "spring_dub_reggae",
            pluginId = DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID,
            nameZh = "雷鬼 Dub 飞溅",
            nameEn = "Dub Reggae Splash",
            subtitleZh = "深长共振飞溅尾音，暗暖迷幻",
            subtitleEn = "Deep moody splash with long coil ring",
            paramValues = mapOf(0 to 0.88f, 1 to 0.72f, 2 to 0.34f, 3 to 0.24f, 4 to 0.52f)
        ),
        FxPresetSpec(
            id = "spring_warm_amp_tank",
            pluginId = DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID,
            nameZh = "暖管音箱槽",
            nameEn = "Warm Amp Tank",
            subtitleZh = "复古电子管组合音箱自然空间",
            subtitleEn = "Balanced vintage combo amp reverb",
            paramValues = mapOf(0 to 0.46f, 1 to 0.42f, 2 to 0.48f, 3 to 0.50f, 4 to 0.30f)
        ),
        FxPresetSpec(
            id = "spring_lofi_dusty",
            pluginId = DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID,
            nameZh = "复古 Lo-Fi 弹簧",
            nameEn = "Lo-Fi Dusty Spring",
            subtitleZh = "松弛暗沉的旧磁带风味弹簧槽",
            subtitleEn = "Loose dark resonant vintage spring",
            paramValues = mapOf(0 to 0.62f, 1 to 0.58f, 2 to 0.22f, 3 to 0.18f, 4 to 0.40f)
        ),

        // --- Cloud FDN Reverb (5) : 0=Pre-Delay, 1=Decay, 2=Size, 3=Mod, 4=Air Damp, 5=Low Cut, 6=Mix ---
        FxPresetSpec(
            id = "fdn_grand_cathedral",
            pluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID,
            nameZh = "宏伟大教堂",
            nameEn = "Grand Cathedral",
            subtitleZh = "穹顶石壁长尾与恢弘立体声扩散",
            subtitleEn = "Soaring stone sanctuary decay & width",
            paramValues = mapOf(0 to 0.28f, 1 to 0.86f, 2 to 0.90f, 3 to 0.40f, 4 to 0.38f, 5 to 0.30f, 6 to 0.46f)
        ),
        FxPresetSpec(
            id = "fdn_infinite_cloud",
            pluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID,
            nameZh = "无尽云端漫游",
            nameEn = "Infinite Cloud Bloom",
            subtitleZh = "超长调制丝绒云团，氛围配乐神器",
            subtitleEn = "Lush endless modulated cloud bed",
            paramValues = mapOf(0 to 0.36f, 1 to 0.98f, 2 to 0.96f, 3 to 0.72f, 4 to 0.24f, 5 to 0.36f, 6 to 0.62f)
        ),
        FxPresetSpec(
            id = "fdn_cinematic_scoring",
            pluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID,
            nameZh = "电影配乐厅",
            nameEn = "Cinematic Scoring Stage",
            subtitleZh = "通透干净的管弦乐大舞台空间感",
            subtitleEn = "Wide transparent orchestral stage",
            paramValues = mapOf(0 to 0.20f, 1 to 0.72f, 2 to 0.78f, 3 to 0.30f, 4 to 0.32f, 5 to 0.28f, 6 to 0.38f)
        ),
        FxPresetSpec(
            id = "fdn_intimate_wood",
            pluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID,
            nameZh = "亲密木质房",
            nameEn = "Intimate Wood Room",
            subtitleZh = "贴耳自然的小房间早期融合反射",
            subtitleEn = "Natural warm close wooden room",
            paramValues = mapOf(0 to 0.06f, 1 to 0.26f, 2 to 0.18f, 3 to 0.14f, 4 to 0.56f, 5 to 0.20f, 6 to 0.26f)
        ),
        FxPresetSpec(
            id = "fdn_abyssal_cavern",
            pluginId = DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID,
            nameZh = "深渊暗穴",
            nameEn = "Abyssal Cavern",
            subtitleZh = "强高频吸收与深邃低沉的洞穴回响",
            subtitleEn = "Dark deep subterranean cavern wash",
            paramValues = mapOf(0 to 0.42f, 1 to 0.92f, 2 to 1.00f, 3 to 0.52f, 4 to 0.82f, 5 to 0.10f, 6 to 0.56f)
        ),

        // --- Shimmer Reverb (4) : 0=Decay, 1=Shimmer, 2=Damping, 3=Tone, 4=Mix ---
        FxPresetSpec(
            id = "shimmer_angelic_pad",
            pluginId = DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID,
            nameZh = "天使八度铺底",
            nameEn = "Angelic Octave Pad",
            subtitleZh = "升八度空灵光晕交织丝滑长尾",
            subtitleEn = "Lush octave-up bloom for ambient pads",
            paramValues = mapOf(0 to 0.88f, 1 to 0.76f, 2 to 0.30f, 3 to 0.78f, 4 to 0.52f)
        ),
        FxPresetSpec(
            id = "shimmer_vocal_halo",
            pluginId = DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID,
            nameZh = "梦幻人声光环",
            nameEn = "Dreamy Vocal Halo",
            subtitleZh = "克制而晶莹的高频微光人声衬底",
            subtitleEn = "Subtle ethereal glow behind vocals",
            paramValues = mapOf(0 to 0.74f, 1 to 0.38f, 2 to 0.42f, 3 to 0.68f, 4 to 0.30f)
        ),
        FxPresetSpec(
            id = "shimmer_crystal_starlight",
            pluginId = DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID,
            nameZh = "星光晶体尾音",
            nameEn = "Crystal Starlight",
            subtitleZh = "通透明亮的星辰高频闪烁尾音",
            subtitleEn = "Sparkling bright celestial trails",
            paramValues = mapOf(0 to 0.84f, 1 to 0.88f, 2 to 0.14f, 3 to 0.94f, 4 to 0.48f)
        ),
        FxPresetSpec(
            id = "shimmer_cosmic_organ",
            pluginId = DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID,
            nameZh = "宇宙管风琴",
            nameEn = "Cosmic Organ Tail",
            subtitleZh = "宏大柔和的升八度管风琴圣殿尾音",
            subtitleEn = "Vast warm harmonic cathedral swell",
            paramValues = mapOf(0 to 0.95f, 1 to 0.60f, 2 to 0.48f, 3 to 0.52f, 4 to 0.58f)
        ),

        // --- Hall Reverb (4) : 0=Room, 1=Damp, 2=Width, 3=Mix ---
        FxPresetSpec(
            id = "hall_symphony_concert",
            pluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID,
            nameZh = "交响音乐厅",
            nameEn = "Symphony Concert Hall",
            subtitleZh = "宽阔庄重的经典音乐厅自然混响",
            subtitleEn = "Classic expansive concert hall space",
            paramValues = mapOf(0 to 0.84f, 1 to 0.36f, 2 to 0.94f, 3 to 0.38f)
        ),
        FxPresetSpec(
            id = "hall_tight_studio",
            pluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID,
            nameZh = "紧致录音室",
            nameEn = "Tight Studio Chamber",
            subtitleZh = "干净利落的中小型混音室黏合感",
            subtitleEn = "Focused glue for dry studio mixes",
            paramValues = mapOf(0 to 0.34f, 1 to 0.44f, 2 to 0.72f, 3 to 0.24f)
        ),
        FxPresetSpec(
            id = "hall_warm_jazz",
            pluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID,
            nameZh = "暖调爵士吧",
            nameEn = "Warm Jazz Club",
            subtitleZh = "柔和暗暖的小型俱乐部现场氛围",
            subtitleEn = "Smoky warm intimate club ambience",
            paramValues = mapOf(0 to 0.52f, 1 to 0.70f, 2 to 0.64f, 3 to 0.32f)
        ),
        FxPresetSpec(
            id = "hall_wide_arena",
            pluginId = DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID,
            nameZh = "宽广体育馆",
            nameEn = "Wide Arena Wash",
            subtitleZh = "巨型开放声场与极宽立体声铺满感",
            subtitleEn = "Huge open stadium tail and width",
            paramValues = mapOf(0 to 0.96f, 1 to 0.26f, 2 to 1.00f, 3 to 0.48f)
        )
    )

    fun presetsForPlugin(pluginId: String): List<FxPresetSpec> =
        allPresets.filter { it.pluginId == pluginId }
}
