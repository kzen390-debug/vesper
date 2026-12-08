package com.vesperworship.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vesperworship.app.nativebridge.VesperNative
import com.vesperworship.app.presentation.VesperProjector
import com.vesperworship.app.ui.theme.*
import com.vesperworship.app.updater.ReleaseInfo
import com.vesperworship.app.updater.VesperUpdater
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

data class VerseUi(val id: String, val translation: String, val reference: String, val text: String)
data class SlideUi(val title: String, val subtitle: String, val pages: List<String>, val currentPage: Int)
data class ServiceUi(val id: String, val kind: String, val title: String, val subtitle: String, val body: String)
data class HymnUi(val id: String, val title: String, val author: String, val body: String)

data class VesperUiState(
    val engineVersion: String = "1.0.0",
    val preview: SlideUi? = null,
    val liveStatus: String = "STANDBY",
    val liveSlide: SlideUi? = null,
    val scalePercent: Int = 100,
    val serviceOrder: List<ServiceUi> = emptyList(),
    val hymns: List<HymnUi> = emptyList(),
    val noteTitle: String = "",
    val noteBody: String = "",
    val canUndoHymn: Boolean = false,
    val stateSha256: String = "",
    val lanRunning: Boolean = false,
    val lanPort: Int = 18770
)

class MainActivity : ComponentActivity() {
    private var projector: VesperProjector? = null
    private lateinit var displayManager: DisplayManager
    private var latestState: VesperUiState = VesperUiState()

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = attachExternalDisplay()
        override fun onDisplayRemoved(displayId: Int) = attachExternalDisplay()
        override fun onDisplayChanged(displayId: Int) = attachExternalDisplay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialJson = VesperNative.initEngine(filesDir.absolutePath)
        latestState = parseState(initialJson)

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        displayManager.registerDisplayListener(displayListener, null)
        attachExternalDisplay()

        setContent {
            VesperTheme {
                VesperAppRoot(
                    initialState = latestState,
                    onStateUpdated = { st ->
                        latestState = st
                        syncProjector(st)
                    },
                    hasExternalDisplay = {
                        displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()
                    }
                )
            }
        }
    }

    private fun attachExternalDisplay() {
        val displays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        if (displays.isNotEmpty()) {
            if (projector == null || projector?.display?.displayId != displays[0].displayId) {
                projector?.dismiss()
                projector = VesperProjector(this, displays[0]).also { it.show() }
            }
            syncProjector(latestState)
        } else {
            projector?.dismiss()
            projector = null
        }
    }

    private fun syncProjector(st: VesperUiState) {
        val slide = st.liveSlide
        val pageText = slide?.pages?.getOrNull(slide.currentPage).orEmpty()
        val pageInfo = if (slide != null) "LIVE ${slide.currentPage + 1}/${slide.pages.size.coerceAtLeast(1)}" else "STANDBY"
        projector?.render(
            status = st.liveStatus,
            title = slide?.title.orEmpty(),
            subtitle = slide?.subtitle.orEmpty(),
            pageText = pageText,
            pageInfo = pageInfo,
            scalePercent = st.scalePercent
        )
    }

    override fun onDestroy() {
        displayManager.unregisterDisplayListener(displayListener)
        projector?.dismiss()
        super.onDestroy()
    }
}

private fun parseSlide(obj: JSONObject?): SlideUi? {
    if (obj == null) return null
    val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
    val pages = (0 until pagesArr.length()).map { pagesArr.optString(it) }
    return SlideUi(
        title = obj.optString("title"),
        subtitle = obj.optString("subtitle"),
        pages = pages,
        currentPage = obj.optInt("current_page", 0)
    )
}

private fun parseState(raw: String): VesperUiState {
    val root = runCatching { JSONObject(raw) }.getOrElse { return VesperUiState() }
    val liveObj = root.optJSONObject("live")
    val svcArr = root.optJSONArray("service_order") ?: JSONArray()
    val hymnArr = root.optJSONArray("hymns") ?: JSONArray()
    val noteObj = root.optJSONObject("sermon_note")

    return VesperUiState(
        engineVersion = root.optString("engine_version", "1.0.0"),
        preview = parseSlide(root.optJSONObject("preview")),
        liveStatus = liveObj?.optString("status", "STANDBY") ?: "STANDBY",
        liveSlide = parseSlide(liveObj?.optJSONObject("slide")),
        scalePercent = liveObj?.optInt("scale_percent", 100) ?: 100,
        serviceOrder = (0 until svcArr.length()).map { i ->
            val o = svcArr.getJSONObject(i)
            ServiceUi(o.optString("id"), o.optString("kind"), o.optString("title"), o.optString("subtitle"), o.optString("body"))
        },
        hymns = (0 until hymnArr.length()).map { i ->
            val o = hymnArr.getJSONObject(i)
            HymnUi(o.optString("id"), o.optString("title"), o.optString("author"), o.optString("body"))
        },
        noteTitle = noteObj?.optString("title", "") ?: "",
        noteBody = noteObj?.optString("body", "") ?: "",
        canUndoHymn = root.optBoolean("can_undo_hymn", false),
        stateSha256 = root.optString("state_sha256", ""),
        lanRunning = root.optBoolean("lan_running", false),
        lanPort = root.optInt("lan_port", 18770)
    )
}

private fun parseVerses(raw: String): List<VerseUi> {
    val arr = runCatching { JSONArray(raw) }.getOrElse { return emptyList() }
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        VerseUi(o.optString("id"), o.optString("translation"), o.optString("reference"), o.optString("text"))
    }
}

private fun localLanIp(): String {
    return runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress ?: "127.0.0.1"
    }.getOrDefault("127.0.0.1")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VesperAppRoot(
    initialState: VesperUiState,
    onStateUpdated: (VesperUiState) -> Unit,
    hasExternalDisplay: () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uiState by remember { mutableStateOf(initialState) }
    var activeTab by remember { mutableIntStateOf(0) }
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var updateStatus by remember { mutableStateOf("Tap Check for Updates") }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    fun applyJson(raw: String) {
        val parsed = parseState(raw)
        uiState = parsed
        onStateUpdated(parsed)
    }

    LaunchedEffect(Unit) {
        VesperUpdater.checkForUpdate().onSuccess { rel ->
            updateInfo = rel
            updateStatus = if (rel.isNewer) "Update available: ${rel.tagName}" else "Up to date (${BuildConfig.VERSION_NAME})"
        }
    }

    Scaffold(
        containerColor = DeepSanctuary,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SanctuaryPine)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "VESPER",
                            color = BurnishedGold,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            fontSize = 18.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "v${BuildConfig.VERSION_NAME} • Rust",
                            color = MutedSage,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    if (updateInfo?.isNewer == true) {
                        AssistChip(
                            onClick = { activeTab = 4 },
                            label = { Text("Update ${updateInfo!!.tagName}", fontSize = 11.sp) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = BurnishedGold.copy(alpha = 0.2f),
                                labelColor = BurnishedGold
                            )
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LiveMonitorCard(
                    state = uiState,
                    onPrev = { applyJson(VesperNative.stepLivePage(-1)) },
                    onNext = { applyJson(VesperNative.stepLivePage(1)) },
                    onToggleBlackout = { applyJson(VesperNative.toggleBlackout()) },
                    onClear = { applyJson(VesperNative.clearLive()) }
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = SanctuaryPine) {
                val tabs = listOf(
                    Triple("Scripture", Icons.Default.MenuBook, 0),
                    Triple("Service", Icons.Default.FormatListNumbered, 1),
                    Triple("Hymns", Icons.Default.MusicNote, 2),
                    Triple("Notes", Icons.Default.EditNote, 3),
                    Triple("Sync", Icons.Default.Cast, 4)
                )
                tabs.forEach { (label, icon, idx) ->
                    NavigationBarItem(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = DeepSanctuary,
                            selectedTextColor = BurnishedGold,
                            indicatorColor = BurnishedGold,
                            unselectedIconColor = MutedSage,
                            unselectedTextColor = MutedSage
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            when (activeTab) {
                0 -> ScriptureTab(uiState, ::applyJson)
                1 -> ServiceTab(uiState, ::applyJson)
                2 -> HymnsTab(uiState, ::applyJson)
                3 -> NotesTab(uiState, ::applyJson)
                4 -> SyncAndUpdatesTab(
                    state = uiState,
                    hasExternalDisplay = hasExternalDisplay(),
                    updateInfo = updateInfo,
                    updateStatus = updateStatus,
                    downloadProgress = downloadProgress,
                    onToggleLan = { enable ->
                        if (enable) VesperNative.startLanServer(uiState.lanPort) else VesperNative.stopLanServer()
                        applyJson(VesperNative.getStateJson())
                    },
                    onScaleChange = { scale -> applyJson(VesperNative.setScalePercent(scale)) },
                    onCheckUpdate = {
                        scope.launch {
                            updateStatus = "Checking GitHub Releases..."
                            VesperUpdater.checkForUpdate()
                                .onSuccess { rel ->
                                    updateInfo = rel
                                    updateStatus = if (rel.isNewer) "New release ${rel.tagName} ready" else "You're on the latest version (${BuildConfig.VERSION_NAME})"
                                }
                                .onFailure { e ->
                                    updateStatus = "Check failed: ${e.message}"
                                }
                        }
                    },
                    onDownloadUpdate = { rel ->
                        scope.launch {
                            downloadProgress = 0f
                            updateStatus = "Downloading ${rel.apkName}..."
                            VesperUpdater.downloadAndInstall(context, rel) { p ->
                                downloadProgress = p
                            }.onSuccess {
                                downloadProgress = null
                                updateStatus = "Installer opened for ${rel.tagName}"
                            }.onFailure { e ->
                                downloadProgress = null
                                updateStatus = "Download failed: ${e.message}"
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun LiveMonitorCard(
    state: VesperUiState,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleBlackout: () -> Unit,
    onClear: () -> Unit
) {
    val badgeColor = when (state.liveStatus) {
        "LIVE" -> LiveCrimson
        "BLACKOUT" -> Color.Black
        else -> StandbyAmber
    }
    val slide = state.liveSlide
    val pageText = slide?.pages?.getOrNull(slide.currentPage).orEmpty()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MossGlass,
        border = BorderStroke(1.dp, if (state.liveStatus == "LIVE") LiveCrimson else MossBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            state.liveStatus,
                            color = WarmParchment,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        slide?.title ?: "Audience Standby",
                        color = WarmParchment,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (slide != null) {
                    Text(
                        "${slide.currentPage + 1}/${slide.pages.size.coerceAtLeast(1)} • ${state.scalePercent}%",
                        color = MutedSage,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
            if (state.liveStatus == "LIVE" && pageText.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    pageText,
                    color = WarmParchment.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPrev,
                    enabled = slide != null && slide.currentPage > 0,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) { Text("Prev", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = onNext,
                    enabled = slide != null && slide.currentPage + 1 < slide.pages.size,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) { Text("Next", fontSize = 12.sp) }
                Button(
                    onClick = onToggleBlackout,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.liveStatus == "BLACKOUT") BurnishedGold else Color(0xFF1F2A26),
                        contentColor = if (state.liveStatus == "BLACKOUT") DeepSanctuary else WarmParchment
                    ),
                    modifier = Modifier.weight(1.2f),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    Text(if (state.liveStatus == "BLACKOUT") "Restore" else "Blackout", fontSize = 12.sp)
                }
                TextButton(
                    onClick = onClear,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text("Clear", color = MutedSage, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
fun ScriptureTab(state: VesperUiState, onApply: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var translation by remember { mutableStateOf("ALL") }
    val results = remember(query, translation) {
        parseVerses(VesperNative.searchScripture(query, translation))
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search verse, book, or keyword (Rust FTS)...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ALL", "KJV", "TAG", "HIL").forEach { tr ->
                FilterChip(
                    selected = translation == tr,
                    onClick = { translation = tr },
                    label = { Text(tr) }
                )
            }
        }
        state.preview?.let { pv ->
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SanctuaryPine,
                border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("PREVIEW • ${pv.title}", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Button(
                            onClick = { onApply(VesperNative.publishPreview()) },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                        ) { Text("Go Live", fontSize = 12.sp) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        pv.pages.firstOrNull().orEmpty(),
                        color = WarmParchment,
                        fontSize = 13.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { verse ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MossGlass,
                    border = BorderStroke(1.dp, MossBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onApply(VesperNative.setPreview(verse.reference, verse.translation, verse.text, "SCRIPTURE"))
                        }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${verse.reference} (${verse.translation})", color = BurnishedGold, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = {
                                    onApply(VesperNative.addServiceItem("SCRIPTURE", verse.reference, verse.translation, verse.text))
                                }) { Text("+ Service", fontSize = 12.sp) }
                                Button(
                                    onClick = {
                                        onApply(VesperNative.publishDirect(verse.reference, verse.translation, verse.text, "SCRIPTURE"))
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                ) { Text("Live", fontSize = 12.sp) }
                            }
                        }
                        Text(verse.text, color = WarmParchment, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun ServiceTab(state: VesperUiState, onApply: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text("Worship Service Order (${state.serviceOrder.size})", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.serviceOrder, key = { it.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MossGlass,
                    border = BorderStroke(1.dp, MossBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = WarmParchment, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(item.subtitle, color = MutedSage, fontSize = 12.sp)
                            }
                            Row {
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, -1)) }) {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up")
                                }
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, 1)) }) {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down")
                                }
                                IconButton(onClick = { onApply(VesperNative.removeServiceItem(item.id)) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = LiveCrimson)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                onApply(VesperNative.setPreview(item.title, item.subtitle, item.body, item.kind))
                            }) { Text("Preview", fontSize = 12.sp) }
                            Button(onClick = {
                                onApply(VesperNative.publishDirect(item.title, item.subtitle, item.body, item.kind))
                            }) { Text("Go Live", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HymnsTab(state: VesperUiState, onApply: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Custom Hymns (${state.hymns.size})", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.canUndoHymn) {
                    OutlinedButton(onClick = { onApply(VesperNative.undoRemoveHymn()) }) {
                        Text("Undo Remove", fontSize = 12.sp)
                    }
                }
                Button(onClick = { showAdd = !showAdd }) {
                    Text(if (showAdd) "Close" else "+ Add Hymn", fontSize = 12.sp)
                }
            }
        }
        if (showAdd) {
            Spacer(Modifier.height(8.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = SanctuaryPine, border = BorderStroke(1.dp, MossBorder)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Hymn Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Author / Rights") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Lyrics (blank line = new slide)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            if (title.isNotBlank() && body.isNotBlank()) {
                                onApply(VesperNative.upsertHymn("", title.trim(), author.trim(), body.trim()))
                                title = ""; author = ""; body = ""; showAdd = false
                            }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Save Hymn") }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.hymns, key = { it.id }) { hymn ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MossGlass,
                    border = BorderStroke(1.dp, MossBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(hymn.title, color = WarmParchment, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(hymn.author.ifBlank { "Custom Library" }, color = MutedSage, fontSize = 12.sp)
                            }
                            IconButton(onClick = { onApply(VesperNative.removeHymn(hymn.id)) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = LiveCrimson)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                onApply(VesperNative.addServiceItem("HYMN", hymn.title, hymn.author, hymn.body))
                            }) { Text("+ Service", fontSize = 12.sp) }
                            Button(onClick = {
                                onApply(VesperNative.publishDirect(hymn.title, hymn.author, hymn.body, "HYMN"))
                            }) { Text("Go Live", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NotesTab(state: VesperUiState, onApply: (String) -> Unit) {
    var title by remember(state.noteTitle) { mutableStateOf(state.noteTitle) }
    var body by remember(state.noteBody) { mutableStateOf(state.noteBody) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StandbyAmber.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, StandbyAmber.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "PRIVATE OPERATOR DRAFT — Never projected to HDMI or LAN Receiver.",
                color = StandbyAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(10.dp)
            )
        }
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Sermon Title") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = body,
            onValueChange = { body = it },
            label = { Text("Notes & Outline") },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
        Button(
            onClick = { onApply(VesperNative.saveSermonNote(title, body)) },
            modifier = Modifier.align(Alignment.End)
        ) { Text("Save Atomically (SHA-256)") }
    }
}

@Composable
fun SyncAndUpdatesTab(
    state: VesperUiState,
    hasExternalDisplay: Boolean,
    updateInfo: ReleaseInfo?,
    updateStatus: String,
    downloadProgress: Float?,
    onToggleLan: (Boolean) -> Unit,
    onScaleChange: (Int) -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit
) {
    val lanIp = remember { localLanIp() }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MossGlass, border = BorderStroke(1.dp, MossBorder), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Projection & External Display", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        if (hasExternalDisplay) "External Display Connected — Mirroring LIVE output" else "No external HDMI/wireless display detected",
                        color = WarmParchment,
                        fontSize = 13.sp
                    )
                    Text("Scripture Scale: ${state.scalePercent}% (lossless pagination)", color = MutedSage, fontSize = 12.sp)
                    Slider(
                        value = state.scalePercent.toFloat(),
                        onValueChange = { onScaleChange(it.toInt()) },
                        valueRange = 70f..160f,
                        steps = 8
                    )
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MossGlass, border = BorderStroke(1.dp, MossBorder), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Rust LAN Receiver Server", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("View-only live slide mirror on local Wi-Fi/hotspot", color = MutedSage, fontSize = 12.sp)
                        }
                        Switch(checked = state.lanRunning, onCheckedChange = onToggleLan)
                    }
                    if (state.lanRunning) {
                        Text(
                            "Open on projector/tablet: http://$lanIp:${state.lanPort}",
                            color = WarmParchment,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = MossGlass, border = BorderStroke(1.dp, BurnishedGold.copy(alpha = 0.6f)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Vesper App Updater", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("Installed: v${BuildConfig.VERSION_NAME} (Rust core ${state.engineVersion})", color = WarmParchment, fontSize = 13.sp)
                    Text(updateStatus, color = MutedSage, fontSize = 12.sp)
                    if (downloadProgress != null) {
                        LinearProgressIndicator(progress = { downloadProgress }, modifier = Modifier.fillMaxWidth())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onCheckUpdate) { Text("Check for Updates") }
                        if (updateInfo != null && updateInfo.apkUrl.isNotBlank()) {
                            Button(onClick = { onDownloadUpdate(updateInfo) }) {
                                Text(if (updateInfo.isNewer) "Install ${updateInfo.tagName}" else "Reinstall ${updateInfo.tagName}")
                            }
                        }
                    }
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SanctuaryPine, border = BorderStroke(1.dp, MossBorder), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Atomic State Integrity", color = BurnishedGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "SHA-256: ${state.stateSha256.take(16).ifBlank { "not yet persisted" }}...",
                        color = MutedSage,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                    Text(
                        "KJV/TAG Public Domain • Hiligaynon Biblica® CC BY-SA 4.0",
                        color = MutedSage,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
