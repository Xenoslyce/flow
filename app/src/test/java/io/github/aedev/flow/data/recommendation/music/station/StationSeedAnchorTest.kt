package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class StationSeedAnchorTest {
    @Test
    fun `a tagged twin at a different length is rejected and a matching graph copy anchors instead`() {
        val tagged = anchorTrack(id = "tagged", duration = 312)
        val graphCopy = anchorTrack(id = "graph", duration = 218)

        val twin =
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = graphCopy,
            )

        assertThat(twin).isEqualTo("graph")
    }

    @Test
    fun `a tagged twin at a different length with no matching graph copy anchors nothing`() {
        val tagged = anchorTrack(id = "tagged", duration = 312)
        val graphCopy = anchorTrack(id = "graph", duration = 312)

        assertThat(
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = graphCopy,
            ),
        ).isNull()
        assertThat(
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = null,
            ),
        ).isNull()
    }

    @Test
    fun `a tagged twin matching the seed's song and length anchors the station`() {
        val tagged = anchorTrack(id = "tagged", duration = 220)
        val graphCopy = anchorTrack(id = "graph", duration = 221)

        val twin =
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = graphCopy,
            )

        assertThat(twin).isEqualTo("tagged")
    }

    @Test
    fun `an unknown seed length validates no twin however the strings match`() {
        val tagged = anchorTrack(id = "tagged", duration = 221)
        val graphCopy = anchorTrack(id = "graph", duration = 221)

        val twin =
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = 0,
                tagged = tagged,
                graphCopy = graphCopy,
            )

        assertThat(twin).isNull()
    }

    @Test
    fun `an unknown tagged length rejects the tagged twin but not a matching graph copy`() {
        val tagged = anchorTrack(id = "tagged", duration = 0)
        val graphCopy = anchorTrack(id = "graph", duration = 221)

        val twin =
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = graphCopy,
            )

        assertThat(twin).isEqualTo("graph")
    }

    @Test
    fun `a twin naming a different song is rejected even at the seed's length`() {
        val tagged = anchorTrack(id = "tagged", title = "Other Song", duration = SEED_SECONDS)

        assertThat(seedTwinMatches(TITLE, ARTIST, SEED_SECONDS, tagged)).isFalse()
        assertThat(
            validatedStationTwin(
                seedTitle = TITLE,
                seedArtist = ARTIST,
                seedDurationSeconds = SEED_SECONDS,
                tagged = tagged,
                graphCopy = null,
            ),
        ).isNull()
        assertThat(seedTwinMatches(TITLE, ARTIST, SEED_SECONDS, null)).isFalse()
    }

    @Test
    fun `lengths within the slack count as one recording and beyond it do not`() {
        assertThat(seedTwinMatches(TITLE, ARTIST, 200, anchorTrack(id = "near", duration = 220))).isTrue()
        assertThat(seedTwinMatches(TITLE, ARTIST, 200, anchorTrack(id = "far", duration = 230))).isFalse()
    }

    private fun anchorTrack(
        id: String,
        title: String = TITLE,
        duration: Int,
    ): MusicTrack =
        MusicTrack(
            videoId = id,
            title = title,
            artist = ARTIST,
            thumbnailUrl = "",
            duration = duration,
        )

    private companion object {
        const val TITLE = "Blinding Lights"
        const val ARTIST = "The Weeknd"

        /** 3:41, the seed file's length in the mismatch cases above. */
        const val SEED_SECONDS = 221
    }
}
