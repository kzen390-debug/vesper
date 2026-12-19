package com.vesperworship.app.choirsync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class YouTubeSearchResult(
    val videoId: String,
    val title: String,
    val channel: String,
    val duration: String,
    val views: String
)

object YouTubeSearchClient {

    private val BARE_VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    /**
     * Returns true if [raw] looks like a direct YouTube URL or an 11-character video ID
     * rather than a free-text search query.
     */
    fun looksLikeDirectYouTubeInput(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        if (lower.contains("youtube.com/") || lower.contains("youtu.be/") || lower.contains("music.youtube.com/")) {
            return true
        }
        if (BARE_VIDEO_ID_REGEX.matches(trimmed) && trimmed.any { it.isDigit() || it == '-' || it == '_' }) {
            return true
        }
        return false
    }

    /**
     * Searches YouTube videos online via Innertube Search API (primary) with a fallback
     * to parsing `ytInitialData` from the YouTube web search results page.
     */
    suspend fun searchVideos(query: String, maxResults: Int = 15): Result<List<YouTubeSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clean = query.trim()
                if (clean.isEmpty()) return@runCatching emptyList()

                val innertube = runCatching { searchViaInnertube(clean, maxResults) }.getOrNull()
                if (!innertube.isNullOrEmpty()) return@runCatching innertube

                searchViaWebResults(clean, maxResults)
            }
        }

    private fun searchViaInnertube(query: String, maxResults: Int): List<YouTubeSearchResult> {
        val url = URL("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            )
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("Referer", "https://www.youtube.com/")
        }

        val payload = JSONObject().apply {
            put(
                "context",
                JSONObject().apply {
                    put(
                        "client",
                        JSONObject().apply {
                            put("clientName", "WEB")
                            put("clientVersion", "2.20241120.01.00")
                            put("hl", "en")
                            put("gl", "US")
                        }
                    )
                }
            )
            put("query", query)
            // Filter to videos only (EgIQAQ==) so channels/playlists don't clutter audio results
            put("params", "EgIQAQ%3D%3D")
        }.toString()

        val body = try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload) }
            val code = conn.responseCode
            if (code !in 200..299) {
                error("YouTube search returned HTTP $code")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
        return parseSearchResponseJson(body, maxResults)
    }

    private fun searchViaWebResults(query: String, maxResults: Int): List<YouTubeSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://www.youtube.com/results?search_query=$encoded&sp=EgIQAQ%253D%253D")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            )
        }
        val html = try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("YouTube web search returned HTTP $code")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val json = extractInitialDataJson(html) ?: error("Unable to parse YouTube search results")
        return parseSearchResponseJson(json, maxResults)
    }

    internal fun extractInitialDataJson(html: String): String? {
        val markers = listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ", "ytInitialData = ")
        for (marker in markers) {
            val startIdx = html.indexOf(marker)
            if (startIdx < 0) continue
            val jsonStart = html.indexOf('{', startIdx + marker.length)
            if (jsonStart < 0) continue
            var depth = 0
            var inString = false
            var escaped = false
            for (i in jsonStart until html.length) {
                val c = html[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                return html.substring(jsonStart, i + 1)
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    internal fun parseSearchResponseJson(json: String, maxResults: Int = 15): List<YouTubeSearchResult> {
        val root = JSONObject(json)
        val out = mutableListOf<YouTubeSearchResult>()
        val seenIds = HashSet<String>()
        collectVideoRenderers(root, out, seenIds, maxResults.coerceIn(1, 30))
        return out
    }

    private fun collectVideoRenderers(
        node: Any?,
        out: MutableList<YouTubeSearchResult>,
        seenIds: HashSet<String>,
        maxResults: Int
    ) {
        if (node == null || out.size >= maxResults) return
        when (node) {
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                if (vr != null) {
                    parseVideoRenderer(vr)?.let { item ->
                        if (seenIds.add(item.videoId)) {
                            out.add(item)
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < maxResults) {
                    val k = keys.next()
                    if (k == "responseContext" || k == "trackingParams" || k == "topbar") continue
                    collectVideoRenderers(node.opt(k), out, seenIds, maxResults)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxResults) break
                    collectVideoRenderers(node.opt(i), out, seenIds, maxResults)
                }
            }
        }
    }

    private fun parseVideoRenderer(vr: JSONObject): YouTubeSearchResult? {
        val videoId = vr.optString("videoId", "").trim()
        if (!BARE_VIDEO_ID_REGEX.matches(videoId)) return null
        val title = extractText(vr.optJSONObject("title")).trim()
        if (title.isEmpty()) return null
        val duration = extractText(vr.optJSONObject("lengthText")).trim()
        // Skip live streams / premieres that have no fixed audio duration
        if (duration.isEmpty()) return null
        val channel = extractText(vr.optJSONObject("ownerText"))
            .ifBlank { extractText(vr.optJSONObject("longBylineText")) }
            .ifBlank { "YouTube" }
            .trim()
        val views = extractText(vr.optJSONObject("shortViewCountText"))
            .ifBlank { extractText(vr.optJSONObject("viewCountText")) }
            .trim()
        return YouTubeSearchResult(
            videoId = videoId,
            title = title,
            channel = channel,
            duration = duration,
            views = views
        )
    }

    private fun extractText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            val t = runs.optJSONObject(i)?.optString("text", "") ?: ""
            sb.append(t)
        }
        return sb.toString()
    }
}
