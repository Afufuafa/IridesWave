package com.irideswave.app.ui.i18n

import androidx.compose.runtime.compositionLocalOf
import com.irideswave.model.AccentPreset
import com.irideswave.model.AnimationSpeed
import com.irideswave.model.AppLanguage
import com.irideswave.model.AppScreenOrientation
import com.irideswave.model.AudioInputChannelMode
import com.irideswave.model.ClipDoubleTapAction
import com.irideswave.model.ClipNotePreviewColorMode
import com.irideswave.model.CountInSoundType
import com.irideswave.model.DockPanelId
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.FlexSyncMode
import com.irideswave.model.GestureAction
import com.irideswave.model.PianoAftertouchXTarget
import com.irideswave.model.PianoAftertouchYTarget
import com.irideswave.model.PianoSustainMode
import com.irideswave.model.PlayheadFollowMode
import com.irideswave.model.RackLayoutOrientation
import com.irideswave.model.ResourceCategory
import com.irideswave.model.ScaleType
import com.irideswave.model.SurfaceSkin
import com.irideswave.model.TrackColorMode
import com.irideswave.model.TrackColorPalette
import com.irideswave.model.TrackHeightMode
import com.irideswave.model.TrackType
import com.irideswave.model.WaveformDetail
import com.irideswave.model.WaveformStyle
import com.irideswave.model.WorkspaceBackdropPreset

interface AppStrings {
    val appName: String
    // Home & Folders & Multi-select
    val homeMyProjects: String
    val homeAllProjects: String
    val homeNewFolder: String
    val homeFolderNameHint: String
    val homeSelect: String
    val homeDone: String
    val homeSelectAll: String
    val homeMoveToFolder: String
    val homeMoveOutFolder: String
    val homeDragOutToRemove: String
    val homeFolderEmpty: String
    val homeFolderCount: (Int) -> String
    val homeQuickStart: String
    val homeSearchHint: String
    val homeNewBlank: String
    val homeTemplateDemo: String
    val homeTemplateAmbient: String
    val homeTracksClips: (Int, Int) -> String
    val homeOpen: String
    val homeEmptySearch: String
    val homeRenameProject: String
    val backToHome: String
    // Transport & Browser
    val resourceBrowser: String
    val browserSearchHint: String
    val browserCategoryName: (ResourceCategory) -> String
    val browserEmptyCategory: String
    val fileMenu: String
    val historyTitle: String
    val settingsMaxUndoSteps: String
    val settingsAutoSave: String
    val settingsAutoSaveEnable: String
    val settingsAutoSaveInterval: String
    val autoSavedHint: (String) -> String
    val newMidiTrack: String
    val newAudioTrack: String
    val newGroupTrack: String
    val menuAssignGroup: String
    val menuRemoveFromGroup: String
    val browserGroupAll: String
    val browserNewGroup: String
    val browserApplyToTrack: String
    val browserCreateTrackWith: String
    val browserAssignGroup: String
    val fxFilterTitle: String
    val fxReverbTitle: String
    val fxDelayTitle: String
    val groupBusBadge: String
    val undo: String
    val redo: String
    val metronome: String
    val loop: String
    val record: String
    val recordingLiveTag: String
    val midiInputReady: (Int) -> String
    val midiNoDevices: String
    val midiSectionTitle: String
    val midiRescan: String
    val aapPlugins: String
    val keyboard: String
    val settings: String
    val play: String
    val stop: String
    val returnToStart: String
    val toggleBottomDock: String
    // Top-Right Export / Share / Creative Log Popover
    val exportTitle: String
    val exportFormatProject: String
    val exportFormatAudio: String
    val exportFormatMidi: String
    val exportSaveAction: String
    val menuSplitClipAtPlayhead: String
    val splitClipOutsideHint: String
    val exportRangeFull: String
    val exportRangeSelection: String
    val exportStartBar: String
    val exportEndBar: String
    val exportSyncFromTimeline: String
    val exportApplyToTimeline: String
    val rulerSetRangeStart: (Int) -> String
    val rulerSetRangeEnd: (Int) -> String
    val rulerSelect4Bars: (Int, Int) -> String
    val rulerSelectFullSong: String
    val exportShareAction: String
    val creativeLogTitle: String
    val logWorkTime: String
    val logEdits: String
    val fileNewProject: String
    val fileSave: String
    val fileLoadDemo: String
    val fileImportAudio: String
    val fileImportProject: String
    val fileSavedList: String
    val fileNoSavedProjects: String
    val fileSavedToast: (String) -> String
    val exportDoneToast: (String) -> String
    val importDoneToast: (String) -> String
    val recordSavedToast: (Int) -> String
    val resourceAppliedToast: (String, String) -> String
    val renderingBusy: String
    val fileProjectNameHint: String
    val unsavedTitle: String
    val unsavedSaveExit: String
    val unsavedDiscardExit: String
    val confirm: String
    val cancel: String
    val close: String
    // Numeric Keypad Dialog
    val numericBpmTitle: String
    val numericLevelTitle: String
    val numericPanTitle: String
    val numericMasterTitle: String
    // Context Menus
    val menuRename: String
    val menuDuplicate: String
    val menuDelete: String
    val menuAddClip: String
    val menuExportTrack: String
    val exportTrackTitle: (String) -> String
    val menuResetMixer: String
    val menuOpenPianoRoll: String
    val menuClipLength: String
    val menuMergeClips: String
    val menuDeactivateClip: String
    val menuActivateClip: String
    val menuSelectedCount: (Int) -> String
    val renameTrackTitle: String
    val renameClipTitle: String
    val newTrackPrefix: String
    // Bottom Tabs & Synth
    val tabDeviceChain: String
    val tabPianoRoll: String
    val tabAudioClip: String
    val audioClipNoClip: String
    val audioStartOffset: String
    val audioDuration: String
    val audioResetTrim: String
    val menuEditAudioClip: String
    val incompatibleTrackHint: String
    val applyingAudioChanges: String
    val micPermissionDenied: String
    val metronomeSettingsTitle: String
    val dropCreateAudioTrackHint: String
    val dropCreateNewTrackHint: String
    val deviceDropHint: String
    val deviceDragReorderHint: String
    val deviceBypass: String
    val deviceActive: String
    val deviceBatchSelected: (Int) -> String
    val menuMixExportTracks: String
    val menuBatchMuteTracks: String
    val menuDeleteSelectedTracks: String
    val settingsWaveformStyle: String
    val settingsWaveformDetail: String
    val waveformStyleName: (WaveformStyle) -> String
    val waveformDetailName: (WaveformDetail) -> String
    val pianoScaleToggle: String
    val pianoScaleSnap: String
    val gestureFourFingerSwipe: String
    val audioOutputDevice: String
    val audioInputDevice: String
    val audioInputChannel: String
    val audioRecordMonitor: String
    val audioRecordMonitorDesc: String
    val settingsDefaultBlankTrackType: String
    val settingsDefaultBlankTrackTypeDesc: String
    val blankTrackTypeName: (TrackType) -> String
    val settingsScreenOrientation: String
    val settingsScreenOrientationDesc: String
    val screenOrientationName: (AppScreenOrientation) -> String
    val settingsWorkspaceSection: String
    val settingsDockingWorkspace: String
    val settingsDockingWorkspaceDesc: String
    val settingsDockingWorkspaceFallbackHint: String
    val settingsRackLayoutOrientation: String
    val settingsRackLayoutOrientationDesc: String
    val rackLayoutOrientationName: (RackLayoutOrientation) -> String
    val settingsDockLayoutPresets: String
    val settingsDockSavePreset: String
    val settingsDockResetLayout: String
    val settingsDockPresetLoad: String
    val settingsDockPresetDelete: String
    val dockPanelTitle: (DockPanelId) -> String
    val dockPanelNoTrackHint: String
    val dockWorkspacePanelsMenu: String
    val audioSystemDefault: String
    val audioRefreshDevices: String
    val audioChannelModeName: (AudioInputChannelMode) -> String
    val midiInputDevice: String
    val midiInputChannel: String
    val midiAllDevices: String
    val midiAllChannels: String
    val recordDualSavedToast: (Int) -> String
    val instPianoTitle: String
    val instDrumsTitle: String
    val instOrchestraTitle: String
    val instFmTitle: String
    val instPadTitle: String
    val instGuitarTitle: String
    val instKeysTitle: String
    val instWorldTitle: String
    val instSub808Title: String
    val pianoPresetNames: List<String>
    val drumKitNames: List<String>
    val orchestraSectionNames: List<String>
    val fmPresetNames: List<String>
    val padPresetNames: List<String>
    val guitarPresetNames: List<String>
    val keysPresetNames: List<String>
    val worldPresetNames: List<String>
    val sub808PresetNames: List<String>
    val fxEq3Title: String
    val fxCompTitle: String
    val fxChorusTitle: String
    val fxDriveTitle: String
    val flexSyncTitle: String
    val flexOriginalBpm: String
    val flexPitchLabel: String
    val flexModeName: (FlexSyncMode) -> String
    val flexDetectBpm: String
    val flexAddAnchorHint: String
    val flexClearAnchors: String
    val menuAudioToMidi: String
    val menuAudioProcess: String
    val menuMidiToAudio: String
    val convertingAudioToMidi: String
    val processingAudioLabel: String
    val renderingMidiToAudio: String
    val audioToMidiDoneToast: (Int) -> String
    val audioProcessDoneToast: (Int) -> String
    val midiToAudioDoneToast: (Int) -> String
    val chordSectionTitle: String
    val chordListening: String
    val chordNextSuggestions: String
    val pianoHarmonyHintToggle: String
    val addAapPlugin: String
    val synthTitle: String
    val sectionOsc: String
    val sectionFilter: String
    val sectionEnvLfo: String
    val presetNames: List<String>
    val paramMorph: String
    val paramUnison: String
    val paramDetune: String
    val paramCutoff: String
    val paramResonance: String
    val paramEnvToCut: String
    val paramAttack: String
    val paramRelease: String
    val paramLfoMorph: String
    val paramChorus: String
    val remoteAapRunning: String
    // Piano Roll & Bottom Keyboard
    val pianoRollNoClip: String
    val modeHand: String
    val modeEdit: String
    val modePencil: String
    val velocityLane: String
    val fitView: String
    val ghostNotes: String
    val sustain: String
    val pianoDualRow: String
    val clipInspectorTitle: String
    val clipScaleLabel: String
    val clipTimeSigLabel: String
    val clipGainLabel: String
    val clipTransposeLabel: String
    val clipLoopLabel: String
    val clipLegato: String
    val foldAll: String
    val foldScale: String
    val foldNotes: String
    val modeEnvelope: String
    val envSubPoints: String
    val envSubDraw: String
    val envClear: String
    val envParamName: (EnvelopeParamType) -> String
    val scaleTypeName: (ScaleType) -> String
    val tapTempo: String
    val globalTimeSigTitle: String
    val globalScaleTitle: String
    val recordOverdub: String
    val countInLabel: String
    val countInBeatsLabel: (Int) -> String
    val countInSoundLabel: String
    val countInSoundName: (CountInSoundType) -> String
    val toggleInfoBar: String
    val infoBarDefault: String
    val pianoUpperRow: String
    val pianoLowerRow: String
    val catShortcuts: String
    val settingsTouchGestures: String
    val settingsKeyboardShortcuts: String
    val gestureTwoFingerTap: String
    val gestureThreeFingerTap: String
    val gestureMultiFingerSwipe: String
    val gestureActionName: (GestureAction) -> String
    val settingsRecordingSection: String
    val settingsPianoSustainMode: String
    val sustainModeName: (PianoSustainMode) -> String
    val settingsFloatingPianoSection: String
    val settingsPianoAftertouchEnabled: String
    val settingsPianoAftertouchDesc: String
    val settingsPianoAftertouchYTarget: String
    val pianoAftertouchYName: (PianoAftertouchYTarget) -> String
    val settingsPianoAftertouchXTarget: String
    val pianoAftertouchXName: (PianoAftertouchXTarget) -> String
    val settingsPianoVibratoRange: String
    val settingsPianoAftertouchSens: String
    val settingsClipDoubleTap: String
    val clipDoubleTapName: (ClipDoubleTapAction) -> String
    // AAP Browser
    val aapBrowserTitle: (Int) -> String
    val aapEmptyHint: String
    val aapRescan: String
    val aapInstrument: String
    val aapEffect: String
    // Categorized Settings
    val settingsTitle: String
    val catGeneral: String
    val catAppearance: String
    val catTracks: String
    val catAudio: String
    val catDevices: String
    val catPlugins: String
    val catAbout: String
    val settingsAnimationSpeed: String
    val animSpeedName: (AnimationSpeed) -> String
    val aboutTagline: String
    val aboutVersionLabel: String
    val aboutPackageLabel: String
    val aboutEngineLabel: String
    val aboutPluginSpecLabel: String
    val aboutCodecsLabel: String
    val aboutBuiltinAap: String
    val settingsSurfaceSkin: String
    val settingsAccentColor: String
    val settingsUiScale: String
    val settingsTrackColorMode: String
    val settingsFixedColor: String
    val settingsColorPalette: String
    val settingsSnapSensitivity: String
    val settingsWorkspaceLayout: String
    val layoutPresetBalanced: String
    val layoutPresetPianoFocus: String
    val layoutPresetSynthFocus: String
    val layoutReset: String
    val layoutShowPan: String
    val layoutShowMeters: String
    val settingsLanguage: String
    val settingsSampleRate: String
    val settingsBurstSize: String
    val settingsEstLatency: String
    val settingsBufferProfile: String
    val bufferLow: String
    val bufferBalanced: String
    val bufferSafe: String
    val restartAudioEngine: String
    val settingsDefaultGrid: String
    val settingsTrackHeight: String
    val settingsPlayheadFollow: String
    val playheadFollowName: (PlayheadFollowMode) -> String
    val heightMicro: String
    val heightCompact: String
    val heightStandard: String
    val heightLarge: String
    val trackHeightModeName: (TrackHeightMode) -> String
    val settingsAuditionNotes: String
    val settingsShowKeyNames: String
    val settingsAapSection: String
    val settingsAapDiscovered: (Int) -> String
    val skinName: (SurfaceSkin) -> String
    val accentName: (AccentPreset) -> String
    val trackColorModeName: (TrackColorMode) -> String
    val trackColorPaletteName: (TrackColorPalette) -> String
    // Scale Normalize, Resource Audio Management & Home Export
    val clipScaleNormalize: String
    val clipScaleNormalizedToast: (Int) -> String
    val browserPreviewPlay: String
    val browserPreviewStop: String
    val browserRenameAudio: String
    val browserDeleteSelected: (Int) -> String
    val browserBatchAddTracks: (Int) -> String
    val homeExportProject: String
    val homeExportTitle: String
    // Models & Irides Assistant + Version Changelog
    val catAiCopilot: String
    val aiTitle: String
    val aiSubtitle: String
    val aiProviderLabel: String
    val aiBaseUrlLabel: String
    val aiApiKeyLabel: String
    val aiModelLabel: String
    val aiTempLabel: String
    val aiTestConn: String
    val aiTestingConn: String
    val aiTestSuccess: String
    val aiPrivacyNote: String
    val aiNotConfiguredHint: String
    val aiOpenSettingsBtn: String
    val aiPromptHint: String
    val aiSending: String
    val aiApplyPlan: String
    val aiAppliedBadge: String
    val aiUndoLast: String
    val aiQuickHarmony: String
    val aiQuickMelody: String
    val aiQuickSynth: String
    val aiQuickDrums: String
    val aiQuickVocalPolish: String
    val aiQuickAutomation: String
    val aiQuickAudit: String
    val aiQuickMixAdvice: String
    val aiQuickHarmonyReview: String
    val aiQuickTechPolish: String
    val aiQuickSketchRef: String
    val aiAutonomyBanner: String
    val aiAutonomyFooter: String
    val aiLiveContextTitle: String
    val aiWelcomePillarAuditTitle: String
    val aiWelcomePillarAuditDesc: String
    val aiWelcomePillarTechTitle: String
    val aiWelcomePillarTechDesc: String
    val aiWelcomePillarRefTitle: String
    val aiWelcomePillarRefDesc: String
    val aiProposedStepsLabel: (Int) -> String
    val aiAdvisoryOnlyBadge: String
    val aiAppliedToast: (String) -> String
    val aboutChangelogTitle: String
    // DSH-style Provider & Model Manager
    val modelsAddProvider: String
    val modelsAddCatalog: String
    val modelsAddCustom: String
    val modelsProtocolLabel: String
    val modelsDisplayNameLabel: String
    val modelsFetchModels: String
    val modelsFetching: String
    val modelsAddModelHint: String
    val modelsConfiguredTag: String
    val modelsMissingKeyTag: String
    val modelsEndpointPreview: String
    val modelsSelectModel: String
    val modelsSearchHint: String
    val modelsApplySelection: String
    val modelsCreateProvider: String
    val modelsDeleteProvider: String
    val modelsCatalogExhausted: String
    val modelsPickerTitle: String
    // v0.2.2 Docked Irides Sidebar: Streaming CoT, Git-style Versions, Telemetry & Balance
    val iridesThinkingLabel: String
    val iridesRegenerate: String
    val iridesRevertChange: String
    val iridesReapplyChange: String
    val iridesSwitchAndApply: String
    val iridesStopGen: String
    val iridesBalanceRefresh: String
    val iridesSessionCost: String
    val iridesModeEconomy: String
    val iridesModeBalanced: String
    val iridesModeDeep: String
    val iridesRevertedToast: (String) -> String
    val iridesAutoNameToggle: String
    val iridesAudioInputToggle: String
    val iridesAudioPill: String
    val iridesAudioAttached: (String) -> String
    val iridesCopyError: String
    val aboutDiagLogsTitle: String
    val aboutDiagLogsEmpty: String
    val aboutDiagCopy: String
    val aboutDiagShare: String
    val aboutDiagClear: String
    val aboutDiagCopied: String
    // v0.2.3 Attachments, Patch Audition & Dual Voice Input
    val iridesAttachFile: String
    val iridesAuditionPatch: String
    val iridesVoiceInput: String
    val iridesVoiceDictate: String
    val iridesVoiceHum: String
    val iridesVoiceListening: String
    val iridesVoiceHumRecording: String
    val iridesVoiceNoSpeech: String
    val iridesPatchAuditionAdded: (String) -> String
    // v0.4.1 Vocal Track, 4-Way Conversion, Piano Roll Wave+F0, Remote Vocal Link & Generator Tools
    val newVocalTrack: String
    val menuMidiToVocal: String
    val menuAudioToVocal: String
    val menuVocalToAudio: String
    val menuVocalToMidi: String
    val pianoRollVocalWavePitch: String
    val pianoRollChordGenerator: String
    val settingsClipNotePreviewColor: String
    val clipNotePreviewColorModeName: (ClipNotePreviewColorMode) -> String
    val settingsPianoRollVocalWaveform: String
    val settingsVocalCacheTitle: String
    val settingsVocalCacheEmpty: String
    val settingsVocalCacheClear: String
    val settingsAudioToVocalSection: String
    val settingsAudioToVocalExtractExpr: String
    val settingsAudioToVocalAutoLyrics: String
    val settingsAudioToVocalSplitClips: String
    val settingsRemoteVocalTitle: String
    val settingsRemoteVocalDesc: String
    val settingsRemoteVocalEnable: String
    val settingsRemoteVocalHostHint: String
    val settingsRemoteVocalTest: String
    val settingsAiGeneratorCardTitle: String
    val settingsAiGeneratorToolsToggle: String
    val settingsAiGeneratorToolsDesc: String
    // Theme Engine, Android Monet Dynamic Color, Free Track Height & Project Snapshots
    val settingsThemeLivePreview: String
    val settingsThemeLightBadge: String
    val settingsThemeDarkBadge: String
    val settingsMonetTitle: String
    val settingsMonetDesc: String
    val settingsMonetActiveBadge: String
    val settingsMonetUnavailableNote: String
    val settingsMonetWallpaperSwatches: String
    val settingsCustomAccentTitle: String
    val settingsCustomAccentReset: String
    val settingsCustomAccentActive: String
    val settingsThemeTuningTitle: String
    val settingsGlassOpacity: String
    val settingsGlassGlow: String
    val settingsCornerRoundness: String
    val settingsSurfaceContrast: String
    // Free Tone & Palette Studio
    val settingsPrimaryAccentTitle: String
    val settingsSecondaryAccentTitle: String
    val settingsSecondaryAccentAuto: String
    val settingsOpenColorPicker: String
    val settingsCloseColorPicker: String
    val settingsSurfaceToneTitle: String
    val settingsSurfaceToneReset: String
    val settingsSurfaceTintHue: String
    val settingsSurfaceTintFollowSkin: String
    val settingsSurfaceTintRestoreSkin: String
    val settingsSurfaceTintStrength: String
    val settingsSurfaceWarmth: String
    val settingsSurfaceWarmthCool: String
    val settingsSurfaceWarmthNeutral: String
    val settingsSurfaceWarmthWarm: String
    val settingsSurfaceBrightness: String
    val settingsAccentSaturation: String
    val settingsAccentSatMuted: String
    val settingsAccentSatStandard: String
    val settingsAccentSatVivid: String
    val settingsDensityPresetsTitle: String
    val settingsDensityCompact: String
    val settingsDensityStandard: String
    val settingsDensityRelaxed: String
    val settingsDensityCompactHint: String
    val settingsFixedColorPickerToggle: String
    val settingsPreviewSemanticLabels: String
    val settingsCustomTrackHeight: String
    val settingsTrackHeightMicroHint: String
    val settingsMaxProjectSnapshots: String
    val settingsMaxProjectSnapshotsDesc: String
    val settingsSnapshotCountValue: (Int) -> String
    // Settings sidebar groups, USB-C Direct Connect & About modals
    val settingsGroupPrefs: String
    val settingsGroupAudioExt: String
    val settingsGroupAiInfo: String
    val settingsUsbDirectConnect: String
    val settingsUsbDirectTip: String
    val aboutOpenSourceCredits: String
    val aboutOpenSourceCreditsTitle: String
    // v0.4.2dev4 Track/Plugin Double-Tap, Instrument/Plugin Remarks & AI Voicebank Picker
    val settingsTrackDoubleTap: String
    val settingsPluginDoubleTap: String
    val pluginNoteEdit: String
    val pluginNoteTitle: String
    val pluginNotePlaceholder: String
    val pluginNoteClear: String
    val pluginNoteSave: String
    val aiVoicebankSelectLabel: String
    val aiVoicebankAuto: String
    // v0.4.2dev5 Default Loop, MIDI Clip Lyrics, Unified Cut/Copy/Paste & DSP CPU Load
    val settingsNewClipLoopDefault: String
    val settingsShowLyricsOnMidiClips: String
    val settingsAutoPauseAfterLastClip: String
    val menuCut: String
    val menuCopy: String
    val menuPaste: String
    val menuPasteHere: String
    val cpuLoadLabel: String
    // v0.4.3dev1 Quantizer, Fades, Recovery, Collect All, Storage & Browser/Settings Polish
    val quantizeButton: String
    val quantizeTitle: String
    val quantizeGrid: String
    val quantizeStrength: String
    val quantizeSwing: String
    val quantizeDurationToggle: String
    val quantizeApply: String
    val quantizeAppliedToast: (Int, String) -> String
    val fadeInLabel: String
    val fadeOutLabel: String
    val menuResetFades: String
    val recoveryDialogTitle: String
    val recoveryDialogBody: (String) -> String
    val recoveryRestoreAction: String
    val recoveryDiscardAction: String
    val fileCollectAll: String
    val fileCollectAllDone: (Int) -> String
    val fileExportPackage: String
    val settingsStorageTitle: String
    val settingsStorageCurrent: String
    val settingsStorageDefaultDesc: String
    val settingsStorageChooseFolder: String
    val settingsStorageResetDefault: String
    val settingsStorageTip: String
    val browserPluginFilterAll: String
    val browserPluginFilterClap: String
    val browserPluginFilterAap: String
    val browserPluginFilterPc: String
    val settingsPluginsGroupLocal: String
    val settingsPluginsGroupStudioLink: String
    val settingsPluginsGroupVocal: String
    val exportToFileAction: String
    val exportAudioParamsTitle: String
    val exportSampleRateLabel: String
    val exportBitDepthLabel: String
    val exportBitrateLabel: String
    val exportM4aCodecLabel: String
    val exportMetadataTitle: String
    val exportMetaTitleField: String
    val exportMetaArtistField: String
    val exportMetaAlbumField: String
    val exportMetaYearField: String
    val exportMetaGenreField: String
    val exportMetaBpmField: String
    val exportMetaCopyrightField: String
    val exportMetaCommentField: String
    val projectStructureTitle: String
    val projectStructureExternalWarning: (Int) -> String
    val projectStructureSelfContained: String
    val settingsStartupStudioTitle: String
    val settingsStartupStudioToggle: String
    val settingsIrspIncludeSnapshots: String
    val settingsDefaultExportMetaTitle: String
    val libraryTitle: String
    val libraryFavoritesFilter: String
    val libraryChangeColor: String
    val libraryNewFolder: String
    val libraryMoveToFolder: String
    val libraryAllItems: String
    // v0.4.3dev3 Media Audits, Broken Clips, Save&Switch, Async Recovery, Local Recognition & Beta
    val clipMissingMediaBadge: String
    val menuClearAllBrokenClips: String
    val clearedBrokenClipsToast: (Int) -> String
    val unsavedSaveSwitch: String
    val unsavedDiscardSwitch: String
    val recoveryLoadingTitle: String
    val settingsPluginsGroupRecognition: String
    val betaBadge: String
    // v0.4.4dev1 AAP Rack Auto-Embed & Default Vocal Voicebank
    val settingsAapAutoEmbedGui: String
    val settingsAapFreeWindowOutsideTouch: String
    val settingsDefaultVocalVoicebank: String
    val settingsDefaultVocalAuto: String
    // v0.4.4dev2 Hardware-Adaptive Track Limit & Unlimited Toggle
    val settingsTrackLimitSection: String
    val settingsUnlimitedTrackLimit: String
    val settingsTrackLimitReachedToast: (Int) -> String
    // Mixer panel (dockable)
    val mixerAddGroup: String
    val mixerAddReturn: String
    val mixerKindGroup: String
    val mixerKindReturn: String
    val mixerKindMaster: String
    val mixerMaster: String
    val mixerUnity: String
    val mixerFaderGain: String
    val mixerAddInsert: String
    val mixerAddSend: String
    val mixerAddDetector: String
    val mixerInserts: String
    val mixerFixedDevices: String
    val mixerSends: String
    val mixerSidechain: String
    val mixerTrim: String
    val mixerName: String
    val mixerPre: String
    val mixerPost: String
    val mixerBypass: String
    val mixerEnable: String
    val mixerMoveUp: String
    val mixerRemove: String
    val mixerRemoveBus: String
    val mixerClearSolo: String
    val mixerNoChannels: String
    val mixerNoTarget: String
    val mixerTagMidi: String
    val mixerTagAudio: String
    val mixerTagVocal: String
    val mixerOutput: String
    val mixerSendLevel: String
    val mixerSendPan: String
    val mixerPan: String
    val mixerParams: String
    val mixerSidechainDrives: String
    val mixerSectionChannel: String
    val mixerSectionRouting: String
    val mixerSectionSidechain: String
    val mixerSectionDanger: String
    val mixerDone: String
    val mixerEmptyList: String
    val mixerListen: String
    val mixerScCurve: String
    val mixerScHistory: String
    val mixerScListenHint: String
    // Workspace Backdrop (full-bleed studio backdrop beneath Liquid Glass surfaces)
    val settingsBackdropTitle: String
    val settingsBackdropDesc: String
    val settingsBackdropColor1: String
    val settingsBackdropColor2: String
    val settingsBackdropPickImage: String
    val settingsBackdropClearImage: String
    val settingsBackdropDim: String
    val settingsBackdropImageEmpty: String
    val settingsBackdropBlur: String
    val settingsBackdropSaturation: String
    val settingsBackdropScale: String
    val settingsPaneGlassOpacity: String
    val settingsPaneGlassBlur: String
    val settingsAtmospherePresets: String
    val settingsAtmosphereMatte: String
    val settingsAtmosphereLiquid: String
    val settingsAtmosphereSharp: String
    val settingsAtmosphereWallpaper: String
    fun backdropPresetName(preset: WorkspaceBackdropPreset): String
    // Toolbar overflow menus
    val toolbarGridSnapMenu: String
    val toolbarZoomViewMenu: String
    val toolbarEditActionsMenu: String
    val toolbarMoreToolsMenu: String
}

object ZhStrings : AppStrings {
    override val appName: String = "IridesWave"
    override val homeMyProjects: String = "作品"
    override val homeAllProjects: String = "全部"
    override val homeNewFolder: String = "新建文件夹"
    override val homeFolderNameHint: String = "文件夹名称"
    override val homeSelect: String = "选择"
    override val homeDone: String = "完成"
    override val homeSelectAll: String = "全选"
    override val homeMoveToFolder: String = "移至文件夹"
    override val homeMoveOutFolder: String = "移出文件夹"
    override val homeDragOutToRemove: String = "松手移出文件夹"
    override val homeFolderEmpty: String = "空文件夹"
    override val homeFolderCount: (Int) -> String = { "$it 项" }
    override val homeQuickStart: String = "新建"
    override val homeSearchHint: String = "搜索"
    override val homeNewBlank: String = "空白工程"
    override val homeTemplateDemo: String = "电子演示"
    override val homeTemplateAmbient: String = "氛围铺底"
    override val homeTracksClips: (Int, Int) -> String = { t, c -> "$t 轨 · $c 片段" }
    override val homeOpen: String = "打开"
    override val homeEmptySearch: String = "无匹配作品"
    override val homeRenameProject: String = "重命名"
    override val backToHome: String = "作品"
    override val resourceBrowser: String = "素材与工程库"
    override val browserSearchHint: String = "搜索当前分类"
    override val browserCategoryName: (ResourceCategory) -> String = { cat ->
        when (cat) {
            ResourceCategory.PROJECTS -> "工程"
            ResourceCategory.INSTRUMENTS -> "乐器"
            ResourceCategory.EFFECTS -> "效果"
            ResourceCategory.AAP_PLUGINS -> "插件"
            ResourceCategory.AUDIO_SAMPLES -> "音频"
        }
    }
    override val browserEmptyCategory: String = "暂无条目"
    override val fileMenu: String = "文件"
    override val historyTitle: String = "历史记录"
    override val settingsMaxUndoSteps: String = "最大撤回步数"
    override val settingsAutoSave: String = "自动保存"
    override val settingsAutoSaveEnable: String = "开启定时自动保存工程"
    override val settingsAutoSaveInterval: String = "保存间隔"
    override val autoSavedHint: (String) -> String = { "已自动保存 ($it)" }
    override val newMidiTrack: String = "新建 MIDI 音轨"
    override val newAudioTrack: String = "新建音频音轨"
    override val newGroupTrack: String = "新建音轨组"
    override val menuAssignGroup: String = "移入音轨组"
    override val menuRemoveFromGroup: String = "移出音轨组"
    override val browserGroupAll: String = "全部分组"
    override val browserNewGroup: String = "新建分组"
    override val browserApplyToTrack: String = "加载到当前音轨"
    override val browserCreateTrackWith: String = "新建音轨并加载"
    override val browserAssignGroup: String = "移至资源分组"
    override val fxFilterTitle: String = "滤波器"
    override val fxReverbTitle: String = "大厅混响"
    override val fxDelayTitle: String = "立体声延迟"
    override val groupBusBadge: String = "音轨组总线 · 作用于组内所有音轨"
    override val undo: String = "撤回"
    override val redo: String = "重做"
    override val metronome: String = "节拍器"
    override val loop: String = "循环"
    override val record: String = "录制"
    override val recordingLiveTag: String = "REC"
    override val midiInputReady: (Int) -> String = { "$it 台设备" }
    override val midiNoDevices: String = "未连接"
    override val midiSectionTitle: String = "MIDI 输入"
    override val midiRescan: String = "刷新"
    override val aapPlugins: String = "插件"
    override val keyboard: String = "钢琴"
    override val settings: String = "设置"
    override val play: String = "播放"
    override val stop: String = "停止"
    override val returnToStart: String = "归零"
    override val toggleBottomDock: String = "底栏"
    override val exportTitle: String = "文件与导出"
    override val exportFormatProject: String = "工程"
    override val exportFormatAudio: String = "音频"
    override val exportFormatMidi: String = "MIDI"
    override val exportSaveAction: String = "保存"
    override val menuSplitClipAtPlayhead: String = "在播放线处分割片段"
    override val splitClipOutsideHint: String = "请将播放线移至片段内部后再分割"
    override val exportRangeFull: String = "全曲"
    override val exportRangeSelection: String = "片段选区"
    override val exportStartBar: String = "起始小节"
    override val exportEndBar: String = "结束小节"
    override val exportSyncFromTimeline: String = "读取时间轴循环区"
    override val exportApplyToTimeline: String = "同步到时间轴"
    override val rulerSetRangeStart: (Int) -> String = { "设为选区 / 循环起点（第 $it 小节）" }
    override val rulerSetRangeEnd: (Int) -> String = { "设为选区 / 循环终点（第 $it 小节）" }
    override val rulerSelect4Bars: (Int, Int) -> String = { a, b -> "快速选中 4 小节（第 $a–$b 小节）" }
    override val rulerSelectFullSong: String = "重置为全曲范围"
    override val exportShareAction: String = "分享"
    override val creativeLogTitle: String = "创作日志"
    override val logWorkTime: String = "创作时长"
    override val logEdits: String = "编辑次数"
    override val fileNewProject: String = "新建"
    override val fileSave: String = "保存本地"
    override val fileLoadDemo: String = "演示"
    override val fileImportAudio: String = "导入音频"
    override val fileImportProject: String = "导入工程"
    override val fileSavedList: String = "本地工程"
    override val fileNoSavedProjects: String = "暂无工程"
    override val fileSavedToast: (String) -> String = { "已保存 $it" }
    override val exportDoneToast: (String) -> String = { "已导出 $it" }
    override val importDoneToast: (String) -> String = { "已导入 $it" }
    override val recordSavedToast: (Int) -> String = { "+$it 音符" }
    override val resourceAppliedToast: (String, String) -> String = { res, trk -> "$res → $trk" }
    override val renderingBusy: String = "处理中…"
    override val fileProjectNameHint: String = "工程名称"
    override val unsavedTitle: String = "保存当前更改？"
    override val unsavedSaveExit: String = "保存并退出"
    override val unsavedDiscardExit: String = "不保存"
    override val confirm: String = "确定"
    override val cancel: String = "取消"
    override val close: String = "关闭"
    override val numericBpmTitle: String = "BPM"
    override val numericLevelTitle: String = "音量 (dB)"
    override val numericPanTitle: String = "声像 (-50..50)"
    override val numericMasterTitle: String = "总输出 (dB)"
    override val menuRename: String = "重命名"
    override val menuDuplicate: String = "向后复写"
    override val menuDelete: String = "删除"
    override val menuAddClip: String = "新建片段"
    override val menuExportTrack: String = "导出音轨"
    override val exportTrackTitle: (String) -> String = { "导出音轨 · $it" }
    override val menuResetMixer: String = "复位混音"
    override val menuOpenPianoRoll: String = "钢琴窗"
    override val menuClipLength: String = "长度"
    override val menuMergeClips: String = "合并片段"
    override val menuDeactivateClip: String = "禁用片段"
    override val menuActivateClip: String = "启用片段"
    override val menuSelectedCount: (Int) -> String = { "已选 $it 项" }
    override val renameTrackTitle: String = "重命名音轨"
    override val renameClipTitle: String = "重命名片段"
    override val newTrackPrefix: String = "音轨"
    override val tabDeviceChain: String = "乐器"
    override val tabPianoRoll: String = "钢琴窗"
    override val tabAudioClip: String = "音频片段"
    override val audioClipNoClip: String = "当前音频轨暂无片段"
    override val audioStartOffset: String = "起始偏移"
    override val audioDuration: String = "音频时长"
    override val audioResetTrim: String = "恢复完整长度"
    override val menuEditAudioClip: String = "编辑音频片段"
    override val incompatibleTrackHint: String = "音频轨与 MIDI 轨片段相互独立，不能跨类型移动"
    override val applyingAudioChanges: String = "正在应用音频修改…"
    override val micPermissionDenied: String = "未授予麦克风权限，无法录制音频"
    override val metronomeSettingsTitle: String = "节拍器与预备拍"
    override val dropCreateAudioTrackHint: String = "+ 松手就地新建音频轨"
    override val dropCreateNewTrackHint: String = "+ 松手在此新建音轨"
    override val deviceDropHint: String = "松手添加到当前音轨设备链"
    override val deviceDragReorderHint: String = "按住效果器标题拖动调整生效顺序"
    override val deviceBypass: String = "已停用"
    override val deviceActive: String = "启用中"
    override val deviceBatchSelected: (Int) -> String = { "已选 $it 个器件" }
    override val menuMixExportTracks: String = "混合并导出选中音轨"
    override val menuBatchMuteTracks: String = "批量静音 / 取消静音"
    override val menuDeleteSelectedTracks: String = "一起删除选中音轨"
    override val settingsWaveformStyle: String = "光波波形风格"
    override val settingsWaveformDetail: String = "波形细致程度"
    override val waveformStyleName: (WaveformStyle) -> String = { ws ->
        when (ws) {
            WaveformStyle.IRIDES_GLOW -> "霓虹光波"
            WaveformStyle.CLASSIC_FILL -> "经典填充"
            WaveformStyle.BARS -> "律动柱状"
            WaveformStyle.HOLLOW_LINE -> "光轨描边"
        }
    }
    override val waveformDetailName: (WaveformDetail) -> String = { wd ->
        when (wd) {
            WaveformDetail.LOW -> "简约"
            WaveformDetail.MEDIUM -> "标准"
            WaveformDetail.HIGH -> "细腻"
            WaveformDetail.ULTRA -> "极清"
        }
    }
    override val pianoScaleToggle: String = "调式"
    override val pianoScaleSnap: String = "调内修音"
    override val gestureFourFingerSwipe: String = "四指滑动"
    override val audioOutputDevice: String = "音频输出设备"
    override val audioInputDevice: String = "音频输入设备"
    override val audioInputChannel: String = "输入声道"
    override val audioRecordMonitor: String = "录音实时回放监听"
    override val audioRecordMonitorDesc: String = "录制音频时同步将麦克风输入实时回放到输出设备（建议佩戴耳机，防止扬声器啸叫）"
    override val settingsDefaultBlankTrackType: String = "新建空白工程默认音轨"
    override val settingsDefaultBlankTrackTypeDesc: String = "新建空白工程时默认创建的第一条音轨类型"
    override val blankTrackTypeName: (TrackType) -> String = { tt ->
        when (tt) {
            TrackType.MIDI -> "MIDI 乐器轨"
            TrackType.AUDIO -> "音频轨"
            TrackType.VOCAL -> "人声轨"
            TrackType.GROUP -> "编组轨"
        }
    }
    override val settingsScreenOrientation: String = "默认屏幕方向"
    override val settingsScreenOrientationDesc: String = "控制应用启动与工作区默认的横竖屏方向；横屏时画布可延伸至右侧挖孔安全区"
    override val screenOrientationName: (AppScreenOrientation) -> String = { o ->
        when (o) {
            AppScreenOrientation.AUTO -> "自动旋转"
            AppScreenOrientation.LANDSCAPE -> "横屏"
            AppScreenOrientation.PORTRAIT -> "竖屏"
        }
    }
    override val settingsWorkspaceSection: String = "工作区"
    override val settingsDockingWorkspace: String = "自由停靠工作区"
    override val settingsDockingWorkspaceDesc: String = "开启后可拖动面板标签：拖到其他窗口标签栏可归入并调整顺序，拖到窗口间隙处可新开分屏窗口，拖到空白处变为自由浮动窗口；整套布局会自动保存。关闭后回到经典固定布局。"
    override val settingsDockingWorkspaceFallbackHint: String = "提示：小屏设备与手机竖屏会自动使用经典固定布局以保证可用性。"
    override val settingsRackLayoutOrientation: String = "机架排列方向"
    override val settingsRackLayoutOrientationDesc: String = "自动模式下会根据当前机架宽高比自动切换横向或竖向排列"
    override val rackLayoutOrientationName: (RackLayoutOrientation) -> String = { o ->
        when (o) {
            RackLayoutOrientation.AUTO -> "自动"
            RackLayoutOrientation.HORIZONTAL -> "横向"
            RackLayoutOrientation.VERTICAL -> "竖向"
        }
    }
    override val settingsDockLayoutPresets: String = "布局预设"
    override val settingsDockSavePreset: String = "保存当前布局"
    override val settingsDockResetLayout: String = "恢复默认布局"
    override val settingsDockPresetLoad: String = "载入"
    override val settingsDockPresetDelete: String = "删除"
    override val dockPanelTitle: (DockPanelId) -> String = { id ->
        when (id) {
            DockPanelId.LIBRARY -> "资源库"
            DockPanelId.MIXER -> "混音台"
            DockPanelId.ARRANGEMENT -> "编曲窗"
            DockPanelId.DEVICE_RACK -> "设备机架"
            DockPanelId.PIANO_ROLL -> "钢琴卷帘"
            DockPanelId.BOTTOM_DOCK -> "设备机架 / 钢琴卷帘"
            DockPanelId.AI_ASSISTANT -> "Irides 编曲助手"
        }
    }
    override val dockPanelNoTrackHint: String = "请先选择一条音轨以显示底部面板"
    override val dockWorkspacePanelsMenu: String = "工作区面板"
    override val audioSystemDefault: String = "系统默认"
    override val audioRefreshDevices: String = "刷新设备"
    override val audioChannelModeName: (AudioInputChannelMode) -> String = { m ->
        when (m) {
            AudioInputChannelMode.MONO_SUM -> "单声道合并"
            AudioInputChannelMode.LEFT_ONLY -> "声道 1 (左)"
            AudioInputChannelMode.RIGHT_ONLY -> "声道 2 (右)"
            AudioInputChannelMode.STEREO -> "立体声 1+2"
        }
    }
    override val midiInputDevice: String = "MIDI 输入设备"
    override val midiInputChannel: String = "MIDI 接收频道"
    override val midiAllDevices: String = "全部 MIDI 设备"
    override val midiAllChannels: String = "全部频道 (Omni)"
    override val recordDualSavedToast: (Int) -> String = { "已同时保存麦克风音频与 $it 个 MIDI 音符" }
    override val instPianoTitle: String = "音乐会钢琴"
    override val instDrumsTitle: String = "工作室鼓组"
    override val instOrchestraTitle: String = "交响管弦乐团"
    override val instFmTitle: String = "FM 低音与主音"
    override val instPadTitle: String = "人声合唱铺底"
    override val instGuitarTitle: String = "吉他与弹拨乐"
    override val instKeysTitle: String = "复古电钢与风琴"
    override val instWorldTitle: String = "民族与世界乐器"
    override val instSub808Title: String = "808 与超重低音"
    override val pianoPresetNames: List<String> = listOf("三角大钢琴", "毛毡立式", "温暖电钢", "水晶电钢", "明亮舞台")
    override val drumKitNames: List<String> = listOf("原声套鼓", "808 陷阱", "909 浩室", "Lo-Fi 黑胶")
    override val orchestraSectionNames: List<String> = listOf("宏大弦乐", "独奏大提琴", "温暖圆号", "交响铜管", "弦乐拨奏", "音乐会长笛")
    override val fmPresetNames: List<String> = listOf("深沉 808", "FM 电贝斯", "水晶马林巴", "竖琴拨弦", "酸性主音")
    override val padPresetNames: List<String> = listOf("空灵合唱", "温暖弦乐垫", "天界微光", "深邃氛围")
    override val guitarPresetNames: List<String> = listOf("钢弦民谣", "尼龙古典", "清音电吉他", "爵士空心", "指弹贝斯")
    override val keysPresetNames: List<String> = listOf("温暖罗兹", "簧片电钢", "水晶 FM", "爵士风琴", "管风琴")
    override val worldPresetNames: List<String> = listOf("古筝", "琵琶", "竹笛", "二胡", "马林巴/卡林巴")
    override val sub808PresetNames: List<String> = listOf("陷阱 808", "饱和 808", "深潜 Sub", "Reese 贝斯", "酸性 303")
    override val fxEq3Title: String = "三段参量均衡"
    override val fxCompTitle: String = "母带压缩器"
    override val fxChorusTitle: String = "立体声合唱"
    override val fxDriveTitle: String = "电子管过载"
    override val flexSyncTitle: String = "弹性时值"
    override val flexOriginalBpm: String = "原始速度"
    override val flexPitchLabel: String = "音高移调"
    override val flexModeName: (FlexSyncMode) -> String = { m ->
        when (m) {
            FlexSyncMode.BEAT_SLICE -> "节奏"
            FlexSyncMode.TONAL_SMOOTH -> "旋律"
            FlexSyncMode.VOCAL_STUDIO -> "歌声"
            FlexSyncMode.REPITCH -> "变速"
        }
    }
    override val flexDetectBpm: String = "自动测速"
    override val flexAddAnchorHint: String = "双击波形添加锚点 · 拖动对齐节拍"
    override val flexClearAnchors: String = "清除锚点"
    override val menuAudioToMidi: String = "音频转 MIDI（新建音轨）"
    override val menuAudioProcess: String = "音频处理（去噪 / 去混响 / 提取人声）"
    override val menuMidiToAudio: String = "MIDI 渲染音频（新建音轨）"
    override val convertingAudioToMidi: String = "正在识别音高并转换 MIDI…"
    override val processingAudioLabel: String = "正在进行神经音频处理…"
    override val renderingMidiToAudio: String = "正在将 MIDI 渲染为音频…"
    override val audioToMidiDoneToast: (Int) -> String = { "已转换 $it 个音频片段为 MIDI 新轨" }
    override val audioProcessDoneToast: (Int) -> String = { "已完成 $it 个音频片段处理并输出至新轨" }
    override val midiToAudioDoneToast: (Int) -> String = { "已将 $it 个 MIDI 片段输出至音频新轨" }
    override val chordSectionTitle: String = "和弦与和声推荐"
    override val chordListening: String = "播放或选中音符识别"
    override val chordNextSuggestions: String = "推荐进行"
    override val pianoHarmonyHintToggle: String = "和声提示"
    override val addAapPlugin: String = "AAP"
    override val synthTitle: String = "波表合成器"
    override val sectionOsc: String = "振荡器"
    override val sectionFilter: String = "滤波器"
    override val sectionEnvLfo: String = "包络与调制"
    override val presetNames: List<String> = listOf("锯齿", "超锯", "低音", "铺底", "拨弦")
    override val paramMorph: String = "形态"
    override val paramUnison: String = "齐奏"
    override val paramDetune: String = "失谐"
    override val paramCutoff: String = "截止"
    override val paramResonance: String = "共振"
    override val paramEnvToCut: String = "包络"
    override val paramAttack: String = "起音"
    override val paramRelease: String = "释音"
    override val paramLfoMorph: String = "LFO"
    override val paramChorus: String = "合唱"
    override val remoteAapRunning: String = "AAP 运行中"
    override val pianoRollNoClip: String = "未选中片段"
    override val modeHand: String = "抓手"
    override val modeEdit: String = "编辑"
    override val modePencil: String = "画笔"
    override val velocityLane: String = "VEL"
    override val fitView: String = "适应"
    override val ghostNotes: String = "鬼影"
    override val sustain: String = "延音"
    override val pianoDualRow: String = "双排"
    override val clipInspectorTitle: String = "片段"
    override val clipScaleLabel: String = "调式"
    override val clipTimeSigLabel: String = "拍号"
    override val clipGainLabel: String = "增益"
    override val clipTransposeLabel: String = "移调"
    override val clipLoopLabel: String = "循环"
    override val clipLegato: String = "连奏"
    override val foldAll: String = "全部"
    override val foldScale: String = "调式"
    override val foldNotes: String = "音符"
    override val modeEnvelope: String = "自动化"
    override val envSubPoints: String = "控制点"
    override val envSubDraw: String = "手绘"
    override val envClear: String = "清空"
    override val envParamName: (EnvelopeParamType) -> String = { ep ->
        when (ep) {
            EnvelopeParamType.PITCH_BEND -> "音高线 (Pitch)"
            EnvelopeParamType.CLIP_GAIN -> "片段增益"
            EnvelopeParamType.PAN -> "声像"
            EnvelopeParamType.FILTER_CUTOFF -> "滤波截止"
            EnvelopeParamType.FILTER_RESO -> "滤波共振"
            EnvelopeParamType.WAVETABLE_MORPH -> "波表形态"
            EnvelopeParamType.SEND_DELAY -> "延迟发送"
            EnvelopeParamType.SEND_REVERB -> "混响发送"
            EnvelopeParamType.VOCAL_BREATH -> "歌声 · 气声 (BRE)"
            EnvelopeParamType.VOCAL_GENDER -> "歌声 · 性别共振峰 (GEN)"
            EnvelopeParamType.VOCAL_TENSION -> "歌声 · 张力明亮度 (TEN)"
            EnvelopeParamType.VOCAL_VIBRATO -> "歌声 · 颤音深度 (VIB)"
            EnvelopeParamType.VOCAL_VIB_RATE -> "歌声 · 颤音速率 (VRT)"
            EnvelopeParamType.VOCAL_DYNAMICS -> "歌声 · 动态力度 (DYN)"
        }
    }
    override val scaleTypeName: (ScaleType) -> String = { sc ->
        when (sc) {
            ScaleType.MAJOR -> "自然大调"
            ScaleType.MINOR -> "自然小调"
            ScaleType.DORIAN -> "多利亚"
            ScaleType.PHRYGIAN -> "弗里吉亚"
            ScaleType.LYDIAN -> "利底亚"
            ScaleType.MIXOLYDIAN -> "混合利底亚"
            ScaleType.LOCRIAN -> "洛克里亚"
            ScaleType.HARMONIC_MINOR -> "和声小调"
            ScaleType.MELODIC_MINOR -> "旋律小调"
            ScaleType.HARMONIC_MAJOR -> "和声大调"
            ScaleType.PHRYGIAN_DOMINANT -> "弗里吉亚属调式"
            ScaleType.DOUBLE_HARMONIC -> "双重和声大调"
            ScaleType.PENTATONIC_MAJOR -> "五声大调（宫）"
            ScaleType.PENTATONIC_MINOR -> "五声小调（羽）"
            ScaleType.PENTATONIC_SHANG -> "中国五声·商"
            ScaleType.PENTATONIC_JUE -> "中国五声·角"
            ScaleType.PENTATONIC_ZHI -> "中国五声·徵"
            ScaleType.HIRAJOSHI -> "日本平调子"
            ScaleType.IN_SEN -> "日本阴旋法"
            ScaleType.BLUES -> "布鲁斯"
            ScaleType.WHOLE_TONE -> "全音阶"
            ScaleType.DIMINISHED_HW -> "半全减音阶"
            ScaleType.CHROMATIC -> "半音阶"
        }
    }
    override val tapTempo: String = "TAP"
    override val globalTimeSigTitle: String = "全局拍号"
    override val globalScaleTitle: String = "全局调式"
    override val recordOverdub: String = "叠加录制"
    override val countInLabel: String = "录制准备拍"
    override val countInBeatsLabel: (Int) -> String = { b -> if (b <= 0) "关闭" else "$b 拍" }
    override val countInSoundLabel: String = "节拍器 / 准备音音色"
    override val countInSoundName: (CountInSoundType) -> String = { t ->
        when (t) {
            CountInSoundType.CLASSIC_CLICK -> "经典节拍"
            CountInSoundType.WOODBLOCK -> "木鱼"
            CountInSoundType.SOFT_SINE -> "柔和正弦"
            CountInSoundType.DIGITAL_BEEP -> "电子滴声"
        }
    }
    override val toggleInfoBar: String = "信息栏"
    override val infoBarDefault: String = "就绪 · 双指轻点撤回 / 三指轻点重做"
    override val pianoUpperRow: String = "上排"
    override val pianoLowerRow: String = "下排"
    override val catShortcuts: String = "快捷键"
    override val settingsTouchGestures: String = "多指手势 / 修饰键"
    override val settingsKeyboardShortcuts: String = "键盘快捷键"
    override val gestureTwoFingerTap: String = "双指轻点"
    override val gestureThreeFingerTap: String = "三指轻点"
    override val gestureMultiFingerSwipe: String = "三指滑动"
    override val gestureActionName: (GestureAction) -> String = { a ->
        when (a) {
            GestureAction.NONE -> "无"
            GestureAction.UNDO -> "撤回"
            GestureAction.REDO -> "重做"
            GestureAction.PLAY_STOP -> "播放 / 停止"
            GestureAction.TOGGLE_RECORD -> "开始 / 停止录制"
            GestureAction.TOGGLE_PIANO -> "显隐钢琴键盘"
            GestureAction.TOGGLE_BOTTOM_DOCK -> "显隐底栏"
            GestureAction.TOGGLE_BROWSER -> "显隐资源库"
            GestureAction.TOGGLE_AI_ASSISTANT -> "显隐编曲助手"
        }
    }
    override val settingsRecordingSection: String = "录制与准备音"
    override val settingsPianoSustainMode: String = "延音踏板"
    override val sustainModeName: (PianoSustainMode) -> String = { m ->
        when (m) {
            PianoSustainMode.HOLD -> "按住"
            PianoSustainMode.TOGGLE -> "切换"
        }
    }
    override val settingsFloatingPianoSection: String = "浮层钢琴"
    override val settingsPianoAftertouchEnabled: String = "触后表情模式（锁定落指音高）"
    override val settingsPianoAftertouchDesc: String = "开启后按住琴键锁定音高，纵向滑动输出触后，横向抖动揉弦触发颤音；关闭则保持横向滑奏切音。"
    override val settingsPianoAftertouchYTarget: String = "Y 轴纵滑映射"
    override val pianoAftertouchYName: (PianoAftertouchYTarget) -> String = { t ->
        when (t) {
            PianoAftertouchYTarget.CHANNEL_PRESSURE -> "通道触后"
            PianoAftertouchYTarget.POLY_AFTERTOUCH -> "复音触后"
            PianoAftertouchYTarget.CC1_MODULATION -> "CC1 调制"
            PianoAftertouchYTarget.CC74_BRIGHTNESS -> "CC74 亮度"
            PianoAftertouchYTarget.OFF -> "关闭"
        }
    }
    override val settingsPianoAftertouchXTarget: String = "X 轴揉弦映射"
    override val pianoAftertouchXName: (PianoAftertouchXTarget) -> String = { t ->
        when (t) {
            PianoAftertouchXTarget.PITCH_BEND_VIBRATO -> "弯音揉弦"
            PianoAftertouchXTarget.CC1_VIBRATO -> "CC1 颤音"
            PianoAftertouchXTarget.OFF -> "关闭"
        }
    }
    override val settingsPianoVibratoRange: String = "X 轴颤音幅度"
    override val settingsPianoAftertouchSens: String = "Y 轴滑推灵敏度"
    override val settingsClipDoubleTap: String = "双击行为（片段/音轨/资源）"
    override val clipDoubleTapName: (ClipDoubleTapAction) -> String = { a ->
        when (a) {
            ClipDoubleTapAction.TOGGLE_SELECT -> "复选中"
            ClipDoubleTapAction.CONTEXT_MENU -> "二级菜单"
            ClipDoubleTapAction.OPEN_PIANO_ROLL -> "钢琴窗"
        }
    }
    override val aapBrowserTitle: (Int) -> String = { "AAP 插件 ($it)" }
    override val aapEmptyHint: String = "暂无外部 AAP 插件"
    override val aapRescan: String = "扫描"
    override val aapInstrument: String = "乐器"
    override val aapEffect: String = "效果器"
    override val settingsTitle: String = "设置"
    override val catGeneral: String = "常规"
    override val catAppearance: String = "主题"
    override val catTracks: String = "轨道"
    override val catAudio: String = "音频"
    override val catDevices: String = "设备"
    override val catPlugins: String = "插件"
    override val catAbout: String = "关于"
    override val settingsAnimationSpeed: String = "动画速度"
    override val animSpeedName: (AnimationSpeed) -> String = { sp ->
        when (sp) {
            AnimationSpeed.SLOW -> "柔和"
            AnimationSpeed.NORMAL -> "标准"
            AnimationSpeed.FAST -> "迅速"
            AnimationSpeed.OFF -> "无动画"
        }
    }
    override val aboutTagline: String = "为移动平板打造的桌面级数字音频工作站"
    override val aboutVersionLabel: String = "版本"
    override val aboutPackageLabel: String = "应用标识"
    override val aboutEngineLabel: String = "音频核心"
    override val aboutPluginSpecLabel: String = "插件标准"
    override val aboutCodecsLabel: String = "导出格式"
    override val aboutBuiltinAap: String = "内置波表合成器（已注册为 AAP 插件）"
    override val settingsSurfaceSkin: String = "主题"
    override val settingsAccentColor: String = "强调色"
    override val settingsUiScale: String = "界面缩放"
    override val settingsTrackColorMode: String = "新轨配色"
    override val settingsFixedColor: String = "固定色"
    override val settingsColorPalette: String = "色系"
    override val settingsSnapSensitivity: String = "吸附灵敏度"
    override val settingsWorkspaceLayout: String = "面板布局"
    override val layoutPresetBalanced: String = "标准"
    override val layoutPresetPianoFocus: String = "钢琴窗"
    override val layoutPresetSynthFocus: String = "音色"
    override val layoutReset: String = "重置"
    override val layoutShowPan: String = "声像滑条"
    override val layoutShowMeters: String = "电平表"
    override val settingsLanguage: String = "语言"
    override val settingsSampleRate: String = "采样率"
    override val settingsBurstSize: String = "Burst"
    override val settingsEstLatency: String = "延迟"
    override val settingsBufferProfile: String = "缓冲"
    override val bufferLow: String = "低延迟"
    override val bufferBalanced: String = "均衡"
    override val bufferSafe: String = "稳定"
    override val restartAudioEngine: String = "重启"
    override val settingsDefaultGrid: String = "默认网格"
    override val settingsTrackHeight: String = "音轨高度"
    override val settingsPlayheadFollow: String = "播放线视图跟随"
    override val playheadFollowName: (PlayheadFollowMode) -> String = { m ->
        when (m) {
            PlayheadFollowMode.PAGE_TURN -> "切换视图 (翻页)"
            PlayheadFollowMode.SMOOTH_FOLLOW -> "跟随视图 (平滑)"
            PlayheadFollowMode.OFF -> "关闭"
        }
    }
    override val heightMicro: String = "极窄总览条"
    override val heightCompact: String = "紧凑"
    override val heightStandard: String = "标准"
    override val heightLarge: String = "宽大"
    override val trackHeightModeName: (TrackHeightMode) -> String = { mode ->
        when (mode) {
            TrackHeightMode.MICRO -> "极窄总览条"
            TrackHeightMode.COMPACT -> "紧凑"
            TrackHeightMode.STANDARD -> "标准"
            TrackHeightMode.LARGE -> "宽大"
        }
    }
    override val settingsAuditionNotes: String = "编辑试听"
    override val settingsShowKeyNames: String = "琴键音名"
    override val settingsAapSection: String = "AAP 插件"
    override val settingsAapDiscovered: (Int) -> String = { "$it 个可用" }
    override val skinName: (SurfaceSkin) -> String = { skin ->
        when (skin) {
            SurfaceSkin.MORANDI_DARK -> "莫兰迪暗"
            SurfaceSkin.MORANDI_LIGHT -> "莫兰迪浅"
            SurfaceSkin.MONET_DARK -> "莫奈深色"
            SurfaceSkin.MONET_LIGHT -> "莫奈浅色"
            SurfaceSkin.MIDNIGHT_OBSIDIAN -> "曜石黑"
            SurfaceSkin.WARM_ANALOG -> "暖棕模拟"
            SurfaceSkin.WARM_PAPER -> "暖白纸感"
        }
    }
    override val accentName: (AccentPreset) -> String = { accent ->
        when (accent) {
            AccentPreset.MORANDI_BLUE -> "雾蓝"
            AccentPreset.MORANDI_SAGE -> "鼠尾草"
            AccentPreset.MORANDI_ROSE -> "烟粉"
            AccentPreset.IRIDESCENT_TEAL -> "青岚"
            AccentPreset.ABLETON_AMBER -> "琥珀"
            AccentPreset.CYBER_VIOLET -> "紫晶"
        }
    }
    override val trackColorModeName: (TrackColorMode) -> String = { mode ->
        when (mode) {
            TrackColorMode.FIXED -> "固定颜色"
            TrackColorMode.RANDOM_PALETTE -> "随机色系"
        }
    }
    override val trackColorPaletteName: (TrackColorPalette) -> String = { pal ->
        when (pal) {
            TrackColorPalette.MORANDI -> "莫兰迪"
            TrackColorPalette.VIVID_STUDIO -> "经典"
            TrackColorPalette.NORDIC_COOL -> "北欧冷调"
            TrackColorPalette.WARM_SUNSET -> "暖日落"
            TrackColorPalette.NEON_CYBER -> "霓虹"
        }
    }
    override val clipScaleNormalize: String = "MIDI 调式规范化"
    override val clipScaleNormalizedToast: (Int) -> String = { "已将 $it 个音符规范化至当前调式" }
    override val browserPreviewPlay: String = "试听"
    override val browserPreviewStop: String = "停止试听"
    override val browserRenameAudio: String = "重命名音频"
    override val browserDeleteSelected: (Int) -> String = { "删除 ($it)" }
    override val browserBatchAddTracks: (Int) -> String = { "建轨 ($it)" }
    override val homeExportProject: String = "导出"
    override val homeExportTitle: String = "导出作品"
    override val catAiCopilot: String = "模型服务"
    override val aiTitle: String = "Irides 编曲助手"
    override val aiSubtitle: String = "你的技术助手与编曲参谋"
    override val aiProviderLabel: String = "模型提供商"
    override val aiBaseUrlLabel: String = "API 地址 (Base URL)"
    override val aiApiKeyLabel: String = "API 密钥（按提供商独立保存于本机）"
    override val aiModelLabel: String = "模型列表"
    override val aiTempLabel: String = "创意自由度 (Temperature)"
    override val aiTestConn: String = "测试连接"
    override val aiTestingConn: String = "连接中..."
    override val aiTestSuccess: String = "连接成功"
    override val aiPrivacyNote: String = "自带密钥直连模式：每个提供商拥有独立的密钥、地址与模型列表，仅保存在本机。声音全部由本机原创 DSP 实时合成，每次改动均可透明预览与一键撤回。"
    override val aiNotConfiguredHint: String = "尚未配置可用模型，点击下方前往「设置 → 模型服务」填入 API 密钥或添加自定义中转站。"
    override val aiOpenSettingsBtn: String = "配置模型服务"
    override val aiPromptHint: String = "聊聊你的想法：工程诊断、混音建议、技术润色或局部参考..."
    override val aiSending: String = "正在分析与思考..."
    override val aiApplyPlan: String = "应用到工程"
    override val aiAppliedBadge: String = "已应用"
    override val aiUndoLast: String = "撤回"
    override val aiQuickHarmony: String = "和声续写"
    override val aiQuickMelody: String = "旋律灵感"
    override val aiQuickSynth: String = "合成器调音"
    override val aiQuickDrums: String = "鼓组编排"
    override val aiQuickVocalPolish: String = "人声MIDI润色"
    override val aiQuickAutomation: String = "扫频自动化"
    override val aiQuickAudit: String = "工程诊断"
    override val aiQuickMixAdvice: String = "混音与音色建议"
    override val aiQuickHarmonyReview: String = "和声与声部参谋"
    override val aiQuickTechPolish: String = "技术润色"
    override val aiQuickSketchRef: String = "局部动机参考"
    override val aiAutonomyBanner: String = "艺术创作的主角永远是你。AI 仅作技术辅助与灵感参考——请保留最终审美主权，带着怀疑审视每条建议，不盲从 AI，坚持原创与艺术操守。"
    override val aiAutonomyFooter: String = "AI 仅供技术辅助与参考 · 请主导审美决策，不盲从 AI，坚持艺术操守"
    override val aiLiveContextTitle: String = "实时工程上下文（AI 可见）"
    override val aiWelcomePillarAuditTitle: String = "观察诊断工程"
    override val aiWelcomePillarAuditDesc: String = "读取当前轨道、和声与混音状态，提供客观分析"
    override val aiWelcomePillarTechTitle: String = "解决技术细节"
    override val aiWelcomePillarTechDesc: String = "精准润色音符、参数与工程结构，省去繁琐重复"
    override val aiWelcomePillarRefTitle: String = "提供可改参考"
    override val aiWelcomePillarRefDesc: String = "按需草拟局部参考动机，随时试听、改写或一键回退"
    override val aiProposedStepsLabel: (Int) -> String = { "拟执行步骤 ($it)" }
    override val aiAdvisoryOnlyBadge: String = "仅分析建议 · 未改动工程"
    override val aiAppliedToast: (String) -> String = { "已应用编曲方案：$it" }
    override val aboutChangelogTitle: String = "更新日志"
    override val modelsAddProvider: String = "添加模型提供商"
    override val modelsAddCatalog: String = "内置提供商"
    override val modelsAddCustom: String = "自定义 API / 中转站"
    override val modelsProtocolLabel: String = "API 协议"
    override val modelsDisplayNameLabel: String = "提供商名称"
    override val modelsFetchModels: String = "拉取可用模型"
    override val modelsFetching: String = "正在拉取..."
    override val modelsAddModelHint: String = "手动输入模型 ID，例如 deepseek-chat"
    override val modelsConfiguredTag: String = "已配置"
    override val modelsMissingKeyTag: String = "未填密钥"
    override val modelsEndpointPreview: String = "实际请求地址"
    override val modelsSelectModel: String = "选择可用模型"
    override val modelsSearchHint: String = "搜索模型 ID..."
    override val modelsApplySelection: String = "更新模型列表"
    override val modelsCreateProvider: String = "创建提供商"
    override val modelsDeleteProvider: String = "删除"
    override val modelsCatalogExhausted: String = "内置目录中的提供商均已添加。"
    override val modelsPickerTitle: String = "切换当前模型"
    override val iridesThinkingLabel: String = "思考过程"
    override val iridesRegenerate: String = "重新生成"
    override val iridesRevertChange: String = "回退改动"
    override val iridesReapplyChange: String = "重新应用"
    override val iridesSwitchAndApply: String = "切换并应用"
    override val iridesStopGen: String = "停止"
    override val iridesBalanceRefresh: String = "余额"
    override val iridesSessionCost: String = "本次"
    override val iridesModeEconomy: String = "省流"
    override val iridesModeBalanced: String = "均衡"
    override val iridesModeDeep: String = "深度"
    override val iridesRevertedToast: (String) -> String = { "已回退改动：$it" }
    override val iridesAutoNameToggle: String = "工程自动命名（分析乐曲自动起名）"
    override val iridesAudioInputToggle: String = "多模态音频输入（让支持的模型直接听音频）"
    override val iridesAudioPill: String = "听音频"
    override val iridesAudioAttached: (String) -> String = { "已附带音频 $it" }
    override val iridesCopyError: String = "复制报错"
    override val aboutDiagLogsTitle: String = "诊断与崩溃日志"
    override val aboutDiagLogsEmpty: String = "暂无崩溃或接口报错日志。"
    override val aboutDiagCopy: String = "复制日志"
    override val aboutDiagShare: String = "导出 .log"
    override val aboutDiagClear: String = "清空"
    override val aboutDiagCopied: String = "已复制诊断日志到剪贴板"
    override val iridesAttachFile: String = "附件(乐谱/MIDI/音频)"
    override val iridesAuditionPatch: String = "试听当前音色"
    override val iridesVoiceInput: String = "语音输入"
    override val iridesVoiceDictate: String = "说话转文字"
    override val iridesVoiceHum: String = "哼唱/录音"
    override val iridesVoiceListening: String = "正在听写，请说话..."
    override val iridesVoiceHumRecording: String = "正在哼唱录音..."
    override val iridesVoiceNoSpeech: String = "设备未检测到系统语音识别服务，请使用「哼唱/录音」模式"
    override val iridesPatchAuditionAdded: (String) -> String = { "已附带「$it」音色试听" }
    override val newVocalTrack: String = "新建歌声音轨"
    override val menuMidiToVocal: String = "MIDI 转歌声（新建歌声轨）"
    override val menuAudioToVocal: String = "音频转歌声（新建歌声轨）"
    override val menuVocalToAudio: String = "歌声渲染音频（新建音轨）"
    override val menuVocalToMidi: String = "歌声导出 MIDI（新建乐器轨）"
    override val pianoRollVocalWavePitch: String = "波形+音高"
    override val pianoRollChordGenerator: String = "和弦/节奏"
    override val settingsClipNotePreviewColor: String = "片段音符预览颜色"
    override val clipNotePreviewColorModeName: (ClipNotePreviewColorMode) -> String = {
        when (it) {
            ClipNotePreviewColorMode.FOLLOW_CLIP -> "跟随片段色"
            ClipNotePreviewColorMode.WHITE -> "纯白高对比"
        }
    }
    override val settingsPianoRollVocalWaveform: String = "钢琴窗显示歌声波形与音高线"
    override val settingsVocalCacheTitle: String = "歌声渲染磁盘缓存"
    override val settingsVocalCacheEmpty: String = "暂无磁盘缓存"
    override val settingsVocalCacheClear: String = "清空缓存"
    override val settingsAudioToVocalSection: String = "音频转歌声（Audio → Vocal）"
    override val settingsAudioToVocalExtractExpr: String = "自动提取演唱表情（弯音 / 强弱 / 气声）"
    override val settingsAudioToVocalAutoLyrics: String = "尝试 AI 自动识别歌词（需支持音频的模型）"
    override val settingsAudioToVocalSplitClips: String = "音频转歌声自动按停顿拆分为多片段"
    override val settingsRemoteVocalTitle: String = "远程电脑歌声渲染（IridesStudioLink）"
    override val settingsRemoteVocalDesc: String = "在电脑运行 IridesStudioLink 服务端，通过局域网或 USB-C 将 DiffSinger 歌声推理卸载至电脑端极速渲染；断线时自动回退本机推理。"
    override val settingsRemoteVocalEnable: String = "优先使用远程电脑渲染歌声"
    override val settingsRemoteVocalHostHint: String = "电脑 IP（如 192.168.1.8 或 127.0.0.1）"
    override val settingsRemoteVocalTest: String = "测试连接"
    override val settingsAiGeneratorCardTitle: String = "低 Token 音乐生成工具"
    override val settingsAiGeneratorToolsToggle: String = "启用本地和弦 / 贝斯 / 鼓组生成器工具（大幅节省 Token）"
    override val settingsAiGeneratorToolsDesc: String = "开启后，Irides 编曲助手可通过精简参数调用本地乐理与节奏生成引擎，避免输出海量逐音符 JSON，更快更省费用。"
    override val settingsThemeLivePreview: String = "实时主题预览"
    override val settingsThemeLightBadge: String = "浅色"
    override val settingsThemeDarkBadge: String = "深色"
    override val settingsMonetTitle: String = "Android 莫奈动态取色"
    override val settingsMonetDesc: String = "从系统壁纸实时提取 Material You 配色，叠加至当前皮肤强调色或启用莫奈壁纸皮肤。"
    override val settingsMonetActiveBadge: String = "莫奈已激活"
    override val settingsMonetUnavailableNote: String = "当前设备系统低于 Android 12，将自动使用莫兰迪调和配色。"
    override val settingsMonetWallpaperSwatches: String = "壁纸实时色板"
    override val settingsCustomAccentTitle: String = "自由自定义强调色"
    override val settingsCustomAccentReset: String = "恢复预设"
    override val settingsCustomAccentActive: String = "自定义"
    override val settingsThemeTuningTitle: String = "高级风格微调"
    override val settingsGlassOpacity: String = "液态玻璃通透度"
    override val settingsGlassGlow: String = "液态玻璃发光"
    override val settingsCornerRoundness: String = "界面圆角风格"
    override val settingsSurfaceContrast: String = "边框与层次对比"
    override val settingsPrimaryAccentTitle: String = "主强调色"
    override val settingsSecondaryAccentTitle: String = "辅助强调色"
    override val settingsSecondaryAccentAuto: String = "自动和谐派生"
    override val settingsOpenColorPicker: String = "自由拾色"
    override val settingsCloseColorPicker: String = "收起色盘"
    override val settingsSurfaceToneTitle: String = "界面基底自由调色"
    override val settingsSurfaceToneReset: String = "重置色调微调"
    override val settingsSurfaceTintHue: String = "界面基底色相"
    override val settingsSurfaceTintFollowSkin: String = "跟随皮肤原色"
    override val settingsSurfaceTintRestoreSkin: String = "还原皮肤原色"
    override val settingsSurfaceTintStrength: String = "着色强度"
    override val settingsSurfaceWarmth: String = "冷暖色温"
    override val settingsSurfaceWarmthCool: String = "冷调北欧"
    override val settingsSurfaceWarmthNeutral: String = "中性"
    override val settingsSurfaceWarmthWarm: String = "暖调模拟"
    override val settingsSurfaceBrightness: String = "基底明暗"
    override val settingsAccentSaturation: String = "强调色饱和度"
    override val settingsAccentSatMuted: String = "柔和莫兰迪"
    override val settingsAccentSatStandard: String = "工作室标准"
    override val settingsAccentSatVivid: String = "鲜明现代"
    override val settingsDensityPresetsTitle: String = "界面紧凑度预设"
    override val settingsDensityCompact: String = "紧凑"
    override val settingsDensityStandard: String = "标准"
    override val settingsDensityRelaxed: String = "宽松"
    override val settingsDensityCompactHint: String = "手机 / 高频编曲推荐"
    override val settingsFixedColorPickerToggle: String = "自由选色"
    override val settingsPreviewSemanticLabels: String = "语义色板"
    override val settingsCustomTrackHeight: String = "自定义音轨高度"
    override val settingsTrackHeightMicroHint: String = "≤ 38 dp 时自动切换为单行极窄总览条（适合大型多轨编排）"
    override val settingsMaxProjectSnapshots: String = "历史快照保存上限"
    override val settingsMaxProjectSnapshotsDesc: String = "控制每个工程保留的持久化历史快照数量上限（5–100 个）"
    override val settingsSnapshotCountValue: (Int) -> String = { "$it 个" }
    override val settingsGroupPrefs: String = "基础偏好"
    override val settingsGroupAudioExt: String = "音频与扩展"
    override val settingsGroupAiInfo: String = "智能与信息"
    override val settingsUsbDirectConnect: String = "USB-C 有线直连"
    override val settingsUsbDirectTip: String = "电脑端 IridesStudioLink 网页点「一键 USB-C 直连」后点击即可低延迟直连"
    override val aboutOpenSourceCredits: String = "开源致谢"
    override val aboutOpenSourceCreditsTitle: String = "开源原工程与协议致谢"
    override val settingsTrackDoubleTap: String = "音轨标签双击"
    override val settingsPluginDoubleTap: String = "插件与音色双击"
    override val pluginNoteEdit: String = "编辑备注"
    override val pluginNoteTitle: String = "音色 / 插件备注"
    override val pluginNotePlaceholder: String = "写下音色感受、风格或适用场景（AI 选音色时也会参考）…"
    override val pluginNoteClear: String = "清空备注"
    override val pluginNoteSave: String = "保存备注"
    override val aiVoicebankSelectLabel: String = "AI 声库"
    override val aiVoicebankAuto: String = "自动优先已下载"
    override val settingsNewClipLoopDefault: String = "新建片段默认开启循环"
    override val settingsShowLyricsOnMidiClips: String = "在 MIDI 片段上显示歌词"
    override val settingsAutoPauseAfterLastClip: String = "无循环播完末尾片段自动暂停"
    override val menuCut: String = "剪切"
    override val menuCopy: String = "复制"
    override val menuPaste: String = "粘贴"
    override val menuPasteHere: String = "粘贴片段到此处"
    override val cpuLoadLabel: String = "CPU"
    override val quantizeButton: String = "量化"
    override val quantizeTitle: String = "MIDI 音符量化"
    override val quantizeGrid: String = "量化网格"
    override val quantizeStrength: String = "吸附强度"
    override val quantizeSwing: String = "摇摆 (Swing)"
    override val quantizeDurationToggle: String = "同时量化时值"
    override val quantizeApply: String = "应用量化"
    override val quantizeAppliedToast: (Int, String) -> String = { n, g -> "已按 $g 量化 $n 个音符" }
    override val fadeInLabel: String = "淡入"
    override val fadeOutLabel: String = "淡出"
    override val menuResetFades: String = "清除淡入淡出"
    override val recoveryDialogTitle: String = "发现未正常关闭的工程"
    override val recoveryDialogBody: (String) -> String = { name -> "检测到上次会话（$name）异常中断，已为您自动保存最新编辑快照。是否立即恢复？" }
    override val recoveryRestoreAction: String = "恢复上次编辑"
    override val recoveryDiscardAction: String = "放弃恢复"
    override val fileCollectAll: String = "归集所有音频 (Collect All)"
    override val fileCollectAllDone: (Int) -> String = { n -> "已归集 $n 个音频文件至工程 samples/" }
    override val fileExportPackage: String = "导出工程包 (.irsp)"
    override val settingsStorageTitle: String = "工程与资源存储位置"
    override val settingsStorageCurrent: String = "当前目录"
    override val settingsStorageDefaultDesc: String = "应用内部安全目录（默认）"
    override val settingsStorageChooseFolder: String = "选择外部目录 / SD 卡"
    override val settingsStorageResetDefault: String = "恢复默认目录"
    override val settingsStorageTip: String = "推荐使用 Documents/IridesWave 或外置 SD 卡目录保存工程镜像；缓存与日志保留在高速内部存储。"
    override val browserPluginFilterAll: String = "全部"
    override val browserPluginFilterClap: String = "CLAP"
    override val browserPluginFilterAap: String = "AAP"
    override val browserPluginFilterPc: String = "PC 桥接"
    override val settingsPluginsGroupLocal: String = "本机插件 (CLAP / AAP)"
    override val settingsPluginsGroupStudioLink: String = "PC 伴侣 IridesStudioLink (桥接与远端歌声)"
    override val settingsPluginsGroupVocal: String = "本地歌声合成引擎 (OpenUtau / DiffSinger)"
    override val exportToFileAction: String = "导出到文件"
    override val exportAudioParamsTitle: String = "音频参数"
    override val exportSampleRateLabel: String = "采样率"
    override val exportBitDepthLabel: String = "位深"
    override val exportBitrateLabel: String = "比特率"
    override val exportM4aCodecLabel: String = "编码器"
    override val exportMetadataTitle: String = "音频元数据 (UTF-8)"
    override val exportMetaTitleField: String = "标题"
    override val exportMetaArtistField: String = "艺术家"
    override val exportMetaAlbumField: String = "专辑"
    override val exportMetaYearField: String = "年份"
    override val exportMetaGenreField: String = "流派"
    override val exportMetaBpmField: String = "BPM"
    override val exportMetaCopyrightField: String = "版权信息"
    override val exportMetaCommentField: String = "备注"
    override val projectStructureTitle: String = "当前工程文件结构"
    override val projectStructureExternalWarning: (Int) -> String = { n -> "有 $n 个音频仍引用自公共库，建议点击归集" }
    override val projectStructureSelfContained: String = "所有音频已归集在工程 samples/ 内"
    override val settingsStartupStudioTitle: String = "启动行为与工程包"
    override val settingsStartupStudioToggle: String = "启动时直接进入创作室（恢复上次工程）"
    override val settingsIrspIncludeSnapshots: String = "导出 .irsp 工程包时包含历史快照"
    override val settingsDefaultExportMetaTitle: String = "默认导出元数据"
    override val libraryTitle: String = "资源库"
    override val libraryFavoritesFilter: String = "仅看收藏"
    override val libraryChangeColor: String = "自定义颜色"
    override val libraryNewFolder: String = "新建文件夹"
    override val libraryMoveToFolder: String = "移至文件夹"
    override val libraryAllItems: String = "全部"
    override val clipMissingMediaBadge: String = "素材丢失"
    override val menuClearAllBrokenClips: String = "清除所有失效的 clip"
    override val clearedBrokenClipsToast: (Int) -> String = { n -> "已清除 $n 个失效的音频片段" }
    override val unsavedSaveSwitch: String = "保存并切换"
    override val unsavedDiscardSwitch: String = "不保存切换"
    override val recoveryLoadingTitle: String = "正在恢复未保存工程…"
    override val settingsPluginsGroupRecognition: String = "本地音频 / 歌声与歌词识别引擎"
    override val betaBadge: String = "BETA"
    override val settingsAapAutoEmbedGui: String = "机架内自动内嵌 AAP 原生界面"
    override val settingsAapFreeWindowOutsideTouch: String = "AAP 自由窗口不阻止外部交互"
    override val settingsDefaultVocalVoicebank: String = "默认声库（新建音轨与 AI 编曲助手）"
    override val settingsDefaultVocalAuto: String = "自动（优先已安装 DiffSinger）"
    override val settingsTrackLimitSection: String = "音轨数量上限与性能保护"
    override val settingsUnlimitedTrackLimit: String = "关闭音轨数量限制（无限制）"
    override val settingsTrackLimitReachedToast: (Int) -> String = { cap ->
        "已达本机推荐音轨上限（$cap 轨），可在「设置 → 音轨」中关闭限制"
    }
    override val mixerAddGroup: String = "＋ 编组"
    override val mixerAddReturn: String = "＋ 返回"
    override val mixerKindGroup: String = "编组"
    override val mixerKindReturn: String = "返回"
    override val mixerKindMaster: String = "主"
    override val mixerMaster: String = "主输出"
    override val mixerUnity: String = "0 dB"
    override val mixerFaderGain: String = "推子增益"
    override val mixerAddInsert: String = "＋ 插入效果"
    override val mixerAddSend: String = "＋ 发送"
    override val mixerAddDetector: String = "＋ 侧链"
    override val mixerInserts: String = "插入效果"
    override val mixerFixedDevices: String = "乐器与插件"
    override val mixerSends: String = "发送"
    override val mixerSidechain: String = "侧链检测"
    override val mixerTrim: String = "输入增益"
    override val mixerName: String = "名称"
    override val mixerPre: String = "推子前"
    override val mixerPost: String = "推子后"
    override val mixerBypass: String = "旁通"
    override val mixerEnable: String = "启用"
    override val mixerMoveUp: String = "上移"
    override val mixerRemove: String = "移除"
    override val mixerRemoveBus: String = "删除总线"
    override val mixerClearSolo: String = "清除独奏"
    override val mixerNoChannels: String = "暂无通道"
    override val mixerNoTarget: String = "没有可用的目标"
    override val mixerTagMidi: String = "MIDI"
    override val mixerTagAudio: String = "音频"
    override val mixerTagVocal: String = "人声"
    override val mixerOutput: String = "输出"
    override val mixerSendLevel: String = "发送量"
    override val mixerSendPan: String = "发送声像"
    override val mixerPan: String = "声像"
    override val mixerParams: String = "参数"
    override val mixerSidechainDrives: String = "侧链：驱动本通道压缩器"
    override val mixerSectionChannel: String = "通道"
    override val mixerSectionRouting: String = "路由与发送"
    override val mixerSectionSidechain: String = "侧链"
    override val mixerSectionDanger: String = "危险操作"
    override val mixerDone: String = "完成"
    override val mixerEmptyList: String = "还没有内容"
    override val mixerListen: String = "试听"
    override val mixerScCurve: String = "压缩传递曲线"
    override val mixerScHistory: String = "增益衰减历史"
    override val mixerScListenHint: String = "试听只送入检测通路，不会混进这条总线的声音"
    override val settingsBackdropTitle: String = "工作区背景"
    override val settingsBackdropDesc: String = "全屏贯通的液态玻璃底层背景，可选纯净实底、质感预设、双色渐变或自定义图片"
    override val settingsBackdropColor1: String = "起始色"
    override val settingsBackdropColor2: String = "结束色"
    override val settingsBackdropPickImage: String = "选择背景图片"
    override val settingsBackdropClearImage: String = "清除图片"
    override val settingsBackdropDim: String = "背景柔化暗度"
    override val settingsBackdropImageEmpty: String = "尚未选择自定义图片"
    override val settingsBackdropBlur: String = "背景模糊度"
    override val settingsBackdropSaturation: String = "背景饱和度"
    override val settingsBackdropScale: String = "背景缩放"
    override val settingsPaneGlassOpacity: String = "窗口内背景不透明度"
    override val settingsPaneGlassBlur: String = "窗口内背景模糊度"
    override val settingsAtmospherePresets: String = "一键质感套装"
    override val settingsAtmosphereMatte: String = "精密哑光"
    override val settingsAtmosphereLiquid: String = "琉璃液态"
    override val settingsAtmosphereSharp: String = "锐利晶格"
    override val settingsAtmosphereWallpaper: String = "壁纸通透"
    override fun backdropPresetName(preset: WorkspaceBackdropPreset): String = when (preset) {
        WorkspaceBackdropPreset.NONE -> "纯净实底"
        WorkspaceBackdropPreset.AURORA_SOFT -> "柔和极光"
        WorkspaceBackdropPreset.STUDIO_MESH -> "声学微栅"
        WorkspaceBackdropPreset.MIDNIGHT_SILK -> "静谧深海"
        WorkspaceBackdropPreset.WARM_DUSK -> "暖调余晖"
        WorkspaceBackdropPreset.CUSTOM_GRADIENT -> "双色渐变"
        WorkspaceBackdropPreset.CUSTOM_IMAGE -> "自定义图片"
    }
    override val toolbarGridSnapMenu: String = "磁吸精度"
    override val toolbarZoomViewMenu: String = "视图与缩放"
    override val toolbarEditActionsMenu: String = "编辑与剪贴板"
    override val toolbarMoreToolsMenu: String = "更多工具"
}

object EnStrings : AppStrings {
    override val appName: String = "IridesWave"
    override val homeMyProjects: String = "Projects"
    override val homeAllProjects: String = "All"
    override val homeNewFolder: String = "New Folder"
    override val homeFolderNameHint: String = "Folder name"
    override val homeSelect: String = "Select"
    override val homeDone: String = "Done"
    override val homeSelectAll: String = "All"
    override val homeMoveToFolder: String = "Move to Folder"
    override val homeMoveOutFolder: String = "Remove from Folder"
    override val homeDragOutToRemove: String = "Release to remove from folder"
    override val homeFolderEmpty: String = "Empty folder"
    override val homeFolderCount: (Int) -> String = { "$it items" }
    override val homeQuickStart: String = "New"
    override val homeSearchHint: String = "Search"
    override val homeNewBlank: String = "Blank"
    override val homeTemplateDemo: String = "Electronic"
    override val homeTemplateAmbient: String = "Ambient"
    override val homeTracksClips: (Int, Int) -> String = { t, c -> "$t tracks · $c clips" }
    override val homeOpen: String = "Open"
    override val homeEmptySearch: String = "No results"
    override val homeRenameProject: String = "Rename"
    override val backToHome: String = "Projects"
    override val resourceBrowser: String = "Library"
    override val browserSearchHint: String = "Search tab"
    override val browserCategoryName: (ResourceCategory) -> String = { cat ->
        when (cat) {
            ResourceCategory.PROJECTS -> "Projects"
            ResourceCategory.INSTRUMENTS -> "Synths"
            ResourceCategory.EFFECTS -> "FX"
            ResourceCategory.AAP_PLUGINS -> "Plugins"
            ResourceCategory.AUDIO_SAMPLES -> "Audio"
        }
    }
    override val browserEmptyCategory: String = "Empty"
    override val fileMenu: String = "File"
    override val historyTitle: String = "History"
    override val settingsMaxUndoSteps: String = "Max Undo Steps"
    override val settingsAutoSave: String = "Auto-Save"
    override val settingsAutoSaveEnable: String = "Auto-Save Project Periodically"
    override val settingsAutoSaveInterval: String = "Save Interval"
    override val autoSavedHint: (String) -> String = { "Auto-saved ($it)" }
    override val newMidiTrack: String = "New MIDI Track"
    override val newAudioTrack: String = "New Audio Track"
    override val newGroupTrack: String = "New Track Group"
    override val menuAssignGroup: String = "Move to Group"
    override val menuRemoveFromGroup: String = "Remove from Group"
    override val browserGroupAll: String = "All Groups"
    override val browserNewGroup: String = "New Group"
    override val browserApplyToTrack: String = "Load on Selected Track"
    override val browserCreateTrackWith: String = "New Track with Item"
    override val browserAssignGroup: String = "Assign to Group"
    override val fxFilterTitle: String = "Studio Filter"
    override val fxReverbTitle: String = "Hall Reverb"
    override val fxDelayTitle: String = "Stereo Delay"
    override val groupBusBadge: String = "Group Bus · Applied to all member tracks"
    override val undo: String = "Undo"
    override val redo: String = "Redo"
    override val metronome: String = "Click"
    override val loop: String = "Loop"
    override val record: String = "Record"
    override val recordingLiveTag: String = "REC"
    override val midiInputReady: (Int) -> String = { "$it connected" }
    override val midiNoDevices: String = "None"
    override val midiSectionTitle: String = "MIDI Input"
    override val midiRescan: String = "Refresh"
    override val aapPlugins: String = "Plugins"
    override val keyboard: String = "Piano"
    override val settings: String = "Settings"
    override val play: String = "Play"
    override val stop: String = "Stop"
    override val returnToStart: String = "Start"
    override val toggleBottomDock: String = "Dock"
    override val exportTitle: String = "Export & File"
    override val exportFormatProject: String = "Project"
    override val exportFormatAudio: String = "Audio"
    override val exportFormatMidi: String = "MIDI"
    override val exportSaveAction: String = "Save"
    override val menuSplitClipAtPlayhead: String = "Split at Playhead"
    override val splitClipOutsideHint: String = "Move playhead inside the clip to split"
    override val exportRangeFull: String = "Full Song"
    override val exportRangeSelection: String = "Selected Range"
    override val exportStartBar: String = "Start Bar"
    override val exportEndBar: String = "End Bar"
    override val exportSyncFromTimeline: String = "Use Timeline Loop"
    override val exportApplyToTimeline: String = "Sync to Timeline"
    override val rulerSetRangeStart: (Int) -> String = { "Set Loop / Range Start (Bar $it)" }
    override val rulerSetRangeEnd: (Int) -> String = { "Set Loop / Range End (Bar $it)" }
    override val rulerSelect4Bars: (Int, Int) -> String = { a, b -> "Select 4 Bars (Bar $a–$b)" }
    override val rulerSelectFullSong: String = "Select Full Song Range"
    override val exportShareAction: String = "Share"
    override val creativeLogTitle: String = "Creative Log"
    override val logWorkTime: String = "Work Time"
    override val logEdits: String = "Edits"
    override val fileNewProject: String = "New"
    override val fileSave: String = "Save Local"
    override val fileLoadDemo: String = "Demo"
    override val fileImportAudio: String = "Import Audio"
    override val fileImportProject: String = "Import .irides"
    override val fileSavedList: String = "Saved"
    override val fileNoSavedProjects: String = "Empty"
    override val fileSavedToast: (String) -> String = { "Saved $it" }
    override val exportDoneToast: (String) -> String = { "Exported $it" }
    override val importDoneToast: (String) -> String = { "Imported $it" }
    override val recordSavedToast: (Int) -> String = { "+$it notes" }
    override val resourceAppliedToast: (String, String) -> String = { res, trk -> "$res → $trk" }
    override val renderingBusy: String = "Processing…"
    override val fileProjectNameHint: String = "Name"
    override val unsavedTitle: String = "Save changes?"
    override val unsavedSaveExit: String = "Save & Exit"
    override val unsavedDiscardExit: String = "Discard"
    override val confirm: String = "OK"
    override val cancel: String = "Cancel"
    override val close: String = "Close"
    override val numericBpmTitle: String = "BPM"
    override val numericLevelTitle: String = "Level (dB)"
    override val numericPanTitle: String = "Pan (-50..50)"
    override val numericMasterTitle: String = "Master (dB)"
    override val menuRename: String = "Rename"
    override val menuDuplicate: String = "Duplicate"
    override val menuDelete: String = "Delete"
    override val menuAddClip: String = "New Clip"
    override val menuExportTrack: String = "Export Track"
    override val exportTrackTitle: (String) -> String = { "Export Track · $it" }
    override val menuResetMixer: String = "Reset Mix"
    override val menuOpenPianoRoll: String = "Piano Roll"
    override val menuClipLength: String = "Length"
    override val menuMergeClips: String = "Merge Clips"
    override val menuDeactivateClip: String = "Disable"
    override val menuActivateClip: String = "Enable"
    override val menuSelectedCount: (Int) -> String = { "$it selected" }
    override val renameTrackTitle: String = "Rename Track"
    override val renameClipTitle: String = "Rename Clip"
    override val newTrackPrefix: String = "Track"
    override val tabDeviceChain: String = "Device"
    override val tabPianoRoll: String = "Piano Roll"
    override val tabAudioClip: String = "Audio Clip"
    override val audioClipNoClip: String = "No audio clip on this track"
    override val audioStartOffset: String = "Start Offset"
    override val audioDuration: String = "Duration"
    override val audioResetTrim: String = "Reset Full Length"
    override val menuEditAudioClip: String = "Edit Audio Clip"
    override val incompatibleTrackHint: String = "Audio and MIDI tracks are independent"
    override val applyingAudioChanges: String = "Applying audio changes…"
    override val micPermissionDenied: String = "Microphone permission required to record audio"
    override val metronomeSettingsTitle: String = "Metronome & Count-In"
    override val dropCreateAudioTrackHint: String = "+ Drop to create Audio Track"
    override val dropCreateNewTrackHint: String = "+ Drop here to create New Track"
    override val deviceDropHint: String = "Drop to add to Device Chain"
    override val deviceDragReorderHint: String = "Hold FX header to drag & reorder"
    override val deviceBypass: String = "Bypassed"
    override val deviceActive: String = "Active"
    override val deviceBatchSelected: (Int) -> String = { "$it devices selected" }
    override val menuMixExportTracks: String = "Mix & Export Selected"
    override val menuBatchMuteTracks: String = "Toggle Mute Selected"
    override val menuDeleteSelectedTracks: String = "Delete Selected Tracks"
    override val settingsWaveformStyle: String = "IridesWave Waveform Style"
    override val settingsWaveformDetail: String = "Waveform Detail"
    override val waveformStyleName: (WaveformStyle) -> String = { ws ->
        when (ws) {
            WaveformStyle.IRIDES_GLOW -> "Irides Glow"
            WaveformStyle.CLASSIC_FILL -> "Classic Fill"
            WaveformStyle.BARS -> "Pulse Bars"
            WaveformStyle.HOLLOW_LINE -> "Luminous Line"
        }
    }
    override val waveformDetailName: (WaveformDetail) -> String = { wd ->
        when (wd) {
            WaveformDetail.LOW -> "Low"
            WaveformDetail.MEDIUM -> "Medium"
            WaveformDetail.HIGH -> "High"
            WaveformDetail.ULTRA -> "Ultra"
        }
    }
    override val pianoScaleToggle: String = "Scale"
    override val pianoScaleSnap: String = "Auto Snap"
    override val gestureFourFingerSwipe: String = "Four-Finger Swipe"
    override val audioOutputDevice: String = "Audio Output Device"
    override val audioInputDevice: String = "Audio Input Device"
    override val audioInputChannel: String = "Input Channel"
    override val audioRecordMonitor: String = "Live Input Monitoring"
    override val audioRecordMonitorDesc: String = "Play back live microphone input to output while recording audio (use headphones to avoid feedback)"
    override val settingsDefaultBlankTrackType: String = "Default New Project Track"
    override val settingsDefaultBlankTrackTypeDesc: String = "Track type created automatically for new blank projects"
    override val blankTrackTypeName: (TrackType) -> String = { tt ->
        when (tt) {
            TrackType.MIDI -> "MIDI Track"
            TrackType.AUDIO -> "Audio Track"
            TrackType.VOCAL -> "Vocal Track"
            TrackType.GROUP -> "Group Track"
        }
    }
    override val settingsScreenOrientation: String = "Default Screen Orientation"
    override val settingsScreenOrientationDesc: String = "Choose Auto, Landscape, or Portrait; Landscape extends tracks into the right cutout area"
    override val screenOrientationName: (AppScreenOrientation) -> String = { o ->
        when (o) {
            AppScreenOrientation.AUTO -> "Auto"
            AppScreenOrientation.LANDSCAPE -> "Landscape"
            AppScreenOrientation.PORTRAIT -> "Portrait"
        }
    }
    override val settingsWorkspaceSection: String = "Workspace"
    override val settingsDockingWorkspace: String = "Free Docking Workspace"
    override val settingsDockingWorkspaceDesc: String = "Drag panel tabs onto another window's tab bar to dock & reorder, drop onto a window gutter to open a split pane, or drop onto empty space to detach into a floating window. The layout is saved automatically. Turn this off to return to the classic fixed layout."
    override val settingsDockingWorkspaceFallbackHint: String = "Note: small screens and phones automatically fall back to the classic fixed layout for usability."
    override val settingsRackLayoutOrientation: String = "Device Rack Layout"
    override val settingsRackLayoutOrientationDesc: String = "Auto mode switches between horizontal and vertical rack layout based on panel aspect ratio"
    override val rackLayoutOrientationName: (RackLayoutOrientation) -> String = { o ->
        when (o) {
            RackLayoutOrientation.AUTO -> "Auto"
            RackLayoutOrientation.HORIZONTAL -> "Horizontal"
            RackLayoutOrientation.VERTICAL -> "Vertical"
        }
    }
    override val settingsDockLayoutPresets: String = "Layout Presets"
    override val settingsDockSavePreset: String = "Save Current Layout"
    override val settingsDockResetLayout: String = "Reset to Default"
    override val settingsDockPresetLoad: String = "Load"
    override val settingsDockPresetDelete: String = "Delete"
    override val dockPanelTitle: (DockPanelId) -> String = { id ->
        when (id) {
            DockPanelId.LIBRARY -> "Library"
            DockPanelId.MIXER -> "Mixer"
            DockPanelId.ARRANGEMENT -> "Arrangement"
            DockPanelId.DEVICE_RACK -> "Device Rack"
            DockPanelId.PIANO_ROLL -> "Piano Roll"
            DockPanelId.BOTTOM_DOCK -> "Device Rack / Piano Roll"
            DockPanelId.AI_ASSISTANT -> "Irides Assistant"
        }
    }
    override val dockPanelNoTrackHint: String = "Select a track to show the bottom panel"
    override val dockWorkspacePanelsMenu: String = "Workspace Panels"
    override val audioSystemDefault: String = "System Default"
    override val audioRefreshDevices: String = "Refresh"
    override val audioChannelModeName: (AudioInputChannelMode) -> String = { m ->
        when (m) {
            AudioInputChannelMode.MONO_SUM -> "Mono Mix"
            AudioInputChannelMode.LEFT_ONLY -> "Ch 1 (L)"
            AudioInputChannelMode.RIGHT_ONLY -> "Ch 2 (R)"
            AudioInputChannelMode.STEREO -> "Stereo 1+2"
        }
    }
    override val midiInputDevice: String = "MIDI Input Device"
    override val midiInputChannel: String = "MIDI Channel"
    override val midiAllDevices: String = "All MIDI Devices"
    override val midiAllChannels: String = "All (Omni)"
    override val recordDualSavedToast: (Int) -> String = { "Saved Mic Audio + $it MIDI notes" }
    override val instPianoTitle: String = "Grand Piano"
    override val instDrumsTitle: String = "Studio Drum Kit"
    override val instOrchestraTitle: String = "Symphonic Orchestra"
    override val instFmTitle: String = "FM Bass & Lead"
    override val instPadTitle: String = "Choir & Pad"
    override val instGuitarTitle: String = "Guitar & Pluck"
    override val instKeysTitle: String = "Vintage Keys & Organ"
    override val instWorldTitle: String = "World & Folk"
    override val instSub808Title: String = "808 & Sub Bass"
    override val pianoPresetNames: List<String> = listOf("Grand", "Felt", "Rhodes", "Crystal", "Stage")
    override val drumKitNames: List<String> = listOf("Acoustic", "808 Trap", "909 House", "Lo-Fi")
    override val orchestraSectionNames: List<String> = listOf("Strings", "Cello", "Horn", "Brass", "Pizz", "Flute")
    override val fmPresetNames: List<String> = listOf("Sub 808", "FM Bass", "Marimba", "Harp", "Acid")
    override val padPresetNames: List<String> = listOf("Choir", "Warm Pad", "Shimmer", "Drone")
    override val guitarPresetNames: List<String> = listOf("Acoustic", "Nylon", "Clean E.", "Jazz", "Bass")
    override val keysPresetNames: List<String> = listOf("Rhodes", "Wurli", "Crystal", "Organ", "Pipe")
    override val worldPresetNames: List<String> = listOf("Guzheng", "Pipa", "Dizi", "Erhu", "Kalimba")
    override val sub808PresetNames: List<String> = listOf("Trap 808", "Sat 808", "Deep Sub", "Reese", "Acid 303")
    override val fxEq3Title: String = "3-Band EQ"
    override val fxCompTitle: String = "Studio Comp"
    override val fxChorusTitle: String = "Chorus Ensemble"
    override val fxDriveTitle: String = "Tube Overdrive"
    override val flexSyncTitle: String = "FlexSync"
    override val flexOriginalBpm: String = "Source BPM"
    override val flexPitchLabel: String = "Transpose"
    override val flexModeName: (FlexSyncMode) -> String = { m ->
        when (m) {
            FlexSyncMode.BEAT_SLICE -> "Beats"
            FlexSyncMode.TONAL_SMOOTH -> "Tonal"
            FlexSyncMode.VOCAL_STUDIO -> "Vocal"
            FlexSyncMode.REPITCH -> "Repitch"
        }
    }
    override val flexDetectBpm: String = "Auto BPM"
    override val flexAddAnchorHint: String = "Double-tap wave to pin anchor · Drag to align"
    override val flexClearAnchors: String = "Clear Pins"
    override val menuAudioToMidi: String = "Audio to MIDI (New Track)"
    override val menuAudioProcess: String = "Audio Process (Denoise / De-reverb / Vocals)"
    override val menuMidiToAudio: String = "Render MIDI to Audio (New Track)"
    override val convertingAudioToMidi: String = "Analyzing pitch to MIDI…"
    override val processingAudioLabel: String = "Processing audio with neural model…"
    override val renderingMidiToAudio: String = "Rendering MIDI to Audio…"
    override val audioToMidiDoneToast: (Int) -> String = { "Converted $it audio clip(s) to new MIDI track" }
    override val audioProcessDoneToast: (Int) -> String = { "Processed $it audio clip(s) to new Audio track" }
    override val midiToAudioDoneToast: (Int) -> String = { "Rendered $it MIDI clip(s) to new Audio track" }
    override val chordSectionTitle: String = "Chord & Harmony"
    override val chordListening: String = "Play or select notes"
    override val chordNextSuggestions: String = "Next"
    override val pianoHarmonyHintToggle: String = "Harmony"
    override val addAapPlugin: String = "AAP"
    override val synthTitle: String = "Wavetable"
    override val sectionOsc: String = "OSC"
    override val sectionFilter: String = "FILTER"
    override val sectionEnvLfo: String = "ENV / LFO"
    override val presetNames: List<String> = listOf("Saw", "Super", "Sub", "Pad", "Pluck")
    override val paramMorph: String = "Morph"
    override val paramUnison: String = "Unison"
    override val paramDetune: String = "Detune"
    override val paramCutoff: String = "Cutoff"
    override val paramResonance: String = "Reso"
    override val paramEnvToCut: String = "Env"
    override val paramAttack: String = "Atk"
    override val paramRelease: String = "Rel"
    override val paramLfoMorph: String = "LFO"
    override val paramChorus: String = "Chorus"
    override val remoteAapRunning: String = "AAP Active"
    override val pianoRollNoClip: String = "No clip selected"
    override val modeHand: String = "Hand"
    override val modeEdit: String = "Edit"
    override val modePencil: String = "Draw"
    override val velocityLane: String = "VEL"
    override val fitView: String = "Fit"
    override val ghostNotes: String = "Ghost"
    override val sustain: String = "Hold"
    override val pianoDualRow: String = "2-Row"
    override val clipInspectorTitle: String = "Clip"
    override val clipScaleLabel: String = "Scale"
    override val clipTimeSigLabel: String = "Time Sig"
    override val clipGainLabel: String = "Gain"
    override val clipTransposeLabel: String = "Pitch"
    override val clipLoopLabel: String = "Loop"
    override val clipLegato: String = "Legato"
    override val foldAll: String = "All"
    override val foldScale: String = "Scale"
    override val foldNotes: String = "Fold"
    override val modeEnvelope: String = "Automation"
    override val envSubPoints: String = "Nodes"
    override val envSubDraw: String = "Draw"
    override val envClear: String = "Clear"
    override val envParamName: (EnvelopeParamType) -> String = { ep ->
        when (ep) {
            EnvelopeParamType.PITCH_BEND -> "Pitch Bend"
            EnvelopeParamType.CLIP_GAIN -> "Clip Gain"
            EnvelopeParamType.PAN -> "Pan"
            EnvelopeParamType.FILTER_CUTOFF -> "Filter Cutoff"
            EnvelopeParamType.FILTER_RESO -> "Resonance"
            EnvelopeParamType.WAVETABLE_MORPH -> "WT Morph"
            EnvelopeParamType.SEND_DELAY -> "Delay Send"
            EnvelopeParamType.SEND_REVERB -> "Reverb Send"
            EnvelopeParamType.VOCAL_BREATH -> "Vocal · Breath (BRE)"
            EnvelopeParamType.VOCAL_GENDER -> "Vocal · Gender (GEN)"
            EnvelopeParamType.VOCAL_TENSION -> "Vocal · Tension (TEN)"
            EnvelopeParamType.VOCAL_VIBRATO -> "Vocal · Vibrato (VIB)"
            EnvelopeParamType.VOCAL_VIB_RATE -> "Vocal · Vib Rate (VRT)"
            EnvelopeParamType.VOCAL_DYNAMICS -> "Vocal · Dynamics (DYN)"
        }
    }
    override val scaleTypeName: (ScaleType) -> String = { sc ->
        when (sc) {
            ScaleType.MAJOR -> "Major (Ionian)"
            ScaleType.MINOR -> "Natural Minor"
            ScaleType.DORIAN -> "Dorian"
            ScaleType.PHRYGIAN -> "Phrygian"
            ScaleType.LYDIAN -> "Lydian"
            ScaleType.MIXOLYDIAN -> "Mixolydian"
            ScaleType.LOCRIAN -> "Locrian"
            ScaleType.HARMONIC_MINOR -> "Harmonic Minor"
            ScaleType.MELODIC_MINOR -> "Melodic Minor"
            ScaleType.HARMONIC_MAJOR -> "Harmonic Major"
            ScaleType.PHRYGIAN_DOMINANT -> "Phrygian Dominant"
            ScaleType.DOUBLE_HARMONIC -> "Double Harmonic"
            ScaleType.PENTATONIC_MAJOR -> "Major Pentatonic"
            ScaleType.PENTATONIC_MINOR -> "Minor Pentatonic"
            ScaleType.PENTATONIC_SHANG -> "Chinese Shang"
            ScaleType.PENTATONIC_JUE -> "Chinese Jue"
            ScaleType.PENTATONIC_ZHI -> "Chinese Zhi"
            ScaleType.HIRAJOSHI -> "Hirajoshi"
            ScaleType.IN_SEN -> "In-Sen"
            ScaleType.BLUES -> "Blues"
            ScaleType.WHOLE_TONE -> "Whole Tone"
            ScaleType.DIMINISHED_HW -> "Diminished (H-W)"
            ScaleType.CHROMATIC -> "Chromatic"
        }
    }
    override val tapTempo: String = "TAP"
    override val globalTimeSigTitle: String = "Global Time Sig"
    override val globalScaleTitle: String = "Global Scale"
    override val recordOverdub: String = "Overdub"
    override val countInLabel: String = "Count-In Beats"
    override val countInBeatsLabel: (Int) -> String = { b -> if (b <= 0) "Off" else "$b Beats" }
    override val countInSoundLabel: String = "Metronome / Count-In Sound"
    override val countInSoundName: (CountInSoundType) -> String = { t ->
        when (t) {
            CountInSoundType.CLASSIC_CLICK -> "Classic"
            CountInSoundType.WOODBLOCK -> "Woodblock"
            CountInSoundType.SOFT_SINE -> "Soft Sine"
            CountInSoundType.DIGITAL_BEEP -> "Beep"
        }
    }
    override val toggleInfoBar: String = "Info Bar"
    override val infoBarDefault: String = "Ready · 2-Finger Tap Undo / 3-Finger Tap Redo"
    override val pianoUpperRow: String = "Top"
    override val pianoLowerRow: String = "Low"
    override val catShortcuts: String = "Shortcuts"
    override val settingsTouchGestures: String = "Touch Gestures & Modifiers"
    override val settingsKeyboardShortcuts: String = "Keyboard Shortcuts"
    override val gestureTwoFingerTap: String = "Two-Finger Tap"
    override val gestureThreeFingerTap: String = "Three-Finger Tap"
    override val gestureMultiFingerSwipe: String = "Three-Finger Swipe"
    override val gestureActionName: (GestureAction) -> String = { a ->
        when (a) {
            GestureAction.NONE -> "None"
            GestureAction.UNDO -> "Undo"
            GestureAction.REDO -> "Redo"
            GestureAction.PLAY_STOP -> "Play / Stop"
            GestureAction.TOGGLE_RECORD -> "Record"
            GestureAction.TOGGLE_PIANO -> "Toggle Piano"
            GestureAction.TOGGLE_BOTTOM_DOCK -> "Toggle Dock"
            GestureAction.TOGGLE_BROWSER -> "Toggle Browser"
            GestureAction.TOGGLE_AI_ASSISTANT -> "Toggle AI Assistant"
        }
    }
    override val settingsRecordingSection: String = "Recording & Count-In"
    override val settingsPianoSustainMode: String = "Sustain Pedal"
    override val sustainModeName: (PianoSustainMode) -> String = { m ->
        when (m) {
            PianoSustainMode.HOLD -> "Hold"
            PianoSustainMode.TOGGLE -> "Toggle"
        }
    }
    override val settingsFloatingPianoSection: String = "Floating Piano"
    override val settingsPianoAftertouchEnabled: String = "Aftertouch Expression Mode (Pitch Lock)"
    override val settingsPianoAftertouchDesc: String = "Locks key pitch on press: slide vertically for aftertouch and wiggle horizontally for vibrato; disable for glissando."
    override val settingsPianoAftertouchYTarget: String = "Y-Axis Slide Target"
    override val pianoAftertouchYName: (PianoAftertouchYTarget) -> String = { t ->
        when (t) {
            PianoAftertouchYTarget.CHANNEL_PRESSURE -> "Ch. Pressure"
            PianoAftertouchYTarget.POLY_AFTERTOUCH -> "Poly AT"
            PianoAftertouchYTarget.CC1_MODULATION -> "CC1 Mod"
            PianoAftertouchYTarget.CC74_BRIGHTNESS -> "CC74 Bright"
            PianoAftertouchYTarget.OFF -> "Off"
        }
    }
    override val settingsPianoAftertouchXTarget: String = "X-Axis Vibrato Target"
    override val pianoAftertouchXName: (PianoAftertouchXTarget) -> String = { t ->
        when (t) {
            PianoAftertouchXTarget.PITCH_BEND_VIBRATO -> "Pitch Vibrato"
            PianoAftertouchXTarget.CC1_VIBRATO -> "CC1 Vibrato"
            PianoAftertouchXTarget.OFF -> "Off"
        }
    }
    override val settingsPianoVibratoRange: String = "X-Axis Vibrato Depth"
    override val settingsPianoAftertouchSens: String = "Y-Axis Sensitivity"
    override val settingsClipDoubleTap: String = "Clip Double-Tap"
    override val clipDoubleTapName: (ClipDoubleTapAction) -> String = { a ->
        when (a) {
            ClipDoubleTapAction.TOGGLE_SELECT -> "Multi-Select"
            ClipDoubleTapAction.CONTEXT_MENU -> "Menu"
            ClipDoubleTapAction.OPEN_PIANO_ROLL -> "Piano Roll"
        }
    }
    override val aapBrowserTitle: (Int) -> String = { "AAP Plugins ($it)" }
    override val aapEmptyHint: String = "No external AAP plugins"
    override val aapRescan: String = "Scan"
    override val aapInstrument: String = "Instrument"
    override val aapEffect: String = "Effect"
    override val settingsTitle: String = "Settings"
    override val catGeneral: String = "General"
    override val catAppearance: String = "Theme"
    override val catTracks: String = "Tracks"
    override val catAudio: String = "Audio"
    override val catDevices: String = "Devices"
    override val catPlugins: String = "Plugins"
    override val catAbout: String = "About"
    override val settingsAnimationSpeed: String = "Animation Speed"
    override val animSpeedName: (AnimationSpeed) -> String = { sp ->
        when (sp) {
            AnimationSpeed.SLOW -> "Slow"
            AnimationSpeed.NORMAL -> "Normal"
            AnimationSpeed.FAST -> "Fast"
            AnimationSpeed.OFF -> "Off"
        }
    }
    override val aboutTagline: String = "Desktop-Class Digital Audio Workstation for Android Tablets"
    override val aboutVersionLabel: String = "Version"
    override val aboutPackageLabel: String = "Package"
    override val aboutEngineLabel: String = "Audio Core"
    override val aboutPluginSpecLabel: String = "Plugin Spec"
    override val aboutCodecsLabel: String = "Export Codecs"
    override val aboutBuiltinAap: String = "Built-in Wavetable Synth (Exported as AAP Plugin)"
    override val settingsSurfaceSkin: String = "Theme"
    override val settingsAccentColor: String = "Accent"
    override val settingsUiScale: String = "UI Scale"
    override val settingsTrackColorMode: String = "New Track Color"
    override val settingsFixedColor: String = "Color"
    override val settingsColorPalette: String = "Palette"
    override val settingsSnapSensitivity: String = "Snap Sensitivity"
    override val settingsWorkspaceLayout: String = "Layout"
    override val layoutPresetBalanced: String = "Balanced"
    override val layoutPresetPianoFocus: String = "Piano"
    override val layoutPresetSynthFocus: String = "Synth"
    override val layoutReset: String = "Reset"
    override val layoutShowPan: String = "Pan Sliders"
    override val layoutShowMeters: String = "Meters"
    override val settingsLanguage: String = "Language"
    override val settingsSampleRate: String = "Rate"
    override val settingsBurstSize: String = "Burst"
    override val settingsEstLatency: String = "Latency"
    override val settingsBufferProfile: String = "Buffer"
    override val bufferLow: String = "Low"
    override val bufferBalanced: String = "Balanced"
    override val bufferSafe: String = "Safe"
    override val restartAudioEngine: String = "Restart"
    override val settingsDefaultGrid: String = "Grid"
    override val settingsTrackHeight: String = "Row Height"
    override val settingsPlayheadFollow: String = "Playhead View Follow"
    override val playheadFollowName: (PlayheadFollowMode) -> String = { m ->
        when (m) {
            PlayheadFollowMode.PAGE_TURN -> "Page Turn"
            PlayheadFollowMode.SMOOTH_FOLLOW -> "Smooth Follow"
            PlayheadFollowMode.OFF -> "Off"
        }
    }
    override val heightMicro: String = "Micro Strip"
    override val heightCompact: String = "Compact"
    override val heightStandard: String = "Standard"
    override val heightLarge: String = "Large"
    override val trackHeightModeName: (TrackHeightMode) -> String = { mode ->
        when (mode) {
            TrackHeightMode.MICRO -> "Micro Strip"
            TrackHeightMode.COMPACT -> "Compact"
            TrackHeightMode.STANDARD -> "Standard"
            TrackHeightMode.LARGE -> "Large"
        }
    }
    override val settingsAuditionNotes: String = "Audition"
    override val settingsShowKeyNames: String = "Key Labels"
    override val settingsAapSection: String = "AAP Plugins"
    override val settingsAapDiscovered: (Int) -> String = { "$it found" }
    override val skinName: (SurfaceSkin) -> String = { skin ->
        when (skin) {
            SurfaceSkin.MORANDI_DARK -> "Morandi Dark"
            SurfaceSkin.MORANDI_LIGHT -> "Morandi Light"
            SurfaceSkin.MONET_DARK -> "Monet Dark"
            SurfaceSkin.MONET_LIGHT -> "Monet Light"
            SurfaceSkin.MIDNIGHT_OBSIDIAN -> "Obsidian"
            SurfaceSkin.WARM_ANALOG -> "Warm Analog"
            SurfaceSkin.WARM_PAPER -> "Warm Paper"
        }
    }
    override val accentName: (AccentPreset) -> String = { accent ->
        when (accent) {
            AccentPreset.MORANDI_BLUE -> "Periwinkle"
            AccentPreset.MORANDI_SAGE -> "Sage"
            AccentPreset.MORANDI_ROSE -> "Rose"
            AccentPreset.IRIDESCENT_TEAL -> "Teal"
            AccentPreset.ABLETON_AMBER -> "Amber"
            AccentPreset.CYBER_VIOLET -> "Violet"
        }
    }
    override val trackColorModeName: (TrackColorMode) -> String = { mode ->
        when (mode) {
            TrackColorMode.FIXED -> "Fixed"
            TrackColorMode.RANDOM_PALETTE -> "Palette"
        }
    }
    override val trackColorPaletteName: (TrackColorPalette) -> String = { pal ->
        when (pal) {
            TrackColorPalette.MORANDI -> "Morandi"
            TrackColorPalette.VIVID_STUDIO -> "Studio"
            TrackColorPalette.NORDIC_COOL -> "Nordic"
            TrackColorPalette.WARM_SUNSET -> "Sunset"
            TrackColorPalette.NEON_CYBER -> "Neon"
        }
    }
    override val clipScaleNormalize: String = "Fit MIDI to Scale"
    override val clipScaleNormalizedToast: (Int) -> String = { "Normalized $it notes to scale" }
    override val browserPreviewPlay: String = "Preview"
    override val browserPreviewStop: String = "Stop Preview"
    override val browserRenameAudio: String = "Rename Audio"
    override val browserDeleteSelected: (Int) -> String = { "Delete ($it)" }
    override val browserBatchAddTracks: (Int) -> String = { "Add ($it)" }
    override val homeExportProject: String = "Export"
    override val homeExportTitle: String = "Export Project"
    override val catAiCopilot: String = "Models"
    override val aiTitle: String = "Irides Assistant"
    override val aiSubtitle: String = "Your Technical Assistant & Creative Sounding Board"
    override val aiProviderLabel: String = "Model Providers"
    override val aiBaseUrlLabel: String = "Base URL"
    override val aiApiKeyLabel: String = "API Key (stored independently per provider)"
    override val aiModelLabel: String = "Models"
    override val aiTempLabel: String = "Creativity (Temperature)"
    override val aiTestConn: String = "Test Connection"
    override val aiTestingConn: String = "Testing..."
    override val aiTestSuccess: String = "Connected"
    override val aiPrivacyNote: String = "BYOK direct mode: each provider keeps its own isolated API key, endpoint, protocol, and model list on-device. Audio is synthesized locally by copyright-free C++ DSP; every edit is undoable."
    override val aiNotConfiguredHint: String = "No ready model configured yet. Open Settings → Models to enter an API key or add a custom relay endpoint."
    override val aiOpenSettingsBtn: String = "Configure Models"
    override val aiPromptHint: String = "Ask for a project audit, mix advice, technical polish, or a small sketch..."
    override val aiSending: String = "Analyzing & reasoning..."
    override val aiApplyPlan: String = "Apply to Project"
    override val aiAppliedBadge: String = "Applied"
    override val aiUndoLast: String = "Undo"
    override val aiQuickHarmony: String = "Harmony"
    override val aiQuickMelody: String = "Melody Idea"
    override val aiQuickSynth: String = "Synth Tone"
    override val aiQuickDrums: String = "Drum Groove"
    override val aiQuickVocalPolish: String = "Polish Vocal MIDI"
    override val aiQuickAutomation: String = "Filter Sweep"
    override val aiQuickAudit: String = "Audit Project"
    override val aiQuickMixAdvice: String = "Mix & Tone Advice"
    override val aiQuickHarmonyReview: String = "Harmony Critique"
    override val aiQuickTechPolish: String = "Polish & Humanize"
    override val aiQuickSketchRef: String = "Reference Sketch"
    override val aiAutonomyBanner: String = "You are the artist—always. AI is here for technical help and reference ideas. Keep creative ownership, question every suggestion critically, never follow AI blindly, and protect your artistic integrity."
    override val aiAutonomyFooter: String = "Technical aid & reference only · Keep creative agency & artistic integrity"
    override val aiLiveContextTitle: String = "Live Studio Context (Visible to AI)"
    override val aiWelcomePillarAuditTitle: String = "Observe & Audit"
    override val aiWelcomePillarAuditDesc: String = "Reads live tracks, harmony & mix state for clear critique"
    override val aiWelcomePillarTechTitle: String = "Solve Technical Details"
    override val aiWelcomePillarTechDesc: String = "Surgical note polish, mix tweaks & structure without busywork"
    override val aiWelcomePillarRefTitle: String = "Editable References"
    override val aiWelcomePillarRefDesc: String = "Optional sketch ideas you can audition, reshape, or revert"
    override val aiProposedStepsLabel: (Int) -> String = { "Proposed Steps ($it)" }
    override val aiAdvisoryOnlyBadge: String = "Advice only · No edits"
    override val aiAppliedToast: (String) -> String = { "Applied plan: $it" }
    override val aboutChangelogTitle: String = "Changelog"
    override val modelsAddProvider: String = "Add model provider"
    override val modelsAddCatalog: String = "Built-in catalog"
    override val modelsAddCustom: String = "Custom API / Relay"
    override val modelsProtocolLabel: String = "API Protocol"
    override val modelsDisplayNameLabel: String = "Display Name"
    override val modelsFetchModels: String = "Fetch available models"
    override val modelsFetching: String = "Fetching..."
    override val modelsAddModelHint: String = "Add model ID manually, e.g. deepseek-chat"
    override val modelsConfiguredTag: String = "Configured"
    override val modelsMissingKeyTag: String = "API key missing"
    override val modelsEndpointPreview: String = "Resolved endpoint"
    override val modelsSelectModel: String = "Choose models"
    override val modelsSearchHint: String = "Search model ID..."
    override val modelsApplySelection: String = "Update list"
    override val modelsCreateProvider: String = "Create provider"
    override val modelsDeleteProvider: String = "Delete"
    override val modelsCatalogExhausted: String = "Every catalog provider is already added."
    override val modelsPickerTitle: String = "Switch active model"
    override val iridesThinkingLabel: String = "Reasoning"
    override val iridesRegenerate: String = "Regenerate"
    override val iridesRevertChange: String = "Revert"
    override val iridesReapplyChange: String = "Re-apply"
    override val iridesSwitchAndApply: String = "Checkout & Apply"
    override val iridesStopGen: String = "Stop"
    override val iridesBalanceRefresh: String = "Balance"
    override val iridesSessionCost: String = "Session"
    override val iridesModeEconomy: String = "Eco"
    override val iridesModeBalanced: String = "Balanced"
    override val iridesModeDeep: String = "Deep"
    override val iridesRevertedToast: (String) -> String = { "Reverted: $it" }
    override val iridesAutoNameToggle: String = "Auto-name project from music analysis"
    override val iridesAudioInputToggle: String = "Multimodal audio input (let model listen)"
    override val iridesAudioPill: String = "Listen"
    override val iridesAudioAttached: (String) -> String = { "Audio attached $it" }
    override val iridesCopyError: String = "Copy Error"
    override val aboutDiagLogsTitle: String = "Diagnostic & Crash Logs"
    override val aboutDiagLogsEmpty: String = "No crash or API error logs recorded yet."
    override val aboutDiagCopy: String = "Copy Logs"
    override val aboutDiagShare: String = "Share .log"
    override val aboutDiagClear: String = "Clear"
    override val aboutDiagCopied: String = "Diagnostic logs copied"
    override val iridesAttachFile: String = "Attach (Sheet/MIDI/Audio)"
    override val iridesAuditionPatch: String = "Audition Patch"
    override val iridesVoiceInput: String = "Voice Input"
    override val iridesVoiceDictate: String = "Speak to Text"
    override val iridesVoiceHum: String = "Sing / Hum"
    override val iridesVoiceListening: String = "Listening for speech..."
    override val iridesVoiceHumRecording: String = "Recording melody..."
    override val iridesVoiceNoSpeech: String = "System speech recognition unavailable; use Sing / Hum mode"
    override val iridesPatchAuditionAdded: (String) -> String = { "Attached '$it' patch audition" }
    override val newVocalTrack: String = "New Vocal Track"
    override val menuMidiToVocal: String = "Convert MIDI to Vocal (New Track)"
    override val menuAudioToVocal: String = "Convert Audio to Vocal (New Track)"
    override val menuVocalToAudio: String = "Render Vocal to Audio (New Track)"
    override val menuVocalToMidi: String = "Export Vocal to MIDI (New Track)"
    override val pianoRollVocalWavePitch: String = "Wave+F0"
    override val pianoRollChordGenerator: String = "Chords"
    override val settingsClipNotePreviewColor: String = "Clip Note Preview Color"
    override val clipNotePreviewColorModeName: (ClipNotePreviewColorMode) -> String = {
        when (it) {
            ClipNotePreviewColorMode.FOLLOW_CLIP -> "Follow Clip"
            ClipNotePreviewColorMode.WHITE -> "Pure White"
        }
    }
    override val settingsPianoRollVocalWaveform: String = "Piano Roll Vocal Waveform & Pitch Trace"
    override val settingsVocalCacheTitle: String = "Vocal Render Disk Cache"
    override val settingsVocalCacheEmpty: String = "No cached phrases"
    override val settingsVocalCacheClear: String = "Clear Cache"
    override val settingsAudioToVocalSection: String = "Audio-to-Vocal Conversion"
    override val settingsAudioToVocalExtractExpr: String = "Extract singing expression (Pitch / Dynamics / Breath)"
    override val settingsAudioToVocalAutoLyrics: String = "AI auto-transcribe lyrics (requires audio-capable model)"
    override val settingsAudioToVocalSplitClips: String = "Auto-split Audio-to-Vocal into phrase clips"
    override val settingsRemoteVocalTitle: String = "Remote PC Vocal Render Server (IridesStudioLink)"
    override val settingsRemoteVocalDesc: String = "Run IridesStudioLink on your PC to offload DiffSinger neural singing inference over LAN or USB-C; automatically falls back to on-device inference when offline."
    override val settingsRemoteVocalEnable: String = "Prefer remote PC vocal rendering"
    override val settingsRemoteVocalHostHint: String = "PC IP (e.g. 192.168.1.8 or 127.0.0.1)"
    override val settingsRemoteVocalTest: String = "Test"
    override val settingsAiGeneratorCardTitle: String = "Low-Token Music Generator Tools"
    override val settingsAiGeneratorToolsToggle: String = "Enable Chord / Bass / Drum generator tools (saves tokens)"
    override val settingsAiGeneratorToolsDesc: String = "Allows Irides Assistant to invoke built-in theory & groove generators via compact parameters instead of verbose per-note JSON."
    override val settingsThemeLivePreview: String = "Live Theme Preview"
    override val settingsThemeLightBadge: String = "Light"
    override val settingsThemeDarkBadge: String = "Dark"
    override val settingsMonetTitle: String = "Android Monet Dynamic Color"
    override val settingsMonetDesc: String = "Extract live Material You colors from your wallpaper to sync accents or drive Monet skins."
    override val settingsMonetActiveBadge: String = "Monet Active"
    override val settingsMonetUnavailableNote: String = "Requires Android 12+ (API 31+); using Morandi harmonized fallback on this device."
    override val settingsMonetWallpaperSwatches: String = "Live Wallpaper Swatches"
    override val settingsCustomAccentTitle: String = "Custom Accent Color"
    override val settingsCustomAccentReset: String = "Reset"
    override val settingsCustomAccentActive: String = "Custom"
    override val settingsThemeTuningTitle: String = "Style Tuning"
    override val settingsGlassOpacity: String = "Glass Opacity"
    override val settingsGlassGlow: String = "Liquid Glass Glow"
    override val settingsCornerRoundness: String = "Corner Roundness"
    override val settingsSurfaceContrast: String = "Surface Contrast"
    override val settingsPrimaryAccentTitle: String = "Primary Accent"
    override val settingsSecondaryAccentTitle: String = "Secondary Accent"
    override val settingsSecondaryAccentAuto: String = "Auto-harmonized"
    override val settingsOpenColorPicker: String = "Color Picker"
    override val settingsCloseColorPicker: String = "Collapse"
    override val settingsSurfaceToneTitle: String = "Surface Tone & Atmosphere"
    override val settingsSurfaceToneReset: String = "Reset Tone"
    override val settingsSurfaceTintHue: String = "Surface Tint Hue"
    override val settingsSurfaceTintFollowSkin: String = "Skin Default"
    override val settingsSurfaceTintRestoreSkin: String = "Reset to Skin"
    override val settingsSurfaceTintStrength: String = "Tint Strength"
    override val settingsSurfaceWarmth: String = "Color Temperature"
    override val settingsSurfaceWarmthCool: String = "Cool Nordic"
    override val settingsSurfaceWarmthNeutral: String = "Neutral"
    override val settingsSurfaceWarmthWarm: String = "Warm Analog"
    override val settingsSurfaceBrightness: String = "Surface Brightness"
    override val settingsAccentSaturation: String = "Accent Saturation"
    override val settingsAccentSatMuted: String = "Morandi Soft"
    override val settingsAccentSatStandard: String = "Studio Standard"
    override val settingsAccentSatVivid: String = "Vivid Modern"
    override val settingsDensityPresetsTitle: String = "Density Presets"
    override val settingsDensityCompact: String = "Compact"
    override val settingsDensityStandard: String = "Standard"
    override val settingsDensityRelaxed: String = "Relaxed"
    override val settingsDensityCompactHint: String = "Best for phones & dense editing"
    override val settingsFixedColorPickerToggle: String = "Custom Picker"
    override val settingsPreviewSemanticLabels: String = "Semantic Palette"
    override val settingsCustomTrackHeight: String = "Custom Track Height"
    override val settingsTrackHeightMicroHint: String = "Switches to single-strip overview mode at ≤ 38 dp for dense arrangements"
    override val settingsMaxProjectSnapshots: String = "Max Project Snapshots"
    override val settingsMaxProjectSnapshotsDesc: String = "Maximum persistent project snapshots retained per song (5–100)"
    override val settingsSnapshotCountValue: (Int) -> String = { "$it" }
    override val settingsGroupPrefs: String = "Preferences"
    override val settingsGroupAudioExt: String = "Audio & Extensions"
    override val settingsGroupAiInfo: String = "AI & Info"
    override val settingsUsbDirectConnect: String = "USB-C Direct"
    override val settingsUsbDirectTip: String = "Click \"USB-C Direct\" in PC IridesStudioLink Web UI, then tap here"
    override val aboutOpenSourceCredits: String = "Open-Source Credits"
    override val aboutOpenSourceCreditsTitle: String = "Open-Source Attributions"
    override val settingsTrackDoubleTap: String = "Track Header Double-Tap"
    override val settingsPluginDoubleTap: String = "Plugin & Sound Double-Tap"
    override val pluginNoteEdit: String = "Edit Note"
    override val pluginNoteTitle: String = "Instrument / Plugin Note"
    override val pluginNotePlaceholder: String = "Write tone impressions or best uses (Irides AI also reads this)…"
    override val pluginNoteClear: String = "Clear"
    override val pluginNoteSave: String = "Save"
    override val aiVoicebankSelectLabel: String = "AI Voice"
    override val aiVoicebankAuto: String = "Auto (Downloaded First)"
    override val settingsNewClipLoopDefault: String = "Loop New Clips by Default"
    override val settingsShowLyricsOnMidiClips: String = "Show Lyrics on MIDI Clips"
    override val settingsAutoPauseAfterLastClip: String = "Auto-Pause After Last Clip (Loop Off)"
    override val menuCut: String = "Cut"
    override val menuCopy: String = "Copy"
    override val menuPaste: String = "Paste"
    override val menuPasteHere: String = "Paste Clips Here"
    override val cpuLoadLabel: String = "CPU"
    override val quantizeButton: String = "Quantize"
    override val quantizeTitle: String = "MIDI Note Quantize"
    override val quantizeGrid: String = "Grid"
    override val quantizeStrength: String = "Strength"
    override val quantizeSwing: String = "Swing"
    override val quantizeDurationToggle: String = "Quantize Duration"
    override val quantizeApply: String = "Apply Quantize"
    override val quantizeAppliedToast: (Int, String) -> String = { n, g -> "Quantized $n notes ($g)" }
    override val fadeInLabel: String = "Fade In"
    override val fadeOutLabel: String = "Fade Out"
    override val menuResetFades: String = "Clear Fades"
    override val recoveryDialogTitle: String = "Recover Unsaved Session"
    override val recoveryDialogBody: (String) -> String = { name -> "IridesWave closed unexpectedly during \"$name\". Restore your latest automatic recovery snapshot?" }
    override val recoveryRestoreAction: String = "Restore Session"
    override val recoveryDiscardAction: String = "Discard"
    override val fileCollectAll: String = "Collect All Audio"
    override val fileCollectAllDone: (Int) -> String = { n -> "Collected $n audio files into project samples/" }
    override val fileExportPackage: String = "Export Package (.irsp)"
    override val settingsStorageTitle: String = "Project & Asset Storage"
    override val settingsStorageCurrent: String = "Active Location"
    override val settingsStorageDefaultDesc: String = "App Private Storage (Default)"
    override val settingsStorageChooseFolder: String = "Choose External / SD Folder"
    override val settingsStorageResetDefault: String = "Reset to Default"
    override val settingsStorageTip: String = "Recommended: Documents/IridesWave or SD card folder for project backups. Caches & logs remain in fast internal storage."
    override val browserPluginFilterAll: String = "All"
    override val browserPluginFilterClap: String = "CLAP"
    override val browserPluginFilterAap: String = "AAP"
    override val browserPluginFilterPc: String = "PC Bridge"
    override val settingsPluginsGroupLocal: String = "Local Plugins (CLAP / AAP)"
    override val settingsPluginsGroupStudioLink: String = "PC Companion IridesStudioLink (Bridge & Remote Vocal)"
    override val settingsPluginsGroupVocal: String = "Local Vocal Engine (OpenUtau / DiffSinger)"
    override val exportToFileAction: String = "Export to File"
    override val exportAudioParamsTitle: String = "Audio Format Settings"
    override val exportSampleRateLabel: String = "Sample Rate"
    override val exportBitDepthLabel: String = "Bit Depth"
    override val exportBitrateLabel: String = "Bitrate"
    override val exportM4aCodecLabel: String = "Codec"
    override val exportMetadataTitle: String = "Audio Metadata (UTF-8)"
    override val exportMetaTitleField: String = "Title"
    override val exportMetaArtistField: String = "Artist"
    override val exportMetaAlbumField: String = "Album"
    override val exportMetaYearField: String = "Year"
    override val exportMetaGenreField: String = "Genre"
    override val exportMetaBpmField: String = "BPM"
    override val exportMetaCopyrightField: String = "Copyright"
    override val exportMetaCommentField: String = "Comment"
    override val projectStructureTitle: String = "Current Project File Structure"
    override val projectStructureExternalWarning: (Int) -> String = { n -> "$n audio clip(s) still point outside project samples/" }
    override val projectStructureSelfContained: String = "All audio clips are collected inside project samples/"
    override val settingsStartupStudioTitle: String = "Startup & Project Archive"
    override val settingsStartupStudioToggle: String = "Launch directly into Studio (restore last project)"
    override val settingsIrspIncludeSnapshots: String = "Include history snapshots in .irsp archives"
    override val settingsDefaultExportMetaTitle: String = "Default Export Metadata"
    override val libraryTitle: String = "Library"
    override val libraryFavoritesFilter: String = "Favorites"
    override val libraryChangeColor: String = "Custom Color"
    override val libraryNewFolder: String = "New Folder"
    override val libraryMoveToFolder: String = "Move to Folder"
    override val libraryAllItems: String = "All"
    override val clipMissingMediaBadge: String = "Missing"
    override val menuClearAllBrokenClips: String = "Clear All Broken Clips"
    override val clearedBrokenClipsToast: (Int) -> String = { n -> "Cleared $n broken audio clip(s)" }
    override val unsavedSaveSwitch: String = "Save & Switch"
    override val unsavedDiscardSwitch: String = "Discard & Switch"
    override val recoveryLoadingTitle: String = "Restoring Unsaved Project…"
    override val settingsPluginsGroupRecognition: String = "Local Audio / Vocal & Lyrics Recognition"
    override val betaBadge: String = "BETA"
    override val settingsAapAutoEmbedGui: String = "Auto-Embed AAP Native GUI in Rack"
    override val settingsAapFreeWindowOutsideTouch: String = "Allow Workspace Interaction Behind AAP Free Window"
    override val settingsDefaultVocalVoicebank: String = "Default Voicebank (New Tracks & AI)"
    override val settingsDefaultVocalAuto: String = "Auto (Prefer DiffSinger)"
    override val settingsTrackLimitSection: String = "Track Limit & Performance Guard"
    override val settingsUnlimitedTrackLimit: String = "Disable Track Limit (Unlimited)"
    override val settingsTrackLimitReachedToast: (Int) -> String = { cap ->
        "Reached recommended track limit ($cap tracks). Disable limit in Settings → Tracks."
    }
    override val mixerAddGroup: String = "+ Group"
    override val mixerAddReturn: String = "+ Return"
    override val mixerKindGroup: String = "GRP"
    override val mixerKindReturn: String = "RTN"
    override val mixerKindMaster: String = "MST"
    override val mixerMaster: String = "Master"
    override val mixerUnity: String = "0 dB"
    override val mixerFaderGain: String = "Fader gain"
    override val mixerAddInsert: String = "+ Insert"
    override val mixerAddSend: String = "+ Send"
    override val mixerAddDetector: String = "+ Sidechain"
    override val mixerInserts: String = "Inserts"
    override val mixerFixedDevices: String = "Instrument & plugins"
    override val mixerSends: String = "Sends"
    override val mixerSidechain: String = "Sidechain detector"
    override val mixerTrim: String = "Input trim"
    override val mixerName: String = "Name"
    override val mixerPre: String = "Pre-fader"
    override val mixerPost: String = "Post-fader"
    override val mixerBypass: String = "Bypass"
    override val mixerEnable: String = "Enable"
    override val mixerMoveUp: String = "Move up"
    override val mixerRemove: String = "Remove"
    override val mixerRemoveBus: String = "Remove bus"
    override val mixerClearSolo: String = "Clear solo"
    override val mixerNoChannels: String = "No channels"
    override val mixerNoTarget: String = "No target available"
    override val mixerTagMidi: String = "MIDI"
    override val mixerTagAudio: String = "AUD"
    override val mixerTagVocal: String = "VOC"
    override val mixerOutput: String = "Output"
    override val mixerSendLevel: String = "Level"
    override val mixerSendPan: String = "Send pan"
    override val mixerPan: String = "Pan"
    override val mixerParams: String = "Params"
    override val mixerSidechainDrives: String = "Sidechain into this bus"
    override val mixerSectionChannel: String = "Channel"
    override val mixerSectionRouting: String = "Routing & sends"
    override val mixerSectionSidechain: String = "Sidechain"
    override val mixerSectionDanger: String = "Danger zone"
    override val mixerDone: String = "Done"
    override val mixerEmptyList: String = "Nothing here yet"
    override val mixerListen: String = "Listen"
    override val mixerScCurve: String = "Compressor transfer"
    override val mixerScHistory: String = "Gain reduction"
    override val mixerScListenHint: String = "Audition feeds the detector only and never reaches the bus output"
    override val settingsBackdropTitle: String = "Workspace Backdrop"
    override val settingsBackdropDesc: String = "Full-bleed studio backdrop beneath Liquid Glass surfaces: clean solid, presets, custom gradient, or photo"
    override val settingsBackdropColor1: String = "Start Color"
    override val settingsBackdropColor2: String = "End Color"
    override val settingsBackdropPickImage: String = "Choose Wallpaper"
    override val settingsBackdropClearImage: String = "Clear Image"
    override val settingsBackdropDim: String = "Backdrop Dimming"
    override val settingsBackdropImageEmpty: String = "No custom image selected"
    override val settingsBackdropBlur: String = "Backdrop Blur"
    override val settingsBackdropSaturation: String = "Backdrop Saturation"
    override val settingsBackdropScale: String = "Backdrop Zoom"
    override val settingsPaneGlassOpacity: String = "Window Interior Opacity"
    override val settingsPaneGlassBlur: String = "Window Interior Blur"
    override val settingsAtmospherePresets: String = "Quick Atmosphere Presets"
    override val settingsAtmosphereMatte: String = "Studio Matte"
    override val settingsAtmosphereLiquid: String = "Liquid Glass"
    override val settingsAtmosphereSharp: String = "Sharp Glass"
    override val settingsAtmosphereWallpaper: String = "Wallpaper Clear"
    override fun backdropPresetName(preset: WorkspaceBackdropPreset): String = when (preset) {
        WorkspaceBackdropPreset.NONE -> "Clean Solid"
        WorkspaceBackdropPreset.AURORA_SOFT -> "Soft Aurora"
        WorkspaceBackdropPreset.STUDIO_MESH -> "Acoustic Grid"
        WorkspaceBackdropPreset.MIDNIGHT_SILK -> "Midnight Silk"
        WorkspaceBackdropPreset.WARM_DUSK -> "Warm Dusk"
        WorkspaceBackdropPreset.CUSTOM_GRADIENT -> "Custom Gradient"
        WorkspaceBackdropPreset.CUSTOM_IMAGE -> "Custom Image"
    }
    override val toolbarGridSnapMenu: String = "Grid Snap"
    override val toolbarZoomViewMenu: String = "View & Zoom"
    override val toolbarEditActionsMenu: String = "Edit & Clipboard"
    override val toolbarMoreToolsMenu: String = "More Tools"
}

fun stringsFor(language: AppLanguage): AppStrings = when (language) {
    AppLanguage.ZH_CN -> ZhStrings
    AppLanguage.EN -> EnStrings
}

val LocalStrings = compositionLocalOf<AppStrings> { ZhStrings }

fun formatWorkDuration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    val hrs = s / 3600L
    val mins = (s % 3600L) / 60L
    val secs = s % 60L
    return when {
        hrs > 0 -> "%dh %02dm".format(hrs, mins)
        mins > 0 -> "%dm %02ds".format(mins, secs)
        else -> "${secs}s"
    }
}
