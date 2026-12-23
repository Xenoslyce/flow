package io.github.aedev.flow.ui.screens.music

import org.junit.Assert.assertEquals
import org.junit.Test

/** A seek still in flight when the track changes does not hold the new track's bar at 0. */
class MusicSeekGuardRestartTest {
    @Test
    fun `the next track's positions show at once after a seek and a skip`() {
        var clock = 0L
        val guard = MusicSeekGuard { clock }
        guard.seekRequested(120_000L)
        clock = 200L

        assertEquals(0L, guard.restart())
        assertEquals(400L, guard.accept(400L))
    }
}
