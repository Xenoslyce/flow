package io.github.aedev.flow.data.music.record

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.TrackConfidence.AUTHORITATIVE
import io.github.aedev.flow.data.music.record.TrackConfidence.CHANNEL
import io.github.aedev.flow.data.music.record.TrackConfidence.LISTED
import io.github.aedev.flow.innertube.models.MediaInfo
import io.github.aedev.flow.ui.components.shared.quickactions.recordFor
import org.junit.Test

class TrackRecordTest {
    private val id = "x98oRNQ8YAY"

    @Test
    fun `the observed song is partial while its artist is the Topic channel and complete once named`() {
        assertThat(trackRecordState(id, "talk it out", "Yazida - Topic", 141)).isEqualTo(TrackRecordState.PARTIAL)
        assertThat(trackRecordState(id, "talk it out", "Yazida", 141)).isEqualTo(TrackRecordState.COMPLETE)
    }

    @Test
    fun `null and empty both count as absent`() {
        listOf(null, "", "   ").forEach { blank ->
            assertThat(trackRecordState(id, blank, blank, null)).isEqualTo(TrackRecordState.UNKNOWN)
            assertThat(trackRecordState(id, blank, blank, 0)).isEqualTo(TrackRecordState.UNKNOWN)
            assertThat(trackRecordState(id, "talk it out", blank, 141)).isEqualTo(TrackRecordState.PARTIAL)
            assertThat(trackRecordState(id, blank, "Yazida", 141)).isEqualTo(TrackRecordState.PARTIAL)
        }
    }

    @Test
    fun `a title that is only the id counts as absent`() {
        assertThat(trackRecordState(id, id, null, null)).isEqualTo(TrackRecordState.UNKNOWN)
        assertThat(TrackRecord.of(id, id, null, null, LISTED, 0L).title).isNull()
    }

    @Test
    fun `a liked row with a thumbnail and nothing else is unknown, not partial`() {
        val like = track(title = "", artist = "", duration = 0)

        assertThat(like.factsWith(null).state).isEqualTo(TrackRecordState.UNKNOWN)
    }

    @Test
    fun `the observed song never shows the Topic channel in the artist slot at any state`() {
        val song = track(artist = "Yazida - Topic", duration = 0)
        val shown = mutableListOf<String?>()
        var record: TrackRecord? = null
        shown += song.factsWith(record).artist
        record = (record ?: TrackRecord(id)).merge(TrackRecord.of(id, "talk it out", "Yazida - Topic", 141, LISTED, 1L))
        shown += song.factsWith(record).artist
        record = record.merge(TrackRecord.of(id, "talk it out", "Yazida", 141, AUTHORITATIVE, 2L))
        shown += song.factsWith(record).artist
        record = record.merge(TrackRecord.of(id, "talk it out", "Yazida - Topic", 141, AUTHORITATIVE, 3L))
        shown += song.factsWith(record).artist

        assertThat(shown).containsExactly(null, null, "Yazida", "Yazida").inOrder()
        assertThat(song.factsWith(record).state).isEqualTo(TrackRecordState.COMPLETE)
    }

    @Test
    fun `an out of order pair keeps the stronger answer whichever arrives last`() {
        val authoritative = TrackRecord.of(id, "talk it out", "Yazida", 141, AUTHORITATIVE, 200L)
        val lateListed = TrackRecord.of(id, "talk it out (Lyrics)", "Lyric Channel", 140, LISTED, 100L)

        val merged = TrackRecord(id).merge(authoritative).merge(lateListed)

        assertThat(merged.title?.value).isEqualTo("talk it out")
        assertThat(merged.showableArtist).isEqualTo("Yazida")
        assertThat(merged.durationSeconds?.value).isEqualTo(141)
    }

    @Test
    fun `an older authoritative answer arriving late never replaces a newer one`() {
        val newer = TrackRecord.of(id, "talk it out", "Yazida", 141, AUTHORITATIVE, 200L)
        val older = TrackRecord.of(id, "talk it out (old)", "Yazida & Co", 140, AUTHORITATIVE, 100L)

        assertThat(TrackRecord(id).merge(newer).merge(older)).isEqualTo(TrackRecord(id).merge(newer))
        assertThat(TrackRecord(id).merge(older).merge(newer).showableArtist).isEqualTo("Yazida")
    }

    @Test
    fun `an equally sure value never replaces the one held`() {
        val first = TrackRecord.of(id, "talk it out", "Yazida", 141, LISTED, 100L)
        val second = TrackRecord.of(id, "Talk It Out", "Someone else", 150, LISTED, 200L)

        assertThat(TrackRecord(id).merge(first).merge(second)).isEqualTo(TrackRecord(id).merge(first))
    }

    @Test
    fun `a channel derived value cannot overwrite an authoritative one even from a strong source`() {
        val named = TrackRecord(id).merge(TrackRecord.of(id, null, "Yazida", null, AUTHORITATIVE, 100L))
        val topic = TrackRecord.of(id, null, "Yazida - Topic", null, AUTHORITATIVE, 200L)

        assertThat(topic.artist?.confidence).isEqualTo(CHANNEL)
        assertThat(named.merge(topic).showableArtist).isEqualTo("Yazida")
    }

    @Test
    fun `a merge that changes nothing returns the same record`() {
        val held = TrackRecord(id).merge(TrackRecord.of(id, "talk it out", "Yazida", 141, AUTHORITATIVE, 100L))

        assertThat(held.merge(TrackRecord.of(id, "talk it out", "Yazida", 141, LISTED, 300L))).isSameInstanceAs(held)
        assertThat(held.merge(TrackRecord.of(id, "talk it out", "Yazida", 141, AUTHORITATIVE, 300L))).isSameInstanceAs(held)
    }

    @Test
    fun `the same value from a surer source raises its confidence`() {
        val listed = TrackRecord(id).merge(TrackRecord.of(id, null, "Yazida", null, LISTED, 100L))

        val raised = listed.merge(TrackRecord.of(id, null, "Yazida", null, AUTHORITATIVE, 50L))

        assertThat(raised.artist?.confidence).isEqualTo(AUTHORITATIVE)
    }

    @Test
    fun `a song's own values fill only what its record lacks`() {
        val song = track(title = "talk it out", artist = "Yazida - Topic", duration = 141)
        val record = TrackRecord(id).merge(TrackRecord.of(id, null, "Yazida", null, AUTHORITATIVE, 100L))

        val facts = song.factsWith(record)

        assertThat(facts.title).isEqualTo("talk it out")
        assertThat(facts.artist).isEqualTo("Yazida")
        assertThat(facts.durationSeconds).isEqualTo(141)
        assertThat(facts.state).isEqualTo(TrackRecordState.COMPLETE)
    }

    @Test
    fun `a record left over from the last song is ignored, not merged`() {
        val last = TrackRecord.of("otherSong01", "Another song", "Someone", 200, AUTHORITATIVE, 100L)

        val facts = track(title = "talk it out", artist = "Yazida", duration = 141).factsWith(last)

        assertThat(facts.title).isEqualTo("talk it out")
        assertThat(facts.artist).isEqualTo("Yazida")
        assertThat(facts.durationSeconds).isEqualTo(141)
    }

    @Test
    fun `a settled record stays settled and shows what it has`() {
        val record = TrackRecord(id, settled = true)

        val facts = track(artist = "Yazida - Topic").factsWith(record)

        assertThat(facts.settled).isTrue()
        assertThat(facts.artist).isNull()
        assertThat(record.merge(TrackRecord.of(id, "talk it out", null, null, LISTED, 1L)).settled).isTrue()
    }

    @Test
    fun `the watch page names the artist only for the song's own Topic channel`() {
        val song = track(artist = "Yazida - Topic", channelId = "UCtopic")
        val own = MediaInfo(videoId = id, author = "Yazida", authorId = "UCtopic", durationSeconds = 141)
        val uploader = MediaInfo(videoId = id, author = "Lyric Channel", authorId = "UCother", durationSeconds = 141)

        assertThat(own.recordFor(song).showableArtist).isEqualTo("Yazida")
        assertThat(uploader.recordFor(song).artist).isNull()
        assertThat(uploader.recordFor(song).durationSeconds?.value).isEqualTo(141)
        assertThat(own.recordFor(track(artist = "Yazida", channelId = "UCtopic")).artist).isNull()
    }

    private fun track(
        title: String = "talk it out",
        artist: String = "Yazida",
        duration: Int = 141,
        channelId: String = "",
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = duration, channelId = channelId)
}
