package com.irideswave.model

import org.junit.Assert.*
import org.junit.Test

class DawAiMixerProtocolTest {
    private fun plan(json: String): DawAiPlan? = DawAiProtocol.parsePlanFromLlmText(json)

    @Test fun createBusAndRouteTrack() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"mix","explanation":"x","actions":[
            {"type":"create_bus","kind":"group","name":"Drums"},
            {"type":"create_bus","kind":"return","name":"Reverb"},
            {"type":"set_track_route","trackIndex":0,"output":"Drums","trim":1.5,"sendBus":"Reverb","sendLevel":0.4,"sendPan":-0.5,"sendPreFader":true}
        ]}""")
        assertNotNull(p)
        val res = DawAiCommandExecutor.applyPlan(starter, p!!, DawSettingsModel(), 0, null)
        val buses = res.updatedProject.mixBuses
        assertEquals(2, buses.size)
        assertEquals("Drums", buses[0].name)
        assertEquals(MixBusKind.GROUP, buses[0].kind)
        assertEquals("Reverb", buses[1].name)
        assertEquals(MixBusKind.RETURN, buses[1].kind)
        val route = res.updatedProject.tracks[0].mixRoute
        assertEquals(buses[0].id, route.output)
        assertEquals(1.5f, route.trim, 0f)
        val send = route.sends.single()
        assertEquals(buses[1].id, send.busId)
        assertEquals(0.4f, send.level, 1e-3f)
        assertEquals(-0.5f, send.pan, 1e-3f)
        assertTrue(send.preFader)
        // Mixer edits ride the light sync path (syncMixGraph decides control-only vs rebuild).
        assertFalse(res.requiresFullReload)
    }

    @Test fun cycleIsRejected() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"c","explanation":"x","actions":[
            {"type":"create_bus","name":"A"},
            {"type":"update_bus","bus":"A","output":"A"}
        ]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        assertEquals(1, res.updatedProject.mixBuses.size)
        assertNull(res.updatedProject.mixBuses[0].route.output)
        assertTrue(res.appliedDescriptions.any { it.contains("cycle") })
    }

    @Test fun sidechainAndBusFx() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"s","explanation":"x","actions":[
            {"type":"create_bus","name":"Drums"},
            {"type":"add_bus_fx","bus":"Drums","fx":"comp","params":[{"name":"Ratio","value":6}]},
            {"type":"set_sidechain","bus":"Drums","slot":0,"sourceTrack":1,"gain":1.5,"preFader":false}
        ]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        val bus = res.updatedProject.mixBuses.single()
        assertEquals(1, bus.devices.size)
        assertEquals(DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID, bus.devices[0].pluginId)
        val det = res.updatedProject.tracks[1].mixRoute.detectors.single()
        assertEquals(bus.id, det.busId)
        assertEquals(0, det.slot)
        assertEquals(1.5f, det.gain, 1e-3f)
        assertFalse(det.preFader)
    }

    @Test fun soundFontSelectionKeepsImportedPath() {
        val starter = DemoProjectFactory.createStarterSession()
        val bank = AiSoundFontBank("MyBank", "/tmp/MyBank.sf2", listOf(SoundFontPresetInfo("Grand", 0, 0)))
        val p = plan("""{"summary":"sf","explanation":"x","actions":[{"type":"set_soundfont","trackIndex":0,"font":"MyBank","bank":0,"program":0}]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null, importedSoundFonts = listOf(bank))
        val dev = res.updatedProject.tracks[0].devices.first { it.isInstrument }
        assertEquals("/tmp/MyBank.sf2", dev.sourcePath)
        assertEquals("MyBank · Grand", dev.displayName)
        val p2 = plan("""{"summary":"sf","explanation":"x","actions":[{"type":"set_soundfont","trackIndex":0,"font":"builtin","bank":0,"program":33}]}""")!!
        val res2 = DawAiCommandExecutor.applyPlan(starter, p2, DawSettingsModel(), 0, null)
        assertEquals("", res2.updatedProject.tracks[0].devices.first { it.isInstrument }.sourcePath)
    }

    @Test fun createTrackKindsAndMixContext() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"t","explanation":"x","actions":[
            {"type":"create_track","trackType":"audio","name":"Audio 1"},
            {"type":"create_track","trackType":"vocal","name":"Vox"},
            {"type":"create_track","trackType":"midi","name":"Keys","instrument":"real-piano"}
        ]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        val added = res.updatedProject.tracks.takeLast(3)
        assertEquals(TrackType.AUDIO, added[0].trackType)
        assertEquals(TrackType.VOCAL, added[1].trackType)
        assertEquals(TrackType.MIDI, added[2].trackType)
        assertTrue(added[2].devices.any { it.isInstrument })

        val proj = starter.copy(mixBuses = listOf(MixBus("b1", "Drums", MixBusKind.GROUP)))
        val ctx = DawAiContextBuilder.buildPromptContext(
            proj, 0, null, 0.0,
            importedSoundFonts = listOf(AiSoundFontBank("MyBank", "/x.sf2", listOf(SoundFontPresetInfo("Grand", 0, 0))))
        )
        assertTrue(ctx.contains("MIX:"))
        assertTrue(ctx.contains("bus#b1 Drums"))
        assertTrue(ctx.contains("SF2_IMPORT:"))
        assertTrue(ctx.contains("font \"MyBank\""))
        assertTrue(ctx.contains("trim="))
        assertTrue(ctx.contains("out=master"))
    }

    @Test fun parserRejectsUnknownAndMissingBus() {
        val unknown = DawAiProtocol.parsePlanFromLlmText("""{"summary":"x","explanation":"y","actions":[{"type":"no_such_action"}]}""")
        assertTrue(unknown == null || unknown.actions.isEmpty())
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"x","explanation":"y","actions":[{"type":"update_bus","bus":"Missing","volume":0.5}]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        assertEquals(starter.mixBuses, res.updatedProject.mixBuses)
    }

    @Test fun mixAutomationSetAndClear() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"a","explanation":"x","actions":[
            {"type":"create_bus","name":"Drums"},
            {"type":"set_mix_automation","bus":"Drums","parameter":"fader","points":[[0,0.5],[8,1.0]]},
            {"type":"set_mix_automation","trackIndex":0,"parameter":"pan","points":[[0,-0.5],[16,0.5]]}
        ]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        val busLane = res.updatedProject.mixBuses.single().route.lanes.single()
        assertEquals(MixParameter.FADER, busLane.parameter)
        assertEquals(2, busLane.points.size)
        assertEquals(0.5f, busLane.points[0].value, 1e-3f)
        val trackLane = res.updatedProject.tracks[0].mixRoute.lanes.single()
        assertEquals(MixParameter.PAN, trackLane.parameter)
        assertEquals(-0.5f, trackLane.points[0].value, 1e-3f)

        val ctx = DawAiContextBuilder.buildPromptContext(res.updatedProject, 0, null, 0.0)
        assertTrue(ctx.contains("auto=[FADER:2]"))
        assertTrue(ctx.contains("auto=[PAN:2]"))

        val p2 = plan("""{"summary":"a","explanation":"x","actions":[{"type":"clear_mix_automation","trackIndex":0,"parameter":"pan"}]}""")!!
        val res2 = DawAiCommandExecutor.applyPlan(res.updatedProject, p2, DawSettingsModel(), 0, null)
        assertTrue(res2.updatedProject.tracks[0].mixRoute.lanes.isEmpty())
        assertTrue(res2.updatedProject.mixBuses.single().route.lanes.isNotEmpty())
    }

    @Test fun mixAutomationRejectsInvalidPoints() {
        val starter = DemoProjectFactory.createStarterSession()
        val p = plan("""{"summary":"a","explanation":"x","actions":[{"type":"set_mix_automation","trackIndex":0,"parameter":"fader","points":[[0,2.5]]}]}""")!!
        val res = DawAiCommandExecutor.applyPlan(starter, p, DawSettingsModel(), 0, null)
        assertTrue(res.updatedProject.tracks[0].mixRoute.lanes.isEmpty())
        assertTrue(res.appliedDescriptions.any { it.contains("invalid points") })
    }
}
