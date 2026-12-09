package com.vesperworship.app.model

import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

val VOCAL_ROLES = listOf("Full Mix", "Soprano", "Alto", "Tenor", "Bass", "Accompaniment", "Click Track")

data class VerseUi(val id: String, val translation: String, val reference: String, val text: String)
data class SlideUi(val title: String, val subtitle: String, val pages: List<String>, val currentPage: Int, val sourceKind: String = "SCRIPTURE")
data class ServiceUi(val id: String, val kind: String, val title: String, val subtitle: String, val body: String)
data class HymnUi(val id: String, val title: String, val author: String, val body: String)

data class ChoirTrackUi(
    val id: String,
    val role: String,
    val label: String,
    val localPath: String,
    val sourceUrl: String,
    val sha256: String = "",
    val durationMs: Long = 0L,
    val sourceLabel: String = "Local File"
)

data class ChoirSongUi(
    val id: String,
    val title: String,
    val keySignature: String,
    val bpm: Int,
    val youtubeRefUrl: String,
    val lyrics: String = "",
    val tracks: List<ChoirTrackUi>
)

data class DiscoveredHostUi(
    val name: String,
    val hostIp: String,
    val port: Int,
    val activeSong: String
)

data class ChoirMemberUi(
    val id: String,
    val name: String,
    val assignedRole: String,
    val readiness: String = "Assigned",
    val approval: String = "Approved"
)

data class ChoirSessionUi(
    val mode: String = "IDLE",
    val hostName: String = "Vesper Choir Host",
    val hostPort: Int = 18765,
    val manifestRev: Long = 1L,
    val freshTrackDistributed: Boolean = false,
    val activeSongId: String = "cs-doxology",
    val activeSongTitle: String = "Doxology (Old 100th SATB)",
    val isPlaying: Boolean = false,
    val startAtHostMs: Long = 0L,
    val startPositionMs: Long = 0L,
    val calibrationOffsetMs: Int = 0,
    val pairingCode: String = "",
    val pairingCodeExpiresMs: Long = 0L,
    val members: List<ChoirMemberUi> = emptyList(),
    val discoveredHosts: List<DiscoveredHostUi> = emptyList()
)

data class VesperUiState(
    val engineVersion: String = "2.2.0",
    val manifestRev: Long = 1L,
    val preview: SlideUi? = null,
    val liveStatus: String = "STANDBY",
    val liveSlide: SlideUi? = null,
    val scalePercent: Int = 100,
    val themeId: String = "obsidian",
    val fontFamily: String = "serif",
    val fontWeight: String = "normal",
    val textAlign: String = "center",
    val lineSpacingPct: Int = 135,
    val customBgPath: String = "",
    val serviceOrder: List<ServiceUi> = emptyList(),
    val hymns: List<HymnUi> = emptyList(),
    val noteTitle: String = "",
    val noteBody: String = "",
    val choirSongs: List<ChoirSongUi> = emptyList(),
    val choirSession: ChoirSessionUi = ChoirSessionUi(),
    val canUndoHymn: Boolean = false,
    val stateSha256: String = "",
    val lanRunning: Boolean = false,
    val lanPort: Int = 18770,
    val lanToken: String = ""
)

fun parseSlide(obj: JSONObject?): SlideUi? {
    if (obj == null) return null
    val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
    val pages = (0 until pagesArr.length()).map { pagesArr.optString(it) }
    return SlideUi(obj.optString("title"), obj.optString("subtitle"), pages, obj.optInt("current_page", 0), obj.optString("source_kind", "SCRIPTURE"))
}

fun parseState(raw: String): VesperUiState {
    val root = runCatching { JSONObject(raw) }.getOrElse { return VesperUiState() }
    val liveObj = root.optJSONObject("live")
    val svcArr = root.optJSONArray("service_order") ?: JSONArray()
    val hymnArr = root.optJSONArray("hymns") ?: JSONArray()
    val noteObj = root.optJSONObject("sermon_note")
    val csArr = root.optJSONArray("choir_songs") ?: JSONArray()
    val csSess = root.optJSONObject("choir_session")

    val hostsArr = csSess?.optJSONArray("discovered_hosts") ?: JSONArray()
    val hosts = (0 until hostsArr.length()).map { i ->
        val h = hostsArr.getJSONObject(i)
        DiscoveredHostUi(h.optString("name"), h.optString("host_ip"), h.optInt("port", 18765), h.optString("active_song"))
    }
    val memArr = csSess?.optJSONArray("members") ?: JSONArray()
    val members = (0 until memArr.length()).map { i ->
        val m = memArr.getJSONObject(i)
        ChoirMemberUi(
            id = m.optString("id"),
            name = m.optString("name"),
            assignedRole = m.optString("assigned_role", "Full Mix"),
            readiness = m.optString("readiness", "Assigned"),
            approval = m.optString("approval", "Approved")
        )
    }

    return VesperUiState(
        engineVersion = root.optString("engine_version", "2.2.0"),
        manifestRev = root.optLong("manifest_rev", 1L),
        preview = parseSlide(root.optJSONObject("preview")),
        liveStatus = liveObj?.optString("status", "STANDBY") ?: "STANDBY",
        liveSlide = parseSlide(liveObj?.optJSONObject("slide")),
        scalePercent = liveObj?.optInt("scale_percent", 100) ?: 100,
        themeId = liveObj?.optString("theme_id", "obsidian") ?: "obsidian",
        fontFamily = liveObj?.optString("font_family", "serif") ?: "serif",
        fontWeight = liveObj?.optString("font_weight", "normal") ?: "normal",
        textAlign = liveObj?.optString("text_align", "center") ?: "center",
        lineSpacingPct = liveObj?.optInt("line_spacing_pct", 135) ?: 135,
        customBgPath = liveObj?.optString("custom_bg_path", "") ?: "",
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
        choirSongs = (0 until csArr.length()).map { i ->
            val s = csArr.getJSONObject(i)
            val tArr = s.optJSONArray("tracks") ?: JSONArray()
            val tracks = (0 until tArr.length()).map { j ->
                val t = tArr.getJSONObject(j)
                ChoirTrackUi(
                    id = t.optString("id"),
                    role = t.optString("role"),
                    label = t.optString("label"),
                    localPath = t.optString("local_path"),
                    sourceUrl = t.optString("source_url"),
                    sha256 = t.optString("sha256"),
                    durationMs = t.optLong("duration_ms", 0L),
                    sourceLabel = t.optString("source_label", "Local File")
                )
            }
            ChoirSongUi(id = s.optString("id"), title = s.optString("title"), keySignature = s.optString("key_signature"), bpm = s.optInt("bpm", 80), youtubeRefUrl = s.optString("youtube_ref_url"), lyrics = s.optString("lyrics", ""), tracks = tracks)
        },
        choirSession = ChoirSessionUi(
            mode = csSess?.optString("mode", "IDLE") ?: "IDLE",
            hostName = csSess?.optString("host_name", "Vesper Choir Host") ?: "Vesper Choir Host",
            hostPort = csSess?.optInt("host_port", 18765) ?: 18765,
            manifestRev = csSess?.optLong("manifest_rev", 1L) ?: 1L,
            freshTrackDistributed = csSess?.optBoolean("fresh_track_distributed", false) ?: false,
            activeSongId = csSess?.optString("active_song_id", "cs-doxology") ?: "cs-doxology",
            activeSongTitle = csSess?.optString("active_song_title", "Doxology (Old 100th SATB)") ?: "Doxology (Old 100th SATB)",
            isPlaying = csSess?.optBoolean("is_playing", false) ?: false,
            startAtHostMs = csSess?.optLong("start_at_host_ms", 0L) ?: 0L,
            startPositionMs = csSess?.optLong("start_position_ms", 0L) ?: 0L,
            calibrationOffsetMs = csSess?.optInt("calibration_offset_ms", 0) ?: 0,
            pairingCode = csSess?.optString("pairing_code", "") ?: "",
            pairingCodeExpiresMs = csSess?.optLong("pairing_code_expires_ms", 0L) ?: 0L,
            members = members,
            discoveredHosts = hosts
        ),
        canUndoHymn = root.optBoolean("can_undo_hymn", false),
        stateSha256 = root.optString("state_sha256", ""),
        lanRunning = root.optBoolean("lan_running", false),
        lanPort = root.optInt("lan_port", 18770),
        lanToken = root.optString("lan_token", "")
    )
}

fun parseVerses(raw: String): List<VerseUi> {
    val arr = runCatching { JSONArray(raw) }.getOrElse { return emptyList() }
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        VerseUi(o.optString("id"), o.optString("translation"), o.optString("reference"), o.optString("text"))
    }
}

fun isValidPrivateLanIp(ip: String?): Boolean {
    val trimmed = ip?.trim() ?: return false
    val parts = trimmed.split(".")
    if (parts.size != 4) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it !in 0..255 }) return false
    val (a, b, _, _) = octets
    if (a == 169 && b == 254) return false
    return a == 10 ||
        (a == 192 && b == 168) ||
        (a == 172 && b in 16..31)
}

fun wifiOrHotspotLanIp(): String {
    return runCatching {
        val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { iface ->
                val n = iface.name.lowercase()
                iface.isUp && !iface.isLoopback &&
                    !n.startsWith("rmnet") && !n.startsWith("v4-rmnet") &&
                    !n.startsWith("ccmni") && !n.startsWith("tun") &&
                    !n.startsWith("ppp") && !n.startsWith("dummy") &&
                    !n.startsWith("epdg") && !n.startsWith("ims") &&
                    !n.startsWith("p2p") && !n.startsWith("clat")
            }
        val preferred = candidates.sortedBy { iface ->
            val n = iface.name.lowercase()
            when {
                n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") ||
                    n.startsWith("tether") || n.startsWith("bridge") || n.startsWith("rndis") -> 0
                n.startsWith("wlan") -> 1
                n.startsWith("eth") -> 2
                else -> 3
            }
        }
        preferred.flatMap { it.inetAddresses.toList() }
            .mapNotNull { addr ->
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    addr.hostAddress?.takeIf { isValidPrivateLanIp(it) }
                } else null
            }
            .firstOrNull() ?: "Not on Wi-Fi/Hotspot"
    }.getOrDefault("Not on Wi-Fi/Hotspot")
}
