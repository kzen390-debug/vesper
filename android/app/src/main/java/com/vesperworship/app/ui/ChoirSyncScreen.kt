package com.vesperworship.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import com.vesperworship.app.choirsync.VesperAudioManager
import com.vesperworship.app.model.*
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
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
    var activeTab by remember { mutableIntStateOf(0) } // 0=Tracks, 1=Members, 2=Sync
    var confirmExit by remember { mutableStateOf(false) }

    var showNewSongDialog by remember { mutableStateOf(false) }
    var trackTargetSong by remember { mutableStateOf<ChoirSongUi?>(null) }
    var playingTrack by remember { mutableStateOf<Pair<String, ChoirTrackUi>?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val sessionActive = state.choirSession.mode != "IDLE"

    fun requestLeave() {
        if (sessionActive || isPlaying) {
            confirmExit = true
        } else {
            onBackHome()
        }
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
                                when (state.choirSession.mode) {
                                    "HOST" -> "Hosting on :${state.choirSession.hostPort}"
                                    "LISTENER" -> "Listener Mode"
                                    else -> "Rehearsal Studio"
                                },
                                color = ChoirCobalt,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = state.choirSession.mode == "HOST",
                            onClick = {
                                val next = if (state.choirSession.mode == "HOST") "IDLE" else "HOST"
                                onApplyJson(VesperNative.setChoirSessionMode(next, "Vesper Choir Host"))
                            },
                            label = { Text("Host", fontSize = 12.sp) }
                        )
                        FilterChip(
                            selected = state.choirSession.mode == "LISTENER",
                            onClick = {
                                val next = if (state.choirSession.mode == "LISTENER") "IDLE" else "LISTENER"
                                onApplyJson(VesperNative.setChoirSessionMode(next, ""))
                            },
                            label = { Text("Join", fontSize = 12.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("Tracks", "Members", "Sync").forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = activeTab == idx,
                            onClick = { activeTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        bottomBar = {
            playingTrack?.let { (songTitle, track) ->
                Surface(
                    color = ChoirCobaltSurface,
                    border = BorderStroke(1.dp, ChoirCobaltBorder),
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(songTitle, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${track.role} • ${track.label}", color = ChoirCobalt, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row {
                            IconButton(onClick = { isPlaying = VesperAudioManager.togglePause() }) {
                                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause", tint = TextPrimary)
                            }
                            IconButton(onClick = {
                                VesperAudioManager.stop()
                                isPlaying = false
                                playingTrack = null
                            }) {
                                Icon(Icons.Default.Stop, contentDescription = "Stop", tint = TextSecondary)
                            }
                        }
                    }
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

            when (activeTab) {
                0 -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Rehearsal Songs (${state.choirSongs.size})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Button(
                            onClick = { showNewSongDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = TextPrimary),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New Song", fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.choirSongs, key = { it.id }) { song ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = SlateCard,
                                border = BorderStroke(1.dp, SubtleHairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(song.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                            Text("${song.keySignature}  ·  ${song.bpm} BPM  ·  ${song.tracks.size} vocal tracks", color = TextSecondary, fontSize = 12.sp)
                                        }
                                        IconButton(onClick = { onApplyJson(VesperNative.removeChoirSong(song.id)) }) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove song", tint = TextTertiary)
                                        }
                                    }

                                    if (song.tracks.isEmpty()) {
                                        Text("No vocal tracks yet. Add Soprano, Alto, Tenor, Bass, or Full Mix audio.", color = TextTertiary, fontSize = 12.sp)
                                    } else {
                                        song.tracks.forEach { track ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = SlateElevated,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(ChoirCobalt.copy(alpha = 0.2f))
                                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                                        ) {
                                                            Text(track.role, color = ChoirCobalt, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                                        }
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(track.label, color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    Row {
                                                        IconButton(onClick = {
                                                            val ok = VesperAudioManager.playTrack(track.localPath) {
                                                                isPlaying = false
                                                            }
                                                            if (ok) {
                                                                playingTrack = song.title to track
                                                                isPlaying = true
                                                            } else {
                                                                statusBanner = "Could not play ${track.label}"
                                                            }
                                                        }) {
                                                            Icon(Icons.Default.PlayArrow, contentDescription = "Play part", tint = ChoirCobalt)
                                                        }
                                                        IconButton(onClick = { onApplyJson(VesperNative.removeChoirTrack(song.id, track.id)) }) {
                                                            Icon(Icons.Default.Close, contentDescription = "Remove track", tint = TextTertiary, modifier = Modifier.size(18.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { trackTargetSong = song },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Add Vocal Track", fontSize = 12.sp)
                                        }
                                        if (song.youtubeRefUrl.isNotBlank()) {
                                            TextButton(onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(song.youtubeRefUrl)))
                                                }
                                            }) {
                                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("YouTube Ref", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    val lanIp = remember { wifiOrHotspotLanIp() }
                    Surface(shape = RoundedCornerShape(16.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Local Wi-Fi / Hotspot Session", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text("Host Address: $lanIp:${state.choirSession.hostPort}", color = ChoirCobalt, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                            Text("Cellular & VPN interfaces are automatically excluded so choir phones connect reliably.", color = TextSecondary, fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            statusBanner = "Scanning LAN via UDP 18764..."
                                            val json = withContext(Dispatchers.IO) { VesperNative.scanChoirHosts() }
                                            onApplyJson(json)
                                            val count = parseState(json).choirSession.discoveredHosts.size
                                            statusBanner = if (count > 0) "Found $count ChoirSync host(s) nearby" else "No active ChoirSync hosts found on this Wi-Fi"
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt, contentColor = TextPrimary)
                                ) { Text("Find Nearby Choir") }
                            }
                            if (state.choirSession.discoveredHosts.isNotEmpty()) {
                                HorizontalDivider(color = SubtleHairline)
                                state.choirSession.discoveredHosts.forEach { host ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(host.name, color = TextPrimary, fontSize = 14.sp)
                                        Text("${host.hostIp}:${host.port}", color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Surface(shape = RoundedCornerShape(16.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Output Latency Calibration", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(
                                "Offset: ${if (state.choirSession.calibrationOffsetMs >= 0) "+" else ""}${state.choirSession.calibrationOffsetMs} ms",
                                color = ChoirCobalt,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 15.sp
                            )
                            Slider(
                                value = state.choirSession.calibrationOffsetMs.toFloat(),
                                onValueChange = { onApplyJson(VesperNative.setCalibrationOffset(it.toInt())) },
                                valueRange = -250f..250f
                            )
                            Text("Fine-tune Bluetooth or speaker delay so all singers hear the beat in lockstep.", color = TextSecondary, fontSize = 12.sp)
                        }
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
                    Text("Select Vocal Role:", color = TextSecondary, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VOCAL_ROLES.forEach { role ->
                            FilterChip(
                                selected = selectedRole == role,
                                onClick = { selectedRole = role },
                                label = { Text(role, fontSize = 12.sp) }
                            )
                        }
                    }
                    Button(
                        onClick = { filePicker.launch(arrayOf("audio/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = ChoirCobalt),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Audio File (.mp3 / .m4a / .wav)")
                    }
                    HorizontalDivider(color = SubtleHairline)
                    OutlinedTextField(
                        value = audioUrl,
                        onValueChange = { audioUrl = it; dlError = null },
                        label = { Text("Direct Audio URL or YouTube Reference") },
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
                                statusBanner = "Saved YouTube reference link to ${song.title}. Import a direct audio file/URL for offline sync."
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
                    ) { Text(if (VesperAudioManager.isYouTubeUrl(audioUrl)) "Attach YouTube Ref" else "Download Audio") }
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
            text = { Text("Returning to Vesper Home will stop active rehearsal audio and LAN discovery.", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        VesperAudioManager.stop()
                        isPlaying = false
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
