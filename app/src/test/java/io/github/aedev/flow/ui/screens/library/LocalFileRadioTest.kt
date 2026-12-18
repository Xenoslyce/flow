package io.github.aedev.flow.ui.screens.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import org.junit.Test

class LocalFileRadioTest {
    private fun item(
        isVideo: Boolean = false,
        title: String = "Device song",
    ) = LocalMediaItem(
        id = 7L,
        isVideo = isVideo,
        contentUri = "content://media/external/audio/media/7",
        title = title,
        durationMs = 180_000,
        sizeBytes = 100,
        dateAddedMs = 7,
        folderId = "music",
        folderName = "Music",
    )

    @Test
    fun `a titled music file can start radio`() {
        assertThat(localItemCanStartRadio(item())).isTrue()
    }

    @Test
    fun `an untitled music file cannot start radio`() {
        assertThat(localItemCanStartRadio(item(title = ""))).isFalse()
        assertThat(localItemCanStartRadio(item(title = "   "))).isFalse()
    }

    @Test
    fun `a video cannot start radio`() {
        assertThat(localItemCanStartRadio(item(isVideo = true))).isFalse()
        assertThat(localItemCanStartRadio(item(isVideo = true, title = ""))).isFalse()
    }
}
