package io.github.aedev.flow.ui.screens.player

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.LiveChatMessage
import io.github.aedev.flow.data.repository.LiveChatRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * D1 C-D: a run of failed YouTube chat polls starts over from a fresh position instead of freezing the
 * chat, and what a moderator takes down leaves it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveChatReseedTest {
    private val testDispatcher = StandardTestDispatcher()
    private val repository: LiveChatRepository = mockk(relaxed = true)
    private val controllerScope = CoroutineScope(testDispatcher)
    private var polls = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coEvery { repository.initialContinuation(any()) } returns "seed"
    }

    @After
    fun tearDown() {
        controllerScope.cancel()
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun chatTest(body: suspend TestScope.(LiveChatController) -> Unit) =
        runTest(testDispatcher) {
            val controller = LiveChatController(repository = repository, scope = controllerScope, dispatcher = testDispatcher)
            try {
                body(controller)
            } finally {
                controllerScope.cancel()
            }
        }

    @Test
    fun `six failed polls start over from a fresh position and the chat goes on`() =
        chatTest { controller ->
            coEvery { repository.poll(any()) } answers {
                polls++
                if (polls <= 6) null else LiveChatRepository.LiveChatPage(listOf(message("m9")), "seed", 1_000L)
            }

            controller.start("v1")
            controller.setPanelVisible(true)
            advanceTimeBy(40_000L)
            runCurrent()

            coVerify(exactly = 2) { repository.initialContinuation("v1") }
            assertThat(controller.messages.value.map { it.id }).contains("m9")
        }

    @Test
    fun `a chat that keeps failing stops after three fresh starts`() =
        chatTest { controller ->
            coEvery { repository.poll(any()) } answers {
                polls++
                null
            }

            controller.start("v1")
            controller.setPanelVisible(true)
            advanceTimeBy(300_000L)
            runCurrent()
            val settled = polls
            advanceTimeBy(300_000L)
            runCurrent()

            assertThat(settled).isEqualTo(24)
            assertThat(polls).isEqualTo(settled)
            coVerify(exactly = 4) { repository.initialContinuation("v1") }
        }

    @Test
    fun `a message a moderator takes down leaves the shown chat`() =
        chatTest { controller ->
            coEvery { repository.poll(any()) } answers {
                polls++
                when (polls) {
                    1 -> LiveChatRepository.LiveChatPage(listOf(message("a"), message("b")), "seed", 1_000L)
                    else -> LiveChatRepository.LiveChatPage(emptyList(), "seed", 1_000L, removedIds = setOf("a"))
                }
            }

            controller.start("v1")
            controller.setPanelVisible(true)
            // The first page drips both in by 250 ms; the next poll comes at one second.
            advanceTimeBy(600L)
            runCurrent()
            assertThat(controller.messages.value.map { it.id }).containsExactly("a", "b")

            advanceTimeBy(1_000L)
            runCurrent()

            assertThat(controller.messages.value.map { it.id }).containsExactly("b")
        }

    private fun message(id: String) =
        LiveChatMessage(id = id, author = "author", authorPhotoUrl = null, message = "hello $id", timestamp = null)
}
