package com.vesperworship.app.choirsync

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sqrt
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

object VesperAudioManager {
    private var player: MediaPlayer? = null
    private var prewarmedPlayer: MediaPlayer? = null
    private var prewarmedPath: String? = null
    private var currentPath: String? = null
    private var volume: Float = 1.0f
    private var muted: Boolean = false
    private var currentSpeed: Float = 1.0f
    private val playbackGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var equalizer: Equalizer? = null
    private var eqEnabled: Boolean = false
    private var eqPresetName: String = "Flat"
    private val eqBandGains = floatArrayOf(0f, 0f, 0f, 0f, 0f) // 5 bands: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz in [-1f..1f]

    val EQ_BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    val EQ_PRESETS: Map<String, List<Float>> = linkedMapOf(
        "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
        "Vocal Boost" to listOf(-0.15f, 0.15f, 0.55f, 0.45f, 0.10f),
        "Choir Warm" to listOf(0.25f, 0.35f, 0.25f, 0.10f, -0.05f),
        "Bass Boost" to listOf(0.65f, 0.40f, 0.05f, 0f, 0f),
        "Crisp Treble" to listOf(-0.10f, 0f, 0.20f, 0.50f, 0.65f)
    )

    private fun releaseEqualizer() {
        runCatching { equalizer?.release() }
        equalizer = null
    }

    private fun attachEqualizerTo(mp: MediaPlayer?) {
        releaseEqualizer()
        if (mp == null) return
        runCatching {
            val sessionId = mp.audioSessionId
            if (sessionId > 0) {
                val eq = Equalizer(0, sessionId)
                eq.enabled = eqEnabled
                applyBandsToEqualizer(eq)
                equalizer = eq
            }
        }
    }

    private fun applyBandsToEqualizer(eq: Equalizer) {
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
            for (b in 0 until numBands) {
                val mappedIdx = ((b.toFloat() / numBands.toFloat()) * eqBandGains.size).toInt().coerceIn(0, eqBandGains.lastIndex)
                val norm = eqBandGains[mappedIdx].coerceIn(-1f, 1f)
                val level = if (norm >= 0f) (norm * maxMb).toInt() else (norm * (-minMb)).toInt()
                eq.setBandLevel(b.toShort(), level.coerceIn(minMb, maxMb).toShort())
            }
        }
    }

    fun isEqEnabled(): Boolean = eqEnabled
    fun getEqPreset(): String = eqPresetName
    fun getEqBandGains(): List<Float> = eqBandGains.toList()

    fun applyRemoteEq(enabled: Boolean, preset: String, bands: List<Float>) {
        eqEnabled = enabled
        if (preset.isNotBlank()) eqPresetName = preset
        if (bands.size == eqBandGains.size) {
            for (i in eqBandGains.indices) {
                eqBandGains[i] = bands[i].coerceIn(-1f, 1f)
            }
        }
        val eq = equalizer
        if (eq != null) {
            runCatching {
                eq.enabled = eqEnabled
                if (eqEnabled) applyBandsToEqualizer(eq)
            }
        } else if (eqEnabled && player != null) {
            attachEqualizerTo(player)
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        eqEnabled = enabled
        val eq = equalizer
        if (eq != null) {
            runCatching {
                eq.enabled = enabled
                if (enabled) applyBandsToEqualizer(eq)
            }
        } else if (enabled && player != null) {
            attachEqualizerTo(player)
        }
    }

    fun applyEqPreset(presetName: String) {
        val values = EQ_PRESETS[presetName] ?: return
        eqPresetName = presetName
        for (i in eqBandGains.indices) {
            eqBandGains[i] = values.getOrElse(i) { 0f }
        }
        eqEnabled = presetName != "Flat"
        val eq = equalizer
        if (eq != null) {
            runCatching {
                eq.enabled = eqEnabled
                applyBandsToEqualizer(eq)
            }
        } else if (eqEnabled && player != null) {
            attachEqualizerTo(player)
        }
    }

    fun setEqBandGain(bandIndex: Int, normalizedGain: Float) {
        if (bandIndex !in eqBandGains.indices) return
        eqBandGains[bandIndex] = normalizedGain.coerceIn(-1f, 1f)
        eqPresetName = "Custom"
        eqEnabled = true
        val eq = equalizer
        if (eq != null) {
            runCatching {
                eq.enabled = true
                applyBandsToEqualizer(eq)
            }
        } else if (player != null) {
            attachEqualizerTo(player)
        }
    }

    fun isYouTubeUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.contains("youtube.com/") || lower.contains("youtu.be/")
    }

    suspend fun importLocalAudio(context: Context, uri: Uri, role: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val displayName = resolveDisplayName(context, uri) ?: "${role.lowercase().replace(" ", "_")}.mp3"
                val dir = File(context.filesDir, "choirsync_audio").apply { mkdirs() }
                val safeName = "${System.currentTimeMillis()}_${displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
                val outFile = File(dir, safeName)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    } ?: error("Unable to read selected audio file")
                    if (!outFile.exists() || outFile.length() < 128L) {
                        error("Selected audio file is empty or unreadable.")
                    }
                } catch (t: Throwable) {
                    runCatching { outFile.delete() }
                    throw t
                }
                displayName to outFile.absolutePath
            }
        }

    suspend fun downloadDirectAudioUrl(
        context: Context,
        urlString: String,
        role: String,
        onProgress: (Float) -> Unit
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            require(!isYouTubeUrl(urlString)) {
                "Use the YouTube tab to search or import YouTube audio directly."
            }
            val url = URL(urlString.trim())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Vesper-ChoirSync/2.5")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("Server returned HTTP $code")
            }
            val contentType = (conn.contentType ?: "").lowercase()
            if (contentType.startsWith("text/html")) {
                conn.disconnect()
                error("URL points to a web page, not a direct audio file (.mp3 / .m4a / .wav).")
            }
            val total = conn.contentLengthLong
            val decodedSegment = runCatching {
                URLDecoder.decode(url.path.substringAfterLast('/'), "UTF-8")
            }.getOrDefault(url.path.substringAfterLast('/'))
            val rawName = decodedSegment.ifBlank { "${role.lowercase().replace(" ", "_")}_track.mp3" }
            val dir = File(context.filesDir, "choirsync_audio").apply { mkdirs() }
            val outFile = File(dir, "${System.currentTimeMillis()}_${rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")

            try {
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var read = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            read += n
                            if (total > 0L) {
                                onProgress((read.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            } else {
                                onProgress(-1f)
                            }
                        }
                    }
                }
                if (!outFile.exists() || outFile.length() < 128L) {
                    error("Downloaded file was empty or incomplete.")
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            } finally {
                conn.disconnect()
            }
            rawName to outFile.absolutePath
        }
    }

    /**
     * Prepare a MediaPlayer ahead of a scheduled sync timestamp so startPrewarmed()
     * fires with <10ms latency instead of blocking on MediaPlayer.prepare().
     */
    fun currentGeneration(): Long = playbackGeneration.get()

    fun prewarmTrack(localPath: String, startPosMs: Int = 0, onCompletion: () -> Unit): Boolean {
        return runCatching {
            releasePrewarmed()
            val myGen = playbackGeneration.incrementAndGet()
            val eff = if (muted) 0f else volume
            val mp = MediaPlayer()
            try {
                mp.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(localPath)
                    setOnCompletionListener {
                        if (playbackGeneration.get() == myGen) {
                            onCompletion()
                        }
                    }
                    prepare()
                    setVolume(eff, eff)
                    if (startPosMs > 0 && startPosMs < duration) {
                        seekAccurate(this, startPosMs)
                    }
                }
            } catch (t: Throwable) {
                runCatching { mp.release() }
                throw t
            }
            prewarmedPlayer = mp
            prewarmedPath = localPath
            true
        }.getOrDefault(false)
    }

    fun startPrewarmed(): Boolean {
        val ready = prewarmedPlayer ?: return false
        val path = prewarmedPath
        return runCatching {
            runCatching {
                player?.stop()
                player?.release()
            }
            prewarmedPlayer = null
            prewarmedPath = null
            currentSpeed = 1.0f
            ready.start()
            player = ready
            currentPath = path
            attachEqualizerTo(ready)
            true
        }.getOrDefault(false)
    }

    fun playTrack(localPath: String, startPosMs: Int = 0, onCompletion: () -> Unit): Boolean {
        if (!prewarmTrack(localPath, startPosMs, onCompletion)) return false
        return startPrewarmed()
    }

    /**
     * Prepares the track first, then evaluates [computeStartPosMs] AFTER MediaPlayer.prepare()
     * completes so MP3/M4A decode/prepare latency (150-500ms) never causes a late start.
     */
    fun playTrackCompensated(
        localPath: String,
        computeStartPosMs: () -> Int,
        onCompletion: () -> Unit
    ): Boolean {
        return runCatching {
            releasePrewarmed()
            val myGen = playbackGeneration.incrementAndGet()
            val eff = if (muted) 0f else volume
            val mp = MediaPlayer()
            try {
                mp.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(localPath)
                    setOnCompletionListener {
                        if (playbackGeneration.get() == myGen) {
                            onCompletion()
                        }
                    }
                    prepare()
                    setVolume(eff, eff)
                    val targetPos = computeStartPosMs().coerceAtLeast(0)
                    if (targetPos > 0 && targetPos < duration) {
                        seekAccurate(this, targetPos)
                    }
                }
            } catch (t: Throwable) {
                runCatching { mp.release() }
                throw t
            }
            runCatching {
                player?.stop()
                player?.release()
            }
            currentSpeed = 1.0f
            mp.start()
            player = mp
            currentPath = localPath
            attachEqualizerTo(mp)
            true
        }.getOrDefault(false)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.94f, 1.06f)
        if (kotlin.math.abs(clamped - currentSpeed) < 0.004f) return
        val mp = player ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                if (mp.isPlaying) {
                    mp.playbackParams = mp.playbackParams.setSpeed(clamped)
                    currentSpeed = clamped
                }
            }
        }
    }

    fun resetPlaybackSpeed() = setPlaybackSpeed(1.0f)

    fun setVolume(vol: Float) {
        volume = vol.coerceIn(0f, 1f)
        val eff = if (muted) 0f else volume
        runCatching { player?.setVolume(eff, eff) }
        runCatching { prewarmedPlayer?.setVolume(eff, eff) }
    }

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
        val eff = if (muted) 0f else volume
        runCatching { player?.setVolume(eff, eff) }
        runCatching { prewarmedPlayer?.setVolume(eff, eff) }
    }

    fun getVolume(): Float = volume
    fun isMuted(): Boolean = muted
    fun isLoaded(): Boolean = player != null

    fun seekBy(deltaMs: Int): Int {
        val mp = player ?: return 0
        val dur = runCatching { mp.duration }.getOrDefault(0).coerceAtLeast(0)
        val cur = runCatching { mp.currentPosition }.getOrDefault(0)
        val target = (cur + deltaMs).coerceIn(0, dur)
        runCatching { seekAccurate(mp, target) }
        return target
    }

    fun togglePause(): Boolean {
        val mp = player ?: return false
        return if (mp.isPlaying) {
            mp.pause()
            false
        } else {
            mp.start()
            true
        }
    }

    fun stop() {
        playbackGeneration.incrementAndGet()
        releaseEqualizer()
        releasePrewarmed()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        currentPath = null
        currentSpeed = 1.0f
    }

    private fun releasePrewarmed() {
        runCatching {
            prewarmedPlayer?.release()
        }
        prewarmedPlayer = null
        prewarmedPath = null
    }

    fun currentPositionMs(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    fun durationMs(): Int = runCatching { player?.duration ?: 0 }.getOrDefault(0)
    fun seekTo(ms: Int) {
        val mp = player ?: return
        runCatching { seekAccurate(mp, ms.coerceAtLeast(0)) }
    }
    fun isPlaying(): Boolean = runCatching { player?.isPlaying == true }.getOrDefault(false)

    private fun seekAccurate(mp: MediaPlayer, targetMs: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mp.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
        } else {
            mp.seekTo(targetMs)
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return null
    }

    private val durationCache = ConcurrentHashMap<String, Int>()
    private val onsetCache = ConcurrentHashMap<String, Long>()
    private val envelopeCache = ConcurrentHashMap<String, FloatArray>()

    fun probeDurationMs(path: String): Int {
        if (path.isBlank()) return 0
        val file = File(path)
        if (!file.exists() || file.length() <= 0L) return 0
        val cacheKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        durationCache[cacheKey]?.let { return it }
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val raw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            val dur = raw.coerceAtLeast(0)
            if (dur > 0) durationCache[cacheKey] = dur
            dur
        } catch (_: Throwable) {
            0
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Measures leading silence (first musical onset in ms) using MediaExtractor + MediaCodec PCM RMS.
     * Cached per file path + length; returns 0L safely on any unsupported format or error.
     * Enables cross-role ChoirSync alignment when Host and Singer play different vocal stem files.
     */
    fun detectLeadingSilenceMs(path: String): Long {
        if (path.isBlank()) return 0L
        val file = File(path)
        if (!file.exists() || file.length() <= 0L) return 0L
        val cacheKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        onsetCache[cacheKey]?.let { return it }

        val detected = runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(path)
                var audioTrack = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrack = i
                        format = f
                        break
                    }
                }
                if (audioTrack < 0 || format == null) return@runCatching 0L
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@runCatching 0L
                extractor.selectTrack(audioTrack)
                val codec = MediaCodec.createDecoderByType(mime)
                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    val info = MediaCodec.BufferInfo()
                    var sawInputEos = false
                    var onsetMs = 0L
                    var consecutiveLoud = 0
                    val maxScanUs = 15_500_000L // scan up to first 15.5s for leading silence
                    val rmsThreshold = 420.0    // ~ -38 dBFS on 16-bit PCM

                    for (iter in 0 until 1200) {
                        if (!sawInputEos) {
                            val inIdx = codec.dequeueInputBuffer(5_000)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)
                                if (buf != null) {
                                    val sampleSize = extractor.readSampleData(buf, 0)
                                    val pts = extractor.sampleTime
                                    if (sampleSize < 0 || pts > maxScanUs) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        sawInputEos = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size >= 4) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val shortBuf = outBuf.asShortBuffer()
                                val n = shortBuf.remaining()
                                if (n > 0) {
                                    var sumSq = 0.0
                                    val step = (n / 256).coerceAtLeast(1)
                                    var count = 0
                                    var idx = 0
                                    while (idx < n) {
                                        val s = shortBuf.get(idx).toDouble()
                                        sumSq += s * s
                                        count++
                                        idx += step
                                    }
                                    val rms = if (count > 0) sqrt(sumSq / count) else 0.0
                                    if (rms >= rmsThreshold) {
                                        consecutiveLoud++
                                        if (consecutiveLoud >= 2) {
                                            onsetMs = (info.presentationTimeUs / 1000L).coerceAtLeast(0L)
                                            codec.releaseOutputBuffer(outIdx, false)
                                            break
                                        }
                                    } else {
                                        consecutiveLoud = 0
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawInputEos) {
                            break
                        }
                    }
                    onsetMs.coerceIn(0L, 15_000L)
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                }
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrDefault(0L)

        onsetCache[cacheKey] = detected
        return detected
    }

    data class PartSyncResult(
        val offsetsMs: Map<String, Long>,
        val referenceRole: String,
        val trimmedSilenceMs: Long,
        val confidences: Map<String, Float>,
        val summary: String
    )

    /**
     * Decodes up to [maxDurationSec] seconds of an audio file into a cached RMS energy envelope
     * at [frameMs] resolution (default 20ms = 50 Hz, 26s window) for fast offline multi-part alignment.
     */
    fun extractEnvelope(path: String, maxDurationSec: Int = 26, frameMs: Int = 20): FloatArray {
        if (path.isBlank()) return FloatArray(0)
        val file = File(path)
        if (!file.exists() || file.length() <= 0L) return FloatArray(0)
        val safeFrameMs = frameMs.coerceIn(10, 50)
        val cacheKey = "${file.absolutePath}:${file.length()}:${file.lastModified()}:${safeFrameMs}:${maxDurationSec}"
        envelopeCache[cacheKey]?.let { return it }

        val framesPerSec = 1000 / safeFrameMs
        val maxFrames = maxDurationSec * framesPerSec
        val maxUs = maxDurationSec * 1_000_000L

        val result = runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(path)
                var audioTrack = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrack = i
                        format = f
                        break
                    }
                }
                if (audioTrack < 0 || format == null) return@runCatching FloatArray(0)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@runCatching FloatArray(0)
                var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
                var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
                extractor.selectTrack(audioTrack)
                val codec = MediaCodec.createDecoderByType(mime)
                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    val info = MediaCodec.BufferInfo()
                    val sumSq = DoubleArray(maxFrames)
                    val counts = IntArray(maxFrames)
                    var maxBin = 0
                    var sawInputEos = false
                    var iter = 0
                    val maxIter = maxDurationSec * 110

                    while (iter < maxIter) {
                        iter++
                        if (!sawInputEos) {
                            val inIdx = codec.dequeueInputBuffer(2_000)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)
                                if (buf != null) {
                                    val sampleSize = extractor.readSampleData(buf, 0)
                                    val pts = extractor.sampleTime
                                    if (sampleSize < 0 || pts > maxUs) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        sawInputEos = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 2_000)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                        } else if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size >= 2) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val shortBuf = outBuf.asShortBuffer()
                                val totalShorts = shortBuf.remaining()
                                val frameCount = totalShorts / channels
                                val baseMs = info.presentationTimeUs / 1000.0
                                val msPerFrame = 1000.0 / sampleRate.toDouble()
                                // Subsample every 8th PCM frame (~5.5 kHz effective, >100 samples per 20ms bin)
                                val step = 8
                                val invFrameMs = 1.0 / safeFrameMs.toDouble()
                                var fIdx = 0
                                while (fIdx < frameCount) {
                                    val bin = ((baseMs + fIdx * msPerFrame) * invFrameMs).toInt()
                                    if (bin in 0 until maxFrames) {
                                        val s0 = shortBuf.get(fIdx * channels).toDouble()
                                        val sampleVal = if (channels >= 2) {
                                            0.5 * (s0 + shortBuf.get(fIdx * channels + 1).toDouble())
                                        } else s0
                                        sumSq[bin] += sampleVal * sampleVal
                                        counts[bin]++
                                        if (bin > maxBin) maxBin = bin
                                    }
                                    fIdx += step
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawInputEos) {
                            break
                        }
                    }

                    val outLen = (maxBin + 1).coerceIn(0, maxFrames)
                    FloatArray(outLen) { b ->
                        if (counts[b] > 0) sqrt(sumSq[b] / counts[b]).toFloat() else 0f
                    }
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                }
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrDefault(FloatArray(0))

        if (result.isNotEmpty()) {
            envelopeCache[cacheKey] = result
        }
        return result
    }

    /** Backwards-compatible 10ms envelope wrapper. */
    fun extractEnvelope10ms(path: String, maxDurationSec: Int = 26): FloatArray =
        extractEnvelope(path, maxDurationSec = maxDurationSec, frameMs = 10)

    /**
     * Derives leading silence (first musical onset in ms) directly from an already-decoded
     * RMS envelope, avoiding a redundant MediaCodec decode pass.
     */
    fun detectLeadingSilenceFromEnvelope(env: FloatArray, frameMs: Int = 20): Long {
        if (env.isEmpty()) return 0L
        val safeFrameMs = frameMs.coerceIn(10, 50)
        val neededFrames = (60 / safeFrameMs).coerceAtLeast(2)
        val maxSearchFrame = (15_000 / safeFrameMs).coerceAtMost(env.size)
        var consecutiveActive = 0
        for (i in 0 until maxSearchFrame) {
            if (env[i] > 280f) {
                consecutiveActive++
                if (consecutiveActive >= neededFrames) {
                    val onsetFrame = (i - neededFrames + 1).coerceAtLeast(0)
                    return (onsetFrame * safeFrameMs.toLong() - 20L).coerceIn(0L, 15_000L)
                }
            } else {
                consecutiveActive = 0
            }
        }
        return 0L
    }

    private fun buildAlignmentFeature(env: FloatArray): FloatArray {
        val n = env.size
        if (n < 20) return FloatArray(0)
        val logE = FloatArray(n) { i -> ln(1.0 + env[i].toDouble() / 180.0).toFloat() }
        // Smooth log-energy slightly (3-frame box filter)
        val smoothE = FloatArray(n) { i ->
            val a = logE[(i - 1).coerceAtLeast(0)]
            val b = logE[i]
            val c = logE[(i + 1).coerceAtMost(n - 1)]
            (a + b + c) / 3f
        }
        val flux = FloatArray(n) { i ->
            if (i == 0) 0f else max(0f, smoothE[i] - smoothE[i - 1])
        }
        fun zNorm(arr: FloatArray): FloatArray {
            var sum = 0.0
            for (v in arr) sum += v
            val mean = sum / arr.size
            var varSum = 0.0
            for (v in arr) {
                val d = v - mean
                varSum += d * d
            }
            val std = sqrt(varSum / arr.size).coerceAtLeast(1e-5)
            return FloatArray(arr.size) { i -> ((arr[i] - mean) / std).toFloat() }
        }
        val zE = zNorm(smoothE)
        val zF = zNorm(flux)
        return FloatArray(n) { i -> 0.55f * zE[i] + 0.45f * zF[i] }
    }

    /**
     * Computes normalized cross-correlation lag in ms between [refEnv] and [partEnv] (at [frameMs]/frame).
     * Positive lag means [partEnv] starts LATER (has more leading silence) than [refEnv],
     * so `partStartMs = refStartMs + lagMs`.
     */
    fun computeCrossCorrelationLagMs(
        refEnv: FloatArray,
        partEnv: FloatArray,
        maxLagMs: Int = 15_000,
        frameMs: Int = 20
    ): Pair<Long, Float> {
        val safeFrameMs = frameMs.coerceIn(10, 50)
        val fRef = buildAlignmentFeature(refEnv)
        val fPart = buildAlignmentFeature(partEnv)
        val minFrames = (1000 / safeFrameMs).coerceAtLeast(40)
        if (fRef.size < minFrames || fPart.size < minFrames) return 0L to 0f

        val maxLagFrames = (maxLagMs / safeFrameMs).coerceAtMost(minOf(fRef.size, fPart.size) / 2)
        if (maxLagFrames <= 0) return 0L to 0f

        fun corrAt(lag: Int): Float {
            // part[t + lag] aligns with ref[t]
            val tStart = max(0, -lag)
            val tEnd = minOf(fRef.size, fPart.size - lag)
            val overlap = tEnd - tStart
            if (overlap < minFrames) return -1f
            var dot = 0f
            var nRef = 0f
            var nPart = 0f
            var t = tStart
            while (t < tEnd) {
                val a = fRef[t]
                val b = fPart[t + lag]
                dot += a * b
                nRef += a * a
                nPart += b * b
                t++
            }
            val denom = sqrt((nRef * nPart).toDouble()).toFloat()
            if (denom <= 1e-6f) return 0f
            return dot / denom
        }

        // Coarse pass (step = 4 frames = 80ms at 20ms/frame) keeping top 3 peaks
        val coarseStep = if (safeFrameMs >= 20) 4 else 6
        val topPeaks = mutableListOf<Pair<Int, Float>>()
        var lag = -maxLagFrames
        while (lag <= maxLagFrames) {
            val c = corrAt(lag)
            if (topPeaks.size < 3) {
                topPeaks.add(lag to c)
                topPeaks.sortByDescending { it.second }
            } else if (c > topPeaks.last().second) {
                topPeaks[topPeaks.lastIndex] = lag to c
                topPeaks.sortByDescending { it.second }
            }
            lag += coarseStep
        }

        // Fine pass (1-frame resolution) around top coarse peaks
        val fineRadius = coarseStep + 2
        var bestLag = 0
        var bestCorr = -1f
        for ((peakLag, _) in topPeaks) {
            val lo = (peakLag - fineRadius).coerceAtLeast(-maxLagFrames)
            val hi = (peakLag + fineRadius).coerceAtMost(maxLagFrames)
            for (l in lo..hi) {
                val c = corrAt(l)
                if (c > bestCorr) {
                    bestCorr = c
                    bestLag = l
                }
            }
        }

        // Parabolic sub-frame refinement for ~2-4ms precision
        var refinedLagFrames = bestLag.toDouble()
        if (bestLag > -maxLagFrames && bestLag < maxLagFrames) {
            val cLeft = corrAt(bestLag - 1).toDouble()
            val cMid = bestCorr.toDouble()
            val cRight = corrAt(bestLag + 1).toDouble()
            val denom = (cLeft - 2.0 * cMid + cRight)
            if (abs(denom) > 1e-6) {
                val delta = (0.5 * (cLeft - cRight) / denom).coerceIn(-0.5, 0.5)
                refinedLagFrames += delta
            }
        }
        return (refinedLagFrames * safeFrameMs.toDouble()).roundToLong() to bestCorr
    }

    /**
     * Automatically trims leading dead silence and cross-correlates all vocal & accompaniment parts
     * (Full Mix, Soprano, Alto, Tenor, Bass, Accompaniment) in parallel against the reference track
     * so every device hits the exact same musical beat in ~1-2 seconds.
     */
    fun autoSyncSongParts(
        tracks: List<Pair<String, String>>,
        onProgress: (String) -> Unit = {}
    ): PartSyncResult {
        if (tracks.isEmpty()) {
            return PartSyncResult(emptyMap(), "", 0L, emptyMap(), "No audio tracks to synchronize")
        }
        // Choose Full Mix as reference (contains both vocals & accompaniment), else Accompaniment, else first track
        val refPair = tracks.firstOrNull { it.first.equals("Full Mix", ignoreCase = true) }
            ?: tracks.firstOrNull { it.first.equals("Accompaniment", ignoreCase = true) }
            ?: tracks.first()
        val (refRole, refPath) = refPair

        val frameMs = 20
        val analysisWindowSec = 26

        if (tracks.size == 1) {
            onProgress("Trimming leading silence on $refRole...")
            val refEnv = extractEnvelope(refPath, maxDurationSec = analysisWindowSec, frameMs = frameMs)
            val refOnsetMs = if (refEnv.isNotEmpty()) {
                detectLeadingSilenceFromEnvelope(refEnv, frameMs = frameMs)
            } else {
                detectLeadingSilenceMs(refPath)
            }
            val offsets = mapOf(refRole to refOnsetMs)
            val trimmedSec = String.format("%.2fs", refOnsetMs / 1000.0)
            return PartSyncResult(
                offsetsMs = offsets,
                referenceRole = refRole,
                trimmedSilenceMs = refOnsetMs,
                confidences = mapOf(refRole to 1f),
                summary = "Trimmed $trimmedSec intro silence on $refRole"
            )
        }

        // Decode all track envelopes in parallel (bounded to 3 concurrent MediaCodec decoders for hardware safety)
        onProgress("Analyzing ${tracks.size} parts in parallel...")
        val envelopes = ConcurrentHashMap<String, FloatArray>()
        val poolSize = minOf(tracks.size, 3).coerceAtLeast(1)
        val pool = Executors.newFixedThreadPool(poolSize)
        try {
            val tasks = tracks.map { (role, path) ->
                Callable {
                    val env = extractEnvelope(path, maxDurationSec = analysisWindowSec, frameMs = frameMs)
                    envelopes[role] = env
                    role
                }
            }
            val futures = pool.invokeAll(tasks)
            futures.forEach { f -> runCatching { f.get() } }
        } finally {
            pool.shutdownNow()
        }

        // Fallback sequentially for any track whose concurrent MediaCodec decode returned empty
        for ((role, path) in tracks) {
            if (envelopes[role].let { it == null || it.isEmpty() }) {
                envelopes[role] = extractEnvelope(path, maxDurationSec = analysisWindowSec, frameMs = frameMs)
            }
        }

        val refEnv = envelopes[refRole] ?: FloatArray(0)
        val refOnsetMs = if (refEnv.isNotEmpty()) {
            detectLeadingSilenceFromEnvelope(refEnv, frameMs = frameMs)
        } else {
            detectLeadingSilenceMs(refPath)
        }

        onProgress("Aligning ${tracks.size - 1} part(s) vs $refRole...")
        val rawStarts = linkedMapOf<String, Long>()
        val confidences = linkedMapOf<String, Float>()
        rawStarts[refRole] = refOnsetMs
        confidences[refRole] = 1f

        // Cross-correlate parts in parallel
        val otherTracks = tracks.filter { it.first != refRole }
        val corrPool = Executors.newFixedThreadPool(minOf(otherTracks.size, 4).coerceAtLeast(1))
        val corrResults = ConcurrentHashMap<String, Pair<Long, Float>>()
        try {
            val corrTasks = otherTracks.map { (role, _) ->
                Callable {
                    val partEnv = envelopes[role] ?: FloatArray(0)
                    val res = computeCrossCorrelationLagMs(refEnv, partEnv, maxLagMs = 15_000, frameMs = frameMs)
                    corrResults[role] = res
                    role
                }
            }
            val futures = corrPool.invokeAll(corrTasks)
            futures.forEach { f -> runCatching { f.get() } }
        } finally {
            corrPool.shutdownNow()
        }

        for ((role, _) in otherTracks) {
            val (lagMs, corr) = corrResults[role] ?: (0L to 0f)
            confidences[role] = corr
            if (corr >= 0.14f) {
                rawStarts[role] = refOnsetMs + lagMs
            } else {
                // Low-correlation fallback: preserve shared timeline with reference track
                // (never trim independent vocal silence after an instrumental intro!)
                rawStarts[role] = refOnsetMs
            }
        }

        // Shift all parts upward if any part had a negative start so all offsets >= 0 while preserving exact alignment
        val minStart = rawStarts.values.minOrNull() ?: 0L
        val shift = if (minStart < 0L) -minStart else 0L
        val finalOffsets = rawStarts.mapValues { (_, v) -> (v + shift).coerceIn(0L, 60_000L) }
        val effectiveTrimMs = finalOffsets[refRole] ?: refOnsetMs

        val detailStr = finalOffsets.entries.joinToString(" • ") { (r, ms) ->
            "$r ${String.format("%.2fs", ms / 1000.0)}"
        }
        return PartSyncResult(
            offsetsMs = finalOffsets,
            referenceRole = refRole,
            trimmedSilenceMs = effectiveTrimMs,
            confidences = confidences,
            summary = "Aligned ${finalOffsets.size} parts vs $refRole: $detailStr"
        )
    }
}
