package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.record.DetailSource
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.music.record.ResolvedValue
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import org.junit.Test

class TagWriteFieldsTest {
    private val id = "bBmsRbjO22s"

    @Test
    fun `a missing title is offered and ticked, a different known title is offered unticked`() {
        val fields =
            tagWriteFields(
                videoId = id,
                record = DetailValues(title = "staring contest", artist = "tomcbumpz", album = "Album"),
                inFile = DetailValues(title = id, artist = "Someone", album = "Album"),
                fileName = "$id.m4a",
            )
        val title = fields.single { it.field == DownloadTagField.TITLE }
        val artist = fields.single { it.field == DownloadTagField.ARTIST }
        val album = fields.single { it.field == DownloadTagField.ALBUM }
        assertThat(title.differs).isTrue()
        assertThat(title.preselected(lengthsDisagree = false)).isTrue()
        assertThat(artist.differs).isTrue()
        assertThat(artist.fileKnows).isTrue()
        assertThat(artist.preselected(lengthsDisagree = false)).isFalse()
        assertThat(album.differs).isFalse()
    }

    @Test
    fun `a guess from the file name and a length mismatch are never ticked for the viewer`() {
        val fields =
            tagWriteFields(
                videoId = id,
                record = DetailValues(),
                inFile = DetailValues(),
                fileName = "Some Artist - Some Title.m4a",
            )
        val title = fields.single { it.field == DownloadTagField.TITLE }
        assertThat(title.resolved).isEqualTo(ResolvedValue("Some Title", DetailSource.FILENAME))
        assertThat(title.preselected(lengthsDisagree = false)).isFalse()

        val fromRecord = tagWriteFields(id, DetailValues(title = "staring contest"), DetailValues(), "$id.m4a").first()
        assertThat(fromRecord.preselected(lengthsDisagree = false)).isTrue()
        assertThat(fromRecord.preselected(lengthsDisagree = true)).isFalse()
    }
}
