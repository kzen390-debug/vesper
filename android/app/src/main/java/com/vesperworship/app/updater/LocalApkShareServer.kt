package com.vesperworship.app.updater

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.vesperworship.app.BuildConfig
import com.vesperworship.app.model.isValidPrivateLanIp
import com.vesperworship.app.model.wifiOrHotspotLanIp
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ShareSessionInfo(
    val url: String,
    val lanIp: String,
    val port: Int,
    val token: String,
    val expiresAtMs: Long,
    val maxDownloads: Int,
    val downloadsServed: Int
)

object LocalApkShareServer {
    const val SESSION_TTL_MS: Long = 10L * 60L * 1000L
    const val MAX_CONCURRENT_CLIENTS: Int = 4
    const val MAX_DOWNLOADS: Int = 15
    const val SOCKET_READ_TIMEOUT_MS: Int = 15_000

    private const val TOKEN_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
    private val secureRandom = SecureRandom()

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var activeToken: String = ""
    @Volatile
    private var sessionExpiresAtMs: Long = 0L
    @Volatile
    private var activeUrl: String = ""
    @Volatile
    private var activeLanIp: String = ""
    @Volatile
    private var activePort: Int = 0
    @Volatile
    var lastStartError: String? = null
        private set

    private val running = AtomicBoolean(false)
    private val downloadsServed = AtomicInteger(0)
    @Volatile
    private var acceptExecutor: ExecutorService? = null
    @Volatile
    private var workerPool: ExecutorService? = null
    @Volatile
    private var wifiLock: WifiManager.WifiLock? = null

    fun generateSessionToken(length: Int = 16): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(TOKEN_CHARS[secureRandom.nextInt(TOKEN_CHARS.length)])
        }
        return sb.toString()
    }

    fun isTokenAuthorized(expectedToken: String, suppliedToken: String?, nowMs: Long, expiresAtMs: Long): Boolean {
        if (expectedToken.isBlank() || suppliedToken.isNullOrBlank()) return false
        if (nowMs >= expiresAtMs) return false
        val a = expectedToken.toByteArray(Charsets.UTF_8)
        val b = suppliedToken.toByteArray(Charsets.UTF_8)
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    internal fun parseByteRange(rangeHeader: String?, fileLength: Long): Pair<Long, Long>? {
        if (rangeHeader.isNullOrBlank() || fileLength <= 0L) return null
        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
        val spec = trimmed.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startStr = spec.substring(0, dash).trim()
        val endStr = spec.substring(dash + 1).trim()
        return if (startStr.isEmpty()) {
            val suffixLen = endStr.toLongOrNull() ?: return null
            if (suffixLen <= 0L) return null
            val start = (fileLength - suffixLen).coerceAtLeast(0L)
            start to (fileLength - 1L)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            val end = if (endStr.isEmpty()) fileLength - 1L else (endStr.toLongOrNull() ?: return null)
            if (start < 0L || start >= fileLength || end < start) return null
            start to end.coerceAtMost(fileLength - 1L)
        }
    }

    fun isRunning(): Boolean = running.get() && System.currentTimeMillis() < sessionExpiresAtMs

    fun currentSessionInfo(): ShareSessionInfo? {
        if (!running.get() || activeUrl.isBlank()) return null
        return ShareSessionInfo(
            url = activeUrl,
            lanIp = activeLanIp,
            port = activePort,
            token = activeToken,
            expiresAtMs = sessionExpiresAtMs,
            maxDownloads = MAX_DOWNLOADS,
            downloadsServed = downloadsServed.get()
        )
    }

    fun start(
        context: Context,
        preferredPort: Int = 18780,
        ttlMs: Long = SESSION_TTL_MS,
        preferredLanIp: String? = null
    ): String? {
        val apkFile = File(context.applicationInfo.sourceDir)
        val resolvedIp = preferredLanIp?.takeIf { isValidPrivateLanIp(it) } ?: wifiOrHotspotLanIp(context)
        val url = startWithApkFile(apkFile, preferredPort = preferredPort, ttlMs = ttlMs, overrideLanIp = resolvedIp)
        if (url != null) {
            acquireShareWifiLock(context)
        }
        return url
    }

    private fun acquireShareWifiLock(context: Context) {
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "vesper_offline_share").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    internal fun startWithApkFile(
        apkFile: File,
        preferredPort: Int = 18780,
        ttlMs: Long = SESSION_TTL_MS,
        overrideLanIp: String? = null
    ): String? {
        stop()
        lastStartError = null
        if (!apkFile.exists() || !apkFile.canRead()) {
            lastStartError = "Unable to read the installed Vesper APK on this device."
            return null
        }
        val lanIp = overrideLanIp ?: wifiOrHotspotLanIp()
        if (!isValidPrivateLanIp(lanIp) && lanIp != "127.0.0.1") {
            lastStartError = "Connect both devices to the same Wi-Fi or turn on Mobile Hotspot, then tap Retry."
            return null
        }
        val ss = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(preferredPort))
            }
        }.getOrElse {
            runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0))
                }
            }.getOrNull()
        }
        if (ss == null) {
            lastStartError = "Could not open a local sharing port. Close other sharing sessions and retry."
            return null
        }

        val token = generateSessionToken()
        val expiresAt = System.currentTimeMillis() + ttlMs.coerceIn(60_000L, 30L * 60L * 1000L)
        val actualPort = ss.localPort
        val shareUrl = "http://$lanIp:$actualPort/?t=$token"

        serverSocket = ss
        activeToken = token
        sessionExpiresAtMs = expiresAt
        activeUrl = shareUrl
        activeLanIp = lanIp
        activePort = actualPort
        downloadsServed.set(0)
        running.set(true)

        val sessionPermits = Semaphore(MAX_CONCURRENT_CLIENTS)
        val acceptExec = Executors.newSingleThreadExecutor()
        val workers = Executors.newFixedThreadPool(MAX_CONCURRENT_CLIENTS)
        acceptExecutor = acceptExec
        workerPool = workers

        acceptExec.execute {
            runCatching { ss.soTimeout = 1_000 }
            while (running.get() && !ss.isClosed) {
                if (System.currentTimeMillis() >= sessionExpiresAtMs) {
                    stop()
                    break
                }
                val client = try {
                    ss.accept()
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                } catch (_: Throwable) {
                    break
                }
                if (!sessionPermits.tryAcquire()) {
                    runCatching {
                        client.getOutputStream().write(
                            "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 4\r\nConnection: close\r\n\r\nBusy"
                                .toByteArray(Charsets.UTF_8)
                        )
                        client.close()
                    }
                    continue
                }
                try {
                    workers.execute {
                        try {
                            handleClient(client, apkFile, token, expiresAt)
                        } finally {
                            sessionPermits.release()
                        }
                    }
                } catch (_: Throwable) {
                    sessionPermits.release()
                    runCatching { client.close() }
                }
            }
        }
        return shareUrl
    }

    fun stop() {
        running.set(false)
        activeToken = ""
        activeUrl = ""
        activeLanIp = ""
        activePort = 0
        sessionExpiresAtMs = 0L
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { acceptExecutor?.shutdownNow() }
        acceptExecutor = null
        runCatching { workerPool?.shutdownNow() }
        workerPool = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    private fun extractQueryToken(rawPath: String): String? {
        val qs = rawPath.substringAfter('?', "")
        if (qs.isEmpty()) return null
        for (pair in qs.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = pair.substring(0, idx)
                val v = pair.substring(idx + 1)
                if (k == "t" || k == "token") return v
            }
        }
        return null
    }

    private fun writeSimpleResponse(socket: Socket, status: String, body: String, headOnly: Boolean = false) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        if (!headOnly && bytes.isNotEmpty()) {
            out.write(bytes)
        }
        out.flush()
    }

    private fun handleClient(socket: Socket, apkFile: File, expectedToken: String, expiresAtMs: Long) {
        runCatching {
            socket.soTimeout = SOCKET_READ_TIMEOUT_MS
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val reqLine = reader.readLine() ?: return
            val parts = reqLine.split(" ")
            val method = parts.getOrNull(0).orEmpty().uppercase()
            val rawPath = parts.getOrNull(1).orEmpty()

            var rangeHeader: String? = null
            var headerLines = 0
            while (headerLines < 48) {
                val h = reader.readLine()
                if (h.isNullOrEmpty()) break
                if (h.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = h.substringAfter(':').trim()
                }
                headerLines++
            }

            if (method != "GET" && method != "HEAD") {
                writeSimpleResponse(socket, "405 Method Not Allowed", "Method Not Allowed")
                return
            }
            val headOnly = method == "HEAD"

            val pathOnly = rawPath.substringBefore('?')
            if (pathOnly == "/favicon.ico") {
                val out = socket.getOutputStream()
                out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                return
            }

            val now = System.currentTimeMillis()
            if (!running.get() || now >= expiresAtMs) {
                writeSimpleResponse(
                    socket,
                    "410 Gone",
                    "Sharing session expired. Ask the sender to start a new share session.",
                    headOnly = headOnly
                )
                return
            }

            val fileName = "Vesper-v${BuildConfig.VERSION_NAME}.apk"
            val downloadPrefix = "/download/$expectedToken/"

            if (pathOnly.startsWith("/download/")) {
                val suppliedPathToken = pathOnly.removePrefix("/download/").substringBefore('/')
                if (!isTokenAuthorized(expectedToken, suppliedPathToken, now, expiresAtMs)) {
                    writeSimpleResponse(socket, "403 Forbidden", "Invalid or expired sharing token.", headOnly = headOnly)
                    return
                }
                val fileLength = apkFile.length()
                val byteRange = if (rangeHeader != null) {
                    val parsed = parseByteRange(rangeHeader, fileLength)
                    if (parsed == null) {
                        val out = socket.getOutputStream()
                        out.write(
                            "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$fileLength\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray(Charsets.UTF_8)
                        )
                        out.flush()
                        return
                    }
                    parsed
                } else null

                val startOffset = byteRange?.first ?: 0L
                val endOffset = byteRange?.second ?: (fileLength - 1L).coerceAtLeast(0L)
                val contentLength = if (fileLength == 0L) 0L else (endOffset - startOffset + 1L)

                if (!headOnly && startOffset == 0L) {
                    if (downloadsServed.incrementAndGet() > MAX_DOWNLOADS) {
                        downloadsServed.decrementAndGet()
                        writeSimpleResponse(socket, "429 Too Many Requests", "Session download limit reached.")
                        return
                    }
                }

                val out = socket.getOutputStream()
                val statusLine = if (byteRange != null) "206 Partial Content" else "200 OK"
                val header = buildString {
                    append("HTTP/1.1 $statusLine\r\n")
                    append("Content-Type: application/vnd.android.package-archive\r\n")
                    append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (byteRange != null) {
                        append("Content-Range: bytes $startOffset-$endOffset/$fileLength\r\n")
                    }
                    append("Content-Length: $contentLength\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.UTF_8))
                if (!headOnly && contentLength > 0L) {
                    RandomAccessFile(apkFile, "r").use { raf ->
                        raf.seek(startOffset)
                        val buf = ByteArray(32 * 1024)
                        var remaining = contentLength
                        while (running.get() && remaining > 0L) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = raf.read(buf, 0, toRead)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                }
                out.flush()
            } else if (pathOnly == "/") {
                val suppliedToken = extractQueryToken(rawPath)
                if (!isTokenAuthorized(expectedToken, suppliedToken, now, expiresAtMs)) {
                    writeSimpleResponse(
                        socket,
                        "403 Forbidden",
                        "Scan the QR code from the sender's Vesper app to access this link.",
                        headOnly = headOnly
                    )
                    return
                }
                val sizeMb = String.format("%.1f", apkFile.length() / (1024.0 * 1024.0))
                val minsLeft = ((expiresAtMs - now) / 60_000L).coerceAtLeast(1L)
                val html = """<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Install Vesper v${BuildConfig.VERSION_NAME}</title>
<style>
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#08090C;color:#F5F2EB;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:20px;box-sizing:border-box}
.card{max-width:390px;width:100%;background:linear-gradient(180deg,#151821,#0D1017);border:1px solid rgba(255,255,255,.14);border-radius:24px;padding:28px 24px;text-align:center;box-shadow:0 20px 60px rgba(0,0,0,.6)}
.badge{display:inline-block;padding:4px 12px;border-radius:999px;background:rgba(212,175,55,.16);color:#E5C158;font-size:11px;font-weight:700;letter-spacing:.6px;margin-bottom:14px}
h1{margin:0 0 8px;font-size:26px;letter-spacing:-.5px}
p{margin:0 0 22px;color:#9CA3AF;font-size:14px;line-height:1.5}
a.btn{display:block;padding:15px 18px;border-radius:999px;background:#D4AF37;color:#0A0C10;text-decoration:none;font-weight:700;font-size:15px}
.meta{margin-top:14px;color:#6B7280;font-size:12px;line-height:1.5}
</style></head><body>
<div class="card">
<div class="badge">OFFLINE LOCAL SHARE • EXPIRES IN ~${minsLeft}M</div>
<h1>Vesper v${BuildConfig.VERSION_NAME}</h1>
<p>Direct local Wi-Fi transfer — no internet required. Tap below to download and install Vesper on this Android device.</p>
<a class="btn" href="${downloadPrefix}$fileName">Download Vesper APK ($sizeMb MB)</a>
<div class="meta">Keep both devices on the same Wi-Fi or hotspot until download completes. Open the APK to install.</div>
</div></body></html>"""
                val bytes = html.toByteArray(Charsets.UTF_8)
                val out = socket.getOutputStream()
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/html; charset=utf-8\r\n")
                    append("Content-Length: ${bytes.size}\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.UTF_8))
                if (!headOnly) {
                    out.write(bytes)
                }
                out.flush()
            } else {
                writeSimpleResponse(socket, "404 Not Found", "Not Found", headOnly = headOnly)
            }
        }
        runCatching { socket.close() }
    }

    fun encodeQrMatrix(content: String): Pair<Int, BooleanArray>? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 2
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            val w = matrix.width
            val bits = BooleanArray(w * w)
            for (y in 0 until w) {
                for (x in 0 until w) {
                    bits[y * w + x] = matrix.get(x, y)
                }
            }
            w to bits
        }.getOrNull()
    }
}

@Composable
fun VesperQrCodeBox(
    content: String,
    size: Dp = 196.dp,
    modifier: Modifier = Modifier
) {
    val qr = remember(content) { LocalApkShareServer.encodeQrMatrix(content) }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        if (qr != null) {
            val (dim, bits) = qr
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = this.size.minDimension / dim.toFloat()
                val offsetX = (this.size.width - cell * dim) / 2f
                val offsetY = (this.size.height - cell * dim) / 2f
                for (y in 0 until dim) {
                    for (x in 0 until dim) {
                        if (bits[y * dim + x]) {
                            drawRect(
                                color = Color(0xFF05070B),
                                topLeft = Offset(offsetX + x * cell, offsetY + y * cell),
                                size = Size(cell + 0.5f, cell + 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}
