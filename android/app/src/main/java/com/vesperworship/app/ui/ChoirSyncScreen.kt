package com.vesperworship.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.choirsync.ChoirSyncListenerClient
import com.vesperworship.app.choirsync.RemoteSessionSnapshot
import com.vesperworship.app.choirsync.VesperAudioManager
import com.vesperworship.app.model.*
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoirSyncScreen(
    state: VesperUiState,
    onApplyJson: (String) -> Unit,
    onBackHome: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Distinct role view: HOST (Director Console) vs LISTENER (Singer Console)
    var viewMode by remember { mutableStateOf(if (state.choirSession.mode == "LISTENER") "LISTENER" else "HOST") }
    var confirmExit by remember { mutableStateOf(false) }

    // Host state
    var hostTab by remember { mutableIntStateOf(0) } // 0=Tracks, 1=Members, 2=Sync
    var hostMonitorRole by remember { mutableStateOf("Full Mix") }
    var hostSyncPlaying by remember { mutableStateOf(false) }
    var showNewSongDialog by remember { mutableStateOf(false) }
    var trackTargetSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Listener state
    val memberId = remember { "singer-${Build.MODEL.replace(" ", "")}-${System.currentTimeMillis() % 10000}" }
    var singerName by remember { mutableStateOf(Build.MODEL ?: "Singer") }
    var preferredRole by remember { mutableStateOf("Tenor") }
    var manualHostIp by remember { mutableStateOf("") }
    var connectedHostIp by remember { mutableStateOf<String?>(null) }
    var connectedHostPort by remember { mutableIntStateOf(18765) }
    var clockOffsetMs by remember { mutableLongStateOf(0L) }
    var rttMs by remember { mutableLongStateOf(0L) }
    var remoteSession by remember { mutableStateOf<RemoteSessionSnapshot?>(null) }
    var downloadedTrackId by remember { mutableStateOf<String?>(null) }
    var downloadedTrackPath by remember { mutableStateOf<String?>(null) }
    var lastScheduledStartMs by remember { mutableLongStateOf(0L) }
    var listenerPlaying by remember { mutableStateOf(false) }

    // Poll Host member list when hosting
    LaunchedEffect(state.choirSession.mode) {
        while (state.choirSession.mode == "HOST") {
            delay(1500)
            onApplyJson(VesperNative.getStateJson())
        }
    }

    // Listener sync loop: polls Host, downloads assigned vocal part, starts playback at exact scheduled wall-clock ms
    LaunchedEffect(connectedHostIp, connectedHostPort, state.choirSession.calibrationOffsetMs) {
        val ip = connectedHostIp ?: return@LaunchedEffect
        while (connectedHostIp == ip) {
            ChoirSyncListenerClient.pollSession(ip, connectedHostPort, memberId, preferredRole)
                .onSuccess { snap ->
                    remoteSession = snap
                    // Pick track matching Host's assigned role, fallback to Full Mix
                    val matchingTrack = snap.activeTracks.firstOrNull { it.role.equals(snap.assignedRole, ignoreCase = true) }
                        ?: snap.activeTracks.firstOrNull { it.role.equals("Full Mix", ignoreCase = true) }
                        ?: snap.activeTracks.firstOrNull()

                    if (matchingTrack != null && matchingTrack.id != downloadedTrackId) {
                        ChoirSyncListenerClient.downloadTrackFromHost(context, ip, connectedHostPort, matchingTrack.id)
                            .onSuccess { path ->
                                downloadedTrackId = matchingTrack.id
                                downloadedTrackPath = path
                            }
                    }

                    if (snap.isPlaying && snap.startAtHostMs > 0L && snap.startAtHostMs != lastScheduledStartMs) {
                        val path = downloadedTrackPath
                        if (path != null) {
                            lastScheduledStartMs = snap.startAtHostMs
                            // Convert Host start timestamp to local wall-clock time + calibration offset
                            val localStartMs = snap.startAtHostMs - clockOffsetMs + state.choirSession.calibrationOffsetMs
                            val waitMs = localStartMs - System.currentTimeMillis()
                            if (waitMs > 0) {
                                delay(waitMs)
                            }
                            if (connectedHostIp == ip && remoteSession?.isPlaying == true) {
                                val ok = VesperAudioManager.playTrack(path) { listenerPlaying = false }
                                if (ok && waitMs < -40) {
                                    // Catch up if we joined slightly after start
                                    VesperAudioManager.seekTo((-waitMs).toInt())
                                }
                                listenerPlaying = ok
                            }
                        }
                    } else if (!snap.isPlaying && listenerPlaying) {
                        VesperAudioManager.stop()
                        listenerPlaying = false
                        lastScheduledStartMs = 0L
                    }
                }
            delay(450)
        }
    }

    val isBusy = state.choirSession.mode == "HOST" || connectedHostIp != null || hostSyncPlaying || listenerPlaying

    fun requestLeave() {
        if (isBusy) confirmExit = true else onBackHome()
    }

    Scaffold(
        containerColor = ObsidianCanvas,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SlateCard)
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
                            Text("ChoirSync", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                            Text(
                                if (viewMode == "HOST") "Director Host Console" else "Singer Listener Console",
                                color = ChoirCobalt,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // Distinct Host vs Join (Listener) Mode Selector
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = viewMode == "HOST",
                        onClick = {
                            if (connectedHostIp != null) {
                                connectedHostIp = null
                                VesperAudioManager.stop()
                                listenerPlaying = false
                            }
                            viewMode = "HOST"
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        label = { Text("Host Rehearsal", fontSize = 12.sp) }
                    )
                    SegmentedButton(
                        selected = viewMode == "LISTENER",
                        onClick = {
                            if (state.choirSession.mode == "HOST") {
                                onApplyJson(VesperNative.setChoirSessionMode("IDLE", ""))
                            }
                            VesperAudioManager.stop()
                            hostSyncPlaying = false
                            viewMode = "LISTENER"
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        label = { Text("Join as Singer", fontSize = 12.sp) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            statusBanner?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ChoirCobaltSurface,
                    border = BorderStroke(1.dp, ChoirCobaltBorder),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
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

            if (viewMode == "HOST") {
                // ================= DIRECTOR HOST CONSOLE =================
                val lanIp = remember { wifiOrHotspotLanIp() }
                val isHosting = state.choirSession.mode == "HOST"
                val activeSong = state.choirSongs.firstOrNull { it.id == state.choirSession.activeSongId }
                    ?: state.choirSongs.firstOrNull()

                // Master Host Broadcast & Start Sync Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isHosting) ChoirCobaltSurface else SlateCard,
                    border = BorderStroke(1.dp, if (isHosting) ChoirCobaltBorder else SubtleHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (isHosting) "HOST LIVE • $lanIp:${state.choirSession.hostPort}" else "Host Server Offline",
                                    color = if (isHosting) ChoirCobalt else TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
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

                        // Host monitor part selector
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VOCAL_ROLES.take(5).forEach { role ->
                                FilterChip(
                                    selected = hostMonitorRole == role,
                                    onClick = { hostMonitorRole = role },
                                    label = { Text(role, fontSize = 11.sp) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    val song = activeSong ?: return@Button
                                    val track = song.tracks.firstOrNull { it.role.equals(hostMonitorRole, ignoreCase = true) }
                                        ?: song.tracks.firstOrNull()
                                    if (track == null) {
                                        statusBanner = "Add at least one audio track to ${song.title} first."
                                        return@Button
                                    }
                                    if (!isHosting) {
                                        onApplyJson(VesperNative.setChoirSessionMode("HOST", "Vesper Choir Host"))
                                    }
                                    // Schedule start 1200ms in the future so all Listeners trigger at the exact same millisecond
                                    val startAt = System.currentTimeMillis() + 1200L
                                    onApplyJson(VesperNative.setHostPlayback(true, startAt, 0L))
                                    statusBanner = "Starting synchronized playback in 1.2s (${track.role})..."
                                    scope.launch {
                                        val wait = startAt - System.currentTimeMillis()
                                        if (wait > 0) delay(wait)
                                        val ok = VesperAudioManager.playTrack(track.localPath) {
                                            hostSyncPlaying = false
                                            onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                        }
                                        hostSyncPlaying = ok
                                        if (!ok) statusBanner = "Could not play ${track.label}"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = TextPrimary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Start Sync", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    VesperAudioManager.stop()
                                    hostSyncPlaying = false
                                    onApplyJson(VesperNative.setHostPlayback(false, 0L, 0L))
                                },
                                enabled = hostSyncPlaying || state.choirSession.isPlaying
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", fontSize = 13.sp)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Host sub-tabs: Songs & Parts | Choir Members
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = hostTab == 0, onClick = { hostTab = 0 }, label = { Text("Songs & Parts (${state.choirSongs.size})") })
                    FilterChip(selected = hostTab == 1, onClick = { hostTab = 1 }, label = { Text("Members (${state.choirSession.members.size})") })
                }

                Spacer(Modifier.height(8.dp))

                if (hostTab == 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showNewSongDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New Song", color = ChoirCobalt)
                        }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.choirSongs, key = { it.id }) { song ->
                            val isSelectedSong = song.id == state.choirSession.activeSongId
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = SlateCard,
                                border = BorderStroke(if (isSelectedSong) 1.5.dp else 1.dp, if (isSelectedSong) ChoirCobalt else SubtleHairline),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    onApplyJson(VesperNative.setHostActiveSong(song.id, song.title))
                                }
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text("${song.keySignature} · ${song.bpm} BPM · ${song.tracks.size} parts", color = TextSecondary, fontSize = 12.sp)
                                        }
                                        if (isSelectedSong) {
                                            Text("ACTIVE", color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    song.tracks.forEach { track ->
                                        Surface(shape = RoundedCornerShape(8.dp), color = SlateElevated, modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                    Box(Modifier.clip(RoundedCornerShape(5.dp)).background(ChoirCobalt.copy(alpha = 0.2f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                                        Text(track.role, color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                    }
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(track.label, color = TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Row {
                                                    IconButton(onClick = {
                                                        val ok = VesperAudioManager.playTrack(track.localPath) { hostSyncPlaying = false }
                                                        hostSyncPlaying = ok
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
                                            Text("Add Vocal Track", fontSize = 12.sp)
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
                } else {
                    // Members tab: Host assigns each connected singer's vocal part
                    if (state.choirSession.members.isEmpty()) {
                        Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("No singers connected yet", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("Turn on Host Server above, connect choir phones to the same Wi-Fi or Hotspot, and open ChoirSync → Join as Singer.", color = TextSecondary, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.choirSession.members, key = { it.id }) { member ->
                                Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(member.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                            Text("Assigned: ${member.assignedRole}", color = ChoirCobalt, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            VOCAL_ROLES.take(6).forEach { role ->
                                                FilterChip(
                                                    selected = member.assignedRole == role,
                                                    onClick = { onApplyJson(VesperNative.assignMemberRole(member.id, role)) },
                                                    label = { Text(role, fontSize = 11.sp) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // ================= SINGER LISTENER CONSOLE =================
                if (connectedHostIp == null) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Surface(shape = RoundedCornerShape(16.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Join Your Choir Director", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    OutlinedTextField(value = singerName, onValueChange = { singerName = it }, label = { Text("Your Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    Text("Preferred Vocal Part (Host can reassign anytime):", color = TextSecondary, fontSize = 12.sp)
                                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        VOCAL_ROLES.take(5).forEach { role ->
                                            FilterChip(selected = preferredRole == role, onClick = { preferredRole = role }, label = { Text(role, fontSize = 12.sp) })
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                statusBanner = "Scanning Wi-Fi for ChoirSync Host..."
                                                val json = withContext(Dispatchers.IO) { VesperNative.scanChoirHosts() }
                                                onApplyJson(json)
                                                val found = parseState(json).choirSession.discoveredHosts.size
                                                statusBanner = if (found > 0) "Found $found host(s) nearby — tap to join!" else "No host auto-discovered. Enter Host IP below."
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = TextPrimary),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Find Nearby Choir") }
                                }
                            }
                        }

                        if (state.choirSession.discoveredHosts.isNotEmpty()) {
                            items(state.choirSession.discoveredHosts, key = { it.hostIp }) { host ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ChoirCobaltSurface,
                                    border = BorderStroke(1.dp, ChoirCobaltBorder),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        scope.launch {
                                            statusBanner = "Syncing clock with ${host.hostIp}..."
                                            val clk = ChoirSyncListenerClient.measureClockOffset(host.hostIp, host.port).getOrNull()
                                            ChoirSyncListenerClient.joinHost(host.hostIp, host.port, memberId, singerName, preferredRole)
                                                .onSuccess { assigned ->
                                                    clockOffsetMs = clk?.offsetMs ?: 0L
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
                                        Column {
                                            Text(host.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                            Text("${host.hostIp}:${host.port} • ${host.activeSong}", color = TextSecondary, fontSize = 12.sp)
                                        }
                                        Text("JOIN", color = ChoirCobalt, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                }
                            }
                        }

                        item {
                            Surface(shape = RoundedCornerShape(16.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Manual Join by Host IP", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    OutlinedTextField(
                                        value = manualHostIp,
                                        onValueChange = { manualHostIp = it },
                                        placeholder = { Text("e.g. 192.168.43.1") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            val ip = manualHostIp.trim()
                                            if (ip.isBlank()) return@OutlinedButton
                                            scope.launch {
                                                statusBanner = "Connecting to $ip:18765..."
                                                val clk = ChoirSyncListenerClient.measureClockOffset(ip, 18765).getOrNull()
                                                ChoirSyncListenerClient.joinHost(ip, 18765, memberId, singerName, preferredRole)
                                                    .onSuccess { assigned ->
                                                        clockOffsetMs = clk?.offsetMs ?: 0L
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
                                    ) { Text("Connect") }
                                }
                            }
                        }
                    }
                } else {
                    // Connected Singer Stage View
                    val snap = remoteSession
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = ChoirCobaltSurface,
                            border = BorderStroke(1.5.dp, ChoirCobalt),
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
                                Text(snap?.activeSongTitle ?: "Syncing song...", color = ChoirCobalt, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (listenerPlaying) LiveRed else StandbyAmber))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        when {
                                            listenerPlaying -> "PLAYING IN SYNC WITH HOST"
                                            downloadedTrackPath != null -> "READY — Waiting for Host to press Start Sync"
                                            else -> "Downloading your part from Host..."
                                        },
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    "Host: $connectedHostIp • RTT ${rttMs}ms • Offset ${if (clockOffsetMs >= 0) "+" else ""}${clockOffsetMs}ms",
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Surface(shape = RoundedCornerShape(16.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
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
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                connectedHostIp = null
                                remoteSession = null
                                downloadedTrackId = null
                                downloadedTrackPath = null
                                lastScheduledStartMs = 0L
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

    trackTargetSong?.let { song ->
        var selectedRole by remember { mutableStateOf("Tenor") }
        var audioUrl by remember { mutableStateOf("") }
        var dlProgress by remember { mutableStateOf<Float?>(null) }
        var dlError by remember { mutableStateOf<String?>(null) }

        val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    VesperAudioManager.importLocalAudio(context, uri, selectedRole)
                        .onSuccess { (name, path) ->
                            onApplyJson(VesperNative.addChoirTrack(song.id, selectedRole, name, path, ""))
                            statusBanner = "Added $selectedRole track ($name) to ${song.title}"
                            trackTargetSong = null
                        }
                        .onFailure { dlError = it.message }
                }
            }
        }

        AlertDialog(
            onDismissRequest = { trackTargetSong = null },
            containerColor = SlateCard,
            title = { Text("Add Vocal Track • ${song.title}", color = TextPrimary, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Vocal Part Role:", color = TextSecondary, fontSize = 12.sp)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VOCAL_ROLES.forEach { role ->
                            FilterChip(selected = selectedRole == role, onClick = { selectedRole = role }, label = { Text(role, fontSize = 12.sp) })
                        }
                    }
                    Button(
                        onClick = { filePicker.launch(arrayOf("audio/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Audio (.mp3 / .m4a / .wav)")
                    }
                    HorizontalDivider(color = SubtleHairline)
                    OutlinedTextField(
                        value = audioUrl,
                        onValueChange = { audioUrl = it; dlError = null },
                        label = { Text("Direct Audio URL (.mp3/.wav/.m4a)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (dlProgress != null) {
                        LinearProgressIndicator(progress = { dlProgress!! }, color = ChoirCobalt, modifier = Modifier.fillMaxWidth())
                    }
                    dlError?.let { Text(it, color = LiveRed, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                if (audioUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            if (VesperAudioManager.isYouTubeUrl(audioUrl)) {
                                onApplyJson(VesperNative.upsertChoirSong(song.id, song.title, song.keySignature, song.bpm, audioUrl.trim()))
                                statusBanner = "Saved YouTube reference link. Import a local audio file or direct .mp3/.wav URL for offline ChoirSync."
                                trackTargetSong = null
                            } else {
                                scope.launch {
                                    dlProgress = 0f
                                    VesperAudioManager.downloadDirectAudioUrl(context, audioUrl, selectedRole) { dlProgress = it }
                                        .onSuccess { (name, path) ->
                                            onApplyJson(VesperNative.addChoirTrack(song.id, selectedRole, name, path, audioUrl.trim()))
                                            statusBanner = "Downloaded $selectedRole track ($name)"
                                            trackTargetSong = null
                                        }
                                        .onFailure {
                                            dlProgress = null
                                            dlError = it.message
                                        }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt)
                    ) { Text(if (VesperAudioManager.isYouTubeUrl(audioUrl)) "Save YouTube Ref" else "Download Audio") }
                }
            },
            dismissButton = { TextButton(onClick = { trackTargetSong = null }) { Text("Close", color = TextSecondary) } }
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
