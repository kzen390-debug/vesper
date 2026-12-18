package com.vesperworship.app.ui.components

import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.vesperworship.app.ui.theme.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class ChoirSyncQrPayload(
    val hostIp: String,
    val port: Int,
    val pairingCode: String
)

fun parseChoirSyncQrPayload(raw: String): ChoirSyncQrPayload? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    if (trimmed.startsWith("vesper://choirsync", ignoreCase = true)) {
        val uri = runCatching { android.net.Uri.parse(trimmed) }.getOrNull() ?: return null
        val host = uri.getQueryParameter("host").orEmpty().trim()
        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 18765
        val code = uri.getQueryParameter("code").orEmpty().filter { it.isDigit() }.take(6)
        if (host.isNotBlank() && code.length == 6) {
            return ChoirSyncQrPayload(hostIp = host, port = port, pairingCode = code)
        }
    }
    return null
}

@Composable
fun VesperQrScannerDialog(
    title: String = "Scan ChoirSync QR Code",
    subtitle: String = "Point your camera at the Director's Host QR code to join automatically",
    accent: Color = Color(0xFF06B6D4),
    onResult: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var torchOn by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val delivered = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProvider?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05070B))
                .safeDrawingPadding()
                .navigationBarsPadding()
        ) {
            if (cameraError == null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            if (disposed.get() || analysisExecutor.isShutdown) return@addListener
                            runCatching {
                                val provider = cameraProviderFuture.get()
                                if (disposed.get() || analysisExecutor.isShutdown) {
                                    provider.unbindAll()
                                    return@runCatching
                                }
                                cameraProvider = provider
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val reader = MultiFormatReader().apply {
                                    setHints(
                                        mapOf(
                                            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                            DecodeHintType.TRY_HARDER to true
                                        )
                                    )
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { ia ->
                                        ia.setAnalyzer(analysisExecutor) { proxy ->
                                            try {
                                                if (!delivered.get()) {
                                                    val decoded = decodeQrFromImageProxy(proxy, reader)
                                                    if (!decoded.isNullOrBlank() && delivered.compareAndSet(false, true)) {
                                                        ContextCompat.getMainExecutor(ctx).execute {
                                                            if (!disposed.get()) onResult(decoded)
                                                        }
                                                    }
                                                }
                                            } finally {
                                                proxy.close()
                                            }
                                        }
                                    }
                                provider.unbindAll()
                                boundCamera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                            }.onFailure { err ->
                                cameraError = err.message ?: "Unable to open camera"
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0xAA05070B))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                    Column {
                        Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(subtitle, color = TextSecondary, fontSize = 11.5.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                        IconButton(
                            onClick = {
                                val next = !torchOn
                                torchOn = next
                                runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                contentDescription = "Toggle Flashlight",
                                tint = if (torchOn) WorshipGold else TextPrimary
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Scanner", tint = TextPrimary)
                    }
                }
            }

            // Center viewfinder reticle
            if (cameraError == null) {
                Box(
                    modifier = Modifier
                        .size(250.dp)
                        .align(Alignment.Center)
                        .border(BorderStroke(2.5.dp, accent), RoundedCornerShape(22.dp))
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SlateCard,
                    border = BorderStroke(1.dp, LiveRed.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Camera Unavailable", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(cameraError ?: "", color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                        Button(onClick = onDismiss) { Text("Close") }
                    }
                }
            }

            // Bottom helper pill
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xCC0A0E16),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp, start = 20.dp, end = 20.dp)
            ) {
                Text(
                    "Works offline over local Wi-Fi or Hotspot",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
    }
}

private fun decodeQrFromImageProxy(proxy: ImageProxy, reader: MultiFormatReader): String? {
    val plane = proxy.planes.firstOrNull() ?: return null
    val width = proxy.width
    val height = proxy.height
    val rowStride = plane.rowStride
    val buffer = plane.buffer
    val data = ByteArray(width * height)
    if (rowStride == width) {
        buffer.rewind()
        buffer.get(data, 0, data.size)
    } else {
        val row = ByteArray(rowStride)
        buffer.rewind()
        for (y in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            buffer.get(row, 0, toRead)
            System.arraycopy(row, 0, data, y * width, minOf(width, toRead))
        }
    }
    val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
    return runCatching {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    }.recoverCatching {
        reader.reset()
        reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
    }.getOrNull().also {
        reader.reset()
    }
}
