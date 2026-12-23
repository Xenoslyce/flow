package io.github.aedev.flow.data.recommendation.music.graph

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The recording chooser tells one recording of a song from another by its note, length and first release. */
class RecordingCandidateDetailTest {
    @Test
    fun `detail carries the note, length, first release and year`() {
        val body =
            """
            {"recordings":[
              {"id":"11111111-1111-1111-1111-111111111111","score":100,"title":"Song","length":201500,
               "disambiguation":"live","first-release-date":"2019-05-03",
               "artist-credit":[{"name":"Artist"}],"releases":[{"title":"Live at Home"}]},
              {"id":"22222222-2222-2222-2222-222222222222","score":90,"title":"Song",
               "artist-credit":[{"name":"Artist"}]}
            ]}
            """.trimIndent()

        val found = MusicBrainzRecordingSearchParser.parse(body)

        assertThat(found.map { it.detail }).containsExactly("live · 3:21 · Live at Home · 2019", "").inOrder()
    }
}
