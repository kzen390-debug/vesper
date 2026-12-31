package com.vesperworship.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import com.vesperworship.app.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.vesperworship.app.BuildConfig
import com.vesperworship.app.model.LanInterfaceCandidate
import com.vesperworship.app.model.VesperUiState
import com.vesperworship.app.model.allWifiAndHotspotLanCandidates
import com.vesperworship.app.ui.theme.*
import com.vesperworship.app.updater.LocalApkShareServer
import com.vesperworship.app.updater.ReleaseInfo
import com.vesperworship.app.updater.VesperQrCodeBox
import java.io.File

private val StudioObsidian = Color(0xFF05070B)
private val SmokedGlassTop = Color(0xE6141923)
private val SmokedGlassBottom = Color(0xEB0C1018)
private val SmokedPillFill = Color(0xCC1A202C)
private val ChampagneGold = Color(0xFFE5C185)
private val ChampagneBorder = Color(0x88D4A359)
private val ChampagneDarkFill = Color(0xE6261E13)

@Composable
fun VesperHomeScreen(
    state: VesperUiState,
    hasExternalDisplay: Boolean = false,
    updateInfo: ReleaseInfo?,
    updateStatus: String,
    downloadProgress: Float?,
    onOpenChoirSync: (String) -> Unit,
    onOpenWorshipPresent: (Int) -> Unit,
    onOpenLibrary: () -> Unit = { onOpenWorshipPresent(1) },
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var activeModal by remember { mutableStateOf<String?>(null) }
    var tutorialInitialTopic by remember { mutableStateOf<Int?>(null) }
    var pendingFirstInstallDonate by remember { mutableStateOf(false) }

    // Auto-launch Interactive Tutorial once on fresh install, followed by the Support / Donation dialog
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("vesper_prefs", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("onboarding_tutorial_v1_shown", false)) {
            prefs.edit().putBoolean("onboarding_tutorial_v1_shown", true).apply()
            pendingFirstInstallDonate = !prefs.getBoolean("first_install_donate_shown", false)
            tutorialInitialTopic = 0
            activeModal = "help"
        }
    }

    val latestSongTitle = state.choirSession.activeSongTitle
        .ifBlank { state.choirSongs.firstOrNull()?.title.orEmpty() }
        .ifBlank { "Ready to Rehearse" }
    val hasUpdate = updateInfo?.isNewer == true
    val displayConnected = hasExternalDisplay || state.lanRunning || state.liveStatus == "LIVE"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioObsidian)
    ) {
        // Subtle deep-studio ambient lighting behind smoked glass
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = StudioObsidian)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1E3A8A).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.22f),
                    radius = size.width * 0.85f
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.92f, size.height * 0.22f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1E293B).copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(size.width * 0.08f, size.height * 0.72f),
                    radius = size.width * 0.78f
                ),
                radius = size.width * 0.78f,
                center = Offset(size.width * 0.08f, size.height * 0.72f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Compact Editorial Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VesperEmblem(
                            modifier = Modifier.size(36.dp),
                            cornerRadius = 10.dp
                        )
                        Text(
                            text = "Vesper",
                            color = Color(0xFFF8FAFC),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xB3151B26))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularGlassIconButton(
                            icon = Icons.Default.FavoriteBorder,
                            contentDescription = "Donate",
                            showDot = false,
                            dotColor = ChampagneGold
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeModal = "donate"
                        }
                        CircularGlassIconButton(
                            icon = Icons.Default.NotificationsNone,
                            contentDescription = "Announcements",
                            showDot = hasUpdate,
                            dotColor = ChoirCobalt
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeModal = "announcements"
                        }
                        CircularGlassIconButton(
                            icon = Icons.Default.Settings,
                            contentDescription = "Settings"
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            activeModal = "settings"
                        }
                    }
                }

                // 3. Smoked-Glass Hero Card 1: ChoirSync
                SmokedStudioHeroCard(
                    eyebrow = if (state.choirSession.mode == "HOST") {
                        "CHOIRSYNC  ·  HOST LIVE (${state.choirSession.members.size})"
                    } else {
                        "CHOIRSYNC  ·  LIVE SYNC"
                    },
                    title = "ChoirSync",
                    subtitle = "Multi-part choir rehearsal & live sync",
                    artwork = {
                        ChoirWaveformArt(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 4.dp, top = 4.dp)
                                .width(116.dp)
                                .height(46.dp)
                        )
                    },
                    actions = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StudioPillActionButton(
                                label = "Host Session",
                                icon = Icons.Default.WifiTethering,
                                containerBrush = Brush.horizontalGradient(
                                    listOf(Color(0xFF3B82F6), Color(0xFF2563EB))
                                ),
                                borderBrush = Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))
                                ),
                                contentColor = Color.White,
                                modifier = Modifier.weight(1f)
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenChoirSync("HOST")
                            }
                            StudioPillActionButton(
                                label = "Join as Singer",
                                icon = Icons.Default.Mic,
                                containerBrush = Brush.verticalGradient(
                                    listOf(Color(0xCC212836), SmokedPillFill)
                                ),
                                borderBrush = Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f))
                                ),
                                contentColor = Color(0xFFE2E8F0),
                                modifier = Modifier.weight(1f)
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenChoirSync("LISTENER")
                            }
                        }
                    }
                )

                // 4. Smoked-Glass Hero Card 2: Worship Present
                SmokedStudioHeroCard(
                    eyebrow = if (hasExternalDisplay) {
                        "STAGE PROJECTION  ·  HDMI CONNECTED"
                    } else if (state.lanRunning) {
                        "STAGE PROJECTION  ·  LAN ACTIVE"
                    } else {
                        "STAGE PROJECTION  ·  HDMI"
                    },
                    eyebrowColor = if (displayConnected) ChampagneGold else Color(0xFF8B95A5),
                    title = "Worship Present",
                    subtitle = "Lyrics, Bible & HDMI stage projection",
                    artwork = {
                        StageFrameArt(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 4.dp)
                                .width(66.dp)
                                .height(46.dp)
                        )
                    },
                    actions = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StudioPillActionButton(
                                label = "Open Stage",
                                icon = Icons.Default.Cast,
                                containerBrush = Brush.verticalGradient(
                                    listOf(Color(0xEB2F2416), ChampagneDarkFill)
                                ),
                                borderBrush = Brush.verticalGradient(
                                    listOf(ChampagneBorder, Color(0x44D4A359))
                                ),
                                contentColor = ChampagneGold,
                                modifier = Modifier.weight(1f)
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenWorshipPresent(0)
                            }
                            StudioPillActionButton(
                                label = "Setlists",
                                icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                                containerBrush = Brush.verticalGradient(
                                    listOf(Color(0xCC212836), SmokedPillFill)
                                ),
                                borderBrush = Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f))
                                ),
                                contentColor = Color(0xFFE2E8F0),
                                modifier = Modifier.weight(1f)
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenWorshipPresent(2)
                            }
                        }
                    }
                )

                Spacer(Modifier.height(8.dp))
            }

            // 5. Floating Translucent Glass Bottom Dock
            FloatingStudioDock(
                displayActive = displayConnected,
                hasUpdate = hasUpdate,
                onLibrary = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenLibrary()
                },
                onDisplay = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenWorshipPresent(4)
                },
                onUpdates = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    activeModal = "updates"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 14.dp, top = 4.dp)
            )
        }
    }

    // Modals (Settings consolidates Diagnostics, About, Quick Guide, and Share App)
    when (activeModal) {
        "settings" -> AlertDialog(
            onDismissRequest = { activeModal = null },
            containerColor = Color(0xFF10151F),
            title = {
                Text(
                    "Studio Settings",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "App Version: v${BuildConfig.VERSION_NAME}\n" +
                            "Core Engine: ${state.engineVersion}\n" +
                            "LAN Display Port: ${state.lanPort} · ChoirSync Port: ${state.choirSession.hostPort}",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0x99182030),
                        border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.28f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(16.dp))
                            Column {
                                Text("Developer Credits", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("Created & maintained by Kael", color = ChampagneGold, fontSize = 11.5.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    SettingsActionRow(Icons.Default.QrCode2, "Share Vesper (Offline QR & Nearby)") {
                        activeModal = "share"
                    }
                    SettingsActionRow(Icons.AutoMirrored.Filled.HelpOutline, "Interactive Tutorials") {
                        tutorialInitialTopic = null
                        activeModal = "help"
                    }
                    SettingsActionRow(Icons.Default.Email, "Need Help? Email Kael (Gmail)") {
                        val intent = Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:delapuertaroniel@gmail.com")
                            putExtra(Intent.EXTRA_SUBJECT, "Vesper App Support / Feedback (v${BuildConfig.VERSION_NAME})")
                        }
                        val opened = runCatching { context.startActivity(intent) }.isSuccess
                        if (!opened) {
                            clipboard.setText(AnnotatedString("delapuertaroniel@gmail.com"))
                            android.widget.Toast.makeText(
                                context,
                                "Copied delapuertaroniel@gmail.com to clipboard",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    SettingsActionRow(Icons.Default.Public, "Vesper Facebook Page (Ask / Updates)") {
                        val fbUrl = "https://www.facebook.com/1521247731070759"
                        val opened = runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fbUrl)))
                        }.isSuccess
                        if (!opened) {
                            clipboard.setText(AnnotatedString(fbUrl))
                            android.widget.Toast.makeText(
                                context,
                                "Copied Vesper Facebook link to clipboard",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                    SettingsActionRow(Icons.Default.MenuBook, "About Vesper & Bible Rights") {
                        activeModal = "about"
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeModal = null }) {
                    Text("Done", color = ChampagneGold)
                }
            }
        )

        "share" -> OfflineShareQrDialog(
            onCopyUrl = { url -> clipboard.setText(AnnotatedString(url)) },
            onSystemShare = { shareInstalledApk(context) },
            onDismiss = { activeModal = null }
        )

        "about" -> InfoDialog(
            title = "About Vesper",
            body = "Vesper is a fast, offline-first worship projection and choir rehearsal suite powered by a shared Rust core.\n\n• ChoirSync: Multi-part vocal rehearsal (Soprano, Alto, Tenor, Bass) and local Wi-Fi/hotspot session discovery.\n• Worship Present: Offline Scripture (KJV, TAG, TAB, HIL), custom songs, service orders, HDMI presentation, and LAN Receiver.\n\nRights: KJV/TAG/TAB Public Domain. Hiligaynon Biblica® Libre Ang Pulong Sang Dios (CC BY-SA 4.0)."
        ) { activeModal = null }

        "help" -> VesperInteractiveTutorialDialog(
            initialTopicIndex = tutorialInitialTopic,
            onDismiss = {
                tutorialInitialTopic = null
                if (pendingFirstInstallDonate) {
                    pendingFirstInstallDonate = false
                    context.getSharedPreferences("vesper_prefs", android.content.Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean("first_install_donate_shown", true)
                        .apply()
                    activeModal = "donate"
                } else {
                    activeModal = null
                }
            },
            onActionTarget = { target ->
                when (target) {
                    TutorialActionTarget.WORSHIP_PRESENT -> onOpenWorshipPresent(0)
                    TutorialActionTarget.LIBRARY -> onOpenLibrary()
                    TutorialActionTarget.CHOIR_HOST -> onOpenChoirSync("HOST")
                    TutorialActionTarget.CHOIR_SINGER -> onOpenChoirSync("LISTENER")
                    TutorialActionTarget.OFFLINE_SHARE -> activeModal = "share"
                    TutorialActionTarget.NONE -> Unit
                }
            }
        )

        "donate" -> AlertDialog(
            onDismissRequest = { activeModal = null },
            containerColor = Color(0xFF10151F),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Favorite, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(20.dp))
                    Text("Support Vesper", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Vesper is built and maintained by Kael, a student developer, to stay 100% free and ad-free for churches and choirs. Any voluntary GCash support helps keep the app updated and online.",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White,
                        border = BorderStroke(1.5.dp, ChampagneGold.copy(alpha = 0.55f)),
                        modifier = Modifier.size(232.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.gcash_donate_qr),
                            contentDescription = "GCash Donate QR Code",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text(
                        "Scan via GCash / InstaPay or take a screenshot to donate anytime.",
                        color = TextTertiary,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        "Questions or bugs? Email delapuertaroniel@gmail.com",
                        color = ChampagneGold,
                        fontSize = 11.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clickable {
                            val intent = Intent(Intent.ACTION_SENDTO).apply {
                                data = Uri.parse("mailto:delapuertaroniel@gmail.com")
                                putExtra(Intent.EXTRA_SUBJECT, "Vesper App Support / Feedback (v${BuildConfig.VERSION_NAME})")
                            }
                            if (runCatching { context.startActivity(intent) }.isFailure) {
                                clipboard.setText(AnnotatedString("delapuertaroniel@gmail.com"))
                                android.widget.Toast.makeText(
                                    context,
                                    "Copied delapuertaroniel@gmail.com to clipboard",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                    Text(
                        "Or message the Vesper Facebook Page",
                        color = ChoirCobalt,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.clickable {
                            val fbUrl = "https://www.facebook.com/1521247731070759"
                            if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(fbUrl))) }.isFailure) {
                                clipboard.setText(AnnotatedString(fbUrl))
                                android.widget.Toast.makeText(
                                    context,
                                    "Copied Vesper Facebook link to clipboard",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { activeModal = null }) {
                    Text("Close", color = ChampagneGold, fontWeight = FontWeight.SemiBold)
                }
            }
        )

        "announcements" -> InfoDialog(
            title = "What's New in v${BuildConfig.VERSION_NAME}",
            body = "CHOIRSYNC SPEED, YOUTUBE BROWSER & ONBOARDING\n" +
                "• Parallel Multi-Part Auto-Sync (~1–2s): Cached 20ms waveform analysis and single-pass intro silence trimming make multi-part ChoirSync dramatically faster.\n" +
                "• Instant Start Sync: Fixed Start Sync re-initializing auto-sync and intro silence trim when offsets are already cached or in progress.\n" +
                "• In-App YouTube Search & Browser: Search YouTube videos directly inside ChoirSync Import Audio → YouTube and import any part in one tap (direct URLs & Video IDs still work).\n" +
                "• Cleaner Audio Imports: Re-importing a vocal part now replaces the previous track for that role, and local/URL imports validate against empty or HTML files.\n" +
                "• Updated Interactive Tutorial & Support: Fresh-install guide covers all new features, followed by Support Vesper, plus direct Gmail & Vesper Facebook Page links in Studio Settings."
        ) { activeModal = null }

        "updates" -> AlertDialog(
            onDismissRequest = { activeModal = null },
            containerColor = Color(0xFF10151F),
            title = { Text("Vesper Updates", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Installed: v${BuildConfig.VERSION_NAME}", color = TextSecondary, fontSize = 13.sp)
                    Text(updateStatus, color = TextPrimary, fontSize = 14.sp)
                    if (downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            color = ChampagneGold,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            },
            confirmButton = {
                if (updateInfo != null && updateInfo.apkUrl.isNotBlank()) {
                    val isBusy = downloadProgress != null
                    Button(
                        onClick = { onDownloadUpdate(updateInfo) },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChampagneGold,
                            contentColor = StudioObsidian,
                            disabledContainerColor = ChampagneGold.copy(alpha = 0.35f),
                            disabledContentColor = StudioObsidian.copy(alpha = 0.7f)
                        )
                    ) {
                        Text(
                            if (isBusy) {
                                val pct = ((downloadProgress ?: 0f) * 100f).toInt().coerceIn(0, 100)
                                "Downloading $pct%"
                            } else if (updateInfo.isNewer) {
                                "Install ${updateInfo.tagName}"
                            } else {
                                "Reinstall ${updateInfo.tagName}"
                            }
                        )
                    }
                } else {
                    TextButton(onClick = onCheckUpdate, enabled = downloadProgress == null) {
                        Text("Check Now", color = ChampagneGold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { activeModal = null }) { Text("Close", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun CircularGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    showDot: Boolean = false,
    dotColor: Color = ChoirCobalt,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "iconBtnScale"
    )
    Box(
        modifier = Modifier
            .size(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xD91A212E), Color(0xCC111620))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f))
                ),
                shape = CircleShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color(0xFFE2E8F0),
            modifier = Modifier.size(19.dp)
        )
        if (showDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 9.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
    }
}

@Composable
private fun ContinueRehearsalStrip(
    songTitle: String,
    isPlaying: Boolean,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "stripScale"
    )
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(Color(0xE0171D28), Color(0xE60F141D)))
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.05f))
                ),
                shape = shape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        // Subtle top-center specular sheen
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.28f),
                            Color.Transparent
                        )
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isPlaying) Color(0xFF60A5FA) else ChoirCobalt)
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPlaying) "PLAYING NOW  ·  " else "CONTINUE REHEARSAL  ·  ",
                    color = Color(0xFF94A3B8),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    maxLines = 1
                )
                Text(
                    text = songTitle,
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Resume Rehearsal",
                tint = Color(0xFFF8FAFC),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SmokedStudioHeroCard(
    eyebrow: String,
    title: String,
    subtitle: String,
    eyebrowColor: Color = Color(0xFF8B95A5),
    artwork: @Composable BoxScope.() -> Unit,
    actions: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(SmokedGlassTop, SmokedGlassBottom))
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                ),
                shape = shape
            )
    ) {
        // Soft overhead specular highlight along top edge
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.09f), Color.Transparent),
                        center = Offset(480f, 0f),
                        radius = 420f
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            artwork()

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = eyebrow,
                    color = eyebrowColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.3.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title,
                    color = Color(0xFFF8FAFC),
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = Color(0xFF94A3B8),
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp
                )
                Spacer(Modifier.height(22.dp))
                actions()
            }
        }
    }
}

@Composable
private fun StudioPillActionButton(
    label: String,
    icon: ImageVector,
    containerBrush: Brush,
    borderBrush: Brush,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillScale"
    )
    val shape = RoundedCornerShape(50)

    Row(
        modifier = modifier
            .height(46.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(containerBrush)
            .border(1.dp, borderBrush, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChoirWaveformArt(modifier: Modifier = Modifier) {
    val heights = remember {
        floatArrayOf(
            0.14f, 0.22f, 0.18f, 0.34f, 0.26f, 0.48f, 0.64f, 0.42f, 0.30f, 0.56f,
            0.78f, 0.52f, 0.38f, 0.62f, 0.92f, 0.68f, 0.44f, 0.74f, 0.50f, 0.84f,
            0.60f, 0.36f, 0.48f, 0.28f, 0.20f
        )
    }
    Canvas(modifier = modifier) {
        val barCount = heights.size
        val step = size.width / barCount
        val barWidth = (step * 0.42f).coerceAtLeast(2f)
        val centerY = size.height * 0.5f

        for (i in 0 until barCount) {
            val normPos = i.toFloat() / (barCount - 1).coerceAtLeast(1)
            val edgeFade = (1f - kotlin.math.abs(normPos - 0.58f) * 1.45f).coerceIn(0.15f, 1f)
            val h = size.height * heights[i]
            drawRoundRect(
                color = ChoirCobalt.copy(alpha = 0.52f * edgeFade),
                topLeft = Offset(i * step + (step - barWidth) / 2f, centerY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
private fun StageFrameArt(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val goldStroke = ChampagneGold.copy(alpha = 0.55f)

        // Subtle warm sanctuary glow inside stage proscenium
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(ChampagneGold.copy(alpha = 0.16f), Color.Transparent)
            ),
            topLeft = Offset(w * 0.08f, h * 0.08f),
            size = Size(w * 0.84f, h * 0.84f),
            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
        )

        // Top & side proscenium arch
        val arch = Path().apply {
            moveTo(w * 0.08f, h * 0.92f)
            lineTo(w * 0.08f, h * 0.18f)
            quadraticTo(w * 0.08f, h * 0.08f, w * 0.20f, h * 0.08f)
            lineTo(w * 0.80f, h * 0.08f)
            quadraticTo(w * 0.92f, h * 0.08f, w * 0.92f, h * 0.18f)
            lineTo(w * 0.92f, h * 0.92f)
        }
        drawPath(arch, color = goldStroke, style = stroke)

        // Inner stage screen & subtle curtain drapes
        val leftDrape = Path().apply {
            moveTo(w * 0.26f, h * 0.08f)
            quadraticTo(w * 0.24f, h * 0.45f, w * 0.08f, h * 0.62f)
        }
        val rightDrape = Path().apply {
            moveTo(w * 0.74f, h * 0.08f)
            quadraticTo(w * 0.76f, h * 0.45f, w * 0.92f, h * 0.62f)
        }
        drawPath(leftDrape, color = ChampagneGold.copy(alpha = 0.42f), style = stroke)
        drawPath(rightDrape, color = ChampagneGold.copy(alpha = 0.42f), style = stroke)

        drawLine(
            color = ChampagneGold.copy(alpha = 0.30f),
            start = Offset(w * 0.20f, h * 0.86f),
            end = Offset(w * 0.80f, h * 0.86f),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun FloatingStudioDock(
    displayActive: Boolean,
    hasUpdate: Boolean,
    onLibrary: () -> Unit,
    onDisplay: () -> Unit,
    onUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(Color(0xE8141923), Color(0xF00B0F17)))
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f))
                ),
                shape = shape
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DockItem(
            label = "Library",
            icon = Icons.Default.LibraryMusic,
            highlighted = false,
            showBadge = false,
            onClick = onLibrary,
            modifier = Modifier.weight(1f)
        )
        DockItem(
            label = "Display",
            icon = Icons.Default.Tv,
            highlighted = displayActive,
            showBadge = false,
            onClick = onDisplay,
            modifier = Modifier.weight(1f)
        )
        DockItem(
            label = "Updates",
            icon = Icons.Default.SystemUpdate,
            highlighted = hasUpdate,
            showBadge = hasUpdate,
            onClick = onUpdates,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DockItem(
    label: String,
    icon: ImageVector,
    highlighted: Boolean,
    showBadge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "dockScale"
    )
    val tint = if (highlighted) Color(0xFFF8FAFC) else Color(0xFF94A3B8)
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            if (showBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-2).dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ChampagneGold)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 11.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(18.dp))
        Text(label, color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun VesperEmblem(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = Color(0xFF050F24),
        border = BorderStroke(1.dp, Color(0x473B6AC9))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Midnight navy base gradient
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF050F24), Color(0xFF071530), Color(0xFF020A1B)),
                    start = Offset.Zero,
                    end = Offset(w, h)
                )
            )

            // Diagonal cobalt light beam
            val beam = Path().apply {
                moveTo(w * 0.72f, 0f)
                lineTo(w, 0f)
                lineTo(w, h * 0.39f)
                lineTo(w * 0.28f, h)
                lineTo(0f, h)
                lineTo(0f, h * 0.61f)
                close()
            }
            drawPath(
                path = beam,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xF02756B3), Color(0xB8133375), Color(0x8C0A204C)),
                    start = Offset(w * 0.90f, h * 0.06f),
                    end = Offset(w * 0.10f, h * 0.94f)
                )
            )

            // Helper mapping 432x432 inner squircle coordinates (40..472) into canvas
            fun px(x512: Float) = ((x512 - 40f) / 432f) * w
            fun py(y512: Float) = ((y512 - 40f) / 432f) * h

            // Main Left White-to-Ice Stroke
            val leftStroke = Path().apply {
                moveTo(px(112f), py(155f))
                lineTo(px(170f), py(155f))
                lineTo(px(287f), py(333f))
                lineTo(px(258f), py(376f))
                close()
            }
            drawPath(
                path = leftStroke,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFFFFF), Color(0xFFE6EEFC), Color(0xFFB8CCF0)),
                    start = Offset(px(140f), py(155f)),
                    end = Offset(px(265f), py(376f))
                )
            )

            // Top-Center White Facet
            val topWhite = Path().apply {
                moveTo(px(293f), py(155f))
                lineTo(px(351f), py(155f))
                lineTo(px(322f), py(198f))
                lineTo(px(265f), py(198f))
                close()
            }
            drawPath(path = topWhite, color = Color(0xFFFFFFFF))

            // Mid-Center White Facet
            val midWhite = Path().apply {
                moveTo(px(265f), py(198f))
                lineTo(px(293f), py(241f))
                lineTo(px(271f), py(273f))
                lineTo(px(243f), py(230f))
                close()
            }
            drawPath(path = midWhite, color = Color(0xFFF2F6FF))

            // Upper-Right Cobalt Facet
            val topBlue = Path().apply {
                moveTo(px(351f), py(155f))
                lineTo(px(408f), py(155f))
                lineTo(px(351f), py(241f))
                lineTo(px(293f), py(241f))
                close()
            }
            drawPath(
                path = topBlue,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF3B82F6), Color(0xFF2563EB)),
                    start = Offset(px(380f), py(155f)),
                    end = Offset(px(320f), py(241f))
                )
            )

            // Lower-Right Cobalt Facet
            val botBlue = Path().apply {
                moveTo(px(293f), py(241f))
                lineTo(px(322f), py(285f))
                lineTo(px(287f), py(333f))
                lineTo(px(258f), py(291f))
                close()
            }
            drawPath(
                path = botBlue,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF2B6DE8), Color(0xFF1A4EC7)),
                    start = Offset(px(308f), py(241f)),
                    end = Offset(px(272f), py(333f))
                )
            )
        }
    }
}

@Composable
private fun InfoDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF10151F),
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(body, color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = ChampagneGold) } }
    )
}

private fun shareInstalledApk(context: android.content.Context) {
    runCatching {
        val apkSource = File(context.applicationInfo.sourceDir)
        val shareDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val copy = File(shareDir, "Vesper-v${BuildConfig.VERSION_NAME}.apk")
        apkSource.copyTo(copy, overwrite = true)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Vesper APK"))
    }.onFailure {
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Vesper — Offline Worship Projection & ChoirSync Rehearsal Studio")
        }
        context.startActivity(Intent.createChooser(fallback, "Share Vesper Link"))
    }
}


@Composable
private fun OfflineShareQrDialog(
    onCopyUrl: (String) -> Unit,
    onSystemShare: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var shareUrl by remember { mutableStateOf<String?>(null) }
    var startError by remember { mutableStateOf<String?>(null) }
    var sessionInfo by remember { mutableStateOf<com.vesperworship.app.updater.ShareSessionInfo?>(null) }
    var lanCandidates by remember { mutableStateOf<List<LanInterfaceCandidate>>(emptyList()) }
    var selectedLanIp by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    DisposableEffect(refreshTrigger, selectedLanIp) {
        copied = false
        val candidates = allWifiAndHotspotLanCandidates(context)
        lanCandidates = candidates
        val effectiveIp = selectedLanIp?.takeIf { ip -> candidates.any { it.ip == ip } } ?: candidates.firstOrNull()?.ip
        val started = LocalApkShareServer.start(context, preferredLanIp = effectiveIp)
        shareUrl = started
        startError = LocalApkShareServer.lastStartError
        sessionInfo = LocalApkShareServer.currentSessionInfo()
        onDispose { LocalApkShareServer.stop() }
    }

    LaunchedEffect(shareUrl) {
        while (shareUrl != null && LocalApkShareServer.isRunning()) {
            sessionInfo = LocalApkShareServer.currentSessionInfo()
            kotlinx.coroutines.delay(1500)
        }
        if (shareUrl != null && !LocalApkShareServer.isRunning()) {
            shareUrl = null
            startError = "Sharing session expired. Tap Refresh QR to start a new 10-minute session."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0E131D),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Share Vesper Offline", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                val activeSession = sessionInfo
                Text(
                    if (activeSession != null) {
                        val minsLeft = ((activeSession.expiresAtMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                        "Live on ${activeSession.lanIp}:${activeSession.port} • ~${minsLeft}m left • ${activeSession.downloadsServed}/${activeSession.maxDownloads} downloads"
                    } else {
                        "Local Wi-Fi / Hotspot • Temporary 10-Min Token"
                    },
                    color = if (sessionInfo != null) ChoirCobalt else TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (lanCandidates.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    ) {
                        lanCandidates.take(2).forEach { cand ->
                            val isSelected = (sessionInfo?.lanIp ?: lanCandidates.first().ip) == cand.ip
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isSelected) ChoirCobalt.copy(alpha = 0.24f) else Color(0x99161E2B),
                                border = BorderStroke(1.dp, if (isSelected) ChoirCobalt else Color.White.copy(alpha = 0.14f)),
                                modifier = Modifier.clickable { selectedLanIp = cand.ip }
                            ) {
                                Text(
                                    "${cand.label} · ${cand.ip}",
                                    color = if (isSelected) TextPrimary else TextSecondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
                val url = shareUrl
                if (url != null) {
                    VesperQrCodeBox(content = url, size = 196.dp)
                    Text(
                        "Connect the other phone to the same Wi-Fi or your Mobile Hotspot, then scan this QR code with their camera to download Vesper directly. On 5G phones, if the page doesn't load, briefly pause Mobile Data on the receiving phone so its browser stays on Wi-Fi/Hotspot.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.5.sp,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xCC161E2B))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                            .clickable {
                                onCopyUrl(url)
                                copied = true
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            url,
                            color = Color(0xFF93C5FD),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (copied) "Copied" else "Copy",
                            color = if (copied) ChampagneGold else TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xCC1A1510),
                        border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WifiOff, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(28.dp))
                            Text(
                                startError ?: "Connect to Wi-Fi or turn on Mobile Hotspot to start local QR sharing.",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { refreshTrigger++ },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ChoirCobalt.copy(alpha = 0.45f))
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (url != null) "Refresh QR" else "Retry", color = TextPrimary, fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = onSystemShare,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = ChampagneGold, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Nearby", color = TextPrimary, fontSize = 12.5.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = ChampagneGold, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}
