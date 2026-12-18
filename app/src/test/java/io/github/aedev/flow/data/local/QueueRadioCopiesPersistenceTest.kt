package io.github.aedev.flow.data.local

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class QueueRadioCopiesPersistenceTest {
    private val gson = Gson()

    private fun track(
        id: String,
        duration: Int = 240,
    ) = MusicTrack(videoId = id, title = "Song $id", artist = "Artist $id", thumbnailUrl = "", duration = duration)

    @Test
    fun `copy-switch state survives a save and a restore`() {
        val copies =
            mapOf(
                "yt1" to QueuePersistence.SavedRadioCopy(track("soundcloud_1"), "FILES", "SOUNDCLOUD", "RELATED"),
                "vid1" to QueuePersistence.SavedRadioCopy(track("mus1"), null, "YOUTUBE_VIDEO", "UP_NEXT"),
            )

        val restored = decodeRadioCopiesJson(gson, encodeRadioCopiesJson(gson, copies))

        assertThat(restored.keys).containsExactly("yt1", "vid1")
        val played = restored.getValue("yt1")
        assertThat(played.original?.videoId).isEqualTo("soundcloud_1")
        assertThat(played.original?.title).isEqualTo("Song soundcloud_1")
        assertThat(played.original?.artist).isEqualTo("Artist soundcloud_1")
        assertThat(played.original?.duration).isEqualTo(240)
        assertThat(played.playedFrom).isEqualTo("FILES")
        assertThat(played.lane).isEqualTo("SOUNDCLOUD")
        assertThat(played.signal).isEqualTo("RELATED")
        // Switched back to the upload itself: no lane played from, the copy is kept instead.
        val back = restored.getValue("vid1")
        assertThat(back.original?.videoId).isEqualTo("mus1")
        assertThat(back.playedFrom).isNull()
    }

    @Test
    fun `a save from before copy-switch state restores with none, no crash`() {
        assertThat(decodeRadioCopiesJson(gson, null)).isEmpty()
        assertThat(decodeRadioCopiesJson(gson, "")).isEmpty()
        assertThat(decodeRadioCopiesJson(gson, "{}")).isEmpty()
        assertThat(decodeRadioCopiesJson(gson, "{not json")).isEmpty()
    }

    @Test
    fun `a switch alone rewrites the queue, a moved position does not`() {
        val queue = listOf(track("a"), track("b"))
        val saved = QueuePersistence.SavedState(queue, 0, 0L, "a", false, 0, emptyList())
        val copies = mapOf("b" to QueuePersistence.SavedRadioCopy(track("soundcloud_1"), "FILES"))

        assertThat(queueWrite(saved, saved.copy(position = 30_000L))).isEqualTo(QueueWrite.SPOT)
        assertThat(queueWrite(saved, saved.copy(radioCopies = copies))).isEqualTo(QueueWrite.ALL)
        assertThat(queueWrite(saved.copy(radioCopies = copies), saved.copy(position = 30_000L, radioCopies = copies)))
            .isEqualTo(QueueWrite.SPOT)
    }
}
