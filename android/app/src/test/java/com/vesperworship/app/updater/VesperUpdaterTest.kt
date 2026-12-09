package com.vesperworship.app.updater

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VesperUpdaterTest {

    @Test
    fun semverParsingAndComparison() {
        assertTrue(VesperUpdater.isValidReleaseTag("v2.2.42"))
        assertTrue(VesperUpdater.isValidReleaseTag("2.3.0"))
        assertFalse(VesperUpdater.isValidReleaseTag("v2.2"))
        assertFalse(VesperUpdater.isValidReleaseTag("latest"))

        assertTrue(VesperUpdater.isVersionNewer("2.2.42", "v2.2.43"))
        assertTrue(VesperUpdater.isVersionNewer("2.2.42", "v2.3.0"))
        assertTrue(VesperUpdater.isVersionNewer("2.2.42-dev", "v2.2.43"))
        assertFalse(VesperUpdater.isVersionNewer("2.2.42", "v2.2.42"))
        assertFalse(VesperUpdater.isVersionNewer("2.3.0", "v2.2.99"))
    }

    @Test
    fun trustedHttpsUrlAndRedirectValidation() {
        assertTrue(VesperUpdater.isTrustedDownloadUrl("https://github.com/kzen390-debug/vesper/releases/download/v2.2.42/Vesper-v2.2.42.apk"))
        assertTrue(VesperUpdater.isTrustedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset-2e65be/test.apk"))
        assertFalse(VesperUpdater.isTrustedDownloadUrl("http://github.com/kzen390-debug/vesper/releases/download/v2.2.42/Vesper-v2.2.42.apk"))
        assertFalse(VesperUpdater.isTrustedDownloadUrl("https://evil.example.com/Vesper.apk"))

        // Safe HTTPS redirect to GitHub CDN succeeds
        val next = VesperUpdater.resolveSafeRedirect(
            "https://github.com/kzen390-debug/vesper/releases/download/v2.2.42/Vesper-v2.2.42.apk",
            "https://objects.githubusercontent.com/asset/Vesper-v2.2.42.apk",
            setOf("https://github.com/kzen390-debug/vesper/releases/download/v2.2.42/Vesper-v2.2.42.apk")
        )
        assertEquals("https://objects.githubusercontent.com/asset/Vesper-v2.2.42.apk", next)

        // HTTP downgrade blocked
        var downgradedBlocked = false
        try {
            VesperUpdater.resolveSafeRedirect(
                "https://github.com/a",
                "http://objects.githubusercontent.com/a",
                setOf("https://github.com/a")
            )
        } catch (_: SecurityException) {
            downgradedBlocked = true
        }
        assertTrue(downgradedBlocked)

        // Redirect loop blocked
        var loopBlocked = false
        try {
            VesperUpdater.resolveSafeRedirect(
                "https://github.com/a",
                "https://github.com/a",
                setOf("https://github.com/a")
            )
        } catch (_: IllegalStateException) {
            loopBlocked = true
        }
        assertTrue(loopBlocked)
    }

    @Test
    fun assetSelectionPrefersVersionedApkAndExtractsChecksumUrl() {
        val validSha = "026a5f6ce2decbcac07468baa1788cc4a03ac2ea13f471bf5c2566dc15541631"
        val assets = JSONArray().apply {
            put(JSONObject().apply {
                put("name", "Vesper-latest.apk")
                put("browser_download_url", "https://github.com/kzen390-debug/vesper/releases/download/v2.3.0/Vesper-latest.apk")
                put("size", 35_000_000L)
            })
            put(JSONObject().apply {
                put("name", "Vesper-v2.3.0.apk")
                put("browser_download_url", "https://github.com/kzen390-debug/vesper/releases/download/v2.3.0/Vesper-v2.3.0.apk")
                put("size", 35_000_000L)
                put("digest", "sha256:$validSha")
            })
            put(JSONObject().apply {
                put("name", "SHA256SUMS.txt")
                put("browser_download_url", "https://github.com/kzen390-debug/vesper/releases/download/v2.3.0/SHA256SUMS.txt")
                put("size", 169L)
            })
        }

        val selected = VesperUpdater.selectReleaseAssets(assets, "v2.3.0")
        assertNotNull(selected)
        assertEquals("Vesper-v2.3.0.apk", selected!!.apkName)
        assertEquals(validSha, selected.inlineSha256)
        assertTrue(selected.checksumsUrl.endsWith("SHA256SUMS.txt"))
    }

    @Test
    fun checksumParsingAndFileVerification() {
        val sums = """
            026a5f6ce2decbcac07468baa1788cc4a03ac2ea13f471bf5c2566dc15541631  Vesper-latest.apk
            aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899  Vesper-v2.3.0.apk
        """.trimIndent()

        assertEquals(
            "aabbccddeeff00112233445566778899aabbccddeeff00112233445566778899",
            VesperUpdater.parseSha256ForAsset(sums, "Vesper-v2.3.0.apk")
        )
        assertNull(VesperUpdater.parseSha256ForAsset(sums, "Missing.apk"))

        val tmp = File.createTempFile("vesper-test-", ".apk")
        try {
            tmp.writeText("vesper-integrity-payload")
            val digest = VesperUpdater.computeFileSha256(tmp)
            assertTrue(VesperUpdater.verifyFileSha256(tmp, digest))
            assertFalse(VesperUpdater.verifyFileSha256(tmp, "0".repeat(64)))
            assertFalse(VesperUpdater.verifyFileSha256(tmp, "not-a-sha256"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun downloadSizeValidationBounds() {
        assertFalse(VesperUpdater.validateDownloadSize(0L))
        assertFalse(VesperUpdater.validateDownloadSize(512_000L))
        assertTrue(VesperUpdater.validateDownloadSize(35_461_337L))
        assertFalse(VesperUpdater.validateDownloadSize(200L * 1024L * 1024L))
    }
}
