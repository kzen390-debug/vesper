package com.vesperworship.app.choirsync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class RemoteTrackMeta(val id: String, val role: String, val label: String)

data class RemoteSessionSnapshot(
    val hostName: String,
    val activeSongId: String,
    val activeSongTitle: String,
    val isPlaying: Boolean,
    val startAtHostMs: Long,
    val startPositionMs: Long,
    val assignedRole: String,
    val activeTracks: List<RemoteTrackMeta>
)

data class ClockSyncResult(val offsetMs: Long, val rttMs: Long)

object ChoirSyncListenerClient {
    suspend fun measureClockOffset(hostIp: String, port: Int): Result<ClockSyncResult> = withContext(Dispatchers.IO) {
        runCatching {
            var bestRtt = Long.MAX_VALUE
            var bestOffset = 0L
            repeat(3) {
                val t0 = System.currentTimeMillis()
                val body = httpGet("http://$hostIp:$port/api/time")
                val t1 = System.currentTimeMillis()
                val rtt = (t1 - t0).coerceAtLeast(1L)
                val hostNow = JSONObject(body).optLong("host_now_ms", t1)
                if (rtt < bestRtt) {
                    bestRtt = rtt
                    bestOffset = hostNow - (t0 + rtt / 2L)
                }
            }
            ClockSyncResult(bestOffset, bestRtt)
        }
    }

    suspend fun joinHost(hostIp: String, port: Int, memberId: String, name: String, preferredRole: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val qId = URLEncoder.encode(memberId, "UTF-8")
                val qName = URLEncoder.encode(name.ifBlank { "Singer" }, "UTF-8")
                val qRole = URLEncoder.encode(preferredRole, "UTF-8")
                val body = httpGet("http://$hostIp:$port/api/join?id=$qId&name=$qName&role=$qRole")
                JSONObject(body).optString("assigned_role", preferredRole)
            }
        }

    suspend fun pollSession(hostIp: String, port: Int, memberId: String, fallbackRole: String): Result<RemoteSessionSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = httpGet("http://$hostIp:$port/api/session.json")
                val j = JSONObject(body)
                val members = j.optJSONArray("members") ?: JSONArray()
                var assigned = fallbackRole
                for (i in 0 until members.length()) {
                    val m = members.getJSONObject(i)
                    if (m.optString("id") == memberId) {
                        assigned = m.optString("assigned_role", fallbackRole)
                        break
                    }
                }
                val tArr = j.optJSONArray("active_tracks") ?: JSONArray()
                val tracks = (0 until tArr.length()).map { i ->
                    val t = tArr.getJSONObject(i)
                    RemoteTrackMeta(t.optString("id"), t.optString("role"), t.optString("label"))
                }
                RemoteSessionSnapshot(
                    hostName = j.optString("host_name", "Vesper Host"),
                    activeSongId = j.optString("active_song_id", ""),
                    activeSongTitle = j.optString("active_song_title", "No Song"),
                    isPlaying = j.optBoolean("is_playing", false),
                    startAtHostMs = j.optLong("start_at_host_ms", 0L),
                    startPositionMs = j.optLong("start_position_ms", 0L),
                    assignedRole = assigned,
                    activeTracks = tracks
                )
            }
        }

    suspend fun downloadTrackFromHost(context: Context, hostIp: String, port: Int, trackId: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "choirsync_lan").apply { mkdirs() }
                val outFile = File(dir, "host_${trackId.replace(Regex("[^A-Za-z0-9._-]"), "_")}.audio")
                if (outFile.exists() && outFile.length() > 100) {
                    return@runCatching outFile.absolutePath
                }
                val conn = (URL("http://$hostIp:$port/api/track/$trackId").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 20_000
                }
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                conn.disconnect()
                outFile.absolutePath
            }
        }

    private fun httpGet(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 6_000
        }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            error("HTTP ${conn.responseCode}")
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return text
    }
}
