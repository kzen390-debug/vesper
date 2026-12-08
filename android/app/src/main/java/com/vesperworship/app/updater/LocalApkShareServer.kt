package com.vesperworship.app.updater

import android.content.Context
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
import com.vesperworship.app.model.wifiOrHotspotLanIp
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object LocalApkShareServer {
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool()

    fun start(context: Context, preferredPort: Int = 18780): String? {
        stop()
        val apkFile = File(context.applicationInfo.sourceDir)
        if (!apkFile.exists() || !apkFile.canRead()) return null
        val lanIp = wifiOrHotspotLanIp()
        val ss = runCatching { ServerSocket(preferredPort) }
            .getOrElse { runCatching { ServerSocket(0) }.getOrNull() }
            ?: return null
        serverSocket = ss
        running.set(true)
        val actualPort = ss.localPort

        pool.execute {
            while (running.get() && !ss.isClosed) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { handleClient(client, apkFile) }
            }
        }
        return "http://$lanIp:$actualPort"
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket, apkFile: File) {
        runCatching {
            socket.soTimeout = 15_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val reqLine = reader.readLine() ?: return
            val path = reqLine.split(" ").getOrNull(1).orEmpty()
            // Drain headers
            while (true) {
                val h = reader.readLine()
                if (h.isNullOrEmpty()) break
            }

            val out = socket.getOutputStream()
            val fileName = "Vesper-v${BuildConfig.VERSION_NAME}.apk"
            if (path.startsWith("/download") || path.endsWith(".apk")) {
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: application/vnd.android.package-archive\r\n")
                    append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
                    append("Content-Length: ${apkFile.length()}\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.UTF_8))
                BufferedInputStream(FileInputStream(apkFile)).use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                out.flush()
            } else {
                val sizeMb = String.format("%.1f", apkFile.length() / (1024.0 * 1024.0))
                val html = """<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Install Vesper v${BuildConfig.VERSION_NAME}</title>
<style>
body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#05070B;color:#F8FAFC;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:20px;box-sizing:border-box}
.card{max-width:380px;width:100%;background:linear-gradient(180deg,#141923,#0C1018);border:1px solid rgba(255,255,255,.16);border-radius:24px;padding:28px 24px;text-align:center;box-shadow:0 20px 60px rgba(0,0,0,.6)}
.badge{display:inline-block;padding:4px 10px;border-radius:999px;background:rgba(59,130,246,.16);color:#93C5FD;font-size:12px;font-weight:600;margin-bottom:14px}
h1{margin:0 0 8px;font-size:26px;letter-spacing:-.5px}
p{margin:0 0 22px;color:#94A3B8;font-size:14px;line-height:1.5}
a.btn{display:block;padding:15px 18px;border-radius:999px;background:linear-gradient(90deg,#3B82F6,#2563EB);color:#fff;text-decoration:none;font-weight:700;font-size:15px;box-shadow:0 8px 24px rgba(37,99,235,.35)}
.meta{margin-top:14px;color:#64748B;font-size:12px}
</style></head><body>
<div class="card">
<div class="badge">OFFLINE LOCAL SHARE</div>
<h1>Vesper v${BuildConfig.VERSION_NAME}</h1>
<p>Direct local Wi-Fi transfer — no internet required. Tap below to download and install Vesper.</p>
<a class="btn" href="/download/$fileName">Download Vesper APK ($sizeMb MB)</a>
<div class="meta">After downloading, open the APK to install.</div>
</div></body></html>"""
                val bytes = html.toByteArray(Charsets.UTF_8)
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/html; charset=utf-8\r\n")
                    append("Content-Length: ${bytes.size}\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.UTF_8))
                out.write(bytes)
                out.flush()
            }
        }
        runCatching { socket.close() }
    }

    fun encodeQrMatrix(content: String): Pair<Int, BooleanArray>? {
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1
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
            .padding(12.dp),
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
