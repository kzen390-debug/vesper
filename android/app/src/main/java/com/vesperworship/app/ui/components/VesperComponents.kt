package com.vesperworship.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.ui.theme.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vesperworship.app.model.ChoirTrackUi

/**
 * Restrained ambient light field behind obsidian surfaces so floating glass panels
 * catch realistic specular depth without neon/rainbow AI-slop gradients.
 */
@Composable
fun VesperAmbientBackground(
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "liquidAmbient")
    val driftPrimary by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(16000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "driftPrimary"
    )
    val driftSecondary by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(21000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "driftSecondary"
    )
    val topOrbColors = remember(accent) {
        listOf(
            accent.copy(alpha = 0.21f),
            accent.copy(alpha = 0.07f),
            Color.Transparent
        )
    }
    val bottomOrbColors = remember(accent) {
        listOf(
            accent.copy(alpha = 0.11f),
            Color(0xFF60A5FA).copy(alpha = 0.04f),
            Color.Transparent
        )
    }
    val causticOrbColors = remember {
        listOf(
            Color.White.copy(alpha = 0.032f),
            Color.Transparent
        )
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070A0F))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topCenter = Offset(
                size.width * (0.80f + 0.09f * driftPrimary),
                size.height * (0.06f + 0.06f * driftSecondary)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = topOrbColors,
                    center = topCenter,
                    radius = size.maxDimension * 0.62f
                ),
                center = topCenter,
                radius = size.maxDimension * 0.62f
            )
            val bottomCenter = Offset(
                size.width * (0.10f + 0.08f * driftSecondary),
                size.height * (0.86f - 0.05f * driftPrimary)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = bottomOrbColors,
                    center = bottomCenter,
                    radius = size.maxDimension * 0.50f
                ),
                center = bottomCenter,
                radius = size.maxDimension * 0.50f
            )
            val causticCenter = Offset(
                size.width * (0.48f - 0.08f * driftPrimary),
                size.height * (0.42f + 0.06f * driftSecondary)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = causticOrbColors,
                    center = causticCenter,
                    radius = size.maxDimension * 0.36f
                ),
                center = causticCenter,
                radius = size.maxDimension * 0.36f
            )
        }
        content()
    }
}

/**
 * Frosted glass container with a subtle top-lit 1dp specular hairline border
 * and layered translucent fill. Reserved for elevated docks, hero cards, and headers.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tint: Color = Color(0xBA121A28),
    accentBorder: Color = Color.White,
    borderAlpha: Float = 0.18f,
    content: @Composable BoxScope.() -> Unit
) {
    val prismBorderBrush = remember(accentBorder, borderAlpha) {
        Brush.linearGradient(
            colors = listOf(
                accentBorder.copy(alpha = (borderAlpha + 0.10f).coerceAtMost(0.70f)),
                Color.White.copy(alpha = 0.09f),
                Color.White.copy(alpha = 0.025f),
                accentBorder.copy(alpha = (borderAlpha * 0.42f).coerceAtMost(0.32f))
            )
        )
    }
    val diagonalRefractionBrush = remember(accentBorder) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.095f),
                Color.White.copy(alpha = 0.025f),
                Color.Transparent,
                accentBorder.copy(alpha = 0.035f)
            )
        )
    }
    val topMeniscusBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = 0.09f),
            0.24f to Color.Transparent,
            1.0f to Color.Black.copy(alpha = 0.08f)
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(tint)
            .background(diagonalRefractionBrush)
            .background(topMeniscusBrush)
            .border(BorderStroke(1.dp, prismBorderBrush), shape),
        content = content
    )
}

/**
 * Tactile interactive glass card with spring press-scale and subtle haptic feedback.
 */
@Composable
fun TactileGlassCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    tint: Color = Color(0xCC131B2A),
    accentBorder: Color = Color.White,
    borderAlpha: Float = 0.22f,
    content: @Composable BoxScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.972f else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )
    val animatedBorderAlpha by animateFloatAsState(
        targetValue = if (pressed) (borderAlpha + 0.18f).coerceAtMost(0.68f) else borderAlpha,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "cardBorderGlow"
    )
    val pressSheenAlpha by animateFloatAsState(
        targetValue = if (pressed) 0.08f else 0f,
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "cardPressSheen"
    )
    GlassSurface(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            ),
        shape = shape,
        tint = tint,
        accentBorder = accentBorder,
        borderAlpha = animatedBorderAlpha
    ) {
        if (pressSheenAlpha > 0.002f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = pressSheenAlpha),
                                Color.Transparent
                            )
                        )
                    )
            )
        }
        content()
    }
}

/**
 * Custom animated sliding-pill segmented toggle (replaces stock Material 3 purple segmented buttons).
 */
@Composable
fun VesperSegmentedToggle(
    options: List<String>,
    selectedIndex: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(Color(0xB80E1420))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .padding(3.dp)
    ) {
        val count = options.size.coerceAtLeast(1)
        val segmentWidth: Dp = maxWidth / count
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex.coerceIn(0, count - 1),
            animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            label = "segOffset"
        )
        Box(
            modifier = Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                .width(segmentWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.34f),
                            accent.copy(alpha = 0.18f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    )
                )
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = 0.16f),
                        0.45f to Color.Transparent
                    )
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.45f),
                            accent.copy(alpha = 0.50f),
                            accent.copy(alpha = 0.22f)
                        )
                    ),
                    RoundedCornerShape(11.dp)
                )
        )
        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, label ->
                val isSelected = idx == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) TextPrimary else TextSecondary,
                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                    label = "segColor"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Sleek custom pill chip with specular hairline border (replaces stock Material FilterChip).
 */
@Composable
fun VesperPillChip(
    label: String,
    selected: Boolean,
    accent: Color = ChoirCobalt,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "chipScale"
    )
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.26f) else Color(0x94141D2D),
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "chipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) TextPrimary else TextSecondary,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "chipText"
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .background(
                Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = if (selected) 0.14f else 0.06f),
                    0.5f to Color.Transparent
                )
            )
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Breathing live-status indicator dot with subtle ambient pulse ring.
 */
@Composable
fun VesperLivePulseDot(
    active: Boolean,
    activeColor: Color = LiveRed,
    idleColor: Color = TextTertiary,
    size: Dp = 8.dp
) {
    if (!active) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(idleColor)
        )
        return
    }
    val infinite = rememberInfiniteTransition(label = "pulse")
    val ringScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 2.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringScale"
    )
    val ringAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringAlpha"
    )
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size * 2.2f)) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = ringScale
                    scaleY = ringScale
                    alpha = ringAlpha
                }
                .clip(CircleShape)
                .background(activeColor)
        )
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(activeColor)
        )
    }
}

/**
 * Slim Apple-Music / Sonos style scrubber bar with smooth tap + drag seeking.
 */
@Composable
fun VesperCompactScrubber(
    fraction: Float,
    enabled: Boolean,
    accent: Color = ChoirCobalt,
    modifier: Modifier = Modifier,
    onScrub: (Float) -> Unit,
    onScrubFinished: () -> Unit = {}
) {
    val clamped = fraction.coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnScrubFinished by rememberUpdatedState(onScrubFinished)
    val thumbRadius by animateDpAsState(
        targetValue = if (dragging) 11.dp else 6.5.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "thumbR"
    )
    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 5.5.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "trackH"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val f = (offset.x / w).coerceIn(0f, 1f)
                    currentOnScrub(f)
                    currentOnScrubFinished()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnScrub((offset.x / w).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        currentOnScrubFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        currentOnScrubFinished()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnScrub((change.position.x / w).coerceIn(0f, 1f))
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val th = trackHeight.toPx()
            val tr = th / 2f
            val activeW = (size.width * clamped).coerceIn(0f, size.width)
            // Inactive track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.12f),
                topLeft = Offset(0f, cy - tr),
                size = Size(size.width, th),
                cornerRadius = CornerRadius(tr, tr)
            )
            // Active fill
            if (activeW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(accent.copy(alpha = 0.78f), accent)),
                    topLeft = Offset(0f, cy - tr),
                    size = Size(activeW, th),
                    cornerRadius = CornerRadius(tr, tr)
                )
            }
            // Thumb
            if (enabled) {
                drawCircle(
                    color = accent.copy(alpha = 0.25f),
                    radius = thumbRadius.toPx() + 4f,
                    center = Offset(activeW, cy)
                )
                drawCircle(
                    color = TextPrimary,
                    radius = thumbRadius.toPx(),
                    center = Offset(activeW, cy)
                )
            }
        }
    }
}


/**
 * Reusable collapsible audio parts section shared between ChoirSync Host and Library -> ChoirSync.
 */
@Composable
fun VesperCollapsibleAudioSection(
    tracks: List<ChoirTrackUi>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    playingTrackId: String?,
    onTogglePlay: (ChoirTrackUi) -> Unit,
    onRemoveTrack: ((ChoirTrackUi) -> Unit)? = null,
    accent: Color = ChoirCobalt,
    modifier: Modifier = Modifier
) {
    if (tracks.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0x99161E2E),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
        ) {
            Row(
                Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                    Text(
                        "Audio Parts (${tracks.size}): ${tracks.joinToString(", ") { it.role }}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse Audio Parts" else "Expand Audio Parts",
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tracks.forEach { track ->
                    val isPlaying = playingTrackId == track.id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SlateElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(accent.copy(alpha = 0.2f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(track.role, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(track.sourceLabel, color = TextTertiary, fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    track.label,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onTogglePlay(track) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop" else "Play",
                                        tint = if (isPlaying) StandbyAmber else accent
                                    )
                                }
                                if (onRemoveTrack != null) {
                                    IconButton(
                                        onClick = { onRemoveTrack(track) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove",
                                            tint = TextTertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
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

/**
 * Clean, distraction-free, boxless Fullscreen Lyrics overlay shared between Host Focus Song and Singer views.
 */
@Composable
fun VesperFullscreenLyricsOverlay(
    title: String,
    subtitle: String? = null,
    lyrics: String,
    accent: Color = ChoirCobalt,
    onClose: () -> Unit,
    onEdit: (() -> Unit)? = null
) {
    val lines = remember(lyrics) {
        if (lyrics.isBlank()) emptyList() else lyrics.trim().lines()
    }
    val listState = rememberLazyListState()
    var lyricFontSp by remember { mutableFloatStateOf(23f) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF06080D))
                .safeDrawingPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier.clickable { lyricFontSp = (lyricFontSp - 2f).coerceAtLeast(16f) }
                        ) {
                            Text("A−", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier.clickable { lyricFontSp = (lyricFontSp + 2f).coerceAtMost(36f) }
                        ) {
                            Text("A+", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                        if (onEdit != null) {
                            IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Lyrics", tint = accent)
                            }
                        }
                        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Exit Fullscreen", tint = TextPrimary)
                        }
                    }
                }

                if (lines.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No lyrics added for this song yet.",
                            color = TextSecondary,
                            fontSize = 16.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 76.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(lines.size) { idx ->
                            val line = lines[idx]
                            if (line.isBlank()) {
                                Spacer(Modifier.height(14.dp))
                            } else {
                                Text(
                                    text = line,
                                    color = TextPrimary,
                                    fontSize = lyricFontSp.sp,
                                    lineHeight = (lyricFontSp * 1.48f).sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


/**
 * Custom circular-thumb slider that smoothly enlarges into a prominent circle when pressed or dragged,
 * replacing Material 3's default vertical-line thumb across Vesper controls.
 */
@Composable
fun VesperCircleSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    accent: Color = ChoirCobalt,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var pressed by remember { mutableStateOf(false) }
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val thumbRadius by animateDpAsState(
        targetValue = if (pressed) 11.5.dp else 7.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "circleSliderThumb"
    )
    val haloRadius by animateDpAsState(
        targetValue = if (pressed) 18.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "circleSliderHalo"
    )
    val trackHeight by animateDpAsState(
        targetValue = if (pressed) 5.5.dp else 4.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "circleSliderTrack"
    )

    fun dispatchAt(xPx: Float, widthPx: Float, padXPx: Float) {
        val usable = (widthPx - padXPx * 2f).coerceAtLeast(1f)
        val clamped = ((xPx - padXPx) / usable).coerceIn(0f, 1f)
        currentOnValueChange(valueRange.start + clamped * span)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                val padXPx = 12.dp.toPx()
                detectTapGestures(
                    onPress = { offset ->
                        pressed = true
                        try {
                            dispatchAt(offset.x, size.width.toFloat(), padXPx)
                            tryAwaitRelease()
                        } finally {
                            pressed = false
                        }
                    }
                )
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                val padXPx = 12.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        pressed = true
                        dispatchAt(offset.x, size.width.toFloat(), padXPx)
                    },
                    onDragEnd = { pressed = false },
                    onDragCancel = { pressed = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dispatchAt(change.position.x, size.width.toFloat(), padXPx)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val padX = 12.dp.toPx()
            val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
            val th = trackHeight.toPx()
            val tr = th / 2f
            val activeW = (trackW * fraction).coerceIn(0f, trackW)
            val thumbX = padX + activeW

            drawRoundRect(
                color = Color.White.copy(alpha = 0.14f),
                topLeft = Offset(padX, cy - tr),
                size = Size(trackW, th),
                cornerRadius = CornerRadius(tr, tr)
            )
            if (activeW > 0f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(accent.copy(alpha = 0.8f), accent)),
                    topLeft = Offset(padX, cy - tr),
                    size = Size(activeW, th),
                    cornerRadius = CornerRadius(tr, tr)
                )
            }
            if (haloRadius.toPx() > 0.5f) {
                drawCircle(
                    color = accent.copy(alpha = 0.24f),
                    radius = haloRadius.toPx(),
                    center = Offset(thumbX, cy)
                )
            }
            drawCircle(
                color = Color.White,
                radius = thumbRadius.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = accent,
                radius = (thumbRadius.toPx() * 0.52f),
                center = Offset(thumbX, cy)
            )
        }
    }
}
