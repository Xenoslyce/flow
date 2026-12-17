package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * Shadow-mode queue wiring (ULTRA-024 Q1): every manager queue edit is mirrored onto the occurrence
 * model and the projection matches, while the manager's real queue and playback behavior stay
 * exactly as before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EnhancedMusicPlayerManagerQueueShadowTest {
    private val dispatcher = UnconfinedTestDispatcher()

    private fun track(id: String) = MusicTrack(videoId = id, title = id, artist = "Artist", thumbnailUrl = "", duration = 180)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
    }

    @After
    fun tearDown() {
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
        Dispatchers.resetMain()
    }

    @Test
    fun `manager queue edits mirror onto the occurrence model without drift`() {
        val a = track("a")
        val b = track("b")
        val c = track("c")
        val d = track("d")
        val e = track("e")
        val f = track("f")

        EnhancedMusicPlayerManager.updateQueue(listOf(a, b, c))
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("a", "b", "c").inOrder()

        EnhancedMusicPlayerManager.addToQueue(d)
        EnhancedMusicPlayerManager.playNext(e)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
            .containsExactly("a", "b", "c", "d", "e")
            .inOrder()

        val removed = EnhancedMusicPlayerManager.removeFromQueue(1)
        assertThat(removed).isNotNull()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
            .containsExactly("a", "c", "d", "e")
            .inOrder()

        EnhancedMusicPlayerManager.restoreToQueue(removed!!)
        EnhancedMusicPlayerManager.insertMediaItem(0, f)
        EnhancedMusicPlayerManager.moveMediaItem(0, 2)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
            .containsExactly("a", "b", "f", "c", "d", "e")
            .inOrder()

        EnhancedMusicPlayerManager.updateQueue(listOf(e, a))
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("e", "a").inOrder()
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
    }
}
