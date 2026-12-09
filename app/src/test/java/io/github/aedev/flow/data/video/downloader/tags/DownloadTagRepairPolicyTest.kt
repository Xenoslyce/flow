package io.github.aedev.flow.data.video.downloader.tags

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadTagRepairPolicyTest {
    private val stored =
        DownloadTags(
            kind = DownloadKind.MUSIC,
            videoId = "song",
            title = "Stored title",
            artists = listOf("Stored artist"),
            album = "Stored album",
            albumArtist = "Stored album artist",
            trackNumber = 4,
            trackTotal = 9,
            discNumber = 2,
            genre = "Pop",
            releaseDate = "1999",
        )

    @Test
    fun `missing tags are repaired from stored metadata`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = stored,
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "04 - Track.m4a",
            )!!

        assertThat(plan.writes[DownloadTagField.TITLE]).isEqualTo("Stored title")
        assertThat(plan.writes[DownloadTagField.ARTIST]).isEqualTo("Stored artist")
        assertThat(plan.writes[DownloadTagField.ALBUM]).isEqualTo("Stored album")
        assertThat(plan.writes[DownloadTagField.DISC_NUMBER]).isEqualTo("2")
        assertThat(plan.writes[DownloadTagField.GENRE]).isEqualTo("Pop")
        assertThat(plan.sources[DownloadTagField.TITLE]).isEqualTo(DownloadTagRepairSource.STORED)
        assertThat(plan.conflicts).isEmpty()
    }

    @Test
    fun `existing embedded title artist and album are never overwritten`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = stored,
                embedded = EmbeddedTags(null, "Embedded title", "Embedded artist", "Embedded album", null),
                fileName = "File artist - File title.m4a",
            )!!

        assertThat(plan.writes.keys).containsNoneOf(DownloadTagField.TITLE, DownloadTagField.ARTIST, DownloadTagField.ALBUM)
        assertThat(plan.conflicts)
            .containsAtLeast(DownloadTagField.TITLE, DownloadTagField.ARTIST, DownloadTagField.ALBUM)
    }

    @Test
    fun `filename Artist - Title fills a missing artist and title`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = null,
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "Some Artist - Some Title.m4a",
            )!!

        assertThat(plan.writes[DownloadTagField.TITLE]).isEqualTo("Some Title")
        assertThat(plan.writes[DownloadTagField.ARTIST]).isEqualTo("Some Artist")
        assertThat(plan.sources[DownloadTagField.TITLE]).isEqualTo(DownloadTagRepairSource.FILENAME)
    }

    @Test
    fun `a file without a download record is never a repair candidate`() {
        assertThat(
            planDownloadTagRepair(
                videoId = "other",
                filePath = "/music/user.m4a",
                hasDownloadRecord = false,
                stored = stored,
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "Artist - Title.m4a",
            ),
        ).isNull()
    }

    @Test
    fun `a filename without a separator is not used as album or artist`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = null,
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "Just A Name.m4a",
            )!!

        assertThat(plan.writes).isEmpty()
        assertThat(plan.needsNetwork).isTrue()
    }

    @Test
    fun `stored values win over filename parsing`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = stored.copy(title = "Stored", artists = listOf("Stored artist")),
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "File artist - File title.m4a",
            )!!

        assertThat(plan.writes[DownloadTagField.TITLE]).isEqualTo("Stored")
        assertThat(plan.writes[DownloadTagField.ARTIST]).isEqualTo("Stored artist")
        assertThat(plan.sources[DownloadTagField.TITLE]).isEqualTo(DownloadTagRepairSource.STORED)
    }

    @Test
    fun `a title that is only the id is replaced by the stored title`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/song.m4a",
                hasDownloadRecord = true,
                stored = stored,
                embedded = EmbeddedTags(null, "song", "Embedded artist", null, null),
                fileName = "song.m4a",
            )!!

        assertThat(plan.writes[DownloadTagField.TITLE]).isEqualTo("Stored title")
        assertThat(plan.writes).doesNotContainKey(DownloadTagField.ARTIST)
        assertThat(plan.conflicts).contains(DownloadTagField.ARTIST)
    }

    @Test
    fun `an artist that is a Topic channel's name is replaced`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = stored.copy(artists = emptyList(), channelName = "Yazida - Topic"),
                embedded = EmbeddedTags(null, "Embedded title", "Yazida - Topic", null, null),
                fileName = "a.m4a",
            )!!

        assertThat(plan.writes[DownloadTagField.ARTIST]).isEqualTo("Yazida")
    }

    @Test
    fun `a matching stored value is not a conflict`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = stored,
                embedded = EmbeddedTags(null, "Stored title", "Stored artist", "Stored album", null),
                fileName = "a.m4a",
            )!!

        assertThat(plan.conflicts).containsNoneOf(DownloadTagField.TITLE, DownloadTagField.ARTIST, DownloadTagField.ALBUM)
    }

    @Test
    fun `an album track's number is never written as its artist`() {
        val plan =
            planDownloadTagRepair(
                videoId = "song",
                filePath = "/music/a.m4a",
                hasDownloadRecord = true,
                stored = null,
                embedded = EmbeddedTags(null, null, null, null, null),
                fileName = "04 - Track.m4a",
            )!!

        assertThat(plan.writes).doesNotContainKey(DownloadTagField.ARTIST)
        assertThat(plan.writes[DownloadTagField.TITLE]).isEqualTo("Track")
        assertThat(plan.sources[DownloadTagField.TITLE]).isEqualTo(DownloadTagRepairSource.FILENAME)
    }
}
