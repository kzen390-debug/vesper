package com.vesperworship.app.choirsync

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.util.concurrent.ConcurrentHashMap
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

object VesperAudioManager {
    private var player: MediaPlayer? = null
    private var prewarmedPlayer: MediaPlayer? = null
    private var prewarmedPath: String? = null
    private var currentPath: String? = null
    private var volume: Float = 1.0f
    private var muted: Boolean = false
    private var currentSpeed: Float = 1.0f
    private val playbackGeneration = java.util.concurrent.atomic.AtomicLong(0L)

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
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                } ?: error("Unable to read selected audio file")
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
                "Direct YouTube downloading is restricted. Attach the YouTube link as a Reference URL and import a direct audio URL (.mp3/.m4a/.wav) or local file for offline sync."
            }
            val url = URL(urlString.trim())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Vesper-ChoirSync/2.2")
            }
            val code = conn.responseCode
            if (code !in 200..299) error("Server returned HTTP $code")
            val total = conn.contentLengthLong.coerceAtLeast(1L)
            val rawName = url.path.substringAfterLast('/').ifBlank { "${role.lowercase()}_track.mp3" }
            val dir = File(context.filesDir, "choirsync_audio").apply { mkdirs() }
            val outFile = File(dir, "${System.currentTimeMillis()}_${rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")

            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        read += n
                        onProgress((read.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
            conn.disconnect()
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
            true
        }.getOrDefault(false)
    }

    fun playTrack(localPath: String, startPosMs: Int = 0, onCompletion: () -> Unit): Boolean {
        if (!prewarmTrack(localPath, startPosMs, onCompletion)) return false
        return startPrewarmed()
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
                    val maxScanUs = 6_500_000L // scan at most first 6.5s
                    val rmsThreshold = 520.0   // ~ -36 dBFS on 16-bit PCM

                    for (iter in 0 until 450) {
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
                    onsetMs.coerceIn(0L, 6_000L)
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
}
