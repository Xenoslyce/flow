package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** #65: a dormant favourite whose play ring was pruned keeps its name, so Forgotten obsessions can still show it. */
class ForgottenObsessionNameTest {
    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    @Test
    fun `a history-only favourite survives prune and a save and load`() {
        val brain = MusicBrain()
        brain.trackHistory["old"] =
            MusicTrackHistory(plays = 12, firstPlayedMs = now - 400 * day, lastPlayedMs = now - 90 * day, burstPlays = 8)
        brain.trackMeta["old"] = MusicTrackMeta(title = "Old Gem", artist = "Fav", artistKey = "UCfav", thumbnail = "")

        MusicBrainLearn.prune(brain)
        val reloaded = brain.toSerializable().toMusicBrain()

        assertThat(brain.trackMeta).doesNotContainKey("old")
        val picks = MusicBrainDiscovery.forgottenObsessions(reloaded, now, 10)
        assertThat(picks.map { it.trackId }).containsExactly("old")
        assertThat(reloaded.historyMeta.getValue("old").title).isEqualTo("Old Gem")
    }
}
