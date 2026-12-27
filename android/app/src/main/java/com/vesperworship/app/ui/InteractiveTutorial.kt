package com.vesperworship.app.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vesperworship.app.ui.theme.*

enum class TutorialVisualKind {
    HOME_OVERVIEW,
    WORSHIP_STAGE,
    LIBRARY_AUDIO_COLLAPSE,
    CHOIRSYNC_HOST_PAIRING,
    CHOIRSYNC_CONTROLS,
    CHOIRSYNC_SINGER_JOIN,
    FULLSCREEN_LYRICS,
    OFFLINE_QR_SHARE
}

enum class TutorialActionTarget {
    NONE,
    WORSHIP_PRESENT,
    LIBRARY,
    CHOIR_HOST,
    CHOIR_SINGER,
    OFFLINE_SHARE
}

data class TutorialStep(
    val title: String,
    val description: String,
    val tip: String,
    val visual: TutorialVisualKind
)

data class TutorialTopic(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color,
    val target: TutorialActionTarget,
    val targetLabel: String,
    val steps: List<TutorialStep>
)

private val TutorialGold = Color(0xFFE5C185)
private val TutorialEmerald = Color(0xFF34D399)

private val VESPER_TUTORIAL_TOPICS = listOf(
    TutorialTopic(
        id = "getting_started",
        title = "Getting Started",
        subtitle = "Overview of Vesper's offline worship & choir workspace",
        icon = Icons.Default.AutoAwesome,
        accent = TutorialGold,
        target = TutorialActionTarget.WORSHIP_PRESENT,
        targetLabel = "Open Worship Present",
        steps = listOf(
            TutorialStep(
                title = "Built for Offline Churches & Choirs",
                description = "Vesper runs completely offline on your Android device — Scripture, hymns, sermon notes, and local Wi-Fi or Hotspot choir sync work reliably even without internet.",
                tip = "You can revisit these interactive tutorials anytime from Settings → Interactive Tutorials.",
                visual = TutorialVisualKind.HOME_OVERVIEW
            ),
            TutorialStep(
                title = "Two Focused Studios in One App",
                description = "Use Worship Present for Scripture projection, hymn lyrics, custom sermon titles, and external displays. Use ChoirSync for beat-locked multi-part vocal rehearsals.",
                tip = "Tap any card on the Home screen to jump straight into your ministry workflow.",
                visual = TutorialVisualKind.WORSHIP_STAGE
            )
        )
    ),
    TutorialTopic(
        id = "worship_present",
        title = "Worship Present & Displays",
        subtitle = "Project Scripture, hymns, and custom sermon slides to HDMI or TV",
        icon = Icons.Default.CastConnected,
        accent = TutorialGold,
        target = TutorialActionTarget.WORSHIP_PRESENT,
        targetLabel = "Open Stage",
        steps = listOf(
            TutorialStep(
                title = "3 Offline Bibles, 413+ Hymns & Live Font Scale",
                description = "Browse KJV, Tagalog, and Hiligaynon Scripture or search cleaned Christian hymns. Adjust Presentation Scale (%) in Customize to resize stage text proportionally on both preview and TV.",
                tip = "Long-press or tap any verse or stanza to send it live to your connected display.",
                visual = TutorialVisualKind.WORSHIP_STAGE
            ),
            TutorialStep(
                title = "Custom Sermon Titles & Collapsible Slides",
                description = "Create your own custom Sermon Note titles ready to present, and collapse or expand slide sections cleanly so long services stay easy to navigate.",
                tip = "Use Blackout, Logo, or Stop controls at any time to clear the screen cleanly.",
                visual = TutorialVisualKind.HOME_OVERVIEW
            ),
            TutorialStep(
                title = "Mirror to HDMI or LAN Browser Receiver",
                description = "Plug in an HDMI adapter for instant 16:9 presentation, or start the LAN Receiver to display slides in any smart TV or laptop browser on the same Wi-Fi.",
                tip = "Need help or found a bug? You can message the developer anytime from Settings.",
                visual = TutorialVisualKind.WORSHIP_STAGE
            )
        )
    ),
    TutorialTopic(
        id = "library_audio",
        title = "Library, Lyrics & YouTube Browser",
        subtitle = "Browse YouTube online, search lyrics by author, and organize stems",
        icon = Icons.Default.LibraryMusic,
        accent = ChoirCobalt,
        target = TutorialActionTarget.LIBRARY,
        targetLabel = "Open Library",
        steps = listOf(
            TutorialStep(
                title = "Browse & Import YouTube Videos Online",
                description = "Inside Import Audio → YouTube, type any song or vocal part (like 'Amazing Grace Soprano') or tap the quick Search chip to browse YouTube results directly in-app and import in one tap.",
                tip = "You can still paste a YouTube URL or Video ID in the same bar, or switch to File / URL for local MP3/M4A/WAV files.",
                visual = TutorialVisualKind.LIBRARY_AUDIO_COLLAPSE
            ),
            TutorialStep(
                title = "Collapsible Audio Parts & Accompaniment",
                description = "Vocal stems (Full Mix, Soprano, Alto, Tenor, Bass, Accompaniment) stay neatly collapsed per song. Re-importing a part cleanly replaces the older file for that role.",
                tip = "Tap the Audio Parts bar to expand and audition individual tracks locally.",
                visual = TutorialVisualKind.LIBRARY_AUDIO_COLLAPSE
            ),
            TutorialStep(
                title = "Online Lyrics Search with Optional Author",
                description = "Tap Lyrics on any song to edit lines or search online with an optional Artist / Author filter. Browse up to 30 clean matches and load lyrics straight into your song.",
                tip = "Audio playback stops cleanly if you switch tabs or leave Library.",
                visual = TutorialVisualKind.FULLSCREEN_LYRICS
            )
        )
    ),
    TutorialTopic(
        id = "choirsync_host",
        title = "ChoirSync Host, Auto-Sync & EQ",
        subtitle = "Lead rehearsals with QR pairing, fast multi-part sync & shared EQ",
        icon = Icons.Default.GraphicEq,
        accent = ChoirCobalt,
        target = TutorialActionTarget.CHOIR_HOST,
        targetLabel = "Open Host Session",
        steps = listOf(
            TutorialStep(
                title = "Broadcast Server with Host QR & Pairing Code",
                description = "Turn on Broadcast Server while on Wi-Fi or Mobile Hotspot. Singers can scan your Host QR code directly — the 6-digit Pairing Code is optional for manual entry.",
                tip = "Even if your phone hosts both the Mobile Hotspot and ChoirSync, Singers discover your Host automatically.",
                visual = TutorialVisualKind.CHOIRSYNC_HOST_PAIRING
            ),
            TutorialStep(
                title = "Fast Multi-Part Auto-Sync & Intro Silence Trim",
                description = "Vesper analyzes Full Mix, Soprano, Alto, Tenor, Bass, and Accompaniment in parallel (~1–2s), trims leading dead silence, and caches offsets so Start Sync launches immediately.",
                tip = "Use Re-Sync All anytime if a singer drifts, or switch monitor parts including Accompaniment.",
                visual = TutorialVisualKind.CHOIRSYNC_CONTROLS
            ),
            TutorialStep(
                title = "Master Equalizer & Boxless Fullscreen Lyrics",
                description = "Adjust the 5-band Equalizer (or pick presets like Vocal Boost) on Host — your EQ settings sync live to every connected Singer device. Tap Fullscreen for distraction-free lyrics.",
                tip = "Lyrics and active song changes sync automatically to all approved singers.",
                visual = TutorialVisualKind.FULLSCREEN_LYRICS
            )
        )
    ),
    TutorialTopic(
        id = "choirsync_singer",
        title = "Joining as Singer (QR & Sync)",
        subtitle = "Scan the Host QR code, auto-download your part, and sing in sync",
        icon = Icons.Default.Headphones,
        accent = TutorialEmerald,
        target = TutorialActionTarget.CHOIR_SINGER,
        targetLabel = "Join as Singer",
        steps = listOf(
            TutorialStep(
                title = "Scan Host QR Code or Auto-Discover",
                description = "Connect to the same Wi-Fi or Mobile Hotspot as the Host. Tap Scan Host QR Code to pair instantly with your camera, or pick your Host from the auto-discovered list.",
                tip = "Manual 6-digit Pairing Code and IP Direct Connect remain available as optional fallbacks.",
                visual = TutorialVisualKind.CHOIRSYNC_SINGER_JOIN
            ),
            TutorialStep(
                title = "Auto-Aligned Playback, EQ & Fullscreen Lyrics",
                description = "Once approved, your exact vocal part downloads automatically, trims intro silence to match the Host's beat, and applies the Host's live Equalizer settings.",
                tip = "Tap Fullscreen in the top bar for large, boxless lyrics while rehearsing.",
                visual = TutorialVisualKind.FULLSCREEN_LYRICS
            )
        )
    ),
    TutorialTopic(
        id = "offline_qr",
        title = "Offline QR Sharing (5G & Hotspot)",
        subtitle = "Share Vesper APK with nearby Android phones without internet",
        icon = Icons.Default.QrCode2,
        accent = TutorialGold,
        target = TutorialActionTarget.OFFLINE_SHARE,
        targetLabel = "Open Offline Share",
        steps = listOf(
            TutorialStep(
                title = "Works on Wi-Fi & Mobile Hotspot (5G Safe)",
                description = "Open Settings → Share Vesper (Offline QR). Vesper automatically filters out 5G cellular addresses and lets you switch between Mobile Hotspot and Wi-Fi IPs in one tap.",
                tip = "No mobile data or internet is required — transfers happen directly over local Wi-Fi.",
                visual = TutorialVisualKind.OFFLINE_QR_SHARE
            ),
            TutorialStep(
                title = "Scan, Download & Resume Automatically",
                description = "Have the other phone scan the QR code and tap Download Vesper APK. Downloads support pause/resume if Wi-Fi briefly dips, and sessions expire automatically after 10 minutes.",
                tip = "Tap Refresh QR inside the share dialog if you switch Wi-Fi networks.",
                visual = TutorialVisualKind.OFFLINE_QR_SHARE
            )
        )
    )
)

@Composable
fun VesperInteractiveTutorialDialog(
    initialTopicIndex: Int? = null,
    onDismiss: () -> Unit,
    onActionTarget: (TutorialActionTarget) -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    var selectedTopicIndex by remember(initialTopicIndex) { mutableStateOf(initialTopicIndex) }
    var currentStepIndex by remember(initialTopicIndex) { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = {
            if (selectedTopicIndex != null && initialTopicIndex == null) {
                selectedTopicIndex = null
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF8070A10))
                .safeDrawingPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 14.dp)
        ) {
            val topic = selectedTopicIndex?.let { VESPER_TUTORIAL_TOPICS.getOrNull(it) }

            if (topic == null) {
                // Topic Selection Hub
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Interactive Tutorials",
                                color = TextPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Step-by-step animated guides for every Vesper workflow",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close Tutorials", tint = TextPrimary)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        itemsIndexed(VESPER_TUTORIAL_TOPICS) { idx, item ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color(0xCC111722),
                                border = BorderStroke(1.dp, item.accent.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedTopicIndex = idx
                                        currentStepIndex = 0
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(item.accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(item.icon, contentDescription = null, tint = item.accent, modifier = Modifier.size(22.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(item.title, color = TextPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                        Text(item.subtitle, color = TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp)
                                        Text(
                                            "${item.steps.size} interactive steps",
                                            color = item.accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Start",
                                        tint = TextTertiary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Step-by-Step Interactive Walkthrough
                val safeIndex = currentStepIndex.coerceIn(0, topic.steps.lastIndex)
                val step = topic.steps[safeIndex]
                val progressTarget = (safeIndex + 1).toFloat() / topic.steps.size.toFloat()
                val animatedProgress by animateFloatAsState(
                    targetValue = progressTarget,
                    animationSpec = tween(durationMillis = if (reducedMotion) 0 else 280),
                    label = "tutorial_progress"
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Top bar: Back to Topics + Skip/Exit
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { selectedTopicIndex = null }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Topics", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            Text(topic.title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Skip", color = TextSecondary, fontSize = 13.sp)
                        }
                    }

                    // Progress indicator & step counter
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "STEP ${safeIndex + 1} OF ${topic.steps.size}",
                                color = topic.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.1.sp
                            )
                            Text(
                                if (reducedMotion) "Reduced Motion" else "Interactive Guide",
                                color = TextTertiary,
                                fontSize = 11.sp
                            )
                        }
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            color = topic.accent,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(99))
                        )
                    }

                    // Animated Step Content
                    AnimatedContent(
                        targetState = step,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                (fadeIn(tween(240)) + slideInHorizontally(tween(240)) { it / 8 }) togetherWith
                                    (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 8 })
                            }
                        },
                        label = "tutorial_step_transition"
                    ) { activeStep ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            TutorialAnimatedStage(
                                kind = activeStep.visual,
                                accent = topic.accent,
                                reducedMotion = reducedMotion,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                            )

                            Text(
                                text = activeStep.title,
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 26.sp
                            )

                            Text(
                                text = activeStep.description,
                                color = TextSecondary,
                                fontSize = 14.5.sp,
                                lineHeight = 22.sp
                            )

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = topic.accent.copy(alpha = 0.10f),
                                border = BorderStroke(1.dp, topic.accent.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Lightbulb, contentDescription = null, tint = topic.accent, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = activeStep.tip,
                                        color = TextPrimary,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Navigation Controls: Previous / Next / Try It Now (always safely above 3-button & gesture nav bars)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(top = 6.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (safeIndex > 0) currentStepIndex = safeIndex - 1
                                else selectedTopicIndex = null
                            },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                        ) {
                            Text(
                                if (safeIndex > 0) "Previous" else "All Topics",
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (safeIndex < topic.steps.lastIndex) {
                            Button(
                                onClick = { currentStepIndex = safeIndex + 1 },
                                modifier = Modifier.weight(1.3f).height(46.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = topic.accent,
                                    contentColor = Color(0xFF070A10)
                                )
                            ) {
                                Text("Next Step", fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            Button(
                                onClick = {
                                    onDismiss()
                                    if (topic.target != TutorialActionTarget.NONE) {
                                        onActionTarget(topic.target)
                                    }
                                },
                                modifier = Modifier.weight(1.3f).height(46.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = topic.accent,
                                    contentColor = Color(0xFF070A10)
                                )
                            ) {
                                Text(topic.targetLabel, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialAnimatedStage(
    kind: TutorialVisualKind,
    accent: Color,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val phase = if (reducedMotion) {
        0.5f
    } else {
        val inf = rememberInfiniteTransition(label = "tutorial_stage_anim")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "phase"
        ).value
    }

    val sweep = if (reducedMotion) {
        0.45f
    } else {
        val inf = rememberInfiniteTransition(label = "tutorial_sweep_anim")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sweep"
        ).value
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF0E131D),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.14f + 0.08f * phase), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.48f),
                        radius = size.minDimension * 0.65f
                    ),
                    radius = size.minDimension * 0.65f,
                    center = Offset(size.width * 0.5f, size.height * 0.48f)
                )

                when (kind) {
                    TutorialVisualKind.OFFLINE_QR_SHARE -> {
                        val qrSize = size.minDimension * 0.56f
                        val left = (size.width - qrSize) / 2f
                        val top = (size.height - qrSize) / 2f
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(left, top),
                            size = Size(qrSize, qrSize),
                            cornerRadius = CornerRadius(18f, 18f)
                        )
                        val pad = qrSize * 0.14f
                        val cell = (qrSize - pad * 2f) / 7f
                        for (r in 0 until 7) {
                            for (c in 0 until 7) {
                                val corner = (r < 2 && c < 2) || (r < 2 && c > 4) || (r > 4 && c < 2)
                                if (corner || (r + c) % 2 == 0) {
                                    drawRect(
                                        color = Color(0xFF0A0D14),
                                        topLeft = Offset(left + pad + c * cell, top + pad + r * cell),
                                        size = Size(cell * 0.86f, cell * 0.86f)
                                    )
                                }
                            }
                        }
                        // Animated scan beam
                        val beamY = top + pad + (qrSize - pad * 2f) * phase
                        drawLine(
                            color = accent,
                            start = Offset(left - 12f, beamY),
                            end = Offset(left + qrSize + 12f, beamY),
                            strokeWidth = 4f
                        )
                    }
                    TutorialVisualKind.CHOIRSYNC_SINGER_JOIN -> {
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        for (i in 0..2) {
                            val rFrac = ((sweep + i * 0.33f) % 1f)
                            val radius = 24f + rFrac * (size.minDimension * 0.42f)
                            drawCircle(
                                color = accent.copy(alpha = (1f - rFrac) * 0.55f),
                                radius = radius,
                                center = center,
                                style = Stroke(width = 3f)
                            )
                        }
                        drawCircle(color = accent, radius = 16f, center = center)
                    }
                    TutorialVisualKind.CHOIRSYNC_CONTROLS -> {
                        val barY = size.height * 0.62f
                        val startX = size.width * 0.14f
                        val endX = size.width * 0.86f
                        drawLine(
                            color = Color.White.copy(alpha = 0.15f),
                            start = Offset(startX, barY),
                            end = Offset(endX, barY),
                            strokeWidth = 8f
                        )
                        val knobX = startX + (endX - startX) * (0.2f + 0.6f * phase)
                        drawLine(
                            color = accent,
                            start = Offset(startX, barY),
                            end = Offset(knobX, barY),
                            strokeWidth = 8f
                        )
                        drawCircle(color = Color.White, radius = 12f, center = Offset(knobX, barY))
                        // Highlight ring
                        drawCircle(
                            color = accent.copy(alpha = 0.45f * (1f - phase) + 0.2f),
                            radius = 18f + 10f * phase,
                            center = Offset(knobX, barY),
                            style = Stroke(width = 3f)
                        )
                    }
                    else -> {
                        // Subtle pulsing frame highlight for UI card previews
                        val padX = size.width * 0.12f
                        val padY = size.height * 0.16f
                        drawRoundRect(
                            color = accent.copy(alpha = 0.18f + 0.25f * phase),
                            topLeft = Offset(padX, padY),
                            size = Size(size.width - padX * 2f, size.height - padY * 2f),
                            cornerRadius = CornerRadius(26f, 26f),
                            style = Stroke(width = 2.5f)
                        )
                    }
                }
            }

            // Crisp foreground labels/mini-UI inside the stage
            when (kind) {
                TutorialVisualKind.HOME_OVERVIEW -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(34.dp))
                        Text("Worship Present  •  ChoirSync", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("100% Offline-First Studio", color = accent, fontSize = 12.sp)
                    }
                }
                TutorialVisualKind.WORSHIP_STAGE -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("PSALM 23:1 (KJV)", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text(
                            "The LORD is my shepherd;\nI shall not want.",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            lineHeight = 23.sp
                        )
                        Text("HDMI  •  LAN TV Browser", color = TextTertiary, fontSize = 11.sp)
                    }
                }
                TutorialVisualKind.LIBRARY_AUDIO_COLLAPSE -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(0.76f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xCC161E2E),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Audio Parts (4): Soprano, Alto...", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Soprano", "Alto", "Tenor", "Bass").forEach { part ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(part, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                TutorialVisualKind.CHOIRSYNC_HOST_PAIRING -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("HOST PAIRING CODE", color = TextSecondary, fontSize = 10.5.sp, letterSpacing = 1.2.sp)
                        Text(
                            "482 917",
                            color = accent,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        )
                        Text("Auto-refreshes every 15 min", color = TextTertiary, fontSize = 11.sp)
                    }
                }
                TutorialVisualKind.CHOIRSYNC_CONTROLS -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(42.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
                            Icon(Icons.Default.Replay10, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
                            Box(
                                modifier = Modifier.size(40.dp).clip(CircleShape).background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF070A10), modifier = Modifier.size(24.dp))
                            }
                            Icon(Icons.Default.Forward10, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
                            Icon(Icons.Default.SkipNext, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
                        }
                        Text("Onset-aligned sync across every singer", color = TextSecondary, fontSize = 11.5.sp)
                    }
                }
                TutorialVisualKind.FULLSCREEN_LYRICS -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("FULLSCREEN BOXLESS LYRICS", color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text(
                            "Praise God from whom\nall blessings flow",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            lineHeight = 25.sp
                        )
                    }
                }
                else -> Unit
            }
        }
    }
}
