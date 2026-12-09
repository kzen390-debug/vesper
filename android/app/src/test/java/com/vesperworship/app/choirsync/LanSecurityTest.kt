package com.vesperworship.app.choirsync

import com.vesperworship.app.updater.LocalApkShareServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
