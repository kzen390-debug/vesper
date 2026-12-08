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
import com.vesperworship.app.choirsync.OnlineSongResult
import com.vesperworship.app.choirsync.OnlineSongsClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    val outputActive = state.liveStatus == "LIVE" || state.lanRunning

    fun requestLeave() {
        if (outputActive) confirmExit = true else onBackHome()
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
                            StatusBadgePill(
                                label = if (hasExternalDisplay) "HDMI" else "LOCAL",
                                active = hasExternalDisplay,
                                activeColor = StageChampagne
                            )
                            if (state.lanRunning) {
                                StatusBadgePill(
                                    label = "LAN",
                                    active = true,
                                    activeColor = ChoirCobalt
                                )
                            }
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
                                listOf(5, 8, 12, 18, 25).forEach { sec ->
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
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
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
            .scale(scale)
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
    val isSong = slide?.sourceKind.equals("HYMN", ignoreCase = true) || slide?.sourceKind.equals("SONG", ignoreCase = true)
    val isSongTitleSlide = isSong && (slide?.currentPage ?: 0) == 0
    val isSongLyricsSlide = isSong && (slide?.currentPage ?: 0) > 0

    // Auto-fit font calculation matching HDMI VesperProjector & LAN Browser Receiver (zero clipping!)
    val lineCount = pageText.lines().size.coerceAtLeast(1)
    val charLen = pageText.length
    val baseSp = when {
        isSongTitleSlide -> 18f
        charLen > 320 || lineCount > 8 -> 9.2f
        charLen > 230 || lineCount > 6 -> 10.4f
        charLen > 150 || lineCount > 5 -> 11.6f
        charLen > 90 || lineCount > 4 -> 12.6f
        else -> 13.8f
    }
    val scaleFactor = (state.scalePercent / 100f).coerceIn(0.75f, 1.35f)
    val fittedSp = (baseSp * scaleFactor).coerceIn(8.5f, 20f)
    val lineSpacingMult = (state.lineSpacingPct / 100f).coerceIn(1.05f, 1.8f)

    Box(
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
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Status pill top-left
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.42f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dotColor = when (state.liveStatus) {
                "LIVE" -> LiveRed
                "BLACKOUT" -> TextTertiary
                "LOGO" -> StageChampagne
                else -> StandbyAmber
            }
            VesperLivePulseDot(active = state.liveStatus == "LIVE", activeColor = dotColor, idleColor = dotColor, size = 6.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                state.liveStatus,
                color = Color(0xFFF8FAFC),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }
        if (slide != null && state.liveStatus == "LIVE") {
            Text(
                "${slide.currentPage + 1}/${slide.pages.size.coerceAtLeast(1)} • ${state.scalePercent}%",
                color = theme.text.copy(alpha = 0.65f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }

        AnimatedContent(
            targetState = listOf(state.liveStatus, slide?.title.orEmpty(), slide?.subtitle.orEmpty(), pageText, slide?.currentPage?.toString().orEmpty()),
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(top = 18.dp, bottom = 4.dp, start = 6.dp, end = 6.dp),
            label = "stageMonitor"
        ) { snapVals ->
            val status = snapVals[0]
            val title = snapVals[1]
            val subtitle = snapVals[2]
            val body = snapVals[3]
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = if (status == "LIVE") horizAlign else Alignment.CenterHorizontally
            ) {
                when (status) {
                    "BLACKOUT" -> Text("Audience screen blacked out", color = TextTertiary, fontSize = 12.sp)
                    "LOGO" -> {
                        VesperEmblem(modifier = Modifier.size(40.dp), cornerRadius = 11.dp)
                        Spacer(Modifier.height(6.dp))
                        Text("VESPER", color = theme.accent, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, fontSize = 15.sp)
                        Spacer(Modifier.height(2.dp))
                        Text("WORSHIP · REHEARSE · PRESENT", color = theme.text.copy(alpha = 0.72f), fontSize = 8.5.sp, letterSpacing = 1.4.sp)
                    }
                    "LIVE" -> {
                        when {
                            isSongTitleSlide -> {
                                // Phase 4.2: Slide 1 = Clean Song Title Slide ONLY
                                Text(
                                    text = title,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = fittedSp.sp,
                                    lineHeight = (fittedSp * 1.25f).sp,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (subtitle.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = subtitle,
                                        color = theme.accent,
                                        fontFamily = fontFamily,
                                        fontSize = 11.sp,
                                        textAlign = textAlign,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            isSongLyricsSlide -> {
                                // Phase 4.2: Slide 2+ = Lyrics ONLY (NO repeated title header!)
                                Text(
                                    text = body,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = fontWeight,
                                    fontSize = fittedSp.sp,
                                    lineHeight = (fittedSp * lineSpacingMult).sp,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            else -> {
                                // Scripture / Sermon slide
                                Text(
                                    text = if (subtitle.isNotBlank()) "$title · $subtitle" else title,
                                    color = theme.accent,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = body,
                                    color = theme.text,
                                    fontFamily = fontFamily,
                                    fontWeight = fontWeight,
                                    fontSize = fittedSp.sp,
                                    lineHeight = (fittedSp * lineSpacingMult).sp,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    else -> Text("Standby — Select a verse or song to go live", color = theme.text.copy(alpha = 0.55f), fontSize = 12.sp, textAlign = TextAlign.Center)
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
            .scale(scale)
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
        Triple("Themes", Icons.Default.Palette, 3),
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
                    .scale(scale)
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
            .scale(scale)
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
        activeBook != null -> "${activeBook!!.displayName(translation)} $activeChapter"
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

        // Compact Multi-Select Bar OR 1-Line Preview Strip (Stage Mode)
        if (isStageMode && selectedVerses.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StageChampagneFill)
                    .border(1.dp, StageChampagne.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${selectedVerses.size} selected", color = StageChampagne, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Clear", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.clickable { selectedVerses = emptyList() })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    StagePrimaryPill("Go Live") {
                        val (t, s, b) = combinedSelection()
                        onApply(VesperNative.publishDirect(t, s, b, "SCRIPTURE"))
                        selectedVerses = emptyList()
                    }
                }
            }
        } else if (isStageMode) {
            state.preview?.let { pv ->
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StageChampagneFill)
                        .border(1.dp, StageChampagne.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Preview: ${pv.title}",
                        color = StageChampagne,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    StagePrimaryPill("Go Live") { onApply(VesperNative.publishPreview()) }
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
            if (query.isBlank() && activeBook != null) {
                val book = activeBook!!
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
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Books", tint = TextPrimary, modifier = Modifier.size(14.dp))
                        Text("Books", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Collapsible Chapter Picker Pill
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (showChapterPicker) StageChampagneFill else Color(0xCC161C27))
                                .border(1.dp, if (showChapterPicker) StageChampagne else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                .clickable {
                                    showChapterPicker = !showChapterPicker
                                    if (showChapterPicker) showVersePicker = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text("${book.displayName(translation)} $activeChapter", color = StageChampagne, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Icon(if (showChapterPicker) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = "Chapters", tint = StageChampagne, modifier = Modifier.size(15.dp))
                        }

                        // Collapsible Verse Jump Pill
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
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text("Verse (${verses.size})", color = TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                Icon(if (showVersePicker) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = "Verses", tint = TextSecondary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }

                // Collapsible Chapter Grid
                AnimatedVisibility(visible = showChapterPicker, enter = expandVertically(), exit = shrinkVertically()) {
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
                AnimatedVisibility(visible = showVersePicker, enter = expandVertically(), exit = shrinkVertically()) {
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
            AnimatedVisibility(visible = expanded, enter = expandVertically(), exit = shrinkVertically()) {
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
private fun SongsOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var songSourceTab by remember { mutableIntStateOf(0) } // 0 = Local Songs, 1 = Online Songs
    var showAdd by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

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
    val localTitleSet = remember(state.hymns) { state.hymns.map { it.title.trim().lowercase() }.toSet() }

    fun runOnlineSearch() {
        val q = onlineQuery.trim()
        if (q.isEmpty()) return
        onlineLoading = true
        onlineError = null
        onlineSearched = true
        scope.launch {
            OnlineSongsClient.searchSongs(q)
                .onSuccess { list -> onlineResults = list }
                .onFailure { err ->
                    onlineResults = emptyList()
                    onlineError = err.message ?: "Unable to reach online song catalog. Check your internet connection."
                }
            onlineLoading = false
        }
    }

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
                    Surface(shape = RoundedCornerShape(16.dp), color = StageSmokedCard, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(hymn.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                    Text(hymn.author.ifBlank { "Classic Hymnal" }, color = TextSecondary, fontSize = 11.5.sp)
                                }
                                IconButton(onClick = { onApply(VesperNative.removeHymn(hymn.id)) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = TextTertiary, modifier = Modifier.size(18.dp))
                                }
                            }
                            Text(
                                hymn.body.lineSequence().take(2).joinToString(" / "),
                                color = TextTertiary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    Surface(shape = RoundedCornerShape(14.dp), color = StageSmokedCard, border = BorderStroke(1.dp, StandbyAmber.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Online search unavailable", color = StandbyAmber, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text(onlineError!!, color = TextSecondary, fontSize = 12.sp)
                            OutlinedButton(onClick = { runOnlineSearch() }) { Text("Retry", fontSize = 12.sp) }
                        }
                    }
                }
                !onlineSearched -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Search by song title or artist (e.g. "Goodness of God", "Way Maker", "10,000 Reasons") to import songs into your offline library.",
                            color = TextTertiary,
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                onlineResults.isEmpty() -> {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("No online songs matched "$onlineQuery". Try a shorter title or artist name.", color = TextSecondary, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                    }
                }
                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
                        items(onlineResults, key = { it.id }) { song ->
                            val cleanLyrics = remember(song) {
                                song.plainLyrics.ifBlank { OnlineSongsClient.stripLrcTimestamps(song.syncedLyrics) }.trim()
                            }
                            val alreadySaved = localTitleSet.contains(song.title.trim().lowercase())
                            Surface(shape = RoundedCornerShape(16.dp), color = StageSmokedCard, border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth()) {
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

@Composable
private fun ServiceOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Service Plan (${state.serviceOrder.size})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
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

@Composable
private fun ThemesOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
        item {
            GlassSurface(shape = RoundedCornerShape(18.dp), tint = StageSmokedCard, accentBorder = StageChampagne, borderAlpha = 0.22f, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column {
                        Text("Presentation Scale: ${state.scalePercent}%", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Slider(
                            value = state.scalePercent.toFloat(),
                            onValueChange = { onApply(VesperNative.setScalePercent(it.toInt())) },
                            valueRange = 70f..160f,
                            steps = 8,
                            colors = SliderDefaults.colors(thumbColor = StageChampagne, activeTrackColor = StageChampagne, inactiveTrackColor = SlatePressed)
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
                        Slider(
                            value = state.lineSpacingPct.toFloat(),
                            onValueChange = { onApply(VesperNative.setPresentationStyle(state.fontFamily, state.fontWeight, state.textAlign, it.toInt())) },
                            valueRange = 105f..180f,
                            steps = 14,
                            colors = SliderDefaults.colors(thumbColor = StageChampagne, activeTrackColor = StageChampagne, inactiveTrackColor = SlatePressed)
                        )
                    }
                }
            }
        }
        items(StageThemes, key = { it.id }) { theme ->
            val selected = state.themeId == theme.id
            TactileGlassCard(
                onClick = { onApply(VesperNative.setTheme(theme.id)) },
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
    val lanIp = remember { wifiOrHotspotLanIp() }
    val lanUrl = "http://$lanIp:${state.lanPort}"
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
                    Text(
                        if (hasExternalDisplay) "External HDMI / Wireless Display: Connected" else "External Display: Not connected",
                        color = if (hasExternalDisplay) StageChampagne else TextSecondary,
                        fontSize = 12.sp
                    )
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
    var tab by remember { mutableIntStateOf(0) } // 0=Songs, 1=Bible

    VesperAmbientBackground(accent = WorshipGold) {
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
                            Column {
                                Text("Library", color = Color(0xFFF8FAFC), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("400+ Hymns & 66-Book Offline Bible", color = StageChampagne, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        StagePrimaryPill("Stage") { onOpenWorshipPresent() }
                    }

                    VesperSegmentedToggle(
                        options = listOf("Songs (${state.hymns.size})", "Bible"),
                        selectedIndex = tab,
                        accent = StageChampagne,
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
                if (tab == 0) {
                    SongsOperatorTab(state, onApplyJson)
                } else {
                    OrganizedBibleBrowser(
                        state = state,
                        onApply = onApplyJson,
                        isStageMode = false
                    )
                }
            }
        }
    }
}
