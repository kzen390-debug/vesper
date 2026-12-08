package com.vesperworship.app.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.vesperworship.app.BuildConfig
import com.vesperworship.app.model.VesperUiState
import com.vesperworship.app.ui.components.*
import com.vesperworship.app.ui.theme.*
import com.vesperworship.app.updater.ReleaseInfo
import java.io.File

@Composable
fun VesperHomeScreen(
    state: VesperUiState,
    updateInfo: ReleaseInfo?,
    updateStatus: String,
    downloadProgress: Float?,
    onOpenChoirSync: () -> Unit,
    onOpenWorshipPresent: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit
) {
    val context = LocalContext.current
    var activeModal by remember { mutableStateOf<String?>(null) }

    VesperAmbientBackground(accent = ChoirCobalt) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        VesperEmblem(modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            text = "VESPER",
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 26.sp,
            letterSpacing = 6.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "WORSHIP  ·  REHEARSE  ·  PRESENT",
            color = TextSecondary,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(Modifier.height(28.dp))

        // Hero Mode 1: ChoirSync
        HeroModeCard(
            title = "ChoirSync",
            subtitle = "Choir rehearsal, vocal parts & synchronized audio",
            icon = Icons.Default.Groups,
            accent = ChoirCobalt,
            surfaceTint = ChoirCobaltSurface,
            borderTint = ChoirCobaltBorder,
            onClick = onOpenChoirSync
        )

        Spacer(Modifier.height(14.dp))

        // Hero Mode 2: Worship Present
        HeroModeCard(
            title = "Worship Present",
            subtitle = "Songs, Bible, services & stage projection",
            icon = Icons.Default.PlayArrow,
            accent = WorshipGold,
            surfaceTint = WorshipGoldSurface,
            borderTint = WorshipGoldBorder,
            onClick = onOpenWorshipPresent
        )

        Spacer(Modifier.height(26.dp))

        // 3x2 Utility Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            UtilityTile("About", Icons.Default.MenuBook, Modifier.weight(1f)) { activeModal = "about" }
            UtilityTile("Settings", Icons.Default.Settings, Modifier.weight(1f)) { activeModal = "settings" }
            UtilityTile("Help", Icons.AutoMirrored.Filled.HelpOutline, Modifier.weight(1f)) { activeModal = "help" }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            UtilityTile("Announcements", Icons.Default.Campaign, Modifier.weight(1f)) { activeModal = "announcements" }
            UtilityTile("Share App", Icons.Default.Share, Modifier.weight(1f)) {
                shareInstalledApk(context)
            }
            UtilityTile(
                label = "Updates",
                icon = Icons.Default.SystemUpdate,
                modifier = Modifier.weight(1f),
                showBadge = updateInfo?.isNewer == true
            ) {
                activeModal = "updates"
            }
        }

        Spacer(Modifier.height(28.dp))
        Text(
            text = "Vesper v${BuildConfig.VERSION_NAME} • Rust Audio & Stage Engine",
            color = TextTertiary,
            fontSize = 11.sp,
            letterSpacing = 0.6.sp
        )
    }
    }

    when (activeModal) {
        "about" -> InfoDialog(
            title = "About Vesper",
            body = "Vesper is a fast, offline-first worship projection and choir rehearsal suite powered by a shared Rust core.\n\n• ChoirSync: Multi-part vocal rehearsal (Soprano, Alto, Tenor, Bass) and local Wi-Fi/hotspot session discovery.\n• Worship Present: Offline Scripture (KJV, TAG, TAB, HIL), custom songs, service orders, HDMI presentation, and LAN Receiver.\n\nRights: KJV/TAG/TAB Public Domain. Hiligaynon Biblica® Libre Ang Pulong Sang Dios (CC BY-SA 4.0)."
        ) { activeModal = null }
        "help" -> InfoDialog(
            title = "Quick Guide",
            body = "1. ChoirSync: Create a song, add audio tracks for Soprano, Alto, Tenor, Bass, or Full Mix from local files or direct audio URLs, and attach a YouTube reference link if desired. Start Host mode on Wi-Fi or Hotspot for nearby choir devices to discover.\n\n2. Worship Present: Tap any verse to load it privately into Preview, then tap Show Live to publish to HDMI or the LAN Receiver. Use Black or Logo anytime without losing your live slide."
        ) { activeModal = null }
        "announcements" -> InfoDialog(
            title = "Announcements",
            body = "Vesper v${BuildConfig.VERSION_NAME} is active.\n\n• Production dark obsidian UI with zero clutter.\n• ChoirSync multi-part vocal rehearsal + UDP LAN discovery.\n• Worship Present 16:9 live monitor + 5 sanctuary themes."
        ) { activeModal = null }
        "settings" -> InfoDialog(
            title = "Settings & Diagnostics",
            body = "App Version: v${BuildConfig.VERSION_NAME}\nRust Core: ${state.engineVersion}\nState Integrity (SHA-256): ${state.stateSha256.take(20).ifBlank { "clean" }}...\nLAN Receiver Port: ${state.lanPort}\nChoirSync UDP Discovery: 18764\nChoirSync Host Port: ${state.choirSession.hostPort}"
        ) { activeModal = null }
        "updates" -> AlertDialog(
            onDismissRequest = { activeModal = null },
            containerColor = SlateCard,
            title = { Text("Vesper Updates", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Installed: v${BuildConfig.VERSION_NAME}", color = TextSecondary, fontSize = 13.sp)
                    Text(updateStatus, color = TextPrimary, fontSize = 14.sp)
                    if (downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            color = WorshipGold,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                if (updateInfo != null && updateInfo.apkUrl.isNotBlank()) {
                    Button(
                        onClick = { onDownloadUpdate(updateInfo) },
                        colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas)
                    ) {
                        Text(if (updateInfo.isNewer) "Install ${updateInfo.tagName}" else "Reinstall ${updateInfo.tagName}")
                    }
                } else {
                    TextButton(onClick = onCheckUpdate) { Text("Check Now", color = WorshipGold) }
                }
            },
            dismissButton = {
                TextButton(onClick = { activeModal = null }) { Text("Close", color = TextSecondary) }
            }
        )
    }
}

@Composable
fun VesperEmblem(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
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
private fun HeroModeCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    surfaceTint: Color,
    borderTint: Color,
    onClick: () -> Unit
) {
    TactileGlassCard(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        tint = surfaceTint.copy(alpha = 0.72f),
        accentBorder = accent,
        borderAlpha = 0.32f,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun UtilityTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    showBadge: Boolean = false,
    onClick: () -> Unit
) {
    TactileGlassCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        tint = Color(0xBD121926),
        accentBorder = if (showBadge) WorshipGold else Color.White,
        borderAlpha = if (showBadge) 0.38f else 0.11f,
        modifier = modifier.height(82.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            if (showBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(WorshipGold)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(icon, contentDescription = label, tint = if (showBadge) WorshipGold else TextPrimary.copy(alpha = 0.88f), modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(7.dp))
                Text(label, color = TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun InfoDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCard,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = { Text(body, color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = WorshipGold) } }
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
            putExtra(Intent.EXTRA_TEXT, "Download Vesper: https://github.com/kzen390-debug/vesper/releases/latest")
        }
        context.startActivity(Intent.createChooser(fallback, "Share Vesper Link"))
    }
}
