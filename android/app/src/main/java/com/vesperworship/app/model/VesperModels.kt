package com.vesperworship.app.model

import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

val VOCAL_ROLES = listOf("Full Mix", "Soprano", "Alto", "Tenor", "Bass", "Accompaniment", "Click Track")

data class VerseUi(val id: String, val translation: String, val reference: String, val text: String)
data class SlideUi(val title: String, val subtitle: String, val pages: List<String>, val currentPage: Int)
data class ServiceUi(val id: String, val kind: String, val title: String, val subtitle: String, val body: String)
data class HymnUi(val id: String, val title: String, val author: String, val body: String)

data class ChoirTrackUi(
    val id: String,
    val role: String,
    val label: String,
    val localPath: String,
    val sourceUrl: String
)

data class ChoirSongUi(
    val id: String,
    val title: String,
    val keySignature: String,
    val bpm: Int,
    val youtubeRefUrl: String,
    val tracks: List<ChoirTrackUi>
)

data class DiscoveredHostUi(
    val name: String,
    val hostIp: String,
    val port: Int,
    val activeSong: String
)

data class ChoirSessionUi(
    val mode: String = "IDLE",
    val hostName: String = "Vesper Choir Host",
    val hostPort: Int = 18765,
    val calibrationOffsetMs: Int = 0,
    val memberCount: Int = 1,
    val discoveredHosts: List<DiscoveredHostUi> = emptyList()
)

data class VesperUiState(
    val engineVersion: String = "2.0.0",
    val preview: SlideUi? = null,
    val liveStatus: String = "STANDBY",
    val liveSlide: SlideUi? = null,
    val scalePercent: Int = 100,
    val themeId: String = "obsidian",
    val serviceOrder: List<ServiceUi> = emptyList(),
    val hymns: List<HymnUi> = emptyList(),
    val noteTitle: String = "",
    val noteBody: String = "",
    val choirSongs: List<ChoirSongUi> = emptyList(),
    val choirSession: ChoirSessionUi = ChoirSessionUi(),
    val canUndoHymn: Boolean = false,
    val stateSha256: String = "",
    val lanRunning: Boolean = false,
    val lanPort: Int = 18770
)

fun parseSlide(obj: JSONObject?): SlideUi? {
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

    return VesperUiState(
        engineVersion = root.optString("engine_version", "2.0.0"),
        preview = parseSlide(root.optJSONObject("preview")),
        liveStatus = liveObj?.optString("status", "STANDBY") ?: "STANDBY",
        liveSlide = parseSlide(liveObj?.optJSONObject("slide")),
        scalePercent = liveObj?.optInt("scale_percent", 100) ?: 100,
        themeId = liveObj?.optString("theme_id", "obsidian") ?: "obsidian",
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
                ChoirTrackUi(t.optString("id"), t.optString("role"), t.optString("label"), t.optString("local_path"), t.optString("source_url"))
            }
            ChoirSongUi(s.optString("id"), s.optString("title"), s.optString("key_signature"), s.optInt("bpm", 80), s.optString("youtube_ref_url"), tracks)
        },
        choirSession = ChoirSessionUi(
            mode = csSess?.optString("mode", "IDLE") ?: "IDLE",
            hostName = csSess?.optString("host_name", "Vesper Choir Host") ?: "Vesper Choir Host",
            hostPort = csSess?.optInt("host_port", 18765) ?: 18765,
            calibrationOffsetMs = csSess?.optInt("calibration_offset_ms", 0) ?: 0,
            memberCount = csSess?.optInt("member_count", 1) ?: 1,
            discoveredHosts = hosts
        ),
        canUndoHymn = root.optBoolean("can_undo_hymn", false),
        stateSha256 = root.optString("state_sha256", ""),
        lanRunning = root.optBoolean("lan_running", false),
        lanPort = root.optInt("lan_port", 18770)
    )
}

fun parseVerses(raw: String): List<VerseUi> {
    val arr = runCatching { JSONArray(raw) }.getOrElse { return emptyList() }
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        VerseUi(o.optString("id"), o.optString("translation"), o.optString("reference"), o.optString("text"))
    }
}

/** Filters to Wi-Fi / hotspot / tethered LAN interfaces only, ignoring cellular (rmnet/ccmni) & VPN. */
fun wifiOrHotspotLanIp(): String {
    return runCatching {
        val candidates = NetworkInterface.getNetworkInterfaces().toList()
            .filter { iface ->
                val n = iface.name.lowercase()
                iface.isUp && !iface.isLoopback &&
                    !n.startsWith("rmnet") && !n.startsWith("ccmni") &&
                    !n.startsWith("tun") && !n.startsWith("ppp") && !n.startsWith("dummy")
            }
        val preferred = candidates.sortedBy { iface ->
            val n = iface.name.lowercase()
            when {
                n.startsWith("ap") || n.startsWith("swlan") -> 0 // hotspot preferred
                n.startsWith("wlan") -> 1
                else -> 2
            }
        }
        preferred
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress ?: "Not on Wi-Fi/Hotspot"
    }.getOrDefault("Not on Wi-Fi/Hotspot")
}
