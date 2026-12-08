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
import java.security.MessageDigest

data class RemoteTrackMeta(
    val id: String,
    val role: String,
    val label: String,
    val sha256: String,
    val durationMs: Long,
    val sourceLabel: String
)

data class RemoteSessionSnapshot(
    val hostName: String,
    val manifestRev: Long,
    val freshTrackDistributed: Boolean,
    val activeSongId: String,
    val activeSongTitle: String,
    val isPlaying: Boolean,
    val startAtHostMs: Long,
    val positionMs: Long = 0L,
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

    suspend fun reportStatus(hostIp: String, port: Int, memberId: String, state: String) = withContext(Dispatchers.IO) {
        runCatching {
            val qId = URLEncoder.encode(memberId, "UTF-8")
            val qSt = URLEncoder.encode(state, "UTF-8")
            httpGet("http://$hostIp:$port/api/member_status?id=$qId&state=$qSt")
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
                    RemoteTrackMeta(
                        id = t.optString("id"),
                        role = t.optString("role"),
                        label = t.optString("label"),
                        sha256 = t.optString("sha256"),
                        durationMs = t.optLong("duration_ms", 0L),
                        sourceLabel = t.optString("source_label", "Host Track")
                    )
                }
                RemoteSessionSnapshot(
                    hostName = j.optString("host_name", "Vesper Host"),
                    manifestRev = j.optLong("manifest_rev", 1L),
                    freshTrackDistributed = j.optBoolean("fresh_track_distributed", false),
                    activeSongId = j.optString("active_song_id", ""),
                    activeSongTitle = j.optString("active_song_title", "No Song"),
                    isPlaying = j.optBoolean("is_playing", false),
                    startAtHostMs = j.optLong("start_at_host_ms", 0L),
                    positionMs = j.optLong("position_ms", 0L),
                    startPositionMs = j.optLong("start_position_ms", 0L),
                    assignedRole = assigned,
                    activeTracks = tracks
                )
            }
        }

    /** Content-addressed cache lookup + SHA-256 verification after LAN download. */
    suspend fun ensureTrackCachedVerified(context: Context, hostIp: String, port: Int, track: RemoteTrackMeta): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tracksDir = File(context.filesDir, "tracks").apply { mkdirs() }
                val cacheKey = if (track.sha256.isNotBlank()) track.sha256 else track.id
                val finalFile = File(tracksDir, "${cacheKey.replace(Regex("[^A-Za-z0-9._-]"), "_")}.audio")
                if (finalFile.exists() && finalFile.length() > 16) {
                    if (track.sha256.isBlank() || sha256Hex(finalFile) == track.sha256) {
                        return@runCatching finalFile.absolutePath
                    }
                    finalFile.delete()
                }

                val partFile = File(tracksDir, "${cacheKey}.part")
                val conn = (URL("http://$hostIp:$port/api/track/${track.id}").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 25_000
                    setRequestProperty("User-Agent", "Vesper-Singer/2.2")
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    error("HTTP ${conn.responseCode}")
                }
                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output -> input.copyTo(output) }
                }
                conn.disconnect()

                if (track.sha256.isNotBlank()) {
                    val actual = sha256Hex(partFile)
                    if (!actual.equals(track.sha256, ignoreCase = true)) {
                        partFile.delete()
                        error("SHA-256 mismatch on downloaded track")
                    }
                }
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                finalFile.absolutePath
            }
        }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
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
