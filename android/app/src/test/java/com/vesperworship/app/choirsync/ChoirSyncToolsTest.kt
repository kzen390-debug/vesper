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
        // Synthetic rhythmic musical pattern at 20ms/frame (50 Hz), 10 seconds (500 frames)
        val n = 500
        val ref = FloatArray(n) { t ->
            if (t < 30) 20f
            else {
                val beat = ((t - 30) % 25)
                val pulse = if (beat < 5) 2600f else 350f
                pulse + (400f * abs(sin(t * 0.13))).toFloat()
            }
        }
        // Part track starts 40 frames (800ms) LATER than ref
        val shiftFrames = 40
        val part = FloatArray(n) { t ->
            if (t < shiftFrames) 15f else ref[t - shiftFrames]
        }

        val (lagMs, corr) = VesperAudioManager.computeCrossCorrelationLagMs(
            refEnv = ref,
            partEnv = part,
            maxLagMs = 5_000,
            frameMs = 20
        )
        assertTrue("Expected strong correlation, got $corr", corr > 0.75f)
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
}
