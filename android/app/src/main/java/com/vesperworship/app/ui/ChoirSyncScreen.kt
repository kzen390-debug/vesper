package com.vesperworship.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.choirsync.ChoirSyncListenerClient
import com.vesperworship.app.choirsync.ClockSyncResult
import com.vesperworship.app.choirsync.RemoteSessionSnapshot
import com.vesperworship.app.choirsync.VesperAudioManager
import com.vesperworship.app.model.*
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.ui.components.*
import com.vesperworship.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs

private val SingerAccent = Color(0xFF06B6D4)
private val SingerSurface = Color(0xCC0D1F28)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoirSyncScreen(
    state: VesperUiState,
    onApplyJson: (String) -> Unit,
    onBackHome: () -> Unit,
    initialMode: String = "HOST"
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val isHostScreen = initialMode != "LISTENER"
    val screenAccent = if (isHostScreen) ChoirCobalt else SingerAccent

    var confirmExit by remember { mutableStateOf(false) }

    // Host state
    var hostTab by remember { mutableIntStateOf(0) }
    var hostMonitorRole by remember { mutableStateOf("Full Mix") }
    var hostSyncPlaying by remember { mutableStateOf(false) }
    var hostPaused by remember { mutableStateOf(false) }
    var isLocalPreview by remember { mutableStateOf(false) }
    var playbackPosMs by remember { mutableStateOf(0) }
    var playbackDurMs by remember { mutableStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableStateOf(0f) }
    var volumeLevel by remember { mutableStateOf(VesperAudioManager.getVolume()) }
    var isMuted by remember { mutableStateOf(VesperAudioManager.isMuted()) }
    var showNewSongDialog by remember { mutableStateOf(false) }
    var trackTargetSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Singer state
    val memberId = remember { "singer-${Build.MODEL.replace(" ", "").take(10)}-${(1000..9999).random()}" }
    var singerName by remember { mutableStateOf(Build.MODEL ?: "Singer") }
    var preferredRole by remember { mutableStateOf("Soprano") }
    var manualHostIp by remember { mutableStateOf("") }
    var connectedHostIp by remember { mutableStateOf<String?>(null) }
    var connectedHostPort by remember { mutableIntStateOf(18765) }
    var clockSync by remember { mutableStateOf<ClockSyncResult?>(null) }
    var rttMs by remember { mutableLongStateOf(0L) }
    var lastDriftMs by remember { mutableLongStateOf(0L) }
    var reconnecting by remember { mutableStateOf(false) }
    var isScanningWifi by remember { mutableStateOf(false) }
    var subnetHosts by remember { mutableStateOf<List<DiscoveredHostUi>>(emptyList()) }
    var remoteSession by remember { mutableStateOf<RemoteSessionSnapshot?>(null) }
    var cachedTrackKey by remember { mutableStateOf<String?>(null) }
    var cachedTrackPath by remember { mutableStateOf<String?>(null) }
    var lastSeenRev by remember { mutableLongStateOf(-1L) }
    var lastAssignedRole by remember { mutableStateOf("") }
    var lastScheduledStartMs by remember { mutableLongStateOf(0L) }
    var listenerPlaying by remember { mutableStateOf(false) }
    var listenerReadiness by remember { mutableStateOf("Assigned") }

    // Combined UDP + LAN Subnet scan helper for Singers
    suspend fun runEnhancedWifiScan(silent: Boolean = false) {
        if (isScanningWifi) return
        isScanningWifi = true
        if (!silent) statusBanner = "Scanning Wi-Fi & Hotspot for ChoirSync Host..."
        try {
            val udpJson = ChoirSyncListenerClient.withMulticastLock(context) {
                withContext(Dispatchers.IO) { VesperNative.scanChoirHosts() }
            }
            onApplyJson(udpJson)
            val udpHosts = parseState(udpJson).choirSession.discoveredHosts
            val httpHosts = ChoirSyncListenerClient.scanLanSubnetForHosts(18765)
            subnetHosts = httpHosts
            val totalFound = (udpHosts + httpHosts).distinctBy { it.hostIp }.size
            if (!silent || totalFound > 0) {
                statusBanner = if (totalFound > 0) {
                    "Found $totalFound ChoirSync host(s) on your network — tap to join."
                } else {
                    "No host auto-detected yet. Make sure Host Server is ON or enter Host IP below."
                }
            }
        } finally {
            isScanningWifi = false
        }
    }

    // Auto-scan Wi-Fi immediately when opening Join as Singer
    LaunchedEffect(isHostScreen) {
        if (!isHostScreen && connectedHostIp == null) {
            runEnhancedWifiScan(silent = true)
        }
    }

    // Poll Host member list while hosting
    LaunchedEffect(state.choirSession.mode, isHostScreen) {
        while (isHostScreen && state.choirSession.mode == "HOST") {
            delay(1000)
            onApplyJson(VesperNative.getStateJson())
        }
    }

    // Periodic clock re-sync every 15s while Singer is connected so drift never accumulates
    LaunchedEffect(connectedHostIp, connectedHostPort) {
        val ip = connectedHostIp ?: return@LaunchedEffect
        while (connectedHostIp == ip) {
            delay(15_000)
            ChoirSyncListenerClient.measureClockOffset(ip, connectedHostPort).onSuccess { res ->
                clockSync = res
                rttMs = res.rttMs
            }
        }
    }

    // Singer diff/fetch + SHA verification + prewarmed precision launch + continuous drift correction
    LaunchedEffect(connectedHostIp, connectedHostPort, state.choirSession.calibrationOffsetMs) {
        val ip = connectedHostIp ?: return@LaunchedEffect
        var consecutiveFailures = 0
        while (connectedHostIp == ip) {
            ChoirSyncListenerClient.pollSession(ip, connectedHostPort, memberId, preferredRole)
                .onSuccess { snap ->
                    consecutiveFailures = 0
                    reconnecting = false
                    remoteSession = snap
                    val roleChanged = snap.assignedRole != lastAssignedRole
                    val revChanged = snap.manifestRev != lastSeenRev

                    if (revChanged || roleChanged) {
                        lastSeenRev = snap.manifestRev
                        lastAssignedRole = snap.assignedRole
                        val matchingTrack = snap.activeTracks.firstOrNull { it.role.equals(snap.assignedRole, ignoreCase = true) }
                            ?: snap.activeTracks.firstOrNull { it.role.equals("Full Mix", ignoreCase = true) }
                            ?: snap.activeTracks.firstOrNull()

                        if (matchingTrack != null) {
                            val key = "${matchingTrack.id}:${matchingTrack.sha256}"
                            if (key != cachedTrackKey) {
                                listenerReadiness = "Fetching"
                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Fetching")
                                ChoirSyncListenerClient.ensureTrackCachedVerified(context, ip, connectedHostPort, matchingTrack)
                                    .onSuccess { path ->
                                        cachedTrackKey = key
                                        cachedTrackPath = path
                                        listenerReadiness = "Ready"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Ready")
                                        // Mid-song reassignment: prewarm & rejoin at next 2000ms bar boundary
                                        if (snap.isPlaying && roleChanged && listenerPlaying && snap.startAtHostMs > 0L) {
                                            val barMs = 2000L
                                            val hostNow = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                            val elapsed = (snap.positionMs + (hostNow - snap.startAtHostMs)).coerceAtLeast(0L)
                                            val nextBarElapsed = ((elapsed / barMs) + 1L) * barMs
                                            val prewarmed = VesperAudioManager.prewarmTrack(path, startPosMs = nextBarElapsed.toInt()) {
                                                listenerPlaying = false
                                            }
                                            val hostNow2 = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                            val wait = nextBarElapsed - (snap.positionMs + (hostNow2 - snap.startAtHostMs))
                                            if (wait > 0) delay(wait)
                                            val ok = if (prewarmed) VesperAudioManager.startPrewarmed() else VesperAudioManager.playTrack(path, startPosMs = nextBarElapsed.toInt()) { listenerPlaying = false }
                                            if (ok) {
                                                listenerPlaying = true
                                                listenerReadiness = "Playing"
                                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing")
                                            }
                                        }
                                    }
                                    .onFailure {
                                        listenerReadiness = "Assigned"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Assigned")
                                    }
                            } else {
                                listenerReadiness = if (listenerPlaying) "Playing" else "Ready"
                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, listenerReadiness)
                            }
                        }
                    }

                    val calMs = state.choirSession.calibrationOffsetMs.toLong()
                    val hostNowMs = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()

                    if (snap.isPlaying && snap.startAtHostMs > 0L && snap.startAtHostMs != lastScheduledStartMs) {
                        val path = cachedTrackPath
                        if (path != null) {
                            lastScheduledStartMs = snap.startAtHostMs
                            val waitBeforePrepare = (snap.startAtHostMs - hostNowMs) + calMs
                            if (waitBeforePrepare > 120L) {
                                // Prewarm MediaPlayer ahead of start timestamp for <10ms launch precision
                                val prewarmed = withContext(Dispatchers.IO) {
                                    VesperAudioManager.prewarmTrack(path, startPosMs = snap.positionMs.toInt()) {
                                        listenerPlaying = false
                                    }
                                }
                                val hostAfterPrepare = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                val remainingWait = (snap.startAtHostMs - hostAfterPrepare) + calMs
                                if (remainingWait > 12L) delay(remainingWait - 6L)
                                if (remainingWait > 0L) {
                                    val deadline = SystemClock.elapsedRealtime() + remainingWait.coerceAtMost(12L)
                                    while (SystemClock.elapsedRealtime() < deadline) { /* sub-10ms precision spin */ }
                                }
                                if (connectedHostIp == ip && remoteSession?.isPlaying == true) {
                                    val ok = if (prewarmed) VesperAudioManager.startPrewarmed() else VesperAudioManager.playTrack(path, startPosMs = snap.positionMs.toInt()) { listenerPlaying = false }
                                    listenerPlaying = ok
                                    if (ok) {
                                        lastDriftMs = 0L
                                        listenerReadiness = "Playing"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing")
                                    }
                                }
                            } else {
                                // Late join or immediate host seek: jump directly to current host position
                                val elapsedAfterStart = (hostNowMs - snap.startAtHostMs - calMs).coerceAtLeast(0L)
                                val targetStartMs = (snap.positionMs + elapsedAfterStart).toInt()
                                val ok = VesperAudioManager.playTrack(path, startPosMs = targetStartMs) { listenerPlaying = false }
                                listenerPlaying = ok
                                if (ok) {
                                    lastDriftMs = 0L
                                    listenerReadiness = "Playing"
                                    ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing")
                                }
                            }
                        }
                    } else if (snap.isPlaying && listenerPlaying && snap.startAtHostMs > 0L && VesperAudioManager.isPlaying()) {
                        // Continuous phase-lock drift correction
                        val expectedPosMs = (snap.positionMs + (hostNowMs - snap.startAtHostMs) - calMs).coerceAtLeast(0L)
                        val actualPosMs = VesperAudioManager.currentPositionMs().toLong()
                        val driftMs = expectedPosMs - actualPosMs // positive = singer is behind host
                        lastDriftMs = driftMs
                        val dur = VesperAudioManager.durationMs().toLong()
                        if (dur > 0 && expectedPosMs < dur - 250L) {
                            when {
                                abs(driftMs) > 180L -> {
                                    VesperAudioManager.resetPlaybackSpeed()
                                    VesperAudioManager.seekTo(expectedPosMs.toInt())
                                }
                                abs(driftMs) > 45L -> {
                                    VesperAudioManager.setPlaybackSpeed(if (driftMs > 0L) 1.035f else 0.965f)
                                }
                                abs(driftMs) <= 25L -> {
                                    VesperAudioManager.resetPlaybackSpeed()
                                }
                            }
                        }
                    } else if (!snap.isPlaying && listenerPlaying) {
                        VesperAudioManager.stop()
                        listenerPlaying = false
                        lastScheduledStartMs = 0L
                        lastDriftMs = 0L
                        listenerReadiness = if (cachedTrackPath != null) "Ready" else "Assigned"
                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, listenerReadiness)
                    }
                }
                .onFailure {
                    consecutiveFailures++
                    if (consecutiveFailures >= 3) {
                        reconnecting = true
                    }
                }
            delay(350)
        }
    }

    LaunchedEffect(hostSyncPlaying, listenerPlaying, hostPaused) {
        while (hostSyncPlaying || listenerPlaying || VesperAudioManager.isLoaded()) {
            val dur = VesperAudioManager.durationMs()
            val pos = VesperAudioManager.currentPositionMs()
            if (dur > 0) {
                playbackDurMs = dur
                if (!isScrubbing) {
                    playbackPosMs = pos.coerceIn(0, dur)
                }
            }
            delay(250)
        }
        if (!VesperAudioManager.isLoaded()) {
            playbackPosMs = 0
            playbackDurMs = 0
        }
    }

    val isBusy = (isHostScreen && state.choirSession.mode == "HOST") || connectedHostIp != null || hostSyncPlaying || listenerPlaying

    fun requestLeave() {
        if (isBusy) confirmExit = true else onBackHome()
    }

    val lanIp = remember { wifiOrHotspotLanIp() }
    val isHosting = state.choirSession.mode == "HOST"

    VesperAmbientBackground(accent = screenAccent) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xD60A0F1A))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = ::requestLeave) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Home", tint = TextPrimary)
                        }
                        Column {
                            Text(
                                if (isHostScreen) "Host Session" else "Join as Singer",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                letterSpacing = (-0.3).sp
                            )
                            Text(
                                if (isHostScreen) "Director Console · Live Broadcast" else "Vocal Monitor · Wi-Fi Sync",
                                color = screenAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (isHostScreen) {
                        if (isHosting) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xCC132238))
                                    .border(1.dp, ChoirCobalt.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(lanIp))
                                        statusBanner = "Copied Host IP ($lanIp) to clipboard"
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                VesperLivePulseDot(active = true, activeColor = ChoirCobalt, idleColor = TextTertiary, size = 6.dp)
                                Text(lanIp, color = Color(0xFF93C5FD), fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy IP", tint = Color(0xFF93C5FD), modifier = Modifier.size(12.dp))
                            }
                        }
                    } else if (connectedHostIp == null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SingerSurface)
                                .border(1.dp, SingerAccent.copy(alpha = 0.4f), RoundedCornerShape(50))
                                .clickable(enabled = !isScanningWifi) {
                                    scope.launch { runEnhancedWifiScan(silent = false) }
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isScanningWifi) {
                                CircularProgressIndicator(color = SingerAccent, strokeWidth = 1.8.dp, modifier = Modifier.size(12.dp))
                                Text("Scanning", color = SingerAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(Icons.Default.WifiFind, contentDescription = "Scan", tint = SingerAccent, modifier = Modifier.size(14.dp))
                                Text("Scan Wi-Fi", color = SingerAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (isHostScreen) {
            val activeSong = state.choirSongs.firstOrNull { it.id == state.choirSession.activeSongId }
                ?: state.choirSongs.firstOrNull()
            val members = state.choirSession.members
            val readyCount = members.count { it.readiness == "Ready" || it.readiness == "Playing" }
            val allReady = members.isEmpty() || readyCount == members.size
            val leadTimeMs = if (state.choirSession.freshTrackDistributed) 2500L else 1200L

            fun triggerHostSync(song: ChoirSongUi) {
                val track = song.tracks.firstOrNull { it.role.equals(hostMonitorRole, ignoreCase = true) }
                    ?: song.tracks.firstOrNull()
                if (track == null) {
                    statusBanner = "Add at least one audio track to ${song.title} first."
                    return
                }
                if (!isHosting) {
                    onApplyJson(VesperNative.setChoirSessionMode("HOST", "Vesper Choir Host"))
                }
                val startAt = System.currentTimeMillis() + leadTimeMs
                onApplyJson(VesperNative.setHostPlayback(true, startAt, 0L))
                isLocalPreview = false
                hostPaused = false
                statusBanner = "Prewarming & syncing in ${leadTimeMs / 1000.0}s (${track.role})..."
                scope.launch {
                    val prewarmed = withContext(Dispatchers.IO) {
                        VesperAudioManager.prewarmTrack(track.localPath, startPosMs = 0) {
                            hostSyncPlaying = false
                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                        }
                    }
                    val wait = startAt - System.currentTimeMillis()
                    if (wait > 12L) delay(wait - 6L)
                    if (wait > 0L) {
                        val deadline = SystemClock.elapsedRealtime() + wait.coerceAtMost(12L)
                        while (SystemClock.elapsedRealtime() < deadline) { /* precision launch */ }
                    }
                    val ok = if (prewarmed) {
                        VesperAudioManager.startPrewarmed()
                    } else {
                        VesperAudioManager.playTrack(track.localPath) {
                            hostSyncPlaying = false
                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                        }
                    }
                    hostSyncPlaying = ok
                    statusBanner = if (ok) "Playing in sync (${track.role})" else "Could not play ${track.label}"
                }
            }

            // Single unified LazyColumn so the Transport Deck AND all songs scroll freely with zero lock!
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                statusBanner?.let { msg ->
                    item(key = "status_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ChoirCobaltSurface,
                            border = BorderStroke(1.dp, ChoirCobaltBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(msg, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(20.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextSecondary)
                                }
                            }
                        }
                    }
                }

                item(key = "transport_deck") {
                    GlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        tint = if (isHosting) Color(0xD612223C) else Color(0xCC111826),
                        accentBorder = if (isHosting) ChoirCobalt else Color.White,
                        borderAlpha = if (isHosting) 0.38f else 0.14f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VesperLivePulseDot(active = isHosting, activeColor = ChoirCobalt, idleColor = TextTertiary, size = 7.dp)
                                        Text(
                                            if (isHosting) "HOST LIVE • $lanIp:${state.choirSession.hostPort} (rev ${state.manifestRev})" else "Host Server Offline",
                                            color = if (isHosting) ChoirCobalt else TextSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        activeSong?.title ?: "Select a song below",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = isHosting,
                                    onCheckedChange = { enable ->
                                        onApplyJson(VesperNative.setChoirSessionMode(if (enable) "HOST" else "IDLE", "Vesper Choir Host"))
                                        statusBanner = if (enable) "Hosting on $lanIp:18765 — singers can now join!" else "Host session stopped"
                                    }
                                )
                            }

                            if (members.isNotEmpty()) {
                                Text(
                                    if (allReady) "$readyCount of ${members.size} ready" else "$readyCount of ${members.size} ready — waiting for singers",
                                    color = if (allReady) ChoirCobalt else StandbyAmber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                VOCAL_ROLES.take(5).forEach { role ->
                                    VesperPillChip(label = role, selected = hostMonitorRole == role, accent = ChoirCobalt) { hostMonitorRole = role }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { activeSong?.let { triggerHostSync(it) } },
                                    enabled = allReady && activeSong != null,
                                    colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = TextPrimary),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start Sync", fontSize = 13.sp)
                                }
                                if (!allReady && activeSong != null) {
                                    OutlinedButton(onClick = { triggerHostSync(activeSong) }) {
                                        Text("Start anyway", fontSize = 12.sp, color = StandbyAmber)
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        VesperAudioManager.stop()
                                        hostSyncPlaying = false
                                        hostPaused = false
                                        playbackPosMs = 0
                                        playbackDurMs = 0
                                        onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                    },
                                    enabled = hostSyncPlaying || state.choirSession.isPlaying
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop", fontSize = 13.sp)
                                }
                            }

                            // Timeline scrubber + -10s / Pause / +10s seek controls
                            if (playbackDurMs > 0 || hostSyncPlaying) {
                                val displayPos = if (isScrubbing) (scrubFraction * playbackDurMs).toInt() else playbackPosMs
                                fun applyHostSeek(targetMs: Int) {
                                    val clamped = targetMs.coerceIn(0, playbackDurMs.coerceAtLeast(0))
                                    VesperAudioManager.seekTo(clamped)
                                    playbackPosMs = clamped
                                    if (isHosting && state.choirSession.isPlaying && !isLocalPreview) {
                                        // Broadcast exact current host timestamp (zero +600ms lag!)
                                        onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), clamped.toLong()))
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    VesperCompactScrubber(
                                        fraction = if (playbackDurMs > 0) {
                                            if (isScrubbing) scrubFraction else (playbackPosMs.toFloat() / playbackDurMs.toFloat()).coerceIn(0f, 1f)
                                        } else 0f,
                                        enabled = playbackDurMs > 0,
                                        accent = ChoirCobalt,
                                        onScrub = { frac ->
                                            isScrubbing = true
                                            scrubFraction = frac
                                        },
                                        onScrubFinished = {
                                            val target = (scrubFraction * playbackDurMs).toInt()
                                            isScrubbing = false
                                            applyHostSeek(target)
                                        }
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(formatAudioTime(displayPos), color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(onClick = { applyHostSeek(VesperAudioManager.seekBy(-10_000)) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = TextPrimary, modifier = Modifier.size(20.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    val nowPlaying = VesperAudioManager.togglePause()
                                                    hostPaused = !nowPlaying
                                                    if (isHosting && !isLocalPreview) {
                                                        if (nowPlaying) {
                                                            val pos = VesperAudioManager.currentPositionMs().toLong()
                                                            onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), pos))
                                                        } else {
                                                            onApplyJson(VesperNative.setHostPlayback(false, 0L, playbackPosMs.toLong()))
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    if (hostPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                                    contentDescription = if (hostPaused) "Resume" else "Pause",
                                                    tint = ChoirCobalt,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            IconButton(onClick = { applyHostSeek(VesperAudioManager.seekBy(10_000)) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = TextPrimary, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                        Text(formatAudioTime(playbackDurMs), color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                                    }
                                }
                            }

                            // Volume control + quick mute
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        isMuted = !isMuted
                                        VesperAudioManager.setMuted(isMuted)
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        if (isMuted || volumeLevel == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                        contentDescription = "Mute",
                                        tint = if (isMuted) StandbyAmber else TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Slider(
                                    value = if (isMuted) 0f else volumeLevel,
                                    onValueChange = { v ->
                                        isMuted = false
                                        volumeLevel = v
                                        VesperAudioManager.setMuted(false)
                                        VesperAudioManager.setVolume(v)
                                    },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = TextPrimary,
                                        activeTrackColor = ChoirCobalt,
                                        inactiveTrackColor = SlatePressed
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "${if (isMuted) 0 else (volumeLevel * 100).toInt()}%",
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(36.dp)
                                )
                            }
                        }
                    }
                }

                item(key = "host_tabs") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VesperPillChip(label = "Songs (${state.choirSongs.size})", selected = hostTab == 0, accent = ChoirCobalt) { hostTab = 0 }
                            VesperPillChip(label = "Members (${members.size})", selected = hostTab == 1, accent = ChoirCobalt) { hostTab = 1 }
                        }
                        if (hostTab == 0) {
                            TextButton(onClick = { showNewSongDialog = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New Song", color = ChoirCobalt, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (hostTab == 0) {
                    items(state.choirSongs, key = { it.id }) { song ->
                        val isSelectedSong = song.id == state.choirSession.activeSongId
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xCC111722),
                            border = BorderStroke(if (isSelectedSong) 1.5.dp else 1.dp, if (isSelectedSong) ChoirCobalt else SubtleHairline),
                            modifier = Modifier.fillMaxWidth().clickable {
                                onApplyJson(VesperNative.setHostActiveSong(song.id, song.title))
                            }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                                        Text("${song.keySignature} · ${song.bpm} BPM · ${song.tracks.size} parts", color = TextSecondary, fontSize = 12.sp)
                                    }
                                    if (isSelectedSong) Text("ACTIVE", color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                song.tracks.forEach { track ->
                                    Surface(shape = RoundedCornerShape(10.dp), color = SlateElevated, modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Box(Modifier.clip(RoundedCornerShape(5.dp)).background(ChoirCobalt.copy(alpha = 0.2f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                                        Text(track.role, color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                    }
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(track.sourceLabel, color = TextTertiary, fontSize = 10.sp)
                                                }
                                                Spacer(Modifier.height(2.dp))
                                                Text(track.label, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Row {
                                                IconButton(onClick = {
                                                    val ok = VesperAudioManager.playTrack(track.localPath) { hostSyncPlaying = false; hostPaused = false; isLocalPreview = false }
                                                    isLocalPreview = ok
                                                    hostSyncPlaying = ok
                                                    hostPaused = false
                                                    statusBanner = if (ok) "Previewing ${track.role}: ${track.label}" else "Unable to play ${track.label}"
                                                }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Default.PlayArrow, contentDescription = "Preview", tint = ChoirCobalt)
                                                }
                                                IconButton(onClick = { onApplyJson(VesperNative.removeChoirTrack(song.id, track.id)) }, modifier = Modifier.size(32.dp)) {
                                                    Icon(Icons.Default.Close, contentDescription = "Remove", tint = TextTertiary, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { trackTargetSong = song }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Import Audio", fontSize = 12.sp)
                                    }
                                    if (song.youtubeRefUrl.isNotBlank()) {
                                        TextButton(onClick = {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(song.youtubeRefUrl))) }
                                        }) { Text("YouTube Ref", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (members.isEmpty()) {
                        item(key = "no_members") {
                            Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("No singers connected yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text("Turn on Host Server above, connect choir phones to the same Wi-Fi or Hotspot, and tap Join as Singer on their Home screen.", color = TextSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                    } else {
                        items(members, key = { it.id }) { member ->
                            Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(member.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        Text(
                                            "${member.assignedRole} • ${member.readiness}",
                                            color = if (member.readiness == "Ready" || member.readiness == "Playing") ChoirCobalt else StandbyAmber,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VOCAL_ROLES.take(6).forEach { role ->
                                            VesperPillChip(
                                                label = role,
                                                selected = member.assignedRole == role,
                                                accent = ChoirCobalt
                                            ) { onApplyJson(VesperNative.assignMemberRole(member.id, role)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Dedicated Singer Receiver Screen (distinct Teal/Cyan identity)
            val discoveredMerged = remember(state.choirSession.discoveredHosts, subnetHosts) {
                (state.choirSession.discoveredHosts + subnetHosts).distinctBy { it.hostIp }
            }

            if (connectedHostIp == null) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    statusBanner?.let { msg ->
                        item(key = "singer_banner") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SingerSurface,
                                border = BorderStroke(1.dp, SingerAccent.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(msg, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(20.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextSecondary)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "singer_profile") {
                        GlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            tint = Color(0xCC0D1821),
                            accentBorder = SingerAccent,
                            borderAlpha = 0.28f,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Join Your Choir Director", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                OutlinedTextField(value = singerName, onValueChange = { singerName = it }, label = { Text("Your Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Text("Preferred Vocal Part (Director can reassign anytime):", color = TextSecondary, fontSize = 12.sp)
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    VOCAL_ROLES.take(5).forEach { role ->
                                        VesperPillChip(label = role, selected = preferredRole == role, accent = SingerAccent) { preferredRole = role }
                                    }
                                }
                                Button(
                                    onClick = { scope.launch { runEnhancedWifiScan(silent = false) } },
                                    enabled = !isScanningWifi,
                                    colors = ButtonDefaults.buttonColors(containerColor = SingerAccent, contentColor = Color(0xFF041016)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isScanningWifi) {
                                        CircularProgressIndicator(color = Color(0xFF041016), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scanning Wi-Fi & Hotspot...", fontWeight = FontWeight.SemiBold)
                                    } else {
                                        Icon(Icons.Default.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Find Nearby Choir", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    if (discoveredMerged.isNotEmpty()) {
                        items(discoveredMerged, key = { it.hostIp }) { host ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = SingerSurface,
                                border = BorderStroke(1.dp, SingerAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        statusBanner = "Syncing precision clock with ${host.hostIp}..."
                                        val clk = ChoirSyncListenerClient.measureClockOffset(host.hostIp, host.port).getOrNull()
                                        ChoirSyncListenerClient.joinHost(host.hostIp, host.port, memberId, singerName, preferredRole)
                                            .onSuccess { assigned ->
                                                clockSync = clk
                                                rttMs = clk?.rttMs ?: 0L
                                                preferredRole = assigned
                                                connectedHostPort = host.port
                                                connectedHostIp = host.hostIp
                                                statusBanner = "Connected to ${host.name} • Assigned: $assigned"
                                            }
                                            .onFailure { statusBanner = "Could not connect: ${it.message}" }
                                    }
                                }
                            ) {
                                Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(host.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        Text("${host.hostIp}:${host.port} • ${host.activeSong}", color = TextSecondary, fontSize = 12.sp)
                                    }
                                    Text("JOIN", color = SingerAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    item(key = "manual_join") {
                        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Direct Connect by Host IP", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                OutlinedTextField(value = manualHostIp, onValueChange = { manualHostIp = it }, placeholder = { Text("e.g. 192.168.43.1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedButton(
                                    onClick = {
                                        val ip = manualHostIp.trim()
                                        if (ip.isBlank()) return@OutlinedButton
                                        scope.launch {
                                            statusBanner = "Connecting & syncing clock with $ip:18765..."
                                            val clk = ChoirSyncListenerClient.measureClockOffset(ip, 18765).getOrNull()
                                            ChoirSyncListenerClient.joinHost(ip, 18765, memberId, singerName, preferredRole)
                                                .onSuccess { assigned ->
                                                    clockSync = clk
                                                    rttMs = clk?.rttMs ?: 0L
                                                    preferredRole = assigned
                                                    connectedHostPort = 18765
                                                    connectedHostIp = ip
                                                    statusBanner = "Connected! Assigned part: $assigned"
                                                }
                                                .onFailure { statusBanner = "Connection failed: ${it.message}" }
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.End)
                                ) { Text("Connect", color = SingerAccent) }
                            }
                        }
                    }
                }
            } else {
                val snap = remoteSession
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    GlassSurface(
                        shape = RoundedCornerShape(22.dp),
                        tint = SingerSurface,
                        accentBorder = SingerAccent,
                        borderAlpha = 0.50f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("YOUR ASSIGNED PART", color = TextSecondary, fontSize = 11.sp, letterSpacing = 1.8.sp)
                            Text(
                                (snap?.assignedRole ?: preferredRole).uppercase(),
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 32.sp,
                                letterSpacing = 2.sp
                            )
                            Text(snap?.activeSongTitle ?: "Syncing song...", color = SingerAccent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                VesperLivePulseDot(active = listenerPlaying && !reconnecting, activeColor = SingerAccent, idleColor = StandbyAmber, size = 8.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when {
                                        reconnecting -> "Reconnecting to Host Wi-Fi..."
                                        listenerReadiness == "Playing" -> "LOCKED IN SYNC WITH HOST"
                                        listenerReadiness == "Ready" -> "READY (SHA-256 VERIFIED) — Waiting for Host"
                                        listenerReadiness == "Fetching" -> "Fetching your part from Host..."
                                        else -> "Assigned — Syncing manifest..."
                                    },
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                "Host: $connectedHostIp • RTT ${rttMs}ms • Drift ${if (lastDriftMs >= 0) "+" else ""}${lastDriftMs}ms • Rev ${snap?.manifestRev ?: 1}",
                                color = TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }

                    Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Speaker / Bluetooth Calibration: ${if (state.choirSession.calibrationOffsetMs >= 0) "+" else ""}${state.choirSession.calibrationOffsetMs} ms",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Slider(
                                value = state.choirSession.calibrationOffsetMs.toFloat(),
                                onValueChange = { onApplyJson(VesperNative.setCalibrationOffset(it.toInt())) },
                                valueRange = -250f..250f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        isMuted = !isMuted
                                        VesperAudioManager.setMuted(isMuted)
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        if (isMuted || volumeLevel == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                        contentDescription = "Mute",
                                        tint = if (isMuted) StandbyAmber else TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Slider(
                                    value = if (isMuted) 0f else volumeLevel,
                                    onValueChange = { v ->
                                        isMuted = false
                                        volumeLevel = v
                                        VesperAudioManager.setMuted(false)
                                        VesperAudioManager.setVolume(v)
                                    },
                                    valueRange = 0f..1f,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "${if (isMuted) 0 else (volumeLevel * 100).toInt()}%",
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(36.dp)
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            connectedHostIp = null
                            remoteSession = null
                            clockSync = null
                            cachedTrackKey = null
                            cachedTrackPath = null
                            lastScheduledStartMs = 0L
                            lastSeenRev = -1L
                            lastDriftMs = 0L
                            reconnecting = false
                            VesperAudioManager.stop()
                            listenerPlaying = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Disconnect from Choir", color = LiveRed) }
                }
            }
        }
    }
    }

    if (showNewSongDialog) {
        var title by remember { mutableStateOf("") }
        var keySig by remember { mutableStateOf("C Major") }
        var bpm by remember { mutableStateOf("80") }
        var ytRef by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewSongDialog = false },
            containerColor = SlateCard,
            title = { Text("New ChoirSync Song", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Song Title") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = keySig, onValueChange = { keySig = it }, label = { Text("Key") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = bpm, onValueChange = { bpm = it }, label = { Text("BPM") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    OutlinedTextField(value = ytRef, onValueChange = { ytRef = it }, label = { Text("YouTube Reference URL (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onApplyJson(VesperNative.upsertChoirSong("", title.trim(), keySig.trim(), bpm.toIntOrNull() ?: 80, ytRef.trim()))
                            showNewSongDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt)
                ) { Text("Create Song") }
            },
            dismissButton = { TextButton(onClick = { showNewSongDialog = false }) { Text("Cancel", color = TextSecondary) } }
        )
    }

    // Import Audio Dialog with YouTube Tab + File / Direct URL Tab
    trackTargetSong?.let { song ->
        val clipboard = LocalClipboardManager.current
        var importTab by remember { mutableIntStateOf(0) } // 0=YouTube, 1=File/URL
        var selectedRole by remember { mutableStateOf(hostMonitorRole) }
        var ytUrl by remember { mutableStateOf("") }
        var directUrl by remember { mutableStateOf("") }

        var ytRunning by remember { mutableStateOf(false) }
        var ytStage by remember { mutableStateOf("") }
        var ytBytesDone by remember { mutableLongStateOf(0L) }
        var ytBytesTotal by remember { mutableLongStateOf(0L) }
        var ytError by remember { mutableStateOf<String?>(null) }

        var dlProgress by remember { mutableStateOf<Float?>(null) }
        var dlError by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(ytRunning) {
            while (ytRunning) {
                val st = runCatching { JSONObject(VesperNative.getIngestStatusJson()) }.getOrNull()
                if (st != null) {
                    val running = st.optBoolean("running", false)
                    ytStage = st.optString("stage", "")
                    ytBytesDone = st.optLong("bytes_done", 0L)
                    ytBytesTotal = st.optLong("bytes_total", 0L)
                    val err = st.optString("error", "")
                    if (!running) {
                        ytRunning = false
                        if (err.isNotBlank()) {
                            ytError = err
                        } else if (ytStage == "Done") {
                            onApplyJson(VesperNative.getStateJson())
                            statusBanner = "Imported ${st.optString("completed_title", "track")} ($selectedRole)"
                            trackTargetSong = null
                        }
                    }
                }
                delay(250)
            }
        }

        val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    VesperAudioManager.importLocalAudio(context, uri, selectedRole)
                        .onSuccess { (name, path) ->
                            onApplyJson(VesperNative.addChoirTrack(song.id, selectedRole, name, path, ""))
                            statusBanner = "Added $selectedRole track ($name)"
                            trackTargetSong = null
                        }
                        .onFailure { dlError = it.message }
                }
            }
        }

        AlertDialog(
            onDismissRequest = {
                if (ytRunning) VesperNative.cancelIngest()
                trackTargetSong = null
            },
            containerColor = SlateCard,
            title = { Text("Import Audio • ${song.title}", color = TextPrimary, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    VesperSegmentedToggle(
                        options = listOf("YouTube", "File / URL"),
                        selectedIndex = importTab,
                        accent = ChoirCobalt,
                        onSelect = { importTab = it }
                    )

                    Text("Vocal Part Role:", color = TextSecondary, fontSize = 12.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VOCAL_ROLES.forEach { role ->
                            VesperPillChip(label = role, selected = selectedRole == role, accent = ChoirCobalt) { selectedRole = role }
                        }
                    }

                    if (importTab == 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = ytUrl,
                                onValueChange = { ytUrl = it; ytError = null },
                                label = { Text("YouTube URL or Video ID") },
                                singleLine = true,
                                enabled = !ytRunning,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    clipboard.getText()?.text?.let { ytUrl = it; ytError = null }
                                },
                                enabled = !ytRunning,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
                            ) { Text("Paste", fontSize = 12.sp) }
                        }
                        if (ytRunning) {
                            Text(
                                if (ytStage == "Downloading" && ytBytesTotal > 0)
                                    "Downloading… ${ytBytesDone / 1024} / ${ytBytesTotal / 1024} KB"
                                else if (ytStage == "Downloading")
                                    "Downloading… ${ytBytesDone / 1024} KB"
                                else "Resolving…",
                                color = ChoirCobalt,
                                fontSize = 12.sp
                            )
                            if (ytStage == "Downloading" && ytBytesTotal > 0) {
                                LinearProgressIndicator(
                                    progress = { (ytBytesDone.toFloat() / ytBytesTotal.toFloat()).coerceIn(0f, 1f) },
                                    color = ChoirCobalt,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(color = ChoirCobalt, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        ytError?.let { Text(it, color = LiveRed, fontSize = 12.sp) }
                    } else {
                        Button(
                            onClick = { filePicker.launch(arrayOf("audio/*")) },
                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Local Audio (.mp3 / .m4a / .wav)")
                        }
                        OutlinedTextField(
                            value = directUrl,
                            onValueChange = { directUrl = it; dlError = null },
                            label = { Text("Direct Audio URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (dlProgress != null) {
                            LinearProgressIndicator(progress = { dlProgress!! }, color = ChoirCobalt, modifier = Modifier.fillMaxWidth())
                        }
                        dlError?.let { Text(it, color = LiveRed, fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = {
                if (importTab == 0) {
                    if (ytRunning) {
                        OutlinedButton(onClick = {
                            VesperNative.cancelIngest()
                            ytRunning = false
                            ytError = "Import cancelled"
                        }) { Text("Cancel", color = LiveRed) }
                    } else {
                        Button(
                            onClick = {
                                if (ytUrl.isBlank()) {
                                    ytError = "Please paste a YouTube URL or video ID"
                                } else {
                                    ytError = null
                                    ytStage = "Resolving"
                                    ytRunning = true
                                    VesperNative.startYouTubeIngest(song.id, selectedRole, ytUrl.trim())
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt)
                        ) { Text("Import") }
                    }
                } else if (directUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            scope.launch {
                                dlProgress = 0f
                                VesperAudioManager.downloadDirectAudioUrl(context, directUrl, selectedRole) { dlProgress = it }
                                    .onSuccess { (name, path) ->
                                        onApplyJson(VesperNative.addChoirTrack(song.id, selectedRole, name, path, directUrl.trim()))
                                        statusBanner = "Downloaded $selectedRole track ($name)"
                                        trackTargetSong = null
                                    }
                                    .onFailure {
                                        dlProgress = null
                                        dlError = it.message
                                    }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt)
                    ) { Text("Download") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (ytRunning) VesperNative.cancelIngest()
                    trackTargetSong = null
                }) { Text("Close", color = TextSecondary) }
            }
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            containerColor = SlateCard,
            title = { Text("End ChoirSync Session?", color = TextPrimary) },
            text = { Text("Returning to Vesper Home will stop active rehearsal audio and LAN sync.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        connectedHostIp = null
                        VesperAudioManager.stop()
                        hostSyncPlaying = false
                        listenerPlaying = false
                        onApplyJson(VesperNative.setChoirSessionMode("IDLE", ""))
                        confirmExit = false
                        onBackHome()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LiveRed)
                ) { Text("End and return") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Stay", color = TextSecondary) } }
        )
    }
}

private fun formatAudioTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}
