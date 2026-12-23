package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

/** Forgotten favorites and Surprise me respect "Not interested", and count the plays Flow heard itself. */
class ForgottenFavoritesRestTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun brain(): MusicBrain =
        MusicBrain().apply {
            artistAffinity["UCfav"] = MusicAffinity(plays = 30, score = 0.95, lastPlayed = now - 30 * day, display = "Favourite")
            seenArtists.add("UCfav")
            trackMeta["old"] = MusicTrackMeta("Old favourite", "Favourite", "UCfav", "thumb")
            trackHistory["old"] =
                MusicTrackHistory(plays = 12, firstPlayedMs = now - 400 * day, lastPlayedMs = now - 90 * day, burstPlays = 6)
            trackPlays["old"] = (0 until 6).map { now - 90 * day - it * day }.sorted().toMutableList()
        }

    @Test
    fun `a song marked not interested stays off both until its rest ends`() {
        val brain = brain()
        brain.restedTracks["old"] = now + 20 * day

        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10)).isEmpty()
        assertThat(MusicBrainDiscovery.surprisePick(brain, now, emptySet(), Random(1))).isNull()

        brain.restedTracks["old"] = now - day
        assertThat(MusicBrainDiscovery.forgottenObsessions(brain, now, 10).map { it.trackId }).containsExactly("old")
    }

    @Test
    fun `plays Flow heard itself count when an import knew fewer`() {
        val brain = brain()
        brain.trackHistory["old"] =
            MusicTrackHistory(plays = 1, firstPlayedMs = now - 400 * day, lastPlayedMs = now - 400 * day, burstPlays = 1)

        val pick = MusicBrainDiscovery.forgottenObsessions(brain, now, 10).single()

        assertThat(pick.history.plays).isEqualTo(6)
        assertThat(pick.history.lastPlayedMs).isEqualTo(now - 90 * day)
    }
}
