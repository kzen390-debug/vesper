package com.vesperworship.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.vesperworship.app.model.VesperUiState
import com.vesperworship.app.model.parseState
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.presentation.VesperProjector
import com.vesperworship.app.ui.ChoirSyncScreen
import com.vesperworship.app.ui.VesperHomeScreen
import com.vesperworship.app.ui.WorshipPresentScreen
import com.vesperworship.app.ui.theme.VesperTheme
import com.vesperworship.app.updater.ReleaseInfo
import com.vesperworship.app.updater.VesperUpdater
import kotlinx.coroutines.launch

enum class VesperRoute { HOME, CHOIRSYNC, WORSHIP_PRESENT }

class MainActivity : ComponentActivity() {
    private var projector: VesperProjector? = null
    private lateinit var displayManager: DisplayManager
    private var latestState: VesperUiState = VesperUiState()

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = attachExternalDisplay()
        override fun onDisplayRemoved(displayId: Int) = attachExternalDisplay()
        override fun onDisplayChanged(displayId: Int) = attachExternalDisplay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        latestState = parseState(VesperNative.initEngine(filesDir.absolutePath))

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, null)
        attachExternalDisplay()

        setContent {
            VesperTheme {
                VesperAppShell(
                    initialState = latestState,
                    onStateUpdated = { st ->
                        latestState = st
                        syncProjector(st)
                    },
                    hasExternalDisplay = {
                        displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()
                    }
                )
            }
        }
    }

    private fun attachExternalDisplay() {
        val displays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        if (displays.isNotEmpty()) {
            if (projector == null || projector?.display?.displayId != displays[0].displayId) {
                projector?.dismiss()
                projector = VesperProjector(this, displays[0]).also { it.show() }
            }
            syncProjector(latestState)
        } else {
            projector?.dismiss()
            projector = null
        }
    }

    private fun syncProjector(st: VesperUiState) {
        val slide = st.liveSlide
        val pageText = slide?.pages?.getOrNull(slide.currentPage).orEmpty()
        val pageInfo = if (slide != null) "LIVE ${slide.currentPage + 1}/${slide.pages.size.coerceAtLeast(1)}" else "STANDBY"
        projector?.render(
            status = st.liveStatus,
            themeId = st.themeId,
            title = slide?.title.orEmpty(),
            subtitle = slide?.subtitle.orEmpty(),
            pageText = pageText,
            pageInfo = pageInfo,
            scalePercent = st.scalePercent
        )
    }

    override fun onDestroy() {
        displayManager.unregisterDisplayListener(displayListener)
        projector?.dismiss()
        super.onDestroy()
    }
}

@Composable
private fun VesperAppShell(
    initialState: VesperUiState,
    onStateUpdated: (VesperUiState) -> Unit,
    hasExternalDisplay: () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf(VesperRoute.HOME) }
    var uiState by remember { mutableStateOf(initialState) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf("Tap Check Now to check GitHub Releases.") }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    fun applyJson(raw: String) {
        val parsed = parseState(raw)
        uiState = parsed
        onStateUpdated(parsed)
    }

    LaunchedEffect(Unit) {
        VesperUpdater.checkForUpdate().onSuccess { rel ->
            updateInfo = rel
            updateStatus = if (rel.isNewer) "New version ${rel.tagName} available." else "You are on the latest version (v${BuildConfig.VERSION_NAME})."
        }
    }

    when (route) {
        VesperRoute.HOME -> VesperHomeScreen(
            state = uiState,
            updateInfo = updateInfo,
            updateStatus = updateStatus,
            downloadProgress = downloadProgress,
            onOpenChoirSync = { route = VesperRoute.CHOIRSYNC },
            onOpenWorshipPresent = { route = VesperRoute.WORSHIP_PRESENT },
            onCheckUpdate = {
                scope.launch {
                    updateStatus = "Checking GitHub Releases..."
                    VesperUpdater.checkForUpdate()
                        .onSuccess { rel ->
                            updateInfo = rel
                            updateStatus = if (rel.isNewer) "New version ${rel.tagName} ready to install." else "Up to date (v${BuildConfig.VERSION_NAME})."
                        }
                        .onFailure { updateStatus = "Check failed: ${it.message}" }
                }
            },
            onDownloadUpdate = { rel ->
                scope.launch {
                    downloadProgress = 0f
                    updateStatus = "Downloading ${rel.apkName}..."
                    VesperUpdater.downloadAndInstall(context, rel) { downloadProgress = it }
                        .onSuccess {
                            downloadProgress = null
                            updateStatus = "Installer opened for ${rel.tagName}."
                        }
                        .onFailure {
                            downloadProgress = null
                            updateStatus = "Download failed: ${it.message}"
                        }
                }
            }
        )

        VesperRoute.CHOIRSYNC -> ChoirSyncScreen(
            state = uiState,
            onApplyJson = ::applyJson,
            onBackHome = { route = VesperRoute.HOME }
        )

        VesperRoute.WORSHIP_PRESENT -> WorshipPresentScreen(
            state = uiState,
            hasExternalDisplay = hasExternalDisplay(),
            onApplyJson = ::applyJson,
            onBackHome = { route = VesperRoute.HOME }
        )
    }
}
