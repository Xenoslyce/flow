package io.github.aedev.flow.data.video.downloader.work

import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.entity.DownloadEntity
import io.github.aedev.flow.data.local.entity.DownloadFileType
import io.github.aedev.flow.data.local.entity.DownloadItemEntity
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.local.entity.DownloadWithItems
import io.github.aedev.flow.data.music.record.TrackConfidence
import io.github.aedev.flow.data.music.record.TrackDetailsLookup
import io.github.aedev.flow.data.music.record.TrackRecord
import io.github.aedev.flow.data.music.record.TrackValue
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import org.junit.Test

class DownloadRepairPlanTest {
    private fun like(
        id: String,
        title: String,
    ) = LikedVideoInfo(id, title, "", "", likedAt = 1L, isMusic = true)

    private fun entity(
        id: String,
        title: String,
        duration: Long = 0L,
    ) = DownloadEntity(videoId = id, title = title, uploader = "Artist", duration = duration)

    private fun row(
        duration: Long = 0L,
        audio: Boolean = true,
        totalBytes: Long = 0L,
    ) = DownloadWithItems(
        download = entity("abc", "Song", duration),
        items =
            listOf(
                DownloadItemEntity(
                    videoId = "abc",
                    fileType = if (audio) DownloadFileType.AUDIO else DownloadFileType.VIDEO,
                    fileName = "Song.m4a",
                    filePath = "/storage/emulated/0/Music/Flow/Song.m4a",
                    totalBytes = totalBytes,
                    status = DownloadItemStatus.COMPLETED,
                ),
            ),
    )

    @Test
    fun `untitled likes are filled from their download row or a record this session holds, for free`() {
        val likes = listOf(like("a", "Unknown Title"), like("b", "b"), like("c", "Song C"), like("d", ""))
        val rows = mapOf("a" to entity("a", "Real A", duration = 200), "c" to entity("c", "Row C"))
        val records = mapOf("b" to TrackRecord("b", title = TrackValue("Real B", TrackConfidence.AUTHORITATIVE, 1L)))

        val filled = likesFilledFromRows(likes, rows, records)

        assertThat(filled.map { it.videoId to it.title }).containsExactly("a" to "Real A", "b" to "Real B").inOrder()
        assertThat(filled.first().durationSeconds).isEqualTo(200)
    }

    @Test
    fun `only ids with no title anywhere are looked up, each once`() {
        val likes = listOf(like("a", "Unknown Title"), like("b", "Song B"), like("c", "c"))
        val rows = listOf(entity("c", "c"), entity("d", "Unknown Title"), entity("e", "Song E"), entity("recovered_1", "recovered_1"))

        assertThat(idsToLookUp(likes, rows, filled = setOf("a"))).containsExactly("c", "d").inOrder()
    }

    @Test
    fun `a file is Flow's only with a record, its mark, or as audio whose comment names a video`() {
        fun file(
            name: String,
            record: Boolean = false,
            marker: Boolean = false,
            id: String? = null,
        ) = FoundRepairFile("/storage/emulated/0/Music/Flow/$name", name, record, marker, id)

        assertThat(file("a.mp4", record = true).isOwned).isTrue()
        assertThat(file("a.mp4", marker = true).isOwned).isTrue()
        assertThat(file("a.m4a", id = "abc").isOwned).isTrue()
        assertThat(file("a.mp4", id = "abc").isOwned).isFalse()
        assertThat(file("a.m4a").isOwned).isFalse()
    }

    @Test
    fun `the redownload estimate takes the recorded size, else the length at a typical bitrate`() {
        assertThat(redownloadBytesOf(row(totalBytes = 5_000_000))).isEqualTo(5_000_000L)
        assertThat(redownloadBytesOf(row(duration = 100, audio = true))).isEqualTo(1_600_000L)
        assertThat(redownloadBytesOf(row(duration = 100, audio = false))).isEqualTo(25_000_000L)
        assertThat(redownloadSecondsFor(0)).isEqualTo(0L)
        assertThat(redownloadSecondsFor(1)).isEqualTo(1L)
        assertThat(redownloadSecondsFor(2_500_000)).isEqualTo(3L)
    }

    @Test
    fun `the lookup is counted at its worst before it runs`() {
        assertThat(TrackDetailsLookup.requestsFor(0)).isEqualTo(0)
        assertThat(TrackDetailsLookup.requestsFor(1)).isEqualTo(TrackDetailsLookup.REQUESTS_PER_CALL)
        assertThat(TrackDetailsLookup.requestsFor(20)).isEqualTo(TrackDetailsLookup.REQUESTS_PER_CALL)
        assertThat(TrackDetailsLookup.requestsFor(21)).isEqualTo(2 * TrackDetailsLookup.REQUESTS_PER_CALL)
    }

    @Test
    fun `the finished list puts failures first and reads back`() {
        val files = listOf(RepairFileResult("a.m4a", TagWriteOutcome.TAGGED), RepairFileResult("b|c.m4a", TagWriteOutcome.FAILED))

        val lines = DownloadTagRepairWorker.fileLines(files)

        assertThat(lines.toList()).containsExactly("FAILED|b|c.m4a", "TAGGED|a.m4a").inOrder()
        assertThat(DownloadTagRepairWorker.filesOf(workDataOf(DownloadTagRepairWorker.KEY_FILES to lines)))
            .containsExactly(files[1], files[0])
            .inOrder()
    }
}
