package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The manager's liked mirror is derived from the store only: a toggle asks the ViewModel to flip
 * the store and never flips the mirror itself, so the notification, widget and lock screen cannot
 * disagree with the last state the ViewModel's like collector published.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EnhancedMusicPlayerManagerLikedTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        EnhancedMusicPlayerManager.setLiked(false)
    }

    @After
    fun tearDown() {
        EnhancedMusicPlayerManager.setLiked(false)
        Dispatchers.resetMain()
    }

    @Test
    fun `toggleLike emits one request and leaves the mirror on the store value`() =
        runTest(dispatcher) {
            val requests = mutableListOf<EnhancedMusicPlayerManager.PlayerEvent>()
            val collectJob = launch { EnhancedMusicPlayerManager.playerEvents.collect { requests += it } }

            EnhancedMusicPlayerManager.toggleLike()
            advanceUntilIdle()

            assertThat(requests).containsExactly(EnhancedMusicPlayerManager.PlayerEvent.RequestToggleLike)
            assertThat(EnhancedMusicPlayerManager.isLiked.value).isFalse()

            // The store lands through the ViewModel collector's setLiked, and only then the mirror moves.
            EnhancedMusicPlayerManager.setLiked(true)
            EnhancedMusicPlayerManager.toggleLike()
            advanceUntilIdle()

            assertThat(requests)
                .containsExactly(
                    EnhancedMusicPlayerManager.PlayerEvent.RequestToggleLike,
                    EnhancedMusicPlayerManager.PlayerEvent.RequestToggleLike,
                ).inOrder()
            assertThat(EnhancedMusicPlayerManager.isLiked.value).isTrue()

            collectJob.cancel()
        }

    @Test
    fun `emitToggleLikeEvent leaves the mirror on the store value`() =
        runTest(dispatcher) {
            val requests = mutableListOf<EnhancedMusicPlayerManager.PlayerEvent>()
            val collectJob = launch { EnhancedMusicPlayerManager.playerEvents.collect { requests += it } }

            EnhancedMusicPlayerManager.setLiked(true)
            EnhancedMusicPlayerManager.emitToggleLikeEvent()
            advanceUntilIdle()

            assertThat(requests).containsExactly(EnhancedMusicPlayerManager.PlayerEvent.RequestToggleLike)
            assertThat(EnhancedMusicPlayerManager.isLiked.value).isTrue()

            collectJob.cancel()
        }

    @Test
    fun `setLiked writes the mirror`() {
        EnhancedMusicPlayerManager.setLiked(true)
        assertThat(EnhancedMusicPlayerManager.isLiked.value).isTrue()

        EnhancedMusicPlayerManager.setLiked(false)
        assertThat(EnhancedMusicPlayerManager.isLiked.value).isFalse()
    }
}
