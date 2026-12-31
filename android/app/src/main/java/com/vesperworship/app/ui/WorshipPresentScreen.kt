package com.vesperworship.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import com.vesperworship.app.choirsync.OnlineSongResult
import com.vesperworship.app.choirsync.OnlineSongsClient
import com.vesperworship.app.choirsync.VesperAudioManager
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.model.*
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.ui.components.*
import com.vesperworship.app.ui.theme.*
import com.vesperworship.app.updater.VesperQrCodeBox

private val StageObsidian = Color(0xFF05070B)
private val StageSmokedCard = Color(0xD9111620)
private val StageChampagne = Color(0xFFE5C185)
private val StageChampagneFill = Color(0xE6281F12)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorshipPresentScreen(
    state: VesperUiState,
    hasExternalDisplay: Boolean,
    onApplyJson: (String) -> Unit,
    onBackHome: () -> Unit,
    initialTab: Int = 0
) {
    val haptic = LocalHapticFeedback.current
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) } // 0=Bible, 1=Songs, 2=Service, 3=Themes, 4=Display
    var confirmExit by remember { mutableStateOf(false) }
    var autoPlayEnabled by remember { mutableStateOf(false) }
    var autoPlayIntervalSec by remember { mutableIntStateOf(8) }
    var showCustomIntervalDialog by remember { mutableStateOf(false) }
    var autoPlayLoop by remember { mutableStateOf(false) }
    var manualStepNonce by remember { mutableIntStateOf(0) }

    // Phase 8: Single-timer Automatic Song / Slide Presenter
    LaunchedEffect(
        autoPlayEnabled,
        autoPlayIntervalSec,
        autoPlayLoop,
        state.liveStatus,
        state.liveSlide?.title,
        state.liveSlide?.currentPage,
        state.liveSlide?.pages?.size,
        manualStepNonce
    ) {
        if (!autoPlayEnabled) return@LaunchedEffect
        val slide = state.liveSlide
        if (state.liveStatus != "LIVE" || slide == null || slide.pages.size <= 1) {
            autoPlayEnabled = false
            return@LaunchedEffect
        }
        delay(autoPlayIntervalSec * 1000L)
        if (!autoPlayEnabled) return@LaunchedEffect
        if (slide.currentPage + 1 < slide.pages.size) {
            onApplyJson(VesperNative.stepLivePage(1))
        } else if (autoPlayLoop) {
            onApplyJson(VesperNative.stepLivePage(-(slide.pages.size - 1)))
        } else {
            autoPlayEnabled = false
        }
    }

    var showCastDialog by remember { mutableStateOf(false) }
    val wpTopContext = LocalContext.current
    val outputActive = state.liveStatus == "LIVE" || state.lanRunning

    fun requestLeave() {
        if (outputActive) confirmExit = true else onBackHome()
    }

    BackHandler(enabled = outputActive) {
        confirmExit = true
    }

    VesperAmbientBackground(accent = WorshipGold) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xDB0A0E17))
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StageBouncyIconButton(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Home",
                                tint = TextPrimary
                            ) { requestLeave() }
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "Worship Present",
                                    color = Color(0xFFF8FAFC),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    letterSpacing = (-0.3).sp
                                )
                                Text(
                                    "Stage Console · Projection",
                                    color = StageChampagne,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val isCasting = hasExternalDisplay || state.lanRunning
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isCasting) StageChampagneFill else Color.White.copy(alpha = 0.08f),
                                border = BorderStroke(
                                    1.dp,
                                    if (isCasting) StageChampagne.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.clickable { showCastDialog = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        if (isCasting) Icons.Default.CastConnected else Icons.Default.Cast,
                                        contentDescription = "Cast to TV or Laptop",
                                        tint = if (isCasting) StageChampagne else TextPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "Cast",
                                        color = if (isCasting) StageChampagne else TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            StatusBadgePill(
                                label = if (hasExternalDisplay) "TV/HDMI" else if (state.lanRunning) "LAN" else "LOCAL",
                                active = isCasting,
                                activeColor = StageChampagne
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    // Framed Smoked-Glass 16:9 Live Stage Monitor
                    StagePreviewCanvas(state = state)
                    Spacer(Modifier.height(10.dp))

                    // Tactile Animated Black · Logo · Live + Slide Step Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val slide = state.liveSlide
                        StageBouncyIconButton(
                            icon = Icons.Default.ChevronLeft,
                            contentDescription = "Previous page",
                            enabled = slide != null && slide.currentPage > 0,
                            tint = if (slide != null && slide.currentPage > 0) TextPrimary else TextTertiary
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            manualStepNonce++
                            onApplyJson(VesperNative.stepLivePage(-1))
                        }

                        StageModePill(
                            label = "Black",
                            selected = state.liveStatus == "BLACKOUT",
                            activeBg = Color(0xFF000000),
                            activeFg = Color(0xFFF8FAFC),
                            activeBorder = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.weight(1f)
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onApplyJson(VesperNative.setOutputMode("BLACKOUT"))
                        }
                        StageModePill(
                            label = "Logo",
                            selected = state.liveStatus == "LOGO",
                            activeBg = StageChampagneFill,
                            activeFg = StageChampagne,
                            activeBorder = StageChampagne.copy(alpha = 0.65f),
                            modifier = Modifier.weight(1f)
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onApplyJson(VesperNative.setOutputMode("LOGO"))
                        }
                        StageModePill(
                            label = "Live",
                            selected = state.liveStatus == "LIVE",
                            activeBg = LiveRed,
                            activeFg = Color.White,
                            activeBorder = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.weight(1f)
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onApplyJson(VesperNative.setOutputMode("LIVE"))
                        }
                        StageModePill(
                            label = "Stop",
                            selected = state.liveStatus == "STANDBY",
                            activeBg = Color(0xFF1F2937),
                            activeFg = StandbyAmber,
                            activeBorder = StandbyAmber.copy(alpha = 0.55f),
                            modifier = Modifier.weight(1f)
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            autoPlayEnabled = false
                            onApplyJson(VesperNative.clearLive())
                        }

                        StageBouncyIconButton(
                            icon = Icons.Default.ChevronRight,
                            contentDescription = "Next page",
                            enabled = slide != null && slide.currentPage + 1 < slide.pages.size,
                            tint = if (slide != null && slide.currentPage + 1 < slide.pages.size) TextPrimary else TextTertiary
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            manualStepNonce++
                            onApplyJson(VesperNative.stepLivePage(1))
                        }
                    }

                    // Phase 8: Compact Automatic Song / Slide Presenter Bar
                    val liveSlide = state.liveSlide
                    if (liveSlide != null && liveSlide.pages.size > 1 && state.liveStatus == "LIVE") {
                        Spacer(Modifier.height(7.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xCC111620))
                                .border(1.dp, if (autoPlayEnabled) StageChampagne.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (autoPlayEnabled) StageChampagne else Color(0xFF1C2331),
                                modifier = Modifier.clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    autoPlayEnabled = !autoPlayEnabled
                                }
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        if (autoPlayEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Auto Slide",
                                        tint = if (autoPlayEnabled) Color(0xFF0A0D12) else StageChampagne,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        if (autoPlayEnabled) "Auto On" else "Auto",
                                        color = if (autoPlayEnabled) Color(0xFF0A0D12) else TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val presets = listOf(5, 8, 12, 18, 25)
                                presets.forEach { sec ->
                                    val sel = autoPlayIntervalSec == sec
                                    Surface(
                                        shape = RoundedCornerShape(7.dp),
                                        color = if (sel) StageChampagneFill else Color.Transparent,
                                        border = BorderStroke(1.dp, if (sel) StageChampagne.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.10f)),
                                        modifier = Modifier.clickable { autoPlayIntervalSec = sec }
                                    ) {
                                        Text(
                                            "${sec}s",
                                            color = if (sel) StageChampagne else TextSecondary,
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                val isCustom = autoPlayIntervalSec !in presets
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = if (isCustom) StageChampagneFill else Color.Transparent,
                                    border = BorderStroke(1.dp, if (isCustom) StageChampagne.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f)),
                                    modifier = Modifier.clickable { showCustomIntervalDialog = true }
                                ) {
                                    Text(
                                        if (isCustom) "${autoPlayIntervalSec}s ✎" else "Custom",
                                        color = if (isCustom) StageChampagne else TextSecondary,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = if (autoPlayLoop) StageChampagneFill else Color.Transparent,
                                border = BorderStroke(1.dp, if (autoPlayLoop) StageChampagne.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f)),
                                modifier = Modifier.clickable { autoPlayLoop = !autoPlayLoop }
                            ) {
                                Text(
                                    "Loop",
                                    color = if (autoPlayLoop) StageChampagne else TextTertiary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    FloatingStageTabDock(
                        activeTab = activeTab,
                        onSelect = { idx ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeTab = idx
                        }
                    )
                }
            }
        ) { padding ->
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    val dir = if (targetState >= initialState) 1 else -1
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { dir * (it / 16) } +
                        scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.988f))
                        .togetherWith(
                            fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -dir * (it / 20) }
                        )
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                label = "stageTab"
            ) { tab ->
                when (tab) {
                    0 -> BibleOperatorTab(state, onApplyJson)
                    1 -> SongsOperatorTab(state, onApplyJson)
                    2 -> ServiceOperatorTab(state, onApplyJson)
                    3 -> ThemesOperatorTab(state, onApplyJson)
                    else -> MoreOperatorTab(state, hasExternalDisplay, onApplyJson)
                }
            }
        }

        if (showCustomIntervalDialog) {
        var secText by remember { mutableStateOf(autoPlayIntervalSec.toString()) }
        AlertDialog(
            onDismissRequest = { showCustomIntervalDialog = false },
            containerColor = SlateCard,
            title = { Text("Custom Slide Interval", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Set how many seconds each slide stays on screen (1–300s).", color = TextSecondary, fontSize = 12.5.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val cur = (secText.toIntOrNull() ?: autoPlayIntervalSec).coerceIn(1, 300)
                                secText = (cur - 1).coerceAtLeast(1).toString()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("-1s", fontSize = 12.sp) }
                        OutlinedTextField(
                            value = secText,
                            onValueChange = { v -> secText = v.filter { it.isDigit() }.take(3) },
                            label = { Text("Seconds") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val cur = (secText.toIntOrNull() ?: autoPlayIntervalSec).coerceIn(1, 300)
                                secText = (cur + 1).coerceAtMost(300).toString()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) { Text("+1s", fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = {
                StagePrimaryPill("Apply") {
                    val parsed = secText.toIntOrNull()?.coerceIn(1, 300)
                    if (parsed != null) {
                        autoPlayIntervalSec = parsed
                        manualStepNonce++
                    }
                    showCustomIntervalDialog = false
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomIntervalDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showCastDialog) {
        val castClipboard = LocalClipboardManager.current
        val castScope = rememberCoroutineScope()
        val castLanIp = remember(showCastDialog, state.lanRunning, state.lanToken) {
            wifiOrHotspotLanIp(wpTopContext)
        }
        val castLanUrl = if (state.lanToken.isNotBlank()) "http://$castLanIp:${state.lanPort}/?token=${state.lanToken}" else "http://$castLanIp:${state.lanPort}"
        var castUrlCopied by remember(castLanUrl) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCastDialog = false },
            containerColor = Color(0xFF10151F),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (hasExternalDisplay || state.lanRunning) Icons.Default.CastConnected else Icons.Default.Cast,
                        contentDescription = null,
                        tint = StageChampagne,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text("Cast to TV & Laptop", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Text("Project clean worship lyrics while keeping controls on your phone", color = TextSecondary, fontSize = 11.5.sp)
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xCC161C27),
                        border = BorderStroke(1.dp, if (hasExternalDisplay) StageChampagne.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f))
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Smart TV / Wireless Display", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text(
                                    if (hasExternalDisplay) "CONNECTED" else "READY",
                                    color = if (hasExternalDisplay) StageChampagne else TextTertiary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                if (hasExternalDisplay) {
                                    "External display detected. Vesper is automatically projecting the clean stage screen to your TV."
                                } else {
                                    "Connect to a Smart TV, Chromecast, Miracast, or Windows Wireless Display. Vesper automatically detects it as a dedicated stage screen."
                                },
                                color = TextSecondary,
                                fontSize = 11.5.sp
                            )
                            Button(
                                onClick = {
                                    runCatching {
                                        wpTopContext.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure {
                                        runCatching {
                                            wpTopContext.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = StageChampagne, contentColor = Color(0xFF0B0E11)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Cast, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Wireless Cast Settings", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xCC161C27),
                        border = BorderStroke(1.dp, if (state.lanRunning) StageChampagne.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f))
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Laptop / TV Browser Cast", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                    Text("Open on any laptop or Smart TV browser on the same Wi-Fi", color = TextSecondary, fontSize = 11.5.sp)
                                }
                                Switch(
                                    checked = state.lanRunning,
                                    onCheckedChange = { enable ->
                                        castScope.launch {
                                            val updatedJson = withContext(Dispatchers.IO) {
                                                if (enable) VesperNative.startLanServer(state.lanPort) else VesperNative.stopLanServer()
                                                VesperNative.getStateJson()
                                            }
                                            onApplyJson(updatedJson)
                                        }
                                    }
                                )
                            }
                            if (state.lanRunning) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    VesperQrCodeBox(content = castLanUrl, size = 148.dp)
                                    if (state.lanToken.isNotBlank()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Access Code: ${state.lanToken}", color = StageChampagne, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            TextButton(onClick = { onApplyJson(VesperNative.rotateLanToken()) }) {
                                                Text("New Code", color = TextSecondary, fontSize = 11.5.sp)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF0B0E11))
                                            .border(1.dp, StageChampagne.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                            .clickable {
                                                castClipboard.setText(AnnotatedString(castLanUrl))
                                                castUrlCopied = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            castLanUrl,
                                            color = StageChampagne,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (castUrlCopied) "Copied" else "Copy", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCastDialog = false }) {
                    Text("Done", color = StageChampagne, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (confirmExit) {
            AlertDialog(
                onDismissRequest = { confirmExit = false },
                containerColor = Color(0xFF10151F),
                title = { Text("Stop Output and Return?", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
                text = { Text("Returning to Vesper Home will stop live projection and the LAN Receiver.", color = TextSecondary) },
                confirmButton = {
                    Button(
                        onClick = {
                            VesperNative.stopLanServer()
                            onApplyJson(VesperNative.clearLive())
                            confirmExit = false
                            onBackHome()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LiveRed)
                    ) { Text("Stop output and return") }
                },
                dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Stay", color = TextSecondary) } }
            )
        }
    }
}

@Composable
private fun StatusBadgePill(label: String, active: Boolean, activeColor: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) activeColor.copy(alpha = 0.16f) else Color(0xB3151B26))
            .border(1.dp, if (active) activeColor.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        VesperLivePulseDot(active = active, activeColor = activeColor, idleColor = TextTertiary, size = 6.dp)
        Text(
            label,
            color = if (active) activeColor else TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
    }
}

@Composable
private fun StageBouncyIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.88f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "stageIconScale"
    )
    Box(
        modifier = Modifier
            .size(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(Color(0xCC161C27))
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.14f else 0.05f), CircleShape)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun StagePreviewCanvas(state: VesperUiState) {
    val theme = stageThemeById(state.themeId)
    val slide = state.liveSlide
    val pageText = slide?.pages?.getOrNull(slide.currentPage).orEmpty()
    val shape = RoundedCornerShape(18.dp)
    val fontFamily = when (state.fontFamily.lowercase()) {
        "sans" -> FontFamily.SansSerif
        "mono" -> FontFamily.Monospace
        else -> FontFamily.Serif
    }
    val fontWeight = when (state.fontWeight.lowercase()) {
        "bold" -> FontWeight.Bold
        "medium" -> FontWeight.Medium
        else -> FontWeight.Normal
    }
    val textAlign = when (state.textAlign.lowercase()) {
        "left" -> TextAlign.Start
        "right" -> TextAlign.End
        else -> TextAlign.Center
    }
    val horizAlign = when (state.textAlign.lowercase()) {
        "left" -> Alignment.Start
        "right" -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    val sk = slide?.sourceKind?.uppercase().orEmpty()
    val isHymnOrSermonDeck = sk == "HYMN" || sk == "SONG" || sk == "SERMON"
    val isSermonSlide = sk == "SERMON_SLIDE"
    val isTitleSlide = (isHymnOrSermonDeck && (slide?.currentPage ?: 0) == 0) ||
        (isSermonSlide && pageText.isBlank() && !slide?.title.isNullOrBlank())
    val isLyricsOnlySlide = isHymnOrSermonDeck && (slide?.currentPage ?: 0) > 0

    val scaleFactor = (state.scalePercent.coerceIn(70, 160) / 100f)
    val lineSpacingMult = (state.lineSpacingPct.coerceIn(105, 190) / 100f)

    val customBgBitmap = produceState<ImageBitmap?>(initialValue = null, key1 = state.customBgPath) {
        value = if (state.customBgPath.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(state.customBgPath)
                    if (!f.exists()) return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, bounds)
                    var sample = 1
                    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                    while (maxDim / sample > 1280) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
                    BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }.value

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(if (state.liveStatus == "BLACKOUT") Color.Black else theme.bg)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        if (state.liveStatus == "LIVE") LiveRed.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.06f)
                    )
                ),
                shape = shape
            )
    ) {
        val density = LocalDensity.current
        val textMeasurer = rememberTextMeasurer()
        val canvasH = maxHeight.value.coerceAtLeast(120f)
        val canvasHPx = constraints.maxHeight.toFloat().coerceAtLeast(120f)
        val canvasWPx = constraints.maxWidth.toFloat().coerceAtLeast(160f)
        val availWPx = (canvasWPx * 0.88f).toInt().coerceAtLeast(80)
        val availHPx = (canvasHPx * 0.88f).toInt().coerceAtLeast(60)
        // Exact 1:1 pixel-ratio mirror of VesperProjector (HDMI) & LAN Receiver (independent of system fontScale)
        val desiredBodyPx = when {
            isTitleSlide -> canvasHPx * 0.080f * scaleFactor
            isSermonSlide -> canvasHPx * 0.072f * scaleFactor
            isLyricsOnlySlide -> canvasHPx * 0.076f * scaleFactor
            else -> canvasHPx * 0.070f * scaleFactor
        }.coerceIn(10f, canvasHPx * 0.26f)
        val desiredTitlePx = (canvasHPx * (if (isSermonSlide) 0.044f else 0.042f) * scaleFactor).coerceIn(9f, canvasHPx * 0.14f)

        // Deterministic binary-search fit: strictly monotonic as Presentation Scale moves 70% -> 160% (never shrinks backward!)
        val liveBodyText = if (isTitleSlide) pageText.ifBlank { slide?.title.orEmpty() } else pageText
        val liveHeaderText = when {
            isTitleSlide || isLyricsOnlySlide -> ""
            isSermonSlide -> slide?.title.orEmpty().trim()
            else -> {
                val t = slide?.title.orEmpty()
                val sub = slide?.subtitle.orEmpty()
                if (sub.isNotBlank()) "$t · $sub" else t
            }
        }
        val bodyWeight = if (isTitleSlide) FontWeight.Bold else fontWeight
        val shrinkMult = remember(
            state.liveStatus,
            liveBodyText,
            liveHeaderText,
            desiredBodyPx,
            desiredTitlePx,
            availWPx,
            availHPx,
            fontFamily,
            bodyWeight,
            lineSpacingMult
        ) {
            if (state.liveStatus != "LIVE" || liveBodyText.isBlank()) {
                1f
            } else {
                val titleGapPx = if (liveHeaderText.isNotBlank()) (canvasHPx * 0.025f).toInt() else 0
                fun fits(mult: Float): Boolean {
                    val bPx = (desiredBodyPx * mult).coerceAtLeast(9f)
                    val tPx = (desiredTitlePx * mult).coerceAtLeast(8f)
                    val bSp = with(density) { bPx.toSp() }
                    val bLh = with(density) { (bPx * lineSpacingMult).toSp() }
                    val tSp = with(density) { tPx.toSp() }
                    val tLh = with(density) { (tPx * 1.2f).toSp() }
                    val tH = if (liveHeaderText.isNotBlank()) {
                        textMeasurer.measure(
                            text = liveHeaderText,
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Bold,
                                fontSize = tSp,
                                lineHeight = tLh,
                                textAlign = textAlign
                            ),
                            constraints = Constraints(maxWidth = availWPx)
                        ).size.height + titleGapPx
                    } else 0
                    val bRes = textMeasurer.measure(
                        text = liveBodyText,
                        style = TextStyle(
                            fontFamily = fontFamily,
                            fontWeight = bodyWeight,
                            fontSize = bSp,
                            lineHeight = bLh,
                            textAlign = textAlign
                        ),
                        constraints = Constraints(maxWidth = availWPx)
                    )
                    return (tH + bRes.size.height) <= availHPx
                }
                if (fits(1f)) {
                    1f
                } else {
                    var lo = 0.25f
                    var hi = 1f
                    var best = 0.25f
                    for (i in 0 until 12) {
                        val mid = (lo + hi) * 0.5f
                        if (fits(mid)) {
                            best = mid
                            lo = mid
                        } else {
                            hi = mid
                        }
                    }
                    best
                }
            }
        }

        val effectiveBodyPx = (desiredBodyPx * shrinkMult).coerceAtLeast(9f)
        val effectiveTitlePx = (desiredTitlePx * shrinkMult).coerceAtLeast(8f)
        val effectiveBodySp = with(density) { effectiveBodyPx.toSp() }
        val effectiveBodyLineHeight = with(density) { (effectiveBodyPx * lineSpacingMult).toSp() }
        val effectiveTitleSp = with(density) { effectiveTitlePx.toSp() }
        val effectiveTitleLineHeight = with(density) { (effectiveTitlePx * 1.2f).toSp() }

        if (customBgBitmap != null && state.liveStatus != "BLACKOUT") {
            Image(
                bitmap = customBgBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().background(Color(0x8806090E)))
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = (maxWidth * 0.06f), vertical = (maxHeight * 0.055f))
        ) {
            // Minimal live status indicator only when NOT live (so LIVE preview cleanly mirrors monitor)
            if (state.liveStatus != "LIVE") {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.42f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dotColor = when (state.liveStatus) {
                        "BLACKOUT" -> TextTertiary
                        "LOGO" -> StageChampagne
                        else -> StandbyAmber
                    }
                    VesperLivePulseDot(active = false, activeColor = dotColor, idleColor = dotColor, size = 6.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        state.liveStatus,
                        color = Color(0xFFF8FAFC),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(),
                horizontalAlignment = if (state.liveStatus == "LIVE") horizAlign else Alignment.CenterHorizontally
            ) {
                when (state.liveStatus) {
                    "BLACKOUT" -> Text("Audience screen blacked out", color = TextTertiary, fontSize = 12.sp)
                    "LOGO" -> {
                        VesperEmblem(modifier = Modifier.size((canvasH * 0.18f).dp), cornerRadius = 11.dp)
                        Spacer(Modifier.height(6.dp))
                        Text("VESPER", color = theme.accent, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, fontSize = with(density) { (canvasHPx * 0.065f).toSp() })
                        Spacer(Modifier.height(2.dp))
                        Text("WORSHIP · REHEARSE · PRESENT", color = theme.text.copy(alpha = 0.72f), fontSize = with(density) { (canvasHPx * 0.036f).toSp() }, letterSpacing = 1.4.sp)
                    }
                    "LIVE" -> {
                        val title = slide?.title.orEmpty()
                        val subtitle = slide?.subtitle.orEmpty()
                        when {
                            isTitleSlide -> {
                                Text(
                                    text = pageText.ifBlank { title },
                                    color = theme.accent,
                                    fontFamily = fontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = effectiveBodySp,
                                    lineHeight = effectiveBodyLineHeight,
                                    textAlign = textAlign,
                                    softWrap = true,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            isSermonSlide -> {
                                val heading = title.trim()
                                if (heading.isNotBlank()) {
                                    Text(
                                        text = heading,
                                        color = theme.accent,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = effectiveTitleSp,
                                        lineHeight = effectiveTitleLineHeight,
                                        textAlign = textAlign,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height((canvasH * 0.025f).dp))
                                }
                                Text(
                                    text = pageText,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = fontWeight,
                                    fontSize = effectiveBodySp,
                                    lineHeight = effectiveBodyLineHeight,
                                    textAlign = textAlign,
                                    softWrap = true,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            isLyricsOnlySlide -> {
                                Text(
                                    text = pageText,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = fontWeight,
                                    fontSize = effectiveBodySp,
                                    lineHeight = effectiveBodyLineHeight,
                                    textAlign = textAlign,
                                    softWrap = true,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            else -> {
                                val headerText = if (subtitle.isNotBlank()) "$title · $subtitle" else title
                                if (headerText.isNotBlank()) {
                                    Text(
                                        text = headerText,
                                        color = theme.accent,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = effectiveTitleSp,
                                        lineHeight = effectiveTitleLineHeight,
                                        textAlign = textAlign,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height((canvasH * 0.022f).dp))
                                }
                                Text(
                                    text = pageText,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = fontWeight,
                                    fontSize = effectiveBodySp,
                                    lineHeight = effectiveBodyLineHeight,
                                    textAlign = textAlign,
                                    softWrap = true,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    else -> Text(
                        "Standby — Select a verse or song to go live",
                        color = theme.text.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun StageModePill(
    label: String,
    selected: Boolean,
    activeBg: Color,
    activeFg: Color,
    activeBorder: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "modeScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) activeBg else Color(0xCC161C27),
        animationSpec = tween(180),
        label = "modeBg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) activeFg else Color(0xFF94A3B8),
        animationSpec = tween(180),
        label = "modeFg"
    )
    val shape = RoundedCornerShape(50)

    Box(
        modifier = modifier
            .height(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(bgColor)
            .border(1.dp, if (selected) activeBorder else Color.White.copy(alpha = 0.12f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = fgColor, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}

@Composable
private fun FloatingStageTabDock(
    activeTab: Int,
    onSelect: (Int) -> Unit
) {
    val tabs = listOf(
        Triple("Bible", Icons.Default.MenuBook, 0),
        Triple("Songs", Icons.Default.MusicNote, 1),
        Triple("Service", Icons.Default.FormatListNumbered, 2),
        Triple("Customize", Icons.Default.Tune, 3),
        Triple("Display", Icons.Default.Tv, 4)
    )
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xEB151A24), Color(0xF20B0F17))))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f))),
                shape = shape
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { (label, icon, idx) ->
            val selected = activeTab == idx
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.90f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                label = "tabScale_$idx"
            )
            val tint by animateColorAsState(
                targetValue = if (selected) StageChampagne else Color(0xFF94A3B8),
                animationSpec = tween(180),
                label = "tabTint_$idx"
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (selected) StageChampagne.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(interactionSource = interaction, indication = null) { onSelect(idx) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
                Spacer(Modifier.height(2.dp))
                Text(label, color = tint, fontSize = 10.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun StagePrimaryPill(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "primaryPillScale"
    )
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(50))
            .background(Brush.verticalGradient(listOf(Color(0xEB352817), StageChampagneFill)))
            .border(1.dp, StageChampagne.copy(alpha = 0.65f), RoundedCornerShape(50))
            .clickable(interactionSource = interaction, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = StageChampagne, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

private data class BibleBookInfo(
    val en: String,
    val tag: String,
    val hil: String,
    val chapters: Int,
    val isNt: Boolean
) {
    fun displayName(translation: String): String = when (translation.uppercase()) {
        "TAG", "TAB" -> tag
        "HIL" -> hil
        else -> en
    }
}

private val CANON_66_BOOKS = listOf(
    BibleBookInfo("Genesis", "Genesis", "Genesis", 50, false),
    BibleBookInfo("Exodus", "Exodo", "Exodus", 40, false),
    BibleBookInfo("Leviticus", "Levitico", "Leviticus", 27, false),
    BibleBookInfo("Numbers", "Mga Bilang", "Numero", 36, false),
    BibleBookInfo("Deuteronomy", "Deuteronomio", "Deuteronomio", 34, false),
    BibleBookInfo("Joshua", "Josue", "Josue", 24, false),
    BibleBookInfo("Judges", "Mga Hukom", "Hukom", 21, false),
    BibleBookInfo("Ruth", "Ruth", "Ruth", 4, false),
    BibleBookInfo("1 Samuel", "1 Samuel", "1 Samuel", 31, false),
    BibleBookInfo("2 Samuel", "2 Samuel", "2 Samuel", 24, false),
    BibleBookInfo("1 Kings", "1 Mga Hari", "1 Hari", 22, false),
    BibleBookInfo("2 Kings", "2 Mga Hari", "2 Hari", 25, false),
    BibleBookInfo("1 Chronicles", "1 Mga Cronica", "1 Cronica", 29, false),
    BibleBookInfo("2 Chronicles", "2 Mga Cronica", "2 Cronica", 36, false),
    BibleBookInfo("Ezra", "Ezra", "Ezra", 10, false),
    BibleBookInfo("Nehemiah", "Nehemias", "Nehemias", 13, false),
    BibleBookInfo("Esther", "Ester", "Ester", 10, false),
    BibleBookInfo("Job", "Job", "Job", 42, false),
    BibleBookInfo("Psalms", "Mga Awit", "Salmo", 150, false),
    BibleBookInfo("Proverbs", "Mga Kawikaan", "Hulubaton", 31, false),
    BibleBookInfo("Ecclesiastes", "Eclesiastes", "Manugwali", 12, false),
    BibleBookInfo("Song of Solomon", "Awit ng mga Awit", "Kanta", 8, false),
    BibleBookInfo("Isaiah", "Isaias", "Isaias", 66, false),
    BibleBookInfo("Jeremiah", "Jeremias", "Jeremias", 52, false),
    BibleBookInfo("Lamentations", "Mga Panaghoy", "Panalambiton", 5, false),
    BibleBookInfo("Ezekiel", "Ezekiel", "Ezekiel", 48, false),
    BibleBookInfo("Daniel", "Daniel", "Daniel", 12, false),
    BibleBookInfo("Hosea", "Oseas", "Hoseas", 14, false),
    BibleBookInfo("Joel", "Joel", "Joel", 3, false),
    BibleBookInfo("Amos", "Amos", "Amos", 9, false),
    BibleBookInfo("Obadiah", "Obadias", "Obadias", 1, false),
    BibleBookInfo("Jonah", "Jonas", "Jonas", 4, false),
    BibleBookInfo("Micah", "Mikas", "Micas", 7, false),
    BibleBookInfo("Nahum", "Nahum", "Nahum", 3, false),
    BibleBookInfo("Habakkuk", "Habacuc", "Habakuk", 3, false),
    BibleBookInfo("Zephaniah", "Sofonias", "Zefanias", 3, false),
    BibleBookInfo("Haggai", "Hagai", "Haggai", 2, false),
    BibleBookInfo("Zechariah", "Zacarias", "Zacarias", 14, false),
    BibleBookInfo("Malachi", "Malakias", "Malakias", 4, false),
    BibleBookInfo("Matthew", "Mateo", "Mateo", 28, true),
    BibleBookInfo("Mark", "Marcos", "Marcos", 16, true),
    BibleBookInfo("Luke", "Lucas", "Lucas", 24, true),
    BibleBookInfo("John", "Juan", "Juan", 21, true),
    BibleBookInfo("Acts", "Mga Gawa", "Binuhatan", 28, true),
    BibleBookInfo("Romans", "Mga Taga-Roma", "Roma", 16, true),
    BibleBookInfo("1 Corinthians", "1 Mga Taga-Corinto", "1 Corinto", 16, true),
    BibleBookInfo("2 Corinthians", "2 Mga Taga-Corinto", "2 Corinto", 13, true),
    BibleBookInfo("Galatians", "Mga Taga-Galacia", "Galacia", 6, true),
    BibleBookInfo("Ephesians", "Mga Taga-Efeso", "Efeso", 6, true),
    BibleBookInfo("Philippians", "Mga Taga-Filipos", "Filipos", 4, true),
    BibleBookInfo("Colossians", "Mga Taga-Colosas", "Colosas", 4, true),
    BibleBookInfo("1 Thessalonians", "1 Mga Taga-Tesalonica", "1 Tesalonica", 5, true),
    BibleBookInfo("2 Thessalonians", "2 Mga Taga-Tesalonica", "2 Tesalonica", 3, true),
    BibleBookInfo("1 Timothy", "1 Timoteo", "1 Timoteo", 6, true),
    BibleBookInfo("2 Timothy", "2 Timoteo", "2 Timoteo", 4, true),
    BibleBookInfo("Titus", "Tito", "Tito", 3, true),
    BibleBookInfo("Philemon", "Filemon", "Filemon", 1, true),
    BibleBookInfo("Hebrews", "Mga Hebreo", "Hebreo", 13, true),
    BibleBookInfo("James", "Santiago", "Santiago", 5, true),
    BibleBookInfo("1 Peter", "1 Pedro", "1 Pedro", 5, true),
    BibleBookInfo("2 Peter", "2 Pedro", "2 Pedro", 3, true),
    BibleBookInfo("1 John", "1 Juan", "1 Juan", 5, true),
    BibleBookInfo("2 John", "2 Juan", "2 Juan", 1, true),
    BibleBookInfo("3 John", "3 Juan", "3 Juan", 1, true),
    BibleBookInfo("Jude", "Judas", "Judas", 1, true),
    BibleBookInfo("Revelation", "Apocalipsis", "Pahayag", 22, true)
)

@Composable
private fun BibleOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    OrganizedBibleBrowser(
        state = state,
        onApply = onApply,
        isStageMode = true
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OrganizedBibleBrowser(
    state: VesperUiState,
    onApply: (String) -> Unit,
    isStageMode: Boolean
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val verseListState = rememberLazyListState()

    var query by remember { mutableStateOf("") }
    var translation by remember { mutableStateOf("KJV") }
    var versionMenuOpen by remember { mutableStateOf(false) }

    // Organized Books -> Collapsible Chapters -> Collapsible Verse Jump state
    var otExpanded by remember { mutableStateOf(true) }
    var ntExpanded by remember { mutableStateOf(true) }
    var expandedBookEn by remember { mutableStateOf<String?>(null) }
    var activeBook by remember { mutableStateOf<BibleBookInfo?>(null) }
    var activeChapter by remember { mutableIntStateOf(1) }
    var showChapterPicker by remember { mutableStateOf(false) }
    var showVersePicker by remember { mutableStateOf(false) }
    var bibleBarExpanded by remember { mutableStateOf(false) }
    var selectedVerses by remember { mutableStateOf<List<VerseUi>>(emptyList()) }

    fun toggleVerseSelection(verse: VerseUi) {
        selectedVerses = if (selectedVerses.any { it.id == verse.id }) {
            selectedVerses.filterNot { it.id == verse.id }
        } else {
            selectedVerses + verse
        }
    }

    fun combinedSelection(): Triple<String, String, String> {
        val list = selectedVerses
        if (list.isEmpty()) return Triple("", "", "")
        val subtitle = list.map { it.translation }.distinct().joinToString(" · ")
        if (list.size == 1) {
            return Triple(list.first().reference, subtitle, list.first().text)
        }
        val parsed = list.map { v ->
            val colon = v.reference.lastIndexOf(':')
            if (colon > 0) {
                Triple(v.reference.substring(0, colon), v.reference.substring(colon + 1).trim(), v)
            } else {
                Triple(v.reference, "", v)
            }
        }
        val chapters = parsed.map { it.first }.distinct()
        return if (chapters.size == 1 && parsed.all { it.second.toIntOrNull() != null }) {
            val sorted = parsed.sortedBy { it.second.toInt() }
            val nums = sorted.map { it.second.toInt() }
            val isContiguous = nums.zipWithNext().all { (a, b) -> b == a + 1 }
            val rangeLabel = if (isContiguous) "${nums.first()}–${nums.last()}" else nums.joinToString(", ")
            val title = "${chapters.first()}:$rangeLabel"
            val body = sorted.joinToString("\n") { "${it.second} ${it.third.text}" }
            Triple(title, subtitle, body)
        } else {
            val title = list.map { it.reference }.distinct().joinToString(" · ")
            val body = list.joinToString("\n") { "${it.reference} — ${it.text}" }
            Triple(title, subtitle, body)
        }
    }

    val effectiveQuery = when {
        query.isNotBlank() -> query
        activeBook != null -> activeBook?.let { "${it.displayName(translation)} $activeChapter" }.orEmpty()
        else -> ""
    }

    val verses = remember(effectiveQuery, translation) {
        if (effectiveQuery.isBlank()) emptyList()
        else parseVerses(VesperNative.searchScripture(effectiveQuery, translation))
    }

    Column(Modifier.fillMaxSize()) {
        // Compact single row: Search Bar + Collapsible Version Dropdown
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD9111620))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("Search book, ref, or keyword...", color = TextTertiary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(StageChampagne),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Clear",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp).clickable { query = "" }
                    )
                }
            }

            Box {
                Row(
                    modifier = Modifier
                        .height(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StageChampagneFill)
                        .border(1.dp, StageChampagne.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                        .clickable { versionMenuOpen = true }
                        .padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(translation, color = StageChampagne, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Bible Version", tint = StageChampagne, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(
                    expanded = versionMenuOpen,
                    onDismissRequest = { versionMenuOpen = false },
                    modifier = Modifier.background(Color(0xFF121824))
                ) {
                    listOf(
                        "KJV" to "KJV (English)",
                        "TAG" to "TAG (Tagalog ADB)",
                        "HIL" to "HIL (Hiligaynon)",
                        "ALL" to "All Versions"
                    ).forEach { (code, label) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    label,
                                    color = if (translation == code) StageChampagne else TextPrimary,
                                    fontWeight = if (translation == code) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                translation = code
                                versionMenuOpen = false
                            }
                        )
                    }
                }
            }
        }

        // UNIFIED 1-COLLAPSIBLE BAR: Combines Preview / Go Live + Books / Chapter / Verse into one sleek collapsible header
        val hasSelection = isStageMode && selectedVerses.isNotEmpty()
        val hasPreview = isStageMode && !hasSelection && state.preview != null
        val inChapterView = query.isBlank() && activeBook != null
        if (hasSelection || hasPreview || inChapterView) {
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (hasSelection || hasPreview) StageChampagneFill else Color(0xCC161C27))
                    .border(
                        1.dp,
                        if (hasSelection || hasPreview) StageChampagne.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.14f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { bibleBarExpanded = !bibleBarExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val currentPreview = state.preview
                        val currentBook = activeBook
                        val summaryLabel = when {
                            hasSelection -> "${selectedVerses.size} selected"
                            hasPreview && currentPreview != null -> "Preview: ${currentPreview.title}"
                            inChapterView && currentBook != null -> "${currentBook.displayName(translation)} $activeChapter"
                            else -> "Scripture Controls"
                        }
                        Text(
                            summaryLabel,
                            color = StageChampagne,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            if (bibleBarExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Toggle Controls",
                            tint = StageChampagne,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (hasSelection) {
                        StagePrimaryPill("Go Live") {
                            val (t, s, b) = combinedSelection()
                            onApply(VesperNative.publishDirect(t, s, b, "SCRIPTURE"))
                            selectedVerses = emptyList()
                        }
                    } else if (hasPreview) {
                        StagePrimaryPill("Go Live") { onApply(VesperNative.publishPreview()) }
                    }
                }

                AnimatedVisibility(visible = bibleBarExpanded, enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, easing = FastOutSlowInEasing)), exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(160, easing = FastOutSlowInEasing))) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasSelection) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "+ Service",
                                    color = TextPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .clickable {
                                            val (t, s, b) = combinedSelection()
                                            onApply(VesperNative.addServiceItem("SCRIPTURE", t, s, b))
                                            selectedVerses = emptyList()
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                                Text(
                                    "Clear Selection",
                                    color = TextSecondary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.clickable { selectedVerses = emptyList() }
                                )
                            }
                        }
                        val chapterBook = if (inChapterView) activeBook else null
                        if (chapterBook != null) {
                            val book = chapterBook
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xCC161C27))
                                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                        .clickable {
                                            activeBook = null
                                            showChapterPicker = false
                                            showVersePicker = false
                                            bibleBarExpanded = false
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Books", tint = TextPrimary, modifier = Modifier.size(13.dp))
                                    Text("Books", color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (showChapterPicker) StageChampagneFill else Color(0xCC161C27))
                                            .border(1.dp, if (showChapterPicker) StageChampagne else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                            .clickable {
                                                showChapterPicker = !showChapterPicker
                                                if (showChapterPicker) showVersePicker = false
                                            }
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text("${book.displayName(translation)} $activeChapter", color = StageChampagne, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Icon(if (showChapterPicker) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = "Chapters", tint = StageChampagne, modifier = Modifier.size(14.dp))
                                    }
                                    if (verses.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(if (showVersePicker) StageChampagneFill else Color(0xCC161C27))
                                                .border(1.dp, if (showVersePicker) StageChampagne else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                                .clickable {
                                                    showVersePicker = !showVersePicker
                                                    if (showVersePicker) showChapterPicker = false
                                                }
                                                .padding(horizontal = 9.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text("Verse (${verses.size})", color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                            Icon(if (showVersePicker) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = "Verses", tint = TextSecondary, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // MODE 1: Default Organized 66-Book List with Collapsible OT/NT & Collapsible Chapter Grids
        if (query.isBlank() && activeBook == null) {
            val otBooks = remember { CANON_66_BOOKS.filter { !it.isNt } }
            val ntBooks = remember { CANON_66_BOOKS.filter { it.isNt } }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item(key = "ot_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xCC161C27))
                            .clickable { otExpanded = !otExpanded }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("OLD TESTAMENT (39 BOOKS)", color = StageChampagne, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                        Icon(
                            if (otExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = StageChampagne,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (otExpanded) {
                    items(otBooks, key = { "ot_${it.en}" }) { book ->
                        CollapsibleBookRow(
                            book = book,
                            translation = translation,
                            expanded = expandedBookEn == book.en,
                            onToggle = { expandedBookEn = if (expandedBookEn == book.en) null else book.en },
                            onSelectChapter = { ch ->
                                activeBook = book
                                activeChapter = ch
                                showChapterPicker = false
                                showVersePicker = false
                            }
                        )
                    }
                }

                item(key = "nt_header") {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xCC161C27))
                            .clickable { ntExpanded = !ntExpanded }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("NEW TESTAMENT (27 BOOKS)", color = StageChampagne, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                        Icon(
                            if (ntExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = StageChampagne,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (ntExpanded) {
                    items(ntBooks, key = { "nt_${it.en}" }) { book ->
                        CollapsibleBookRow(
                            book = book,
                            translation = translation,
                            expanded = expandedBookEn == book.en,
                            onToggle = { expandedBookEn = if (expandedBookEn == book.en) null else book.en },
                            onSelectChapter = { ch ->
                                activeBook = book
                                activeChapter = ch
                                showChapterPicker = false
                                showVersePicker = false
                            }
                        )
                    }
                }
            }
        } else {
            // MODE 2: Active Chapter View (with Collapsible Chapter & Verse Jump Pickers) OR Search Results
            val currentActiveBook = if (query.isBlank()) activeBook else null
            if (currentActiveBook != null) {
                val book = currentActiveBook


                // Collapsible Chapter Grid
                AnimatedVisibility(visible = showChapterPicker, enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, easing = FastOutSlowInEasing)), exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(160, easing = FastOutSlowInEasing))) {
                    NumberPillGrid(
                        count = book.chapters,
                        selected = activeChapter,
                        onSelect = { ch ->
                            activeChapter = ch
                            showChapterPicker = false
                            scope.launch { verseListState.scrollToItem(0) }
                        }
                    )
                }

                // Collapsible Verse Jump Grid
                AnimatedVisibility(visible = showVersePicker, enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, easing = FastOutSlowInEasing)), exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(160, easing = FastOutSlowInEasing))) {
                    NumberPillGrid(
                        count = verses.size,
                        selected = -1,
                        onSelect = { vIdx ->
                            showVersePicker = false
                            scope.launch { verseListState.animateScrollToItem((vIdx - 1).coerceIn(0, (verses.size - 1).coerceAtLeast(0))) }
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            LazyColumn(
                state = verseListState,
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(verses, key = { it.id }) { verse ->
                    val selIdx = selectedVerses.indexOfFirst { it.id == verse.id }
                    val isSelected = selIdx >= 0
                    val isPreviewed = isStageMode && state.preview?.title == verse.reference && selectedVerses.isEmpty()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            isSelected -> Color(0xEB281F12)
                            isPreviewed -> Color(0xE01B1915)
                            else -> StageSmokedCard
                        },
                        border = BorderStroke(
                            width = if (isSelected || isPreviewed) 1.4.dp else 1.dp,
                            color = when {
                                isSelected -> StageChampagne
                                isPreviewed -> StageChampagne.copy(alpha = 0.45f)
                                else -> Color.White.copy(alpha = 0.09f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    if (!isStageMode) return@combinedClickable
                                    if (selectedVerses.isNotEmpty()) {
                                        toggleVerseSelection(verse)
                                    } else {
                                        onApply(VesperNative.setPreview(verse.reference, verse.translation, verse.text, "SCRIPTURE"))
                                    }
                                },
                                onLongClick = {
                                    if (!isStageMode) return@combinedClickable
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    toggleVerseSelection(verse)
                                }
                            )
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(StageChampagne)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("${selIdx + 1}", color = StageObsidian, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text("${verse.reference}  ·  ${verse.translation}", color = StageChampagne, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                }
                                if (isStageMode) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "+ Service",
                                            fontSize = 11.sp,
                                            color = TextSecondary,
                                            modifier = Modifier.clickable {
                                                onApply(VesperNative.addServiceItem("SCRIPTURE", verse.reference, verse.translation, verse.text))
                                            }
                                        )
                                        Text(
                                            "Live",
                                            fontSize = 11.sp,
                                            color = StageChampagne,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable {
                                                onApply(VesperNative.publishDirect(verse.reference, verse.translation, verse.text, "SCRIPTURE"))
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                verse.text,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                maxLines = if (isStageMode) 4 else Int.MAX_VALUE,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleBookRow(
    book: BibleBookInfo,
    translation: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelectChapter: (Int) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (expanded) Color(0xE6161C27) else StageSmokedCard,
        border = BorderStroke(1.dp, if (expanded) StageChampagne.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    book.displayName(translation),
                    color = if (expanded) StageChampagne else TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${book.chapters} ch", color = TextTertiary, fontSize = 11.5.sp)
                    Icon(
                        if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = if (expanded) StageChampagne else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            AnimatedVisibility(visible = expanded, enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, easing = FastOutSlowInEasing)), exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(160, easing = FastOutSlowInEasing))) {
                NumberPillGrid(
                    count = book.chapters,
                    selected = -1,
                    onSelect = onSelectChapter,
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun NumberPillGrid(
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = (1..count).chunked(6)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xCC0A0E17))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        rows.forEach { rowNums ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowNums.forEach { num ->
                    val isSel = num == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSel) StageChampagne else Color(0xCC161C27))
                            .border(1.dp, if (isSel) StageChampagne else Color.White.copy(alpha = 0.10f), RoundedCornerShape(9.dp))
                            .clickable { onSelect(num) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$num",
                            color = if (isSel) StageObsidian else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                repeat(6 - rowNums.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SongsOperatorTab(state: VesperUiState, onApply: (String) -> Unit, isLibraryMode: Boolean = false) {
    val scope = rememberCoroutineScope()
    var songSourceTab by remember { mutableIntStateOf(0) } // 0 = Local Songs, 1 = Online Songs
    var showAdd by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var viewingHymn by remember { mutableStateOf<HymnUi?>(null) }
    var viewingOnlineSong by remember { mutableStateOf<OnlineSongResult?>(null) }
    var editingHymn by remember { mutableStateOf<HymnUi?>(null) }

    var onlineQuery by remember { mutableStateOf("") }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    var onlineResults by remember { mutableStateOf<List<OnlineSongResult>>(emptyList()) }
    var onlineSearched by remember { mutableStateOf(false) }

    val filteredHymns = remember(state.hymns, search) {
        if (search.isBlank()) state.hymns
        else state.hymns.filter {
            it.title.contains(search, ignoreCase = true) ||
                it.author.contains(search, ignoreCase = true) ||
                it.body.contains(search, ignoreCase = true)
        }
    }
    val localSongKeySet = remember(state.hymns) { state.hymns.map { "${it.title.trim().lowercase()}|${it.author.trim().lowercase()}" }.toSet() }
    var savedOnlineIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var onlineArtist by remember { mutableStateOf("") }

    fun runOnlineSearch() {
        val q = onlineQuery.trim()
        val a = onlineArtist.trim()
        if (q.isEmpty() && a.isEmpty()) return
        onlineLoading = true
        onlineError = null
        onlineSearched = true
        scope.launch {
            OnlineSongsClient.searchSongs(q, a)
                .onSuccess { list -> onlineResults = list }
                .onFailure { err ->
                    onlineResults = emptyList()
                    onlineError = err.message ?: "Unable to reach online song catalog. Check your internet connection."
                }
            onlineLoading = false
        }
    }

    val openLocalHymn = viewingHymn?.let { opened ->
        state.hymns.firstOrNull { it.id == opened.id } ?: opened
    }
    val openOnlineSong = viewingOnlineSong
    val hasOpenSongPage = openLocalHymn != null || openOnlineSong != null

    BackHandler(enabled = hasOpenSongPage) {
        viewingHymn = null
        viewingOnlineSong = null
    }

    if (hasOpenSongPage) {
        val pageTitle = openLocalHymn?.title ?: openOnlineSong?.title.orEmpty()
        val pageAuthor = openLocalHymn?.author?.ifBlank { "Classic Hymnal" }
            ?: listOf(openOnlineSong?.artist.orEmpty(), openOnlineSong?.album.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "Online Catalog" }
        val pageBody = openLocalHymn?.body ?: openOnlineSong?.let {
            OnlineSongsClient.formatLyricsIntoStanzas(it.plainLyrics.ifBlank { it.syncedLyrics })
        }.orEmpty()
        val pageStanzas = remember(pageBody) {
            pageBody.replace("\r\n", "\n")
                .split(Regex("\n\\s*\n"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(pageBody.trim()).filter { it.isNotEmpty() } }
        }
        val onlineSongKey = openOnlineSong?.let {
            "${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}"
        }
        val onlineAlreadySaved = openOnlineSong != null && (
            savedOnlineIds.contains(openOnlineSong.id) ||
                (onlineSongKey != null && localSongKeySet.contains(onlineSongKey))
            )

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StageSmokedCard,
                border = BorderStroke(1.dp, StageChampagne.copy(alpha = 0.24f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier.clickable {
                                viewingHymn = null
                                viewingOnlineSong = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to Songs",
                                    tint = StageChampagne,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text("Songs", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                pageTitle,
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                pageAuthor,
                                color = StageChampagne,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (openLocalHymn != null) {
                            IconButton(onClick = { editingHymn = openLocalHymn }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Lyrics", tint = StageChampagne, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (openOnlineSong != null && !onlineAlreadySaved && pageBody.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    savedOnlineIds = savedOnlineIds + openOnlineSong.id
                                    onApply(VesperNative.upsertHymn("", openOnlineSong.title.trim(), openOnlineSong.artist.trim(), pageBody))
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Save Offline", fontSize = 12.sp)
                            }
                        } else if (onlineAlreadySaved) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0x2810B981),
                                border = BorderStroke(1.dp, Color(0x6610B981))
                            ) {
                                Text(
                                    "Saved Offline",
                                    color = Color(0xFF34D399),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (!isLibraryMode && pageBody.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    onApply(VesperNative.addServiceItem("HYMN", pageTitle.trim(), pageAuthor.trim(), pageBody))
                                }
                            ) {
                                Text("+ Service", fontSize = 12.sp, color = TextSecondary)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (pageBody.isNotBlank()) {
                            StagePrimaryPill("Show Live") {
                                onApply(VesperNative.publishDirect(pageTitle.trim(), pageAuthor.trim(), pageBody, "HYMN"))
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 18.dp)
            ) {
                items(pageStanzas.withIndex().toList(), key = { it.index }) { indexed ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StageSmokedCard,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.11f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "STANZA ${indexed.index + 1} OF ${pageStanzas.size}",
                                color = StageChampagne.copy(alpha = 0.85f),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                indexed.value,
                                color = TextPrimary,
                                fontFamily = FontFamily.Serif,
                                fontSize = 16.5.sp,
                                lineHeight = 25.sp
                            )
                        }
                    }
                }
            }
        }
    } else {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xD9111620))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("Local (${state.hymns.size})", "Online").forEachIndexed { idx, label ->
                    val sel = songSourceTab == idx
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (sel) StageChampagneFill else Color.Transparent,
                        border = if (sel) BorderStroke(1.dp, StageChampagne.copy(alpha = 0.55f)) else null,
                        modifier = Modifier.clickable { songSourceTab = idx }
                    ) {
                        Text(
                            label,
                            color = if (sel) StageChampagne else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (songSourceTab == 0 && state.canUndoHymn) {
                    OutlinedButton(onClick = { onApply(VesperNative.undoRemoveHymn()) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("Undo", fontSize = 11.5.sp)
                    }
                }
                if (songSourceTab == 0) {
                    StagePrimaryPill(if (showAdd) "Close" else "+ Add Song") { showAdd = !showAdd }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (songSourceTab == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD9111620))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (search.isEmpty()) {
                        Text("Search local songs & hymns...", color = TextTertiary, fontSize = 13.sp)
                    }
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
                        cursorBrush = SolidColor(StageChampagne),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (search.isNotEmpty()) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp).clickable { search = "" })
                }
            }
            if (showAdd) {
                Spacer(Modifier.height(8.dp))
                GlassSurface(shape = RoundedCornerShape(16.dp), tint = StageSmokedCard, accentBorder = StageChampagne, borderAlpha = 0.25f) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Song Title") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Author / Rights") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Lyrics (blank line = new slide)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            StagePrimaryPill("Save Song") {
                                if (title.isNotBlank() && body.isNotBlank()) {
                                    onApply(VesperNative.upsertHymn("", title.trim(), author.trim(), body.trim()))
                                    title = ""; author = ""; body = ""; showAdd = false
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
                items(filteredHymns, key = { it.id }) { hymn ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StageSmokedCard,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                        modifier = Modifier.fillMaxWidth().clickable { viewingHymn = hymn }
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(hymn.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                    Text(hymn.author.ifBlank { "Classic Hymnal" }, color = TextSecondary, fontSize = 11.5.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { editingHymn = hymn }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit Lyrics", tint = StageChampagne, modifier = Modifier.size(17.dp))
                                    }
                                    IconButton(onClick = { onApply(VesperNative.removeHymn(hymn.id)) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = TextTertiary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            Text(
                                hymn.body.lineSequence().take(2).joinToString(" / "),
                                color = TextTertiary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isLibraryMode) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StagePrimaryPill("View Lyrics") { viewingHymn = hymn }
                                    TextButton(onClick = { editingHymn = hymn }) {
                                        Text("Edit Lyrics", fontSize = 12.sp, color = TextSecondary)
                                    }
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = { viewingHymn = hymn },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Open Song", fontSize = 12.sp, color = TextPrimary)
                                    }
                                    TextButton(onClick = { onApply(VesperNative.addServiceItem("HYMN", hymn.title, hymn.author, hymn.body)) }) {
                                        Text("+ Service", fontSize = 12.sp, color = TextSecondary)
                                    }
                                    StagePrimaryPill("Show Live") {
                                        onApply(VesperNative.publishDirect(hymn.title, hymn.author, hymn.body, "HYMN"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xD9111620))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.CloudQueue, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (onlineQuery.isEmpty()) {
                            Text("Search worship songs online (LRCLIB)...", color = TextTertiary, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = onlineQuery,
                            onValueChange = { onlineQuery = it },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { if (!onlineLoading) runOnlineSearch() }),
                            textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(StageChampagne),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (onlineQuery.isNotEmpty()) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp).clickable { onlineQuery = "" })
                    }
                }
                StagePrimaryPill(if (onlineLoading) "..." else "Search") {
                    if (!onlineLoading) runOnlineSearch()
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xB8111620))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.PersonOutline, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (onlineArtist.isEmpty()) {
                        Text("Author / Artist (optional)...", color = TextTertiary, fontSize = 12.sp)
                    }
                    BasicTextField(
                        value = onlineArtist,
                        onValueChange = { onlineArtist = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (!onlineLoading) runOnlineSearch() }),
                        textStyle = TextStyle(color = TextPrimary, fontSize = 12.5.sp),
                        cursorBrush = SolidColor(StageChampagne),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (onlineArtist.isNotEmpty()) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(14.dp).clickable { onlineArtist = "" })
                }
            }
            Spacer(Modifier.height(8.dp))
            when {
                onlineLoading -> {
                    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(color = StageChampagne, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                            Text("Searching online worship lyrics...", color = TextSecondary, fontSize = 12.5.sp)
                        }
                    }
                }
                onlineError != null -> {
                    val errText = onlineError.orEmpty()
                    Surface(shape = RoundedCornerShape(14.dp), color = StageSmokedCard, border = BorderStroke(1.dp, StandbyAmber.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Online search unavailable", color = StandbyAmber, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(errText, color = TextSecondary, fontSize = 12.sp)
                            OutlinedButton(onClick = { runOnlineSearch() }) { Text("Retry", fontSize = 12.sp) }
                        }
                    }
                }
                !onlineSearched -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Search by song title or artist (e.g. 'Goodness of God', 'Way Maker', '10,000 Reasons') to import songs into your offline library.",
                            color = TextTertiary,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                onlineResults.isEmpty() -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("No online songs matched '$onlineQuery'. Try a shorter title or artist name.", color = TextSecondary, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                    }
                }
                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
                        items(onlineResults, key = { it.id }) { song ->
                            val cleanLyrics = remember(song) {
                                OnlineSongsClient.formatLyricsIntoStanzas(song.plainLyrics.ifBlank { song.syncedLyrics })
                            }
                            val songKey = "${song.title.trim().lowercase()}|${song.artist.trim().lowercase()}"
                            val alreadySaved = savedOnlineIds.contains(song.id) || localSongKeySet.contains(songKey)
                            Surface(shape = RoundedCornerShape(16.dp), color = StageSmokedCard, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth().clickable { if (cleanLyrics.isNotBlank()) viewingOnlineSong = song }) {
                                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                            Text(
                                                listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Online Catalog" },
                                                color = TextSecondary,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (alreadySaved) {
                                            Surface(shape = RoundedCornerShape(8.dp), color = Color(0x2810B981), border = BorderStroke(1.dp, Color(0x6610B981))) {
                                                Text("Saved Offline", color = Color(0xFF34D399), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                            }
                                        }
                                    }
                                    if (cleanLyrics.isNotBlank()) {
                                        Text(
                                            cleanLyrics.lineSequence().filter { it.isNotBlank() }.take(2).joinToString(" / "),
                                            color = TextTertiary,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (!alreadySaved && cleanLyrics.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = {
                                                    savedOnlineIds = savedOnlineIds + song.id
                                                    onApply(VesperNative.upsertHymn("", song.title.trim(), song.artist.trim(), cleanLyrics))
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Save Offline", fontSize = 12.sp)
                                            }
                                        }
                                        if (cleanLyrics.isNotBlank()) {
                                            OutlinedButton(
                                                onClick = { viewingOnlineSong = song },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text("Open Song", fontSize = 12.sp, color = TextPrimary)
                                            }
                                            StagePrimaryPill("Show Live") {
                                                onApply(VesperNative.publishDirect(song.title.trim(), song.artist.trim(), cleanLyrics, "HYMN"))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    editingHymn?.let { hymn ->
        var editTitle by remember(hymn.id) { mutableStateOf(hymn.title) }
        var editAuthor by remember(hymn.id) { mutableStateOf(hymn.author) }
        var editBody by remember(hymn.id) { mutableStateOf(hymn.body) }
        AlertDialog(
            onDismissRequest = { editingHymn = null },
            containerColor = SlateCard,
            title = { Text("Edit Song Lyrics", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editAuthor, onValueChange = { editAuthor = it }, label = { Text("Author / Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = editBody,
                        onValueChange = { editBody = it },
                        label = { Text("Lyrics (blank line = new slide)") },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                StagePrimaryPill("Save") {
                    if (editTitle.isNotBlank() && editBody.isNotBlank()) {
                        onApply(VesperNative.upsertHymn(hymn.id, editTitle.trim(), editAuthor.trim(), editBody.trim()))
                        editingHymn = null
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { editingHymn = null }) { Text("Cancel") }
            }
        )
    }
}

private data class SermonSlideDraft(
    val id: Long,
    val outline: String,
    val keyPoints: String
)

private data class SermonDocEntry(
    val id: String,
    val title: String,
    val body: String
)

private fun loadSermonLibrary(context: Context, fallbackTitle: String, fallbackBody: String): List<SermonDocEntry> {
    val prefs = context.getSharedPreferences("vesper_sermon_library", Context.MODE_PRIVATE)
    val raw = prefs.getString("sermon_docs_json", null)
    val list = mutableListOf<SermonDocEntry>()
    if (!raw.isNullOrBlank()) {
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { "sermon-$i" }
                val title = obj.optString("title")
                val body = obj.optString("body")
                list.add(SermonDocEntry(id = id, title = title, body = body))
            }
        }
    }
    if (list.isEmpty()) {
        list.add(
            SermonDocEntry(
                id = "sermon-default",
                title = fallbackTitle.ifBlank { "Sunday Sermon" },
                body = fallbackBody
            )
        )
    }
    return list
}

private fun saveSermonLibrary(context: Context, docs: List<SermonDocEntry>, activeId: String) {
    val prefs = context.getSharedPreferences("vesper_sermon_library", Context.MODE_PRIVATE)
    val arr = JSONArray()
    docs.forEach { d ->
        arr.put(JSONObject().apply {
            put("id", d.id)
            put("title", d.title)
            put("body", d.body)
        })
    }
    prefs.edit()
        .putString("sermon_docs_json", arr.toString())
        .putString("active_sermon_id", activeId)
        .apply()
}

private fun parseSermonBodyToSlides(body: String): List<SermonSlideDraft> {
    val clean = body.replace("\r\n", "\n").trim()
    if (clean.isBlank()) {
        return listOf(SermonSlideDraft(id = 1L, outline = "", keyPoints = ""))
    }
    val blocks = if (clean.contains("\n===SLIDE===\n")) {
        clean.split("\n===SLIDE===\n")
    } else {
        clean.split(Regex("\n\\s*\n"))
    }
    val parsed = blocks.mapIndexedNotNull { idx, raw ->
        val block = raw.trim()
        if (block.isEmpty()) null
        else if (block.startsWith("## ")) {
            val nl = block.indexOf('\n')
            if (nl >= 0) {
                SermonSlideDraft(
                    id = idx.toLong() + 1L,
                    outline = block.substring(3, nl).trim(),
                    keyPoints = block.substring(nl + 1).trim()
                )
            } else {
                SermonSlideDraft(id = idx.toLong() + 1L, outline = block.substring(3).trim(), keyPoints = "")
            }
        } else {
            SermonSlideDraft(id = idx.toLong() + 1L, outline = "", keyPoints = block)
        }
    }
    return parsed.ifEmpty { listOf(SermonSlideDraft(id = 1L, outline = "", keyPoints = "")) }
}

private fun serializeSermonSlides(slides: List<SermonSlideDraft>): String {
    return slides
        .filter { it.outline.isNotBlank() || it.keyPoints.isNotBlank() }
        .joinToString("\n===SLIDE===\n") { s ->
            val o = s.outline.trim()
            val k = s.keyPoints.trim()
            when {
                o.isNotBlank() && k.isNotBlank() -> "## $o\n$k"
                o.isNotBlank() -> "## $o"
                else -> k
            }
        }
}

private fun flattenSermonSlidesForService(slides: List<SermonSlideDraft>): String {
    return slides
        .filter { it.outline.isNotBlank() || it.keyPoints.isNotBlank() }
        .joinToString("\n\n") { s ->
            val o = s.outline.trim()
            val k = s.keyPoints.trim()
            when {
                o.isNotBlank() && k.isNotBlank() -> "$o\n$k"
                o.isNotBlank() -> o
                else -> k
            }
        }
}

@Composable
private fun ServiceOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0 = Service Plan, 1 = Sermon Notes
    var sermonDocs by remember {
        mutableStateOf(loadSermonLibrary(context, state.noteTitle, state.noteBody))
    }
    var activeSermonId by remember {
        val prefs = context.getSharedPreferences("vesper_sermon_library", Context.MODE_PRIVATE)
        val savedId = prefs.getString("active_sermon_id", null)
        mutableStateOf(sermonDocs.firstOrNull { it.id == savedId }?.id ?: sermonDocs.first().id)
    }
    val activeDoc = sermonDocs.firstOrNull { it.id == activeSermonId } ?: sermonDocs.first()
    var sermonTitle by remember(activeSermonId) { mutableStateOf(activeDoc.title) }
    var sermonSlides by remember(activeSermonId) { mutableStateOf(parseSermonBodyToSlides(activeDoc.body)) }
    var collapsedSlideIds by remember(activeSermonId) { mutableStateOf<Set<Long>>(emptySet()) }
    var nextSlideId by remember { mutableLongStateOf(1000L) }
    var savedToast by remember { mutableStateOf(false) }
    var showNewSermonDialog by remember { mutableStateOf(false) }
    var newSermonTitleInput by remember { mutableStateOf("") }

    fun persistActiveSermon(titleVal: String = sermonTitle, slidesVal: List<SermonSlideDraft> = sermonSlides) {
        val serialized = serializeSermonSlides(slidesVal)
        val cleanTitle = titleVal.trim().ifBlank { "Sermon Outline" }
        val updated = sermonDocs.map { doc ->
            if (doc.id == activeSermonId) doc.copy(title = cleanTitle, body = serialized) else doc
        }
        sermonDocs = updated
        saveSermonLibrary(context, updated, activeSermonId)
        onApply(VesperNative.saveSermonNote(cleanTitle, serialized))
    }

    if (showNewSermonDialog) {
        AlertDialog(
            onDismissRequest = { showNewSermonDialog = false },
            containerColor = StageSmokedCard,
            title = { Text("Create New Sermon Title", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Start a fresh sermon deck with its own title and collapsible outline slides.",
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                    OutlinedTextField(
                        value = newSermonTitleInput,
                        onValueChange = { newSermonTitleInput = it },
                        label = { Text("Sermon Title") },
                        placeholder = { Text("e.g. Walking by Faith") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val title = newSermonTitleInput.trim().ifBlank { "Sermon ${sermonDocs.size + 1}" }
                        persistActiveSermon()
                        val newId = "sermon-${System.currentTimeMillis()}"
                        val newDoc = SermonDocEntry(id = newId, title = title, body = "")
                        val updated = sermonDocs + newDoc
                        sermonDocs = updated
                        activeSermonId = newId
                        sermonTitle = title
                        sermonSlides = listOf(SermonSlideDraft(id = 1L, outline = "", keyPoints = ""))
                        collapsedSlideIds = emptySet()
                        saveSermonLibrary(context, updated, newId)
                        onApply(VesperNative.saveSermonNote(title, ""))
                        newSermonTitleInput = ""
                        showNewSermonDialog = false
                        savedToast = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StageChampagne, contentColor = ObsidianCanvas)
                ) { Text("Create", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showNewSermonDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        VesperSegmentedToggle(
            options = listOf("Service Plan (${state.serviceOrder.size})", "Sermon Notes"),
            selectedIndex = subTab,
            accent = StageChampagne,
            onSelect = { subTab = it }
        )
        Spacer(Modifier.height(10.dp))
        if (subTab == 1) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassSurface(shape = RoundedCornerShape(16.dp), tint = StageSmokedCard, accentBorder = StageChampagne, borderAlpha = 0.25f) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Sermon Title & Decks", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                            OutlinedButton(
                                onClick = {
                                    newSermonTitleInput = ""
                                    showNewSermonDialog = true
                                },
                                border = BorderStroke(1.dp, StageChampagne.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New Title", color = StageChampagne, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (sermonDocs.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                sermonDocs.forEach { doc ->
                                    val isCurrent = doc.id == activeSermonId
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (isCurrent) StageChampagne.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                                            .border(1.dp, if (isCurrent) StageChampagne else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                            .clickable {
                                                if (!isCurrent) {
                                                    persistActiveSermon()
                                                    activeSermonId = doc.id
                                                    saveSermonLibrary(context, sermonDocs, doc.id)
                                                    onApply(VesperNative.saveSermonNote(doc.title, doc.body))
                                                    savedToast = false
                                                }
                                            }
                                            .padding(start = 11.dp, end = if (sermonDocs.size > 1) 6.dp else 11.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            doc.title.ifBlank { "Untitled" },
                                            color = if (isCurrent) StageChampagne else TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 140.dp)
                                        )
                                        if (sermonDocs.size > 1) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Delete Sermon",
                                                tint = TextTertiary,
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable {
                                                        val remaining = sermonDocs.filterNot { it.id == doc.id }
                                                        if (remaining.isNotEmpty()) {
                                                            sermonDocs = remaining
                                                            if (activeSermonId == doc.id) {
                                                                val next = remaining.first()
                                                                activeSermonId = next.id
                                                                onApply(VesperNative.saveSermonNote(next.title, next.body))
                                                            }
                                                            saveSermonLibrary(context, remaining, activeSermonId)
                                                        }
                                                    }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = sermonTitle,
                            onValueChange = { sermonTitle = it; savedToast = false },
                            label = { Text("Sermon Title / Topic") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (savedToast) {
                            Text("Sermon notes saved offline.", color = StageChampagne, fontSize = 12.sp)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StagePrimaryPill("Show Title Live") {
                                val t = sermonTitle.trim().ifBlank { "Sermon Outline" }
                                persistActiveSermon(t, sermonSlides)
                                onApply(VesperNative.publishDirect(t, "", "", "SERMON_SLIDE"))
                            }
                            OutlinedButton(
                                onClick = {
                                    persistActiveSermon()
                                    savedToast = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("Save", fontSize = 12.sp) }
                            OutlinedButton(
                                onClick = {
                                    val t = sermonTitle.trim().ifBlank { "Sermon Outline" }
                                    val flat = flattenSermonSlidesForService(sermonSlides)
                                    if (flat.isNotBlank()) {
                                        persistActiveSermon(t, sermonSlides)
                                        onApply(VesperNative.addServiceItem("SERMON", t, "Sermon Outline", flat))
                                        savedToast = true
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) { Text("+ Service", fontSize = 12.sp) }
                        }
                    }
                }

                // Slides Section Header with Collapse All / Expand All
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Slides (${sermonSlides.size})", color = TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    val allCollapsed = sermonSlides.isNotEmpty() && sermonSlides.all { it.id in collapsedSlideIds }
                    TextButton(
                        onClick = {
                            collapsedSlideIds = if (allCollapsed) emptySet() else sermonSlides.map { it.id }.toSet()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Icon(
                            if (allCollapsed) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                            contentDescription = null,
                            tint = StageChampagne,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (allCollapsed) "Expand All" else "Collapse All",
                            color = StageChampagne,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                sermonSlides.forEachIndexed { idx, slideDraft ->
                    val isCollapsed = slideDraft.id in collapsedSlideIds
                    val hasOutline = slideDraft.outline.isNotBlank()
                    val hasPoints = slideDraft.keyPoints.isNotBlank()
                    val previewText = when {
                        hasOutline -> slideDraft.outline.trim()
                        hasPoints -> slideDraft.keyPoints.trim().lineSequence().firstOrNull().orEmpty()
                        else -> "Empty slide"
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StageSmokedCard,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = if (isCollapsed) 0.09f else 0.14f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        collapsedSlideIds = if (isCollapsed) collapsedSlideIds - slideDraft.id else collapsedSlideIds + slideDraft.id
                                    },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        if (isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                        contentDescription = if (isCollapsed) "Expand Slide" else "Collapse Slide",
                                        tint = StageChampagne,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Slide ${idx + 1}",
                                            color = StageChampagne,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp
                                        )
                                        if (isCollapsed) {
                                            Text(
                                                previewText,
                                                color = TextSecondary,
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isCollapsed && (hasOutline || hasPoints)) {
                                        VesperPillChip(label = "Live", selected = true, accent = StageChampagne) {
                                            persistActiveSermon()
                                            onApply(
                                                VesperNative.publishDirect(
                                                    slideDraft.outline.trim(),
                                                    "",
                                                    slideDraft.keyPoints.trim(),
                                                    "SERMON_SLIDE"
                                                )
                                            )
                                        }
                                    }
                                    if (sermonSlides.size > 1) {
                                        IconButton(
                                            onClick = {
                                                sermonSlides = sermonSlides.filterNot { it.id == slideDraft.id }
                                                collapsedSlideIds = collapsedSlideIds - slideDraft.id
                                                savedToast = false
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Slide", tint = TextTertiary, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = !isCollapsed,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = slideDraft.outline,
                                        onValueChange = { v ->
                                            sermonSlides = sermonSlides.map { if (it.id == slideDraft.id) it.copy(outline = v) else it }
                                            savedToast = false
                                        },
                                        label = { Text("Outline Heading (optional)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = slideDraft.keyPoints,
                                        onValueChange = { v ->
                                            sermonSlides = sermonSlides.map { if (it.id == slideDraft.id) it.copy(keyPoints = v) else it }
                                            savedToast = false
                                        },
                                        label = { Text("Key Points") },
                                        minLines = 3,
                                        maxLines = 8,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        StagePrimaryPill("Show Live") {
                                            if (hasOutline || hasPoints) {
                                                persistActiveSermon()
                                                onApply(
                                                    VesperNative.publishDirect(
                                                        slideDraft.outline.trim(),
                                                        "",
                                                        slideDraft.keyPoints.trim(),
                                                        "SERMON_SLIDE"
                                                    )
                                                )
                                            }
                                        }
                                        if (hasOutline && hasPoints) {
                                            OutlinedButton(
                                                onClick = {
                                                    persistActiveSermon()
                                                    onApply(
                                                        VesperNative.publishDirect(
                                                            "",
                                                            "",
                                                            slideDraft.keyPoints.trim(),
                                                            "SERMON_SLIDE"
                                                        )
                                                    )
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                                            ) { Text("Points Only", fontSize = 11.5.sp) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        nextSlideId++
                        sermonSlides = sermonSlides + SermonSlideDraft(id = nextSlideId, outline = "", keyPoints = "")
                        savedToast = false
                    },
                    border = BorderStroke(1.dp, StageChampagne.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Outline & Key Points Slide", color = StageChampagne, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
            items(state.serviceOrder, key = { it.id }) { item ->
                Surface(shape = RoundedCornerShape(16.dp), color = StageSmokedCard, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                Text(item.subtitle, color = TextSecondary, fontSize = 12.sp)
                            }
                            Row {
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, -1)) }) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up", tint = TextSecondary) }
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, 1)) }) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down", tint = TextSecondary) }
                                IconButton(onClick = { onApply(VesperNative.removeServiceItem(item.id)) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = TextTertiary) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = { onApply(VesperNative.setPreview(item.title, item.subtitle, item.body, item.kind)) },
                                shape = RoundedCornerShape(50)
                            ) { Text("Preview", fontSize = 12.sp, color = TextPrimary) }
                            StagePrimaryPill("Show Live") {
                                onApply(VesperNative.publishDirect(item.title, item.subtitle, item.body, item.kind))
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ThemesOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    runCatching {
                        val dest = File(context.filesDir, "custom_stage_bg_${System.currentTimeMillis()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (dest.exists() && dest.length() > 0L) {
                            context.filesDir.listFiles { f ->
                                f.name.startsWith("custom_stage_bg_") && f.name != dest.name
                            }?.forEach { runCatching { it.delete() } }
                            dest.absolutePath
                        } else {
                            runCatching { dest.delete() }
                            null
                        }
                    }.getOrNull()
                }
                if (savedPath != null) {
                    onApply(VesperNative.setCustomBgPath(savedPath))
                }
            }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
        item {
            GlassSurface(shape = RoundedCornerShape(18.dp), tint = StageSmokedCard, accentBorder = StageChampagne, borderAlpha = 0.25f, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Custom Stage Background", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                if (state.customBgPath.isNotBlank()) "Custom image active on Stage, HDMI & LAN" else "Use a photo from your device behind slides",
                                color = TextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        if (state.customBgPath.isNotBlank()) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(20.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StagePrimaryPill(if (state.customBgPath.isNotBlank()) "Change Image" else "Choose Image") {
                            bgPicker.launch("image/*")
                        }
                        if (state.customBgPath.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    context.filesDir.listFiles { f -> f.name.startsWith("custom_stage_bg_") }
                                        ?.forEach { runCatching { it.delete() } }
                                    onApply(VesperNative.setCustomBgPath(""))
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("Clear Background", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
        item {
            GlassSurface(shape = RoundedCornerShape(18.dp), tint = StageSmokedCard, accentBorder = StageChampagne, borderAlpha = 0.22f, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column {
                        Text("Presentation Scale: ${state.scalePercent}%", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        VesperCircleSlider(
                            value = state.scalePercent.toFloat(),
                            onValueChange = { v ->
                                val snapped = ((v / 10f).toInt() * 10).coerceIn(70, 160)
                                if (snapped != state.scalePercent) onApply(VesperNative.setScalePercent(snapped))
                            },
                            valueRange = 70f..160f,
                            accent = StageChampagne
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Font Family", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("serif" to "Serif", "sans" to "Sans", "mono" to "Mono").forEach { (id, label) ->
                                FilterChip(
                                    selected = state.fontFamily.equals(id, ignoreCase = true),
                                    onClick = { onApply(VesperNative.setPresentationStyle(id, state.fontWeight, state.textAlign, state.lineSpacingPct)) },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Font Weight", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("normal" to "Regular", "medium" to "Medium", "bold" to "Bold").forEach { (id, label) ->
                                FilterChip(
                                    selected = state.fontWeight.equals(id, ignoreCase = true),
                                    onClick = { onApply(VesperNative.setPresentationStyle(state.fontFamily, id, state.textAlign, state.lineSpacingPct)) },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Text Alignment", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("left" to "Left", "center" to "Center", "right" to "Right").forEach { (id, label) ->
                                FilterChip(
                                    selected = state.textAlign.equals(id, ignoreCase = true),
                                    onClick = { onApply(VesperNative.setPresentationStyle(state.fontFamily, state.fontWeight, id, state.lineSpacingPct)) },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                    Column {
                        Text("Line Spacing: ${state.lineSpacingPct}%", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        VesperCircleSlider(
                            value = state.lineSpacingPct.toFloat(),
                            onValueChange = { v ->
                                val snapped = ((v / 5f).toInt() * 5).coerceIn(105, 180)
                                if (snapped != state.lineSpacingPct) onApply(VesperNative.setPresentationStyle(state.fontFamily, state.fontWeight, state.textAlign, snapped))
                            },
                            valueRange = 105f..180f,
                            accent = StageChampagne
                        )
                    }
                }
            }
        }
        items(StageThemes, key = { it.id }) { theme ->
            val selected = state.themeId == theme.id
            TactileGlassCard(
                onClick = {
                    if (state.customBgPath.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            context.filesDir.listFiles { f -> f.name.startsWith("custom_stage_bg_") }
                                ?.forEach { runCatching { it.delete() } }
                        }
                        onApply(VesperNative.setCustomBgPath(""))
                    }
                    onApply(VesperNative.setTheme(theme.id))
                },
                shape = RoundedCornerShape(16.dp),
                tint = theme.bg,
                accentBorder = if (selected) StageChampagne else Color.White,
                borderAlpha = if (selected) 0.75f else 0.14f,
                modifier = Modifier.fillMaxWidth().height(74.dp)
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(theme.name, color = theme.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Sample projected verse style", color = theme.accent, fontFamily = FontFamily.Serif, fontSize = 12.sp)
                    }
                    if (selected) Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = StageChampagne)
                }
            }
        }
    }
}

@Composable
private fun MoreOperatorTab(state: VesperUiState, hasExternalDisplay: Boolean, onApply: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val wpContext = LocalContext.current
    val lanIp = remember { wifiOrHotspotLanIp(wpContext) }
    val lanUrl = if (state.lanToken.isNotBlank()) "http://$lanIp:${state.lanPort}/?token=${state.lanToken}" else "http://$lanIp:${state.lanPort}"
    var copied by remember { mutableStateOf(false) }
    var noteTitle by remember(state.noteTitle) { mutableStateOf(state.noteTitle) }
    var noteBody by remember(state.noteBody) { mutableStateOf(state.noteBody) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            GlassSurface(shape = RoundedCornerShape(18.dp), tint = StageSmokedCard, accentBorder = if (state.lanRunning) StageChampagne else Color.White, borderAlpha = if (state.lanRunning) 0.35f else 0.12f, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("LAN Browser Receiver", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Project to any TV, laptop, or tablet over local Wi-Fi", color = TextSecondary, fontSize = 12.sp)
                        }
                        Switch(checked = state.lanRunning, onCheckedChange = { enable ->
                            if (enable) VesperNative.startLanServer(state.lanPort) else VesperNative.stopLanServer()
                            onApply(VesperNative.getStateJson())
                        })
                    }
                    if (state.lanRunning) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VesperQrCodeBox(content = lanUrl, size = 156.dp)
                            if (state.lanToken.isNotBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Access Code: ${state.lanToken}",
                                        color = StageChampagne,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    TextButton(onClick = { onApply(VesperNative.rotateLanToken()) }) {
                                        Text("New Code", color = TextSecondary, fontSize = 12.sp)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xCC161C27))
                                    .border(1.dp, StageChampagne.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(lanUrl))
                                        copied = true
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(lanUrl, color = StageChampagne, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                                Text(if (copied) "Copied" else "Copy", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (hasExternalDisplay) "External HDMI / Wireless Cast: Connected" else "Wireless TV / External Display: Not connected",
                            color = if (hasExternalDisplay) StageChampagne else TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            runCatching {
                                wpContext.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.onFailure {
                                runCatching {
                                    wpContext.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        }) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = StageChampagne, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cast TV", color = StageChampagne, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            GlassSurface(shape = RoundedCornerShape(18.dp), tint = StageSmokedCard, accentBorder = Color.White, borderAlpha = 0.12f, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Private Sermon Notes", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Never projected to HDMI or LAN Receiver.", color = TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Outline") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        StagePrimaryPill("Save Notes") {
                            onApply(VesperNative.saveSermonNote(noteTitle, noteBody))
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun VesperLibraryScreen(
    state: VesperUiState,
    onApplyJson: (String) -> Unit,
    onBackHome: () -> Unit,
    onOpenWorshipPresent: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) } // 0=Worship Songs, 1=ChoirSync, 2=Bible

    VesperAmbientBackground(accent = if (tab == 1) ChoirCobalt else WorshipGold) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xDB0A0E17))
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StageBouncyIconButton(
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Home",
                                tint = TextPrimary
                            ) { onBackHome() }
                            Spacer(Modifier.width(8.dp))
                            Text("Library", color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        }
                        StagePrimaryPill("Stage") { onOpenWorshipPresent() }
                    }

                    VesperSegmentedToggle(
                        options = listOf("Worship (${state.hymns.size})", "ChoirSync (${state.choirSongs.size})", "Bible"),
                        selectedIndex = tab,
                        accent = if (tab == 1) ChoirCobalt else StageChampagne,
                        onSelect = { tab = it }
                    )
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                when (tab) {
                    0 -> SongsOperatorTab(state, onApplyJson, isLibraryMode = true)
                    1 -> ChoirSyncLibraryTab(state, onApplyJson)
                    else -> OrganizedBibleBrowser(
                        state = state,
                        onApply = onApplyJson,
                        isStageMode = false
                    )
                }
            }
        }
    }
}

@Composable
private fun ChoirSyncLibraryTab(state: VesperUiState, onApply: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    var playingTrackId by remember { mutableStateOf<String?>(null) }
    var expandedTrackSongIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingChoirSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var songPendingDelete by remember { mutableStateOf<ChoirSongUi?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            if (playingTrackId != null) {
                VesperAudioManager.stop()
                playingTrackId = null
            }
        }
    }

    val filtered = remember(state.choirSongs, search) {
        val q = search.trim()
        if (q.isEmpty()) state.choirSongs
        else state.choirSongs.filter { s ->
            s.title.contains(q, ignoreCase = true) ||
                s.lyrics.contains(q, ignoreCase = true) ||
                s.tracks.any { it.role.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true) }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xD9111620))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (search.isEmpty()) {
                    Text("Search ChoirSync audio & lyrics...", color = TextTertiary, fontSize = 13.sp)
                }
                BasicTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(ChoirCobalt),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (search.isNotEmpty()) {
                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp).clickable { search = "" })
            }
        }

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No ChoirSync rehearsal songs yet. Add songs & vocal tracks inside ChoirSync Host Session.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
                items(filtered, key = { it.id }) { song ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xCC111722),
                        border = BorderStroke(1.dp, ChoirCobalt.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text(
                                        "${song.keySignature} · ${song.bpm} BPM · ${song.tracks.size} audio parts",
                                        color = TextSecondary,
                                        fontSize = 11.5.sp
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedButton(
                                        onClick = { editingChoirSong = song },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        border = BorderStroke(1.dp, ChoirCobalt.copy(alpha = 0.55f))
                                    ) {
                                        Icon(Icons.Default.Lyrics, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (song.lyrics.isNotBlank()) "Lyrics" else "+ Lyrics", fontSize = 11.5.sp, color = TextPrimary)
                                    }
                                    IconButton(
                                        onClick = { songPendingDelete = song },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Remove Song", tint = LiveRed.copy(alpha = 0.85f), modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                            if (song.tracks.isEmpty()) {
                                Text("No audio parts attached yet", color = TextTertiary, fontSize = 12.sp)
                            } else {
                                val tracksExpanded = expandedTrackSongIds.contains(song.id)
                                VesperCollapsibleAudioSection(
                                    tracks = song.tracks,
                                    expanded = tracksExpanded,
                                    onToggleExpanded = {
                                        expandedTrackSongIds = if (tracksExpanded) expandedTrackSongIds - song.id else expandedTrackSongIds + song.id
                                    },
                                    playingTrackId = playingTrackId,
                                    onTogglePlay = { track ->
                                        if (playingTrackId == track.id) {
                                            VesperAudioManager.stop()
                                            playingTrackId = null
                                        } else {
                                            val ok = VesperAudioManager.playTrack(track.localPath) {
                                                playingTrackId = null
                                            }
                                            playingTrackId = if (ok) track.id else null
                                        }
                                    },
                                    accent = ChoirCobalt
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingChoirSong?.let { song ->
        val libScope = rememberCoroutineScope()
        var text by remember(song.id) { mutableStateOf(OnlineSongsClient.stripLrcTimestamps(song.lyrics).trim()) }
        var lyrQuery by remember(song.id) { mutableStateOf(song.title) }
        var lyrArtist by remember(song.id) { mutableStateOf("") }
        var lyrResults by remember { mutableStateOf<List<OnlineSongResult>>(emptyList()) }
        var lyrFetching by remember { mutableStateOf(false) }
        var lyrMsg by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editingChoirSong = null },
            containerColor = SlateCard,
            title = { Text("ChoirSync Lyrics • ${song.title}", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = lyrQuery,
                            onValueChange = { lyrQuery = it },
                            label = { Text("Song Title", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = !lyrFetching && (lyrQuery.isNotBlank() || lyrArtist.isNotBlank()),
                            onClick = {
                                lyrFetching = true
                                lyrMsg = null
                                libScope.launch {
                                    OnlineSongsClient.searchSongs(lyrQuery, lyrArtist)
                                        .onSuccess { list ->
                                            lyrResults = list
                                            lyrMsg = if (list.isEmpty()) "No lyrics found for '$lyrQuery'" else "${list.size} matches found — scroll & tap to load"
                                        }
                                        .onFailure { err -> lyrMsg = "Search failed: ${err.message ?: "offline"}" }
                                    lyrFetching = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) { Text(if (lyrFetching) "..." else "Fetch", fontSize = 12.sp) }
                    }
                    OutlinedTextField(
                        value = lyrArtist,
                        onValueChange = { lyrArtist = it },
                        label = { Text("Author / Artist (optional)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    lyrMsg?.let { Text(it, color = ChoirCobalt, fontSize = 11.5.sp) }
                    if (lyrResults.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            lyrResults.forEach { res ->
                                val cleanFetched = OnlineSongsClient.formatLyricsIntoStanzas(res.plainLyrics.ifBlank { res.syncedLyrics })
                                val firstLine = cleanFetched.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SlateElevated,
                                    border = BorderStroke(1.dp, SubtleHairline),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        text = cleanFetched
                                        lyrResults = emptyList()
                                        lyrMsg = "Loaded lyrics from ${res.artist.ifBlank { "Online Catalog" }}"
                                    }
                                ) {
                                    Row(Modifier.padding(9.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(res.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(res.artist.ifBlank { "Unknown Artist" }, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (firstLine.isNotBlank()) {
                                                Text(firstLine, color = TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Text("Load", color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Lyrics") },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onApply(VesperNative.setChoirSongLyrics(song.id, OnlineSongsClient.formatLyricsIntoStanzas(text)))
                    editingChoirSong = null
                }) { Text("Save Lyrics") }
            },
            dismissButton = {
                TextButton(onClick = { editingChoirSong = null }) { Text("Close") }
            }
        )
    }

    songPendingDelete?.let { song ->
        AlertDialog(
            onDismissRequest = { songPendingDelete = null },
            containerColor = SlateCard,
            title = { Text("Remove Choir Song?", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = { Text("Remove \"${song.title}\" and its attached vocal tracks from ChoirSync?", color = TextSecondary, fontSize = 13.5.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        if (song.tracks.any { it.id == playingTrackId }) {
                            VesperAudioManager.stop()
                            playingTrackId = null
                        }
                        onApply(VesperNative.removeChoirSong(song.id))
                        songPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LiveRed)
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { songPendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}
