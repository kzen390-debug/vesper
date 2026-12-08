package com.vesperworship.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vesperworship.app.BuildConfig
import com.vesperworship.app.nativebridge.VesperNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val isNewer: Boolean
)

object VesperUpdater {
    private const val LATEST_API = "https://api.github.com/repos/kzen390-debug/vesper/releases/latest"

    suspend fun checkForUpdate(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Vesper-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Update server returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val tag = json.optString("tag_name", "v1.0.0")
            val name = json.optString("name", tag)
            val notes = json.optString("body", "Latest Vesper release.")
            val htmlUrl = json.optString("html_url", "https://github.com/kzen390-debug/vesper/releases")
            val assets = json.optJSONArray("assets")

            var apkUrl = ""
            var apkName = "Vesper-latest.apk"
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val aName = asset.optString("name", "")
                    if (aName.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkName = aName
                        if (aName.contains("Vesper-v", ignoreCase = true)) break
                    }
                }
            }
            val newer = VesperNative.isUpdateNewer(BuildConfig.VERSION_NAME, tag)
            ReleaseInfo(tag, name, notes, htmlUrl, apkUrl, apkName, newer)
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(release.apkUrl.isNotBlank()) { "No APK asset found in release ${release.tagName}" }
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val partFile = File(dir, "${release.apkName}.part")
            val outFile = File(dir, release.apkName)

            var currentUrl = release.apkUrl
            var conn: HttpURLConnection? = null
            var code = -1
            for (hop in 0 until 6) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 35_000
                    setRequestProperty("User-Agent", "Vesper-Android/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Accept", "application/octet-stream, */*")
                }
                code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing location")
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    continue
                }
                conn = c
                break
            }
            val activeConn = conn ?: throw IllegalStateException("Too many redirects while downloading update")
            if (code !in 200..299) {
                activeConn.disconnect()
                throw IllegalStateException("Update download failed (HTTP $code)")
            }
            val total = activeConn.contentLengthLong.coerceAtLeast(1L)
            try {
                activeConn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var readTotal = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            } catch (t: Throwable) {
                partFile.delete()
                throw t
            } finally {
                activeConn.disconnect()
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

    private fun installApk(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
