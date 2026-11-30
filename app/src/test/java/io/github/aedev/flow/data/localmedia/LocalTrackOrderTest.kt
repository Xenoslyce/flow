package io.github.aedev.flow.data.localmedia

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalTrackOrderTest {
    private fun song(
        fileName: String,
        title: String = fileName,
    ) = LocalMediaItem(
        id = fileName.hashCode().toLong(),
        isVideo = false,
        contentUri = "",
        title = title,
        fileName = fileName,
        durationMs = 1L,
        sizeBytes = 1L,
        dateAddedMs = 0L,
    )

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
