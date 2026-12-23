package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.QueuePersistence
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/** A queue holding the playing song twice resumes at the copy that was playing. */
class RestoredQueueCopyTest {
    private fun track(id: String) = MusicTrack(videoId = id, title = id, artist = "", thumbnailUrl = "", duration = 200)

    private fun saved(
        index: Int,
        trackId: String?,
    ) = QueuePersistence.QueueState(
        queue = listOf(track("a"), track("b"), track("a")),
        currentIndex = index,
        currentPosition = 30_000L,
        currentTrackId = trackId,
        shuffleEnabled = false,
        repeatMode = 0,
        savedAt = 0L,
    )

    @Test
    fun `the second copy playing resumes at the second copy`() {
        val restored = restoredMusicQueue(saved(index = 2, trackId = "a"))!!

        assertThat(restored.index).isEqualTo(2)
        assertThat(restored.track?.videoId).isEqualTo("a")
    }

    @Test
    fun `a stale place falls back to the song's first copy and the index follows it`() {
        val restored = restoredMusicQueue(saved(index = 1, trackId = "a"))!!

        assertThat(restored.index).isEqualTo(0)
        assertThat(restored.track?.videoId).isEqualTo("a")
    }
}
