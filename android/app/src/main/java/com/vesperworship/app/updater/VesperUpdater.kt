package com.vesperworship.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vesperworship.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

data class ReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val isNewer: Boolean,
    val expectedSha256: String = "",
    val checksumsUrl: String = "",
    val expectedSizeBytes: Long = 0L
)

data class SelectedReleaseAssets(
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val inlineSha256: String,
    val checksumsUrl: String
)

data class UpdateUiState(
    val info: ReleaseInfo? = null,
    val status: String = "Tap Check Now to check for Vesper updates.",
    val downloadProgress: Float? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false
)

object VesperUpdater {
    private val updaterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkInFlight = AtomicBoolean(false)
    private val downloadInFlight = AtomicBoolean(false)
    private val initialCheckDone = AtomicBoolean(false)

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    fun isDownloadInProgress(): Boolean = downloadInFlight.get()

    fun startCheckIfNeeded() {
        if (initialCheckDone.compareAndSet(false, true)) {
            startCheck(force = false)
        }
    }

    fun startCheck(force: Boolean = true) {
        if (downloadInFlight.get()) return
        if (!checkInFlight.compareAndSet(false, true)) return
        if (force) {
            _uiState.update { it.copy(isChecking = true, status = "Checking for updates...") }
        } else {
            _uiState.update { it.copy(isChecking = true) }
        }
        updaterScope.launch {
            try {
                checkForUpdate()
                    .onSuccess { rel ->
                        _uiState.update { cur ->
                            if (cur.isDownloading) {
                                cur.copy(info = rel, isChecking = false)
                            } else {
                                cur.copy(
                                    info = rel,
                                    isChecking = false,
                                    status = if (rel.isNewer) {
                                        "New version ${rel.tagName} ready to install."
                                    } else {
                                        "You are on the latest version (v${BuildConfig.VERSION_NAME})."
                                    }
                                )
                            }
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { cur ->
                            if (cur.isDownloading) {
                                cur.copy(isChecking = false)
                            } else {
                                cur.copy(
                                    isChecking = false,
                                    status = if (force) "Check failed: ${err.message}" else cur.status
                                )
                            }
                        }
                    }
            } finally {
                checkInFlight.set(false)
            }
        }
    }

    fun startDownloadAndInstall(context: Context, release: ReleaseInfo) {
        if (!downloadInFlight.compareAndSet(false, true)) {
            // A download is already active in this process; UI simply continues observing uiState.
            return
        }
        val appCtx = context.applicationContext
        _uiState.update {
            it.copy(
                info = release,
                isDownloading = true,
                downloadProgress = 0f,
                status = "Preparing ${release.apkName}..."
            )
        }
        updaterScope.launch {
            try {
                var lastPct = -1
                val result = downloadAndInstall(appCtx, release) { frac ->
                    val clamped = frac.coerceIn(0f, 1f)
                    val pct = (clamped * 100f).toInt()
                    if (pct > lastPct) {
                        lastPct = pct
                        _uiState.update { cur ->
                            if (!cur.isDownloading) cur else cur.copy(
                                downloadProgress = clamped,
                                status = if (pct >= 100) "Opening installer for ${release.tagName}..." else "Downloading ${release.apkName}... $pct%"
                            )
                        }
                    }
                }
                result
                    .onSuccess { outcome ->
                        _uiState.update {
                            it.copy(
                                isDownloading = false,
                                downloadProgress = null,
                                status = when (outcome) {
                                    InstallOutcome.PERMISSION_NEEDED ->
                                        "Allow 'Install unknown apps' for Vesper in Settings, then return and tap Install again."
                                    InstallOutcome.INSTALLER_LAUNCHED ->
                                        "Installer opened for ${release.tagName}."
                                }
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isDownloading = false,
                                downloadProgress = null,
                                status = "Download failed: ${err.message}"
                            )
                        }
                    }
            } finally {
                downloadInFlight.set(false)
            }
        }
    }

    enum class InstallOutcome { INSTALLER_LAUNCHED, PERMISSION_NEEDED }

    private const val LATEST_API = "https://api.github.com/repos/kzen390-debug/vesper/releases/latest"
    const val MIN_APK_BYTES: Long = 1L * 1024L * 1024L
    const val MAX_APK_BYTES: Long = 150L * 1024L * 1024L
    const val MAX_REDIRECTS: Int = 5

    private val SEMVER_TAG_REGEX = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)$")
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    private val TRUSTED_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "codeload.github.com"
    )

    fun isValidReleaseTag(tag: String): Boolean = SEMVER_TAG_REGEX.matches(tag.trim())

    fun parseSemver(tag: String): Triple<Int, Int, Int>? {
        val cleaned = tag.trim().substringBefore('-')
        val match = SEMVER_TAG_REGEX.matchEntire(cleaned) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    fun isVersionNewer(current: String, latest: String): Boolean {
        val c = parseSemver(current) ?: return false
        val l = parseSemver(latest) ?: return false
        return when {
            l.first != c.first -> l.first > c.first
            l.second != c.second -> l.second > c.second
            else -> l.third > c.third
        }
    }

    fun isTrustedDownloadUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host in TRUSTED_HOSTS || host.endsWith(".githubusercontent.com")
    }

    fun resolveSafeRedirect(currentUrl: String, locationHeader: String?, visited: Set<String>): String {
        val loc = locationHeader?.trim()
        require(!loc.isNullOrBlank()) { "Redirect response missing Location header." }
        val resolved = runCatching { URL(URL(currentUrl), loc).toString() }
            .getOrElse { throw IllegalStateException("Malformed redirect URL.") }
        if (!isTrustedDownloadUrl(resolved)) {
            throw SecurityException("Blocked redirect to untrusted or non-HTTPS URL: $resolved")
        }
        if (resolved in visited) {
            throw IllegalStateException("Detected redirect loop while downloading update.")
        }
        return resolved
    }

    fun validateDownloadSize(sizeBytes: Long): Boolean {
        return sizeBytes in MIN_APK_BYTES..MAX_APK_BYTES
    }

    fun selectReleaseAssets(assets: JSONArray?, tagName: String): SelectedReleaseAssets? {
        if (assets == null || assets.length() == 0) return null
        val cleanVersion = tagName.trim().removePrefix("v").removePrefix("V")
        val preferredName = "Vesper-v$cleanVersion.apk"

        var selectedApk: JSONObject? = null
        var checksumsUrl = ""

        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "").trim()
            val url = asset.optString("browser_download_url", "").trim()
            if (name.equals("SHA256SUMS.txt", ignoreCase = true) && isTrustedDownloadUrl(url)) {
                checksumsUrl = url
                continue
            }
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (!isTrustedDownloadUrl(url)) continue
            val contentType = asset.optString("content_type", "")
            if (contentType.startsWith("text/html", ignoreCase = true)) continue

            if (name.equals(preferredName, ignoreCase = true)) {
                selectedApk = asset
            } else if (selectedApk == null) {
                selectedApk = asset
            } else if (
                !selectedApk.optString("name").equals(preferredName, ignoreCase = true) &&
                name.startsWith("Vesper-v", ignoreCase = true)
            ) {
                selectedApk = asset
            }
        }

        val apk = selectedApk ?: return null
        val apkName = apk.optString("name", "")
        val apkUrl = apk.optString("browser_download_url", "")
        val apkSize = apk.optLong("size", 0L)
        val rawDigest = apk.optString("digest", "").trim()
        val inlineSha = rawDigest.removePrefix("sha256:").removePrefix("SHA256:").trim()
            .takeIf { SHA256_HEX_REGEX.matches(it) }
            .orEmpty()

        return SelectedReleaseAssets(
            apkName = apkName,
            apkUrl = apkUrl,
            apkSizeBytes = apkSize,
            inlineSha256 = inlineSha.lowercase(),
            checksumsUrl = checksumsUrl
        )
    }

    fun parseSha256ForAsset(sumsContent: String, apkName: String): String? {
        for (rawLine in sumsContent.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val digest = parts[0].trim()
            val fileName = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (fileName.equals(apkName, ignoreCase = true) && SHA256_HEX_REGEX.matches(digest)) {
                return digest.lowercase()
            }
        }
        return null
    }

    fun computeFileSha256(file: File): String {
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

    fun verifyFileSha256(file: File, expectedSha256: String): Boolean {
        val expected = expectedSha256.trim().lowercase()
        if (!SHA256_HEX_REGEX.matches(expected) || !file.isFile) return false
        return computeFileSha256(file).equals(expected, ignoreCase = true)
    }

    private fun openTrustedConnection(
        startUrl: String,
        acceptHeader: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        if (!isTrustedDownloadUrl(startUrl)) {
            throw SecurityException("Refused non-HTTPS or untrusted update URL.")
        }
        var currentUrl = startUrl
        val visited = linkedSetOf(currentUrl)
        for (hop in 0..MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "Vesper-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", acceptHeader)
            }
            val code = try {
                conn.responseCode
            } catch (t: Throwable) {
                conn.disconnect()
                throw t
            }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (hop == MAX_REDIRECTS) {
                    throw IllegalStateException("Too many redirects while downloading update.")
                }
                currentUrl = resolveSafeRedirect(currentUrl, loc, visited)
                visited.add(currentUrl)
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("Update server returned HTTP $code.")
            }
            return conn
        }
        throw IllegalStateException("Too many redirects while downloading update.")
    }

    suspend fun checkForUpdate(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openTrustedConnection(
                startUrl = LATEST_API,
                acceptHeader = "application/vnd.github+json",
                connectTimeoutMs = 10_000,
                readTimeoutMs = 12_000
            )
            val body = try {
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }

            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim()
            if (!isValidReleaseTag(tag)) {
                throw IllegalStateException("Release tag '$tag' is not a valid semantic version.")
            }
            val name = json.optString("name", tag).ifBlank { tag }
            val notes = json.optString("body", "Latest Vesper release.")
            val htmlUrl = json.optString("html_url", "https://github.com/kzen390-debug/vesper/releases")
            val selected = selectReleaseAssets(json.optJSONArray("assets"), tag)
                ?: throw IllegalStateException("No valid APK asset found in release $tag.")

            if (selected.apkSizeBytes > 0L && !validateDownloadSize(selected.apkSizeBytes)) {
                throw IllegalStateException("Release APK size (${selected.apkSizeBytes} bytes) is outside safe limits.")
            }

            val newer = isVersionNewer(BuildConfig.VERSION_NAME, tag)
            ReleaseInfo(
                tagName = tag,
                releaseName = name,
                notes = notes,
                htmlUrl = htmlUrl,
                apkUrl = selected.apkUrl,
                apkName = selected.apkName,
                isNewer = newer,
                expectedSha256 = selected.inlineSha256,
                checksumsUrl = selected.checksumsUrl,
                expectedSizeBytes = selected.apkSizeBytes
            )
        }
    }

    private fun resolveExpectedSha256(release: ReleaseInfo): String {
        if (SHA256_HEX_REGEX.matches(release.expectedSha256)) {
            return release.expectedSha256.lowercase()
        }
        if (release.checksumsUrl.isBlank()) {
            throw SecurityException("Release ${release.tagName} is missing SHA-256 integrity metadata. Installation aborted.")
        }
        val conn = openTrustedConnection(
            startUrl = release.checksumsUrl,
            acceptHeader = "text/plain, */*",
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000
        )
        val sumsText = try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        return parseSha256ForAsset(sumsText, release.apkName)
            ?: throw SecurityException("SHA256SUMS.txt does not contain a valid checksum for ${release.apkName}.")
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<InstallOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidReleaseTag(release.tagName)) { "Invalid release tag: ${release.tagName}" }
            require(release.apkName.endsWith(".apk", ignoreCase = true)) { "Selected asset is not an APK." }
            require(isTrustedDownloadUrl(release.apkUrl)) { "Untrusted or non-HTTPS APK download URL." }

            val expectedSha256 = resolveExpectedSha256(release)
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val partFile = File(dir, "$safeName.part")
            val outFile = File(dir, safeName)
            if (outFile.isFile && validateDownloadSize(outFile.length()) && verifyFileSha256(outFile, expectedSha256)) {
                onProgress(1f)
                val outcome = withContext(Dispatchers.Main) {
                    installApk(context, outFile)
                }
                return@runCatching outcome
            }
            if (partFile.exists()) partFile.delete()

            val activeConn = openTrustedConnection(
                startUrl = release.apkUrl,
                acceptHeader = "application/octet-stream, */*",
                connectTimeoutMs = 15_000,
                readTimeoutMs = 35_000
            )
            val contentLength = activeConn.contentLengthLong
            if (contentLength > MAX_APK_BYTES) {
                activeConn.disconnect()
                throw IllegalStateException("Update download exceeds maximum allowed size.")
            }
            val progressTotal = when {
                contentLength > 0L -> contentLength
                release.expectedSizeBytes > 0L -> release.expectedSizeBytes
                else -> 1L
            }

            val actualSha256: String
            var readTotal = 0L
            var lastReportedPct = -1
            try {
                val md = MessageDigest.getInstance("SHA-256")
                activeConn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            readTotal += n
                            if (readTotal > MAX_APK_BYTES) {
                                throw IllegalStateException("Download aborted: exceeded maximum APK size limit.")
                            }
                            md.update(buf, 0, n)
                            output.write(buf, 0, n)
                            val frac = (readTotal.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f)
                            val pct = (frac * 100f).toInt()
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(frac)
                            }
                        }
                        output.flush()
                    }
                }
                actualSha256 = md.digest().joinToString("") { "%02x".format(it) }
            } catch (t: Throwable) {
                partFile.delete()
                throw t
            } finally {
                activeConn.disconnect()
            }

            if (!validateDownloadSize(readTotal)) {
                partFile.delete()
                throw IOException("Downloaded APK size ($readTotal bytes) is invalid or incomplete.")
            }
            if (contentLength > 0L && readTotal != contentLength) {
                partFile.delete()
                throw IOException("Incomplete download: expected $contentLength bytes, received $readTotal bytes.")
            }
            if (release.expectedSizeBytes > 0L && readTotal != release.expectedSizeBytes) {
                partFile.delete()
                throw IOException("Download size mismatch against release metadata.")
            }
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                partFile.delete()
                throw SecurityException("APK integrity verification failed (SHA-256 mismatch). Installation blocked.")
            }

            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }

            withContext(Dispatchers.Main) {
                installApk(context, outFile)
            }
        }
    }

    private fun installApk(context: Context, apkFile: File): InstallOutcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return InstallOutcome.PERMISSION_NEEDED
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return InstallOutcome.INSTALLER_LAUNCHED
    }
}
