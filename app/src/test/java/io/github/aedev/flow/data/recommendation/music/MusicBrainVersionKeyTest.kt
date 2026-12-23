package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Forgotten favorites fold remaster reissues of one song together and keep different songs and versions apart. */
class MusicBrainVersionKeyTest {
    private fun key(
        title: String,
        artist: String = "Queen",
    ) = MusicBrainDiscovery.versionKey(MusicTrackMeta(title, artist, "UCqueen", "thumb"))

    @Test
    fun `two remastered uploads by one artist stay two songs`() {
        assertThat(key("Queen - Bohemian Rhapsody - Remastered 2011"))
            .isNotEqualTo(key("Queen - Don't Stop Me Now - Remastered 2011"))
    }

    @Test
    fun `a remastered upload still folds into its song`() {
        assertThat(key("Queen - Bohemian Rhapsody - Remastered 2011")).isEqualTo(key("Bohemian Rhapsody"))
        assertThat(key("Bohemian Rhapsody (2011 Remaster)")).isEqualTo(key("Bohemian Rhapsody"))
    }

    @Test
    fun `a live remaster and a remix credited to a band named Clean stay their own versions`() {
        assertThat(key("Somebody to Love - Live at Wembley / 2011 Remaster")).isNotEqualTo(key("Somebody to Love"))
        assertThat(key("Rather Be (Clean Bandit Remix)", "Jess Glynne")).isNotEqualTo(key("Rather Be", "Jess Glynne"))
    }
}
