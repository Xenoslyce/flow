package io.github.aedev.flow.ui.components.music.sheet

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SongFileActionVisibilityTest {
    private fun bundle(
        folderName: String = "Music",
        findCover: Boolean = true,
    ) = SongFileActions(
        folderName = folderName,
        onHideFolder = {},
        onDelete = {},
        onFindCover = if (findCover) ({}) else null,
    )

    @Test
    fun `a device file with a bundle shows every file row`() {
        val visibility = songFileActionVisibility(isLocal = true, bundle = bundle())

        assertThat(visibility.findCover).isTrue()
        assertThat(visibility.hideFolder).isTrue()
        assertThat(visibility.delete).isTrue()
        assertThat(visibility.any).isTrue()
    }

    @Test
    fun `a blank folder hides only the hide-folder row`() {
        val visibility = songFileActionVisibility(isLocal = true, bundle = bundle(folderName = ""))

        assertThat(visibility.findCover).isTrue()
        assertThat(visibility.hideFolder).isFalse()
        assertThat(visibility.delete).isTrue()
        assertThat(visibility.any).isTrue()
    }

    @Test
    fun `a bundle without cover search hides only the find-cover row`() {
        // A video file's bundle carries no cover search, as its file menu shows none.
        val visibility = songFileActionVisibility(isLocal = true, bundle = bundle(findCover = false))

        assertThat(visibility.findCover).isFalse()
        assertThat(visibility.hideFolder).isTrue()
        assertThat(visibility.delete).isTrue()
        assertThat(visibility.any).isTrue()
    }

    @Test
    fun `a song that is not a device file shows no file rows`() {
        val visibility = songFileActionVisibility(isLocal = false, bundle = bundle())

        assertThat(visibility.findCover).isFalse()
        assertThat(visibility.hideFolder).isFalse()
        assertThat(visibility.delete).isFalse()
        assertThat(visibility.any).isFalse()
    }

    @Test
    fun `a device file without a bundle shows no file rows`() {
        val visibility = songFileActionVisibility(isLocal = true, bundle = null)

        assertThat(visibility.findCover).isFalse()
        assertThat(visibility.hideFolder).isFalse()
        assertThat(visibility.delete).isFalse()
        assertThat(visibility.any).isFalse()
    }
}
