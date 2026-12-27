package com.irideswave.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DawModelsTest {

    @Test
    fun starterArrangementHasValidTracksAndClips() {
        val project = DemoProjectFactory.createStarterSession()
        assertEquals(4, project.tracks.size)
        assertEquals(124.0, project.bpm, 1e-6)
        assertTrue(project.loopEnabled)
        assertTrue(project.tracks.all { it.devices.isNotEmpty() && it.clips.isNotEmpty() })
        assertTrue(project.tracks.any { it.armed })
    }

    @Test
    fun parameterNormalizationRoundtripsCleanly() {
        val param = ParameterModel(
            id = 7, name = "Semi", group = "OSC2",
            minValue = -24f, maxValue = 24f, value = 12f
        )
        assertEquals(0.75f, param.normalized(), 1e-4f)
        val updated = param.withNormalized(0.25f)
        assertEquals(-12f, updated.value, 1e-4f)
    }

    @Test
    fun undoRedoHistoryWorksReliably() {
        val p0 = DemoProjectFactory.createStarterSession()
        val history = ProjectHistory(p0)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        val p1 = p0.copy(bpm = 132.0)
        val p2 = p1.copy(name = "Renamed Song")
        history.commit(p1)
        history.commit(p2)

        assertTrue(history.canUndo)
        assertEquals(2, history.undoCount)

        val u1 = history.undo()
        assertNotNull(u1)
        assertEquals(132.0, u1!!.bpm, 1e-6)
        assertEquals(p0.name, u1.name)
        assertTrue(history.canRedo)

        val u2 = history.undo()
        assertEquals(124.0, u2!!.bpm, 1e-6)
        assertFalse(history.canUndo)

        val r1 = history.redo()
        assertEquals(132.0, r1!!.bpm, 1e-6)
    }

    @Test
    fun projectAndSettingsJsonRoundtrip() {
        val original = DemoProjectFactory.createStarterSession()
        val encoded = ProjectSerializer.encodeProject(original)
        val decoded = ProjectSerializer.decodeProject(encoded)

        assertEquals(original.name, decoded.name)
        assertEquals(original.bpm, decoded.bpm, 1e-6)
        assertEquals(original.tracks.size, decoded.tracks.size)
        assertEquals(original.tracks[0].clips.size, decoded.tracks[0].clips.size)
        assertEquals(original.tracks[1].clips[0].notes.size, decoded.tracks[1].clips[0].notes.size)
        assertEquals(original.tracks[2].pan, decoded.tracks[2].pan, 1e-4f)

        val settings = DawSettingsModel(
            language = AppLanguage.EN,
            surfaceSkin = SurfaceSkin.MORANDI_LIGHT,
            accentPreset = AccentPreset.MORANDI_SAGE,
            uiScale = 1.15f,
            uiButtonScale = 1.10f,
            uiSpacingScale = 0.85f,
            trackColorMode = TrackColorMode.FIXED,
            fixedTrackColorHex = 0xFFC8929A,
            trackColorPalette = TrackColorPalette.WARM_SUNSET,
            layout = WorkspaceLayoutConfig(trackHeaderWidthDp = 290f, bottomPanelRatio = 0.45f)
        )
        val decodedSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(settings.language, decodedSettings.language)
        assertEquals(settings.surfaceSkin, decodedSettings.surfaceSkin)
        assertEquals(settings.accentPreset, decodedSettings.accentPreset)
        assertEquals(1.15f, decodedSettings.uiScale, 0.01f)
        assertEquals(1.10f, decodedSettings.uiButtonScale, 0.01f)
        assertEquals(0.85f, decodedSettings.uiSpacingScale, 0.01f)
        assertEquals(TrackColorMode.FIXED, decodedSettings.trackColorMode)
        assertEquals(0xFFC8929A, decodedSettings.fixedTrackColorHex)
        assertEquals(TrackColorPalette.WARM_SUNSET, decodedSettings.trackColorPalette)
        assertEquals(290f, decodedSettings.layout.trackHeaderWidthDp, 0.1f)
        assertEquals(0.45f, decodedSettings.layout.bottomPanelRatio, 0.01f)

        // UI zoom now reaches 60% and the button/spacing coefficients clamp to their documented ranges.
        val clampedSettings = ProjectSerializer.decodeSettings(
            ProjectSerializer.encodeSettings(
                DawSettingsModel(uiScale = 0.50f, uiButtonScale = 1.50f, uiSpacingScale = 0.30f)
            )
        )
        assertEquals(0.60f, clampedSettings.uiScale, 1e-4f)
        assertEquals(1.20f, clampedSettings.uiButtonScale, 1e-4f)
        assertEquals(0.60f, clampedSettings.uiSpacingScale, 1e-4f)
    }

    @Test
    fun trackColorResolverHonorsFixedAndPaletteModes() {
        val fixedSettings = DawSettingsModel(
            trackColorMode = TrackColorMode.FIXED,
            fixedTrackColorHex = 0xFF88A89B
        )
        assertEquals(0xFF88A89B, TrackColorResolver.resolveNewTrackColor(fixedSettings))

        val paletteSettings = DawSettingsModel(
            trackColorMode = TrackColorMode.RANDOM_PALETTE,
            trackColorPalette = TrackColorPalette.MORANDI
        )
        val picked = TrackColorResolver.resolveNewTrackColor(paletteSettings)
        assertTrue(picked in TrackColorPalette.MORANDI.swatches)
    }

    @Test
    fun midiRecorderCapturesQuantizesAndAlignsToBars() {
        val recorder = MidiRecorder()
        recorder.start(trackIndex = 1, startBeat = 4.2, quantizeBeats = 0.25)
        recorder.onNoteOn(60, 0.9f, 4.26)
        recorder.onNoteOff(60, 5.02)
        recorder.onNoteOn(64, 0.85f, 5.51)
        // Leave note 64 held when stopping -> must auto-close cleanly!
        val preview = recorder.updatePlayhead(6.5)
        assertNotNull(preview)
        assertEquals(2, preview!!.notes.size)

        val clip = recorder.stopAndFinalize(
            endBeat = 6.5,
            clipId = "rec_1",
            clipName = "Take 1",
            colorHex = 0xFFEF5350
        )
        assertNotNull(clip)
        // Clip now starts at the EXACT armed record position (4.2), not the bar line (4.0), and the
        // visible length is the exact recorded span while loopLengthBeats stays bar-aligned for looping.
        assertEquals(4.2, clip!!.startBeat, 1e-6)
        assertEquals(2.3, clip.lengthBeats, 1e-6)
        assertEquals(4.0, clip.loopLengthBeats, 1e-6)
        assertEquals(2, clip.notes.size)
        assertEquals(60, clip.notes[0].pitch)
        assertEquals(0.05, clip.notes[0].startBeat, 1e-6)
        assertEquals(64, clip.notes[1].pitch)
        assertEquals(1.3, clip.notes[1].startBeat, 1e-6)
    }

    @Test
    fun mutuallyExclusiveClipsSplitAndTrimCleanly() {
        val base = MidiClipModel(
            id = "c1", name = "Long", colorHex = 0xFF879ED1,
            startBeat = 0.0, lengthBeats = 16.0, loopLengthBeats = 16.0, looping = false,
            notes = listOf(
                MidiNoteModel(1, 60, 1.0, 1.0),
                MidiNoteModel(2, 64, 6.0, 1.0),
                MidiNoteModel(3, 67, 13.0, 1.0)
            )
        )
        val overlay = MidiClipModel(
            id = "c2", name = "Middle", colorHex = 0xFFC8929A,
            startBeat = 4.0, lengthBeats = 4.0, loopLengthBeats = 4.0
        )
        val resolved = ClipArrangementOps.resolveNonOverlapping(listOf(base), listOf(overlay))
        assertEquals(3, resolved.size)
        assertEquals(0.0, resolved[0].startBeat, 1e-6)
        assertEquals(4.0, resolved[0].lengthBeats, 1e-6)
        assertEquals(4.0, resolved[1].startBeat, 1e-6)
        assertEquals(4.0, resolved[1].lengthBeats, 1e-6)
        assertEquals(8.0, resolved[2].startBeat, 1e-6)
        assertEquals(8.0, resolved[2].lengthBeats, 1e-6)
        // Right fragment note at abs 13.0 -> relative 5.0
        assertEquals(1, resolved[2].notes.size)
        assertEquals(5.0, resolved[2].notes[0].startBeat, 1e-6)
    }

    @Test
    fun mergeClipsAndMagneticSnapWorkAccurately() {
        val c1 = MidiClipModel("a", "A", 0xFF879ED1, startBeat = 0.0, lengthBeats = 4.0, loopLengthBeats = 4.0,
            notes = listOf(MidiNoteModel(1, 60, 0.0, 1.0)))
        val c2 = MidiClipModel("b", "B", 0xFF879ED1, startBeat = 8.0, lengthBeats = 4.0, loopLengthBeats = 4.0,
            notes = listOf(MidiNoteModel(2, 67, 1.0, 1.0)))
        val merged = ClipArrangementOps.mergeClips(listOf(c1, c2), "m1", "Merged")
        assertNotNull(merged)
        assertEquals(0.0, merged!!.startBeat, 1e-6)
        assertEquals(12.0, merged.lengthBeats, 1e-6)
        assertEquals(2, merged.notes.size)
        assertEquals(9.0, merged.notes[1].startBeat, 1e-6)

        // Magnetic snap: free mode returns raw beat unchanged
        assertEquals(1.37, ClipArrangementOps.magneticSnap(1.37, 0.0, true, 1.0f), 1e-6)
        // Strict snap (1.0) snaps to nearest 1.0 beat
        assertEquals(1.0, ClipArrangementOps.magneticSnap(1.37, 1.0, true, 1.0f), 1e-6)
        // Low sensitivity (0.3 -> radius 0.15) keeps 1.37 free, snaps 1.08 to 1.0
        assertEquals(1.37, ClipArrangementOps.magneticSnap(1.37, 1.0, true, 0.3f), 1e-6)
        assertEquals(1.0, ClipArrangementOps.magneticSnap(1.08, 1.0, true, 0.3f), 1e-6)
    }

    @Test
    fun midiFileExporterAndFoldersRoundtripCleanly() {
        val project = DemoProjectFactory.createStarterSession().copy(workTimeSeconds = 1234L, editCount = 42)
        val decoded = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(project))
        assertEquals(1234L, decoded.workTimeSeconds)
        assertEquals(42, decoded.editCount)

        val midBytes = MidiFileExporter.encodeProjectToMidi(project)
        assertTrue(midBytes.size > 32)
        assertEquals('M'.code.toByte(), midBytes[0])
        assertEquals('T'.code.toByte(), midBytes[1])
        assertEquals('h'.code.toByte(), midBytes[2])
        assertEquals('d'.code.toByte(), midBytes[3])

        val folders = listOf(ProjectFolder("f1", "EDM", 0xFF879ED1), ProjectFolder("f2", "Ambient", 0xFF88A89B))
        val assigns = mapOf("Demo.irides" to "f1")
        val (dFolders, dAssigns) = ProjectSerializer.decodeFolders(ProjectSerializer.encodeFolders(folders, assigns))
        assertEquals(2, dFolders.size)
        assertEquals("EDM", dFolders[0].name)
        assertEquals("f1", dAssigns["Demo.irides"])

        val settings = DawSettingsModel(
            animationSpeed = AnimationSpeed.OFF,
            uiScale = 1.15f,
            pianoSustainMode = PianoSustainMode.TOGGLE,
            pianoAftertouchEnabled = true,
            pianoAftertouchYTarget = PianoAftertouchYTarget.POLY_AFTERTOUCH,
            pianoAftertouchXTarget = PianoAftertouchXTarget.CC1_VIBRATO,
            pianoVibratoRangeSemitones = 1.25f,
            pianoAftertouchSensitivity = 1.4f,
            clipDoubleTapAction = ClipDoubleTapAction.CONTEXT_MENU,
            layout = WorkspaceLayoutConfig(pianoHeightDp = 480f, pianoDualRow = true)
        )
        val decodedSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(AnimationSpeed.OFF, decodedSettings.animationSpeed)
        assertEquals(1.15f, decodedSettings.uiScale, 1e-4f)
        assertEquals(PianoSustainMode.TOGGLE, decodedSettings.pianoSustainMode)
        assertTrue(decodedSettings.pianoAftertouchEnabled)
        assertEquals(PianoAftertouchYTarget.POLY_AFTERTOUCH, decodedSettings.pianoAftertouchYTarget)
        assertEquals(PianoAftertouchXTarget.CC1_VIBRATO, decodedSettings.pianoAftertouchXTarget)
        assertEquals(1.25f, decodedSettings.pianoVibratoRangeSemitones, 1e-4f)
        assertEquals(1.4f, decodedSettings.pianoAftertouchSensitivity, 1e-4f)
        assertEquals(ClipDoubleTapAction.CONTEXT_MENU, decodedSettings.clipDoubleTapAction)
        assertEquals(480f, decodedSettings.layout.pianoHeightDp, 1e-4f)
        assertTrue(decodedSettings.layout.pianoDualRow)

        assertTrue(ScaleType.MAJOR.containsPitch(60, 0))   // C4 in C Major
        assertFalse(ScaleType.MAJOR.containsPitch(61, 0))  // C#4 not in C Major
        assertTrue(ScaleType.MINOR.containsPitch(63, 0))   // D#4/Eb4 in C Minor
    }

    @Test
    fun globalTimeSigAndScaleCascadeOnlyToMatchingClipsAndOverdubPreservesNotes() {
        val clipDefault = MidiClipModel(
            id = "c1", name = "Default", colorHex = 0xFF879ED1,
            startBeat = 0.0, lengthBeats = 4.0,
            timeSigNumerator = 4, timeSigDenominator = 4,
            scaleEnabled = false, scaleRoot = 0, scaleType = ScaleType.MAJOR,
            envelopes = listOf(ClipEnvelopeLane(EnvelopeParamType.FILTER_CUTOFF, listOf(EnvelopePoint(0.0, 0.2f), EnvelopePoint(4.0, 0.9f)))),
            notes = listOf(MidiNoteModel(1, 60, 0.0, 1.0))
        )
        val clipCustom = MidiClipModel(
            id = "c2", name = "Custom", colorHex = 0xFF88A89B,
            startBeat = 4.0, lengthBeats = 3.0,
            timeSigNumerator = 3, timeSigDenominator = 4,
            scaleEnabled = true, scaleRoot = 9, scaleType = ScaleType.MINOR,
            notes = listOf(MidiNoteModel(2, 64, 0.0, 1.0))
        )
        val proj = DawProjectModel(
            name = "SyncTest",
            timeSigNumerator = 4,
            timeSigDenominator = 4,
            scaleEnabled = false,
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR,
            tracks = listOf(TrackModel(0, "T1", 0xFF879ED1, clips = listOf(clipDefault, clipCustom)))
        )

        // Global Time Signature change: 4/4 -> 6/8 cascades to clipDefault ONLY, leaves clipCustom at 3/4!
        val afterTs = ClipArrangementOps.applyGlobalTimeSignature(proj, 6, 8)
        assertEquals(6, afterTs.timeSigNumerator)
        assertEquals(8, afterTs.timeSigDenominator)
        assertEquals(6, afterTs.tracks[0].clips[0].timeSigNumerator)
        assertEquals(8, afterTs.tracks[0].clips[0].timeSigDenominator)
        assertEquals(3, afterTs.tracks[0].clips[1].timeSigNumerator)
        assertEquals(4, afterTs.tracks[0].clips[1].timeSigDenominator)

        // Global Scale change: cascades to clipDefault ONLY, leaves clipCustom at A Minor!
        val afterScale = ClipArrangementOps.applyGlobalScale(afterTs, true, 2, ScaleType.DORIAN)
        assertTrue(afterScale.tracks[0].clips[0].scaleEnabled)
        assertEquals(2, afterScale.tracks[0].clips[0].scaleRoot)
        assertEquals(ScaleType.DORIAN, afterScale.tracks[0].clips[0].scaleType)
        assertEquals(9, afterScale.tracks[0].clips[1].scaleRoot)
        assertEquals(ScaleType.MINOR, afterScale.tracks[0].clips[1].scaleType)

        // Overdub merges new recorded note into clipDefault WITHOUT erasing original pitch 60
        val rec = MidiClipModel(
            id = "rec", name = "Rec", colorHex = 0xFF879ED1,
            startBeat = 1.0, lengthBeats = 2.0,
            notes = listOf(MidiNoteModel(99, 67, 0.5, 1.0))
        )
        val (overdubbed, _) = ClipArrangementOps.overdubMergeClip(listOf(clipDefault), rec)
        assertEquals(1, overdubbed.size)
        assertEquals(2, overdubbed[0].notes.size)
        assertTrue(overdubbed[0].notes.any { it.pitch == 60 })
        assertTrue(overdubbed[0].notes.any { it.pitch == 67 })

        // Envelope & Global TimeSig/Scale survive JSON roundtrip
        val rt = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(afterScale))
        assertEquals(6, rt.timeSigNumerator)
        assertEquals(8, rt.timeSigDenominator)
        assertEquals(ScaleType.DORIAN, rt.scaleType)
        assertEquals(1, rt.tracks[0].clips[0].envelopes.size)
        assertEquals(2, rt.tracks[0].clips[0].envelopes[0].points.size)
    }

    @Test
    fun historyTimelineLimitJumpAndTrackGroupsRoundtrip() {
        val base = DemoProjectFactory.createStarterSession()
        val history = ProjectHistory(base, maxSteps = 8)
        for (i in 1..12) {
            history.commit(base.copy(bpm = 120.0 + i), label = "Step $i")
        }
        // Max 8 undo steps + 1 base = 9 entries
        assertEquals(9, history.entries().size)
        assertEquals(8, history.currentIndex)
        assertEquals("Step 12", history.entries().last().label)

        val jumped = history.jumpTo(3)
        assertNotNull(jumped)
        assertEquals(3, history.currentIndex)
        assertEquals(history.entries()[3].snapshot.bpm, jumped!!.bpm, 1e-6)

        history.setMaxSteps(16)
        assertEquals(16, history.maxSteps)

        val grp = DemoProjectFactory.createNewGroupTrack(0, "Synth Bus", 0xFFCBB590).copy(
            devices = listOf(
                DemoProjectFactory.createBuiltinFxDevice(0, DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID),
                DemoProjectFactory.createBuiltinFxDevice(1, DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID)
            )
        )
        val audio = DemoProjectFactory.createNewAudioTrack(1, "Vocal Audio", 0xFF88A89B).copy(
            groupId = grp.trackUid
        )
        val proj = DawProjectModel(name = "GroupFxTest", tracks = listOf(grp, audio))
        val rt = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        // GROUP tracks are migrated to real buses on load: no group row survives, its FX move onto the
        // bus and the member is wired into it.
        assertEquals(1, rt.tracks.size)
        assertEquals(TrackType.AUDIO, rt.tracks[0].trackType)
        assertNull(rt.tracks[0].groupId)
        assertEquals(grp.trackUid, rt.tracks[0].mixRoute.output)
        val groupBus = rt.mixBuses.single()
        assertEquals(grp.trackUid, groupBus.id)
        assertEquals(MixBusKind.GROUP, groupBus.kind)
        assertEquals(2, groupBus.devices.size)
        assertEquals(DeviceBackend.BUILTIN_FX, groupBus.devices[0].backend)

        val settings = DawSettingsModel(
            maxUndoSteps = 128,
            resourceGroups = listOf("Favorites", "Leads"),
            resourceGroupAssignments = mapOf("synth_preset_0" to "Favorites")
        )
        val rtSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(128, rtSettings.maxUndoSteps)
        assertEquals(listOf("Favorites", "Leads"), rtSettings.resourceGroups)
        assertEquals("Favorites", rtSettings.resourceGroupAssignments["synth_preset_0"])
    }

    @Test
    fun batchTrackReorderDeviceBypassScaleSnapAndWaveformSettingsRoundtrip() {
        val t0 = DemoProjectFactory.createNewWavetableTrack(0, "T0", 0xFF88A89B)
        val t1 = DemoProjectFactory.createNewAudioTrack(1, "T1", 0xFFCBB590)
        val t2 = DemoProjectFactory.createNewWavetableTrack(2, "T2", 0xFFC8929A)
        val t3 = DemoProjectFactory.createNewAudioTrack(3, "T3", 0xFF8CA6DB)

        val reordered = ClipArrangementOps.reorderTracksBatch(listOf(t0, t1, t2, t3), setOf(0, 2), targetIndex = 3)
        assertEquals(listOf("T1", "T0", "T2", "T3"), reordered.map { it.name })
        assertEquals(listOf(0, 1, 2, 3), reordered.map { it.index })

        // Scale auto-snap: C Major (C, D, E, F, G, A, B) -> C# (61) snaps to C (60), F# (66) snaps to F (65)
        assertEquals(60, ScaleType.MAJOR.snapToNearestInScale(60, 0))
        assertEquals(60, ScaleType.MAJOR.snapToNearestInScale(61, 0))
        assertEquals(65, ScaleType.MAJOR.snapToNearestInScale(66, 0))

        // Device bypass serialization
        val bypassedFilter = DemoProjectFactory.createBuiltinFxDevice(1, DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID)
            .copy(bypassed = true)
        val proj = DawProjectModel(name = "BypassTest", tracks = listOf(t0.copy(devices = t0.devices + bypassedFilter)))
        val decodedProj = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        assertEquals(true, decodedProj.tracks[0].devices.last().bypassed)

        // Waveform style & detail serialization
        val settings = DawSettingsModel(
            waveformStyle = WaveformStyle.HOLLOW_LINE,
            waveformDetail = WaveformDetail.ULTRA
        )
        val decodedSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(WaveformStyle.HOLLOW_LINE, decodedSettings.waveformStyle)
        assertEquals(WaveformDetail.ULTRA, decodedSettings.waveformDetail)
    }

    @Test
    fun fourFingerGestureIoRoutingAndNewInstrumentsFxRoundtrip() {
        val piano = DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_PIANO_PLUGIN_ID, 2)
        val drums = DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, 1)
        val orch = DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_ORCHESTRA_PLUGIN_ID, 3)
        val eq3 = DemoProjectFactory.createBuiltinFxDevice(1, DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID)
        val comp = DemoProjectFactory.createBuiltinFxDevice(2, DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID)
        val chorus = DemoProjectFactory.createBuiltinFxDevice(3, DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID)
        val drive = DemoProjectFactory.createBuiltinFxDevice(4, DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID)

        assertEquals(DeviceBackend.BUILTIN_INSTRUMENT, piano.backend)
        assertEquals(DeviceBackend.BUILTIN_INSTRUMENT, drums.backend)
        assertEquals(DeviceBackend.BUILTIN_INSTRUMENT, orch.backend)

        val trk = DemoProjectFactory.createNewWavetableTrack(0, "OrchBus", 0xFF88A89B)
            .copy(devices = listOf(piano, eq3, comp, chorus, drive))
        val proj = DawProjectModel(name = "InstFxSuite", tracks = listOf(trk))
        val decodedProj = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        assertEquals(5, decodedProj.tracks[0].devices.size)
        assertEquals(DeviceBackend.BUILTIN_INSTRUMENT, decodedProj.tracks[0].devices[0].backend)
        assertEquals(DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID, decodedProj.tracks[0].devices[1].pluginId)
        assertEquals(DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID, decodedProj.tracks[0].devices[4].pluginId)

        val settings = DawSettingsModel(
            fourFingerSwipeAction = GestureAction.TOGGLE_RECORD,
            audioOutputDeviceId = 42,
            audioInputDeviceId = 19,
            audioInputChannelMode = AudioInputChannelMode.STEREO,
            midiInputDeviceId = 7,
            midiInputChannel = 3
        )
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(GestureAction.TOGGLE_RECORD, rt.fourFingerSwipeAction)
        assertEquals(42, rt.audioOutputDeviceId)
        assertEquals(19, rt.audioInputDeviceId)
        assertEquals(AudioInputChannelMode.STEREO, rt.audioInputChannelMode)
        assertEquals(7, rt.midiInputDeviceId)
        assertEquals(3, rt.midiInputChannel)
    }

    @Test
    fun chordDetectionAndFunctionalHarmonyPrediction() {
        // C major triad (C4, E4, G4)
        val cMaj = ChordHarmonyEngine.detectChord(setOf(60, 64, 67))
        assertNotNull(cMaj)
        assertEquals("C", cMaj!!.symbol)
        assertEquals(ChordQuality.MAJOR, cMaj.quality)

        // A minor 7th (A3, C4, E4, G4)
        val am7 = ChordHarmonyEngine.detectChord(setOf(57, 60, 64, 67))
        assertNotNull(am7)
        assertEquals("Am7", am7!!.symbol)
        assertEquals(ChordQuality.MIN7, am7.quality)

        // First inversion slash chord: C/E (E3, G3, C4)
        val cOverE = ChordHarmonyEngine.detectChord(setOf(52, 55, 60))
        assertNotNull(cOverE)
        assertEquals("C/E", cOverE!!.symbol)

        // Functional progression prediction in C major after C (I)
        val nextAfterI = ChordHarmonyEngine.predictNextChords(
            currentChord = cMaj,
            scaleEnabled = true,
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR
        )
        assertEquals(4, nextAfterI.size)
        assertTrue(nextAfterI.any { it.symbol == "F" || it.symbol == "G" || it.symbol == "Am" })
        assertTrue(nextAfterI.all { it.midiVoicing().size >= 3 })

        // Active pitch extraction at playhead (including looped clip wrap-around)
        val clip = MidiClipModel(
            id = "c1",
            name = "Chords",
            colorHex = 0xFF8CA6DB,
            startBeat = 4.0,
            lengthBeats = 8.0,
            loopLengthBeats = 4.0,
            looping = true,
            notes = listOf(
                MidiNoteModel(pitch = 60, startBeat = 0.0, durationBeats = 2.0, velocity = 0.8f),
                MidiNoteModel(pitch = 64, startBeat = 0.0, durationBeats = 2.0, velocity = 0.8f),
                MidiNoteModel(pitch = 67, startBeat = 0.0, durationBeats = 2.0, velocity = 0.8f)
            )
        )
        assertEquals(setOf(60, 64, 67), ChordHarmonyEngine.activePitchesInClipAtBeat(clip, 4.5).toSet())
        assertEquals(setOf(60, 64, 67), ChordHarmonyEngine.activePitchesInClipAtBeat(clip, 8.5).toSet())
        assertTrue(ChordHarmonyEngine.activePitchesInClipAtBeat(clip, 6.5).isEmpty())
    }

    @Test
    fun flexSyncMetadataAndMarkersJsonRoundtrip() {
        val audioClip = MidiClipModel(
            id = "flex1",
            name = "Breakbeat",
            colorHex = 0xFF88A89B,
            startBeat = 0.0,
            lengthBeats = 8.0,
            audioFilePath = "/tmp/break.wav",
            audioDurationSec = 4.0,
            flexEnabled = true,
            flexMode = FlexSyncMode.TONAL_SMOOTH,
            flexOriginalBpm = 112.0,
            flexPitchSemitones = -3.0f,
            flexMarkers = listOf(
                FlexMarker(sourceSec = 1.0, targetBeat = 2.0),
                FlexMarker(sourceSec = 2.1, targetBeat = 4.0)
            )
        )
        val trk = DemoProjectFactory.createNewAudioTrack(0, "Drums", 0xFF88A89B)
            .copy(clips = listOf(audioClip))
        val proj = DawProjectModel(name = "FlexTest", bpm = 128.0, tracks = listOf(trk))
        val decoded = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        val rtClip = decoded.tracks[0].clips[0]
        assertTrue(rtClip.flexEnabled)
        assertEquals(FlexSyncMode.TONAL_SMOOTH, rtClip.flexMode)
        assertEquals(112.0, rtClip.flexOriginalBpm, 1e-6)
        assertEquals(-3.0f, rtClip.flexPitchSemitones, 1e-4f)
        assertEquals(2, rtClip.flexMarkers.size)
        assertEquals(2.1, rtClip.flexMarkers[1].sourceSec, 1e-6)
        assertEquals(4.0, rtClip.flexMarkers[1].targetBeat, 1e-6)
    }

    @Test
    fun normalizeNotesToScaleSnapsOutOfScaleNotesCleanly() {
        val n1 = MidiNoteModel(id = 1L, pitch = 60, startBeat = 0.0, durationBeats = 1.0, velocity = 0.8f) // C4 (in C major)
        val n2 = MidiNoteModel(id = 2L, pitch = 61, startBeat = 1.0, durationBeats = 1.0, velocity = 0.8f) // C#4 -> C4 or D4
        val n3 = MidiNoteModel(id = 3L, pitch = 66, startBeat = 2.0, durationBeats = 1.0, velocity = 0.8f) // F#4 -> F4 or G4
        val allNorm = ClipArrangementOps.normalizeNotesToScale(
            notes = listOf(n1, n2, n3),
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR
        )
        assertTrue(allNorm.all { ScaleType.MAJOR.containsPitch(it.pitch, 0) })
        assertEquals(60, allNorm[0].pitch)

        // Selective normalize leaves unselected out-of-scale notes untouched
        val selNorm = ClipArrangementOps.normalizeNotesToScale(
            notes = listOf(n1, n2, n3),
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR,
            selectedIds = setOf(2L)
        )
        assertTrue(ScaleType.MAJOR.containsPitch(selNorm[1].pitch, 0))
        assertEquals(66, selNorm[2].pitch)
    }

    @Test
    fun aiConfigSettingsJsonRoundtrip() {
        val ds = LlmProviderProfile(
            id = "deepseek",
            displayName = "DeepSeek",
            protocol = LlmApiProtocol.OPENAI_COMPLETIONS,
            baseUrl = "https://api.deepseek.com",
            apiKey = "sk-deepseek-only",
            models = listOf("deepseek-chat", "deepseek-reasoner")
        )
        val customRelay = LlmProviderProfile(
            id = "custom-relay",
            displayName = "My Relay",
            protocol = LlmApiProtocol.ANTHROPIC_MESSAGES,
            baseUrl = "https://relay.example.com",
            apiKey = "sk-relay-separate",
            models = listOf("claude-sonnet-4-20250514"),
            isCustom = true
        )
        val cfg = AiApiConfig(
            enabled = true,
            activeProviderId = "custom-relay",
            activeModelId = "claude-sonnet-4-20250514",
            temperature = 0.65f,
            providers = listOf(ds, customRelay)
        )
        val settings = DawSettingsModel(aiConfig = cfg)
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(true, decoded.aiConfig.enabled)
        assertEquals("custom-relay", decoded.aiConfig.activeProviderId)
        assertEquals("claude-sonnet-4-20250514", decoded.aiConfig.activeModelId)
        assertEquals(2, decoded.aiConfig.providers.size)
        // Verify strict per-provider API key & URL isolation
        assertEquals("sk-deepseek-only", decoded.aiConfig.providers[0].apiKey)
        assertEquals("sk-relay-separate", decoded.aiConfig.providers[1].apiKey)
        assertEquals(LlmApiProtocol.ANTHROPIC_MESSAGES, decoded.aiConfig.providers[1].protocol)
        assertEquals(0.65f, decoded.aiConfig.temperature, 1e-3f)
        assertTrue(decoded.aiConfig.isConfigured)
    }

    @Test
    fun llmEndpointResolverNormalizesOfficialAndRelayUrls() {
        // Bare DeepSeek domain -> /v1/chat/completions & /v1/models
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            LlmEndpointResolver.resolveRequestUrl("https://api.deepseek.com", LlmApiProtocol.OPENAI_COMPLETIONS, "deepseek-chat")
        )
        assertEquals(
            "https://api.deepseek.com/v1/models",
            LlmEndpointResolver.resolveModelsListUrl("https://api.deepseek.com", LlmApiProtocol.OPENAI_COMPLETIONS)
        )
        // Bare relay domain without scheme -> auto https:// + /v1/chat/completions
        assertEquals(
            "https://relay.example.com/v1/chat/completions",
            LlmEndpointResolver.resolveRequestUrl("relay.example.com/", LlmApiProtocol.OPENAI_COMPLETIONS, "gpt-4.1-mini")
        )
        // Already includes /v1 -> do not double-append /v1
        assertEquals(
            "https://relay.example.com/v1/chat/completions",
            LlmEndpointResolver.resolveRequestUrl("https://relay.example.com/v1", LlmApiProtocol.OPENAI_COMPLETIONS, "gpt-4.1-mini")
        )
        // Exact URL override with '#'
        assertEquals(
            "https://custom.proxy/my-chat",
            LlmEndpointResolver.resolveRequestUrl("https://custom.proxy/my-chat#", LlmApiProtocol.OPENAI_COMPLETIONS, "m1")
        )
        // Anthropic Messages & DeepSeek Anthropic endpoint
        assertEquals(
            "https://api.deepseek.com/anthropic/v1/messages",
            LlmEndpointResolver.resolveRequestUrl("https://api.deepseek.com/anthropic", LlmApiProtocol.ANTHROPIC_MESSAGES, "deepseek-chat")
        )
        // Google Gemini Native
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            LlmEndpointResolver.resolveRequestUrl("https://generativelanguage.googleapis.com/v1beta", LlmApiProtocol.GOOGLE_GEMINI, "gemini-2.5-flash")
        )
        // API key sanitization strips accidental newlines and duplicate Bearer prefix
        val dirtyProv = LlmProviderProfile(
            id = "test",
            displayName = "Test",
            baseUrl = "https://api.deepseek.com",
            apiKey = "  Bearer sk-12345\r\n"
        )
        assertEquals("sk-12345", dirtyProv.cleanApiKey)
    }

    @Test
    fun dawAiProtocolParsesThinkWrappedJsonAndExecutesAtomically() {
        val rawLlm = """
            <think>Let's craft a warm pad track and tune track 0 filter.</think>
            ```json
            {
              "summary": "Add Lo-Fi Pad & Warm Synth",
              "explanation": "Created a lush choir pad chord track and softened cutoff on track 0.",
              "actions": [
                {
                  "type": "create_midi_track",
                  "trackName": "AI Warm Pad",
                  "instrument": "choir-pad",
                  "clipName": "7th Chords",
                  "startBeat": 0.0,
                  "lengthBeats": 8.0,
                  "notes": [
                    {"p": 60, "s": 0.0, "d": 4.0, "v": 0.78},
                    {"p": 64, "s": 0.0, "d": 4.0, "v": 0.75},
                    {"p": 67, "s": 0.0, "d": 4.0, "v": 0.75},
                    {"p": 71, "s": 0.0, "d": 4.0, "v": 0.72}
                  ]
                },
                {
                  "type": "set_device_params",
                  "trackIndex": 0,
                  "slot": 0,
                  "params": [
                    {"name": "Cutoff", "norm": 0.42}
                  ]
                },
                {
                  "type": "add_fx",
                  "trackIndex": 0,
                  "fx": "reverb"
                },
                {
                  "type": "set_clip_automation",
                  "trackIndex": 0,
                  "param": "FILTER_CUTOFF",
                  "points": [{"b": 0.0, "v": 0.25}, {"b": 8.0, "v": 0.85}]
                }
              ]
            }
            ```
        """.trimIndent()

        val plan = DawAiProtocol.parsePlanFromLlmText(rawLlm)
        assertNotNull(plan)
        assertEquals("Add Lo-Fi Pad & Warm Synth", plan!!.summary)
        assertEquals(4, plan.actions.size)

        val starter = DemoProjectFactory.createStarterSession()
        val melodyCtx = DawAiContextBuilder.buildPromptContext(starter, 0, starter.tracks[0].clips.firstOrNull()?.id, 0.0, userPrompt = "写一段四小节旋律和鼓")
        assertTrue(melodyCtx.contains("CTX:bpm="))
        // Token optimization: non-sound-design prompts skip verbose synth parameter tables!
        assertFalse(melodyCtx.contains("SEL_PARAMS"))
        val synthCtx = DawAiContextBuilder.buildPromptContext(starter, 0, starter.tracks[0].clips.firstOrNull()?.id, 0.0, userPrompt = "把合成器音色调温暖一点")
        assertTrue(synthCtx.contains("SEL_PARAMS"))

        // Verify compact [p,s,d,v] tuple + loopLen parsing & execution
        val loopJson = """{"summary":"4-Bar Drum Groove","explanation":"Compact loop","actions":[{"type":"create_midi_track","trackName":"Drums","instrument":"drum-kit","lengthBeats":16,"loopLen":4,"notes":[[36,0,0.5,0.95],[42,0.5,0.25,0.7],[38,1,0.5,0.9]]}]}"""
        val loopPlan = DawAiProtocol.parsePlanFromLlmText(loopJson)
        assertNotNull(loopPlan)
        val loopApplied = DawAiCommandExecutor.applyPlan(starter, loopPlan!!, DawSettingsModel(), 0, null)
        val drumClip = loopApplied.updatedProject.tracks.last().clips.first()
        assertEquals(16.0, drumClip.lengthBeats, 1e-6)
        assertEquals(4.0, drumClip.loopLengthBeats, 1e-6)
        assertTrue(drumClip.looping)

        // Verify pricing catalog estimates cost for Gemini Hydrogen & DeepSeek
        val dsCost = LlmPricingCatalog.computeCostUsd("deepseek-chat", 1000, 1000)
        assertNotNull(dsCost)
        assertTrue(dsCost!! > 0.0)
        val gemCost = LlmPricingCatalog.computeCostUsd("gemini-hydrogen", 1000, 1000)
        assertNotNull(gemCost)
        assertTrue(gemCost!! > dsCost)

        // Verify full DAW edit/delete/clip-options/loop/meter/auto-naming execution
        val fullCtrlJson = """
            {
              "summary": "Edit Notes, Meter & Loop",
              "explanation": "Transposed track 0, tightened loop and meter.",
              "projectName": "Midnight Breeze",
              "actions": [
                {"type":"modify_clip_notes","trackIndex":0,"transpose":2,"velocitySet":0.9},
                {"type":"update_clip_options","trackIndex":0,"clipName":"Main Riff","loopLen":4,"looping":true},
                {"type":"set_project_meta","bpm":116,"timeSigNumerator":3,"timeSigDenominator":4,"loopEnabled":true,"loopStartBeat":0,"loopEndBeat":12},
                {"type":"delete_track","trackIndex":3}
              ]
            }
        """.trimIndent()
        val ctrlPlan = DawAiProtocol.parsePlanFromLlmText(fullCtrlJson)
        assertNotNull(ctrlPlan)
        assertEquals(4, ctrlPlan!!.actions.size)
        val autoNameSettings = DawSettingsModel(aiConfig = AiApiConfig(autoNameProject = true))
        val ctrlRes = DawAiCommandExecutor.applyPlan(starter, ctrlPlan, autoNameSettings, 0, starter.tracks[0].clips.first().id)
        assertEquals("Midnight Breeze", ctrlRes.updatedProject.name)
        assertEquals(116.0, ctrlRes.updatedProject.bpm, 1e-6)
        assertEquals(3, ctrlRes.updatedProject.timeSigNumerator)
        assertEquals(12.0, ctrlRes.updatedProject.loopEndBeat, 1e-6)
        assertEquals(starter.tracks.size - 1, ctrlRes.updatedProject.tracks.size)
        assertEquals("Main Riff", ctrlRes.updatedProject.tracks[0].clips.first().name)
        assertEquals(0.9f, ctrlRes.updatedProject.tracks[0].clips.first().notes.first().velocity, 1e-3f)

        val applied = DawAiCommandExecutor.applyPlan(
            project = starter,
            plan = plan,
            settings = DawSettingsModel(),
            selectedTrackIndex = 0,
            selectedClipId = starter.tracks[0].clips.firstOrNull()?.id
        )
        assertEquals(starter.tracks.size + 1, applied.updatedProject.tracks.size)
        assertTrue(applied.requiresFullReload)
        val newTrack = applied.updatedProject.tracks.last()
        assertEquals("AI Warm Pad", newTrack.name)
        assertEquals(4, newTrack.clips.first().notes.size)
        assertTrue(applied.updatedProject.tracks[0].devices.any { it.pluginId == DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID })
        val cutoffEnv = applied.updatedProject.tracks[0].clips.first().envelopes.firstOrNull { it.param == EnvelopeParamType.FILTER_CUTOFF }
        assertNotNull(cutoffEnv)
        assertEquals(2, cutoffEnv!!.points.size)
    }

    @Test
    fun midiFileImporterParsesExportedSmfAndPatchAuditionBuildsProbe() {
        val starter = DemoProjectFactory.createStarterSession()
        val smfBytes = MidiFileExporter.encodeProjectToMidi(starter)
        val parsed = MidiFileImporter.parseSmf(smfBytes)
        assertNotNull(parsed)
        assertEquals(starter.bpm, parsed!!.bpm, 0.2)
        assertTrue(parsed.tracks.isNotEmpty())
        val compactCtx = parsed.toCompactAiContext("demo.mid")
        assertTrue(compactCtx.contains("ATTACHED_MIDI(demo.mid)"))

        // Track 0 is Sub Bass (Wavetable preset 2) -> gets 5-note low bass audition groove
        val bassProbe = DawAiContextBuilder.buildInstrumentAuditionProject(starter.tracks[0])
        assertEquals(1, bassProbe.tracks.size)
        assertEquals(5, bassProbe.tracks[0].clips.first().notes.size)
        // Track 1 is melodic/chord -> gets 10-note expressive arpeggio + chord showcase
        val melodicProbe = DawAiContextBuilder.buildInstrumentAuditionProject(starter.tracks[1])
        assertEquals(10, melodicProbe.tracks[0].clips.first().notes.size)

        val drumTrack = DemoProjectFactory.createNewWavetableTrack(0, "Drums", 0xFF88A89B).copy(
            devices = listOf(DemoProjectFactory.createBuiltinInstrumentDevice(0, DemoProjectFactory.BUILTIN_DRUMS_PLUGIN_ID, 0))
        )
        val drumProbe = DawAiContextBuilder.buildInstrumentAuditionProject(drumTrack)
        assertEquals(13, drumProbe.tracks[0].clips.first().notes.size)
    }

    @Test
    fun newBuiltinInstrumentsAndLayoutPlayheadSettingsRoundtrip() {
        val newPluginIds = listOf(
            DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID,
            DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID,
            DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID,
            DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID
        )
        newPluginIds.forEach { pid ->
            val dev = DemoProjectFactory.createBuiltinInstrumentDevice(0, pid, presetIndex = 2)
            assertEquals(pid, dev.pluginId)
            assertEquals(DeviceBackend.BUILTIN_INSTRUMENT, dev.backend)
            assertEquals(6, dev.parameters.size)
            assertEquals(2f, dev.parameters.first { it.id == 0 }.value, 1e-4f)
            assertEquals(6, DemoProjectFactory.defaultParamsForPlugin(pid, 2).size)
        }

        // Verify AI protocol instrument mapping for all 4 new instruments via DawAiProtocol + DawAiCommandExecutor
        val baseProj = DemoProjectFactory.createStarterSession()
        val addJson = """
            {
              "summary": "Add 4 new instruments",
              "actions": [
                {"type":"create_midi_track","trackName":"Gtr","instrument":"guitar","presetIndex":1,"notes":[[60,0,1,0.8]]},
                {"type":"create_midi_track","trackName":"EP","instrument":"keys","presetIndex":0,"notes":[[64,0,1,0.8]]},
                {"type":"create_midi_track","trackName":"Guzheng","instrument":"world","presetIndex":0,"notes":[[67,0,1,0.8]]},
                {"type":"create_midi_track","trackName":"808","instrument":"sub-808","presetIndex":2,"notes":[[36,0,2,0.9]]}
              ]
            }
        """.trimIndent()
        val addPlan = DawAiProtocol.parsePlanFromLlmText(addJson)
        assertNotNull(addPlan)
        val applied = DawAiCommandExecutor.applyPlan(
            project = baseProj,
            plan = addPlan!!,
            settings = DawSettingsModel(),
            selectedTrackIndex = 0,
            selectedClipId = baseProj.tracks[0].clips.firstOrNull()?.id
        )
        val addedTracks = applied.updatedProject.tracks.takeLast(4)
        assertEquals(DemoProjectFactory.BUILTIN_GUITAR_PLUGIN_ID, addedTracks[0].devices.first().pluginId)
        assertEquals(DemoProjectFactory.BUILTIN_KEYS_PLUGIN_ID, addedTracks[1].devices.first().pluginId)
        assertEquals(DemoProjectFactory.BUILTIN_WORLD_PLUGIN_ID, addedTracks[2].devices.first().pluginId)
        assertEquals(DemoProjectFactory.BUILTIN_SUB808_PLUGIN_ID, addedTracks[3].devices.first().pluginId)

        // Verify PlayheadFollowMode & WorkspaceLayoutConfig.showAiAssistant serialization roundtrip
        val settings = DawSettingsModel(
            playheadFollowMode = PlayheadFollowMode.SMOOTH_FOLLOW,
            autoSaveEnabled = true,
            autoSaveIntervalSec = 180,
            layout = WorkspaceLayoutConfig(showResourceBrowser = false, showAiAssistant = true)
        )
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(PlayheadFollowMode.SMOOTH_FOLLOW, decoded.playheadFollowMode)
        assertEquals(true, decoded.autoSaveEnabled)
        assertEquals(180, decoded.autoSaveIntervalSec)
        assertEquals(false, decoded.layout.showResourceBrowser)
        assertEquals(true, decoded.layout.showAiAssistant)
    }

    @Test
    fun projectBundlePersistsAiChatHistoryAndCompactUndoHistoryAndCacheDiscount() {
        val starter = DemoProjectFactory.createStarterSession()
        val hist = ProjectHistory(starter, maxSteps = 32)
        val edited1 = starter.copy(bpm = 128.0)
        hist.commit(edited1, label = "BPM 128")
        val edited2 = edited1.copy(bpm = 132.0)
        hist.commit(edited2, label = "BPM 132")
        hist.undo() // cursor at index 1 (BPM 128)

        val chatMsgs = listOf(
            SavedAiChatMessage(
                id = 101L,
                isUser = true,
                timestampMs = 1700000000000L,
                text = "写一段带古筝的中国风副歌\n带引号 \"test\"",
                attachmentLabels = listOf("melody.mid")
            ),
            SavedAiChatMessage(
                id = 102L,
                isUser = false,
                timestampMs = 1700000005000L,
                text = "已生成古筝副歌",
                versions = listOf(
                    SavedAiPlanVersion(
                        id = 201L,
                        timestampMs = 1700000005000L,
                        providerName = "DeepSeek",
                        modelId = "deepseek-chat",
                        thinkingText = "五声音阶 C-D-E-G-A",
                        rawText = "{\"summary\":\"Guzheng Chorus\",\"explanation\":\"Done\",\"actions\":[]}",
                        usage = AiUsageStats(
                            promptTokens = 1000,
                            completionTokens = 200,
                            cachedTokens = 800,
                            totalTokens = 1200,
                            costUsd = 0.000296,
                            costCny = 0.002146
                        ),
                        isApplied = true
                    )
                ),
                activeVersionIndex = 0
            )
        )

        val bundle = ProjectBundle(
            project = hist.current,
            aiChatHistory = chatMsgs,
            editHistory = hist.entries(),
            editHistoryCursor = hist.currentIndex
        )
        val encoded = ProjectSerializer.encodeProjectBundle(bundle)
        val decoded = ProjectSerializer.decodeProjectBundle(encoded)

        assertEquals(128.0, decoded.project.bpm, 1e-6)
        assertEquals(2, decoded.aiChatHistory.size)
        assertEquals("写一段带古筝的中国风副歌\n带引号 \"test\"", decoded.aiChatHistory[0].text)
        assertEquals(800, decoded.aiChatHistory[1].versions.first().usage.cachedTokens)
        assertEquals(true, decoded.aiChatHistory[1].versions.first().isApplied)
        assertEquals(3, decoded.editHistory.size)
        assertEquals(1, decoded.editHistoryCursor)
        assertEquals(132.0, decoded.editHistory[2].snapshot.bpm, 1e-6)

        // Restore into ProjectHistory and verify Undo/Redo survive reload
        val restoredHist = ProjectHistory(decoded.project)
        restoredHist.restore(decoded.editHistory, decoded.editHistoryCursor, decoded.project)
        assertTrue(restoredHist.canUndo)
        assertTrue(restoredHist.canRedo)
        assertEquals(132.0, restoredHist.redo()!!.bpm, 1e-6)

        // Standalone AI sessions map roundtrip
        val mapJson = ProjectSerializer.encodeAiSessionsMap(mapOf("123_Demo" to chatMsgs))
        val mapDec = ProjectSerializer.decodeAiSessionsMap(mapJson)
        assertEquals(2, mapDec["123_Demo"]?.size)

        // Cache-discounted pricing must be strictly cheaper than uncached pricing
        val fullCost = LlmPricingCatalog.computeCostUsd("deepseek-chat", 10000, 1000, cachedTokens = 0)!!
        val cachedCost = LlmPricingCatalog.computeCostUsd("deepseek-chat", 10000, 1000, cachedTokens = 8000)!!
        assertTrue(cachedCost < fullCost)
    }

    @Test
    fun unifiedSynthCatalogAndRealSoundFontCatalogIntegrity() {
        // 1. Unified Synth Preset Catalog: unique IDs, all 49 audited presets produce valid devices & match back
        val synthPresets = SynthPresetCatalog.allPresets
        assertTrue(synthPresets.size >= 45)
        assertEquals(synthPresets.size, synthPresets.map { it.id }.toSet().size)
        synthPresets.forEach { spec ->
            val dev = SynthPresetCatalog.createDeviceForPreset(0, spec)
            assertTrue(dev.isInstrument)
            assertTrue(dev.parameters.isNotEmpty())
            val matched = SynthPresetCatalog.findMatchingPreset(dev)
            assertEquals(spec.enginePluginId, matched.enginePluginId)
        }

        // 2. Real SoundFont Catalog: unique IDs, valid GM/GS banks (0 or 128) & programs (0..127)
        val sfPresets = SoundFontCatalog.allPresets
        assertTrue(sfPresets.size >= 70)
        assertEquals(sfPresets.size, sfPresets.map { it.id }.toSet().size)
        assertTrue(SoundFontCatalog.featuredBrowserPresets.size >= 12)
        sfPresets.forEach { sf ->
            assertTrue(sf.bank == 0 || sf.bank == 128)
            assertTrue(sf.program in 0..127)
            val dev = DemoProjectFactory.createSoundFontDevice(0, sf.bank, sf.program)
            assertEquals(DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID, dev.pluginId)
            assertEquals(sf.id, SoundFontCatalog.findByBankProgram(sf.bank, sf.program).id)
        }

        // 3. AI Protocol resolves real SoundFont instruments (melodic + drum kit + arbitrary GM program)
        val starter = DemoProjectFactory.createStarterSession()
        val realJson = """
            {
              "summary": "Real Acoustic Trio",
              "actions": [
                {"type":"create_midi_track","trackName":"Grand","instrument":"real-piano","notes":[[60,0,2,0.85]]},
                {"type":"create_midi_track","trackName":"Guitar","instrument":"real-guitar","notes":[[52,0,2,0.82]]},
                {"type":"create_midi_track","trackName":"Kit","instrument":"real-drums","notes":[[36,0,0.5,0.95]]},
                {"type":"create_midi_track","trackName":"Violin","instrument":"sf2:40","notes":[[69,0,2,0.88]]}
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(realJson)
        assertNotNull(plan)
        val applied = DawAiCommandExecutor.applyPlan(starter, plan!!, DawSettingsModel(), 0, null)
        val added = applied.updatedProject.tracks.takeLast(4)
        assertEquals(DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID, added[0].devices.first().pluginId)
        assertEquals(0f, added[0].devices.first().parameters.first { it.id == 1 }.value, 1e-4f)
        assertEquals(25f, added[1].devices.first().parameters.first { it.id == 1 }.value, 1e-4f)
        assertEquals(128f, added[2].devices.first().parameters.first { it.id == 0 }.value, 1e-4f)
        assertEquals(40f, added[3].devices.first().parameters.first { it.id == 1 }.value, 1e-4f)

        // Audition probe for SoundFont Drum Kit uses drum groove (13 notes) & Bass uses bass groove (5 notes)
        val drumProbe = DawAiContextBuilder.buildInstrumentAuditionProject(added[2])
        assertEquals(13, drumProbe.tracks.first().clips.first().notes.size)
        val realBassTrack = added[0].copy(devices = listOf(DemoProjectFactory.createSoundFontDevice(0, 0, 33)))
        val bassProbe = DawAiContextBuilder.buildInstrumentAuditionProject(realBassTrack)
        assertEquals(5, bassProbe.tracks.first().clips.first().notes.size)
    }

    @Test
    fun splitClipAtBeatSplitsMidiNotesEnvelopesAndAudioOffsets() {
        val midiClip = MidiClipModel(
            id = "c_split",
            name = "Lead",
            colorHex = 0xFF8CA6DB,
            startBeat = 4.0,
            lengthBeats = 8.0,
            loopLengthBeats = 8.0,
            looping = false,
            notes = listOf(
                MidiNoteModel(1, 60, 0.5, 1.0), // fully left (4.5..5.5)
                MidiNoteModel(2, 64, 3.0, 2.0), // crosses split at beat 8.0 (local 4.0)
                MidiNoteModel(3, 67, 5.5, 1.0)  // fully right (9.5..10.5)
            ),
            envelopes = listOf(
                ClipEnvelopeLane(
                    EnvelopeParamType.CLIP_GAIN,
                    listOf(EnvelopePoint(0.0, 0.2f), EnvelopePoint(8.0, 1.0f))
                )
            )
        )
        // Out of bounds -> null
        assertEquals(null, ClipArrangementOps.splitClipAtBeat(midiClip, 4.0, 120.0))
        assertEquals(null, ClipArrangementOps.splitClipAtBeat(midiClip, 12.0, 120.0))

        // Split cleanly at song beat 8.0 (local beat 4.0)
        val split = ClipArrangementOps.splitClipAtBeat(midiClip, 8.0, 120.0, rightId = "c_split_r")
        assertNotNull(split)
        val (left, right) = split!!
        assertEquals(4.0, left.startBeat, 1e-6)
        assertEquals(4.0, left.lengthBeats, 1e-6)
        assertEquals(8.0, right.startBeat, 1e-6)
        assertEquals(4.0, right.lengthBeats, 1e-6)
        assertEquals("c_split_r", right.id)

        // Crossing note 64 is split into left [3.0, 4.0] and right [0.0, 1.0]
        assertEquals(2, left.notes.size)
        assertEquals(1.0, left.notes.first { it.pitch == 64 }.durationBeats, 1e-6)
        assertEquals(2, right.notes.size)
        assertEquals(0.0, right.notes.first { it.pitch == 64 }.startBeat, 1e-6)
        assertEquals(1.0, right.notes.first { it.pitch == 64 }.durationBeats, 1e-6)
        assertEquals(1.5, right.notes.first { it.pitch == 67 }.startBeat, 1e-6)

        // Audio clip split advances audioOffsetSec by leftLen * 60 / bpm
        val audioClip = MidiClipModel(
            id = "a_split",
            name = "Vocal",
            colorHex = 0xFFC8929A,
            startBeat = 2.0,
            lengthBeats = 8.0,
            audioFilePath = "/tmp/v.wav",
            audioDurationSec = 10.0,
            audioOffsetSec = 1.0
        )
        val audioSplit = ClipArrangementOps.splitClipAtBeat(audioClip, 6.0, 120.0, rightId = "a_split_r")!!
        assertEquals(4.0, audioSplit.first.lengthBeats, 1e-6)
        assertEquals(1.0, audioSplit.first.audioOffsetSec, 1e-6)
        assertEquals(6.0, audioSplit.second.startBeat, 1e-6)
        assertEquals(4.0, audioSplit.second.lengthBeats, 1e-6)
        assertEquals(3.0, audioSplit.second.audioOffsetSec, 1e-6)
    }

    @Test
    fun sliceProjectRangeExtractsAndRebasesFragmentToBeatZero() {
        val midiClip = MidiClipModel(
            id = "m1",
            name = "Mel",
            colorHex = 0xFF8CA6DB,
            startBeat = 4.0,
            lengthBeats = 12.0,
            loopLengthBeats = 12.0,
            looping = false,
            notes = listOf(
                MidiNoteModel(1, 60, 1.0, 1.0), // song beat 5..6 (outside 8..16)
                MidiNoteModel(2, 64, 5.0, 2.0), // song beat 9..11 (inside 8..16 -> rebased 1..3)
                MidiNoteModel(3, 67, 11.0, 2.0) // song beat 15..17 (trimmed to 7..8)
            )
        )
        val audioClip = MidiClipModel(
            id = "a1",
            name = "Stem",
            colorHex = 0xFFC8929A,
            startBeat = 0.0,
            lengthBeats = 16.0,
            audioFilePath = "/tmp/s.wav",
            audioDurationSec = 20.0,
            audioOffsetSec = 0.5
        )
        val proj = DawProjectModel(
            name = "RangeTest",
            bpm = 120.0,
            totalBars = 8,
            tracks = listOf(
                TrackModel(0, "Synth", 0xFF8CA6DB, trackType = TrackType.MIDI, clips = listOf(midiClip)),
                TrackModel(1, "Audio", 0xFFC8929A, trackType = TrackType.AUDIO, clips = listOf(audioClip))
            )
        )

        val sliced = ClipArrangementOps.sliceProjectRange(proj, startBeat = 8.0, endBeat = 16.0)
        assertEquals(2, sliced.totalBars)
        val slicedMidi = sliced.tracks[0].clips.single()
        assertEquals(0.0, slicedMidi.startBeat, 1e-6)
        assertEquals(8.0, slicedMidi.lengthBeats, 1e-6)
        assertEquals(2, slicedMidi.notes.size)
        assertEquals(64, slicedMidi.notes[0].pitch)
        assertEquals(1.0, slicedMidi.notes[0].startBeat, 1e-6)
        assertEquals(2.0, slicedMidi.notes[0].durationBeats, 1e-6)
        assertEquals(67, slicedMidi.notes[1].pitch)
        assertEquals(7.0, slicedMidi.notes[1].startBeat, 1e-6)
        assertEquals(1.0, slicedMidi.notes[1].durationBeats, 1e-6)

        val slicedAudio = sliced.tracks[1].clips.single()
        assertEquals(0.0, slicedAudio.startBeat, 1e-6)
        assertEquals(8.0, slicedAudio.lengthBeats, 1e-6)
        // 8 beats at 120 BPM = 4.0 seconds added to 0.5s offset
        assertEquals(4.5, slicedAudio.audioOffsetSec, 1e-6)
    }

    @Test
    fun playheadFollowGuardDetachesAfterManualScrollAndReattachesWhenPlayheadReturns() {
        val guard = PlayheadFollowGuard(gracePeriodMs = 2000L)

        // 1. Normal PAGE_TURN flips page when playhead hits right margin (vpW = 1000, margin = 80)
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 500f, scrollX = 0f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 100L)
        )
        assertEquals(
            850,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 930f, scrollX = 0f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 200L)
        )

        // 2. User manually scrolls away to scrollX = 2000 while playhead is at 950 -> NEVER pull back
        guard.onUserScrollActive(nowMs = 1000L)
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 950f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 1200L)
        )

        // 3. User finishes scrolling at t = 1500ms -> grace period runs until t = 3500ms -> NEVER pull back
        guard.onUserScrollEnded(nowMs = 1500L)
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 1100f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 3000L)
        )
        assertFalse(guard.isDetached)

        // 4. Grace expires at t = 3600ms while playhead (1200) is STILL outside [2000, 3000] -> enters detached, NEVER pulls back
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 1200f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 3600L)
        )
        assertTrue(guard.isDetached)

        // Still off-screen later -> still does NOT pull back
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 1950f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 6000L)
        )
        assertTrue(guard.isDetached)

        // 5. Playhead enters visible viewport [2000, 3000] -> re-attaches without jumping!
        assertEquals(
            null,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 2050f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 6500L)
        )
        assertFalse(guard.isDetached)

        // 6. Now when playhead crosses right margin of [2000, 3000], PAGE_TURN resumes normally!
        assertEquals(
            2860,
            guard.computeTargetScrollPx(true, PlayheadFollowMode.PAGE_TURN, playheadX = 2940f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 8000L)
        )

        // 7. SMOOTH_FOLLOW: detached off-screen stays detached; re-entering from left walks to 35% anchor without yanking back
        val smoothGuard = PlayheadFollowGuard(gracePeriodMs = 2000L)
        smoothGuard.onUserScrollActive(nowMs = 1000L)
        smoothGuard.onUserScrollEnded(nowMs = 1200L)
        // Grace expires at 3500ms while playhead (500) is off-screen from [2000, 3000]
        assertEquals(
            null,
            smoothGuard.computeTargetScrollPx(true, PlayheadFollowMode.SMOOTH_FOLLOW, playheadX = 500f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 3500L)
        )
        assertTrue(smoothGuard.isDetached)
        // Playhead enters left edge at 2050 (< 2350 anchor) -> re-attaches but does NOT yank backward!
        assertEquals(
            null,
            smoothGuard.computeTargetScrollPx(true, PlayheadFollowMode.SMOOTH_FOLLOW, playheadX = 2050f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 5000L)
        )
        assertFalse(smoothGuard.isDetached)
        // Once playhead reaches past 35% anchor (2360 -> target 2010), SMOOTH_FOLLOW glides forward!
        val smoothTarget = smoothGuard.computeTargetScrollPx(true, PlayheadFollowMode.SMOOTH_FOLLOW, playheadX = 2360f, scrollX = 2000f, viewportWidth = 1000f, maxScroll = 5000, nowMs = 5500L)
        assertNotNull(smoothTarget)
        assertEquals(2010, smoothTarget)
    }

    @Test
    fun openUtauOtoParserPhonemizerAndClapLanSerializationWorkCleanly() {
        // 1. OpenUtau character.txt & oto.ini parser
        val charMeta = OpenUtauOtoParser.parseCharacterTxt("name=Sora Test\nauthor=Community\n")
        assertEquals("Sora Test", charMeta["name"])
        assertEquals("Community", charMeta["author"])

        val otos = OpenUtauOtoParser.parseOtoIni(
            """
            # sample oto
            _a.wav=a,12.5,80.0,-140.0,35.0,15.0
            _ka.wav=a ka,20,75,-120,40,18
            """.trimIndent(),
            subDirPrefix = "CV"
        )
        assertEquals(2, otos.size)
        assertEquals("CV/_a.wav", otos[0].wavRelativePath)
        assertEquals("a", otos[0].alias)
        assertEquals(12.5, otos[0].offsetMs, 1e-6)
        assertEquals("a ka", otos[1].alias)

        // 2. Multilingual G2P phonemizer (ZH Hanzi, JA Kana, EN)
        val zh = OpenUtauPhonemizer.analyze("风")
        assertEquals("feng", zh.normalizedAlias)
        assertEquals(2, zh.consonantKind) // aspirated f
        val ja = OpenUtauPhonemizer.analyze("さ")
        assertEquals("sa", ja.normalizedAlias)
        assertEquals(0, ja.vowelId)
        assertEquals(1, ja.consonantKind) // sibilant s

        // 3. AI protocol parses OpenUtau vocal track + 5th lyric element on notes
        val starter = DemoProjectFactory.createStarterSession()
        val vocalJson = """
            {
              "summary": "Vocal Hook",
              "actions": [
                {
                  "type": "create_midi_track",
                  "trackName": "Lead Vocal",
                  "instrument": "vocal-female",
                  "notes": [[64,0,1,0.85,"风"],[67,1,1,0.88,"吹"],[69,2,2,0.9,"过"]]
                }
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(vocalJson)
        assertNotNull(plan)
        val applied = DawAiCommandExecutor.applyPlan(starter, plan!!, DawSettingsModel(), 0, null)
        val vocalTrack = applied.updatedProject.tracks.last()
        assertEquals(DeviceBackend.OPENUTAU_VOCAL, vocalTrack.devices.first().backend)
        assertEquals("风", vocalTrack.clips.first().notes[0].lyric)
        assertEquals("吹", vocalTrack.clips.first().notes[1].lyric)
        assertEquals("过", vocalTrack.clips.first().notes[2].lyric)

        // 4. ProjectSerializer roundtrips CLAP, LAN Bridge, OpenUtau devices + note lyrics + LAN settings
        val clapDev = DeviceModel(
            slotIndex = 0,
            pluginId = "com.irideswave.clap.polyanalog",
            sourcePath = "/data/local/libirides_clap_pack.so",
            displayName = "Irides PolyAnalog (CLAP)",
            isInstrument = true,
            backend = DeviceBackend.LOCAL_CLAP_PLUGIN,
            parameters = listOf(ParameterModel(2, "Cutoff", "Filter", 120f, 14000f, 2400f))
        )
        val lanFx = DeviceModel(
            slotIndex = 1,
            pluginId = "com.FabFilter.Pro-Q.4",
            sourcePath = "192.168.1.10:24860",
            displayName = "Pro-Q 4",
            isInstrument = false,
            backend = DeviceBackend.REMOTE_LAN_BRIDGE,
            hasNativeGui = true,
            parameters = listOf(ParameterModel(0, "Output Gain", "Output", -12f, 12f, 1.5f))
        )
        val proj = applied.updatedProject.copy(
            tracks = applied.updatedProject.tracks + TrackModel(
                index = applied.updatedProject.tracks.size,
                name = "CLAP + PC",
                colorHex = 0xFF7FA8B4,
                devices = listOf(clapDev, lanFx)
            )
        )
        val decoded = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        val rtVocal = decoded.tracks[decoded.tracks.size - 2]
        assertEquals(DeviceBackend.OPENUTAU_VOCAL, rtVocal.devices.first().backend)
        assertEquals("风", rtVocal.clips.first().notes[0].lyric)
        val rtExt = decoded.tracks.last()
        assertEquals(DeviceBackend.LOCAL_CLAP_PLUGIN, rtExt.devices[0].backend)
        assertEquals("/data/local/libirides_clap_pack.so", rtExt.devices[0].sourcePath)
        assertEquals(2400f, rtExt.devices[0].parameters.first().value, 1e-3f)
        assertEquals(DeviceBackend.REMOTE_LAN_BRIDGE, rtExt.devices[1].backend)
        assertEquals("192.168.1.10:24860", rtExt.devices[1].sourcePath)
        assertTrue(rtExt.devices[1].hasNativeGui)

        val st = DawSettingsModel(lanBridgeHost = "192.168.1.10", lanBridgePort = 24860)
        val decodedSt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(st))
        assertEquals("192.168.1.10", decodedSt.lanBridgeHost)
        assertEquals(24860, decodedSt.lanBridgePort)
    }

    @Test
    fun vocalDiphthongPhonemizerAndVocalEnvelopeLanesRoundTrip() {
        // 1. Diphthongs, nasal codas, rounded front ü/yu, rhotic er, and consonant frequencies
        val ai = OpenUtauPhonemizer.analyze("爱")
        assertEquals(0, ai.vowelId)
        assertEquals(2, ai.vowelEndId)

        val yu = OpenUtauPhonemizer.analyze("雨")
        assertEquals(6, yu.vowelId)

        val er = OpenUtauPhonemizer.analyze("耳")
        assertEquals(7, er.vowelId)

        val shi = OpenUtauPhonemizer.analyze("诗")
        assertEquals(1, shi.consonantKind) // sibilant
        assertTrue(shi.consonantFreqHz in 2500f..4000f)

        val si = OpenUtauPhonemizer.analyze("思")
        assertEquals(1, si.consonantKind) // high sibilant
        assertTrue(si.consonantFreqHz >= 5500f)

        val pa = OpenUtauPhonemizer.analyze("怕")
        assertEquals(5, pa.consonantKind) // unvoiced plosive

        val ba = OpenUtauPhonemizer.analyze("吧")
        assertEquals(6, ba.consonantKind) // voiced plosive

        // 2. All 6 vocal expression EnvelopeParamTypes round-trip through ProjectSerializer
        val vocalLanes = listOf(
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_BREATH, listOf(EnvelopePoint(0.0, 0.2f), EnvelopePoint(2.0, 0.8f))),
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_GENDER, listOf(EnvelopePoint(0.0, 0.35f), EnvelopePoint(2.0, 0.65f))),
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_TENSION, listOf(EnvelopePoint(0.0, 0.7f))),
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_VIBRATO, listOf(EnvelopePoint(1.0, 0.9f))),
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_VIB_RATE, listOf(EnvelopePoint(1.0, 0.6f))),
            ClipEnvelopeLane(EnvelopeParamType.VOCAL_DYNAMICS, listOf(EnvelopePoint(0.0, 0.4f), EnvelopePoint(2.0, 0.95f)))
        )
        val base = DemoProjectFactory.createStarterSession()
        val withVocalEnv = base.copy(
            tracks = base.tracks.mapIndexed { idx, t ->
                if (idx != 0) t else t.copy(
                    devices = listOf(DemoProjectFactory.createOpenUtauVocalDevice(0)),
                    clips = listOf(
                        MidiClipModel(
                            id = "v_env_clip",
                            name = "Vocal Env",
                            colorHex = 0xFFD492B4,
                            startBeat = 0.0,
                            lengthBeats = 4.0,
                            loopLengthBeats = 4.0,
                            notes = listOf(MidiNoteModel(1L, 64, 0.0, 2.0, 0.9f, lyric = "爱")),
                            envelopes = vocalLanes
                        )
                    )
                )
            }
        )
        val rt = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(withVocalEnv))
        val rtEnvs = rt.tracks[0].clips[0].envelopes.associateBy { it.param }
        assertEquals(6, rtEnvs.size)
        assertEquals(0.8f, rtEnvs[EnvelopeParamType.VOCAL_BREATH]!!.points[1].value, 1e-4f)
        assertEquals(0.65f, rtEnvs[EnvelopeParamType.VOCAL_GENDER]!!.points[1].value, 1e-4f)
        assertEquals(0.95f, rtEnvs[EnvelopeParamType.VOCAL_DYNAMICS]!!.points[1].value, 1e-4f)
    }

    @Test
    fun twinkleStarLyricsPronounceCleanlyAndNoteIdsAreAlwaysUnique() {
        val phrase = listOf("一", "闪", "一", "闪", "亮", "晶", "晶", "满", "天", "都", "是", "小", "星", "星")
        val expectedAliases = listOf("yi", "shan", "yi", "shan", "liang", "jing", "jing", "man", "tian", "dou", "shi", "xiao", "xing", "xing")
        phrase.forEachIndexed { i, ch ->
            val ph = OpenUtauPhonemizer.analyze(ch)
            assertEquals("Hanzi '$ch' should map to '${expectedAliases[i]}'", expectedAliases[i], ph.normalizedAlias)
        }
        val jing = OpenUtauPhonemizer.analyze("晶")
        assertEquals(2, jing.vowelId)
        assertEquals(5, jing.vowelEndId)
        assertEquals(1, jing.consonantKind)

        // Legacy 0L duplicate IDs are healed cleanly by MidiNoteIdGenerator.ensureUnique & ProjectSerializer
        val legacyNotes = phrase.mapIndexed { idx, lyr ->
            MidiNoteModel(id = 0L, pitch = 60 + (idx % 7), startBeat = idx.toDouble(), durationBeats = 1.0, lyric = lyr)
        }
        val healed = MidiNoteIdGenerator.ensureUnique(legacyNotes)
        assertEquals(phrase.size, healed.map { it.id }.distinct().size)
        assertTrue(healed.all { it.id > 0L })

        // New default MidiNoteModel instances always get distinct positive IDs
        val freshNotes = phrase.mapIndexed { idx, lyr ->
            MidiNoteModel(pitch = 60, startBeat = idx.toDouble(), durationBeats = 1.0, lyric = lyr)
        }
        assertEquals(phrase.size, freshNotes.map { it.id }.distinct().size)
    }

    @Test
    fun diffSingerYamlParsersAndMandarinG2pMatchOpenUtauSpec() {
        val dsYaml = """
            phonemes: phonemes.txt
            languages: languages.json
            acoustic: acoustic.onnx
            vocoder: nsf_hifigan_44.1k_hop512_128bin_2024.02
            hidden_size: 256
            use_key_shift_embed: true
            use_breathiness_embed: true
            use_tension_embed: true
            use_continuous_acceleration: true
            use_variable_depth: true
            max_depth: 0.7
            sample_rate: 44100
            hop_size: 512
            num_mel_bins: 128
            mel_base: e
            augmentation_args:
              random_pitch_shifting:
                range: [-5.0, 5.0]
            speakers:
              - main_spk
        """.trimIndent()
        val cfg = DiffSingerYamlParser.parseDsConfig(dsYaml)
        assertEquals("nsf_hifigan_44.1k_hop512_128bin_2024.02", cfg.vocoder)
        assertTrue(cfg.useKeyShiftEmbed)
        assertTrue(cfg.useBreathinessEmbed)
        assertTrue(cfg.useTensionEmbed)
        assertTrue(cfg.useContinuousAcceleration)
        assertEquals(0.7, cfg.effectiveMaxDepth, 1e-4)
        assertEquals("e", cfg.melBase)
        assertEquals(listOf("main_spk"), cfg.speakers)

        val vocYaml = """
            name: nsf_hifigan_44.1k_hop512_128bin_2024.02
            model: model.onnx
            sample_rate: 44100
            hop_size: 512
            num_mel_bins: 128
            mel_base: 10
            pitch_controllable: false
        """.trimIndent()
        val vCfg = DiffSingerYamlParser.parseVocoderConfig(vocYaml)
        assertEquals("model.onnx", vCfg.model)
        assertEquals(128, vCfg.numMelBins)
        assertEquals("10", vCfg.melBase)

        // OpenCpop / OpenUtau Mandarin initial+final split for "一闪一闪亮晶晶 满天都是小星星"
        val mockPhonemes = listOf(
            "SP", "AP", "y", "i", "sh", "an", "l", "iang", "j", "ing",
            "m", "t", "ian", "d", "ou", "ir", "x", "iao"
        ).mapIndexed { idx, s -> s to idx }.toMap()

        assertEquals(listOf("y", "i"), DiffSingerG2p.lyricToDiffSingerPhonemes("一", mockPhonemes))
        assertEquals(listOf("sh", "an"), DiffSingerG2p.lyricToDiffSingerPhonemes("闪", mockPhonemes))
        assertEquals(listOf("l", "iang"), DiffSingerG2p.lyricToDiffSingerPhonemes("亮", mockPhonemes))
        assertEquals(listOf("j", "ing"), DiffSingerG2p.lyricToDiffSingerPhonemes("晶", mockPhonemes))
        assertEquals(listOf("m", "an"), DiffSingerG2p.lyricToDiffSingerPhonemes("满", mockPhonemes))
        assertEquals(listOf("t", "ian"), DiffSingerG2p.lyricToDiffSingerPhonemes("天", mockPhonemes))
        assertEquals(listOf("d", "ou"), DiffSingerG2p.lyricToDiffSingerPhonemes("都", mockPhonemes))
        assertEquals(listOf("sh", "ir"), DiffSingerG2p.lyricToDiffSingerPhonemes("是", mockPhonemes))
        assertEquals(listOf("x", "iao"), DiffSingerG2p.lyricToDiffSingerPhonemes("小", mockPhonemes))
        assertEquals(listOf("x", "ing"), DiffSingerG2p.lyricToDiffSingerPhonemes("星", mockPhonemes))

        // Language-prefixed multilingual voicebank matching + flow-mapping dsdict-zh.yaml (Chiaki format)
        val chiakiFlowDict = DiffSingerYamlParser.parseDsDict(
            """
            entries:
            - {grapheme: jing, phonemes: [zh/j, zh/i, zh/ng]}
            - {grapheme: liang, phonemes: [zh/l, zh/ia, zh/ng]}
            - {grapheme: shan, phonemes: [zh/sh, zh/a, zh/N]}
            - {grapheme: xing, phonemes: [zh/x, zh/i, zh/ng]}
            symbols:
            - {symbol: zh/i, type: vowel}
            - {symbol: zh/ia, type: vowel}
            - {symbol: zh/a, type: vowel}
            - {symbol: zh/j, type: stop}
            """.trimIndent()
        )
        assertTrue("zh/i" in chiakiFlowDict.vowels)
        assertTrue("zh/j" !in chiakiFlowDict.vowels)
        val chiakiTokens = mapOf(
            "SP" to 2, "zh/j" to 454, "zh/i" to 103, "zh/ng" to 459,
            "zh/l" to 456, "zh/ia" to 450, "zh/sh" to 464, "zh/a" to 130, "zh/N" to 440, "zh/x" to 471
        )
        val langDicts = mapOf("zh" to chiakiFlowDict)
        assertEquals(
            listOf("zh/j", "zh/i", "zh/ng"),
            DiffSingerG2p.lyricToDiffSingerPhonemes("晶", chiakiTokens, dictsByLang = langDicts)
        )
        assertEquals(
            listOf("zh/l", "zh/ia", "zh/ng"),
            DiffSingerG2p.lyricToDiffSingerPhonemes("亮", chiakiTokens, dictsByLang = langDicts)
        )
        assertEquals(
            listOf("zh/x", "zh/i", "zh/ng"),
            DiffSingerG2p.lyricToDiffSingerPhonemes("星", chiakiTokens, dictsByLang = langDicts)
        )

        // Multi-line YAML range list parsing (Chiaki dsconfig.yaml)
        val multiRangeCfg = DiffSingerYamlParser.parseDsConfig(
            """
            augmentation_args:
              random_pitch_shifting:
                range:
                - -6.0
                - 6.0
            """.trimIndent()
        )
        assertEquals(-6f, multiRangeCfg.keyShiftMin, 1e-4f)
        assertEquals(6f, multiRangeCfg.keyShiftMax, 1e-4f)

        // Settings diffSingerSteps serialization round-trip
        val st = DawSettingsModel(diffSingerSteps = 20)
        val decodedSt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(st))
        assertEquals(20, decodedSt.diffSingerSteps)
    }

    @Test
    fun vocalPhraseSegmenterSplitsBySilenceGapHashesInvariantlyAndPrioritizesPlayhead() {
        val fp = VocalSynthFingerprintParams(
            voicebankId = "chiaki",
            voicebankRootDir = "/vb/chiaki",
            bpm = 120.0,
            breath = 0.20f,
            gender = 0.0f,
            tension = 0.45f,
            vibratoDepth = 0.30f,
            vibratoRateHz = 5.4f,
            diffSingerSteps = 10
        )
        // Two phrases separated by a 2.0-beat (1.0s @ 120 BPM) rest gap inside one clip
        val phraseClip = MidiClipModel(
            id = "vclip_1",
            name = "Verse 1",
            colorHex = 0xFF5A9BD5,
            startBeat = 0.0,
            lengthBeats = 12.0,
            loopLengthBeats = 12.0,
            looping = false,
            clipGain = 1.0f,
            notes = listOf(
                MidiNoteModel(1, 60, 0.0, 1.0, 0.85f, lyric = "一"),
                MidiNoteModel(2, 60, 1.0, 1.0, 0.85f, lyric = "闪"),
                MidiNoteModel(3, 67, 2.0, 1.0, 0.85f, lyric = "亮"),
                // 2.0 beat silence gap (1.0s >= 0.35s) -> splits into Segment 1!
                MidiNoteModel(4, 69, 5.0, 1.0, 0.80f, lyric = "满"),
                MidiNoteModel(5, 67, 6.0, 1.0, 0.80f, lyric = "天")
            )
        )

        val segs = VocalPhraseSegmenter.segmentClips(listOf(phraseClip), bpm = 120.0, params = fp)
        assertEquals(2, segs.size)
        assertEquals(0.0, segs[0].startBeat, 1e-6)
        assertEquals(3.0, segs[0].endBeat, 1e-6)
        assertEquals(5.0, segs[1].startBeat, 1e-6)
        assertEquals(7.0, segs[1].endBeat, 1e-6)

        // Non-synth edits (clipGain, clip name/color, velocity, scale, CLIP_GAIN/PAN envelope, OR moving startBeat)
        // MUST produce the EXACT same synthHash for both segments (zero re-render)!
        val nonSynthEdited = phraseClip.copy(
            name = "Renamed",
            colorHex = 0xFF123456,
            startBeat = 16.0,
            clipGain = 1.75f,
            scaleEnabled = true,
            notes = phraseClip.notes.map { it.copy(velocity = 0.45f) },
            envelopes = listOf(
                ClipEnvelopeLane(EnvelopeParamType.CLIP_GAIN, listOf(EnvelopePoint(0.0, 0.3f), EnvelopePoint(6.0, 0.9f))),
                ClipEnvelopeLane(EnvelopeParamType.PAN, listOf(EnvelopePoint(0.0, 0.2f), EnvelopePoint(6.0, 0.8f)))
            )
        )
        val movedSegs = VocalPhraseSegmenter.segmentClips(listOf(nonSynthEdited), bpm = 120.0, params = fp)
        assertEquals(2, movedSegs.size)
        assertEquals(segs[0].synthHash, movedSegs[0].synthHash)
        assertEquals(segs[1].synthHash, movedSegs[1].synthHash)
        assertEquals(16.0, movedSegs[0].startBeat, 1e-6)
        assertEquals(21.0, movedSegs[1].startBeat, 1e-6)

        // Localized edit in Segment 2 ONLY invalidates Segment 2; Segment 1 hash stays identical!
        val seg2Edited = phraseClip.copy(
            notes = phraseClip.notes.map { if (it.id == 5L) it.copy(lyric = "星") else it }
        )
        val partialSegs = VocalPhraseSegmenter.segmentClips(listOf(seg2Edited), bpm = 120.0, params = fp)
        assertEquals(segs[0].synthHash, partialSegs[0].synthHash)
        assertTrue(segs[1].synthHash != partialSegs[1].synthHash)

        // Playhead-priority ordering puts Segment 1 first when playing from beat 4.5
        val prioritized = VocalPhraseSegmenter.orderByPlayheadPriority(segs, playheadBeat = 4.5, isPlaying = true)
        assertEquals(segs[1].segmentKey, prioritized[0].segmentKey)
        assertEquals(segs[0].segmentKey, prioritized[1].segmentKey)

        // Duration-weighted clip progress (seg0=3 beats @ 100%, seg1=2 beats @ 50% -> 4.0 / 5.0 = 0.80)
        val prog = VocalPhraseSegmenter.computeClipProgress(
            segs,
            mapOf(segs[0].segmentKey to 1.0f, segs[1].segmentKey to 0.5f)
        )
        assertEquals(0.80f, prog["vclip_1"] ?: -1f, 1e-4f)

        // Huge pause-free clip (30 consecutive 1-beat notes = 15s @ 120 BPM) auto-splits via safety cap
        val giantNotes = (0 until 30).map { i ->
            MidiNoteModel((i + 1).toLong(), 60 + (i % 5), i.toDouble(), 1.0, 0.85f, lyric = "a")
        }
        val giantClip = MidiClipModel(
            id = "giant",
            name = "Giant",
            colorHex = 0xFF5A9BD5,
            startBeat = 0.0,
            lengthBeats = 32.0,
            loopLengthBeats = 32.0,
            looping = false,
            notes = giantNotes
        )
        val giantSegs = VocalPhraseSegmenter.segmentClips(listOf(giantClip), bpm = 120.0, params = fp)
        assertTrue(giantSegs.size >= 2)
    }

    @Test
    fun aiProtocolPromptsSegmentedVocalClipsAndExecutesAddClip() {
        val sysPrompt = DawAiProtocol.buildSystemPrompt(AppLanguage.ZH_CN)
        assertTrue(sysPrompt.contains("VOCAL CLIP SEGMENTATION"))
        assertTrue(sysPrompt.contains("add_clip"))

        val starter = DemoProjectFactory.createStarterSession()
        val json = """
            {
              "summary": "分段主唱旋律",
              "explanation": "按乐句拆分为主歌与副歌两个独立人声片段。",
              "actions": [
                {"type":"create_midi_track","trackName":"Lead Vocal","instrument":"vocal-female","clipName":"Verse 1","startBeat":0,"lengthBeats":8,"loopLen":8,"notes":[[64,0,2,0.85,"风"],[67,2,2,0.85,"吹"]]},
                {"type":"add_clip","trackIndex":${starter.tracks.size},"clipName":"Chorus 1","startBeat":16,"lengthBeats":8,"loopLen":8,"notes":[[72,0,2,0.90,"星"],[74,2,2,0.90,"光"]]}
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(json)
        assertNotNull(plan)
        assertEquals(2, plan!!.actions.size)
        assertTrue(plan.actions[1] is DawAiAction.AddMidiClip)

        val res = DawAiCommandExecutor.applyPlan(starter, plan, DawSettingsModel(), 0, null)
        val vocalTrack = res.updatedProject.tracks.last()
        assertEquals("Lead Vocal", vocalTrack.name)
        assertEquals(2, vocalTrack.clips.size)
        assertEquals("Verse 1", vocalTrack.clips[0].name)
        assertEquals(0.0, vocalTrack.clips[0].startBeat, 1e-6)
        assertEquals("Chorus 1", vocalTrack.clips[1].name)
        assertEquals(16.0, vocalTrack.clips[1].startBeat, 1e-6)
        assertEquals("星", vocalTrack.clips[1].notes.first().lyric)
        assertEquals(TrackType.VOCAL, vocalTrack.trackType)
    }

    @Test
    fun chordGrooveGeneratorAiQuestionsSkillsAndVocalTrackMigrationWork() {
        // 1. ChordGrooveGenerator determinism & non-empty note output
        val chordNotes = ChordGrooveGenerator.generateChords(
            chords = listOf("Fmaj7", "G7", "Em7", "Am7"),
            beatsPerChord = 4.0,
            texture = ChordTexture.POP_COMP,
            octave = 4,
            voiceLeading = true
        )
        assertTrue(chordNotes.size >= 36)
        val bassNotes = ChordGrooveGenerator.generateBassline(
            chords = listOf("Fmaj7", "G7", "Em7", "Am7"),
            beatsPerChord = 4.0,
            style = BassStyle.POP_SYNCOPATED
        )
        assertEquals(16, bassNotes.size)
        val drumNotes = ChordGrooveGenerator.generateDrumPattern(
            style = DrumGrooveStyle.POP,
            bars = 4,
            addFillOnLastBar = true
        )
        assertTrue(drumNotes.any { it.pitch == 36 } && drumNotes.any { it.pitch == 38 } && drumNotes.any { it.pitch == 42 })

        // 2. AI protocol parsing for ask_user questions + low-token generators
        val qJson = """
            {
              "summary": "确认编曲方向",
              "explanation": "请先选择曲风与人声语种。",
              "actions": [],
              "questions": [
                {"id":"style","question":"想要哪种风格？","multiSelect":false,"options":[{"label":"国风流行","desc":"五声和声"},{"label":"日系摇滚","desc":"王道4536"}]}
              ]
            }
        """.trimIndent()
        val qPlan = DawAiProtocol.parsePlanFromLlmText(qJson)
        assertNotNull(qPlan)
        assertEquals(1, qPlan!!.questions.size)
        assertEquals(2, qPlan.questions[0].options.size)

        val genJson = """
            {
              "summary": "生成王道伴奏",
              "explanation": "使用低 Token 生成器生成钢琴、贝斯与鼓组。",
              "actions": [
                {"type":"generate_chords","createNewTrack":true,"trackName":"Piano","instrument":"real-piano","chords":["Fmaj7","G7","Em7","Am7"],"beatsPerChord":4,"texture":"pop_comp"},
                {"type":"generate_bassline","createNewTrack":true,"trackName":"Bass","instrument":"real-bass","chords":["Fmaj7","G7","Em7","Am7"],"beatsPerChord":4,"style":"pop_syncopated"},
                {"type":"generate_drum_pattern","createNewTrack":true,"trackName":"Drums","style":"pop","bars":4,"addFill":true}
              ]
            }
        """.trimIndent()
        val genPlan = DawAiProtocol.parsePlanFromLlmText(genJson)
        assertNotNull(genPlan)
        assertEquals(3, genPlan!!.actions.size)
        val starter = DemoProjectFactory.createStarterSession()
        val applied = DawAiCommandExecutor.applyPlan(starter, genPlan, DawSettingsModel(), 0, null)
        assertEquals(starter.tracks.size + 3, applied.updatedProject.tracks.size)
        assertTrue(applied.updatedProject.tracks.last().clips.first().notes.size >= 20)

        // 3. Full Hanzi pronunciation fix (including user-reported 苟/且/铁/撕/霓 + external ICU resolver hook)
        assertEquals("gou", OpenUtauPhonemizer.analyze("苟").normalizedAlias)
        assertEquals("qie", OpenUtauPhonemizer.analyze("且").normalizedAlias)
        assertEquals("tie", OpenUtauPhonemizer.analyze("铁").normalizedAlias)
        assertEquals("si", OpenUtauPhonemizer.analyze("撕").normalizedAlias)
        assertEquals("ni", OpenUtauPhonemizer.analyze("霓").normalizedAlias)
        val prevResolver = OpenUtauPhonemizer.externalHanziPinyinResolver
        try {
            OpenUtauPhonemizer.externalHanziPinyinResolver = { ch -> if (ch == '饕') "tao" else null }
            assertEquals("tao", OpenUtauPhonemizer.analyze("饕").normalizedAlias)
        } finally {
            OpenUtauPhonemizer.externalHanziPinyinResolver = prevResolver
        }

        // 4. Legacy project migration: MIDI track with OPENUTAU_VOCAL auto-migrates to TrackType.VOCAL
        val legacyVocalTrack = DemoProjectFactory.createNewWavetableTrack(0, "Legacy Vocal", 0xFF879ED1).copy(
            trackType = TrackType.MIDI,
            devices = listOf(DemoProjectFactory.createOpenUtauVocalDevice(0))
        )
        val encodedProj = ProjectSerializer.encodeProject(starter.copy(tracks = listOf(legacyVocalTrack)))
        val decodedProj = ProjectSerializer.decodeProject(encodedProj)
        assertEquals(TrackType.VOCAL, decodedProj.tracks.first().trackType)

        // 5. Settings round-trip for new fields & custom AI Skills
        val customSkill = AiSkillModel(
            id = "custom_rock",
            nameZh = "我的摇滚",
            nameEn = "My Rock",
            summaryZh = "失真吉他+双踩",
            summaryEn = "Heavy guitar + double kick",
            prompt = "Write punchy rock arrangements.",
            isBuiltIn = false
        )
        val st = DawSettingsModel(
            clipNotePreviewColorMode = ClipNotePreviewColorMode.WHITE,
            pianoRollShowVocalWaveform = false,
            remoteVocalServerEnabled = true,
            remoteVocalServerHost = "100.64.0.12",
            remoteVocalServerPort = 24860,
            audioToVocalExtractExpression = true,
            audioToVocalAutoLyrics = true,
            aiGeneratorToolsEnabled = false,
            aiSkills = DefaultAiSkills.presets + customSkill,
            enabledAiSkillIds = setOf("skill_cpop_vocal", "custom_rock")
        )
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(st))
        assertEquals(ClipNotePreviewColorMode.WHITE, rt.clipNotePreviewColorMode)
        assertFalse(rt.pianoRollShowVocalWaveform)
        assertTrue(rt.remoteVocalServerEnabled)
        assertEquals("100.64.0.12", rt.remoteVocalServerHost)
        assertTrue(rt.audioToVocalAutoLyrics)
        assertFalse(rt.aiGeneratorToolsEnabled)
        assertTrue(rt.aiSkills.any { it.id == "custom_rock" && !it.isBuiltIn })
        assertTrue("custom_rock" in rt.enabledAiSkillIds)
    }

    @Test
    fun themeMonetFreeTrackHeightCollapsedHeaderAndSnapshotMetaRoundtrip() {
        val settings = DawSettingsModel(
            surfaceSkin = SurfaceSkin.MONET_DARK,
            useDynamicMonetColor = true,
            customAccentColorHex = 0xFF7B9EB8L,
            glassOpacity = 0.72f,
            cornerRadiusScale = 1.25f,
            surfaceContrast = 1.15f,
            trackHeightMode = TrackHeightMode.MICRO,
            trackHeightDp = 24f,
            maxProjectSnapshots = 42,
            layout = WorkspaceLayoutConfig(trackHeaderCollapsed = true, trackHeaderWidthDp = 210f)
        )
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(SurfaceSkin.MONET_DARK, decoded.surfaceSkin)
        assertTrue(decoded.useDynamicMonetColor)
        assertEquals(0xFF7B9EB8L, decoded.customAccentColorHex)
        assertEquals(0.72f, decoded.glassOpacity, 1e-4f)
        assertEquals(1.25f, decoded.cornerRadiusScale, 1e-4f)
        assertEquals(1.15f, decoded.surfaceContrast, 1e-4f)
        assertEquals(TrackHeightMode.MICRO, decoded.trackHeightMode)
        assertEquals(24f, decoded.trackHeightDp, 1e-4f)
        assertEquals(42, decoded.maxProjectSnapshots)
        assertTrue(decoded.layout.trackHeaderCollapsed)

        // Legacy settings without trackHeightDp fall back to trackHeightMode.rowDp
        val legacyEncoded = ProjectSerializer.encodeSettings(
            DawSettingsModel(trackHeightMode = TrackHeightMode.COMPACT, trackHeightDp = 56f)
        ).replace(Regex("\"trackHeightDp\"\\s*:\\s*[0-9.]+,?"), "")
        val legacyDecoded = ProjectSerializer.decodeSettings(legacyEncoded)
        assertEquals(TrackHeightMode.COMPACT.rowDp.toFloat(), legacyDecoded.trackHeightDp, 1e-4f)

        // Git-style ProjectSnapshotMeta serialization round-trip
        val metas = listOf(
            ProjectSnapshotMeta(
                id = "snap_1710000001_abcd1234",
                label = "主歌编曲初版",
                timestampMs = 1710000001000L,
                bpm = 124.5,
                trackCount = 8,
                clipCount = 19,
                noteCount = 412,
                isAuto = false
            ),
            ProjectSnapshotMeta(
                id = "snap_1710000002_ef567890",
                label = "恢复前自动备份",
                timestampMs = 1710000002000L,
                bpm = 124.5,
                trackCount = 9,
                clipCount = 21,
                noteCount = 450,
                isAuto = true
            )
        )
        val decodedMetas = ProjectSerializer.decodeSnapshotMetas(ProjectSerializer.encodeSnapshotMetas(metas))
        assertEquals(metas, decodedMetas)
    }

    @Test
    fun dev4PluginNotesDoubleTapAndRemoteVocalAiResolution() {
        // 1. Default track sends are 100% dry (0f) and default remote vocal port is 24861
        val defSettings = DawSettingsModel()
        assertEquals(24861, defSettings.remoteVocalServerPort)
        assertTrue(defSettings.audioToVocalSplitClips)
        assertEquals(0f, DemoProjectFactory.createNewAudioTrack(0, "Audio", 0xFF879ED1).sendReverb, 1e-5f)
        assertEquals(0f, DemoProjectFactory.createNewVocalTrack(1, "Vocal", 0xFF879ED1).sendDelay, 1e-5f)

        // 2. Settings round-trip for trackDoubleTapAction, pluginDoubleTapAction, pluginNotes, audioToVocalSplitClips
        val custom = DawSettingsModel(
            trackDoubleTapAction = ClipDoubleTapAction.CONTEXT_MENU,
            pluginDoubleTapAction = ClipDoubleTapAction.CONTEXT_MENU,
            audioToVocalSplitClips = false,
            pluginNotes = mapOf(
                PluginNoteKeys.forVoicebank("remote_pc_chiaki") to "清亮甜美多语种女声，副歌很通透",
                PluginNoteKeys.forLan("vst3:isp2") to "氛围空间感钢琴，适合主歌铺底",
                PluginNoteKeys.forBuiltin(DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID) to "大厅混响，尾音自然"
            )
        )
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(custom))
        assertEquals(ClipDoubleTapAction.CONTEXT_MENU, decoded.trackDoubleTapAction)
        assertEquals(ClipDoubleTapAction.CONTEXT_MENU, decoded.pluginDoubleTapAction)
        assertFalse(decoded.audioToVocalSplitClips)
        assertEquals("清亮甜美多语种女声，副歌很通透", decoded.pluginNotes[PluginNoteKeys.forVoicebank("remote_pc_chiaki")])
        assertEquals("氛围空间感钢琴，适合主歌铺底", decoded.pluginNotes[PluginNoteKeys.forLan("vst3:isp2")])

        // 3. AI system prompt exposes PC DiffSinger voicebanks, external plugins & user remarks
        val pcChiaki = OpenUtauVoicebank(
            id = "remote_pc_chiaki",
            name = "Chiaki",
            author = "PC StudioLink (DmlExecutionProvider)",
            rootDir = "",
            backend = VocalBackendKind.OPENUTAU_DIFFSINGER,
            isBundled = false
        )
        val pcPiano = DiscoveredLanPlugin(
            pluginId = "vst3:isp2",
            displayName = "Infinite Space Piano 2",
            vendor = "ZAK Sound",
            isInstrument = true,
            hasGui = true,
            formatLabel = "VST3",
            serverHost = "127.0.0.1",
            serverPort = 24860
        )
        val pcEq = DiscoveredLanPlugin(
            pluginId = "com.FabFilter.Pro-Q.4",
            displayName = "Pro-Q 4",
            vendor = "FabFilter",
            isInstrument = false,
            hasGui = true,
            formatLabel = "CLAP",
            serverHost = "127.0.0.1",
            serverPort = 24860
        )
        val prompt = DawAiProtocol.buildSystemPrompt(
            language = AppLanguage.ZH_CN,
            installedVoicebanks = listOf(pcChiaki) + OpenUtauBuiltinVoicebanks.bundled,
            discoveredLanPlugins = listOf(pcPiano, pcEq),
            pluginNotes = custom.pluginNotes,
            preferredVocalVoicebankId = pcChiaki.id
        )
        assertTrue(prompt.contains("vocal:remote_pc_chiaki"))
        assertTrue(prompt.contains("清亮甜美多语种女声"))
        assertTrue(prompt.contains("lan:vst3:isp2"))
        assertTrue(prompt.contains("氛围空间感钢琴"))
        assertTrue(prompt.contains("lan:com.FabFilter.Pro-Q.4"))

        // 4. AI executor instantiates PC DiffSinger voicebank + external PC instrument + external PC FX
        val planJson = """
            {
              "summary": "创建 Chiaki 翻唱轨与 PC 钢琴",
              "explanation": "供个人翻唱试听使用。",
              "actions": [
                {"type":"create_midi_track","trackName":"Chiaki主唱","instrument":"vocal:remote_pc_chiaki","clipName":"主歌1","startBeat":0,"lengthBeats":8,"notes":[[64,0,2,0.85,"红"],[67,2,2,0.85,"豆"]]},
                {"type":"create_midi_track","trackName":"空间钢琴","instrument":"lan:vst3:isp2","clipName":"伴奏","startBeat":0,"lengthBeats":8,"notes":[[60,0,4,0.75]]},
                {"type":"add_fx","trackIndex":0,"fx":"lan:com.FabFilter.Pro-Q.4"}
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(planJson)
        assertNotNull(plan)
        val starter = DemoProjectFactory.createStarterSession()
        val res = DawAiCommandExecutor.applyPlan(
            project = starter,
            plan = plan!!,
            settings = custom,
            selectedTrackIndex = 0,
            selectedClipId = null,
            installedVoicebanks = listOf(pcChiaki) + OpenUtauBuiltinVoicebanks.bundled,
            discoveredLanPlugins = listOf(pcPiano, pcEq),
            preferredVocalVoicebankId = pcChiaki.id
        )
        val vocalTrack = res.updatedProject.tracks.first { it.name == "Chiaki主唱" }
        assertEquals(TrackType.VOCAL, vocalTrack.trackType)
        assertEquals("remote_pc_chiaki", vocalTrack.devices.first().packageName)
        val pcPianoTrack = res.updatedProject.tracks.first { it.name == "空间钢琴" }
        assertEquals(DeviceBackend.REMOTE_LAN_BRIDGE, pcPianoTrack.devices.first().backend)
        assertEquals("vst3:isp2", pcPianoTrack.devices.first().pluginId)
        assertTrue(res.updatedProject.tracks[0].devices.any {
            it.backend == DeviceBackend.REMOTE_LAN_BRIDGE && it.pluginId == "com.FabFilter.Pro-Q.4"
        })
    }

    @Test
    fun dev5DefaultLoopMidiLyricsSettingsAndCpuTelemetry() {
        val defaults = DawSettingsModel()
        assertTrue(defaults.newClipLoopByDefault)
        assertTrue(defaults.showLyricsOnMidiClips)

        val toggled = defaults.copy(newClipLoopByDefault = false, showLyricsOnMidiClips = false)
        val roundTripped = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(toggled))
        assertFalse(roundTripped.newClipLoopByDefault)
        assertFalse(roundTripped.showLyricsOnMidiClips)

        // Verify AI clip creation honors newClipLoopByDefault = false
        val planJson = """
            {
              "summary": "Non-looping clip test",
              "actions": [
                {"type":"create_midi_track","trackName":"Lead","instrument":"builtin-piano","clipName":"Verse","startBeat":0,"lengthBeats":8,"notes":[[60,0,2,0.8]]}
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(planJson)
        assertNotNull(plan)
        val starter = DemoProjectFactory.createStarterSession()
        val applied = DawAiCommandExecutor.applyPlan(
            project = starter,
            plan = plan!!,
            settings = toggled,
            selectedTrackIndex = 0,
            selectedClipId = null
        )
        val leadTrack = applied.updatedProject.tracks.first { it.name == "Lead" }
        assertFalse(leadTrack.clips.first().looping)

        // Verify TransportTelemetry exposes cpuLoadPercent
        val tel = TransportTelemetry(cpuLoadPercent = 27.5f)
        assertEquals(27.5f, tel.cpuLoadPercent, 1e-4f)
    }

    @Test
    fun dev6ExpandedScalesAndAutoPauseSetting() {
        // 23 scales with ordered intervals for silky degree-wise animation
        assertEquals(23, ScaleType.entries.size)
        val sevenNoteModes = listOf(
            ScaleType.MAJOR, ScaleType.MINOR, ScaleType.DORIAN, ScaleType.PHRYGIAN,
            ScaleType.LYDIAN, ScaleType.MIXOLYDIAN, ScaleType.LOCRIAN,
            ScaleType.HARMONIC_MINOR, ScaleType.MELODIC_MINOR, ScaleType.HARMONIC_MAJOR,
            ScaleType.PHRYGIAN_DOMINANT, ScaleType.DOUBLE_HARMONIC
        )
        assertTrue(sevenNoteModes.all { it.noteCount == 7 && it.orderedIntervals.first() == 0 })

        val fiveNoteModes = listOf(
            ScaleType.PENTATONIC_MAJOR, ScaleType.PENTATONIC_MINOR,
            ScaleType.PENTATONIC_SHANG, ScaleType.PENTATONIC_JUE, ScaleType.PENTATONIC_ZHI,
            ScaleType.HIRAJOSHI, ScaleType.IN_SEN
        )
        assertTrue(fiveNoteModes.all { it.noteCount == 5 && it.orderedIntervals.first() == 0 })

        // Verify autoPauseAfterLastClip defaults to false and persists cleanly
        val def = DawSettingsModel()
        assertFalse(def.autoPauseAfterLastClip)
        val enabled = ProjectSerializer.decodeSettings(
            ProjectSerializer.encodeSettings(def.copy(autoPauseAfterLastClip = true))
        )
        assertTrue(enabled.autoPauseAfterLastClip)
    }

    @Test
    fun dev7AiLiveContextSurgicalToolsAndPhilosophy() {
        // 1. Live workspace state + auto musical/technical diagnostics in DawAiContextBuilder
        val diagNotes = listOf(
            MidiNoteModel(1, 60, 0.0, 1.0, 0.80f), // C4 (in C Major)
            MidiNoteModel(2, 61, 1.0, 1.0, 0.80f), // C#4 (out of scale)
            MidiNoteModel(3, 64, 2.0, 1.0, 0.80f), // E4
            MidiNoteModel(4, 66, 3.0, 1.0, 0.80f), // F#4 (out of scale)
            MidiNoteModel(5, 67, 4.0, 1.0, 0.80f), // G4
            MidiNoteModel(6, 72, 5.0, 1.0, 0.80f)  // C5
        )
        val vocalClip = MidiClipModel(
            id = "c_vox",
            name = "Verse Vox",
            colorHex = 0xFF879ED1,
            startBeat = 0.0,
            lengthBeats = 8.0,
            loopLengthBeats = 8.0,
            looping = true,
            clipGain = 1.0f,
            scaleEnabled = true,
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR,
            notes = diagNotes
        )
        val audioClip = MidiClipModel(
            id = "c_aud",
            name = "Guitar Stem",
            colorHex = 0xFF88A89B,
            startBeat = 0.0,
            lengthBeats = 8.0,
            loopLengthBeats = 8.0,
            looping = false,
            clipGain = 2.0f,
            audioFilePath = "guitar_stem.wav",
            audioOffsetSec = 1.25,
            audioDurationSec = 6.5,
            flexEnabled = true,
            flexOriginalBpm = 124.0,
            flexPitchSemitones = -2.0f,
            flexMarkers = listOf(FlexMarker(1.0, 2.0), FlexMarker(2.0, 4.0))
        )
        val diagProject = DawProjectModel(
            name = "DiagSession",
            bpm = 120.0,
            timeSigNumerator = 4,
            timeSigDenominator = 4,
            scaleEnabled = true,
            scaleRoot = 0,
            scaleType = ScaleType.MAJOR,
            loopEnabled = true,
            loopStartBeat = 0.0,
            loopEndBeat = 16.0,
            metronomeEnabled = true,
            masterVolume = 0.92f,
            tracks = listOf(
                TrackModel(0, "Vocal Lead", 0xFF879ED1, trackType = TrackType.VOCAL, volume = 1.25f, clips = listOf(vocalClip)),
                TrackModel(1, "Empty Pad", 0xFFC8929A, trackType = TrackType.MIDI, clips = emptyList()),
                TrackModel(2, "Guitar Audio", 0xFF88A89B, trackType = TrackType.AUDIO, clips = listOf(audioClip))
            )
        )
        val liveState = DawAiLiveWorkspaceState(
            isPlaying = true,
            cpuLoadPercent = 34.8f,
            checkedTrackIndices = setOf(0, 2),
            checkedClipKeys = setOf(0 to "c_vox", 2 to "c_aud"),
            activeBottomTab = "PIANO_ROLL",
            showBottomDock = true,
            showKeyboardDock = true,
            defaultGridSnap = "1/16",
            clipGridSnap = "1/4",
            noteSnapEnabled = true,
            clipSnapEnabled = true,
            newClipLoopByDefault = false,
            autoPauseAfterLastClip = true,
            remoteBridgeHost = "192.168.1.20",
            remoteVocalEnabled = true,
            remotePluginCount = 5,
            preferredVocalVoicebankId = "remote_pc_chiaki"
        )
        val ctx = DawAiContextBuilder.buildPromptContext(
            project = diagProject,
            selectedTrackIndex = 0,
            selectedClipId = "c_vox",
            playheadBeat = 9.0,
            userPrompt = "帮我诊断一下这段旋律和混音",
            liveState = liveState
        )
        assertTrue(ctx.contains("LIVE:play=ON bar=3.2 metro=ON masterVol=0.92 cpu=34% loop=ON"))
        assertTrue(ctx.contains("dock=OPEN tab=PIANO_ROLL piano=ON"))
        assertTrue(ctx.contains("checkedTracks=[0,2]"))
        assertTrue(ctx.contains("checkedClips=[0:c_vox,2:c_aud]"))
        assertTrue(ctx.contains("pcBridge=192.168.1.20(5 plugins)"))
        assertTrue(ctx.contains("pcVocal=ON"))
        assertTrue(ctx.contains("SEL_CLIP(c_vox,len=8,gain=0.0dB,looping=ON,scale=C_MAJOR)"))
        assertTrue(ctx.contains("DIAG:"))
        assertTrue(ctx.contains("outOfScale=2/6"))
        assertTrue(ctx.contains("flatVelocity=true"))
        assertTrue(ctx.contains("pitchRange=C4..C5"))
        assertTrue(ctx.contains("headroomWarn="))
        assertTrue(ctx.contains("emptyTracks=1"))

        val audioCtx = DawAiContextBuilder.buildPromptContext(
            project = diagProject,
            selectedTrackIndex = 2,
            selectedClipId = "c_aud",
            playheadBeat = 0.0,
            liveState = liveState
        )
        assertTrue(audioCtx.contains("SEL_AUDIO_CLIP(c_aud,dur=6.50s,off=1.25s,gain=+6.0dB,flex=ON,origBpm=124.0,pitch=-2.0st,markers=2)"))

        // 2. Human-first artistic autonomy philosophy & surgical tools in system prompt
        val sysPrompt = DawAiProtocol.buildSystemPrompt(AppLanguage.EN)
        assertTrue(sysPrompt.contains("Human Creator First"))
        assertTrue(sysPrompt.contains("NOT the author or master"))
        assertTrue(sysPrompt.contains("Respect Creative Agency"))
        assertTrue(sysPrompt.contains("duplicate_clip"))
        assertTrue(sysPrompt.contains("split_clip"))
        assertTrue(sysPrompt.contains("seek_playhead"))
        assertTrue(sysPrompt.contains("humanizeVelocity"))
        assertTrue(sysPrompt.contains("setLyrics"))
        assertTrue(sysPrompt.contains("clipGainDb"))

        // 3. Parse & execute surgical tools: modify_clip_notes, update_clip_options, duplicate_clip, split_clip, seek_playhead
        val baseClip = MidiClipModel(
            id = "clip_main",
            name = "Phrase A",
            colorHex = 0xFF879ED1,
            startBeat = 0.0,
            lengthBeats = 4.0,
            loopLengthBeats = 4.0,
            looping = true,
            notes = listOf(
                MidiNoteModel(101, 60, 0.0, 0.5, 0.80f),
                MidiNoteModel(102, 62, 1.0, 0.5, 0.80f),
                MidiNoteModel(103, 64, 2.0, 0.5, 0.80f),
                MidiNoteModel(104, 67, 3.0, 0.5, 0.80f)
            )
        )
        val editProject = DawProjectModel(
            name = "SurgicalTest",
            bpm = 120.0,
            tracks = listOf(
                TrackModel(0, "Lead", 0xFF879ED1, trackType = TrackType.VOCAL, clips = listOf(baseClip))
            )
        )
        val surgicalJson = """
            {
              "summary": "Surgical polish & arrangement",
              "explanation": "Expanded phrase timing with subtle velocity/timing humanization, legato phrasing, and updated lyrics; also boosted gain, duplicated twice, split the first phrase, and positioned playhead for review.",
              "actions": [
                {
                  "type": "modify_clip_notes",
                  "trackIndex": 0,
                  "clipId": "clip_main",
                  "humanizeVelocity": 0.18,
                  "humanizeTimingBeats": 0.02,
                  "legato": true,
                  "timeScaleFactor": 2.0,
                  "setLyrics": ["风", "吹", "过", "山"],
                  "lyricsStartIndex": 0
                },
                {
                  "type": "update_clip_options",
                  "trackIndex": 0,
                  "clipId": "clip_main",
                  "clipGainDb": 6.0,
                  "muted": true
                },
                {
                  "type": "duplicate_clip",
                  "trackIndex": 0,
                  "clipId": "clip_main",
                  "count": 2
                },
                {
                  "type": "split_clip",
                  "trackIndex": 0,
                  "clipId": "clip_main",
                  "splitBeat": 4.0
                },
                {
                  "type": "set_project_meta",
                  "metronomeEnabled": true
                },
                {
                  "type": "seek_playhead",
                  "beat": 12.5
                }
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(surgicalJson)
        assertNotNull(plan)
        assertEquals(6, plan!!.actions.size)
        assertTrue(plan.actions[2] is DawAiAction.DuplicateClip)
        assertTrue(plan.actions[3] is DawAiAction.SplitClip)
        assertTrue(plan.actions[5] is DawAiAction.SeekPlayhead)

        // First verify modify_clip_notes alone for exact auto-expansion, legato, humanize & lyrics
        val modOnlyRes = DawAiCommandExecutor.applyPlan(
            project = editProject,
            plan = plan.copy(actions = listOf(plan.actions[0])),
            settings = DawSettingsModel(),
            selectedTrackIndex = 0,
            selectedClipId = "clip_main"
        )
        val modClip = modOnlyRes.updatedProject.tracks[0].clips.first()
        assertEquals(8.0, modClip.lengthBeats, 1e-6)
        assertEquals(8.0, modClip.loopLengthBeats, 1e-6)
        assertEquals(listOf("风", "吹", "过", "山"), modClip.notes.map { it.lyric })
        val vels = modClip.notes.map { it.velocity }
        assertTrue((vels.maxOf { it } - vels.minOf { it }) > 0.02f)
        // Legato connects each note cleanly to the next onset and the last note to clip end (8.0)
        for (i in 0 until modClip.notes.lastIndex) {
            val curEnd = modClip.notes[i].startBeat + modClip.notes[i].durationBeats
            assertEquals(modClip.notes[i + 1].startBeat, curEnd, 1e-4)
        }
        assertEquals(8.0, modClip.notes.last().startBeat + modClip.notes.last().durationBeats, 1e-4)
        assertTrue(modClip.notes.all { it.startBeat >= 0.0 })

        // Now execute full multi-action plan
        val fullRes = DawAiCommandExecutor.applyPlan(
            project = editProject,
            plan = plan,
            settings = DawSettingsModel(),
            selectedTrackIndex = 0,
            selectedClipId = "clip_main"
        )
        val clips = fullRes.updatedProject.tracks[0].clips
        // Original 8-beat clip duplicated x2 (0..8, 8..16, 16..24), then clip_main split at 4.0 -> 4 clips total!
        assertEquals(4, clips.size)
        assertEquals(0.0, clips[0].startBeat, 1e-6)
        assertEquals(4.0, clips[0].lengthBeats, 1e-6)
        assertEquals(4.0, clips[1].startBeat, 1e-6)
        assertEquals(4.0, clips[1].lengthBeats, 1e-6)
        assertEquals(8.0, clips[2].startBeat, 1e-6)
        assertEquals(8.0, clips[2].lengthBeats, 1e-6)
        assertEquals(16.0, clips[3].startBeat, 1e-6)
        assertEquals(8.0, clips[3].lengthBeats, 1e-6)
        // clipGainDb = +6.0 dB (~1.995x) & muted = true preserved across clones & split
        assertEquals(1.995f, clips[0].clipGain, 0.01f)
        assertTrue(clips[0].muted)
        assertTrue(clips[2].muted)
        // Playhead seek & metronome meta
        assertTrue(fullRes.updatedProject.metronomeEnabled)
        assertNotNull(fullRes.newPlayheadBeat)
        assertEquals(12.5, fullRes.newPlayheadBeat!!, 1e-6)
    }

    @Test
    fun quantizerSupportsGridsStrengthSwingDurationAndSelection() {
        val notes = listOf(
            MidiNoteModel(id = 10L, pitch = 60, startBeat = 0.08, durationBeats = 0.42),
            MidiNoteModel(id = 11L, pitch = 62, startBeat = 0.54, durationBeats = 0.30),
            MidiNoteModel(id = 12L, pitch = 64, startBeat = 1.07, durationBeats = 0.60)
        )
        // 1) Hard 1/8 quantize, start only
        val hard = MidiNoteQuantizer.quantize(
            notes = notes,
            options = QuantizeOptions(grid = QuantizeGrid.EIGHTH_1_8, strength = 1.0f, swing = 0.0f, quantizeDuration = false)
        )
        assertEquals(0.0, hard[0].startBeat, 1e-5)
        assertEquals(0.42, hard[0].durationBeats, 1e-5)
        assertEquals(0.5, hard[1].startBeat, 1e-5)
        assertEquals(1.0, hard[2].startBeat, 1e-5)

        // 2) 50% strength interpolates halfway toward grid
        val half = MidiNoteQuantizer.quantize(
            notes = notes,
            options = QuantizeOptions(grid = QuantizeGrid.EIGHTH_1_8, strength = 0.5f, swing = 0.0f, quantizeDuration = false)
        )
        assertEquals(0.04, half[0].startBeat, 1e-5)
        assertEquals(0.52, half[1].startBeat, 1e-5)

        // 3) Swing 50% delays odd subdivision (step 1 at 0.5) by grid * (0.5 * 2/3) = 0.5 * 1/3 = 1/6 beat
        val swung = MidiNoteQuantizer.quantize(
            notes = notes,
            options = QuantizeOptions(grid = QuantizeGrid.EIGHTH_1_8, strength = 1.0f, swing = 0.5f, quantizeDuration = true)
        )
        assertEquals(0.0, swung[0].startBeat, 1e-5)
        assertEquals(0.5 + (0.5 / 3.0), swung[1].startBeat, 1e-5)
        assertEquals(1.0, swung[2].startBeat, 1e-5)
        assertEquals(0.5, swung[0].durationBeats, 1e-5)
        assertEquals(0.5, swung[1].durationBeats, 1e-5)

        // 4) Triplet 1/8T + selectedOnly leaves unselected notes untouched
        val tripletSel = MidiNoteQuantizer.quantize(
            notes = notes,
            options = QuantizeOptions(grid = QuantizeGrid.EIGHTH_TRIPLET_1_8T, strength = 1.0f, selectedOnly = true),
            selectedNoteIds = setOf(11L)
        )
        assertEquals(0.08, tripletSel[0].startBeat, 1e-5)
        assertEquals(2.0 / 3.0, tripletSel[1].startBeat, 1e-4)
        assertEquals(1.07, tripletSel[2].startBeat, 1e-5)
    }

    @Test
    fun clipFadesRoundtripAndClampOnSplitAndTrim() {
        val clip = MidiClipModel(
            id = "fade_audio",
            name = "Pad Stem",
            colorHex = 0xFF879ED1,
            startBeat = 0.0,
            lengthBeats = 8.0,
            loopLengthBeats = 8.0,
            looping = false,
            fadeInBeats = 2.0,
            fadeOutBeats = 1.5,
            fadeInCurve = 0.35f,
            fadeOutCurve = -0.25f,
            audioFilePath = "media/pad.wav",
            audioDurationSec = 4.0
        )
        val project = DemoProjectFactory.createStarterSession().let { p ->
            p.copy(tracks = listOf(p.tracks.first().copy(trackType = TrackType.AUDIO, clips = listOf(clip))))
        }
        val decoded = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(project))
        val rtClip = decoded.tracks[0].clips[0]
        assertEquals(2.0, rtClip.fadeInBeats, 1e-5)
        assertEquals(1.5, rtClip.fadeOutBeats, 1e-5)
        assertEquals(0.35f, rtClip.fadeInCurve, 1e-4f)
        assertEquals(-0.25f, rtClip.fadeOutCurve, 1e-4f)

        val split = ClipArrangementOps.splitClipAtBeat(rtClip, splitBeat = 4.0, bpm = 120.0)
        assertNotNull(split)
        assertEquals(2.0, split!!.first.fadeInBeats, 1e-5)
        assertEquals(0.0, split.first.fadeOutBeats, 1e-5)
        assertEquals(0.0, split.second.fadeInBeats, 1e-5)
        assertEquals(1.5, split.second.fadeOutBeats, 1e-5)
    }

    @Test
    fun schemaV5MigrationAndUnknownExtensionsRoundtrip() {
        // Legacy v1 payload missing timeSig, scale, trackUid, trackType, fades
        val legacyV1 = """
            {
              "version": 1,
              "app": "IridesWave",
              "name": "Legacy 0.1 Song",
              "bpm": 118.0,
              "tracks": [
                {
                  "index": 0,
                  "name": "Vocal Legacy",
                  "colorHex": 4287078097,
                  "clips": [
                    {
                      "id": "c0",
                      "name": "Verse",
                      "startBeat": 0.0,
                      "lengthBeats": 4.0,
                      "notes": [[1, 60, 0.0, 1.0, 0.85, 0, "la"]]
                    }
                  ],
                  "devices": [
                    {
                      "slotIndex": 0,
                      "pluginId": "openutau:builtin_sora",
                      "displayName": "Sora",
                      "isInstrument": true,
                      "backend": "OPENUTAU_VOCAL",
                      "params": [[0, 0]]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val report = ProjectSerializer.decodeProjectBundleWithReport(legacyV1)
        assertEquals(1, report.sourceSchemaVersion)
        assertTrue(report.migratedFromLegacy)
        assertFalse(report.createdByNewerVersion)
        assertEquals(TrackType.VOCAL, report.bundle.project.tracks[0].trackType)
        assertEquals("trk_0", report.bundle.project.tracks[0].trackUid)
        assertEquals(0.0, report.bundle.project.tracks[0].clips[0].fadeInBeats, 1e-6)

        // Future v99 payload with unknown top-level extension must survive roundtrip
        val futureV99 = """
            {
              "version": 99,
              "schemaVersion": 99,
              "minReaderVersion": 5,
              "appVersion": "0.9.0",
              "name": "Future Song",
              "bpm": 128.0,
              "futureBusMatrix": {"buses": [1, 2], "pdc": true},
              "tracks": []
            }
        """.trimIndent()
        val futureReport = ProjectSerializer.decodeProjectBundleWithReport(futureV99)
        assertTrue(futureReport.createdByNewerVersion)
        assertEquals("0.9.0", futureReport.fileAppVersion)
        assertTrue(futureReport.bundle.project.unknownExtensionsJson.containsKey("futureBusMatrix"))
        val reencoded = ProjectSerializer.encodeProject(futureReport.bundle.project)
        assertTrue(reencoded.contains("\"futureBusMatrix\""))
        val redecoded = ProjectSerializer.decodeProject(reencoded)
        assertTrue(redecoded.unknownExtensionsJson.containsKey("futureBusMatrix"))
    }

    @Test
    fun aiVocalPitchBendClampsWildDipsAndAddsNeutralAnchors() {
        val vocalTrack = TrackModel(
            index = 0,
            name = "Lead Vocal",
            colorHex = 0xFFD492B4,
            trackType = TrackType.VOCAL,
            clips = listOf(
                MidiClipModel(
                    id = "v_clip",
                    name = "Chorus",
                    colorHex = 0xFFD492B4,
                    startBeat = 0.0,
                    lengthBeats = 8.0,
                    loopLengthBeats = 8.0,
                    notes = listOf(MidiNoteModel(1, 64, 1.0, 2.0, lyric = "ah"))
                )
            ),
            devices = listOf(
                DeviceModel(
                    slotIndex = 0,
                    pluginId = "openutau:builtin_sora",
                    displayName = "Sora",
                    isInstrument = true,
                    backend = DeviceBackend.OPENUTAU_VOCAL,
                    parameters = DemoProjectFactory.defaultOpenUtauVocalParams(0)
                )
            )
        )
        val project = DawProjectModel(name = "VocalSafety", bpm = 120.0, tracks = listOf(vocalTrack))
        val badAiJson = """
            {
              "summary": "Add vocal bend",
              "actions": [
                {
                  "type": "set_clip_automation",
                  "trackIndex": 0,
                  "clipId": "v_clip",
                  "param": "PITCH_BEND",
                  "points": [
                    {"b": 1.0, "v": 0.0},
                    {"b": 2.0, "v": 0.1},
                    {"b": 3.0, "v": 1.0}
                  ]
                }
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(badAiJson)
        assertNotNull(plan)
        val res = DawAiCommandExecutor.applyPlan(project, plan!!, DawSettingsModel(), 0, "v_clip")
        val env = res.updatedProject.tracks[0].clips[0].envelopes.firstOrNull { it.param == EnvelopeParamType.PITCH_BEND }
        assertNotNull(env)
        // Must clamp extreme 0.0 / 1.0 (-12/+12st) within ±2.5st around 0.5 (~0.3958..0.6042)
        val minV = env!!.points.minOf { it.value }
        val maxV = env.points.maxOf { it.value }
        assertTrue("Expected vocal pitch bend min >= 0.39, got $minV", minV >= 0.39f)
        assertTrue("Expected vocal pitch bend max <= 0.61, got $maxV", maxV <= 0.61f)
        // Must bracket with neutral 0.5 anchors at boundaries
        assertEquals(0.5f, env.points.first().value, 1e-4f)
        assertEquals(0.5f, env.points.last().value, 1e-4f)
    }

    @Test
    fun utauPrefixMapCharacterYamlAndAliasCandidatesResolveMultiPitchVcv() {
        assertEquals(60, OpenUtauOtoParser.parseMidiNoteName("C4"))
        assertEquals(61, OpenUtauOtoParser.parseMidiNoteName("C#4"))
        assertEquals(58, OpenUtauOtoParser.parseMidiNoteName("Bb3"))
        assertEquals(69, OpenUtauOtoParser.parseMidiNoteName("A4"))

        val prefixMapText = """
            # Multi-pitch prefix.map
            C3	low_	_C3
            C4		_C4
            A4		_A4
        """.trimIndent()
        val pm = OpenUtauOtoParser.parsePrefixMap(prefixMapText)
        assertEquals("_C4", pm.resolveForPitch(60)?.suffix)
        assertEquals("low_", pm.resolveForPitch(48)?.prefix)
        // Nearest fallback for F4 (65) -> C4 (60) or A4 (69): distance 5 vs 4 -> A4
        assertEquals("_A4", pm.resolveForPitch(65)?.suffix)

        val charYamlText = """
            name: Defoko Test
            text_file_encoding: shift_jis
            default_phonemizer: OpenUtau.Plugin.Builtin.JapaneseVCVPhonemizer
            subbanks:
              - color: ""
                prefix: ""
                suffix: "_soft"
                tone_ranges:
                  - C3-B3
              - color: "Power"
                suffix: "_pwr"
                tone_ranges: [C4-C5]
        """.trimIndent()
        val charYaml = OpenUtauOtoParser.parseCharacterYaml(charYamlText)
        assertEquals("Defoko Test", charYaml.name)
        assertEquals("shift_jis", charYaml.textFileEncoding)
        assertEquals(2, charYaml.subbanks.size)
        val overlay = charYaml.toPrefixMapOverlay()
        assertEquals("_soft", overlay.resolveForPitch(55)?.suffix)

        // Katakana & Hiragana digraph analysis
        assertEquals("kya", OpenUtauPhonemizer.analyze("きゃ").normalizedAlias)
        assertEquals("sha", OpenUtauPhonemizer.analyze("シャ").normalizedAlias)
        assertEquals("va", OpenUtauPhonemizer.analyze("ヴァ").normalizedAlias)
        assertEquals("ga", OpenUtauPhonemizer.analyze("ガ").normalizedAlias)

        // VCV + prefix.map candidate resolution
        val cands = OpenUtauPhonemizer.resolveUtauAliasCandidates(
            lyric = "か",
            prevVowelChar = "a",
            midiPitch = 60,
            prefixMap = pm
        )
        assertTrue("Expected VCV+suffix 'a か_c4' in $cands", cands.contains("a か_c4"))
        assertTrue("Expected VCV 'a か' in $cands", cands.contains("a か"))
        assertTrue("Expected romaji VCV 'a ka_c4' in $cands", cands.contains("a ka_c4"))
        assertTrue("Expected CV 'か_c4' in $cands", cands.contains("か_c4"))
        assertTrue(cands.indexOf("a か_c4") < cands.indexOf("か"))

        // Continuation dash preserves previous vowel
        val contCands = OpenUtauPhonemizer.resolveUtauAliasCandidates(
            lyric = "ー",
            prevVowelChar = "i",
            midiPitch = 60,
            prefixMap = pm
        )
        assertTrue("Expected vowel continuation 'i i_c4' or 'i_c4' in $contCands", contCands.any { it.contains("i") })
    }

    @Test
    fun dev2ClipLeftTrimPreservesAbsoluteBeatsAndSettingsFoldersMetadataRoundtrip() {
        // 1. Left-edge clip trim inward & outward must keep notes/envelopes at exact absolute timeline beats
        val origClip = MidiClipModel(
            id = "trim_test",
            name = "Lead",
            colorHex = 0xFF879ED1,
            startBeat = 4.0,
            lengthBeats = 8.0,
            loopLengthBeats = 8.0,
            looping = false,
            notes = listOf(
                MidiNoteModel(id = 1L, pitch = 60, startBeat = 1.0, durationBeats = 1.0, velocity = 0.8f), // abs 5.0
                MidiNoteModel(id = 2L, pitch = 64, startBeat = 3.0, durationBeats = 2.0, velocity = 0.9f)  // abs 7.0
            ),
            envelopes = listOf(
                ClipEnvelopeLane(
                    param = EnvelopeParamType.PITCH_BEND,
                    points = listOf(EnvelopePoint(beat = 2.0, value = 0.75f)) // abs 6.0
                )
            ),
            audioFilePath = "samples/take.wav",
            audioOffsetSec = 1.0,
            audioDurationSec = 10.0,
            fadeInBeats = 0.5,
            fadeOutBeats = 0.5
        )
        // Trim left edge inward from beat 4.0 -> beat 6.0 (shift +2 beats at 120 BPM = +1.0s audio offset)
        val trimmedIn = ClipArrangementOps.resizeClipBounds(origClip, newStartBeat = 6.0, newLengthBeats = 6.0, bpm = 120.0)
        assertEquals(6.0, trimmedIn.startBeat, 1e-6)
        assertEquals(6.0, trimmedIn.lengthBeats, 1e-6)
        assertEquals(2.0, trimmedIn.audioOffsetSec, 1e-6)
        // Note 1 (abs 5.0..6.0) is cleanly clipped out; Note 2 (abs 7.0..9.0) stays at abs 7.0 (local 1.0)
        assertEquals(1, trimmedIn.notes.size)
        assertEquals(7.0, trimmedIn.startBeat + trimmedIn.notes[0].startBeat, 1e-6)
        assertEquals(6.0, trimmedIn.startBeat + trimmedIn.envelopes[0].points[0].beat, 1e-6)

        // Extend left edge outward from beat 4.0 -> beat 2.0 (shift -2 beats at 120 BPM = -1.0s audio offset)
        val extendedOut = ClipArrangementOps.resizeClipBounds(origClip, newStartBeat = 2.0, newLengthBeats = 10.0, bpm = 120.0)
        assertEquals(2.0, extendedOut.startBeat, 1e-6)
        assertEquals(10.0, extendedOut.lengthBeats, 1e-6)
        assertEquals(0.0, extendedOut.audioOffsetSec, 1e-6)
        assertEquals(5.0, extendedOut.startBeat + extendedOut.notes[0].startBeat, 1e-6)
        assertEquals(7.0, extendedOut.startBeat + extendedOut.notes[1].startBeat, 1e-6)
        assertEquals(6.0, extendedOut.startBeat + extendedOut.envelopes[0].points[0].beat, 1e-6)

        // 2. Hierarchical ProjectFolder (parentId) encode/decode roundtrip
        val rootFld = ProjectFolder(id = "f_root", name = "Demos", colorHex = 0xFF879ED1, parentId = null)
        val subFld = ProjectFolder(id = "f_sub", name = "Vocaloid", colorHex = 0xFFD492B4, parentId = "f_root")
        val encodedFlds = ProjectSerializer.encodeFolders(listOf(rootFld, subFld), mapOf("Song.irides" to "f_sub"))
        val (decFlds, decAssigns) = ProjectSerializer.decodeFolders(encodedFlds)
        assertEquals(2, decFlds.size)
        assertEquals(null, decFlds[0].parentId)
        assertEquals("f_root", decFlds[1].parentId)
        assertEquals("f_sub", decAssigns["Song.irides"])

        // 3. New DawSettingsModel fields roundtrip (Studio startup, .irsp snapshot toggle, default metadata, Library favorites/colors/audio folders)
        val settings = DawSettingsModel(
            launchDirectlyToStudio = false,
            lastOpenedProjectFileName = "MyTrack.irides",
            includeSnapshotsInIrsp = false,
            defaultExportArtist = "光波测试艺术家",
            defaultExportAlbum = "Irides Demo EP",
            defaultExportCopyright = "© 2026 IridesWave",
            resourceFavorites = setOf("synth_supersaw", "prj_MyTrack.irides"),
            resourceCustomColors = mapOf("synth_supersaw" to 0xFFF43F5EL, "audio_kick.wav" to 0xFF10B981L),
            audioFolders = listOf(rootFld, subFld),
            audioFolderAssignments = mapOf("kick.wav" to "f_sub")
        )
        val rtSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(false, rtSettings.launchDirectlyToStudio)
        assertEquals("MyTrack.irides", rtSettings.lastOpenedProjectFileName)
        assertEquals(false, rtSettings.includeSnapshotsInIrsp)
        assertEquals("光波测试艺术家", rtSettings.defaultExportArtist)
        assertEquals("Irides Demo EP", rtSettings.defaultExportAlbum)
        assertEquals("© 2026 IridesWave", rtSettings.defaultExportCopyright)
        assertEquals(setOf("synth_supersaw", "prj_MyTrack.irides"), rtSettings.resourceFavorites)
        assertEquals(0xFFF43F5EL, rtSettings.resourceCustomColors["synth_supersaw"])
        assertEquals(2, rtSettings.audioFolders.size)
        assertEquals("f_root", rtSettings.audioFolders[1].parentId)
        assertEquals("f_sub", rtSettings.audioFolderAssignments["kick.wav"])

        // 4. MIDI export embeds UTF-8 metadata cleanly
        val midiProj = DemoProjectFactory.createStarterSession()
        val midiBytes = MidiFileExporter.encodeProjectToMidi(
            midiProj,
            AudioExportMetadata(
                title = "星光序曲",
                artist = "IridesWave",
                copyright = "GPLv3"
            )
        )
        assertTrue(midiBytes.size > 64)
        assertEquals("MThd", String(midiBytes, 0, 4, Charsets.US_ASCII))
        val midiUtf8 = String(midiBytes, Charsets.UTF_8)
        assertTrue("Expected UTF-8 title in MIDI", midiUtf8.contains("星光序曲"))
        assertTrue("Expected copyright in MIDI", midiUtf8.contains("GPLv3"))
    }

    @Test
    fun `dev4 envelope forward-only sampling, AAP parameter roundtrip, and categorized ONNX catalog`() {
        // 1. Control points only affect the curve from the point onward; prior beats return null
        val lane = ClipEnvelopeLane(
            param = EnvelopeParamType.FILTER_CUTOFF,
            points = listOf(
                EnvelopePoint(beat = 2.0, value = 0.25f),
                EnvelopePoint(beat = 4.0, value = 0.75f)
            )
        )
        assertEquals(null, lane.sampleAt(0.0))
        assertEquals(null, lane.sampleAt(1.99))
        assertEquals(0.25f, lane.sampleAt(2.0)!!, 1e-4f)
        assertEquals(0.50f, lane.sampleAt(3.0)!!, 1e-4f)
        assertEquals(0.75f, lane.sampleAt(4.0)!!, 1e-4f)
        assertEquals(0.75f, lane.sampleAt(8.0)!!, 1e-4f)

        // 2. REMOTE_AAP_PLUGIN parameters preserve custom param descriptors on save/load
        val aapDev = DeviceModel(
            slotIndex = 0,
            pluginId = "urn:example:aap:synth",
            packageName = "org.example.aap",
            displayName = "Example AAP Synth",
            isInstrument = true,
            hasNativeGui = true,
            backend = DeviceBackend.REMOTE_AAP_PLUGIN,
            parameters = listOf(
                ParameterModel(id = 7, name = "Cutoff", group = "AAP", minValue = 20f, maxValue = 20000f, value = 1200f)
            )
        )
        val proj = DawProjectModel(
            name = "AapParamRoundtrip",
            tracks = listOf(TrackModel(index = 0, name = "AAP", colorHex = 0xFF38BDF8L, devices = listOf(aapDev)))
        )
        val rtProj = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        val rtDev = rtProj.tracks[0].devices[0]
        assertEquals(DeviceBackend.REMOTE_AAP_PLUGIN, rtDev.backend)
        assertEquals(true, rtDev.hasNativeGui)
        assertEquals(1, rtDev.parameters.size)
        assertEquals(7, rtDev.parameters[0].id)
        assertEquals("Cutoff", rtDev.parameters[0].name)
        assertEquals(1200f, rtDev.parameters[0].value, 1e-2f)

        // 3. All 4 RecognitionModelCategory tabs have catalog models
        for (cat in RecognitionModelCategory.entries) {
            assertTrue("Expected models for $cat", RecognitionModelCatalog.modelsForCategory(cat).isNotEmpty())
        }
    }

    @Test
    fun lydianScaleSnapsNaturalFourthUpToRaisedFourth() {
        // C Lydian (root=0): F4 (65) -> F#4 (66)
        assertEquals(66, ScaleType.LYDIAN.snapToNearestInScale(65, 0))
        // G Lydian (root=7): C4 (60) -> C#4 (61)
        assertEquals(61, ScaleType.LYDIAN.snapToNearestInScale(60, 7))
        // F Lydian (root=5): Bb4 (70) -> B4 (71)
        assertEquals(71, ScaleType.LYDIAN.snapToNearestInScale(70, 5))
        // Top MIDI boundary: D Lydian (root=2), pitch 127 is G9 (rel == 5) -> cannot exceed 127, falls back to 126 (F#9)
        assertEquals(126, ScaleType.LYDIAN.snapToNearestInScale(127, 2))
        // Existing behavior preserved for other out-of-scale notes in Lydian (e.g., C#4 (61) in C Lydian -> C4 (60))
        assertEquals(60, ScaleType.LYDIAN.snapToNearestInScale(61, 0))
        // Existing behavior preserved for Major scale (F#4 (66) in C Major -> F4 (65))
        assertEquals(65, ScaleType.MAJOR.snapToNearestInScale(66, 0))

        // ClipArrangementOps.normalizeNotesToScale with LYDIAN snaps natural 4th up to #4
        val notes = listOf(
            MidiNoteModel(id = 1L, pitch = 60, startBeat = 0.0, durationBeats = 1.0), // C4 (in C Lydian)
            MidiNoteModel(id = 2L, pitch = 65, startBeat = 1.0, durationBeats = 1.0), // F4 -> F#4 (66)
            MidiNoteModel(id = 3L, pitch = 67, startBeat = 2.0, durationBeats = 1.0)  // G4 (in C Lydian)
        )
        val normalized = ClipArrangementOps.normalizeNotesToScale(
            notes = notes,
            scaleRoot = 0,
            scaleType = ScaleType.LYDIAN
        )
        assertEquals(listOf(60, 66, 67), normalized.map { it.pitch })
        assertTrue(normalized.all { ScaleType.LYDIAN.containsPitch(it.pitch, 0) })
    }

    @Test
    fun aapDeviceAndNewSettingsRoundtripInSerializer() {
        assertEquals("0.5.0", ProjectSerializer.APP_VERSION_TAG)

        val aapDev = DeviceModel(
            slotIndex = 0,
            pluginId = "urn:org.example:aap:dexed",
            packageName = "org.example.dexed",
            displayName = "Dexed AAP",
            isInstrument = true,
            hasNativeGui = true,
            backend = DeviceBackend.REMOTE_AAP_PLUGIN,
            parameters = listOf(
                ParameterModel(id = 1, name = "Algorithm", group = "Synth", minValue = 0f, maxValue = 31f, value = 12f)
            ),
            aapStateBase64 = "U01BTExfQUFQX1NUQVRFX0JMT0I=",
            aapPresetIndex = 5,
            aapPresetName = "E.PIANO 1"
        )
        val proj = DawProjectModel(
            name = "AapStateRoundtrip",
            tracks = listOf(
                TrackModel(
                    index = 0,
                    name = "AAP Synth",
                    colorHex = 0xFF879ED1L,
                    devices = listOf(aapDev)
                )
            )
        )
        val encodedProj = ProjectSerializer.encodeProject(proj)
        assertTrue(encodedProj.contains("\"aapStateBase64\""))
        assertTrue(encodedProj.contains("\"aapPresetIndex\":5"))
        assertTrue(encodedProj.contains("\"aapPresetName\":\"E.PIANO 1\""))

        val decodedProj = ProjectSerializer.decodeProject(encodedProj)
        val rtDev = decodedProj.tracks[0].devices[0]
        assertEquals("U01BTExfQUFQX1NUQVRFX0JMT0I=", rtDev.aapStateBase64)
        assertEquals(5, rtDev.aapPresetIndex)
        assertEquals("E.PIANO 1", rtDev.aapPresetName)

        // Default/empty AAP state metadata stays omitted in serialized JSON
        val defaultProj = DawProjectModel(
            name = "DefaultAapOmit",
            tracks = listOf(
                TrackModel(
                    index = 0,
                    name = "Plain",
                    colorHex = 0xFF879ED1L,
                    devices = listOf(aapDev.copy(aapStateBase64 = "", aapPresetIndex = -1, aapPresetName = ""))
                )
            )
        )
        val defaultEncoded = ProjectSerializer.encodeProject(defaultProj)
        assertFalse(defaultEncoded.contains("\"aapStateBase64\""))
        assertFalse(defaultEncoded.contains("\"aapPresetIndex\""))
        assertFalse(defaultEncoded.contains("\"aapPresetName\""))

        // New DawSettingsModel fields roundtrip
        val defaultSettings = DawSettingsModel()
        assertFalse(defaultSettings.autoEmbedAapGuiInRack)
        assertEquals("", defaultSettings.defaultVocalVoicebankId)

        val customSettings = defaultSettings.copy(
            autoEmbedAapGuiInRack = true,
            aapMultiWindowEnabled = false,
            smoothReturnAndLoopScrollAnimation = false,
            independentDockHeights = false,
            layout = defaultSettings.layout.copy(
                deviceRackPanelRatio = 0.31f,
                pianoRollPanelRatio = 0.62f
            ),
            defaultVocalVoicebankId = "remote_pc_chiaki"
        )
        val decodedSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(customSettings))
        assertTrue(decodedSettings.autoEmbedAapGuiInRack)
        assertFalse(decodedSettings.aapMultiWindowEnabled)
        assertFalse(decodedSettings.smoothReturnAndLoopScrollAnimation)
        assertFalse(decodedSettings.independentDockHeights)
        assertEquals(0.31f, decodedSettings.layout.deviceRackPanelRatio, 0.001f)
        assertEquals(0.62f, decodedSettings.layout.pianoRollPanelRatio, 0.001f)
        assertEquals("remote_pc_chiaki", decodedSettings.defaultVocalVoicebankId)
    }

    @Test
    fun aiAssistantCanAdjustExternalPluginParamsWithoutFullReload() {
        val aapSynth = DeviceModel(
            slotIndex = 0,
            pluginId = "urn:example:aap:polysynth",
            packageName = "org.example.polysynth",
            displayName = "PolySynth AAP",
            isInstrument = true,
            hasNativeGui = true,
            backend = DeviceBackend.REMOTE_AAP_PLUGIN,
            parameters = listOf(
                ParameterModel(id = 10, name = "Cutoff", group = "Filter", minValue = 20f, maxValue = 20000f, value = 1000f),
                ParameterModel(id = 11, name = "Resonance", group = "Filter", minValue = 0f, maxValue = 1f, value = 0.25f)
            )
        )
        val aapFx = DeviceModel(
            slotIndex = 1,
            pluginId = "urn:example:aap:plate",
            packageName = "org.example.plate",
            displayName = "Plate Reverb AAP",
            isInstrument = false,
            backend = DeviceBackend.REMOTE_AAP_PLUGIN,
            parameters = listOf(
                ParameterModel(id = 2, name = "Mix", group = "Reverb", minValue = 0f, maxValue = 1f, value = 0.20f)
            )
        )
        val project = DawProjectModel(
            name = "AapAiTest",
            tracks = listOf(
                TrackModel(index = 0, name = "AAP Lead", colorHex = 0xFF879ED1L, devices = listOf(aapSynth)),
                TrackModel(index = 1, name = "AAP FX Track", colorHex = 0xFF88A89BL, devices = listOf(aapFx))
            )
        )

        // Selected track with external AAP plugin always emits SEL_PARAMS even for non-sound-design prompt
        val neutralCtx = DawAiContextBuilder.buildPromptContext(
            project = project,
            selectedTrackIndex = 0,
            selectedClipId = null,
            playheadBeat = 0.0,
            userPrompt = "看看当前工程"
        )
        assertTrue(neutralCtx.contains("SEL_PARAMS(#0):"))
        assertTrue(neutralCtx.contains("10:Cutoff=1000[20..20000]"))
        assertTrue(neutralCtx.contains("11:Resonance=0.25"))

        // Plugin/knob adjustment prompt also emits EXT_PARAMS for other tracks with external plugins
        val tweakCtx = DawAiContextBuilder.buildPromptContext(
            project = project,
            selectedTrackIndex = 0,
            selectedClipId = null,
            playheadBeat = 0.0,
            userPrompt = "把插件旋钮调亮一点，混响开大一点"
        )
        assertTrue(tweakCtx.contains("SEL_PARAMS(#0):"))
        assertTrue(tweakCtx.contains("EXT_PARAMS(#1):"))
        assertTrue(tweakCtx.contains("2:Mix=0.20"))

        val sysPrompt = DawAiProtocol.buildSystemPrompt(AppLanguage.EN)
        assertTrue(sysPrompt.contains("external AAP/CLAP/LAN plugins"))

        val llmJson = """
            {
              "summary": "Brighten AAP Synth & Boost Reverb",
              "explanation": "Raised Cutoff and Resonance on PolySynth AAP and increased Plate Reverb Mix in place.",
              "actions": [
                {
                  "type": "set_device_params",
                  "trackIndex": 0,
                  "slot": 0,
                  "params": [
                    {"id": 10, "value": 8500.0},
                    {"name": "Resonance", "norm": 0.65}
                  ]
                },
                {
                  "type": "set_device_params",
                  "trackIndex": 1,
                  "slot": 1,
                  "params": [
                    {"id": 2, "norm": 0.55}
                  ]
                }
              ]
            }
        """.trimIndent()
        val plan = DawAiProtocol.parsePlanFromLlmText(llmJson)
        assertNotNull(plan)
        assertEquals(2, plan!!.actions.size)
        assertTrue(plan.actions[0] is DawAiAction.SetDeviceParameters)

        val applied = DawAiCommandExecutor.applyPlan(
            project = project,
            plan = plan,
            settings = DawSettingsModel(),
            selectedTrackIndex = 0,
            selectedClipId = null
        )
        assertFalse("SetDeviceParameters must NOT trigger fullReload", applied.requiresFullReload)
        assertEquals(setOf(0, 1), applied.modifiedTrackIndices)

        val updatedSynthParams = applied.updatedProject.tracks[0].devices[0].parameters
        assertEquals(8500f, updatedSynthParams.first { it.id == 10 }.value, 1e-2f)
        assertEquals(0.65f, updatedSynthParams.first { it.id == 11 }.value, 1e-4f)
        val updatedFxParams = applied.updatedProject.tracks[1].devices[0].parameters
        assertEquals(0.55f, updatedFxParams.first { it.id == 2 }.value, 1e-4f)
    }

    @Test
    fun midiRecorderRespectsBeatsPerBarAndMonotonicTiming() {
        val recorder = MidiRecorder()
        // 3/4 meter: bar boundaries are at 0.0, 3.0, 6.0, 9.0...
        recorder.start(trackIndex = 0, startBeat = 3.2, quantizeBeats = 0.0, beatsPerBar = 3.0)

        // Note 1 starts at 4.0, advances playhead to 5.0
        recorder.onNoteOn(60, 0.9f, 4.0)
        val preview = recorder.updatePlayhead(5.0)
        assertNotNull(preview)
        // Preview starts at the exact record position (3.2) and its end must not overshoot the playhead.
        assertEquals(3.2, preview!!.startBeat, 1e-6)
        assertEquals(5.0, preview.currentEndBeat, 1e-6)
        assertEquals(1, preview.notes.size)
        assertEquals(0.8, preview.notes[0].startBeat, 1e-6)

        // Transient pre-wrap glitch (< recordStartBeat 3.2) during onNoteOff must clamp to latestBeat (5.0),
        // NOT collapse backwards to recordStartBeat (3.2) which would be < startBeatAbs (4.0)!
        recorder.onNoteOff(60, 0.5)

        // Subsequent note on with another pre-wrap glitch (< recordStartBeat) also stays monotonic at latestBeat (5.0)
        recorder.onNoteOn(64, 0.85f, 1.0)
        recorder.onNoteOff(64, 6.5)

        val clip = recorder.stopAndFinalize(
            endBeat = 6.5,
            clipId = "rec_3_4",
            clipName = "Waltz Take",
            colorHex = 0xFF879ED1L
        )
        assertNotNull(clip)
        // Clip starts at the exact armed record position (3.2) and the visible length is the exact
        // recorded span 3.2..6.5; loopLengthBeats stays bar-aligned (ceil(3.3/3)=2 bars => 6.0).
        assertEquals(3.2, clip!!.startBeat, 1e-6)
        assertEquals(3.3, clip.lengthBeats, 1e-6)
        assertEquals(6.0, clip.loopLengthBeats, 1e-6)
        assertEquals(2, clip.notes.size)

        // Note 1: abs 4.0..5.0 -> rel start 0.8, duration 1.0
        assertEquals(60, clip.notes[0].pitch)
        assertEquals(0.8, clip.notes[0].startBeat, 1e-6)
        assertEquals(1.0, clip.notes[0].durationBeats, 1e-6)

        // Note 2: abs 5.0..6.5 -> rel start 1.8, duration 1.5
        assertEquals(64, clip.notes[1].pitch)
        assertEquals(1.8, clip.notes[1].startBeat, 1e-6)
        assertEquals(1.5, clip.notes[1].durationBeats, 1e-6)
    }

    @Test
    fun midiRecorderDeduplicatesBounceNoteOnAndPreservesRapidRepeats() {
        val recorder = MidiRecorder()
        recorder.start(trackIndex = 0, startBeat = 0.0, quantizeBeats = 0.0, beatsPerBar = 4.0)

        // Initial NoteOn followed 5ms / 0.01 beats later by a mirrored/bounce NoteOn on the same pitch
        recorder.onNoteOn(60, 0.70f, currentBeat = 1.0, nowMs = 1000L)
        recorder.onNoteOn(60, 0.90f, currentBeat = 1.01, nowMs = 1005L)
        // Another bounce within 35ms even if beat jitter >= 0.04
        recorder.onNoteOn(60, 0.65f, currentBeat = 1.05, nowMs = 1020L)
        // Hold for a full 1.5-beat note and release cleanly
        recorder.onNoteOff(60, currentBeat = 2.5)

        // Legitimate rapid repeated notes on the same pitch separated by onNoteOff
        recorder.onNoteOn(60, 0.85f, currentBeat = 3.0, nowMs = 2000L)
        recorder.onNoteOff(60, currentBeat = 3.125)
        recorder.onNoteOn(60, 0.88f, currentBeat = 3.15, nowMs = 2010L)
        recorder.onNoteOff(60, currentBeat = 3.5)

        val clip = recorder.stopAndFinalize(
            endBeat = 4.0,
            clipId = "rec_dedupe",
            clipName = "Clean Take",
            colorHex = 0xFF879ED1L
        )
        assertNotNull(clip)
        // Must have 3 notes total: 1 clean long note (no overlapping 0.0625 ghost!) + 2 rapid repeated notes
        assertEquals(3, clip!!.notes.size)
        assertEquals(60, clip.notes[0].pitch)
        assertEquals(1.0, clip.notes[0].startBeat, 1e-6)
        assertEquals(1.5, clip.notes[0].durationBeats, 1e-6)
        assertEquals(0.90f, clip.notes[0].velocity, 1e-4f)

        assertEquals(60, clip.notes[1].pitch)
        assertEquals(3.0, clip.notes[1].startBeat, 1e-6)
        assertEquals(0.125, clip.notes[1].durationBeats, 1e-6)

        assertEquals(60, clip.notes[2].pitch)
        assertEquals(3.15, clip.notes[2].startBeat, 1e-6)
        assertEquals(0.35, clip.notes[2].durationBeats, 1e-6)
    }

    @Test
    fun aapFreeWindowAllowOutsideTouchSettingRoundtripsAndDefaultsTrue() {
        val defaultSettings = DawSettingsModel()
        assertTrue(defaultSettings.aapFreeWindowAllowOutsideTouch)

        val roundtripTrue = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(defaultSettings))
        assertTrue(roundtripTrue.aapFreeWindowAllowOutsideTouch)

        val disabled = defaultSettings.copy(aapFreeWindowAllowOutsideTouch = false)
        val roundtripFalse = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(disabled))
        assertFalse(roundtripFalse.aapFreeWindowAllowOutsideTouch)

        // Omitted field in legacy settings JSON must default to true
        val legacyJson = ProjectSerializer.encodeSettings(disabled)
            .replace(Regex("\"aapFreeWindowAllowOutsideTouch\"\\s*:\\s*(true|false),?"), "")
        val decodedLegacy = ProjectSerializer.decodeSettings(legacyJson)
        assertTrue(decodedLegacy.aapFreeWindowAllowOutsideTouch)
    }

    @Test
    fun hardwareTrackLimitAdvisorAndUnlimitedSettingWork() {
        assertEquals(64, TrackLimitAdvisor.evaluate(cpuCores = 8, totalRamMb = 12_000L).recommendedMaxTracks)
        assertEquals(48, TrackLimitAdvisor.evaluate(cpuCores = 8, totalRamMb = 8_000L).recommendedMaxTracks)
        assertEquals(32, TrackLimitAdvisor.evaluate(cpuCores = 6, totalRamMb = 6_000L).recommendedMaxTracks)
        assertEquals(24, TrackLimitAdvisor.evaluate(cpuCores = 4, totalRamMb = 4_000L).recommendedMaxTracks)

        val defaultSettings = DawSettingsModel()
        assertFalse(defaultSettings.unlimitedTrackLimit)
        assertEquals(48, TrackLimitAdvisor.effectiveMaxTracks(defaultSettings, 48))

        val unlimited = defaultSettings.copy(unlimitedTrackLimit = true)
        assertEquals(null, TrackLimitAdvisor.effectiveMaxTracks(unlimited, 48))
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(unlimited))
        assertTrue(rt.unlimitedTrackLimit)
    }

    @Test
    fun heptatonicScalesMapAllSevenWhiteKeysBijectivelyInAscendingOrder() {
        val whiteOffsets = listOf(0, 2, 4, 5, 7, 9, 11)
        val heptatonicScales = ScaleType.entries.filter { it.noteCount == 7 }
        assertEquals(12, heptatonicScales.size)

        for (scale in heptatonicScales) {
            for (root in 0..11) {
                val mapped = whiteOffsets.map { off -> scale.snapToNearestInScale(60 + off, root) }
                // Strictly ascending across the 7 white keys
                for (i in 1 until mapped.size) {
                    assertTrue(
                        "Expected ascending white keys for $scale root=$root: $mapped",
                        mapped[i] > mapped[i - 1]
                    )
                }
                // Span stays within one octave (< 12 semitones from C to B)
                assertTrue(
                    "Expected compact single-octave span for $scale root=$root: $mapped",
                    mapped.last() - mapped.first() < 12
                )
                // Every mapped pitch belongs to the scale AND covers all 7 distinct scale pitch classes
                val expectedPcs = scale.orderedIntervals.map { (root + it) % 12 }.toSet()
                val actualPcs = mapped.map { ((it % 12) + 12) % 12 }.toSet()
                assertEquals("Expected all 7 degrees for $scale root=$root", expectedPcs, actualPcs)
            }
        }
        // Specific regression check: C Lydian white keys C D E F G A B -> C D E F# G A B
        assertEquals(
            listOf(60, 62, 64, 66, 67, 69, 71),
            whiteOffsets.map { ScaleType.LYDIAN.snapToNearestInScale(60 + it, 0) }
        )
        // C Minor white keys C D E F G A B -> C D Eb F G Ab Bb
        assertEquals(
            listOf(60, 62, 63, 65, 67, 68, 70),
            whiteOffsets.map { ScaleType.MINOR.snapToNearestInScale(60 + it, 0) }
        )
    }

    @Test
    fun dev5SettingsAndBlankProjectDefaultTrackTypeRoundtrip() {
        val defaults = DawSettingsModel()
        assertEquals(TrackType.MIDI, defaults.defaultBlankProjectTrackType)
        assertEquals(AppScreenOrientation.AUTO, defaults.screenOrientation)
        assertFalse(defaults.recordAudioMonitorEnabled)

        val custom = defaults.copy(
            defaultBlankProjectTrackType = TrackType.VOCAL,
            screenOrientation = AppScreenOrientation.LANDSCAPE,
            recordAudioMonitorEnabled = true
        )
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(custom))
        assertEquals(TrackType.VOCAL, decoded.defaultBlankProjectTrackType)
        assertEquals(AppScreenOrientation.LANDSCAPE, decoded.screenOrientation)
        assertTrue(decoded.recordAudioMonitorEnabled)

        val audioProj = DemoProjectFactory.createBlankProject(defaultTrackType = TrackType.AUDIO)
        assertEquals(TrackType.AUDIO, audioProj.tracks.single().trackType)
        assertTrue(audioProj.tracks.single().armed)

        val customVb = OpenUtauBuiltinVoicebanks.bundled.last()
        val vocalProj = DemoProjectFactory.createBlankProject(
            defaultTrackType = TrackType.VOCAL,
            defaultVocalVoicebank = customVb
        )
        assertEquals(TrackType.VOCAL, vocalProj.tracks.single().trackType)
        assertTrue(vocalProj.tracks.single().devices.isNotEmpty())
        assertEquals(customVb.id, vocalProj.tracks.single().devices.first().packageName)
    }

    @Test
    fun dockingWorkspaceSnapshotRoundtripsAndTreeOpsBehave() {
        val default = DockTreeOps.defaultSnapshot()
        assertEquals(
            setOf(
                DockPanelId.LIBRARY,
                DockPanelId.ARRANGEMENT,
                DockPanelId.MIXER,
                DockPanelId.DEVICE_RACK,
                DockPanelId.PIANO_ROLL,
                DockPanelId.AI_ASSISTANT
            ),
            default.allPanels
        )
        assertEquals(4, DockTreeOps.groupPaths(default.root).size)
        // Mixer shares the Arrangement tab group, immediately to its right, and Arrangement stays active.
        val arrangementGroup = DockTreeOps.groupPaths(default.root)
            .mapNotNull { DockTreeOps.groupAt(default.root, it) }
            .first { DockPanelId.ARRANGEMENT in it.tabs }
        assertEquals(listOf(DockPanelId.ARRANGEMENT, DockPanelId.MIXER), arrangementGroup.tabs)
        assertEquals(DockPanelId.ARRANGEMENT, arrangementGroup.active)

        val encoded = DockLayoutCodec.encode(default)
        val decoded = DockLayoutCodec.decode(encoded)
        assertEquals(default, decoded)
        assertNull(DockLayoutCodec.decode(""))
        assertNull(DockLayoutCodec.decode("garbage"))

        // Removing a panel prunes the tree and keeps the remaining panels
        val withoutLibrary = DockTreeOps.removePanel(default.root, DockPanelId.LIBRARY)
        assertNotNull(withoutLibrary)
        assertFalse(withoutLibrary!!.panels.contains(DockPanelId.LIBRARY))
        assertEquals(5, withoutLibrary.panels.size)

        // Centre-drop merges two panels into one tab group
        val aiGroupPath = DockTreeOps.groupPaths(default.root).last()
        val merged = DockTreeOps.movePanel(
            node = default.root,
            panel = DockPanelId.DEVICE_RACK,
            targetPath = aiGroupPath,
            zone = DockDropZone.CENTER
        )
        assertNotNull(merged)
        val aiGroup = DockTreeOps.groupAt(merged!!, aiGroupPath)
        assertNotNull(aiGroup)
        assertTrue(aiGroup!!.tabs.contains(DockPanelId.AI_ASSISTANT))
        assertTrue(aiGroup.tabs.contains(DockPanelId.DEVICE_RACK))
        assertEquals(DockPanelId.DEVICE_RACK, aiGroup.active)

        // Edge-drop creates a new split with a single-panel group
        val arrangementPath = DockTreeOps.groupPaths(default.root)
            .first { DockTreeOps.groupAt(default.root, it)?.active == DockPanelId.ARRANGEMENT }
        val split = DockTreeOps.movePanel(
            node = default.root,
            panel = DockPanelId.AI_ASSISTANT,
            targetPath = arrangementPath,
            zone = DockDropZone.LEFT
        )
        assertNotNull(split)
        val splitGroups = DockTreeOps.groupPaths(split!!).mapNotNull { DockTreeOps.groupAt(split, it) }
        val aiAfterSplit = splitGroups.firstOrNull { DockPanelId.AI_ASSISTANT in it.tabs }
        assertNotNull(aiAfterSplit)
        assertEquals(listOf(DockPanelId.AI_ASSISTANT), aiAfterSplit!!.tabs)
        assertTrue(splitGroups.any { DockPanelId.ARRANGEMENT in it.tabs })
        // Every remaining panel is still present exactly once after the structural change
        assertEquals(6, split.panels.size)

        // Detach to a floating window and dock it back
        val floating = DockTreeOps.detachToFloating(
            snapshot = default,
            panel = DockPanelId.LIBRARY,
            xDp = 120f,
            yDp = 80f,
            widthDp = 420f,
            heightDp = 320f
        )
        assertNotNull(floating)
        assertFalse(floating!!.root.panels.contains(DockPanelId.LIBRARY))
        assertEquals(1, floating.floating.size)
        val floatingEncoded = DockLayoutCodec.encode(floating)
        assertEquals(floating, DockLayoutCodec.decode(floatingEncoded))

        val redocked = DockTreeOps.dockFloatingBack(
            snapshot = floating,
            panel = DockPanelId.LIBRARY,
            targetPath = DockTreeOps.groupPaths(floating.root).first(),
            zone = DockDropZone.CENTER
        )
        assertNotNull(redocked)
        assertTrue(redocked!!.root.panels.contains(DockPanelId.LIBRARY))
        assertTrue(redocked.floating.isEmpty())

        // Floating windows remember their origin slot so "dock back" returns there instead of the top-left
        val originFloat = DockTreeOps.detachToFloating(
            snapshot = default,
            panel = DockPanelId.PIANO_ROLL,
            xDp = 40f,
            yDp = 30f,
            widthDp = 380f,
            heightDp = 260f,
            originPath = "011"
        )
        assertNotNull(originFloat)
        val originWindow = originFloat!!.floating.single()
        assertEquals("011", originWindow.originPath)
        assertEquals(originFloat, DockLayoutCodec.decode(DockLayoutCodec.encode(originFloat)))
        assertEquals("011", DockTreeOps.resolveDockBackPath(originFloat, originWindow))

        // AAP plugin GUI windows persist alongside the dock tree
        val withPlugin = default.copy(
            pluginWindows = listOf(DockPluginWindow(2, 1, 80f, 60f, 520f, 380f, 3))
        )
        val pluginDecoded = DockLayoutCodec.decode(DockLayoutCodec.encode(withPlugin))
        assertNotNull(pluginDecoded)
        assertEquals(withPlugin, pluginDecoded)
        assertEquals(3, pluginDecoded!!.pluginWindows.single().zIndex)
        assertEquals(2, pluginDecoded.pluginWindows.single().trackIndex)

        // Ratio clamping keeps splits usable
        val clamped = DockTreeOps.setRatio(default.root, "0", 0.99f)
        val splitNode = DockTreeOps.nodeAt(clamped, "0") as DockNode.Split
        assertEquals(DockTreeOps.MAX_RATIO, splitNode.ratio)

        // Re-enabling the workspace restores any missing panels
        val restored = DockTreeOps.ensurePanels(
            DockSnapshot(withoutLibrary!!),
            listOf(DockPanelId.LIBRARY)
        )
        assertTrue(restored.root.panels.contains(DockPanelId.LIBRARY))
    }

    @Test
    fun dockingWorkspaceSettingsRoundtripAndFallbackDefaults() {
        val defaults = DawSettingsModel()
        assertTrue(defaults.enableDockingWorkspace)
        assertEquals("", defaults.dockLayoutEncoded)
        assertTrue(defaults.dockPresets.isEmpty())

        val encoded = DockLayoutCodec.encode(DockTreeOps.defaultSnapshot())
        val custom = defaults.copy(
            enableDockingWorkspace = false,
            dockLayoutEncoded = encoded,
            dockPresets = listOf(DockLayoutPreset("Wide", encoded))
        )
        val decoded = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(custom))
        assertFalse(decoded.enableDockingWorkspace)
        assertEquals(encoded, decoded.dockLayoutEncoded)
        assertEquals(1, decoded.dockPresets.size)
        assertEquals("Wide", decoded.dockPresets.first().name)
        assertEquals(DockTreeOps.defaultSnapshot(), DockLayoutCodec.decode(decoded.dockLayoutEncoded))

        // Legacy settings JSON without the new keys must default to "docking enabled"
        val legacy = ProjectSerializer.encodeSettings(custom)
            .replace(Regex("\"enableDockingWorkspace\"\\s*:\\s*(true|false),?"), "")
        assertTrue(ProjectSerializer.decodeSettings(legacy).enableDockingWorkspace)
    }

    @Test
    fun browserStyleDockReorderGutterSplitMultiTabFloatAndRackOrientationWork() {
        val default = DockTreeOps.defaultSnapshot()
        val bottomGroupPath = DockTreeOps.groupPaths(default.root)
            .first { DockTreeOps.groupAt(default.root, it)?.tabs?.contains(DockPanelId.DEVICE_RACK) == true }

        // 1. Same-group tab reorder: move DEVICE_RACK after PIANO_ROLL
        val reordered = DockTreeOps.reorderTabInGroup(default.root, bottomGroupPath, DockPanelId.DEVICE_RACK, 2)
        val groupAfterReorder = DockTreeOps.groupAt(reordered, bottomGroupPath)!!
        assertEquals(listOf(DockPanelId.PIANO_ROLL, DockPanelId.DEVICE_RACK), groupAfterReorder.tabs)
        assertEquals(DockPanelId.DEVICE_RACK, groupAfterReorder.active)

        // 2. Cross-group tab insert at index 0
        val inserted = DockTreeOps.moveAnyPanelToDock(
            snapshot = default,
            panel = DockPanelId.LIBRARY,
            targetPath = bottomGroupPath,
            zone = DockDropZone.CENTER,
            insertIndex = 0
        )!!
        val targetGroup = inserted.root.let { r ->
            DockTreeOps.groupPaths(r).mapNotNull { DockTreeOps.groupAt(r, it) }
                .first { DockPanelId.DEVICE_RACK in it.tabs }
        }
        assertEquals(listOf(DockPanelId.LIBRARY, DockPanelId.DEVICE_RACK, DockPanelId.PIANO_ROLL), targetGroup.tabs)
        assertEquals(DockPanelId.LIBRARY, targetGroup.active)

        // 3. Gutter split at root split path creates a new independent pane
        val gutterSplit = DockTreeOps.moveAnyPanelToGutter(default, DockPanelId.AI_ASSISTANT, "")
        assertNotNull(gutterSplit)
        assertEquals(6, gutterSplit!!.allPanels.size)
        assertTrue(DockTreeOps.groupPaths(gutterSplit.root).size >= 4)

        // 4. Multi-tab floating window: detach LIBRARY, then merge PIANO_ROLL into that floating window
        val detached = DockTreeOps.detachToFloating(
            snapshot = default,
            panel = DockPanelId.LIBRARY,
            xDp = 40f,
            yDp = 50f,
            widthDp = 420f,
            heightDp = 320f,
            originPath = "00"
        )!!
        val multiFloat = DockTreeOps.moveAnyPanelToFloatingWindow(
            snapshot = detached,
            panel = DockPanelId.PIANO_ROLL,
            targetWindowIndex = 0,
            insertIndex = 1
        )!!
        assertEquals(1, multiFloat.floating.size)
        assertEquals(listOf(DockPanelId.LIBRARY, DockPanelId.PIANO_ROLL), multiFloat.floating.single().tabs)
        assertEquals(DockPanelId.PIANO_ROLL, multiFloat.floating.single().active)

        // Encode/decode preserves multi-tab floating windows cleanly
        val rt = DockLayoutCodec.decode(DockLayoutCodec.encode(multiFloat))
        assertEquals(multiFloat, rt)

        // 5. RackLayoutOrientation roundtrip
        val settings = DawSettingsModel(rackLayoutOrientation = RackLayoutOrientation.VERTICAL)
        val decodedSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(settings))
        assertEquals(RackLayoutOrientation.VERTICAL, decodedSettings.rackLayoutOrientation)

        // 6. Toggling Library & AI Assistant off and back on restores them at their natural outer
        //    edges with default proportions (~0.22 left / ~0.76 split so right is ~0.24), not 50/50!
        val noLib = DockTreeOps.togglePanel(default, DockPanelId.LIBRARY)!!
        val libRestored = DockTreeOps.togglePanel(noLib, DockPanelId.LIBRARY)!!
        assertTrue(libRestored.root.panels.contains(DockPanelId.LIBRARY))
        val noAi = DockTreeOps.togglePanel(libRestored, DockPanelId.AI_ASSISTANT)!!
        val aiRestored = DockTreeOps.togglePanel(noAi, DockPanelId.AI_ASSISTANT)!!
        val outerSplit = aiRestored.root as DockNode.Split
        assertEquals(DockSplitAxis.HORIZONTAL, outerSplit.axis)
        assertTrue("AI assistant right split should reserve ~24% width, got ${1f - outerSplit.ratio}", outerSplit.ratio >= 0.70f)
        assertEquals(setOf(DockPanelId.AI_ASSISTANT), outerSplit.second.panels)
        val leftInner = outerSplit.first as DockNode.Split
        assertEquals(DockSplitAxis.HORIZONTAL, leftInner.axis)
        assertEquals(setOf(DockPanelId.LIBRARY), leftInner.first.panels)
        assertTrue("Library left split should reserve ~22-30% width, got ${leftInner.ratio}", leftInner.ratio <= 0.35f)
    }

    @Test
    fun dev57ToneSettingsAndSynthV2AndNewFxRoundtrip() {
        val toneSettings = DawSettingsModel(
            surfaceTintHue = 215.5f,
            surfaceTintStrength = 0.42f,
            surfaceWarmth = -0.35f,
            surfaceBrightness = 0.12f,
            accentSaturation = 1.25f,
            customSecondaryAccentHex = 0xFFE582B5L
        )
        val rtSettings = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(toneSettings))
        assertEquals(215.5f, rtSettings.surfaceTintHue, 0.01f)
        assertEquals(0.42f, rtSettings.surfaceTintStrength, 0.01f)
        assertEquals(-0.35f, rtSettings.surfaceWarmth, 0.01f)
        assertEquals(0.12f, rtSettings.surfaceBrightness, 0.01f)
        assertEquals(1.25f, rtSettings.accentSaturation, 0.01f)
        assertEquals(0xFFE582B5L, rtSettings.customSecondaryAccentHex)

        val wtParams = DemoProjectFactory.defaultWavetableParams(0)
        assertEquals(36, wtParams.size)
        assertEquals((0..35).toList(), wtParams.map { it.id }.sorted())
        assertEquals(9f, wtParams.first { it.id == 0 }.maxValue, 0.001f)
        assertEquals(9f, wtParams.first { it.id == 5 }.maxValue, 0.001f)
        assertEquals(9f, wtParams.first { it.id == 27 }.maxValue, 0.001f)

        val newFx = listOf(
            DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID to 4
        )
        for ((idx, pair) in newFx.withIndex()) {
            val dev = DemoProjectFactory.createBuiltinFxDevice(idx + 1, pair.first)
            assertEquals(pair.first, dev.pluginId)
            assertEquals(DeviceBackend.BUILTIN_FX, dev.backend)
            assertEquals(pair.second, dev.parameters.size)
        }
    }

    @Test
    fun dev58ProFxAndPresetsAndWidenedContrastRoundtrip() {
        val sLow = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(surfaceContrast = 0.62f)))
        val sHigh = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(surfaceContrast = 1.45f)))
        assertEquals(0.62f, sLow.surfaceContrast, 0.005f)
        assertEquals(1.45f, sHigh.surfaceContrast, 0.005f)

        assertTrue("Expected at least 79 built-in presets, got ${SynthPresetCatalog.allPresets.size}", SynthPresetCatalog.allPresets.size >= 79)
        assertEquals(SynthPresetCatalog.allPresets.size, SynthPresetCatalog.allPresets.map { it.id }.toSet().size)

        val proFx = listOf(
            DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID to 12,
            DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID to 7,
            DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID to 4,
            DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID to 6
        )
        for ((idx, pair) in proFx.withIndex()) {
            val dev = DemoProjectFactory.createBuiltinFxDevice(idx + 1, pair.first)
            assertEquals(pair.first, dev.pluginId)
            assertEquals(DeviceBackend.BUILTIN_FX, dev.backend)
            assertEquals(pair.second, dev.parameters.size)
        }
    }

    @Test
    fun dev59ReverbSuiteAndPresetsAndNarrowDockRatio() {
        assertEquals(0.06f, DockTreeOps.MIN_RATIO, 0.0001f)
        assertEquals(0.94f, DockTreeOps.MAX_RATIO, 0.0001f)
        assertEquals(0.06f, DockTreeOps.clampRatio(0.02f), 0.0001f)
        assertEquals(0.94f, DockTreeOps.clampRatio(0.99f), 0.0001f)

        val newReverbs = listOf(
            DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID to 6,
            DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID to 5,
            DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID to 7
        )
        for ((idx, pair) in newReverbs.withIndex()) {
            val dev = DemoProjectFactory.createBuiltinFxDevice(idx + 1, pair.first)
            assertEquals(pair.first, dev.pluginId)
            assertEquals(DeviceBackend.BUILTIN_FX, dev.backend)
            assertEquals(pair.second, dev.parameters.size)
        }

        assertTrue("Expected at least 21 reverb presets, got ${ReverbPresetCatalog.allPresets.size}", ReverbPresetCatalog.allPresets.size >= 21)
        assertEquals(ReverbPresetCatalog.allPresets.size, ReverbPresetCatalog.allPresets.map { it.id }.toSet().size)
        for (preset in ReverbPresetCatalog.allPresets) {
            val dev = DemoProjectFactory.createBuiltinFxDevice(1, preset.pluginId)
            val byId = dev.parameters.associateBy { it.id }
            for ((pid, value) in preset.paramValues) {
                val pm = byId[pid]
                assertNotNull("Preset ${preset.id} references unknown param $pid for ${preset.pluginId}", pm)
                assertTrue("Preset ${preset.id} param $pid=$value out of [${pm!!.minValue}, ${pm.maxValue}]", value in pm.minValue..pm.maxValue)
            }
        }
    }

    @Test
    fun dev60WorkspaceBackdropSettingsRoundtrip() {
        val sGrad = DawSettingsModel(
            backdropPreset = WorkspaceBackdropPreset.CUSTOM_GRADIENT,
            customBackdropColor1Hex = 0xFF283A5EL,
            customBackdropColor2Hex = 0xFF0E1420L,
            customBackdropImagePath = "/data/user/0/com.irideswave.daw/files/custom_backdrop.jpg",
            backdropDimOpacity = 0.62f
        )
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(sGrad))
        assertEquals(WorkspaceBackdropPreset.CUSTOM_GRADIENT, rt.backdropPreset)
        assertEquals(0xFF283A5EL, rt.customBackdropColor1Hex)
        assertEquals(0xFF0E1420L, rt.customBackdropColor2Hex)
        assertEquals("/data/user/0/com.irideswave.daw/files/custom_backdrop.jpg", rt.customBackdropImagePath)
        assertEquals(0.62f, rt.backdropDimOpacity, 0.005f)

        val sClamped = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(backdropDimOpacity = 2.0f)))
        assertEquals(0.85f, sClamped.backdropDimOpacity, 0.005f)
    }

    @Test
    fun dev61BackdropBlurPaneGlassAndSharpCornersRoundtrip() {
        val custom = DawSettingsModel(
            cornerRadiusScale = 0.0f,
            backdropBlurDp = 18f,
            backdropSaturation = 1.35f,
            backdropScale = 1.22f,
            paneGlassOpacity = 0.52f,
            paneGlassBlurDp = 24f
        )
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(custom))
        assertEquals(0.0f, rt.cornerRadiusScale, 0.001f)
        assertEquals(18f, rt.backdropBlurDp, 0.01f)
        assertEquals(1.35f, rt.backdropSaturation, 0.01f)
        assertEquals(1.22f, rt.backdropScale, 0.01f)
        assertEquals(0.52f, rt.paneGlassOpacity, 0.01f)
        assertEquals(24f, rt.paneGlassBlurDp, 0.01f)

        val sharpMax = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(cornerRadiusScale = 1.50f)))
        assertEquals(1.50f, sharpMax.cornerRadiusScale, 0.001f)
    }

    @Test
    fun dev62GlassGlowSettingRoundtrip() {
        val s = DawSettingsModel(glassGlowIntensity = 0.72f)
        val rt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(s))
        assertEquals(0.72f, rt.glassGlowIntensity, 0.005f)

        val clampedHi = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(glassGlowIntensity = 2.5f)))
        val clampedLo = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(DawSettingsModel(glassGlowIntensity = -0.5f)))
        assertEquals(1.0f, clampedHi.glassGlowIntensity, 0.001f)
        assertEquals(0.0f, clampedLo.glassGlowIntensity, 0.001f)
    }

    @Test
    fun dev64UnifiedGroupBusDockCollapseAndClipLoopResize() {
        // 1. MixBus colorHex & collapsed roundtrip
        val bus = MixBus(
            id = "grp_drums",
            name = "Drums Bus",
            kind = MixBusKind.GROUP,
            colorHex = 0xFFE58A6BL,
            collapsed = true
        )
        val proj = DemoProjectFactory.createBlankProject("GroupSync").copy(mixBuses = listOf(bus))
        val decodedProj = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(proj))
        assertEquals(1, decodedProj.mixBuses.size)
        assertEquals(0xFFE58A6BL, decodedProj.mixBuses[0].colorHex)
        assertTrue(decodedProj.mixBuses[0].collapsed)

        // 2. GestureAction.TOGGLE_AI_ASSISTANT settings roundtrip
        val s = DawSettingsModel(fourFingerSwipeAction = GestureAction.TOGGLE_AI_ASSISTANT)
        val sRt = ProjectSerializer.decodeSettings(ProjectSerializer.encodeSettings(s))
        assertEquals(GestureAction.TOGGLE_AI_ASSISTANT, sRt.fourFingerSwipeAction)

        // 3. Looping MIDI clip right-edge shorten then lengthen preserves loopLengthBeats
        val loopClip = MidiClipModel(
            id = "c1", name = "Loop", colorHex = 0xFF6BA8E5L, startBeat = 0.0, lengthBeats = 8.0, loopLengthBeats = 4.0, looping = true,
            notes = listOf(MidiNoteModel(pitch = 60, startBeat = 1.0, durationBeats = 1.0))
        )
        val shortened = ClipArrangementOps.resizeClipBounds(loopClip, 0.0, 2.0, 120.0)
        assertEquals(4.0, shortened.loopLengthBeats, 1e-6)
        val relengthened = ClipArrangementOps.resizeClipBounds(shortened, 0.0, 8.0, 120.0)
        assertEquals(4.0, relengthened.loopLengthBeats, 1e-6)

        // 4. DockTreeOps findDockedGroupPath & setGroupCollapsed + codec roundtrip
        val snap = DockTreeOps.defaultSnapshot()
        val found = DockTreeOps.findDockedGroupPath(snap.root, setOf(DockPanelId.LIBRARY))
        assertNotNull(found)
        val collapsedSnap = DockTreeOps.setGroupCollapsed(snap, found!!.first, collapsed = true)
        val foundAfter = DockTreeOps.findDockedGroupPath(collapsedSnap.root, setOf(DockPanelId.LIBRARY))
        assertTrue(foundAfter!!.second.collapsed)
        val encoded = DockLayoutCodec.encode(collapsedSnap)
        val decodedSnap = DockLayoutCodec.decode(encoded)
        assertTrue(DockTreeOps.findDockedGroupPath(decodedSnap!!.root, setOf(DockPanelId.LIBRARY))!!.second.collapsed)
    }
}
