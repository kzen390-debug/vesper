package com.vesperworship.app.choirsync

import com.vesperworship.app.model.isAllowedLanInterfaceName
import com.vesperworship.app.model.isHotspotInterfaceName
import com.vesperworship.app.model.isValidPrivateLanIp
import com.vesperworship.app.model.lanInterfacePriority
import com.vesperworship.app.updater.LocalApkShareServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class LanSecurityTest {

    @Test
    fun privateLanHostValidationAllowsOnlyRfc1918AndLoopback() {
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("192.168.1.25"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("192.168.43.1"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("10.0.0.5"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("172.16.0.10"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("172.31.255.254"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("127.0.0.1"))
        assertTrue(ChoirSyncListenerClient.isPrivateLanHost("localhost"))

        assertFalse(ChoirSyncListenerClient.isPrivateLanHost("8.8.8.8"))
        assertFalse(ChoirSyncListenerClient.isPrivateLanHost("172.32.0.1"))
        assertFalse(ChoirSyncListenerClient.isPrivateLanHost("1.1.1.1"))
        assertFalse(ChoirSyncListenerClient.isPrivateLanHost("example.com"))
        assertFalse(ChoirSyncListenerClient.isPrivateLanHost(""))
    }

    @Test
    fun validPrivateLanIpRejectsOfflinePlaceholderAndLinkLocal() {
        assertTrue(isValidPrivateLanIp("192.168.43.1"))
        assertTrue(isValidPrivateLanIp("10.0.1.42"))
        assertTrue(isValidPrivateLanIp("172.20.10.1"))

        assertFalse(isValidPrivateLanIp("Not on Wi-Fi/Hotspot"))
        assertFalse(isValidPrivateLanIp("169.254.12.34"))
        assertFalse(isValidPrivateLanIp("127.0.0.1"))
        assertFalse(isValidPrivateLanIp("8.8.8.8"))
        assertFalse(isValidPrivateLanIp(null))
        assertFalse(isValidPrivateLanIp(""))
    }

    @Test
    fun localApkShareTokenGenerationAndExpiration() {
        val tok1 = LocalApkShareServer.generateSessionToken()
        val tok2 = LocalApkShareServer.generateSessionToken()
        assertEquals(16, tok1.length)
        assertNotEquals(tok1, tok2)

        val now = 1_700_000_000_000L
        val expires = now + LocalApkShareServer.SESSION_TTL_MS

        assertTrue(LocalApkShareServer.isTokenAuthorized(tok1, tok1, now + 1_000L, expires))
        assertFalse(LocalApkShareServer.isTokenAuthorized(tok1, "wrong-token-1234", now + 1_000L, expires))
        assertFalse(LocalApkShareServer.isTokenAuthorized(tok1, null, now + 1_000L, expires))
        assertFalse(LocalApkShareServer.isTokenAuthorized(tok1, tok1, expires + 1L, expires))
    }

    @Test
    fun localApkShareParsesByteRangesAccurately() {
        assertEquals(0L to 99L, LocalApkShareServer.parseByteRange("bytes=0-99", 1000L))
        assertEquals(500L to 999L, LocalApkShareServer.parseByteRange("bytes=500-", 1000L))
        assertEquals(900L to 999L, LocalApkShareServer.parseByteRange("bytes=-100", 1000L))
        assertEquals(0L to 999L, LocalApkShareServer.parseByteRange("bytes=0-5000", 1000L))
        assertNull(LocalApkShareServer.parseByteRange("bytes=1000-1200", 1000L))
        assertNull(LocalApkShareServer.parseByteRange("bytes=500-200", 1000L))
        assertNull(LocalApkShareServer.parseByteRange("items=0-10", 1000L))
    }

    @Test
    fun localApkShareRejectsInvalidLanIpAndServesHeadAndRangeOverLoopback() {
        val tmpApk = File.createTempFile("vesper-test-", ".apk")
        try {
            val payload = ByteArray(4096) { (it % 251).toByte() }
            tmpApk.writeBytes(payload)

            // Must refuse to start and surface a clear error when offline
            val rejected = LocalApkShareServer.startWithApkFile(tmpApk, preferredPort = 0, overrideLanIp = "Not on Wi-Fi/Hotspot")
            assertNull(rejected)
            assertNotNull(LocalApkShareServer.lastStartError)

            // Start on loopback with ephemeral port and verify HEAD + Range GET
            val url = LocalApkShareServer.startWithApkFile(tmpApk, preferredPort = 0, overrideLanIp = "127.0.0.1")
            assertNotNull(url)
            val info = LocalApkShareServer.currentSessionInfo()
            assertNotNull(info)

            val downloadUrl = "http://127.0.0.1:${info!!.port}/download/${info.token}/Vesper-test.apk"

            // HEAD pre-flight check (Android browser / DownloadManager)
            val headConn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 2_000
                readTimeout = 2_000
            }
            assertEquals(200, headConn.responseCode)
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            assertEquals(payload.size.toLong(), headConn.contentLengthLong)
            headConn.disconnect()
            // HEAD must not increment downloadsServed
            assertEquals(0, LocalApkShareServer.currentSessionInfo()?.downloadsServed)

            // Partial Range GET (resumable transfer)
            val rangeConn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=100-199")
                connectTimeout = 2_000
                readTimeout = 2_000
            }
            assertEquals(206, rangeConn.responseCode)
            assertEquals("bytes 100-199/${payload.size}", rangeConn.getHeaderField("Content-Range"))
            val chunk = rangeConn.inputStream.readBytes()
            rangeConn.disconnect()
            assertEquals(100, chunk.size)
            assertTrue(payload.copyOfRange(100, 200).contentEquals(chunk))
        } finally {
            LocalApkShareServer.stop()
            tmpApk.delete()
        }
    }

    @Test
    fun lanInterfaceAllowlistRejects5gCellularAndPrioritizesHotspot() {
        // 5G / LTE / CLAT / IMS / VPN interfaces must NEVER be selected for QR or LAN discovery
        assertFalse(isAllowedLanInterfaceName("rmnet_data0"))
        assertFalse(isAllowedLanInterfaceName("r_rmnet_data1"))
        assertFalse(isAllowedLanInterfaceName("v4-rmnet_data0"))
        assertFalse(isAllowedLanInterfaceName("v4-ccmni0"))
        assertFalse(isAllowedLanInterfaceName("ccmni1"))
        assertFalse(isAllowedLanInterfaceName("seth_lte0"))
        assertFalse(isAllowedLanInterfaceName("wwan0"))
        assertFalse(isAllowedLanInterfaceName("uwlan0"))
        assertFalse(isAllowedLanInterfaceName("tun0"))
        assertFalse(isAllowedLanInterfaceName("ipsec0"))
        assertFalse(isAllowedLanInterfaceName("p2p-wlan0-0"))

        // Real Wi-Fi & Hotspot interfaces are allowed
        assertTrue(isAllowedLanInterfaceName("wlan0"))
        assertTrue(isAllowedLanInterfaceName("wlan1"))
        assertTrue(isAllowedLanInterfaceName("wlan2"))
        assertTrue(isAllowedLanInterfaceName("swlan0"))
        assertTrue(isAllowedLanInterfaceName("ap0"))
        assertTrue(isAllowedLanInterfaceName("ap_br_wlan2"))
        assertTrue(isAllowedLanInterfaceName("softap0"))
        assertTrue(isAllowedLanInterfaceName("eth0"))

        // Hotspot AP interfaces (including dual-STA+AP wlan1/wlan2) rank ahead of client wlan0
        assertTrue(isHotspotInterfaceName("swlan0"))
        assertTrue(isHotspotInterfaceName("ap0"))
        assertTrue(isHotspotInterfaceName("wlan1"))
        assertTrue(isHotspotInterfaceName("wlan2"))
        assertFalse(isHotspotInterfaceName("wlan0"))
        assertTrue(lanInterfacePriority("wlan1") < lanInterfacePriority("wlan0"))
        assertTrue(lanInterfacePriority("swlan0") < lanInterfacePriority("wlan0"))
    }

    @Test
    fun audioManagerStopIncrementsPlaybackGeneration() {
        val g0 = VesperAudioManager.currentGeneration()
        VesperAudioManager.stop()
        val g1 = VesperAudioManager.currentGeneration()
        assertTrue(g1 > g0)
    }
}
