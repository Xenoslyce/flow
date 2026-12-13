package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/**
 * A seed carries its own length (ULTRA-036 F2b), so a seed with no file to read — a web song —
 * can still validate its YouTube twin the way a file seed always could.
 */
class StationSeedDurationTest {
    @Test
    fun `a track seed carries its track's length`() {
        assertThat(StationSeed.track(webTrack(duration = SEED_SECONDS)).duration).isEqualTo(SEED_SECONDS)
        assertThat(StationSeed.artist(webTrack(duration = SEED_SECONDS)).duration).isEqualTo(SEED_SECONDS)
        assertThat(StationSeed.album(webTrack(duration = SEED_SECONDS)).duration).isEqualTo(SEED_SECONDS)
    }

    @Test
    fun `seeds built without a track carry no length`() {
        assertThat(StationSeed.genre("Shoegaze").duration).isEqualTo(0)
        assertThat(StationSeed.Liked.duration).isEqualTo(0)
    }

    @Test
    fun `a web seed's twin at a different length is rejected and no graph copy anchors instead`() {
        val seed = StationSeed.track(webTrack(duration = SEED_SECONDS))
        val tagged = twinTrack(id = "tagged", duration = 312)

        assertThat(anchor(seed, tagged = tagged, graphCopy = twinTrack(id = "graph", duration = 312))).isNull()
        assertThat(anchor(seed, tagged = tagged, graphCopy = null)).isNull()
    }

    @Test
    fun `a web seed's twin at a close length anchors the station`() {
        val seed = StationSeed.track(webTrack(duration = SEED_SECONDS))

        assertThat(anchor(seed, tagged = twinTrack(id = "tagged", duration = 220))).isEqualTo("tagged")
        assertThat(
            anchor(seed, tagged = twinTrack(id = "tagged", duration = 220), graphCopy = twinTrack(id = "graph", duration = 221)),
        ).isEqualTo("tagged")
    }

    @Test
    fun `a seed with unknown length anchors nothing however close the twin`() {
        val seed = StationSeed.track(webTrack(duration = 0))

        assertThat(anchor(seed, tagged = twinTrack(id = "tagged", duration = SEED_SECONDS))).isNull()
        assertThat(
            anchor(
                seed,
                tagged = twinTrack(id = "tagged", duration = SEED_SECONDS),
                graphCopy = twinTrack(id = "graph", duration = SEED_SECONDS),
            ),
        ).isNull()
    }

    @Test
    fun `an unknown twin length still rejects even when the seed carries its own`() {
        val seed = StationSeed.track(webTrack(duration = SEED_SECONDS))

        assertThat(
            anchor(seed, tagged = twinTrack(id = "tagged", duration = 0), graphCopy = twinTrack(id = "graph", duration = 221)),
        ).isEqualTo("graph")
    }

    @Test
    fun `the carried length wins over a divergent file length`() {
        val seed = StationSeed.track(webTrack(duration = SEED_SECONDS))

        assertThat(seedDurationSeconds(seed, fileDurationSeconds = 312)).isEqualTo(SEED_SECONDS)
        assertThat(anchor(seed, fileDurationSeconds = 312, tagged = twinTrack(id = "tagged", duration = 220))).isEqualTo("tagged")
    }

    @Test
    fun `a seed without a carried length falls back to its file's length`() {
        val seed = StationSeed.track(webTrack(duration = 0))

        assertThat(seedDurationSeconds(seed, fileDurationSeconds = SEED_SECONDS)).isEqualTo(SEED_SECONDS)
        assertThat(seedDurationSeconds(seed, fileDurationSeconds = 0)).isEqualTo(0)
        assertThat(anchor(seed, fileDurationSeconds = SEED_SECONDS, tagged = twinTrack(id = "tagged", duration = 221)))
            .isEqualTo("tagged")
    }

    @Test
    fun `a file seed built from its track anchors from the length it carries`() {
        val seed = StationSeed.track(fileTrack(duration = SEED_SECONDS))

        assertThat(anchor(seed, tagged = twinTrack(id = "tagged", duration = 221))).isEqualTo("tagged")
        assertThat(anchor(seed, tagged = twinTrack(id = "tagged", duration = 312))).isNull()
    }

    /** The twin check as the station runs it: the seed's own strings and length. */
    private fun anchor(
        seed: StationSeed,
        fileDurationSeconds: Int = 0,
        tagged: MusicTrack?,
        graphCopy: MusicTrack? = null,
    ): String? =
        validatedStationTwin(
            seedTitle = seed.name,
            seedArtist = seed.artist,
            seedDurationSeconds = seedDurationSeconds(seed, fileDurationSeconds),
            tagged = tagged,
            graphCopy = graphCopy,
        )

    private fun webTrack(duration: Int): MusicTrack =
        MusicTrack(
            videoId = "soundcloud_221",
            title = TITLE,
            artist = ARTIST,
            thumbnailUrl = "",
            duration = duration,
        )

    private fun fileTrack(duration: Int): MusicTrack =
        MusicTrack(
            videoId = "local_42",
            title = TITLE,
            artist = ARTIST,
            thumbnailUrl = "",
            duration = duration,
        )

    private fun twinTrack(
        id: String,
        duration: Int,
    ): MusicTrack =
        MusicTrack(
            videoId = id,
            title = TITLE,
            artist = ARTIST,
            thumbnailUrl = "",
            duration = duration,
        )

    private companion object {
        const val TITLE = "Blinding Lights"
        const val ARTIST = "The Weeknd"

        /** 3:41, the seed's length; the mismatched twins above are 5:12. */
        const val SEED_SECONDS = 221
    }
}
