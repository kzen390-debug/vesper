package com.vesperworship.app

import android.content.Context
import android.graphics.Color as AndroidColor
import android.hardware.display.DisplayManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.choirsync.VesperAudioManager
import com.vesperworship.app.model.VesperUiState
import com.vesperworship.app.model.parseState
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.presentation.VesperProjector
import com.vesperworship.app.ui.ChoirSyncScreen
import com.vesperworship.app.ui.VesperEmblem
import com.vesperworship.app.ui.VesperHomeScreen
import com.vesperworship.app.ui.VesperLibraryScreen
import com.vesperworship.app.ui.WorshipPresentScreen
import com.vesperworship.app.ui.theme.ChoirCobalt
import com.vesperworship.app.ui.theme.ObsidianCanvas
import com.vesperworship.app.ui.theme.SlateElevated
import com.vesperworship.app.ui.theme.TextPrimary
import com.vesperworship.app.ui.theme.TextSecondary
import com.vesperworship.app.ui.theme.VesperTheme
import com.vesperworship.app.updater.LocalApkShareServer
import com.vesperworship.app.updater.ReleaseInfo
import com.vesperworship.app.updater.VesperUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VesperRoute { HOME, CHOIR_HOST, CHOIR_SINGER, WORSHIP_PRESENT, LIBRARY }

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
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, null)
        attachExternalDisplay()

        val dataDir = filesDir.absolutePath

        setContent {
            VesperTheme {
                VesperAppShell(
                    dataDir = dataDir,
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
        if (isFinishing || isDestroyed) return
        val displays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        if (displays.isNotEmpty()) {
            if (projector == null || projector?.display?.displayId != displays[0].displayId) {
                runCatching { projector?.dismiss() }
                projector = runCatching {
                    VesperProjector(this, displays[0]).also { it.show() }
                }.getOrNull()
            }
            syncProjector(latestState)
        } else {
            runCatching { projector?.dismiss() }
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
            scalePercent = st.scalePercent,
            sourceKind = slide?.sourceKind ?: "SCRIPTURE",
            currentPage = slide?.currentPage ?: 0,
            fontFamily = st.fontFamily,
            fontWeight = st.fontWeight,
            textAlign = st.textAlign,
            lineSpacingPct = st.lineSpacingPct,
            customBgPath = st.customBgPath
        )
    }

    override fun onDestroy() {
        VesperAudioManager.stop()
        LocalApkShareServer.stop()
        runCatching { displayManager.unregisterDisplayListener(displayListener) }
        runCatching { projector?.dismiss() }
        projector = null
        super.onDestroy()
    }
}

@Composable
private fun VesperAppShell(
    dataDir: String,
    onStateUpdated: (VesperUiState) -> Unit,
    hasExternalDisplay: () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var route by remember { mutableStateOf(VesperRoute.HOME) }
    var choirInitialMode by remember { mutableStateOf("HOST") }
    var worshipInitialTab by remember { mutableIntStateOf(0) }
    var uiState by remember { mutableStateOf(VesperUiState()) }
    var engineReady by remember { mutableStateOf(false) }
    var showSplash by remember { mutableStateOf(true) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf("Tap Check Now to check for Vesper updates.") }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    fun applyJson(raw: String) {
        val parsed = parseState(raw)
        uiState = parsed
        onStateUpdated(parsed)
    }

    // Initialize Rust core off the main thread while the animated splash plays
    LaunchedEffect(Unit) {
        val started = System.currentTimeMillis()
        val initRaw = withContext(Dispatchers.IO) { VesperNative.initEngine(dataDir) }
        applyJson(initRaw)
        engineReady = true
        val elapsed = System.currentTimeMillis() - started
        val remaining = (1100L - elapsed).coerceAtLeast(0L)
        if (remaining > 0L) delay(remaining)
        showSplash = false
    }

    LaunchedEffect(engineReady) {
        if (!engineReady) return@LaunchedEffect
        VesperUpdater.checkForUpdate().onSuccess { rel ->
            updateInfo = rel
            updateStatus = if (rel.isNewer) "New version ${rel.tagName} available." else "You are on the latest version (v${BuildConfig.VERSION_NAME})."
        }
    }

    // Prevent system back button from unexpectedly closing the app from sub-screens
    BackHandler(enabled = route != VesperRoute.HOME) {
        route = VesperRoute.HOME
    }

    Box(modifier = Modifier.fillMaxSize().background(ObsidianCanvas)) {
        if (engineReady) {
            AnimatedContent(
                targetState = route,
                transitionSpec = {
                    if (targetState != VesperRoute.HOME) {
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { it / 10 })
                            .togetherWith(fadeOut(tween(160)))
                    } else {
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { -it / 10 })
                            .togetherWith(fadeOut(tween(160)))
                    }
                },
                label = "routeTransition"
            ) { currentRoute ->
            when (currentRoute) {
                VesperRoute.HOME -> VesperHomeScreen(
                    state = uiState,
                    hasExternalDisplay = hasExternalDisplay(),
                    updateInfo = updateInfo,
                    updateStatus = updateStatus,
                    downloadProgress = downloadProgress,
                    onOpenChoirSync = { mode ->
                        choirInitialMode = mode
                        route = if (mode == "LISTENER") VesperRoute.CHOIR_SINGER else VesperRoute.CHOIR_HOST
                    },
                    onOpenWorshipPresent = { tab ->
                        worshipInitialTab = tab
                        route = VesperRoute.WORSHIP_PRESENT
                    },
                    onOpenLibrary = { route = VesperRoute.LIBRARY },
                    onCheckUpdate = {
                        scope.launch {
                            updateStatus = "Checking for updates..."
                            VesperUpdater.checkForUpdate()
                                .onSuccess { rel ->
                                    updateInfo = rel
                                    updateStatus = if (rel.isNewer) "New version ${rel.tagName} ready to install." else "Up to date (v${BuildConfig.VERSION_NAME})."
                                }
                                .onFailure { updateStatus = "Check failed: ${it.message}" }
                        }
                    },
                    onDownloadUpdate = { rel ->
                        if (downloadProgress != null) return@VesperHomeScreen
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

                VesperRoute.CHOIR_HOST -> ChoirSyncScreen(
                    state = uiState,
                    onApplyJson = ::applyJson,
                    onBackHome = { route = VesperRoute.HOME },
                    initialMode = "HOST"
                )

                VesperRoute.CHOIR_SINGER -> ChoirSyncScreen(
                    state = uiState,
                    onApplyJson = ::applyJson,
                    onBackHome = { route = VesperRoute.HOME },
                    initialMode = "LISTENER"
                )

                VesperRoute.WORSHIP_PRESENT -> WorshipPresentScreen(
                    state = uiState,
                    hasExternalDisplay = hasExternalDisplay(),
                    onApplyJson = ::applyJson,
                    onBackHome = { route = VesperRoute.HOME },
                    initialTab = worshipInitialTab
                )

                VesperRoute.LIBRARY -> VesperLibraryScreen(
                    state = uiState,
                    onApplyJson = ::applyJson,
                    onBackHome = { route = VesperRoute.HOME },
                    onOpenWorshipPresent = {
                        worshipInitialTab = 0
                        route = VesperRoute.WORSHIP_PRESENT
                    }
                )
            }
            }
        }

        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing))
        ) {
            VesperSplashScreen(engineReady = engineReady)
        }
    }
}

@Composable
private fun VesperSplashScreen(engineReady: Boolean) {
    val logoScale = remember { Animatable(0.76f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textOffsetY = remember { Animatable(14f) }
    val sheenProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
            )
        }
        delay(160)
        launch {
            textAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            textOffsetY.animateTo(0f, tween(420, easing = FastOutSlowInEasing))
        }
        delay(120)
        sheenProgress.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentAlignment = Alignment.Center
    ) {
        // Subtle radial midnight-cobalt studio glow behind emblem
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x382563EB),
                        Color(0x14133375),
                        Color.Transparent
                    ),
                    center = Offset(size.width / 2f, size.height * 0.44f),
                    radius = size.minDimension * 0.58f
                ),
                center = Offset(size.width / 2f, size.height * 0.44f),
                radius = size.minDimension * 0.58f
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .scale(logoScale.value)
                    .alpha(logoAlpha.value)
            ) {
                VesperEmblem(modifier = Modifier.size(96.dp))
                // Diagonal light sheen sweep
                Canvas(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    val p = sheenProgress.value
                    if (p in 0.01f..0.99f) {
                        val x = (p * 2.2f - 0.6f) * size.width
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, Color(0x45FFFFFF), Color.Transparent),
                                start = Offset(x - size.width * 0.25f, 0f),
                                end = Offset(x + size.width * 0.25f, size.height)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .alpha(textAlpha.value)
                    .offset(y = textOffsetY.value.dp)
            ) {
                Text(
                    text = "VESPER",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 28.sp,
                    letterSpacing = 7.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "WORSHIP  ·  REHEARSE  ·  PRESENT",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    letterSpacing = 2.2.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(28.dp))
                LinearProgressIndicator(
                    color = ChoirCobalt,
                    trackColor = SlateElevated,
                    modifier = Modifier
                        .width(128.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (engineReady) "Ready" else "Starting Rust Core…",
                    color = TextSecondary.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }
}
