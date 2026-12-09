package io.github.aedev.flow.data.music.record

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrackDetailsTest {
    private val id = "bBmsRbjO22s"
    private val record = DetailValues(title = "staring contest", artist = "tomcbumpz", album = "Record album", durationSeconds = 180)
    private val inFile = DetailValues(title = "File title", artist = "File artist", album = "File album", durationSeconds = 181)

    @Test
    fun `the record comes first, then the file, then the file name`() {
        val fromRecord = resolveDetails(id, record, inFile, "Name artist - Name title.m4a")
        assertThat(fromRecord.title).isEqualTo(ResolvedValue("staring contest", DetailSource.RECORD))
        assertThat(fromRecord.artist.source).isEqualTo(DetailSource.RECORD)

        val fromFile = resolveDetails(id, DetailValues(), inFile, "Name artist - Name title.m4a")
        assertThat(fromFile.title).isEqualTo(ResolvedValue("File title", DetailSource.EMBEDDED))
        assertThat(fromFile.album).isEqualTo(ResolvedValue("File album", DetailSource.EMBEDDED))

        val fromName = resolveDetails(id, DetailValues(), DetailValues(), "Name artist - Name title.m4a")
        assertThat(fromName.title).isEqualTo(ResolvedValue("Name title", DetailSource.FILENAME))
        assertThat(fromName.artist).isEqualTo(ResolvedValue("Name artist", DetailSource.FILENAME))
        assertThat(fromName.title.isDerived).isTrue()

        val nothing = resolveDetails(id, null, null, null)
        assertThat(nothing.title).isEqualTo(ResolvedValue<String>(null, DetailSource.NONE))
    }

    @Test
    fun `a title that is only the id is no title at any level`() {
        val resolved =
            resolveDetails(
                id,
                record = DetailValues(title = id),
                embedded = DetailValues(title = id),
                fileName = "$id.m4a",
            )
        assertThat(resolved.title.value).isNull()
        assertThat(resolved.title.source).isEqualTo(DetailSource.NONE)
    }

    @Test
    fun `a record title that is only the id falls through to the file`() {
        val resolved = resolveDetails(id, DetailValues(title = id, artist = "tomcbumpz"), inFile, null)
        assertThat(resolved.title).isEqualTo(ResolvedValue("File title", DetailSource.EMBEDDED))
        assertThat(resolved.artist).isEqualTo(ResolvedValue("tomcbumpz", DetailSource.RECORD))
    }

    @Test
    fun `a Topic channel's name is never the artist`() {
        val resolved =
            resolveDetails(
                id,
                record = DetailValues(artist = "Yazida - Topic"),
                embedded = DetailValues(artist = "Yazida"),
                fileName = null,
            )
        assertThat(resolved.artist).isEqualTo(ResolvedValue("Yazida", DetailSource.EMBEDDED))
    }

    @Test
    fun `blank values count as absent`() {
        val resolved = resolveDetails(id, DetailValues(title = "  ", artist = "", album = " ", durationSeconds = 0), inFile, null)
        assertThat(resolved.title.source).isEqualTo(DetailSource.EMBEDDED)
        assertThat(resolved.artist.source).isEqualTo(DetailSource.EMBEDDED)
        assertThat(resolved.album.source).isEqualTo(DetailSource.EMBEDDED)
        assertThat(resolved.durationSeconds).isEqualTo(ResolvedValue(181, DetailSource.EMBEDDED))
    }

    @Test
    fun `the file name never gives an album or a length`() {
        val resolved = resolveDetails(id, null, null, "03 - Some Artist - Some Title.m4a")
        assertThat(resolved.album.source).isEqualTo(DetailSource.NONE)
        assertThat(resolved.durationSeconds.source).isEqualTo(DetailSource.NONE)
        assertThat(resolved.title.value).isEqualTo("Some Title")
        assertThat(resolved.artist.value).isEqualTo("Some Artist")
    }

    @Test
    fun `an album track's number is not read as its artist`() {
        assertThat(fileNameDetails("04 - Track.m4a", id)).isEqualTo(DetailValues(title = "Track"))
    }

    @Test
    fun `a bare file name says nothing`() {
        assertThat(fileNameDetails("Just A Name.m4a", id)).isEqualTo(DetailValues())
        assertThat(fileNameDetails("$id.m4a", id)).isEqualTo(DetailValues())
        assertThat(fileNameDetails("/music/folder/Artist - Title.opus", id)).isEqualTo(DetailValues(title = "Title", artist = "Artist"))
    }

    @Test
    fun `lengths disagree past one second only`() {
        assertThat(durationsDisagree(fileMs = 181_000, recordSeconds = 180)).isFalse()
        assertThat(durationsDisagree(fileMs = 181_001, recordSeconds = 180)).isTrue()
        assertThat(durationsDisagree(fileMs = 178_999, recordSeconds = 180)).isTrue()
        assertThat(durationsDisagree(fileMs = null, recordSeconds = 180)).isFalse()
        assertThat(durationsDisagree(fileMs = 181_500, recordSeconds = 0)).isFalse()
    }
}
