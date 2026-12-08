package com.vesperworship.app.choirsync

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import com.vesperworship.app.model.DiscoveredHostUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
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
    val activeSongLyrics: String = "",
    val isPlaying: Boolean,
    val startAtHostMs: Long,
    val positionMs: Long = 0L,
    val startPositionMs: Long,
    val assignedRole: String,
    val activeTracks: List<RemoteTrackMeta>
)

data class ClockSyncResult(
    val offsetMs: Long,
    val rttMs: Long,
    val hostEpochAtSyncMs: Long,
    val localElapsedAtSyncMs: Long
) {
    /** Monotonic host-time estimate immune to Android wall-clock jumps. */
    fun estimateHostNowMs(): Long {
        val elapsedSinceSync = (SystemClock.elapsedRealtime() - localElapsedAtSyncMs).coerceAtLeast(0L)
        return hostEpochAtSyncMs + elapsedSinceSync
    }
}

object ChoirSyncListenerClient {

    /**
     * 7-sample NTP minimum-RTT clock sync (first sample warms up TCP/Wi-Fi radio).
     * Stores both wall offset and monotonic elapsedRealtime anchor.
     */
    suspend fun measureClockOffset(hostIp: String, port: Int): Result<ClockSyncResult> = withContext(Dispatchers.IO) {
        runCatching {
            var bestRtt = Long.MAX_VALUE
            var bestOffset = 0L
            var bestHostEpoch = System.currentTimeMillis()
            var bestElapsed = SystemClock.elapsedRealtime()

            repeat(4) {
                val e0 = SystemClock.elapsedRealtime()
                val t0 = System.currentTimeMillis()
                val body = httpGet("http://$hostIp:$port/api/time", connectMs = 1_500, readMs = 1_500)
                val e1 = SystemClock.elapsedRealtime()
                val t1 = System.currentTimeMillis()
                val rtt = (e1 - e0).coerceAtLeast(1L)
                val hostNow = JSONObject(body).optLong("host_now_ms", t1)
                if (rtt < bestRtt) {
                    bestRtt = rtt
                    bestOffset = hostNow - (t0 + rtt / 2L)
                    bestHostEpoch = hostNow + rtt / 2L
                    bestElapsed = e1
                }
            }
            ClockSyncResult(
                offsetMs = bestOffset,
                rttMs = bestRtt,
                hostEpochAtSyncMs = bestHostEpoch,
                localElapsedAtSyncMs = bestElapsed
            )
        }
    }

    /**
     * Runs a block while holding WifiManager.MulticastLock so Android does not drop
     * incoming UDP broadcast discovery packets from ChoirSync hosts.
     */
    suspend fun <T> withMulticastLock(context: Context, block: suspend () -> T): T {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifi?.createMulticastLock("vesper_choirsync_scan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        return try {
            block()
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    /**
     * Fast parallel LAN & Hotspot HTTP host scanner.
     * Works even on Android hotspots or church routers that block UDP broadcasts.
     */
    suspend fun scanLanSubnetForHosts(port: Int = 18765): List<DiscoveredHostUi> = withContext(Dispatchers.IO) {
        val localIps = collectPrivateIpv4Addresses()
        val candidateIps = linkedSetOf<String>()

        // Always prioritize hotspot gateway IPs first (instant hit on Android / iOS hotspots)
        for (localIp in localIps) {
            val parts = localIp.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                candidateIps.add("$prefix.1")
                candidateIps.add("$prefix.2")
                candidateIps.add("$prefix.254")
            }
        }
        // Common Android hotspot gateways
        candidateIps.add("192.168.43.1")
        candidateIps.add("192.168.137.1")
        candidateIps.add("172.20.10.1")

        // Add full /24 subnet for the primary Wi-Fi / hotspot interface
        val primaryIp = localIps.firstOrNull()
        if (primaryIp != null) {
            val parts = primaryIp.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                for (hostNum in 1..254) {
                    val ip = "$prefix.$hostNum"
                    if (ip != primaryIp) candidateIps.add(ip)
                }
            }
        }

        val found = mutableListOf<DiscoveredHostUi>()
        // Phase 1: Instant check of priority gateways (first 8 IPs)
        val allCandidates = candidateIps.toList()
        val priorityHits = coroutineScope {
            allCandidates.take(8).map { ip -> async(Dispatchers.IO) { probeHost(ip, port, 240) } }.awaitAll().filterNotNull()
        }
        if (priorityHits.isNotEmpty()) return@withContext priorityHits.distinctBy { it.hostIp }

        val batches = allCandidates.drop(8).chunked(128)
        for (batch in batches) {
            val hits = coroutineScope {
                batch.map { ip ->
                    async(Dispatchers.IO) { probeHost(ip, port, 260) }
                }.awaitAll().filterNotNull()
            }
            found.addAll(hits)
            // If we already found a host on the prioritized gateway batch, return immediately
            if (found.isNotEmpty() && batch.size <= 48 && candidateIps.indexOf(batch.first()) == 0) {
                break
            }
        }
        found.distinctBy { it.hostIp }
    }

    private fun probeHost(ip: String, port: Int, timeoutMs: Int = 260): DiscoveredHostUi? {
        return runCatching {
            val body = httpGet("http://$ip:$port/api/session.json", connectMs = timeoutMs, readMs = timeoutMs + 140)
            val j = JSONObject(body)
            val name = j.optString("host_name", "").ifBlank { "Vesper Choir Host" }
            val song = j.optString("active_song_title", "").ifBlank { "ChoirSync Session" }
            DiscoveredHostUi(name = name, hostIp = ip, port = port, activeSong = song)
        }.getOrNull()
    }

    private fun collectPrivateIpv4Addresses(): List<String> {
        val result = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun")) continue
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                                result.add(0, ip)
                            } else {
                                result.add(ip)
                            }
                        }
                    }
                }
            }
        }
        return result.distinct()
    }

    suspend fun joinHost(hostIp: String, port: Int, memberId: String, name: String, preferredRole: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val qId = URLEncoder.encode(memberId, "UTF-8")
                val qName = URLEncoder.encode(name.ifBlank { "Singer" }, "UTF-8")
                val qRole = URLEncoder.encode(preferredRole, "UTF-8")
                val body = httpGet("http://$hostIp:$port/api/join?id=$qId&name=$qName&role=$qRole", connectMs = 2_500, readMs = 3_000)
                JSONObject(body).optString("assigned_role", preferredRole)
            }
        }

    suspend fun reportStatus(hostIp: String, port: Int, memberId: String, state: String) = withContext(Dispatchers.IO) {
        runCatching {
            val qId = URLEncoder.encode(memberId, "UTF-8")
            val qSt = URLEncoder.encode(state, "UTF-8")
            httpGet("http://$hostIp:$port/api/member_status?id=$qId&state=$qSt", connectMs = 3_000, readMs = 3_000)
        }
    }

    suspend fun pollSession(hostIp: String, port: Int, memberId: String, fallbackRole: String): Result<RemoteSessionSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = httpGet("http://$hostIp:$port/api/session.json", connectMs = 3_500, readMs = 4_000)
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
                    activeSongLyrics = j.optString("active_song_lyrics", ""),
                    isPlaying = j.optBoolean("is_playing", false),
                    startAtHostMs = j.optLong("start_at_host_ms", 0L),
                    positionMs = j.optLong("start_position_ms", j.optLong("position_ms", 0L)),
                    startPositionMs = j.optLong("start_position_ms", j.optLong("position_ms", 0L)),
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

    private fun httpGet(url: String, connectMs: Int = 5_000, readMs: Int = 6_000): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = connectMs
            readTimeout = readMs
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
