package com.vesperworship.app.choirsync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import com.vesperworship.app.model.DiscoveredHostUi
import com.vesperworship.app.model.isAllowedLanInterfaceName
import com.vesperworship.app.model.lanInterfacePriority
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

class PendingApprovalException(message: String = "Waiting for host approval") : Exception(message)
class UnauthorizedSessionException(message: String = "Session authorization expired or revoked") : Exception(message)
class InvalidPairingCodeException(message: String = "Incorrect or expired pairing code") : Exception(message)

data class JoinHostResult(
    val memberId: String,
    val assignedRole: String,
    val approval: String,
    val token: String,
    val tokenExpiresMs: Long
)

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
    val pairingCode: String = "",
    val isPlaying: Boolean,
    val startAtHostMs: Long,
    val positionMs: Long = 0L,
    val startPositionMs: Long,
    val assignedRole: String,
    val activeTracks: List<RemoteTrackMeta>,
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    val eqBands: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val partOffsetsMs: Map<String, Long> = emptyMap(),
    val syncSeq: Long = 0L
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

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Finds the active Android Wi-Fi Network handle so LAN HTTP & UDP traffic stays on Wi-Fi
     * even when Mobile Data (4G/5G) is enabled on a no-internet church router or hotspot.
     */
    private fun findWifiNetwork(context: Context? = appContext): android.net.Network? {
        val ctx = context ?: return null
        return runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@runCatching null
            val wifiNets = cm.allNetworks.filter { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            wifiNets.firstOrNull()
        }.getOrNull()
    }

    private fun openLanConnection(
        url: URL,
        context: Context? = appContext,
        preferWifiBinding: Boolean = true
    ): HttpURLConnection {
        if (preferWifiBinding) {
            val wifiNet = findWifiNetwork(context)
            if (wifiNet != null) {
                val bound = runCatching { wifiNet.openConnection(url) as? HttpURLConnection }.getOrNull()
                if (bound != null) return bound
            }
        }
        return url.openConnection() as HttpURLConnection
    }

    /**
     * Restricts cleartext LAN HTTP communication strictly to RFC1918 private networks
     * and loopback addresses so pairing codes and session tokens never leave the LAN.
     */
    fun isPrivateLanHost(host: String): Boolean {
        val h = host.trim()
        if (h == "localhost") return true
        val parts = h.split(".")
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b, _, _) = octets
        return a == 10 ||
            a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31)
    }

    private fun requireLanHost(hostIp: String) {
        if (!isPrivateLanHost(hostIp)) {
            throw SecurityException("Refused ChoirSync connection to non-LAN address: $hostIp")
        }
    }

    /**
     * Multi-sample NTP minimum-RTT clock sync.
     * Stores both wall offset and monotonic elapsedRealtime anchor.
     */
    /**
     * Acquires a low-latency Wi-Fi lock + Multicast lock to disable 5 GHz / 2.4 GHz
     * Wi-Fi power-save (DTIM sleep) spikes during active ChoirSync rehearsals.
     */
    class WifiLowLatencyHandle(
        private val wifiLock: WifiManager.WifiLock?,
        private val multicastLock: WifiManager.MulticastLock?
    ) {
        fun release() {
            runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
            runCatching { if (multicastLock?.isHeld == true) multicastLock.release() }
        }
    }

    fun acquireWifiLowLatency(context: Context, tag: String = "vesper_choirsync_ll"): WifiLowLatencyHandle {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiLock = runCatching {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifi?.createWifiLock(mode, tag)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val multicastLock = runCatching {
            wifi?.createMulticastLock("${tag}_mc")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        return WifiLowLatencyHandle(wifiLock, multicastLock)
    }

    /**
     * Multi-sample NTP minimum-RTT clock sync with 1 discarded warm-up ping to wake
     * 5 GHz Wi-Fi radios and eliminate initial association jitter.
     */
    suspend fun measureClockOffset(hostIp: String, port: Int): Result<ClockSyncResult> = withContext(Dispatchers.IO) {
        runCatching {
            requireLanHost(hostIp)
            // Warm-up ping (discarded) to wake 5 GHz radio / ARP cache
            runCatching { httpGet("http://$hostIp:$port/api/time", connectMs = 1_200, readMs = 1_200) }

            var bestRtt = Long.MAX_VALUE
            var bestOffset = 0L
            var bestHostEpoch = System.currentTimeMillis()
            var bestElapsed = SystemClock.elapsedRealtime()

            for (sample in 0 until 5) {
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
                if (sample >= 2 && bestRtt <= 18L) break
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
     * Sends UDP ChoirSync discovery probes to BOTH 255.255.255.255 and every active
     * interface's directed subnet broadcast (e.g. 192.168.x.255) so 5 GHz routers
     * and 5 GHz Android Hotspots that filter global broadcast still reply immediately.
     */
    suspend fun discoverUdpDirectedHosts(
        udpPort: Int = 18764,
        context: Context? = appContext
    ): List<DiscoveredHostUi> = withContext(Dispatchers.IO) {
        val found = mutableListOf<DiscoveredHostUi>()
        runCatching {
            val targets = linkedSetOf<String>()
            // 1. Direct UNICAST to Wi-Fi Gateway / Hotspot AP / DHCP / DNS IPs first!
            // Android Mobile Hotspots (SoftAP) frequently drop client-sent 255.255.255.255 broadcasts
            // before they reach the Hotspot phone's userspace, whereas unicast to the AP IP always arrives.
            if (context != null) {
                collectWifiGatewayIps(context).forEach { targets.add(it) }
            }
            targets.add("255.255.255.255")
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                if (!isAllowedLanInterfaceName(ni.name)) continue
                for (ia in ni.interfaceAddresses) {
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address) {
                        bcast.hostAddress?.let { targets.add(it) }
                    }
                    val addr = ia.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val parts = ip.split(".")
                        if (parts.size == 4 && isPrivateLanHost(ip)) {
                            targets.add("${parts[0]}.${parts[1]}.${parts[2]}.255")
                        }
                    }
                }
            }
            val nonce = (System.currentTimeMillis() % 1_000_000L).toString()
            val payload = "VESPER_DISCOVER:$nonce".toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sock ->
                runCatching { findWifiNetwork(context)?.bindSocket(sock) }
                sock.broadcast = true
                sock.soTimeout = 450
                for (round in 0 until 2) {
                    for (t in targets) {
                        runCatching {
                            val addr = InetAddress.getByName(t)
                            sock.send(DatagramPacket(payload, payload.size, addr, udpPort))
                        }
                    }
                    if (round == 0) Thread.sleep(80)
                }
                val buf = ByteArray(512)
                repeat(16) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val parts = text.split("|")
                        if (parts.size >= 5 && parts[0] == "VESPER_HOST" && parts[1] == nonce) {
                            val ip = pkt.address?.hostAddress ?: return@repeat
                            if (found.none { it.hostIp == ip }) {
                                found.add(
                                    DiscoveredHostUi(
                                        name = parts[2],
                                        hostIp = ip,
                                        port = parts[3].toIntOrNull() ?: 18765,
                                        activeSong = parts[4]
                                    )
                                )
                            }
                        }
                    } catch (_: Throwable) {
                        return@repeat
                    }
                }
            }
        }
        found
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
     * Fast parallel LAN & Hotspot HTTP host scanner using the unauthenticated minimal
     * `/api/discover` endpoint (no session data, lyrics, or members exposed).
     */
    /**
     * Fast direct HTTP probe against the Wi-Fi Gateway / Mobile Hotspot AP / DHCP / DNS IPs.
     * Essential when the Hotspot phone is also the ChoirSync Host (Android 11–15 SoftAP assigns
     * a randomized IP like 192.168.147.213 and often drops client-sent UDP broadcasts).
     */
    suspend fun probeGatewayHosts(port: Int = 18765, context: Context? = appContext): List<DiscoveredHostUi> = withContext(Dispatchers.IO) {
        val ctx = context ?: return@withContext emptyList()
        val gateways = collectWifiGatewayIps(ctx)
        if (gateways.isEmpty()) return@withContext emptyList()
        coroutineScope {
            gateways.map { ip ->
                async(Dispatchers.IO) {
                    probeHost(ip, port, timeoutMs = 1_100, retryWithUnboundFallback = true)
                }
            }.awaitAll().filterNotNull().distinctBy { it.hostIp }
        }
    }

    suspend fun scanLanSubnetForHosts(port: Int = 18765, context: Context? = null): List<DiscoveredHostUi> = withContext(Dispatchers.IO) {
        val effectiveCtx = context ?: appContext
        val localIps = collectPrivateIpv4Addresses(effectiveCtx)
        val gatewayIps = if (effectiveCtx != null) collectWifiGatewayIps(effectiveCtx) else emptyList()
        val candidateIps = linkedSetOf<String>()
        gatewayIps.forEach { candidateIps.add(it) }

        for (localIp in localIps) {
            val parts = localIp.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                candidateIps.add("$prefix.1")
                candidateIps.add("$prefix.2")
                candidateIps.add("$prefix.254")
            }
        }
        candidateIps.add("192.168.43.1")
        candidateIps.add("192.168.137.1")
        candidateIps.add("172.20.10.1")

        for (localIp in localIps.take(2)) {
            val parts = localIp.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                for (hostNum in 1..254) {
                    val ip = "$prefix.$hostNum"
                    if (ip != localIp) candidateIps.add(ip)
                }
            }
        }

        val found = mutableListOf<DiscoveredHostUi>()
        // Phase 1: Probe exact Hotspot AP / Gateway / DHCP / DNS IPs with generous timeout + unbound fallback
        if (gatewayIps.isNotEmpty()) {
            val gwHits = coroutineScope {
                gatewayIps.map { ip ->
                    async(Dispatchers.IO) { probeHost(ip, port, timeoutMs = 1_100, retryWithUnboundFallback = true) }
                }.awaitAll().filterNotNull()
            }
            found.addAll(gwHits)
        }

        if (found.isEmpty()) {
            val remainingAfterGw = candidateIps.filterNot { it in gatewayIps }
            val priorityCount = minOf(12, remainingAfterGw.size)
            val priorityHits = coroutineScope {
                remainingAfterGw.take(priorityCount).map { ip ->
                    async(Dispatchers.IO) { probeHost(ip, port, timeoutMs = 520) }
                }.awaitAll().filterNotNull()
            }
            found.addAll(priorityHits)

            if (found.isEmpty()) {
                val batches = remainingAfterGw.drop(priorityCount).chunked(64)
                for (batch in batches) {
                    val hits = coroutineScope {
                        batch.map { ip ->
                            async(Dispatchers.IO) { probeHost(ip, port, timeoutMs = 450) }
                        }.awaitAll().filterNotNull()
                    }
                    found.addAll(hits)
                    if (found.isNotEmpty()) break
                }
            }
        }
        found.distinctBy { it.hostIp }
    }

    private fun probeHost(
        ip: String,
        port: Int,
        timeoutMs: Int = 260,
        retryWithUnboundFallback: Boolean = false
    ): DiscoveredHostUi? {
        if (!isPrivateLanHost(ip)) return null
        return runCatching {
            val body = httpGet(
                url = "http://$ip:$port/api/discover",
                connectMs = timeoutMs,
                readMs = timeoutMs + 220,
                retryOnTransientIo = retryWithUnboundFallback
            )
            val j = JSONObject(body)
            val name = j.optString("host_name", "").ifBlank { "Vesper Choir Host" }
            val label = if (j.optBoolean("pairing_required", true)) "Pairing Required" else "ChoirSync Session"
            DiscoveredHostUi(name = name, hostIp = ip, port = port, activeSong = label)
        }.getOrNull()
    }

    private fun intToIpv4(addr: Int): String? {
        if (addr == 0) return null
        val ip = "${addr and 0xFF}.${(addr ushr 8) and 0xFF}.${(addr ushr 16) and 0xFF}.${(addr ushr 24) and 0xFF}"
        return ip.takeIf { isPrivateLanHost(it) && it != "127.0.0.1" }
    }

    internal fun collectWifiGatewayIps(context: Context): List<String> {
        val gateways = linkedSetOf<String>()
        runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val networks = cm?.allNetworks.orEmpty()
            for (net in networks) {
                val caps = cm?.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                val lp = cm.getLinkProperties(net) ?: continue
                // 1. Android 11+ (API 30) dhcpServerAddress returns the exact randomized SoftAP Hotspot IP
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val dhcp = lp.dhcpServerAddress
                    if (dhcp is Inet4Address) {
                        val ip = dhcp.hostAddress
                        if (ip != null && isPrivateLanHost(ip) && ip != "127.0.0.1") gateways.add(ip)
                    }
                }
                // 2. Route gateways (filter out 0.0.0.0 unspecified routes)
                for (route in lp.routes) {
                    val gw = route.gateway
                    if (gw is Inet4Address && !gw.isAnyLocalAddress && !gw.isLoopbackAddress) {
                        val ip = gw.hostAddress
                        if (ip != null && isPrivateLanHost(ip) && ip != "127.0.0.1") gateways.add(ip)
                    }
                }
                // 3. DNS servers on a Mobile Hotspot almost always point directly to the Hotspot AP IP
                for (dns in lp.dnsServers) {
                    if (dns is Inet4Address && !dns.isLoopbackAddress) {
                        val ip = dns.hostAddress
                        if (ip != null && isPrivateLanHost(ip) && ip != "127.0.0.1") gateways.add(ip)
                    }
                }
            }
        }
        // 4. WifiManager.dhcpInfo fallback (reliable across OEMs even on no-internet hotspots)
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val dhcp = wm?.dhcpInfo
            if (dhcp != null) {
                intToIpv4(dhcp.gateway)?.let { gateways.add(it) }
                intToIpv4(dhcp.serverAddress)?.let { gateways.add(it) }
                intToIpv4(dhcp.dns1)?.let { gateways.add(it) }
            }
        }
        return gateways.toList()
    }

    private fun collectPrivateIpv4Addresses(context: Context? = null): List<String> {
        val result = linkedSetOf<String>()
        if (context != null) {
            runCatching {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                for (net in cm?.allNetworks.orEmpty()) {
                    val caps = cm?.getNetworkCapabilities(net) ?: continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                    val lp = cm.getLinkProperties(net) ?: continue
                    for (la in lp.linkAddresses) {
                        val addr = la.address
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress
                            if (ip != null && isPrivateLanHost(ip) && ip != "127.0.0.1") result.add(ip)
                        }
                    }
                }
            }
        }
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && isAllowedLanInterfaceName(it.name) }
                .sortedBy { lanInterfacePriority(it.name) }
            for (ni in interfaces) {
                for (addr in ni.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isPrivateLanHost(ip) && ip != "127.0.0.1") {
                            result.add(ip)
                        }
                    }
                }
            }
        }
        return result.toList()
    }

    suspend fun joinHost(
        hostIp: String,
        port: Int,
        memberId: String,
        name: String,
        preferredRole: String,
        pairingCode: String = "",
        existingToken: String = ""
    ): Result<JoinHostResult> = withContext(Dispatchers.IO) {
        runCatching {
            requireLanHost(hostIp)
            val qId = URLEncoder.encode(memberId, "UTF-8")
            val qName = URLEncoder.encode(name.ifBlank { "Singer" }, "UTF-8")
            val qRole = URLEncoder.encode(preferredRole, "UTF-8")
            val qCode = URLEncoder.encode(pairingCode.trim(), "UTF-8")
            val body = httpGet(
                url = "http://$hostIp:$port/api/join?id=$qId&name=$qName&role=$qRole&code=$qCode",
                connectMs = 2_500,
                readMs = 3_000,
                authToken = existingToken.ifBlank { null },
                retryOnTransientIo = true
            )
            val j = JSONObject(body)
            JoinHostResult(
                memberId = j.optString("member_id", memberId),
                assignedRole = j.optString("assigned_role", preferredRole),
                approval = j.optString("approval", "Pending"),
                token = j.optString("token", ""),
                tokenExpiresMs = j.optLong("token_expires_ms", 0L)
            )
        }
    }

    suspend fun reportStatus(
        hostIp: String,
        port: Int,
        memberId: String,
        state: String,
        authToken: String = ""
    ) = withContext(Dispatchers.IO) {
        runCatching {
            requireLanHost(hostIp)
            val qId = URLEncoder.encode(memberId, "UTF-8")
            val qSt = URLEncoder.encode(state, "UTF-8")
            httpGet(
                url = "http://$hostIp:$port/api/member_status?id=$qId&state=$qSt",
                connectMs = 3_000,
                readMs = 3_000,
                authToken = authToken.ifBlank { null }
            )
        }
    }

    suspend fun pollSession(
        hostIp: String,
        port: Int,
        memberId: String,
        fallbackRole: String,
        authToken: String = ""
    ): Result<RemoteSessionSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            requireLanHost(hostIp)
            val body = httpGet(
                url = "http://$hostIp:$port/api/session.json",
                connectMs = 3_000,
                readMs = 3_500,
                authToken = authToken.ifBlank { null },
                retryOnTransientIo = true
            )
            val j = JSONObject(body)
            var assigned = j.optString("assigned_role", "").ifBlank { fallbackRole }
            val members = j.optJSONArray("members") ?: JSONArray()
            for (i in 0 until members.length()) {
                val m = members.getJSONObject(i)
                if (m.optString("id") == memberId) {
                    assigned = m.optString("assigned_role", assigned)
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
                pairingCode = j.optString("pairing_code", ""),
                isPlaying = j.optBoolean("is_playing", false),
                startAtHostMs = j.optLong("start_at_host_ms", 0L),
                positionMs = j.optLong("start_position_ms", j.optLong("position_ms", 0L)),
                startPositionMs = j.optLong("start_position_ms", j.optLong("position_ms", 0L)),
                assignedRole = assigned,
                activeTracks = tracks,
                eqEnabled = j.optBoolean("eq_enabled", false),
                eqPreset = j.optString("eq_preset", "Flat"),
                eqBands = j.optJSONArray("eq_bands")?.let { arr ->
                    (0 until minOf(5, arr.length())).map { idx -> arr.optDouble(idx, 0.0).toFloat().coerceIn(-1f, 1f) }
                }?.takeIf { it.size == 5 } ?: listOf(0f, 0f, 0f, 0f, 0f),
                partOffsetsMs = j.optJSONObject("part_offsets_ms")?.let { obj ->
                    buildMap {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            put(k, obj.optLong(k, 0L).coerceIn(0L, 60_000L))
                        }
                    }
                } ?: emptyMap(),
                syncSeq = j.optLong("sync_seq", 0L)
            )
        }
    }

    /** Content-addressed cache lookup + SHA-256 verification after authenticated LAN download. */
    suspend fun ensureTrackCachedVerified(
        context: Context,
        hostIp: String,
        port: Int,
        track: RemoteTrackMeta,
        authToken: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requireLanHost(hostIp)
            val tracksDir = File(context.filesDir, "tracks").apply { mkdirs() }
            val cacheKey = if (track.sha256.isNotBlank()) track.sha256 else track.id
            val safeCacheKey = cacheKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val finalFile = File(tracksDir, "$safeCacheKey.audio")
            if (finalFile.exists() && finalFile.length() > 16) {
                if (track.sha256.isBlank() || sha256Hex(finalFile) == track.sha256) {
                    return@runCatching finalFile.absolutePath
                }
                finalFile.delete()
            }

            val partFile = File(tracksDir, "$safeCacheKey.part")
            val encodedTrackId = URLEncoder.encode(track.id, "UTF-8")
            val conn = openLanConnection(URL("http://$hostIp:$port/api/track/$encodedTrackId"), context).apply {
                connectTimeout = 8_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "Vesper-Singer/2.2")
                if (authToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $authToken")
                }
            }
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                conn.disconnect()
                throw UnauthorizedSessionException("Track download unauthorized (HTTP $code)")
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code")
            }
            try {
                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output -> input.copyTo(output) }
                }
            } catch (t: Throwable) {
                partFile.delete()
                throw t
            } finally {
                conn.disconnect()
            }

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

    private fun httpGet(
        url: String,
        connectMs: Int = 5_000,
        readMs: Int = 6_000,
        authToken: String? = null,
        retryOnTransientIo: Boolean = false
    ): String {
        val attempts = if (retryOnTransientIo) 2 else 1
        var lastIo: Throwable? = null
        for (attempt in 0 until attempts) {
            try {
                // On attempt 0 bind to the Wi-Fi Network handle (keeps LAN off 5G mobile data);
                // on retry attempt 1 fall back to default route in case a Hotspot/OEM network handle is stale.
                val conn = openLanConnection(URL(url), preferWifiBinding = (attempt == 0)).apply {
                    requestMethod = "GET"
                    connectTimeout = connectMs
                    readTimeout = readMs
                    if (!authToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $authToken")
                    }
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val errBody = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                        val errJson = runCatching { JSONObject(errBody) }.getOrNull()
                        val status = errJson?.optString("status", "").orEmpty()
                        val errMsg = errJson?.optString("error", "").orEmpty()
                        if (code == 403 && status.equals("Pending", ignoreCase = true)) {
                            throw PendingApprovalException(errMsg.ifBlank { "Waiting for host approval" })
                        }
                        if ((code == 401 || code == 403) && errMsg.contains("pairing code", ignoreCase = true)) {
                            throw InvalidPairingCodeException(errMsg)
                        }
                        if (code == 401 || code == 403) {
                            throw UnauthorizedSessionException(errMsg.ifBlank { "HTTP $code" })
                        }
                        error(errMsg.ifBlank { "HTTP $code" })
                    }
                    return conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
            } catch (e: PendingApprovalException) {
                throw e
            } catch (e: InvalidPairingCodeException) {
                throw e
            } catch (e: UnauthorizedSessionException) {
                throw e
            } catch (e: java.io.IOException) {
                lastIo = e
                if (attempt + 1 < attempts) {
                    runCatching { Thread.sleep(110L) }
                }
            }
        }
        throw lastIo ?: java.io.IOException("LAN request failed")
    }
}
