package com.irideswave.app

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.irideswave.app.storage.DiagnosticLogger
import com.irideswave.app.storage.ProjectPreviewPlayer
import com.irideswave.app.storage.ProjectStorage
import com.irideswave.app.ui.DawWorkspaceScreen
import com.irideswave.engine.HardwareMidiManager
import com.irideswave.engine.IridesAudioEngine
import com.irideswave.model.AppScreenOrientation
import com.irideswave.model.DemoProjectFactory

class MainActivity : ComponentActivity() {

    private lateinit var audioEngine: IridesAudioEngine
    private lateinit var midiManager: HardwareMidiManager
    private lateinit var previewPlayer: ProjectPreviewPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticLogger.install(applicationContext)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val storage = ProjectStorage(applicationContext).apply {
            ensureDemoProjectSeeded()
        }
        val savedSettings = storage.loadSettings()
        requestedOrientation = when (savedSettings.screenOrientation) {
            AppScreenOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            AppScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            AppScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        val initialBundle = if (savedSettings.launchDirectlyToStudio) {
            val preferred = savedSettings.lastOpenedProjectFileName.takeIf { it.isNotBlank() }
                ?.let { storage.loadProjectBundle(it) }
            preferred ?: storage.listProjects().firstOrNull()?.let { storage.loadProjectBundle(it.fileName) }
        } else null
        val starterProject = initialBundle?.project ?: DemoProjectFactory.createStarterSession()

        audioEngine = IridesAudioEngine(applicationContext).apply {
            setBufferMultiplier(savedSettings.bufferMultiplier)
            setDiffSingerSteps(savedSettings.diffSingerSteps)
            start()
            scanAapPlugins()
        }

        midiManager = HardwareMidiManager(applicationContext).apply {
            start()
        }

        previewPlayer = ProjectPreviewPlayer()

        setContent {
            DawWorkspaceScreen(
                engine = audioEngine,
                midiManager = midiManager,
                previewPlayer = previewPlayer,
                storage = storage,
                initialProject = starterProject,
                initialSettings = savedSettings
            )
        }
    }

    override fun onStart() {
        super.onStart()
        if (::audioEngine.isInitialized) {
            audioEngine.resumeAudio()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::audioEngine.isInitialized) {
            audioEngine.pauseAudio()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::audioEngine.isInitialized) {
            audioEngine.trimMemory()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::previewPlayer.isInitialized) {
            previewPlayer.close()
        }
        if (::midiManager.isInitialized) {
            midiManager.close()
        }
        if (::audioEngine.isInitialized) {
            audioEngine.close()
        }
    }
}
