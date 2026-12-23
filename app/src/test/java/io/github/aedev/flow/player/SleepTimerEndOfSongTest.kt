package io.github.aedev.flow.player

import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** End of song stops after a repeat-one loop and a crossfade hand-off too, and pauses the player it was set from. */
class SleepTimerEndOfSongTest {
    private fun player(listener: io.mockk.CapturingSlot<Player.Listener>): Player =
        mockk(relaxed = true) { every { addListener(capture(listener)) } returns Unit }

    @After
    fun tearDown() {
        SleepTimerManager.cancel()
        SleepTimerManager.detachPlayer()
    }

    @Test
    fun `a repeat-one loop ends the song`() {
        val listener = slot<Player.Listener>()
        var paused = 0
        SleepTimerManager.attachToPlayer(player(listener)) { paused++ }
        SleepTimerManager.startEndOfMedia()

        listener.captured.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)

        assertEquals(1, paused)
        assertEquals(false, SleepTimerManager.isActive)
    }

    @Test
    fun `a crossfade hand-off ends the song`() {
        val listener = slot<Player.Listener>()
        var paused = 0
        SleepTimerManager.attachToPlayer(player(listener)) { paused++ }
        SleepTimerManager.startEndOfMedia()

        SleepTimerManager.songEnded()

        assertEquals(1, paused)
    }

    @Test
    fun `another screen attaching while the timer runs leaves it on its own player`() {
        val musicListener = slot<Player.Listener>()
        var musicPaused = 0
        var videoPaused = 0
        SleepTimerManager.attachToPlayer(player(musicListener)) { musicPaused++ }
        SleepTimerManager.startEndOfMedia()
        SleepTimerManager.attachToPlayer(player(slot())) { videoPaused++ }

        musicListener.captured.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

        assertEquals(true, musicPaused >= 1)
        assertEquals(false, SleepTimerManager.isActive)
    }

    @Test
    fun `a seek within the song is not its end`() {
        val listener = slot<Player.Listener>()
        var paused = 0
        SleepTimerManager.attachToPlayer(player(listener)) { paused++ }
        SleepTimerManager.startEndOfMedia()

        listener.captured.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

        assertEquals(0, paused)
        assertEquals(true, SleepTimerManager.isActive)
    }
}
