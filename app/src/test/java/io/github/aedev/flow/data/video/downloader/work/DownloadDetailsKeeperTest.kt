package io.github.aedev.flow.data.video.downloader.work

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.DownloadEntity
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.video.downloader.request.StoredArtist
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import org.junit.Test

class DownloadDetailsKeeperTest {
    private val id = "bBmsRbjO22s"
    private val learned = DetailValues(title = "staring contest", artist = "tomcbumpz", durationSeconds = 151)

    private fun row(
        title: String = id,
        uploader: String = "",
        artists: List<String> = emptyList(),
        duration: Long = 0L,
    ) = DownloadEntity(
        videoId = id,
        title = title,
        uploader = uploader,
        duration = duration,
        createdAt = 1L,
        kind = DownloadKind.MUSIC,
        artistsJson = artists.takeIf { it.isNotEmpty() }?.let { names -> StoredArtist.encode(names.map { StoredArtist(it) }) },
    )

    @Test
    fun `a row that knows nothing takes what was learned`() {
        val kept = row().keeping(learned)!!
        assertThat(kept.title).isEqualTo("staring contest")
        assertThat(kept.uploader).isEqualTo("tomcbumpz")
        assertThat(kept.duration).isEqualTo(151L)
        assertThat(kept.detailValues()).isEqualTo(DetailValues("staring contest", "tomcbumpz", null, 151))
    }

    @Test
    fun `a value the row knows is never replaced`() {
        val known = row(title = "My title", uploader = "My artist", duration = 150L)
        assertThat(known.keeping(learned)).isNull()
    }

    @Test
    fun `a channel name standing in for the artist is the record's artist without its Topic suffix`() {
        val topic = row(title = "talk it out", uploader = "Yazida - Topic", duration = 6L)
        assertThat(topic.shownArtist()).isEqualTo("Yazida")
        assertThat(topic.keeping(DetailValues(artist = "Someone else"))).isNull()
    }

    @Test
    fun `a credited artist that is a Topic channel's name is replaced in the credits too`() {
        val kept = row(title = "t", artists = listOf("Yazida - Topic"), duration = 6L).keeping(DetailValues(artist = "Yazida"))!!
        assertThat(kept.shownArtist()).isEqualTo("Yazida")
        assertThat(StoredArtist.decode(kept.artistsJson).map { it.name }).containsExactly("Yazida")
    }

    @Test
    fun `nothing new changes nothing`() {
        assertThat(row().keeping(DetailValues())).isNull()
        assertThat(row().keeping(DetailValues(title = id, artist = "X - Topic", durationSeconds = 0))).isNull()
    }
}
