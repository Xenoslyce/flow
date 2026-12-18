package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test

/**
 * ULTRA-053 (V01): manual queue occurrences survive verbatim, including duplicates.
 * Automatic page joins are the opposite contract: [PlaybackQueueController.appendPage]
 * dedups by id so a re-fetched page cannot duplicate the queue.
 */
class PlaybackQueueProjectTest {
    private fun video(id: String) =
        Video(
            id = id,
            title = "Video $id",
            channelName = "Channel",
            channelId = "UC123",
            thumbnailUrl = "https://example.test/$id.jpg",
            duration = 120,
            viewCount = 10L,
            uploadDate = "today",
        )

    private fun ids(videos: List<Video>) = videos.map(Video::id)

    @Test
    fun `manual queue keeps duplicate occurrences and the lead`() {
        val controller = PlaybackQueueController()
        val start = controller.setQueue(listOf(video("a"), video("b"), video("a")), startIndex = 0, title = "Project")

        assertThat(start?.id).isEqualTo("a")
        assertThat(ids(controller.videos.value)).containsExactly("a", "b", "a").inOrder()
        assertThat(controller.currentIndex).isEqualTo(0)
    }

    @Test
    fun `addNext preserves duplicates at the insertion point`() {
        val controller =
            PlaybackQueueController().apply {
                setQueue(listOf(video("a"), video("b")), startIndex = 0, title = "Project")
            }
        controller.addNext(video("c"), controller.currentVideo)
        controller.addNext(video("a"), controller.currentVideo)

        assertThat(ids(controller.videos.value)).containsExactly("a", "a", "c", "b").inOrder()
        assertThat(controller.videos.value.count { it.id == "a" }).isEqualTo(2)
    }

    @Test
    fun `appendPage still dedups automatic page joins`() {
        val controller =
            PlaybackQueueController().apply {
                setQueue(listOf(video("a"), video("b")), startIndex = 0, title = "Feed")
            }
        val added = controller.appendPage(controller.generation, listOf(video("a"), video("c")))

        assertThat(added).isEqualTo(1)
        assertThat(ids(controller.videos.value)).containsExactly("a", "b", "c").inOrder()
    }
}
