package com.irideswave.model

import org.junit.Assert.*
import org.junit.Test

class MixerRoutingTest {
    private val kit = MixBus("kit", "鼓组", MixBusKind.GROUP)

    @Test fun groupTracksBecomeGroupBuses() {
        val comp = DemoProjectFactory.createBuiltinFxDevice(0, DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID)
        val project = DawProjectModel(
            name = "legacy",
            tracks = listOf(
                TrackModel(0, "Bass", 0xFF112233, trackUid = "trk_bass", groupId = "grp_drums"),
                TrackModel(1, "Drums", 0xFF445566, trackUid = "grp_drums", trackType = TrackType.GROUP,
                    volume = 0.5f, pan = 0.25f, muted = true, solo = true, devices = listOf(comp)),
                TrackModel(2, "Pad", 0xFF778899, trackUid = "trk_pad", mixRoute = MixRoute(output = null))
            )
        )
        val migrated = MixerRouting.migrateGroupTracks(project)
        assertEquals(2, migrated.tracks.size)
        assertEquals(listOf(0, 1), migrated.tracks.map { it.index })
        assertEquals(listOf("trk_bass", "trk_pad"), migrated.tracks.map { it.trackUid })
        assertNull(migrated.tracks[0].groupId)
        val bus = migrated.mixBuses.single()
        assertEquals("grp_drums", bus.id)
        assertEquals(MixBusKind.GROUP, bus.kind)
        assertEquals("Drums", bus.name)
        assertEquals(0.5f, bus.volume, 0f)
        assertEquals(0.25f, bus.pan, 0f)
        assertTrue(bus.muted && bus.solo)
        assertEquals(listOf(comp.pluginId), bus.devices.map { it.pluginId })
        assertEquals("grp_drums", migrated.tracks[0].mixRoute.output)
        assertNull(migrated.tracks[1].mixRoute.output)
        assertEquals(migrated, MixerRouting.migrateGroupTracks(migrated))
    }

    @Test fun explicitOutputSurvivesGroupMigration() {
        val project = DawProjectModel(
            name = "legacy",
            mixBuses = listOf(MixBus("fx", "FX", MixBusKind.RETURN)),
            tracks = listOf(
                TrackModel(0, "Drums", 0xFF0000, trackUid = "grp_x", trackType = TrackType.GROUP),
                TrackModel(1, "Snare", 0xFF0000, trackUid = "trk_snare", groupId = "grp_x", mixRoute = MixRoute(output = "fx"))
            )
        )
        val migrated = MixerRouting.migrateGroupTracks(project)
        assertEquals("fx", migrated.tracks.single { it.trackUid == "trk_snare" }.mixRoute.output)
        assertEquals(2, migrated.mixBuses.size)
    }
    private val hall = MixBus("hall", "Room", MixBusKind.RETURN)

    @Test fun nestedRoutesAndInsertsSurviveReopen() {
        val base = DemoProjectFactory.createStarterSession()
        val fx = listOf(DemoProjectFactory.createBuiltinFxDevice(0, DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID))
        val bus = kit.copy(route = MixRoute(sends = listOf(MixSend("hall", .5f))), devices = fx)
        val p = base.copy(mixBuses = listOf(hall, bus), masterInserts = fx, tracks = base.tracks.map {
            it.copy(mixRoute = MixRoute("kit", listOf(MixSend("hall", .25f, true)), .75f, listOf(DetectorSend("kit",0,.8f,false))))
        })
        val reopened = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(p))
        assertEquals(p.tracks.map { it.mixRoute }, reopened.tracks.map { it.mixRoute })
        assertEquals(listOf("kit", "hall"), MixerRouting.orderedBuses(reopened.mixBuses, reopened.tracks.map { it.mixRoute })!!.map { it.id })
        assertEquals(bus.devices.map { it.pluginId }, reopened.mixBuses.last().devices.map { it.pluginId })
        assertEquals(fx.map { it.pluginId }, reopened.masterInserts.map { it.pluginId })
        assertEquals(8, reopened.minReaderVersion)
    }

    @Test fun mixerFaderOneUndoAndRedoSurvivesSave() {
        val base = DemoProjectFactory.createStarterSession().copy(mixBuses=listOf(kit))
        val history=ProjectHistory(base)
        history.commit(base.copy(mixBuses=listOf(kit.copy(volume=.375f))), "Mix: 鼓组")
        assertEquals(1,history.undoCount)
        assertEquals(1f,history.undo()!!.mixBuses.single().volume,0f)
        val reopened=ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(history.redo()!!))
        assertEquals(.375f,reopened.mixBuses.single().volume,0f)
    }

    @Test fun mixerDockLayoutSurvivesReopenAndCanBeHidden() {
        // Mixer ships visible as the Arrangement group's right-hand tab.
        val default = DockTreeOps.defaultSnapshot()
        assertTrue(default.isVisible(DockPanelId.MIXER))
        val hidden = DockTreeOps.togglePanel(default, DockPanelId.MIXER)!!
        assertFalse(hidden.isVisible(DockPanelId.MIXER))
        val reopened = DockLayoutCodec.decode(DockLayoutCodec.encode(default))!!
        assertTrue(reopened.isVisible(DockPanelId.MIXER))
        assertFalse(DockLayoutCodec.decode(DockLayoutCodec.encode(hidden))!!.isVisible(DockPanelId.MIXER))
        // Re-showing puts it back beside Arrangement, not into a 50/50 split.
        val restored = DockTreeOps.togglePanel(hidden, DockPanelId.MIXER)!!
        val group = DockTreeOps.groupPaths(restored.root)
            .mapNotNull { DockTreeOps.groupAt(restored.root, it) }
            .first { DockPanelId.ARRANGEMENT in it.tabs }
        assertEquals(listOf(DockPanelId.ARRANGEMENT, DockPanelId.MIXER), group.tabs)
    }

    @Test fun sendBalanceSurvivesReopenAndIsValidated() {
        val p = DemoProjectFactory.createStarterSession().copy(
            mixBuses = listOf(hall),
            tracks = DemoProjectFactory.createStarterSession().tracks.map {
                it.copy(mixRoute = MixRoute(sends = listOf(MixSend("hall", .5f, false, -.25f))))
            }
        )
        val reopened = ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(p))
        assertEquals(-.25f, reopened.tracks.first().mixRoute.sends.single().pan, 0f)
        assertEquals(8, reopened.minReaderVersion)
        val outOfRange = p.copy(tracks = p.tracks.map { t ->
            t.copy(mixRoute = t.mixRoute.copy(sends = listOf(MixSend("hall", .5f, false, 1.5f))))
        })
        assertNull(MixerRouting.orderedBuses(outOfRange.mixBuses, outOfRange.tracks.map { it.mixRoute }))
        // An older file without send pan keeps 0 and stays readable by a schema-6 reader.
        val legacy = ProjectSerializer.decodeProject(
            """{"version":8,"tracks":[{"trackType":"AUDIO","trackUid":"snare","mixRoute":{"output":null,"sends":[{"busId":"hall","level":0.5,"preFader":false}]}}],"mixBuses":[{"id":"hall","name":"Room","kind":"RETURN","route":{"output":null,"sends":[],"trim":1.0}}]}"""
        )
        assertEquals(0f, legacy.tracks.single().mixRoute.sends.single().pan, 0f)
    }

    @Test fun invalidRoutesCannotBeActivated() {
        assertNull(MixerRouting.orderedBuses(listOf(kit, kit), emptyList()))
        assertNull(MixerRouting.orderedBuses(listOf(kit), listOf(MixRoute("absent"))))
        assertNull(MixerRouting.orderedBuses(listOf(kit.copy(route = MixRoute("hall")), hall.copy(route = MixRoute(sends = listOf(MixSend("kit", 0f))))), emptyList()))
        assertEquals(MixRoute(), MixerRouting.withoutTarget(MixRoute("kit", listOf(MixSend("kit"))), "kit"))
    }

    @Test fun mixerTouchReturnsToOriginalEnvelopeAfterReopen() {
        val lane=MixLane(MixParameter.FADER,points=listOf(MixPoint(2.0,.5f),MixPoint(6.0,1.5f)))
        val touched=lane.touch(listOf(MixPoint(3.0,.25f),MixPoint(4.0,.4f)),4.5,1f)
        val p=DemoProjectFactory.createStarterSession().copy(mixBuses=listOf(kit.copy(route=MixRoute(lanes=listOf(touched)))))
        val saved=ProjectSerializer.decodeProject(ProjectSerializer.encodeProject(p)).mixBuses.single().route.lanes.single()
        for(beat in listOf(0.0,2.5,4.5,5.0,9.0))assertEquals(lane.read(beat,1f),saved.read(beat,1f),1e-6f)
        assertEquals(.25f,saved.read(3.0,1f),0f);assertEquals(.4f,saved.read(4.0,1f),0f)
    }

    @Test fun schemaFiveGroupsRemainOrganizational() {
        val p = ProjectSerializer.decodeProject("""{"version":5,"tracks":[{"trackType":"AUDIO","trackUid":"snare","groupId":"old-group","sendDelay":0.25,"sendReverb":0.4}]}""")
        assertEquals("old-group", p.tracks.single().groupId)
        assertEquals(.25f, p.tracks.single().sendDelay, 0f)
        assertEquals(.4f, p.tracks.single().sendReverb, 0f)
        assertEquals(MixRoute(), p.tracks.single().mixRoute)
        assertTrue(p.mixBuses.isEmpty())
    }
}
