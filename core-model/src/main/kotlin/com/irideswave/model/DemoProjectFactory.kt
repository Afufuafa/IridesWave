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
        else -> defaultWavetableParams(presetIndex)
    }

    private var nextNoteId = 1L
    private fun note(pitch: Int, start: Double, dur: Double, vel: Float = 0.85f): MidiNoteModel =
        MidiNoteModel(id = nextNoteId++, pitch = pitch, startBeat = start, durationBeats = dur, velocity = vel)

    fun defaultWavetableParams(presetIndex: Int): List<ParameterModel> = listOf(
        ParameterModel(0, "OSC1 Table", "OSC1", 0f, 4f, when (presetIndex) { 1, 2 -> 1f; 3 -> 3f; 4 -> 4f; else -> 0f }),
        ParameterModel(1, "OSC1 Morph", "OSC1", 0f, 1f, when (presetIndex) { 1 -> 0.75f; 2 -> 0.28f; 3 -> 0.40f; 4 -> 0.72f; else -> 0.50f }, "%"),
        ParameterModel(2, "Unison", "OSC1", 1f, 7f, when (presetIndex) { 1 -> 7f; 2 -> 2f; 3 -> 5f; 4 -> 3f; else -> 1f }, "v"),
        ParameterModel(3, "Detune", "OSC1", 0f, 1f, when (presetIndex) { 1 -> 0.36f; 2 -> 0.12f; 3 -> 0.30f; 4 -> 0.18f; else -> 0.10f }, "%"),
        ParameterModel(11, "Cutoff", "Filter", 0f, 1f, when (presetIndex) { 1 -> 0.72f; 2 -> 0.34f; 3 -> 0.56f; 4 -> 0.42f; else -> 0.75f }, "Hz"),
        ParameterModel(12, "Resonance", "Filter", 0f, 1f, 0.25f, "%"),
        ParameterModel(13, "Env -> Cut", "Filter", -1f, 1f, when (presetIndex) { 4 -> 0.65f; 2 -> 0.45f; else -> 0.35f }, "%"),
        ParameterModel(14, "Attack", "Env1", 0f, 1f, if (presetIndex == 3) 0.42f else 0.02f, "s"),
        ParameterModel(17, "Release", "Env1", 0f, 1f, if (presetIndex == 3) 0.52f else 0.24f, "s"),
        ParameterModel(22, "LFO Rate", "LFO1", 0f, 1f, 0.25f, "Hz"),
        ParameterModel(23, "LFO -> Morph", "LFO1", 0f, 1f, if (presetIndex == 3) 0.45f else 0.18f, "%"),
        ParameterModel(25, "Chorus", "FX", 0f, 1f, if (presetIndex == 3) 0.48f else 0.25f, "%"),
        ParameterModel(27, "Preset", "Global", 0f, 4f, presetIndex.toFloat())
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
