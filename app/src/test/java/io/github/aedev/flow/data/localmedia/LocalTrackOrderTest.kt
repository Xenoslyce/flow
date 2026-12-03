package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalTrackOrderTest {
    private fun song(
        fileName: String,
        title: String = fileName,
        track: Int = 0,
        path: String = "Music/Album/",
    ) = LocalMediaItem(
        id = fileName.hashCode().toLong(),
        isVideo = false,
        contentUri = "",
        title = title,
        fileName = fileName,
        durationMs = 1L,
        sizeBytes = 1L,
        dateAddedMs = 0L,
        path = path,
        track = track,
    )

    @Test
    fun `tagged tracks play by disc and number, then untagged files by name`() {
        val songs =
            listOf(
                song("b.flac"),
                song("z.flac", track = 2001),
                song("y.flac", track = 1010),
                song("a.flac"),
                song("x.flac", track = 1002),
            )

        val sorted = songs.sortedWith(LocalTrackOrder.byTrack).map { it.fileName }

        assertThat(sorted).containsExactly("x.flac", "y.flac", "z.flac", "a.flac", "b.flac").inOrder()
    }

    @Test
    fun `track order keeps each folder together`() {
        val songs =
            listOf(
                song("1.flac", track = 1, path = "Music/B/"),
                song("2.flac", track = 2, path = "Music/A/"),
                song("1.flac", track = 1, path = "Music/A/"),
            )

        val sorted = songs.sortedWith(LocalTrackOrder.byTrack).map { it.path + it.fileName }

        assertThat(sorted).containsExactly("Music/A/1.flac", "Music/A/2.flac", "Music/B/1.flac").inOrder()
    }

    @Test
    fun `numbers in file names sort as numbers`() {
        val names = listOf("10 Ten.flac", "2 Two.flac", "1 One.flac", "02b Bonus.flac")
        val sorted = names.map(::song).sortedWith(LocalTrackOrder.byFileName).map { it.fileName }
        assertThat(sorted).containsExactly("1 One.flac", "2 Two.flac", "02b Bonus.flac", "10 Ten.flac").inOrder()
    }

    @Test
    fun `case is ignored and disc prefixes order discs first`() {
        val names = listOf("2-01 b.mp3", "1-10 j.mp3", "1-02 B.mp3", "1-02 a.mp3")
        val sorted = names.map(::song).sortedWith(LocalTrackOrder.byFileName).map { it.fileName }
        assertThat(sorted).containsExactly("1-02 a.mp3", "1-02 B.mp3", "1-10 j.mp3", "2-01 b.mp3").inOrder()
    }

    @Test
    fun `zero padding ties are settled so the order is stable`() {
        assertThat(LocalTrackOrder.compareNatural("07 x", "7 x")).isNotEqualTo(0)
        assertThat(LocalTrackOrder.compareNatural("track", "track 2")).isLessThan(0)
        assertThat(LocalTrackOrder.compareNatural("99999999999999999999 a", "100000000000000000000 a")).isLessThan(0)
    }

    @Test
    fun `a file with no name sorts by its title`() {
        val sorted =
            listOf(song(fileName = "", title = "b"), song(fileName = "", title = "a"))
                .sortedWith(LocalTrackOrder.byFileName)
                .map { it.title }
        assertThat(sorted).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `opened files count as audio by their type`() {
        assertThat(OpenedAudioFile.isAudioType("audio/flac")).isTrue()
        assertThat(OpenedAudioFile.isAudioType("Audio/MPEG")).isTrue()
        assertThat(OpenedAudioFile.isAudioType("application/ogg")).isTrue()
        assertThat(OpenedAudioFile.isAudioType("video/mp4")).isFalse()
        assertThat(OpenedAudioFile.isAudioType("application/json")).isFalse()
    }
}
