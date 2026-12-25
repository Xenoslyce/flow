package io.github.aedev.flow.data.video.resolution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureRuntimeTest {
    private class MapSource(
        private val map: Map<String, String>,
    ) : FixtureSource {
        override fun readText(relativePath: String): String = map[relativePath] ?: error("missing $relativePath")
    }

    @Test
    fun tinyFixtureRoundTrip() {
        val casesJson =
            listOf(
                "{\"schema\":1,\"cases\":[{\"case\":\"w0-A\",\"workKey\":\"w0\",\"provider\":\"A\",",
                "\"doc\":\"docs/w0-A.html\",\"method\":\"declared_media\",\"season\":1,\"episode\":1,",
                "\"ticket\":{\"profile\":\"phone\",\"generation\":1,\"requestId\":\"r\",\"occurrenceId\":\"o\",",
                "\"playbackId\":\"p\",\"providerId\":\"A\",\"workId\":\"w0\",\"episodeId\":\"ep-01\",",
                "\"editionId\":\"cut-a\",\"audioEdition\":\"ja\",\"subtitleLanguage\":\"en\",",
                "\"eventEndExclusiveUtcMs\":null},\"clock\":{\"nowElapsedMs\":1000,\"nowUtcMs\":1800000000000},",
                "\"callback\":null}]}",
            ).joinToString("")
        val html =
            listOf(
                "<html><body><video data-episode=\"ep-01\" data-edition=\"cut-a\" ",
                "data-audio=\"ja\" data-subtitle=\"en\"><source src=\"/media/master.m3u8\" ",
                "type=\"application/x-mpegURL\"></video></body></html>",
            ).joinToString("")
        val truthJson =
            listOf(
                "{\"schema\":1,\"cases\":[{\"case\":\"w0-A\",\"workKey\":\"w0\",\"provider\":\"A\",",
                "\"season\":1,\"episode\":1,\"method\":\"declared_media\",\"result\":\"candidate\",",
                "\"fallback\":\"none\",\"needsSession\":false,\"editionId\":\"cut-a\",",
                "\"audioEdition\":\"ja\",\"language\":\"en\",\"expectedAsset\":\"media/master.m3u8\",",
                "\"reason\":\"OK\"}]}",
            ).joinToString("")
        val source =
            MapSource(
                mapOf(
                    "cases.json" to casesJson,
                    "docs/w0-A.html" to html,
                    "truth.json" to truthJson,
                ),
            )
        val result = FixtureStudy.runStudy(source)
        assertEquals(1, result.truthRows)
        assertEquals(1, result.matched)
        assertTrue(result.mismatches.isEmpty())
        assertEquals(1, result.candidateAssets)
    }

    @Test
    fun callbackTokenMismatchFailsClosed() {
        val source =
            MapSource(
                mapOf(
                    "cases.json" to
                        listOf(
                            "{\"schema\":1,\"cases\":[{\"case\":\"w0-C\",\"workKey\":\"w0\",\"provider\":\"C\",",
                            "\"doc\":\"docs/w0-C.json\",\"method\":\"provider_callback\",\"season\":1,\"episode\":1,",
                            "\"ticket\":{\"profile\":\"phone\",\"generation\":1,\"requestId\":\"r\",",
                            "\"occurrenceId\":\"o\",\"playbackId\":\"p\",\"providerId\":\"C\",\"workId\":\"w0\",",
                            "\"episodeId\":\"ep-01\",\"editionId\":\"cut-a\",\"audioEdition\":\"ja\",",
                            "\"subtitleLanguage\":\"en\",\"eventEndExclusiveUtcMs\":null},",
                            "\"clock\":{\"nowElapsedMs\":1000,\"nowUtcMs\":1800000000000},",
                            "\"callback\":{\"mode\":\"single\",\"tokens\":[\"tok-expected\"]}}]}",
                        ).joinToString(""),
                    "docs/w0-C.json" to
                        listOf(
                            "{\"schema\":1,\"episode\":\"ep-01\",\"edition\":\"cut-a\",\"audioEdition\":\"ja\",",
                            "\"language\":\"en\",\"subtitleLanguage\":\"en\",",
                            "\"media\":\"https://fixture.invalid/media/clip.mp4\",\"mime\":\"video/mp4\",",
                            "\"capabilities\":[\"PLAY\",\"SEEK\"],\"authorized\":true,",
                            "\"expiresElapsedExclusiveMs\":60000,\"drm\":null,",
                            "\"deliveries\":[{\"token\":\"tok-other\",\"delayRank\":1}]}",
                        ).joinToString(""),
                ),
            )
        assertThrows(IllegalStateException::class.java) {
            FixtureStudy.runStudy(source, checkTruth = false)
        }
    }
}
