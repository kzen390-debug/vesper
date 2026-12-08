package com.vesperworship.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorshipPresentScreen(
    state: VesperUiState,
    hasExternalDisplay: Boolean,
    onApplyJson: (String) -> Unit,
    onBackHome: () -> Unit,
    initialTab: Int = 0
) {
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab) } // 0=Bible, 1=Songs, 2=Service, 3=Themes, 4=More
    var confirmExit by remember { mutableStateOf(false) }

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
                    .background(SlateCard)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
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
                        Text("Worship Present", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasExternalDisplay) {
                            Icon(Icons.Default.Tv, contentDescription = "Projector connected", tint = WorshipGold, modifier = Modifier.size(18.dp))
                        }
                        if (state.lanRunning) {
                            Icon(Icons.Default.WifiTethering, contentDescription = "LAN Receiver active", tint = ChoirCobalt, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                // Fixed 16:9 Live Stage Preview Canvas
                StagePreviewCanvas(state = state)
                Spacer(Modifier.height(8.dp))

                // Compact Black · Logo · Live + Slide Step Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val slide = state.liveSlide
                    IconButton(
                        onClick = { onApplyJson(VesperNative.stepLivePage(-1)) },
                        enabled = slide != null && slide.currentPage > 0,
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Default.ChevronLeft, contentDescription = "Previous page") }

                    ModePill("Black", state.liveStatus == "BLACKOUT", Color.Black, TextPrimary, Modifier.weight(1f)) {
                        onApplyJson(VesperNative.setOutputMode("BLACKOUT"))
                    }
                    ModePill("Logo", state.liveStatus == "LOGO", SlateElevated, WorshipGold, Modifier.weight(1f)) {
                        onApplyJson(VesperNative.setOutputMode("LOGO"))
                    }
                    ModePill("Live", state.liveStatus == "LIVE", LiveRed, TextPrimary, Modifier.weight(1f)) {
                        onApplyJson(VesperNative.setOutputMode("LIVE"))
                    }

                    IconButton(
                        onClick = { onApplyJson(VesperNative.stepLivePage(1)) },
                        enabled = slide != null && slide.currentPage + 1 < slide.pages.size,
                        modifier = Modifier.size(36.dp)
                    ) { Icon(Icons.Default.ChevronRight, contentDescription = "Next page") }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xD90E1420)) {
                val tabs = listOf(
                    Triple("Bible", Icons.Default.MenuBook, 0),
                    Triple("Songs", Icons.Default.MusicNote, 1),
                    Triple("Service", Icons.Default.FormatListNumbered, 2),
                    Triple("Themes", Icons.Default.Palette, 3),
                    Triple("More", Icons.Default.Tune, 4)
                )
                tabs.forEach { (label, icon, idx) ->
                    NavigationBarItem(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ObsidianCanvas,
                            selectedTextColor = WorshipGold,
                            indicatorColor = WorshipGold,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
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
                0 -> BibleOperatorTab(state, onApplyJson)
                1 -> SongsOperatorTab(state, onApplyJson)
                2 -> ServiceOperatorTab(state, onApplyJson)
                3 -> ThemesOperatorTab(state, onApplyJson)
                4 -> MoreOperatorTab(state, hasExternalDisplay, onApplyJson)
            }
        }
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            containerColor = SlateCard,
            title = { Text("Stop Output and Return?", color = TextPrimary) },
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
private fun StagePreviewCanvas(state: VesperUiState) {
    val theme = stageThemeById(state.themeId)
    val slide = state.liveSlide
    val pageText = slide?.pages?.getOrNull(slide.currentPage).orEmpty()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 7.5f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (state.liveStatus == "BLACKOUT") Color.Black else theme.bg)
            .padding(14.dp)
    ) {
        // Status pill top-left
        Row(
            modifier = Modifier.align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dotColor = when (state.liveStatus) {
                "LIVE" -> LiveRed
                "BLACKOUT" -> TextTertiary
                "LOGO" -> WorshipGold
                else -> StandbyAmber
            }
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(6.dp))
            Text(
                state.liveStatus,
                color = if (state.liveStatus == "BLACKOUT") TextSecondary else theme.text.copy(alpha = 0.7f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }
        if (slide != null && state.liveStatus == "LIVE") {
            Text(
                "${slide.currentPage + 1}/${slide.pages.size.coerceAtLeast(1)} • ${state.scalePercent}%",
                color = theme.text.copy(alpha = 0.6f),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (state.liveStatus) {
                "BLACKOUT" -> Text("Audience screen blacked out", color = TextTertiary, fontSize = 12.sp)
                "LOGO" -> {
                    VesperEmblem(modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("VESPER", color = theme.accent, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, fontSize = 16.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("WORSHIP · REHEARSE · PRESENT", color = theme.text.copy(alpha = 0.75f), fontSize = 9.sp, letterSpacing = 1.5.sp)
                }
                "LIVE" -> {
                    Text(slide?.title.orEmpty(), color = theme.accent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        pageText,
                        color = theme.text,
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                else -> Text("Standby — Select a verse or song to go live", color = theme.text.copy(alpha = 0.55f), fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ModePill(label: String, selected: Boolean, activeBg: Color, activeFg: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) activeBg else SlateElevated,
        border = BorderStroke(1.dp, if (selected) activeFg.copy(alpha = 0.4f) else SubtleHairline),
        modifier = modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = if (selected) activeFg else TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BibleOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var translation by remember { mutableStateOf("ALL") }
    val results = remember(query, translation) { parseVerses(VesperNative.searchScripture(query, translation)) }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Quick ref (John 3:16-18, Rom 8:28) or keyword...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ALL", "KJV", "TAG", "TAB", "HIL").forEach { tr ->
                FilterChip(selected = translation == tr, onClick = { translation = tr }, label = { Text(tr, fontSize = 11.sp) })
            }
        }
        state.preview?.let { pv ->
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = WorshipGoldSurface,
                border = BorderStroke(1.dp, WorshipGoldBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("PRIVATE PREVIEW • ${pv.title}", color = WorshipGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(pv.pages.firstOrNull().orEmpty(), color = TextPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onApply(VesperNative.publishPreview()) },
                        colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("Show Live", fontSize = 12.sp) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { verse ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SlateCard,
                    border = BorderStroke(1.dp, SubtleHairline),
                    modifier = Modifier.fillMaxWidth().clickable {
                        onApply(VesperNative.setPreview(verse.reference, verse.translation, verse.text, "SCRIPTURE"))
                    }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${verse.reference}  ·  ${verse.translation}", color = WorshipGold, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { onApply(VesperNative.addServiceItem("SCRIPTURE", verse.reference, verse.translation, verse.text)) }) {
                                    Text("+ Service", fontSize = 11.sp, color = TextSecondary)
                                }
                                TextButton(onClick = { onApply(VesperNative.publishDirect(verse.reference, verse.translation, verse.text, "SCRIPTURE")) }) {
                                    Text("Live", fontSize = 11.sp, color = WorshipGold, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text(verse.text, color = TextPrimary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun SongsOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    var showAdd by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Songs (${state.hymns.size})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.canUndoHymn) {
                    OutlinedButton(onClick = { onApply(VesperNative.undoRemoveHymn()) }) { Text("Undo", fontSize = 12.sp) }
                }
                Button(
                    onClick = { showAdd = !showAdd },
                    colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) { Text(if (showAdd) "Close" else "+ Add Song", fontSize = 12.sp) }
            }
        }
        if (showAdd) {
            Spacer(Modifier.height(8.dp))
            Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Song Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Author / Rights") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Lyrics (blank line = new slide)") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            if (title.isNotBlank() && body.isNotBlank()) {
                                onApply(VesperNative.upsertHymn("", title.trim(), author.trim(), body.trim()))
                                title = ""; author = ""; body = ""; showAdd = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas),
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Save Song") }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.hymns, key = { it.id }) { hymn ->
                Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(hymn.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(hymn.author.ifBlank { "Custom Library" }, color = TextSecondary, fontSize = 12.sp)
                            }
                            IconButton(onClick = { onApply(VesperNative.removeHymn(hymn.id)) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = TextTertiary)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onApply(VesperNative.addServiceItem("HYMN", hymn.title, hymn.author, hymn.body)) }) {
                                Text("+ Service", fontSize = 12.sp, color = TextSecondary)
                            }
                            Button(
                                onClick = { onApply(VesperNative.publishDirect(hymn.title, hymn.author, hymn.body, "HYMN")) },
                                colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                            ) { Text("Show Live", fontSize = 12.sp) }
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
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.serviceOrder, key = { it.id }) { item ->
                Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(item.subtitle, color = TextSecondary, fontSize = 12.sp)
                            }
                            Row {
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, -1)) }) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up") }
                                IconButton(onClick = { onApply(VesperNative.moveServiceItem(item.id, 1)) }) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down") }
                                IconButton(onClick = { onApply(VesperNative.removeServiceItem(item.id)) }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = TextTertiary) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onApply(VesperNative.setPreview(item.title, item.subtitle, item.body, item.kind)) }) { Text("Preview", fontSize = 12.sp) }
                            Button(
                                onClick = { onApply(VesperNative.publishDirect(item.title, item.subtitle, item.body, item.kind)) },
                                colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas)
                            ) { Text("Show Live", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemesOperatorTab(state: VesperUiState, onApply: (String) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text("Scripture Scale: ${state.scalePercent}%", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Slider(value = state.scalePercent.toFloat(), onValueChange = { onApply(VesperNative.setScalePercent(it.toInt())) }, valueRange = 70f..160f, steps = 8)
                }
            }
        }
        items(StageThemes, key = { it.id }) { theme ->
            val selected = state.themeId == theme.id
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = theme.bg,
                border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) WorshipGold else SubtleHairline),
                modifier = Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(14.dp)).clickable {
                    onApply(VesperNative.setTheme(theme.id))
                }
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(theme.name, color = theme.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Sample projected verse style", color = theme.accent, fontFamily = FontFamily.Serif, fontSize = 12.sp)
                    }
                    if (selected) Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = WorshipGold)
                }
            }
        }
    }
}

@Composable
private fun MoreOperatorTab(state: VesperUiState, hasExternalDisplay: Boolean, onApply: (String) -> Unit) {
    val lanIp = remember { wifiOrHotspotLanIp() }
    var noteTitle by remember(state.noteTitle) { mutableStateOf(state.noteTitle) }
    var noteBody by remember(state.noteBody) { mutableStateOf(state.noteBody) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("LAN Browser Receiver", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Direct view-only projection over local Wi-Fi", color = TextSecondary, fontSize = 12.sp)
                        }
                        Switch(checked = state.lanRunning, onCheckedChange = { enable ->
                            if (enable) VesperNative.startLanServer(state.lanPort) else VesperNative.stopLanServer()
                            onApply(VesperNative.getStateJson())
                        })
                    }
                    if (state.lanRunning) {
                        Text("http://$lanIp:${state.lanPort}", color = WorshipGold, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    }
                    Text(
                        if (hasExternalDisplay) "External HDMI/Wireless Display: Connected" else "External Display: Not connected",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(14.dp), color = SlateCard, border = BorderStroke(1.dp, SubtleHairline), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Private Sermon Notes", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text("Never projected to HDMI or LAN Receiver.", color = TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = noteBody, onValueChange = { noteBody = it }, label = { Text("Outline") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = { onApply(VesperNative.saveSermonNote(noteTitle, noteBody)) },
                        colors = ButtonDefaults.buttonColors(containerColor = WorshipGold, contentColor = ObsidianCanvas),
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Save Notes") }
                }
            }
        }
    }
}
