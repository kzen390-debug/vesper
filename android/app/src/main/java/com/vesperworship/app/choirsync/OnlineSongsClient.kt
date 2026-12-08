package com.vesperworship.app.choirsync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class OnlineSongResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val plainLyrics: String,
    val syncedLyrics: String
)

data class TimedLyricLine(
    val timeMs: Long,
    val text: String
)

object OnlineSongsClient {

    /**
     * Searches legitimate open lyrics metadata via LRCLIB (https://lrclib.net).
     * Returns clean plain lyrics plus synced LRC timestamps when available.
     */
    suspend fun searchSongs(query: String): Result<List<OnlineSongResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = query.trim()
            if (clean.isEmpty()) return@runCatching emptyList()
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = URL("https://lrclib.net/api/search?q=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "VesperWorship/2.2 (https://github.com/kzen390-debug/vesper)")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("Online catalog returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val arr = JSONArray(body)
            val list = mutableListOf<OnlineSongResult>()
            for (i in 0 until arr.length().coerceAtMost(25)) {
                val o = arr.getJSONObject(i)
                val plain = o.optString("plainLyrics", "").trim()
                val synced = o.optString("syncedLyrics", "").trim()
                if (plain.isEmpty() && synced.isEmpty()) continue
                list.add(
                    OnlineSongResult(
                        id = "lrclib-${o.optInt("id", i)}",
                        title = o.optString("trackName", "").ifBlank { o.optString("name", "Untitled") },
                        artist = o.optString("artistName", "Unknown Artist"),
                        album = o.optString("albumName", ""),
                        durationSec = o.optDouble("duration", 0.0).toInt(),
                        plainLyrics = plain.ifBlank { stripLrcTimestamps(synced) },
                        syncedLyrics = synced
                    )
                )
            }
            list
        }
    }

    /** Cleans common YouTube title noise before querying LRCLIB for matching lyrics. */
    suspend fun fetchBestLyricsForTitle(rawTitle: String): Result<OnlineSongResult?> {
        val cleaned = rawTitle
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*]"), " ")
            .replace("//", " ")
            .replace("|", " ")
            .replace(Regex("(?i)\\b(official|video|audio|lyrics?|hd|4k|live)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return searchSongs(cleaned).map { it.firstOrNull() }
    }

    fun parseLrcLines(lyrics: String): List<TimedLyricLine> {
        val regex = Regex("^\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]\\s*(.*)$")
        val result = mutableListOf<TimedLyricLine>()
        for (raw in lyrics.lineSequence()) {
            val m = regex.matchEntire(raw.trim()) ?: continue
            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val fracStr = m.groupValues[3]
            val ms = when (fracStr.length) {
                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                3 -> fracStr.toLongOrNull() ?: 0L
                else -> 0L
            }
            val text = m.groupValues[4].trim()
            if (text.isNotEmpty()) {
                result.add(TimedLyricLine(min * 60_000L + sec * 1_000L + ms, text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    fun stripLrcTimestamps(synced: String): String {
        val regex = Regex("^\\[\\d{1,2}:\\d{2}(?:\\.\\d{1,3})?]\\s*")
        return synced.lineSequence()
            .map { it.trim().replace(regex, "") }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /**
     * Strips LRC timestamps and ensures clean stanza breaks (\n\n) separating Verse / Chorus / Bridge
     * blocks so Worship Present, ChoirSync, and Library stay cleanly formatted and synchronized.
     */
    fun formatLyricsIntoStanzas(raw: String): String {
        val clean = stripLrcTimestamps(raw).replace("\r\n", "\n").trim()
        if (clean.isEmpty()) return ""
        if (clean.contains("\n\n")) {
            return clean.split(Regex("\n{2,}"))
                .map { block ->
                    block.lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                }
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
        }
        val lines = clean.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val sectionRegex = Regex("""^(\[?(verse|chorus|pre-chorus|bridge|outro|intro|tag|refrain|hook|interlude).*?\]?):?$""", RegexOption.IGNORE_CASE)
        val out = mutableListOf<String>()
        val cur = mutableListOf<String>()
        for (ln in lines) {
            if (sectionRegex.matches(ln)) {
                if (cur.isNotEmpty()) {
                    out.add(cur.joinToString("\n"))
                    cur.clear()
                }
                cur.add(ln)
            } else {
                cur.add(ln)
                if (cur.size >= 4) {
                    out.add(cur.joinToString("\n"))
                    cur.clear()
                }
            }
        }
        if (cur.isNotEmpty()) out.add(cur.joinToString("\n"))
        return out.joinToString("\n\n")
    }
}
