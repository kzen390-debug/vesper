package com.vesperworship.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.choirsync.ChoirSyncListenerClient
import com.vesperworship.app.choirsync.InvalidPairingCodeException
import com.vesperworship.app.choirsync.PendingApprovalException
import com.vesperworship.app.choirsync.UnauthorizedSessionException
import com.vesperworship.app.choirsync.OnlineSongResult
import com.vesperworship.app.choirsync.OnlineSongsClient
import com.vesperworship.app.choirsync.ClockSyncResult
import com.vesperworship.app.choirsync.RemoteSessionSnapshot
import com.vesperworship.app.choirsync.VesperAudioManager
import com.vesperworship.app.choirsync.YouTubeSearchClient
import com.vesperworship.app.choirsync.YouTubeSearchResult
import com.vesperworship.app.model.*
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.ui.components.*
import com.vesperworship.app.ui.theme.*
import com.vesperworship.app.updater.VesperQrCodeBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    val scope = rememberCoroutineScope()

    val isHostScreen = initialMode != "LISTENER"
    val screenAccent = if (isHostScreen) ChoirCobalt else SingerAccent

    var confirmExit by remember { mutableStateOf(false) }

    // Host state
    var songSearchQuery by remember { mutableStateOf("") }
    var dockStage by remember { mutableIntStateOf(1) } // 0=Collapsed, 1=Expanded, 2=FullScreen Lyrics
    var dockPanel by remember { mutableIntStateOf(0) } // 0=Controls, 1=Audio & Sync, 2=Members
    var hostMonitorRole by remember { mutableStateOf("Full Mix") }
    var eqEnabled by remember { mutableStateOf(VesperAudioManager.isEqEnabled()) }
    var eqPreset by remember { mutableStateOf(VesperAudioManager.getEqPreset()) }
    var eqBands by remember { mutableStateOf(VesperAudioManager.getEqBandGains()) }
    var songPendingDelete by remember { mutableStateOf<ChoirSongUi?>(null) }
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
    var lyricsEditorSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var editingSongMeta by remember { mutableStateOf<ChoirSongUi?>(null) }
    var expandedTrackSongIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showTroubleshooting by remember { mutableStateOf(false) }
    var partHasNoAudio by remember { mutableStateOf(false) }
    var hostSyncJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var hostTrackOnsetMs by remember { mutableLongStateOf(0L) }
    var singerTrackOnsetMs by remember { mutableLongStateOf(0L) }
    val partSyncPrefs = remember { context.getSharedPreferences("vesper_part_sync", Context.MODE_PRIVATE) }
    var isAutoSyncingParts by remember { mutableStateOf(false) }
    var autoSyncProgress by remember { mutableStateOf<String?>(null) }
    var partSyncSummary by remember { mutableStateOf<String?>(null) }
    var inFlightAutoSyncKey by remember { mutableStateOf<String?>(null) }
    var inFlightAutoSyncJob by remember { mutableStateOf<Deferred<Map<String, Long>>?>(null) }
    var forceListenerResync by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        ChoirSyncListenerClient.init(context)
    }

    fun songTracksFingerprint(song: ChoirSongUi): String =
        song.tracks.sortedBy { it.role.lowercase() }.joinToString("|") {
            "${it.id}:${it.role}:${it.localPath}:${it.sha256}"
        }

    fun loadPartOffsets(song: ChoirSongUi): Map<String, Long> {
        val expectedFp = songTracksFingerprint(song)
        val savedFp = partSyncPrefs.getString("fp_${song.id}", null)
        if (savedFp != null && savedFp != expectedFp) return emptyMap()
        val raw = partSyncPrefs.getString("offsets_${song.id}", null) ?: return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, obj.optLong(k, 0L).coerceIn(0L, 60_000L))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun hasValidSavedOffsets(song: ChoirSongUi): Boolean {
        if (song.tracks.isEmpty()) return false
        val savedFp = partSyncPrefs.getString("fp_${song.id}", null)
        if (savedFp != songTracksFingerprint(song)) return false
        return loadPartOffsets(song).isNotEmpty()
    }

    fun saveAndBroadcastPartOffsets(song: ChoirSongUi, offsets: Map<String, Long>) {
        val obj = org.json.JSONObject()
        offsets.forEach { (k, v) -> obj.put(k, v.coerceIn(0L, 60_000L)) }
        val jsonStr = obj.toString()
        partSyncPrefs.edit()
            .putString("offsets_${song.id}", jsonStr)
            .putString("fp_${song.id}", songTracksFingerprint(song))
            .apply()
        VesperNative.setChoirPartOffsets(jsonStr)
    }

    fun broadcastSavedOffsetsForSong(song: ChoirSongUi): Map<String, Long> {
        val saved = loadPartOffsets(song)
        val obj = org.json.JSONObject()
        saved.forEach { (k, v) -> obj.put(k, v) }
        VesperNative.setChoirPartOffsets(obj.toString())
        return saved
    }

    suspend fun ensureSongAutoSynced(song: ChoirSongUi, force: Boolean = false): Map<String, Long> {
        if (song.tracks.isEmpty()) return emptyMap()
        val syncKey = "${song.id}|${songTracksFingerprint(song)}"
        if (!force && hasValidSavedOffsets(song)) {
            val saved = broadcastSavedOffsetsForSong(song)
            if (partSyncSummary == null && saved.isNotEmpty()) {
                partSyncSummary = "Synced: " + saved.entries.joinToString(" • ") { (r, ms) ->
                    "$r ${String.format("%.2fs", ms / 1000.0)}"
                }
            }
            return saved
        }
        val existingJob = inFlightAutoSyncJob
        if (!force && inFlightAutoSyncKey == syncKey && existingJob != null && existingJob.isActive) {
            return runCatching { existingJob.await() }.getOrElse { loadPartOffsets(song) }
        }
        if (force) {
            existingJob?.cancel()
        }
        isAutoSyncingParts = true
        autoSyncProgress = "Auto-syncing ${song.tracks.size} part(s)..."
        val pairs = song.tracks.map { it.role to it.localPath }
        val deferred = scope.async(Dispatchers.IO) {
            VesperAudioManager.autoSyncSongParts(pairs) { msg ->
                scope.launch { autoSyncProgress = msg }
            }
        }
        val offsetDeferred = scope.async {
            val result = deferred.await()
            saveAndBroadcastPartOffsets(song, result.offsetsMs)
            partSyncSummary = result.summary
            result.offsetsMs
        }
        inFlightAutoSyncKey = syncKey
        inFlightAutoSyncJob = offsetDeferred
        return try {
            offsetDeferred.await()
        } finally {
            if (inFlightAutoSyncJob === offsetDeferred) {
                inFlightAutoSyncJob = null
                inFlightAutoSyncKey = null
                autoSyncProgress = null
                isAutoSyncingParts = false
            }
        }
    }
    var previewingTrackId by remember { mutableStateOf<String?>(null) }
    var fullscreenHostSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var listenerFullscreenLyrics by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }
    var showManualPairing by remember { mutableStateOf(false) }
    var showEnlargedHostQr by remember { mutableStateOf(false) }
    var showListenerShareQr by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            statusBanner = "Camera permission is needed to scan the Host QR code."
        }
    }

    fun broadcastHostEq(enabled: Boolean, preset: String, bands: List<Float>) {
        val csv = bands.joinToString(",") { String.format(java.util.Locale.US, "%.3f", it) }
        VesperNative.setChoirEq(enabled, preset, csv)
    }
    var lastSongId by remember { mutableStateOf("") }

    // Stable persisted Singer memberId so reconnecting never creates duplicate members on Host
    val memberId = remember {
        val prefs = context.getSharedPreferences("vesper_choirsync", Context.MODE_PRIVATE)
        prefs.getString("stable_member_id", null) ?: run {
            val generated = "singer-${Build.MODEL.replace(" ", "").take(10)}-${(1000..9999).random()}"
            prefs.edit().putString("stable_member_id", generated).apply()
            generated
        }
    }
    var singerName by remember { mutableStateOf(Build.MODEL ?: "Singer") }
    var preferredRole by remember { mutableStateOf("Soprano") }
    var manualHostIp by remember { mutableStateOf("") }
    var pairingCodeInput by remember { mutableStateOf("") }
    var authToken by remember { mutableStateOf("") }
    var waitingApproval by remember { mutableStateOf(false) }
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

    // Always keep Rust active_song_id/title synced with an actual song in state.choirSongs
    LaunchedEffect(isHostScreen, state.choirSongs, state.choirSession.activeSongId) {
        if (!isHostScreen) return@LaunchedEffect
        val songs = state.choirSongs
        if (songs.isNotEmpty() && songs.none { it.id == state.choirSession.activeSongId }) {
            val first = songs.first()
            onApplyJson(VesperNative.setHostActiveSong(first.id, first.title))
        }
    }

    // AUTO-CALIBRATION HEARTBEAT ON HOST:
    // Every 2.0s while Host is playing in sync, publish Host's REAL audible MediaPlayer.currentPositionMs()
    // anchored to System.currentTimeMillis(). Calm cadence scales cleanly to many concurrent singers.
    LaunchedEffect(isHostScreen, hostSyncPlaying, hostPaused, isLocalPreview, state.choirSession.mode) {
        if (!isHostScreen || !hostSyncPlaying || hostPaused || isLocalPreview || state.choirSession.mode != "HOST") return@LaunchedEffect
        while (hostSyncPlaying && !hostPaused && !isLocalPreview && state.choirSession.mode == "HOST") {
            delay(2000)
            if (VesperAudioManager.isPlaying() && !isScrubbing) {
                val actualPos = VesperAudioManager.currentPositionMs().toLong()
                if (actualPos >= hostTrackOnsetMs) {
                    val musicalPos = (actualPos - hostTrackOnsetMs).coerceAtLeast(0L)
                    VesperNative.setHostPlayback(true, System.currentTimeMillis(), musicalPos)
                }
            }
        }
    }

    // Hold WIFI_MODE_FULL_LOW_LATENCY + MulticastLock during active Host or Singer sessions (2.4 GHz & 5 GHz)
    val wifiActive = (isHostScreen && state.choirSession.mode == "HOST") || (!isHostScreen && connectedHostIp != null)
    DisposableEffect(wifiActive) {
        val handle = if (wifiActive) ChoirSyncListenerClient.acquireWifiLowLatency(context) else null
        onDispose { handle?.release() }
    }

    // Combined 2.4 GHz & 5 GHz LAN Subnet + Directed UDP Broadcast scan helper for Singers
    suspend fun runEnhancedWifiScan(silent: Boolean = false): List<DiscoveredHostUi> {
        if (isScanningWifi) return (state.choirSession.discoveredHosts + subnetHosts).distinctBy { it.hostIp }
        isScanningWifi = true
        if (!silent) statusBanner = "Scanning 2.4 GHz & 5 GHz Wi-Fi / Hotspot for ChoirSync Host..."
        return try {
            // Run directed/unicast UDP AND direct Hotspot/Gateway HTTP probe together so
            // a phone hosting BOTH Mobile Hotspot and ChoirSync is discovered immediately.
            val (directedUdpHosts, gatewayHosts) = coroutineScope {
                val udpDef = async {
                    ChoirSyncListenerClient.withMulticastLock(context) {
                        ChoirSyncListenerClient.discoverUdpDirectedHosts(18764, context)
                    }
                }
                val gwDef = async {
                    ChoirSyncListenerClient.probeGatewayHosts(18765, context)
                }
                udpDef.await() to gwDef.await()
            }
            val fastHits = (gatewayHosts + directedUdpHosts).distinctBy { it.hostIp }
            val httpHosts = if (fastHits.isNotEmpty()) {
                fastHits
            } else {
                ChoirSyncListenerClient.scanLanSubnetForHosts(18765, context)
            }
            subnetHosts = (directedUdpHosts + httpHosts).distinctBy { it.hostIp }
            val udpJson = ChoirSyncListenerClient.withMulticastLock(context) {
                withContext(Dispatchers.IO) { VesperNative.scanChoirHosts() }
            }
            onApplyJson(udpJson)
            val udpHosts = parseState(udpJson).choirSession.discoveredHosts
            val merged = (directedUdpHosts + udpHosts + httpHosts).distinctBy { it.hostIp }
            val totalFound = merged.size
            if (!silent || totalFound > 0) {
                statusBanner = if (totalFound > 0) {
                    "Found $totalFound ChoirSync host(s) on your network — tap to join."
                } else {
                    "No host auto-detected yet. Make sure Host Server is ON or enter Host IP below."
                }
            }
            merged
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

    // Immediate background clock sync on connect + quality-guarded periodic 12s refresh
    LaunchedEffect(connectedHostIp, connectedHostPort) {
        val ip = connectedHostIp ?: return@LaunchedEffect
        while (connectedHostIp == ip) {
            ChoirSyncListenerClient.measureClockOffset(ip, connectedHostPort).onSuccess { res ->
                val cur = clockSync
                val ageMs = if (cur != null) SystemClock.elapsedRealtime() - cur.localElapsedAtSyncMs else Long.MAX_VALUE
                if (cur == null || res.rttMs <= cur.rttMs + 15L || (ageMs > 45_000L && res.rttMs < 90L)) {
                    clockSync = res
                    rttMs = res.rttMs
                }
            }
            delay(12_000)
        }
    }

    // Singer diff/fetch + SHA verification + STRICT exact-part assignment + AUTO-CALIBRATED phase-locked playback
    LaunchedEffect(connectedHostIp, connectedHostPort, state.choirSession.calibrationOffsetMs) {
        val ip = connectedHostIp ?: return@LaunchedEffect
        var consecutiveFailures = 0
        var wasDisconnected = false
        val driftHistory = ArrayDeque<Long>(3)
        var highDriftStreak = 0
        var lastHardSeekAtMs = 0L
        var lastSyncSeq = -1L
        var lastRemoteEqKey = ""
        val jitterBaseMs = (memberId.hashCode().toLong() and 0x7FFFFFFFL) % 140L
        while (connectedHostIp == ip) {
            ChoirSyncListenerClient.pollSession(ip, connectedHostPort, memberId, preferredRole, authToken)
                .onSuccess { snap ->
                    waitingApproval = false
                    if (wasDisconnected || clockSync == null) {
                        wasDisconnected = false
                        ChoirSyncListenerClient.measureClockOffset(ip, connectedHostPort).onSuccess { csRes ->
                            clockSync = csRes
                            rttMs = csRes.rttMs
                        }
                    }
                    consecutiveFailures = 0
                    reconnecting = false
                    remoteSession = snap
                    val eqKey = "${snap.eqEnabled}|${snap.eqPreset}|${snap.eqBands.joinToString(",")}"
                    if (eqKey != lastRemoteEqKey) {
                        lastRemoteEqKey = eqKey
                        VesperAudioManager.applyRemoteEq(snap.eqEnabled, snap.eqPreset, snap.eqBands)
                    }
                    // Apply Host-aligned per-part offset live whenever Auto-Sync Parts runs or updates
                    val hostPartOffset = snap.partOffsetsMs.entries.firstOrNull {
                        it.key.equals(snap.assignedRole, ignoreCase = true)
                    }?.value
                    if (hostPartOffset != null && hostPartOffset != singerTrackOnsetMs) {
                        singerTrackOnsetMs = hostPartOffset
                        driftHistory.clear()
                    }
                    val roleChanged = snap.assignedRole != lastAssignedRole
                    val songChanged = snap.activeSongId != lastSongId
                    val revChanged = snap.manifestRev != lastSeenRev

                    if (songChanged) {
                        lastSongId = snap.activeSongId
                        if (listenerPlaying || VesperAudioManager.isPlaying()) {
                            VesperAudioManager.stop()
                        }
                        listenerPlaying = false
                        lastScheduledStartMs = 0L
                        lastSyncSeq = -1L
                        singerTrackOnsetMs = 0L
                        driftHistory.clear()
                        highDriftStreak = 0
                        lastDriftMs = 0L
                    }

                    if (revChanged || roleChanged || songChanged) {
                        lastSeenRev = snap.manifestRev
                        lastAssignedRole = snap.assignedRole
                        // STRICT EXACT-ROLE MATCHING: Never fall back to Full Mix or another part.
                        val matchingTrack = snap.activeTracks.firstOrNull {
                            it.role.equals(snap.assignedRole, ignoreCase = true)
                        }

                        if (matchingTrack == null) {
                            // No audio assigned for this singer's part -> remain completely silent
                            partHasNoAudio = true
                            cachedTrackKey = null
                            cachedTrackPath = null
                            if (listenerPlaying || VesperAudioManager.isPlaying()) {
                                VesperAudioManager.stop()
                            }
                            listenerPlaying = false
                            lastScheduledStartMs = 0L
                            lastDriftMs = 0L
                            listenerReadiness = "Silent"
                            ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Silent", authToken)
                        } else {
                            partHasNoAudio = false
                            val key = "${matchingTrack.id}:${matchingTrack.sha256}"
                            if (key != cachedTrackKey) {
                                listenerReadiness = "Fetching"
                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Fetching", authToken)
                                ChoirSyncListenerClient.ensureTrackCachedVerified(context, ip, connectedHostPort, matchingTrack, authToken)
                                    .onSuccess { path ->
                                        cachedTrackKey = key
                                        cachedTrackPath = path
                                        singerTrackOnsetMs = snap.partOffsetsMs.entries.firstOrNull {
                                            it.key.equals(snap.assignedRole, ignoreCase = true)
                                        }?.value ?: withContext(Dispatchers.IO) {
                                            val det = VesperAudioManager.detectLeadingSilenceMs(path)
                                            if (det < 1_200L) det else 0L
                                        }
                                        listenerReadiness = "Ready"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Ready", authToken)
                                        if (snap.isPlaying && snap.startAtHostMs > 0L) {
                                            val calMs = state.choirSession.calibrationOffsetMs.toLong()
                                            lastScheduledStartMs = snap.startAtHostMs
                                            lastSyncSeq = snap.syncSeq
                                            val ok = withContext(Dispatchers.IO) {
                                                VesperAudioManager.playTrackCompensated(
                                                    localPath = path,
                                                    computeStartPosMs = {
                                                        val hostNowAfterPrep = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                                        val musicalPos = (snap.startPositionMs + (hostNowAfterPrep - snap.startAtHostMs) - calMs).coerceAtLeast(0L)
                                                        (singerTrackOnsetMs + musicalPos + 25L).toInt()
                                                    }
                                                ) { listenerPlaying = false }
                                            }
                                            if (ok) {
                                                listenerPlaying = true
                                                listenerReadiness = "Playing"
                                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing", authToken)
                                            }
                                        }
                                    }
                                    .onFailure {
                                        listenerReadiness = "Assigned"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Assigned", authToken)
                                    }
                            } else {
                                listenerReadiness = if (listenerPlaying) "Playing" else "Ready"
                                ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, listenerReadiness, authToken)
                            }
                        }
                    }

                    val calMs = state.choirSession.calibrationOffsetMs.toLong()
                    val hostNowMs = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()

                    if (snap.isPlaying && snap.startAtHostMs > 0L && !listenerPlaying) {
                        val path = cachedTrackPath
                        if (path != null) {
                            lastScheduledStartMs = snap.startAtHostMs
                            lastSyncSeq = snap.syncSeq
                            val waitBeforePrepare = (snap.startAtHostMs - hostNowMs) + calMs
                            val baseStartPos = (singerTrackOnsetMs + snap.startPositionMs).toInt()
                            if (waitBeforePrepare > 120L) {
                                val prewarmed = withContext(Dispatchers.IO) {
                                    VesperAudioManager.prewarmTrack(path, startPosMs = baseStartPos) {
                                        listenerPlaying = false
                                    }
                                }
                                val hostAfterPrepare = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                val remainingWait = (snap.startAtHostMs - hostAfterPrepare) + calMs
                                if (remainingWait > 0L) {
                                    val targetElapsedMs = SystemClock.elapsedRealtime() + remainingWait
                                    val sleepMs = (targetElapsedMs - SystemClock.elapsedRealtime() - 8L).coerceAtLeast(0L)
                                    if (sleepMs > 0L) delay(sleepMs)
                                    while (SystemClock.elapsedRealtime() < targetElapsedMs) { /* precision spin */ }
                                }
                                if (connectedHostIp == ip && remoteSession?.isPlaying == true) {
                                    val ok = if (prewarmed && remainingWait >= -30L) {
                                        VesperAudioManager.startPrewarmed()
                                    } else {
                                        withContext(Dispatchers.IO) {
                                            VesperAudioManager.playTrackCompensated(
                                                localPath = path,
                                                computeStartPosMs = {
                                                    val hn = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                                    val elapsed = (hn - snap.startAtHostMs - calMs).coerceAtLeast(0L)
                                                    (singerTrackOnsetMs + snap.startPositionMs + elapsed + 25L).toInt()
                                                }
                                            ) { listenerPlaying = false }
                                        }
                                    }
                                    listenerPlaying = ok
                                    if (ok) {
                                        lastDriftMs = 0L
                                        listenerReadiness = "Playing"
                                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing", authToken)
                                    }
                                } else if (prewarmed) {
                                    VesperAudioManager.stop()
                                }
                            } else {
                                // Already playing or immediate jump: compute seek pos AFTER MediaPlayer.prepare() finishes
                                val ok = withContext(Dispatchers.IO) {
                                    VesperAudioManager.playTrackCompensated(
                                        localPath = path,
                                        computeStartPosMs = {
                                            val hn = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                                            val elapsedAfterStart = (hn - snap.startAtHostMs - calMs).coerceAtLeast(0L)
                                            (singerTrackOnsetMs + snap.startPositionMs + elapsedAfterStart + 25L).toInt()
                                        }
                                    ) { listenerPlaying = false }
                                }
                                listenerPlaying = ok
                                if (ok) {
                                    lastDriftMs = 0L
                                    listenerReadiness = "Playing"
                                    ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, "Playing", authToken)
                                }
                            }
                        }
                    } else if (snap.isPlaying && listenerPlaying && snap.startAtHostMs > 0L && VesperAudioManager.isPlaying()) {
                        // Smooth PLL during steady 2s heartbeats; instant snap ONLY on real Host seek / Re-Sync All / Auto-Sync / Singer Re-Sync
                        val hostResynced = (lastSyncSeq >= 0L && snap.syncSeq != lastSyncSeq) || forceListenerResync
                        if (lastSyncSeq != snap.syncSeq) lastSyncSeq = snap.syncSeq
                        lastScheduledStartMs = snap.startAtHostMs
                        if (hostResynced) {
                            forceListenerResync = false
                            driftHistory.clear()
                            highDriftStreak = 0
                            // Fresh clock calibration on explicit Re-Sync so stale Wi-Fi drift is wiped out
                            ChoirSyncListenerClient.measureClockOffset(ip, connectedHostPort).onSuccess { csRes ->
                                clockSync = csRes
                                rttMs = csRes.rttMs
                            }
                        }
                        val freshHostNowMs = clockSync?.estimateHostNowMs() ?: System.currentTimeMillis()
                        val musicalExpectedMs = (snap.startPositionMs + (freshHostNowMs - snap.startAtHostMs) - calMs).coerceAtLeast(0L)
                        val expectedPosMs = singerTrackOnsetMs + musicalExpectedMs
                        val actualPosMs = VesperAudioManager.currentPositionMs().toLong()
                        val rawDriftMs = expectedPosMs - actualPosMs
                        if (driftHistory.size >= 3) driftHistory.removeFirst()
                        driftHistory.addLast(rawDriftMs)
                        val sortedDrift = driftHistory.sorted()
                        val driftMs = if (hostResynced) rawDriftMs else sortedDrift[sortedDrift.size / 2]
                        lastDriftMs = driftMs
                        val dur = VesperAudioManager.durationMs().toLong()
                        val nowMonoMs = SystemClock.elapsedRealtime()
                        if (dur > 0 && expectedPosMs < dur - 250L) {
                            when {
                                hostResynced && abs(rawDriftMs) > 28L -> {
                                    VesperAudioManager.resetPlaybackSpeed()
                                    VesperAudioManager.seekTo((expectedPosMs + 25L).toInt())
                                    lastHardSeekAtMs = nowMonoMs
                                    driftHistory.clear()
                                }
                                abs(driftMs) > 350L -> {
                                    highDriftStreak++
                                    if (highDriftStreak >= 2 && (nowMonoMs - lastHardSeekAtMs) >= 3500L) {
                                        VesperAudioManager.resetPlaybackSpeed()
                                        VesperAudioManager.seekTo((expectedPosMs + 30L).toInt())
                                        lastHardSeekAtMs = nowMonoMs
                                        highDriftStreak = 0
                                        driftHistory.clear()
                                    } else {
                                        VesperAudioManager.setPlaybackSpeed(if (driftMs > 0L) 1.045f else 0.955f)
                                    }
                                }
                                abs(driftMs) > 90L -> {
                                    highDriftStreak = 0
                                    VesperAudioManager.setPlaybackSpeed(if (driftMs > 0L) 1.04f else 0.96f)
                                }
                                abs(driftMs) > 18L -> {
                                    highDriftStreak = 0
                                    val nudge = (driftMs.toFloat() / 2400f).coerceIn(-0.03f, 0.03f)
                                    VesperAudioManager.setPlaybackSpeed(1.0f + nudge)
                                }
                                else -> {
                                    highDriftStreak = 0
                                    VesperAudioManager.resetPlaybackSpeed()
                                }
                            }
                        }
                    } else if (!snap.isPlaying && listenerPlaying) {
                        VesperAudioManager.stop()
                        listenerPlaying = false
                        lastScheduledStartMs = 0L
                        lastDriftMs = 0L
                        driftHistory.clear()
                        highDriftStreak = 0
                        listenerReadiness = if (cachedTrackPath != null) "Ready" else "Assigned"
                        ChoirSyncListenerClient.reportStatus(ip, connectedHostPort, memberId, listenerReadiness, authToken)
                    }
                }
                .onFailure { err ->
                    when (err) {
                        is PendingApprovalException -> {
                            waitingApproval = true
                            reconnecting = false
                            consecutiveFailures = 0
                            statusBanner = "Waiting for Host to approve your join request..."
                        }
                        is UnauthorizedSessionException -> {
                            waitingApproval = false
                            authToken = ""
                            connectedHostIp = null
                            remoteSession = null
                            VesperAudioManager.stop()
                            listenerPlaying = false
                            driftHistory.clear()
                            highDriftStreak = 0
                            statusBanner = "Session authorization expired or removed by Host."
                        }
                        else -> {
                            consecutiveFailures++
                            if (consecutiveFailures >= 3) {
                                reconnecting = true
                                wasDisconnected = true
                            }
                            if (consecutiveFailures >= 5 && listenerPlaying) {
                                VesperAudioManager.stop()
                                listenerPlaying = false
                                lastScheduledStartMs = 0L
                                lastDriftMs = 0L
                                driftHistory.clear()
                                highDriftStreak = 0
                                statusBanner = "Host disconnected — playback stopped. Reconnecting..."
                            }
                        }
                    }
                }
            val pollDelayMs = if (listenerPlaying) 650L + jitterBaseMs else 420L + (jitterBaseMs / 2L)
            delay(pollDelayMs)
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
        if (!VesperAudioManager.isLoaded() && !isScrubbing) {
            playbackPosMs = 0
        }
    }

    val isBusy = (isHostScreen && state.choirSession.mode == "HOST") || connectedHostIp != null || hostSyncPlaying || listenerPlaying

    fun requestLeave() {
        if (isBusy) confirmExit = true else onBackHome()
    }

    BackHandler(enabled = dockStage == 2 || isBusy) {
        if (dockStage == 2) {
            dockStage = 1
        } else {
            confirmExit = true
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            VesperAudioManager.stop()
        }
    }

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
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                VesperLivePulseDot(active = true, activeColor = ChoirCobalt, idleColor = TextTertiary, size = 6.dp)
                                Text("LIVE", color = Color(0xFF93C5FD), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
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
            val leadTimeMs = when {
                state.choirSession.freshTrackDistributed -> 2200L
                members.size >= 2 -> 1400L
                else -> 1000L
            }

            val displayedSongs = remember(state.choirSongs, songSearchQuery) {
                val base = state.choirSongs
                val q = songSearchQuery.trim()
                if (q.isEmpty()) base else base.filter { song ->
                    song.title.contains(q, ignoreCase = true) ||
                        song.keySignature.contains(q, ignoreCase = true) ||
                        song.lyrics.contains(q, ignoreCase = true) ||
                        song.tracks.any { it.label.contains(q, ignoreCase = true) || it.role.contains(q, ignoreCase = true) }
                }
            }

            val activeMonitorTrack = activeSong?.tracks?.firstOrNull { it.role.equals(hostMonitorRole, ignoreCase = true) }
                ?: activeSong?.tracks?.firstOrNull()

            val activeSongFp = activeSong?.let { songTracksFingerprint(it) } ?: ""
            LaunchedEffect(activeSong?.id, activeSongFp) {
                val song = activeSong ?: return@LaunchedEffect
                partSyncSummary = null
                if (song.tracks.isNotEmpty()) {
                    ensureSongAutoSynced(song, force = false)
                }
            }

            LaunchedEffect(activeSong?.id, activeMonitorTrack?.localPath, hostSyncPlaying) {
                if (!hostSyncPlaying && !VesperAudioManager.isLoaded()) {
                    val path = activeMonitorTrack?.localPath.orEmpty()
                    val probed = if (path.isNotBlank()) withContext(Dispatchers.IO) { VesperAudioManager.probeDurationMs(path) } else 0
                    playbackDurMs = probed
                    if (probed == 0) {
                        playbackPosMs = 0
                    } else if (playbackPosMs > probed) {
                        playbackPosMs = 0
                    }
                }
            }

            fun triggerHostSync(song: ChoirSongUi, monitorRoleOverride: String? = null, startMusicalPosMs: Long = 0L) {
                val desiredRole = monitorRoleOverride ?: hostMonitorRole
                val track = song.tracks.firstOrNull { it.role.equals(desiredRole, ignoreCase = true) }
                    ?: song.tracks.firstOrNull()
                if (track == null) {
                    statusBanner = "Add at least one audio track to ${song.title} first."
                    return
                }
                // Cancel any previous pending sync launch and stop any old song audio immediately!
                hostSyncJob?.cancel()
                VesperAudioManager.stop()
                hostSyncPlaying = false
                if (state.choirSession.activeSongId != song.id) {
                    onApplyJson(VesperNative.setHostActiveSong(song.id, song.title))
                }
                if (!isHosting) {
                    onApplyJson(VesperNative.setChoirSessionMode("HOST", "Vesper Choir Host"))
                }
                isLocalPreview = false
                hostPaused = false
                statusBanner = "Syncing ${song.title} (${track.role})..."
                hostSyncJob = scope.launch {
                    // 1) Automatically ensure all parts are aligned & intro silence trimmed before playback starts
                    val savedOffsets = ensureSongAutoSynced(song, force = false)
                    val onsetMs = savedOffsets.entries.firstOrNull {
                        it.key.equals(track.role, ignoreCase = true)
                    }?.value ?: 0L
                    hostTrackOnsetMs = onsetMs
                    val targetHostStartPos = (onsetMs + startMusicalPosMs).toInt()
                    val prewarmed = withContext(Dispatchers.IO) {
                        VesperAudioManager.prewarmTrack(track.localPath, startPosMs = targetHostStartPos) {
                            hostSyncPlaying = false
                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                        }
                    }
                    // 2) Broadcast musical position (0 or startMusicalPosMs) AFTER Host is prewarmed
                    val startAt = System.currentTimeMillis() + leadTimeMs
                    onApplyJson(VesperNative.setHostPlayback(true, startAt, startMusicalPosMs))

                    val initialWait = (startAt - System.currentTimeMillis()).coerceAtLeast(0L)
                    val targetMono = SystemClock.elapsedRealtime() + initialWait
                    val sleepMs = (targetMono - SystemClock.elapsedRealtime() - 6L).coerceAtLeast(0L)
                    if (sleepMs > 0L) delay(sleepMs)
                    while (SystemClock.elapsedRealtime() < targetMono) { /* precision launch */ }
                    val ok = if (prewarmed) {
                        VesperAudioManager.startPrewarmed()
                    } else {
                        VesperAudioManager.playTrack(track.localPath, startPosMs = targetHostStartPos) {
                            hostSyncPlaying = false
                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                        }
                    }
                    hostSyncPlaying = ok
                    if (ok) {
                        statusBanner = "Playing in sync: ${song.title} (${track.role})"
                        // 3) Auto-calibrate anchor to Host's REAL audible musical position once AudioFlinger starts!
                        delay(180)
                        val realPos = VesperAudioManager.currentPositionMs().toLong()
                        if (VesperAudioManager.isPlaying() && realPos >= 0L) {
                            val musicalPos = (realPos - hostTrackOnsetMs).coerceAtLeast(0L)
                            VesperNative.setHostPlayback(true, System.currentTimeMillis(), musicalPos)
                        }
                    } else {
                        statusBanner = "Could not play ${track.label}"
                    }
                }
            }

            val controllerExpanded = dockStage >= 1
            val controllerFullScreen = dockStage == 2

            // Host Layout: Songs + Inline Search on TOP, 3-Stage Collapsible Controller Dock on BOTTOM
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                if (!controllerFullScreen) {
                // Fixed inline Search Bar outside LazyColumn so keyboard focus NEVER drops while typing
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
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
                        if (songSearchQuery.isEmpty()) {
                            Text("Search choir songs, parts, or lyrics...", color = TextTertiary, fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = songSearchQuery,
                            onValueChange = {
                                songSearchQuery = it
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(ChoirCobalt),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (songSearchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Clear",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp).clickable { songSearchQuery = "" }
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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

                    // Clean Songs header row (+ New Song / All Songs)
                    item(key = "songs_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Songs (${state.choirSongs.size})",
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            TextButton(onClick = { showNewSongDialog = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New Song", color = ChoirCobalt, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }



                    if (displayedSongs.isEmpty()) {
                        item(key = "empty_songs") {
                            Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("No matching songs", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text("Tap + New Song above to add a rehearsal song or clear your search.", color = TextSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    items(displayedSongs, key = { it.id }) { song ->
                        val isSelectedSong = song.id == activeSong?.id
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xCC111722),
                            border = BorderStroke(if (isSelectedSong) 1.5.dp else 1.dp, if (isSelectedSong) ChoirCobalt else SubtleHairline),
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (song.id != activeSong?.id) {
                                    hostSyncJob?.cancel()
                                    VesperAudioManager.stop()
                                    hostSyncPlaying = false
                                    hostPaused = false
                                    isLocalPreview = false
                                    playbackPosMs = 0
                                    playbackDurMs = 0
                                    hostTrackOnsetMs = 0L
                                    onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                    onApplyJson(VesperNative.setHostActiveSong(song.id, song.title))
                                    statusBanner = "Selected ${song.title} — tap Start Sync to play"
                                }
                            }
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        Text("${song.keySignature} · ${song.bpm} BPM · ${song.tracks.size} parts", color = TextSecondary, fontSize = 12.sp)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (isSelectedSong) {
                                            Text("ACTIVE", color = ChoirCobalt, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                        }
                                        IconButton(
                                            onClick = { editingSongMeta = song },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "Edit Song",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = { songPendingDelete = song },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Remove Song",
                                                tint = LiveRed.copy(alpha = 0.85f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                if (song.tracks.isNotEmpty()) {
                                    val tracksExpanded = expandedTrackSongIds.contains(song.id)
                                    VesperCollapsibleAudioSection(
                                        tracks = song.tracks,
                                        expanded = tracksExpanded,
                                        onToggleExpanded = {
                                            expandedTrackSongIds = if (tracksExpanded) expandedTrackSongIds - song.id else expandedTrackSongIds + song.id
                                        },
                                        playingTrackId = if (isLocalPreview) previewingTrackId else null,
                                        onTogglePlay = { track ->
                                            if (isLocalPreview && previewingTrackId == track.id) {
                                                VesperAudioManager.stop()
                                                previewingTrackId = null
                                                isLocalPreview = false
                                                hostSyncPlaying = false
                                                hostPaused = false
                                            } else {
                                                val ok = VesperAudioManager.playTrack(track.localPath) {
                                                    previewingTrackId = null
                                                    hostSyncPlaying = false
                                                    hostPaused = false
                                                    isLocalPreview = false
                                                }
                                                previewingTrackId = if (ok) track.id else null
                                                isLocalPreview = ok
                                                hostSyncPlaying = ok
                                                hostPaused = false
                                                statusBanner = if (ok) "Previewing ${track.role}: ${track.label}" else "Unable to play ${track.label}"
                                            }
                                        },
                                        onRemoveTrack = { track ->
                                            if (previewingTrackId == track.id) {
                                                VesperAudioManager.stop()
                                                previewingTrackId = null
                                                isLocalPreview = false
                                                hostSyncPlaying = false
                                            }
                                            onApplyJson(VesperNative.removeChoirTrack(song.id, track.id))
                                        },
                                        accent = ChoirCobalt
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { trackTargetSong = song }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                        Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Import Audio", fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { lyricsEditorSong = song },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        border = BorderStroke(1.dp, if (song.lyrics.isNotBlank()) ChoirCobalt.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.22f))
                                    ) {
                                        Icon(Icons.Default.Lyrics, contentDescription = null, tint = if (song.lyrics.isNotBlank()) ChoirCobalt else TextSecondary, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(if (song.lyrics.isNotBlank()) "Edit Lyrics" else "Lyrics", fontSize = 12.sp)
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
                }
                }

                // BOTTOM: 3-Stage Collapsible Smoked-Glass Transport Controller Dock (Collapsed -> Controls/EQ/Members -> Full Screen Lyrics)
                val dockSwipeThresholdPx = with(LocalDensity.current) { 36.dp.toPx() }
                val dockDragModifier = Modifier.pointerInput(dockSwipeThresholdPx) {
                    var dragAccum = 0f
                    var gestureConsumed = false
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragAccum = 0f
                            gestureConsumed = false
                        },
                        onDragEnd = {
                            dragAccum = 0f
                            gestureConsumed = false
                        },
                        onDragCancel = {
                            dragAccum = 0f
                            gestureConsumed = false
                        },
                        onVerticalDrag = { _, dragAmount ->
                            if (gestureConsumed) return@detectVerticalDragGestures
                            dragAccum += dragAmount
                            if (dragAccum < -dockSwipeThresholdPx) {
                                dockStage = (dockStage + 1).coerceAtMost(2)
                                gestureConsumed = true
                            } else if (dragAccum > dockSwipeThresholdPx) {
                                dockStage = (dockStage - 1).coerceAtLeast(0)
                                if (dockStage == 0) dockPanel = 0
                                gestureConsumed = true
                            }
                        }
                    )
                }
                GlassSurface(
                    shape = RoundedCornerShape(topStart = if (controllerFullScreen) 0.dp else 24.dp, topEnd = if (controllerFullScreen) 0.dp else 24.dp),
                    tint = if (isHosting) Color(0xED0E1B30) else Color(0xED0D131F),
                    accentBorder = if (isHosting) ChoirCobalt else Color.White,
                    borderAlpha = if (isHosting) 0.42f else 0.16f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (controllerFullScreen) Modifier.weight(1f) else Modifier)
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .navigationBarsPadding()
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Gesture drag handle pill (requires 2 deliberate swipes up: 0->1, then 1->2)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(dockDragModifier)
                                .padding(top = 6.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(40.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(if (isHosting) ChoirCobalt.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.28f))
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (dockStage == 0) dockStage = 1
                                },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    VesperLivePulseDot(active = isHosting, activeColor = ChoirCobalt, idleColor = TextTertiary, size = 7.dp)
                                    Text(
                                        if (isHosting) "HOST LIVE • ${members.size} singer${if (members.size == 1) "" else "s"}" else "Host Server Offline",
                                        color = if (isHosting) ChoirCobalt else TextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    activeSong?.title ?: "Select a song above",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                // 3-Button Dock Switcher (Controls · EQ · Members); stays expanded when tapped while already expanded
                                val isControlsActive = dockStage == 1 && dockPanel == 0
                                val isAudioActive = dockStage == 1 && dockPanel == 1
                                val isMembersActive = dockStage == 1 && dockPanel == 2

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isControlsActive) ChoirCobalt.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f))
                                        .border(1.dp, if (isControlsActive) ChoirCobalt else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                        .clickable {
                                            dockPanel = 0
                                            dockStage = 1
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Tune, contentDescription = "Controls", tint = if (isControlsActive) ChoirCobalt else TextSecondary, modifier = Modifier.size(14.dp))
                                }

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isAudioActive) ChoirCobalt.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f))
                                        .border(1.dp, if (isAudioActive) ChoirCobalt else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                        .clickable {
                                            dockPanel = 1
                                            dockStage = 1
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Equalizer, contentDescription = "Audio & Sync", tint = if (isAudioActive) ChoirCobalt else TextSecondary, modifier = Modifier.size(14.dp))
                                }

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isMembersActive) ChoirCobalt.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.07f))
                                        .border(1.dp, if (isMembersActive) ChoirCobalt else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                        .clickable {
                                            dockPanel = 2
                                            dockStage = 1
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Groups, contentDescription = "Members", tint = if (isMembersActive) ChoirCobalt else TextSecondary, modifier = Modifier.size(14.dp))
                                    Text("${members.size}", color = if (isMembersActive) ChoirCobalt else TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }

                                // Full Screen Lyrics toggle: ONLY shown when expanded (dockStage >= 1), hidden when collapsed
                                AnimatedVisibility(
                                    visible = controllerExpanded,
                                    enter = fadeIn(tween(220, easing = FastOutSlowInEasing)) + scaleIn(tween(220, easing = FastOutSlowInEasing), initialScale = 0.90f),
                                    exit = fadeOut(tween(160, easing = FastOutSlowInEasing)) + scaleOut(tween(160, easing = FastOutSlowInEasing), targetScale = 0.90f)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (controllerFullScreen) ChoirCobalt.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f))
                                            .border(1.dp, if (controllerFullScreen) ChoirCobalt else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                            .clickable {
                                                dockStage = if (controllerFullScreen) 1 else 2
                                            }
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            if (controllerFullScreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                            contentDescription = if (controllerFullScreen) "Exit Full Screen" else "Full Screen Lyrics",
                                            tint = if (controllerFullScreen) ChoirCobalt else TextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }

                                if (!controllerExpanded) {
                                    IconButton(
                                        onClick = {
                                            if (hostSyncPlaying && VesperAudioManager.isLoaded()) {
                                                val nowPlaying = VesperAudioManager.togglePause()
                                                hostPaused = !nowPlaying
                                                if (isHosting && !isLocalPreview) {
                                                    if (nowPlaying) {
                                                        val pos = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                        onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), pos))
                                                    } else {
                                                        onApplyJson(VesperNative.setHostPlayback(false, 0L, playbackPosMs.toLong()))
                                                    }
                                                }
                                            } else {
                                                activeSong?.let { triggerHostSync(it, startMusicalPosMs = playbackPosMs.toLong().coerceAtLeast(0L)) }
                                            }
                                        },
                                        enabled = activeSong != null,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            if (hostSyncPlaying && !hostPaused) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (hostSyncPlaying && !hostPaused) "Pause" else "Start Sync",
                                            tint = ChoirCobalt
                                        )
                                    }
                                    if (hostSyncPlaying || state.choirSession.isPlaying) {
                                        IconButton(
                                            onClick = {
                                                hostSyncJob?.cancel()
                                                VesperAudioManager.stop()
                                                hostSyncPlaying = false
                                                hostPaused = false
                                                isScrubbing = false
                                                playbackPosMs = 0
                                                onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Default.Stop, contentDescription = "Stop", tint = LiveRed)
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = controllerExpanded,
                            enter = expandVertically(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ) + fadeIn(tween(220)),
                            exit = shrinkVertically(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            ) + fadeOut(tween(180)),
                            modifier = if (controllerFullScreen) Modifier.weight(1f) else Modifier
                        ) {
                            if (controllerFullScreen) {
                                val fsSong = activeSong
                                val fsParagraphs = remember(fsSong?.lyrics) {
                                    val formatted = OnlineSongsClient.formatLyricsIntoStanzas(fsSong?.lyrics.orEmpty())
                                    if (formatted.isBlank()) emptyList() else formatted.split(Regex("\n{2,}"))
                                }
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "LYRICS",
                                            color = ChoirCobalt,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.4.sp
                                        )
                                        if (fsSong != null) {
                                            Text(
                                                if (fsParagraphs.isEmpty()) "+ Add Lyrics" else "Edit Lyrics",
                                                color = ChoirCobalt,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.clickable { lyricsEditorSong = fsSong }
                                            )
                                        }
                                    }

                                    if (fsParagraphs.isEmpty()) {
                                        Box(
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                if (fsSong == null) "Select a song to view lyrics." else "No lyrics added yet. Tap '+ Add Lyrics' to search Hymnals or paste lyrics.",
                                                color = TextTertiary,
                                                fontSize = 14.sp,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(horizontal = 20.dp)
                                            )
                                        }
                                    } else {
                                        LazyColumn(
                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                            contentPadding = PaddingValues(vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(18.dp)
                                        ) {
                                            items(fsParagraphs.size) { idx ->
                                                Text(
                                                    text = fsParagraphs[idx],
                                                    color = TextPrimary,
                                                    fontSize = 19.sp,
                                                    lineHeight = 29.sp,
                                                    textAlign = TextAlign.Center,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Button(
                                            onClick = {
                                                if (hostSyncPlaying && VesperAudioManager.isLoaded()) {
                                                    val nowPlaying = VesperAudioManager.togglePause()
                                                    hostPaused = !nowPlaying
                                                    if (isHosting && !isLocalPreview) {
                                                        if (nowPlaying) {
                                                            val pos = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                            onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), pos))
                                                        } else {
                                                            onApplyJson(VesperNative.setHostPlayback(false, 0L, playbackPosMs.toLong()))
                                                        }
                                                    }
                                                } else {
                                                    fsSong?.let { triggerHostSync(it, startMusicalPosMs = playbackPosMs.toLong().coerceAtLeast(0L)) }
                                                }
                                            },
                                            enabled = fsSong != null,
                                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt),
                                            modifier = Modifier.weight(1f).height(40.dp)
                                        ) {
                                            Icon(
                                                if (hostSyncPlaying && !hostPaused) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                if (hostSyncPlaying && !hostPaused) "Pause Sync" else "Start Sync",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                hostSyncJob?.cancel()
                                                VesperAudioManager.stop()
                                                hostSyncPlaying = false
                                                hostPaused = false
                                                isScrubbing = false
                                                playbackPosMs = 0
                                                onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                            },
                                            enabled = hostSyncPlaying || state.choirSession.isPlaying,
                                            modifier = Modifier.height(40.dp)
                                        ) {
                                            Icon(Icons.Default.Stop, contentDescription = "Stop", tint = if (hostSyncPlaying || state.choirSession.isPlaying) LiveRed else TextTertiary, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Stop", fontSize = 12.sp)
                                        }
                                    }
                                }
                            } else when (dockPanel) {
                                2 -> {
                                    // PANEL 2: Connected Singers & Pairing
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 240.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("Connected Singers (${members.size})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                        if (state.choirSession.pairingCode.isNotBlank()) {
                                            val hostLanIp = remember(isHosting, state.choirSession.pairingCode) {
                                                wifiOrHotspotLanIp(context)
                                            }
                                            val hasValidLanIp = isValidPrivateLanIp(hostLanIp)
                                            val qrJoinUrl = if (hasValidLanIp) {
                                                "vesper://choirsync?host=$hostLanIp&port=${state.choirSession.hostPort}&code=${state.choirSession.pairingCode}"
                                            } else ""
                                            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xCC111A29), border = BorderStroke(1.dp, ChoirCobalt.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (qrJoinUrl.isNotBlank()) {
                                                        Column(
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(10.dp))
                                                                .clickable { showEnlargedHostQr = true }
                                                        ) {
                                                            VesperQrCodeBox(content = qrJoinUrl, size = 92.dp)
                                                            Spacer(Modifier.height(3.dp))
                                                            Text("Tap to Enlarge", color = ChoirCobalt, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                                                        }
                                                    }
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Text("Scan QR to Join", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                        val minsLeft = ((state.choirSession.pairingCodeExpiresMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                                                        Text(
                                                            if (minsLeft > 0L) "Code expires in ${minsLeft}m" else "Code auto-refreshing",
                                                            color = TextSecondary,
                                                            fontSize = 10.5.sp
                                                        )
                                                        Text(state.choirSession.pairingCode, color = ChoirCobalt, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = 4.sp)
                                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            VesperPillChip(label = "New Code", selected = false, accent = ChoirCobalt) {
                                                                onApplyJson(VesperNative.rotateChoirPairingCode())
                                                            }
                                                            if (qrJoinUrl.isNotBlank()) {
                                                                VesperPillChip(label = "Big QR", selected = true, accent = ChoirCobalt) {
                                                                    showEnlargedHostQr = true
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (members.isEmpty()) {
                                            Text(
                                                "No singers connected yet. Turn on Broadcast Server and have choir members tap Join as Singer on the same 2.4 GHz or 5 GHz Wi-Fi / Hotspot.",
                                                color = TextSecondary,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp
                                            )
                                        } else {
                                            members.forEach { member ->
                                                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xCC111722), border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                            Column(Modifier.weight(1f)) {
                                                                Text(member.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                                                Text(
                                                                    if (member.approval == "Pending") "Pending Host Approval • ${member.assignedRole}" else "${member.assignedRole} • ${member.readiness}",
                                                                    color = if (member.approval == "Pending") StandbyAmber else if (member.readiness == "Ready" || member.readiness == "Playing") ChoirCobalt else TextSecondary,
                                                                    fontSize = 11.5.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                )
                                                            }
                                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                                if (member.approval == "Pending") {
                                                                    VesperPillChip(label = "Approve", selected = true, accent = ChoirCobalt) {
                                                                        onApplyJson(VesperNative.approveChoirMember(member.id))
                                                                    }
                                                                }
                                                                VesperPillChip(label = "Remove", selected = false, accent = LiveRed) {
                                                                    onApplyJson(VesperNative.removeChoirMember(member.id))
                                                                }
                                                            }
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
                                1 -> {
                                    // PANEL 1: Audio Mixer, Vocal Parts, 5-Band Equalizer & All-Devices Sync
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 285.dp)
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // 1. Vocal Part selector (Full Mix, Soprano, Alto, Tenor, Bass, Accompaniment)
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text("Monitor Vocal Part", color = TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                VOCAL_ROLES.take(6).forEach { role ->
                                                    VesperPillChip(label = role, selected = hostMonitorRole == role, accent = ChoirCobalt) {
                                                        hostMonitorRole = role
                                                        if (hostSyncPlaying && !hostPaused && activeSong != null) {
                                                            val curMusical = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                            triggerHostSync(activeSong, monitorRoleOverride = role, startMusicalPosMs = curMusical)
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // 2. Song Volume
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                Text("Song Volume", color = TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                                Text("${if (isMuted) 0 else (volumeLevel * 100).toInt()}%", color = ChoirCobalt, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                            }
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
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(
                                                        if (isMuted || volumeLevel == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                                        contentDescription = "Mute",
                                                        tint = if (isMuted) StandbyAmber else TextSecondary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                VesperCircleSlider(
                                                    value = if (isMuted) 0f else volumeLevel,
                                                    onValueChange = { v ->
                                                        isMuted = false
                                                        volumeLevel = v
                                                        VesperAudioManager.setMuted(false)
                                                        VesperAudioManager.setVolume(v)
                                                    },
                                                    valueRange = 0f..1f,
                                                    accent = ChoirCobalt,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }

                                        // 3. Equalizer (Presets + 5-Band Sliders)
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color(0xCC111722),
                                            border = BorderStroke(1.dp, SubtleHairline),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text("Equalizer ($eqPreset)", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                                        Text("Synced live to all connected devices", color = TextSecondary, fontSize = 10.sp)
                                                    }
                                                    Switch(
                                                        checked = eqEnabled,
                                                        onCheckedChange = { en ->
                                                            eqEnabled = en
                                                            VesperAudioManager.setEqEnabled(en)
                                                            broadcastHostEq(en, eqPreset, eqBands)
                                                        }
                                                    )
                                                }
                                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    VesperAudioManager.EQ_PRESETS.keys.forEach { preset ->
                                                        VesperPillChip(label = preset, selected = eqPreset == preset && (eqEnabled || preset == "Flat"), accent = ChoirCobalt) {
                                                            VesperAudioManager.applyEqPreset(preset)
                                                            eqPreset = VesperAudioManager.getEqPreset()
                                                            eqEnabled = VesperAudioManager.isEqEnabled()
                                                            eqBands = VesperAudioManager.getEqBandGains()
                                                            broadcastHostEq(eqEnabled, eqPreset, eqBands)
                                                        }
                                                    }
                                                }
                                                VesperAudioManager.EQ_BAND_LABELS.forEachIndexed { idx, label ->
                                                    val gain = eqBands.getOrElse(idx) { 0f }
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text(label, color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(42.dp))
                                                        VesperCircleSlider(
                                                            value = gain,
                                                            onValueChange = { v ->
                                                                VesperAudioManager.setEqBandGain(idx, v)
                                                                eqBands = VesperAudioManager.getEqBandGains()
                                                                eqPreset = VesperAudioManager.getEqPreset()
                                                                eqEnabled = VesperAudioManager.isEqEnabled()
                                                                broadcastHostEq(eqEnabled, eqPreset, eqBands)
                                                            },
                                                            valueRange = -1f..1f,
                                                            accent = ChoirCobalt,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        val db = (gain * 12f).toInt()
                                                        Text("${if (db > 0) "+" else ""}${db}dB", color = TextTertiary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, modifier = Modifier.width(34.dp))
                                                    }
                                                }
                                            }
                                        }

                                        // 4. All-Devices Synchronization Controls
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = Color(0xCC111A29),
                                            border = BorderStroke(1.dp, ChoirCobalt.copy(alpha = 0.38f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text("All-Devices Sync", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                                        Text(
                                                            "${members.size} connected • $readyCount ready • 2.4/5 GHz Low-Latency",
                                                            color = TextSecondary,
                                                            fontSize = 10.5.sp
                                                        )
                                                    }
                                                    VesperPillChip(label = "Re-Sync All", selected = true, accent = ChoirCobalt) {
                                                        val song = activeSong
                                                        if (song != null) {
                                                            val savedOffsets = broadcastSavedOffsetsForSong(song)
                                                            val currentTrack = song.tracks.firstOrNull { it.role.equals(hostMonitorRole, ignoreCase = true) }
                                                                ?: song.tracks.firstOrNull()
                                                            if (currentTrack != null) {
                                                                savedOffsets.entries.firstOrNull { it.key.equals(currentTrack.role, ignoreCase = true) }?.value?.let {
                                                                    hostTrackOnsetMs = it
                                                                }
                                                            }
                                                        }
                                                        if (isHosting && hostSyncPlaying && VesperAudioManager.isLoaded() && !hostPaused) {
                                                            val curMusical = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                            onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), curMusical))
                                                            statusBanner = "Re-synced all ${members.size} connected device(s) to current beat"
                                                        } else if (song != null) {
                                                            triggerHostSync(song, startMusicalPosMs = playbackPosMs.toLong().coerceAtLeast(0L))
                                                        }
                                                    }
                                                }
                                                // Auto-Synchronize All Parts (Cross-Correlation + Leading Silence Trim)
                                                Button(
                                                    enabled = !isAutoSyncingParts && activeSong != null && activeSong.tracks.isNotEmpty(),
                                                    onClick = {
                                                        val song = activeSong ?: return@Button
                                                        scope.launch {
                                                            val offsets = ensureSongAutoSynced(song, force = true)
                                                            statusBanner = partSyncSummary ?: "Aligned ${offsets.size} part(s)"
                                                            val curTrack = song.tracks.firstOrNull { it.role.equals(hostMonitorRole, ignoreCase = true) }
                                                                ?: song.tracks.firstOrNull()
                                                            val newHostOnset = curTrack?.let { t ->
                                                                offsets.entries.firstOrNull { it.key.equals(t.role, ignoreCase = true) }?.value
                                                            }
                                                            if (newHostOnset != null) {
                                                                hostTrackOnsetMs = newHostOnset
                                                            }
                                                            if (hostSyncPlaying && !hostPaused) {
                                                                val curMusical = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                                triggerHostSync(song, startMusicalPosMs = curMusical)
                                                            }
                                                        }
                                                    },
                                                    colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = Color.White),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                                    modifier = Modifier.fillMaxWidth().height(38.dp)
                                                ) {
                                                    if (isAutoSyncingParts) {
                                                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(autoSyncProgress ?: "Auto-Syncing Parts...", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    } else {
                                                        Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Auto-Sync Parts & Trim Intro Silence", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                    }
                                                }
                                                val savedSummaryText = partSyncSummary ?: activeSong?.let { s ->
                                                    val saved = loadPartOffsets(s)
                                                    if (saved.isNotEmpty()) {
                                                        "Synced: " + saved.entries.joinToString(" • ") { (r, ms) -> "$r ${String.format("%.2fs", ms / 1000.0)}" }
                                                    } else null
                                                }
                                                savedSummaryText?.let { summary ->
                                                    Text(summary, color = Color(0xFF7DD3FC), fontSize = 10.sp, lineHeight = 13.sp)
                                                }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        "Sync Offset: ${if (state.choirSession.calibrationOffsetMs > 0) "+" else ""}${state.choirSession.calibrationOffsetMs}ms",
                                                        color = TextSecondary,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp
                                                    )
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        VesperPillChip(label = "-15ms", selected = false, accent = ChoirCobalt) {
                                                            onApplyJson(VesperNative.setCalibrationOffset((state.choirSession.calibrationOffsetMs - 15).coerceIn(-250, 250)))
                                                        }
                                                        VesperPillChip(label = "0", selected = state.choirSession.calibrationOffsetMs == 0, accent = ChoirCobalt) {
                                                            onApplyJson(VesperNative.setCalibrationOffset(0))
                                                        }
                                                        VesperPillChip(label = "+15ms", selected = false, accent = ChoirCobalt) {
                                                            onApplyJson(VesperNative.setCalibrationOffset((state.choirSession.calibrationOffsetMs + 15).coerceIn(-250, 250)))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    // PANEL 0: Clean Broadcast & Playback Transport Controls
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                if (members.isNotEmpty()) {
                                                    if (allReady) "$readyCount of ${members.size} singers ready" else "$readyCount of ${members.size} ready (can still start)"
                                                } else {
                                                    "Broadcast Server"
                                                },
                                                color = if (members.isNotEmpty() && !allReady) StandbyAmber else TextSecondary,
                                                fontSize = 12.sp
                                            )
                                            Switch(
                                                checked = isHosting,
                                                onCheckedChange = { enable ->
                                                    if (enable) {
                                                        if (activeSong != null) {
                                                            onApplyJson(VesperNative.setHostActiveSong(activeSong.id, activeSong.title))
                                                        }
                                                        onApplyJson(VesperNative.setChoirSessionMode("HOST", "Vesper Choir Host"))
                                                        broadcastHostEq(eqEnabled, eqPreset, eqBands)
                                                        statusBanner = "Host Server is live — singers can scan your QR code in Members or join on Wi-Fi."
                                                    } else {
                                                        VesperAudioManager.stop()
                                                        hostSyncPlaying = false
                                                        hostPaused = false
                                                        val hadMembers = state.choirSession.members.isNotEmpty()
                                                        scope.launch {
                                                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                                            if (hadMembers) delay(550)
                                                            onApplyJson(VesperNative.setChoirSessionMode("IDLE", "Vesper Choir Host"))
                                                            statusBanner = "Host session stopped"
                                                        }
                                                    }
                                                }
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = { activeSong?.let { triggerHostSync(it, startMusicalPosMs = playbackPosMs.toLong().coerceAtLeast(0L)) } },
                                                enabled = activeSong != null,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (allReady) ChoirCobalt else StandbyAmber,
                                                    contentColor = if (allReady) Color.White else ObsidianCanvas
                                                ),
                                                modifier = Modifier.weight(1.4f).height(44.dp)
                                            ) {
                                                Text(
                                                    if (allReady) "Start Sync" else "Start Anyway",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    hostSyncJob?.cancel()
                                                    VesperAudioManager.stop()
                                                    hostSyncPlaying = false
                                                    hostPaused = false
                                                    isScrubbing = false
                                                    playbackPosMs = 0
                                                    onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                                },
                                                enabled = hostSyncPlaying || state.choirSession.isPlaying,
                                                modifier = Modifier.weight(1f).height(44.dp)
                                            ) {
                                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Stop", fontSize = 13.sp, maxLines = 1, softWrap = false)
                                            }
                                        }

                                        if (activeSong != null) {
                                            val displayPos = if (isScrubbing && playbackDurMs > 0) (scrubFraction * playbackDurMs).toInt() else playbackPosMs
                                            fun applyHostSeek(targetMs: Int) {
                                                val clamped = targetMs.coerceIn(0, playbackDurMs.coerceAtLeast(0))
                                                playbackPosMs = clamped
                                                if (VesperAudioManager.isLoaded()) {
                                                    VesperAudioManager.seekTo(clamped)
                                                    if (isHosting && state.choirSession.isPlaying && !isLocalPreview) {
                                                        val musicalPos = (clamped.toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                        onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), musicalPos))
                                                    }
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
                                                    val songIdx = state.choirSongs.indexOfFirst { it.id == activeSong?.id }
                                                    fun switchHostSong(delta: Int) {
                                                        if (state.choirSongs.size <= 1 || songIdx < 0) return
                                                        val nextIdx = (songIdx + delta + state.choirSongs.size) % state.choirSongs.size
                                                        val target = state.choirSongs[nextIdx]
                                                        hostSyncJob?.cancel()
                                                        VesperAudioManager.stop()
                                                        previewingTrackId = null
                                                        isLocalPreview = false
                                                        hostSyncPlaying = false
                                                        hostPaused = false
                                                        playbackPosMs = 0
                                                        playbackDurMs = 0
                                                        onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                                        onApplyJson(VesperNative.setHostActiveSong(target.id, target.title))
                                                        statusBanner = "Switched active song to ${target.title}"
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        IconButton(
                                                            onClick = { switchHostSong(-1) },
                                                            enabled = state.choirSongs.size > 1,
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Song", tint = if (state.choirSongs.size > 1) TextPrimary else TextTertiary, modifier = Modifier.size(20.dp))
                                                        }
                                                        IconButton(
                                                            onClick = {
                                                                val target = if (VesperAudioManager.isLoaded()) VesperAudioManager.seekBy(-10_000) else (playbackPosMs - 10_000)
                                                                applyHostSeek(target)
                                                            },
                                                            enabled = playbackDurMs > 0,
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = if (playbackDurMs > 0) TextPrimary else TextTertiary, modifier = Modifier.size(20.dp))
                                                        }
                                                        IconButton(
                                                            onClick = {
                                                                if (hostSyncPlaying && VesperAudioManager.isLoaded()) {
                                                                    val nowPlaying = VesperAudioManager.togglePause()
                                                                    hostPaused = !nowPlaying
                                                                    if (isHosting && !isLocalPreview) {
                                                                        if (nowPlaying) {
                                                                            val pos = (VesperAudioManager.currentPositionMs().toLong() - hostTrackOnsetMs).coerceAtLeast(0L)
                                                                            onApplyJson(VesperNative.setHostPlayback(true, System.currentTimeMillis(), pos))
                                                                        } else {
                                                                            onApplyJson(VesperNative.setHostPlayback(false, 0L, playbackPosMs.toLong()))
                                                                        }
                                                                    }
                                                                } else {
                                                                    triggerHostSync(activeSong, startMusicalPosMs = playbackPosMs.toLong().coerceAtLeast(0L))
                                                                }
                                                            },
                                                            enabled = activeMonitorTrack != null,
                                                            modifier = Modifier.size(36.dp)
                                                        ) {
                                                            Icon(
                                                                if (hostSyncPlaying && !hostPaused) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                                contentDescription = if (hostSyncPlaying && !hostPaused) "Pause" else "Play",
                                                                tint = ChoirCobalt,
                                                                modifier = Modifier.size(22.dp)
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = {
                                                                val target = if (VesperAudioManager.isLoaded()) VesperAudioManager.seekBy(10_000) else (playbackPosMs + 10_000)
                                                                applyHostSeek(target)
                                                            },
                                                            enabled = playbackDurMs > 0,
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = if (playbackDurMs > 0) TextPrimary else TextTertiary, modifier = Modifier.size(20.dp))
                                                        }
                                                        IconButton(
                                                            onClick = { switchHostSong(1) },
                                                            enabled = state.choirSongs.size > 1,
                                                            modifier = Modifier.size(32.dp)
                                                        ) {
                                                            Icon(Icons.Default.SkipNext, contentDescription = "Next Song", tint = if (state.choirSongs.size > 1) TextPrimary else TextTertiary, modifier = Modifier.size(20.dp))
                                                        }
                                                    }
                                                    Text(formatAudioTime(playbackDurMs), color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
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
        } else {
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
                                    VOCAL_ROLES.take(6).forEach { role ->
                                        VesperPillChip(label = role, selected = preferredRole == role, accent = SingerAccent) { preferredRole = role }
                                    }
                                }
                                // Primary 1-tap QR Code Scanner
                                Button(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            showQrScanner = true
                                        } else {
                                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = SingerAccent, contentColor = Color(0xFF041016)),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Scan Host QR Code", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                }
                                OutlinedButton(
                                    onClick = { scope.launch { runEnhancedWifiScan(silent = false) } },
                                    enabled = !isScanningWifi,
                                    border = BorderStroke(1.dp, SingerAccent.copy(alpha = 0.45f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isScanningWifi) {
                                        CircularProgressIndicator(color = SingerAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scanning Wi-Fi & Hotspot...", color = SingerAccent, fontWeight = FontWeight.SemiBold)
                                    } else {
                                        Icon(Icons.Default.WifiFind, contentDescription = null, tint = SingerAccent, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Find Nearby Choir on Wi-Fi", color = SingerAccent, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                // Optional Manual 6-Digit Pairing Code (collapsible)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showManualPairing = !showManualPairing }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Or enter 6-digit Pairing Code (optional)",
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        if (showManualPairing) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                AnimatedVisibility(
                                    visible = showManualPairing,
                                    enter = expandVertically() + fadeIn(),
                                    exit = shrinkVertically() + fadeOut()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = pairingCodeInput,
                                            onValueChange = { pairingCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                                            label = { Text("6-Digit Pairing Code") },
                                            placeholder = { Text("000000") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                if (authToken.isBlank() && pairingCodeInput.trim().length != 6) {
                                                    statusBanner = "Enter the 6-digit pairing code shown on the Host device first."
                                                    return@Button
                                                }
                                                scope.launch {
                                                    var targetHost = discoveredMerged.firstOrNull()
                                                    if (targetHost == null && manualHostIp.isBlank()) {
                                                        targetHost = runEnhancedWifiScan(silent = false).firstOrNull()
                                                    }
                                                    val targetIp = targetHost?.hostIp ?: manualHostIp.trim()
                                                    val targetPort = targetHost?.port ?: 18765
                                                    if (targetIp.isBlank()) {
                                                        statusBanner = "No ChoirSync Host found yet — scan the Host QR code or enter Host IP below."
                                                        return@launch
                                                    }
                                                    statusBanner = "Connecting to ${targetHost?.name ?: targetIp}..."
                                                    ChoirSyncListenerClient.joinHost(targetIp, targetPort, memberId, singerName, preferredRole, pairingCodeInput, authToken)
                                                        .onSuccess { res ->
                                                            preferredRole = res.assignedRole
                                                            authToken = res.token
                                                            waitingApproval = !res.approval.equals("Approved", ignoreCase = true)
                                                            connectedHostPort = targetPort
                                                            connectedHostIp = targetIp
                                                            statusBanner = if (waitingApproval) {
                                                                "Join request sent • Waiting for Host approval"
                                                            } else {
                                                                "Connected! Assigned part: ${res.assignedRole}"
                                                            }
                                                        }
                                                        .onFailure { err ->
                                                            statusBanner = when (err) {
                                                                is InvalidPairingCodeException -> err.message ?: "Incorrect or expired pairing code. Ask Host for the current 6-digit code."
                                                                else -> "Connection failed: ${err.message}"
                                                            }
                                                        }
                                                }
                                            },
                                            enabled = !isScanningWifi && (pairingCodeInput.trim().length == 6 || authToken.isNotBlank()),
                                            colors = ButtonDefaults.buttonColors(containerColor = SingerAccent, contentColor = Color(0xFF041016)),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                            modifier = Modifier.padding(top = 6.dp).height(54.dp)
                                        ) {
                                            Text("Connect", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                        }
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
                                    if (authToken.isBlank() && pairingCodeInput.trim().length != 6) {
                                        statusBanner = "Enter the 6-digit pairing code shown on the Host device first."
                                        return@clickable
                                    }
                                    scope.launch {
                                        statusBanner = "Joining ${host.name}..."
                                        ChoirSyncListenerClient.joinHost(host.hostIp, host.port, memberId, singerName, preferredRole, pairingCodeInput, authToken)
                                            .onSuccess { res ->
                                                preferredRole = res.assignedRole
                                                authToken = res.token
                                                waitingApproval = !res.approval.equals("Approved", ignoreCase = true)
                                                connectedHostPort = host.port
                                                connectedHostIp = host.hostIp
                                                statusBanner = if (waitingApproval) {
                                                    "Join request sent to ${host.name} • Waiting for Host approval"
                                                } else {
                                                    "Connected to ${host.name} • Assigned: ${res.assignedRole}"
                                                }
                                            }
                                            .onFailure { err ->
                                                statusBanner = when (err) {
                                                    is InvalidPairingCodeException -> err.message ?: "Incorrect or expired pairing code. Ask Host for the current 6-digit code."
                                                    else -> "Could not connect: ${err.message}"
                                                }
                                            }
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
                                        if (authToken.isBlank() && pairingCodeInput.trim().length != 6) {
                                            statusBanner = "Enter the 6-digit pairing code shown on the Host device first."
                                            return@OutlinedButton
                                        }
                                        scope.launch {
                                            statusBanner = "Connecting to $ip:18765..."
                                            ChoirSyncListenerClient.joinHost(ip, 18765, memberId, singerName, preferredRole, pairingCodeInput, authToken)
                                                .onSuccess { res ->
                                                    preferredRole = res.assignedRole
                                                    authToken = res.token
                                                    waitingApproval = !res.approval.equals("Approved", ignoreCase = true)
                                                    connectedHostPort = 18765
                                                    connectedHostIp = ip
                                                    statusBanner = if (waitingApproval) {
                                                        "Join request sent • Waiting for Host approval"
                                                    } else {
                                                        "Connected! Assigned part: ${res.assignedRole}"
                                                    }
                                                }
                                                .onFailure { err ->
                                                    statusBanner = when (err) {
                                                        is InvalidPairingCodeException -> err.message ?: "Incorrect or expired pairing code. Ask Host for the current 6-digit code."
                                                        else -> "Connection failed: ${err.message}"
                                                    }
                                                }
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
                val rawLyrics = snap?.activeSongLyrics.orEmpty()
                val cleanLyrics = remember(rawLyrics) { OnlineSongsClient.formatLyricsIntoStanzas(rawLyrics) }
                val lyricParagraphs = remember(cleanLyrics) {
                    if (cleanLyrics.isBlank()) emptyList() else cleanLyrics.split(Regex("\n{2,}"))
                }
                val lyricsListState = rememberLazyListState()

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Compact Lyrics-First Header Strip (no bulky audio player!)
                    GlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        tint = SingerSurface,
                        accentBorder = if (partHasNoAudio) StandbyAmber else SingerAccent,
                        borderAlpha = 0.45f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = SingerAccent.copy(alpha = 0.18f), border = BorderStroke(1.dp, SingerAccent.copy(alpha = 0.45f))) {
                                        Text(
                                            (snap?.assignedRole ?: preferredRole).uppercase(),
                                            color = SingerAccent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            letterSpacing = 1.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Text(
                                        snap?.activeSongTitle ?: "Syncing song...",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    IconButton(
                                        onClick = {
                                            isMuted = !isMuted
                                            VesperAudioManager.setMuted(isMuted)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            if (isMuted || volumeLevel == 0f || partHasNoAudio) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                            contentDescription = "Mute",
                                            tint = if (isMuted || partHasNoAudio) StandbyAmber else TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            forceListenerResync = true
                                            statusBanner = "Re-syncing to Host beat..."
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Sync,
                                            contentDescription = "Re-Sync",
                                            tint = SingerAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { showListenerShareQr = true },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.QrCode2,
                                            contentDescription = "Share Session QR & Code",
                                            tint = SingerAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { listenerFullscreenLyrics = true },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Fullscreen,
                                            contentDescription = "Fullscreen Lyrics",
                                            tint = SingerAccent,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { showTroubleshooting = !showTroubleshooting },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Tune,
                                            contentDescription = "Troubleshooting",
                                            tint = if (showTroubleshooting) SingerAccent else TextTertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                VesperLivePulseDot(
                                    active = listenerPlaying && !reconnecting && !partHasNoAudio,
                                    activeColor = SingerAccent,
                                    idleColor = if (partHasNoAudio) TextTertiary else StandbyAmber,
                                    size = 7.dp
                                )
                                Text(
                                    when {
                                        reconnecting -> "Reconnecting to Host Wi-Fi..."
                                        partHasNoAudio -> "Silent — No ${snap?.assignedRole ?: preferredRole} track assigned"
                                        listenerReadiness == "Playing" -> if (snap?.eqEnabled == true) "Auto-Sync • Host EQ: ${snap.eqPreset}" else "Auto-Sync Active • Background Audio"
                                        listenerReadiness == "Ready" -> "Ready • Waiting for Director"
                                        listenerReadiness == "Fetching" -> "Syncing ${snap?.assignedRole ?: preferredRole} part..."
                                        else -> "Connected • Syncing..."
                                    },
                                    color = if (partHasNoAudio) StandbyAmber else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            AnimatedVisibility(visible = showTroubleshooting, enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, easing = FastOutSlowInEasing)), exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(160, easing = FastOutSlowInEasing))) {
                                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "Troubleshooting • RTT ${rttMs}ms • Drift ${if (lastDriftMs >= 0) "+" else ""}${lastDriftMs}ms",
                                        color = TextTertiary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Vol", color = TextSecondary, fontSize = 11.sp)
                                        VesperCircleSlider(
                                            value = if (isMuted) 0f else volumeLevel,
                                            onValueChange = { v ->
                                                isMuted = false
                                                volumeLevel = v
                                                VesperAudioManager.setMuted(false)
                                                VesperAudioManager.setVolume(v)
                                            },
                                            valueRange = 0f..1f,
                                            accent = SingerAccent,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedButton(
                                            onClick = {
                                                forceListenerResync = true
                                                val ip = connectedHostIp ?: return@OutlinedButton
                                                scope.launch {
                                                    ChoirSyncListenerClient.measureClockOffset(ip, connectedHostPort).onSuccess { csRes ->
                                                        clockSync = csRes
                                                        rttMs = csRes.rttMs
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) { Text("Re-sync", fontSize = 11.sp) }
                                    }
                                    Text(
                                        "Manual Offset (optional): ${if (state.choirSession.calibrationOffsetMs >= 0) "+" else ""}${state.choirSession.calibrationOffsetMs} ms",
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                    VesperCircleSlider(
                                        value = state.choirSession.calibrationOffsetMs.toFloat(),
                                        onValueChange = { onApplyJson(VesperNative.setCalibrationOffset(it.toInt())) },
                                        valueRange = -250f..250f,
                                        accent = SingerAccent,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    // CLEAN, BOXLESS REHEARSAL LYRICS CANVAS
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (lyricParagraphs.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Lyrics, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(34.dp))
                                    Text(
                                        "No lyrics added for this song yet",
                                        color = TextSecondary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        "Your director can fetch or edit lyrics from Host Session, and they will appear here automatically.",
                                        color = TextTertiary,
                                        fontSize = 12.5.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                state = lyricsListState,
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(lyricParagraphs.size) { idx ->
                                    val paragraph = lyricParagraphs[idx]
                                    if (paragraph.isBlank()) {
                                        Spacer(Modifier.height(10.dp))
                                    } else {
                                        Text(
                                            text = paragraph,
                                            color = TextPrimary,
                                            fontSize = 19.sp,
                                            lineHeight = 29.sp,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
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
                            partHasNoAudio = false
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
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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

    // Import Audio Dialog with YouTube Online Browser/Search + File / Direct URL Tab
    trackTargetSong?.let { song ->
        val clipboard = LocalClipboardManager.current
        var importTab by remember(song.id) { mutableIntStateOf(0) } // 0=YouTube, 1=File/URL
        var selectedRole by remember(song.id) { mutableStateOf(hostMonitorRole) }
        var ytInput by remember(song.id) { mutableStateOf("") }
        var ytSearchResults by remember(song.id) { mutableStateOf<List<YouTubeSearchResult>>(emptyList()) }
        var ytSearching by remember(song.id) { mutableStateOf(false) }
        var ytSearchError by remember(song.id) { mutableStateOf<String?>(null) }
        var directUrl by remember(song.id) { mutableStateOf("") }

        var ytRunning by remember(song.id) { mutableStateOf(false) }
        var ytStage by remember(song.id) { mutableStateOf("") }
        var ytBytesDone by remember(song.id) { mutableLongStateOf(0L) }
        var ytBytesTotal by remember(song.id) { mutableLongStateOf(0L) }
        var ytError by remember(song.id) { mutableStateOf<String?>(null) }

        var dlProgress by remember(song.id) { mutableStateOf<Float?>(null) }
        var dlError by remember(song.id) { mutableStateOf<String?>(null) }

        fun startYouTubeImport(targetUrlOrId: String) {
            ytError = null
            ytSearchError = null
            ytStage = "Resolving"
            ytBytesDone = 0L
            ytBytesTotal = 0L
            ytRunning = true
            VesperNative.startYouTubeIngest(song.id, selectedRole, targetUrlOrId.trim())
        }

        fun runYouTubeSearch(queryText: String) {
            val q = queryText.trim()
            if (q.isEmpty()) {
                ytSearchError = "Type a song title or paste a YouTube link."
                return
            }
            if (YouTubeSearchClient.looksLikeDirectYouTubeInput(q)) {
                startYouTubeImport(q)
                return
            }
            ytSearching = true
            ytSearchError = null
            ytError = null
            scope.launch {
                YouTubeSearchClient.searchVideos(q, maxResults = 15)
                    .onSuccess { results ->
                        ytSearchResults = results
                        if (results.isEmpty()) {
                            ytSearchError = "No YouTube videos found for '$q'. Try adding the artist or part name."
                        }
                    }
                    .onFailure { err ->
                        ytSearchError = err.message ?: "YouTube search failed. Check your internet connection."
                    }
                ytSearching = false
            }
        }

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
                    dlError = null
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

        val quickSearchQuery = remember(song.title, selectedRole) {
            if (selectedRole.equals("Full Mix", ignoreCase = true)) {
                "${song.title} choir"
            } else {
                "${song.title} $selectedRole"
            }
        }
        val inputIsDirectLink = remember(ytInput) { YouTubeSearchClient.looksLikeDirectYouTubeInput(ytInput) }

        AlertDialog(
            onDismissRequest = {
                if (ytRunning) VesperNative.cancelIngest()
                trackTargetSong = null
            },
            containerColor = SlateCard,
            title = { Text("Import Audio • ${song.title}", color = TextPrimary, fontSize = 17.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                        OutlinedTextField(
                            value = ytInput,
                            onValueChange = { ytInput = it; ytError = null; ytSearchError = null },
                            placeholder = { Text("Search YouTube or paste URL / ID", fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = ChoirCobalt, modifier = Modifier.size(18.dp))
                            },
                            trailingIcon = if (ytInput.isNotBlank() && !ytRunning) {
                                {
                                    IconButton(onClick = { ytInput = ""; ytError = null; ytSearchError = null }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            } else null,
                            singleLine = true,
                            enabled = !ytRunning,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runYouTubeSearch(ytInput) }),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (!ytRunning) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VesperPillChip(
                                    label = "Paste URL",
                                    selected = false,
                                    accent = StandbyAmber
                                ) {
                                    clipboard.getText()?.text?.let {
                                        ytInput = it.trim()
                                        ytError = null
                                        ytSearchError = null
                                    }
                                }
                                VesperPillChip(
                                    label = "Search: $quickSearchQuery",
                                    selected = false,
                                    accent = ChoirCobalt
                                ) {
                                    ytInput = quickSearchQuery
                                    runYouTubeSearch(quickSearchQuery)
                                }
                            }
                        }

                        if (ytSearching) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(color = ChoirCobalt, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Text("Searching YouTube...", color = ChoirCobalt, fontSize = 12.sp)
                            }
                        }

                        ytSearchError?.let { Text(it, color = StandbyAmber, fontSize = 12.sp) }

                        if (ytSearchResults.isNotEmpty() && !ytRunning) {
                            Text(
                                "${ytSearchResults.size} videos found — tap Import for $selectedRole",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(ytSearchResults, key = { it.videoId }) { video ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF141B29))
                                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                                            .clickable {
                                                startYouTubeImport("https://www.youtube.com/watch?v=${video.videoId}")
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                video.title,
                                                color = TextPrimary,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val meta = buildString {
                                                append(video.channel)
                                                if (video.duration.isNotBlank()) append(" • ${video.duration}")
                                                if (video.views.isNotBlank()) append(" • ${video.views}")
                                            }
                                            Text(
                                                meta,
                                                color = TextSecondary,
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                startYouTubeImport("https://www.youtube.com/watch?v=${video.videoId}")
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Text("Import", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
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
                        dlProgress?.let { prog ->
                            if (prog < 0f) {
                                LinearProgressIndicator(color = ChoirCobalt, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(progress = { prog }, color = ChoirCobalt, modifier = Modifier.fillMaxWidth())
                            }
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
                                if (ytInput.isBlank()) {
                                    ytInput = quickSearchQuery
                                    runYouTubeSearch(quickSearchQuery)
                                } else if (inputIsDirectLink) {
                                    startYouTubeImport(ytInput)
                                } else {
                                    runYouTubeSearch(ytInput)
                                }
                            },
                            enabled = !ytSearching,
                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt)
                        ) { Text(if (inputIsDirectLink) "Import" else "Search YouTube") }
                    }
                } else if (directUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            scope.launch {
                                dlError = null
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
                        confirmExit = false
                        val wasHosting = isHostScreen && state.choirSession.mode == "HOST"
                        val hadMembers = state.choirSession.members.isNotEmpty()
                        connectedHostIp = null
                        VesperAudioManager.stop()
                        hostSyncPlaying = false
                        listenerPlaying = false
                        if (wasHosting) {
                            scope.launch {
                                onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                if (hadMembers) delay(550)
                                onApplyJson(VesperNative.setChoirSessionMode("IDLE", ""))
                                onBackHome()
                            }
                        } else {
                            onApplyJson(VesperNative.setChoirSessionMode("IDLE", ""))
                            onBackHome()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LiveRed)
                ) { Text("End and return") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Stay", color = TextSecondary) } }
        )
    }

    if (showQrScanner) {
        VesperQrScannerDialog(
            accent = SingerAccent,
            onDismiss = { showQrScanner = false },
            onResult = { rawQr ->
                showQrScanner = false
                val parsed = parseChoirSyncQrPayload(rawQr)
                if (parsed == null) {
                    statusBanner = "Unrecognized QR code. Scan the ChoirSync Join QR shown in the Host's Members panel."
                } else {
                    manualHostIp = parsed.hostIp
                    pairingCodeInput = parsed.pairingCode
                    statusBanner = "QR scanned! Connecting to ${parsed.hostIp}..."
                    scope.launch {
                        ChoirSyncListenerClient.joinHost(
                            parsed.hostIp,
                            parsed.port,
                            memberId,
                            singerName,
                            preferredRole,
                            parsed.pairingCode,
                            authToken
                        ).onSuccess { res ->
                            preferredRole = res.assignedRole
                            authToken = res.token
                            waitingApproval = !res.approval.equals("Approved", ignoreCase = true)
                            connectedHostPort = parsed.port
                            connectedHostIp = parsed.hostIp
                            statusBanner = if (waitingApproval) {
                                "Join request sent via QR • Waiting for Host approval"
                            } else {
                                "Connected via QR! Assigned part: ${res.assignedRole}"
                            }
                        }.onFailure { err ->
                            statusBanner = when (err) {
                                is InvalidPairingCodeException -> err.message ?: "QR code expired. Ask Host to refresh the QR / pairing code."
                                else -> "QR connection failed: ${err.message}"
                            }
                        }
                    }
                }
            }
        )
    }

    if (showEnlargedHostQr && state.choirSession.pairingCode.isNotBlank()) {
        val hostLanIp = wifiOrHotspotLanIp(context)
        val qrJoinUrl = if (isValidPrivateLanIp(hostLanIp)) {
            "vesper://choirsync?host=$hostLanIp&port=${state.choirSession.hostPort}&code=${state.choirSession.pairingCode}"
        } else ""
        AlertDialog(
            onDismissRequest = { showEnlargedHostQr = false },
            containerColor = SlateCard,
            title = { Text("ChoirSync Join QR", color = TextPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (qrJoinUrl.isNotBlank()) {
                        VesperQrCodeBox(content = qrJoinUrl, size = 220.dp)
                    } else {
                        Text("Connect to Wi-Fi or turn on Mobile Hotspot to generate a Join QR code.", color = StandbyAmber, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                    }
                    Text(
                        "Pairing Code: ${state.choirSession.pairingCode}",
                        color = ChoirCobalt,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = 3.sp
                    )
                    if (isValidPrivateLanIp(hostLanIp)) {
                        Text("$hostLanIp:${state.choirSession.hostPort}", color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                    }
                    Text(
                        "Singers open ChoirSync → Join as Singer → Scan Host QR Code.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showEnlargedHostQr = false },
                    colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = Color.White)
                ) { Text("Done", fontWeight = FontWeight.SemiBold) }
            }
        )
    }

    // Phase 3: Host Lyrics Editor + Online LRCLIB Acquisition Dialog
    fullscreenHostSong?.let { song ->
        val clean = OnlineSongsClient.stripLrcTimestamps(song.lyrics).trim()
        VesperFullscreenLyricsOverlay(
            title = song.title,
            subtitle = "${song.keySignature} · ${song.bpm} BPM",
            lyrics = clean,
            accent = ChoirCobalt,
            onClose = { fullscreenHostSong = null },
            onEdit = {
                fullscreenHostSong = null
                lyricsEditorSong = song
            }
        )
    }

    val activeShareHostIp = connectedHostIp
    if (showListenerShareQr && activeShareHostIp != null) {
        val shareClipboard = LocalClipboardManager.current
        val shareHostIp = activeShareHostIp
        val shareCode = remoteSession?.pairingCode?.ifBlank { pairingCodeInput } ?: pairingCodeInput
        val shareUrl = if (shareCode.isNotBlank()) {
            "vesper://choirsync?host=$shareHostIp&port=$connectedHostPort&code=$shareCode"
        } else {
            "vesper://choirsync?host=$shareHostIp&port=$connectedHostPort"
        }
        AlertDialog(
            onDismissRequest = { showListenerShareQr = false },
            containerColor = SlateCard,
            title = {
                Column {
                    Text("Share ChoirSync Session", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Other singers can scan this QR or enter the code", color = TextSecondary, fontSize = 12.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VesperQrCodeBox(content = shareUrl, size = 210.dp)
                    if (shareCode.isNotBlank()) {
                        Text("6-Digit Pairing Code", color = TextSecondary, fontSize = 11.5.sp)
                        Text(
                            shareCode,
                            color = SingerAccent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp,
                            letterSpacing = 6.sp
                        )
                    }
                    Text(
                        "$shareHostIp:$connectedHostPort",
                        color = TextTertiary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                if (shareCode.isNotBlank()) {
                    Button(
                        onClick = {
                            shareClipboard.setText(androidx.compose.ui.text.AnnotatedString(shareCode))
                            statusBanner = "Copied pairing code: $shareCode"
                            showListenerShareQr = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SingerAccent)
                    ) {
                        Text("Copy Code")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showListenerShareQr = false }) {
                    Text("Close", color = TextSecondary)
                }
            }
        )
    }

    if (listenerFullscreenLyrics && connectedHostIp != null) {
        val snap = remoteSession
        val clean = OnlineSongsClient.formatLyricsIntoStanzas(snap?.activeSongLyrics.orEmpty())
        VesperFullscreenLyricsOverlay(
            title = snap?.activeSongTitle ?: "ChoirSync Lyrics",
            subtitle = (snap?.assignedRole ?: preferredRole).uppercase(),
            lyrics = clean,
            accent = SingerAccent,
            onClose = { listenerFullscreenLyrics = false }
        )
    }

    lyricsEditorSong?.let { song ->
        var lyricsText by remember(song.id) { mutableStateOf(OnlineSongsClient.stripLrcTimestamps(song.lyrics).trim()) }
        var lineMode by remember { mutableStateOf(false) }
        var searchQuery by remember(song.id) { mutableStateOf(song.title) }
        var searchArtist by remember(song.id) { mutableStateOf("") }
        var onlineResults by remember { mutableStateOf<List<OnlineSongResult>>(emptyList()) }
        var fetchingOnline by remember { mutableStateOf(false) }
        var fetchMessage by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { lyricsEditorSong = null },
            containerColor = SlateCard,
            title = {
                Column {
                    Text("Lyrics • ${song.title}", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Edit, reorder, or fetch clean lyrics", color = TextSecondary, fontSize = 12.sp)
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Online Lyrics Fetcher (LRCLIB) with optional Author/Artist filter
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Song Title", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = !fetchingOnline && (searchQuery.isNotBlank() || searchArtist.isNotBlank()),
                            onClick = {
                                fetchingOnline = true
                                fetchMessage = null
                                scope.launch {
                                    OnlineSongsClient.searchSongs(searchQuery, searchArtist)
                                        .onSuccess { list ->
                                            onlineResults = list
                                            fetchMessage = if (list.isEmpty()) "No online lyrics found for '$searchQuery'" else "${list.size} matches found — scroll & tap to load"
                                        }
                                        .onFailure { err ->
                                            fetchMessage = "Offline or lookup failed: ${err.message ?: "network error"}"
                                        }
                                    fetchingOnline = false
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(if (fetchingOnline) "..." else "Fetch", fontSize = 12.sp)
                        }
                    }

                    OutlinedTextField(
                        value = searchArtist,
                        onValueChange = { searchArtist = it },
                        label = { Text("Author / Artist (optional)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    fetchMessage?.let { msg ->
                        Text(msg, color = ChoirCobalt, fontSize = 11.5.sp)
                    }

                    if (onlineResults.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            onlineResults.forEach { res ->
                                val cleanFetched = OnlineSongsClient.formatLyricsIntoStanzas(res.plainLyrics.ifBlank { res.syncedLyrics })
                                val firstLine = cleanFetched.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SlateElevated,
                                    border = BorderStroke(1.dp, SubtleHairline),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        lyricsText = cleanFetched
                                        onlineResults = emptyList()
                                        fetchMessage = "Loaded lyrics from ${res.artist.ifBlank { "Online Catalog" }}"
                                    }
                                ) {
                                    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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

                    // Mode switcher: Full Text vs Line-by-Line Reorder
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !lineMode, onClick = { lineMode = false }, label = { Text("Full Text", fontSize = 12.sp) })
                        FilterChip(selected = lineMode, onClick = { lineMode = true }, label = { Text("Line-by-Line", fontSize = 12.sp) })
                    }

                    if (!lineMode) {
                        OutlinedTextField(
                            value = lyricsText,
                            onValueChange = { lyricsText = it },
                            label = { Text("Lyrics") },
                            minLines = 8,
                            maxLines = 14,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        val editableLines = remember(lyricsText) {
                            if (lyricsText.isEmpty()) mutableListOf("") else lyricsText.lines().toMutableList()
                        }
                        fun commitLines(updated: List<String>) {
                            lyricsText = updated.joinToString("\n")
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            editableLines.forEachIndexed { idx, lineText ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    OutlinedTextField(
                                        value = lineText,
                                        onValueChange = { v ->
                                            val next = editableLines.toMutableList()
                                            next[idx] = v
                                            commitLines(next)
                                        },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        enabled = idx > 0,
                                        onClick = {
                                            val next = editableLines.toMutableList()
                                            val tmp = next[idx - 1]; next[idx - 1] = next[idx]; next[idx] = tmp
                                            commitLines(next)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up", tint = TextSecondary, modifier = Modifier.size(16.dp)) }
                                    IconButton(
                                        enabled = idx < editableLines.lastIndex,
                                        onClick = {
                                            val next = editableLines.toMutableList()
                                            val tmp = next[idx + 1]; next[idx + 1] = next[idx]; next[idx] = tmp
                                            commitLines(next)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down", tint = TextSecondary, modifier = Modifier.size(16.dp)) }
                                    IconButton(
                                        onClick = {
                                            val next = editableLines.toMutableList()
                                            next.removeAt(idx)
                                            commitLines(next)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) { Icon(Icons.Default.Close, contentDescription = "Delete", tint = TextTertiary, modifier = Modifier.size(15.dp)) }
                                }
                            }
                            OutlinedButton(
                                onClick = { commitLines(editableLines + "") },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Line", fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onApplyJson(VesperNative.setChoirSongLyrics(song.id, OnlineSongsClient.stripLrcTimestamps(lyricsText).trim()))
                    statusBanner = "Saved lyrics for ${song.title} & synced to singers"
                    lyricsEditorSong = null
                }) { Text("Save Lyrics") }
            },
            dismissButton = {
                TextButton(onClick = { lyricsEditorSong = null }) { Text("Cancel") }
            }
        )
    }
    editingSongMeta?.let { song ->
        var editTitle by remember(song.id) { mutableStateOf(song.title) }
        var editKey by remember(song.id) { mutableStateOf(song.keySignature) }
        var editBpm by remember(song.id) { mutableStateOf(song.bpm.toString()) }
        var editYt by remember(song.id) { mutableStateOf(song.youtubeRefUrl) }
        AlertDialog(
            onDismissRequest = { editingSongMeta = null },
            containerColor = SlateCard,
            title = { Text("Edit Song Details", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Song Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = editKey, onValueChange = { editKey = it }, label = { Text("Key") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = editBpm, onValueChange = { editBpm = it.filter { c -> c.isDigit() } }, label = { Text("BPM") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = editYt, onValueChange = { editYt = it }, label = { Text("YouTube Reference URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cleanTitle = editTitle.trim()
                    if (cleanTitle.isNotEmpty()) {
                        onApplyJson(VesperNative.upsertChoirSong(song.id, cleanTitle, editKey.trim().ifBlank { "C Major" }, editBpm.toIntOrNull() ?: 80, editYt.trim()))
                        if (state.choirSession.activeSongId == song.id) {
                            onApplyJson(VesperNative.setHostActiveSong(song.id, cleanTitle))
                        }
                        statusBanner = "Updated '$cleanTitle'"
                        editingSongMeta = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingSongMeta = null }) { Text("Cancel") }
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
                        if (song.id == state.choirSession.activeSongId || song.tracks.any { it.id == previewingTrackId }) {
                            hostSyncJob?.cancel()
                            VesperAudioManager.stop()
                            hostSyncPlaying = false
                            hostPaused = false
                            isLocalPreview = false
                            previewingTrackId = null
                            playbackPosMs = 0
                            playbackDurMs = 0
                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                        }
                        onApplyJson(VesperNative.removeChoirSong(song.id))
                        statusBanner = "Removed ${song.title}"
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

private fun formatAudioTime(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}
