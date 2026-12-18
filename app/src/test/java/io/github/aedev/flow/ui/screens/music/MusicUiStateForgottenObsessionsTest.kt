package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.ForgottenObsessionTrack
import io.github.aedev.flow.data.recommendation.music.MusicTrackHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicUiStateForgottenObsessionsTest {
    @Test
    fun `hidden artists and duplicate ids are removed from forgotten obsessions`() {
        val good = ForgottenObsessionTrack(track("good"), MusicTrackHistory(plays = 8))
        val bad = ForgottenObsessionTrack(track("bad", artist = "Bad Artist"), MusicTrackHistory(plays = 8))
        val duplicate = ForgottenObsessionTrack(track("good"), MusicTrackHistory(plays = 5))
        val state = MusicUiState(forgottenObsessionTracks = listOf(bad, good, duplicate))

        val filtered = state.withHiddenArtists(setOf("bad artist")).withUniqueLazyContent()

        assertEquals(listOf("good"), filtered.forgottenObsessionTracks.map { it.track.videoId })
        assertEquals(
            8,
            filtered.forgottenObsessionTracks
                .single()
                .history.plays,
        )
    }

    private fun track(
        id: String,
        artist: String = "Artist",
    ) = MusicTrack(
        videoId = id,
        title = id,
        artist = artist,
        thumbnailUrl = "thumbnail",
        duration = 60,
    )
}
