package io.github.aedev.flow.data.music.record

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test
import java.util.UUID

class TrackRecordsTest {
    @Test
    fun `a song shown without its artist waits for completion until it is named`() {
        val song = song(artist = "Yazida - Topic")
        TrackRecords.request(song)

        assertThat(TrackRecords.pending.value).contains(song.videoId)

        TrackRecords.write(TrackRecord.of(song.videoId, null, "Yazida", null, TrackConfidence.AUTHORITATIVE, 1L))

        assertThat(TrackRecords.pending.value).doesNotContain(song.videoId)
        TrackRecords.release(song.videoId)
    }

    @Test
    fun `leaving the screen cancels the wait`() {
        val song = song(title = "")
        TrackRecords.request(song)
        TrackRecords.request(song)

        TrackRecords.release(song.videoId)
        assertThat(TrackRecords.pending.value).contains(song.videoId)

        TrackRecords.release(song.videoId)
        assertThat(TrackRecords.pending.value).doesNotContain(song.videoId)
    }

    @Test
    fun `a settled song stops waiting and a file on the device never waits`() {
        val song = song(artist = "")
        TrackRecords.request(song)
        TrackRecords.settle(listOf(song.videoId))

        assertThat(TrackRecords.pending.value).doesNotContain(song.videoId)

        val file = song(id = LocalMediaIds.of(42L), artist = "")
        TrackRecords.request(file)

        assertThat(TrackRecords.pending.value).doesNotContain(file.videoId)
        assertThat(TrackRecords.current(file.videoId)?.settled).isTrue()
        TrackRecords.release(song.videoId)
    }

    @Test
    fun `one write is one emission every reader of the id sees`() {
        val song = song(artist = "Yazida - Topic")
        val before = TrackRecords.all.value

        TrackRecords.write(
            listOf(
                TrackRecord.of(song.videoId, null, "Yazida", null, TrackConfidence.AUTHORITATIVE, 1L),
                TrackRecord.of(song.videoId, null, null, 141, TrackConfidence.AUTHORITATIVE, 1L),
            ),
        )

        val after = TrackRecords.all.value
        assertThat(after).isNotSameInstanceAs(before)
        assertThat(song.factsWith(after[song.videoId]).state).isEqualTo(TrackRecordState.COMPLETE)
    }

    @Test
    fun `a write that changes nothing emits nothing`() {
        val song = song()
        TrackRecords.write(TrackRecord.of(song.videoId, "talk it out", "Yazida", 141, TrackConfidence.AUTHORITATIVE, 1L))
        val held = TrackRecords.all.value

        TrackRecords.write(TrackRecord.of(song.videoId, "talk it out", "Yazida", 141, TrackConfidence.LISTED, 2L))

        assertThat(TrackRecords.all.value).isSameInstanceAs(held)
    }

    private fun song(
        id: String = UUID.randomUUID().toString(),
        title: String = "talk it out",
        artist: String = "Yazida",
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 141)
}
