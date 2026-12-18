package com.vesperworship.app.choirsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class ChoirSyncToolsTest {

    @Test
    fun detectLeadingSilenceFromEnvelope_findsOnsetCorrectly() {
        // 20ms per frame: 50 frames of silence (1000ms) followed by active music
        val env = FloatArray(200) { i -> if (i < 50) 40f else 1800f }
        val onsetMs = VesperAudioManager.detectLeadingSilenceFromEnvelope(env, frameMs = 20)
        // 50 * 20 - 20ms pre-roll = 980ms
        assertEquals(980L, onsetMs)
    }

    @Test
    fun computeCrossCorrelationLagMs_recoversPositiveLagAccurately() {
        // Non-periodic multi-phrase musical envelope at 20ms/frame (50 Hz), 12 seconds (600 frames)
        val n = 600
        val phraseStarts = intArrayOf(30, 82, 145, 220, 275, 360, 440, 515)
        val phraseLens = intArrayOf(28, 42, 50, 35, 62, 48, 52, 45)
        val ref = FloatArray(n) { t ->
            var amp = 25f
            for (p in phraseStarts.indices) {
                val rel = t - phraseStarts[p]
                if (rel in 0 until phraseLens[p]) {
                    val envShape = sin(Math.PI * rel.toDouble() / phraseLens[p].toDouble()).toFloat()
                    amp = 400f + (1800f + (p % 3) * 500f) * envShape
                    break
                }
            }
            amp
        }
        // Part track starts 40 frames (800ms) LATER than ref
        val shiftFrames = 40
        val part = FloatArray(n) { t ->
            if (t < shiftFrames) 15f else ref[t - shiftFrames]
        }

        val (lagMs, corr) = VesperAudioManager.computeCrossCorrelationLagMs(
            refEnv = ref,
            partEnv = part,
            maxLagMs = 4_000,
            frameMs = 20
        )
        assertTrue("Expected strong correlation, got $corr", corr > 0.80f)
        assertTrue("Expected lag near +800ms, got $lagMs", abs(lagMs - 800L) <= 25L)
    }

    @Test
    fun looksLikeDirectYouTubeInput_distinguishesUrlsIdsAndQueries() {
        assertTrue(YouTubeSearchClient.looksLikeDirectYouTubeInput("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(YouTubeSearchClient.looksLikeDirectYouTubeInput("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(YouTubeSearchClient.looksLikeDirectYouTubeInput("dQw4w9WgXcQ"))
        assertFalse(YouTubeSearchClient.looksLikeDirectYouTubeInput("Amazing Grace SATB Soprano"))
        assertFalse(YouTubeSearchClient.looksLikeDirectYouTubeInput("celebration"))
        assertFalse(YouTubeSearchClient.looksLikeDirectYouTubeInput(""))
    }

    @Test
    fun parseSearchResponseJson_extractsVideosAndSkipsLiveStreams() {
        val sampleJson = """
        {
          "contents": {
            "twoColumnSearchResultsRenderer": {
              "primaryContents": {
                "sectionListRenderer": {
                  "contents": [
                    {
                      "itemSectionRenderer": {
                        "contents": [
                          {
                            "videoRenderer": {
                              "videoId": "abc123DEF45",
                              "title": { "runs": [{ "text": "Amazing Grace - Soprano Practice" }] },
                              "ownerText": { "runs": [{ "text": "Choir Parts Studio" }] },
                              "lengthText": { "simpleText": "3:45" },
                              "shortViewCountText": { "simpleText": "12K views" }
                            }
                          },
                          {
                            "videoRenderer": {
                              "videoId": "abc123DEF45",
                              "title": { "runs": [{ "text": "Duplicate Entry" }] },
                              "lengthText": { "simpleText": "3:45" }
                            }
                          },
                          {
                            "videoRenderer": {
                              "videoId": "live1234567",
                              "title": { "runs": [{ "text": "24/7 Worship Live Stream" }] },
                              "ownerText": { "runs": [{ "text": "Live Worship" }] }
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              }
            }
          }
        }
        """.trimIndent()

        val results = YouTubeSearchClient.parseSearchResponseJson(sampleJson, maxResults = 10)
        assertEquals(1, results.size)
        assertEquals("abc123DEF45", results[0].videoId)
        assertEquals("Amazing Grace - Soprano Practice", results[0].title)
        assertEquals("Choir Parts Studio", results[0].channel)
        assertEquals("3:45", results[0].duration)
        assertEquals("12K views", results[0].views)
    }

    @Test
    fun extractInitialDataJson_extractsBalancedJsonObject() {
        val html = """<html><script>var ytInitialData = {"hello":"world","nested":{"a":1}};</script></html>"""
        val extracted = YouTubeSearchClient.extractInitialDataJson(html)
        assertNotNull(extracted)
        assertEquals("""{"hello":"world","nested":{"a":1}}""", extracted)
    }

    @Test
    fun stripLrcTimestamps_preservesParagraphBreaks() {
        val raw = "[00:01.00]Line one\n[00:04.00]Line two\n\n[00:10.00]Chorus line one\n[00:14.00]Chorus line two"
        val cleaned = OnlineSongsClient.stripLrcTimestamps(raw)
        assertTrue("Expected paragraph break preserved, got: $cleaned", cleaned.contains("\n\n"))
        assertEquals(2, cleaned.split("\n\n").size)
    }

    @Test
    fun parseHymnalNetHtml_extractsTitleAuthorAndParagraphStanzas() {
        val html = """
            <html><head>
            <title>Amazing Grace – Hymns 313 | hymnal.net</title>
            <meta name="description" content="Hymns 313 By John Newton. Amazing grace!" />
            </head><body>
            <div data-type="verse"><div class="text-container">Amazing grace! how sweet the sound,<br/>That saved a wretch like me!</div></div>
            <div data-type="verse"><div class="text-container">'Twas grace that taught my heart to fear,<br/>And grace my fears relieved!</div></div>
            </body></html>
        """.trimIndent()
        val parsed = OnlineSongsClient.parseHymnalNetHtml(html, "/en/hymn/h/313")
        assertNotNull(parsed)
        assertEquals("Amazing Grace", parsed!!.title)
        assertEquals("John Newton", parsed.artist)
        assertEquals("Hymnal.net", parsed.album)
        assertEquals(2, parsed.plainLyrics.split("\n\n").size)
    }

    @Test
    fun parseHymnalNetHtml_decodesNumericAndTypographicEntities() {
        val html = """
            <html><head>
            <title>O Come, O Come &amp; Rejoice&#8217;s Song &ndash; Hymns 10 | hymnal.net</title>
            <meta name="description" content="Hymns 10 By Isaac Watts &amp; Co." />
            </head><body>
            <div data-type="verse"><div class="text-container">&ldquo;Praise Him&rsquo;s name&rdquo; &mdash; &#8217;tis sweet!</div></div>
            </body></html>
        """.trimIndent()
        val parsed = OnlineSongsClient.parseHymnalNetHtml(html, "/en/hymn/h/10")
        assertNotNull(parsed)
        assertEquals("O Come, O Come & Rejoice\u2019s Song", parsed!!.title)
        assertTrue(parsed.plainLyrics.contains("Praise Him's name"))
        assertTrue(parsed.plainLyrics.contains("—"))
    }
}
