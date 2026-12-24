package com.vesperworship.app.choirsync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    private fun org.json.JSONObject.cleanStr(key: String): String {
        if (isNull(key)) return ""
        val v = optString(key, "").trim()
        return if (v.equals("null", ignoreCase = true)) "" else v
    }

    private fun fetchLrclibUrl(endpoint: String): List<OnlineSongResult> {
        val url = URL(endpoint)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "VesperWorship/2.5 (Vesper Android App)")
            setRequestProperty("Accept", "application/json")
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("Online catalog returned HTTP $code")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }

        val arr = JSONArray(body)
        val list = mutableListOf<OnlineSongResult>()
        val seenKeys = HashSet<String>()
        for (i in 0 until arr.length().coerceAtMost(30)) {
            val o = arr.getJSONObject(i)
            val plain = o.cleanStr("plainLyrics")
            val synced = o.cleanStr("syncedLyrics")
            val effectivePlain = plain.ifBlank { stripLrcTimestamps(synced).trim() }
            if (effectivePlain.isBlank()) continue
            val title = o.cleanStr("trackName").ifBlank { o.cleanStr("name").ifBlank { "Untitled" } }
            val artist = o.cleanStr("artistName").ifBlank { "Unknown Artist" }
            val album = o.cleanStr("albumName")
            val dedupKey = "${title.lowercase()}|${artist.lowercase()}|${effectivePlain.take(64).lowercase()}"
            if (!seenKeys.add(dedupKey)) continue
            list.add(
                OnlineSongResult(
                    id = "lrclib-${o.optInt("id", i)}",
                    title = title,
                    artist = artist,
                    album = album,
                    durationSec = o.optDouble("duration", 0.0).toInt(),
                    plainLyrics = effectivePlain,
                    syncedLyrics = synced
                )
            )
        }
        return list
    }

    suspend fun searchSongs(query: String, artist: String = ""): Result<List<OnlineSongResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = query.trim()
            val cleanArtist = artist.trim()
            if (clean.isEmpty() && cleanArtist.isEmpty()) return@runCatching emptyList()
            if (cleanArtist.isNotEmpty() && clean.isNotEmpty()) {
                val encTrack = URLEncoder.encode(clean, "UTF-8")
                val encArtist = URLEncoder.encode(cleanArtist, "UTF-8")
                val exact = runCatching {
                    fetchLrclibUrl("https://lrclib.net/api/search?track_name=$encTrack&artist_name=$encArtist")
                }.getOrDefault(emptyList())
                if (exact.isNotEmpty()) return@runCatching exact
                val combined = URLEncoder.encode("$clean $cleanArtist", "UTF-8")
                return@runCatching fetchLrclibUrl("https://lrclib.net/api/search?q=$combined")
            }
            val encoded = URLEncoder.encode(clean.ifBlank { cleanArtist }, "UTF-8")
            val queryText = clean.ifBlank { cleanArtist }
            val (lrclibResults, hymnalResults) = coroutineScope {
                val lrclibDeferred = async(Dispatchers.IO) {
                    runCatching {
                        fetchLrclibUrl("https://lrclib.net/api/search?q=$encoded")
                    }.getOrDefault(emptyList())
                }
                val hymnalDeferred = async(Dispatchers.IO) {
                    runCatching {
                        searchHymnalNet(queryText)
                    }.getOrDefault(emptyList())
                }
                lrclibDeferred.await() to hymnalDeferred.await()
            }
            val merged = mutableListOf<OnlineSongResult>()
            val seen = HashSet<String>()
            for (item in (hymnalResults + lrclibResults)) {
                val k = "${item.title.lowercase()}|${item.plainLyrics.take(48).lowercase()}"
                if (seen.add(k)) {
                    merged.add(item.copy(plainLyrics = formatLyricsIntoStanzas(item.plainLyrics)))
                }
            }
            merged
        }
    }

    private fun decodeHtmlEntities(input: String): String {
        val named = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .replace("&rsquo;", "'")
            .replace("&lsquo;", "'")
            .replace("&rdquo;", "\"")
            .replace("&ldquo;", "\"")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
        return Regex("&#(\\d+);").replace(named) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && cp in 32..0xFFFF) cp.toChar().toString() else m.value
        }
    }

    internal fun parseHymnalNetHtml(html: String, urlPath: String): OnlineSongResult? {
        val titleMatch = Regex("<title>([^<]+)</title>", RegexOption.IGNORE_CASE).find(html)
        val rawTitle = decodeHtmlEntities(titleMatch?.groupValues?.getOrNull(1).orEmpty())
            .substringBefore("|")
            .substringBefore("\u2013")
            .substringBefore(" - ")
            .trim()
        if (rawTitle.isBlank()) return null

        val authorMatch = Regex("""By\s+([^.<"'\n]{2,60})""", RegexOption.IGNORE_CASE)
            .find(html.take(6000))
        val author = decodeHtmlEntities(
            authorMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        ).ifBlank { "Christian Hymnal" }

        val stanzaRegex = Regex(
            """<div\s+class="text-container"[^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val stanzas = stanzaRegex.findAll(html).mapNotNull { m ->
            val block = decodeHtmlEntities(
                m.groupValues[1]
                    .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""<[^>]+>"""), "")
            )
                .replace("\u2060", "")
                .replace("\u200C", "")
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .trim()
            block.takeIf { it.length >= 12 }
        }.toList()

        if (stanzas.isEmpty()) return null
        val formatted = stanzas.joinToString("\n\n")
        return OnlineSongResult(
            id = "hymnal-${urlPath.hashCode()}",
            title = rawTitle,
            artist = author,
            album = "Hymnal.net",
            durationSec = 0,
            plainLyrics = formatted,
            syncedLyrics = ""
        )
    }

    private suspend fun searchHymnalNet(query: String): List<OnlineSongResult> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val searchUrl = URL("https://www.hymnal.net/en/search/all/all/$encoded")
        val conn = (searchUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "VesperWorship/2.5 (Vesper Android App)")
            setRequestProperty("Accept", "text/html")
        }
        val searchHtml = try {
            val code = conn.responseCode
            if (code !in 200..299) return emptyList()
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }

        val hrefRegex = Regex("""href="(/en/hymn/[a-zA-Z0-9/_-]+)"""")
        val paths = hrefRegex.findAll(searchHtml)
            .map { it.groupValues[1] }
            .distinct()
            .take(4)
            .toList()

        return coroutineScope {
            paths.map { path ->
                async(Dispatchers.IO) {
                    runCatching {
                        val pageConn = (URL("https://www.hymnal.net$path").openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 5_000
                            readTimeout = 7_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "VesperWorship/2.5 (Vesper Android App)")
                            setRequestProperty("Accept", "text/html")
                        }
                        try {
                            if (pageConn.responseCode in 200..299) {
                                val html = pageConn.inputStream.bufferedReader().use { it.readText() }
                                parseHymnalNetHtml(html, path)
                            } else {
                                null
                            }
                        } finally {
                            pageConn.disconnect()
                        }
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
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
        return synced.replace("\r\n", "\n")
            .lineSequence()
            .map { it.trim().replace(regex, "") }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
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
