package io.github.aedev.flow.service

import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.ListenEndCause
import io.github.aedev.flow.data.recommendation.music.isRepeatOneRecount
import io.github.aedev.flow.data.recommendation.music.suppressesSkipVerdict
import org.junit.Test

/** End-cause mapping and learning gates (ULTRA-039, L02/P15): interruptions and loops are not verdicts. */
class ListenEndCauseTest {
    private fun cause(
        reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
        repeatOne: Boolean = false,
        interrupted: Boolean = false,
        endedNaturally: Boolean = false,
        destroyed: Boolean = false,
    ) = ListenRecovery.endCause(reason, repeatOne, interrupted, endedNaturally, destroyed)

    @Test
    fun `natural end completes`() {
        assertThat(cause(endedNaturally = true)).isEqualTo(ListenEndCause.COMPLETED)
    }

    @Test
    fun `destroyed service censors`() {
        assertThat(cause(reason = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, destroyed = true)).isEqualTo(ListenEndCause.CENSORED)
    }

    @Test
    fun `repeat transition under repeat-one is a loop, not a return`() {
        assertThat(
            cause(reason = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, repeatOne = true),
        ).isEqualTo(ListenEndCause.REPEAT_ONE)
        assertThat(
            cause(reason = Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, repeatOne = false),
        ).isEqualTo(ListenEndCause.SKIP)
    }

    @Test
    fun `playlist change replaces, interruption censors, plain early end skips`() {
        assertThat(cause(reason = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)).isEqualTo(ListenEndCause.REPLACED)
        assertThat(cause(interrupted = true)).isEqualTo(ListenEndCause.CENSORED)
        assertThat(cause()).isEqualTo(ListenEndCause.SKIP)
        assertThat(cause(reason = Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)).isEqualTo(ListenEndCause.SKIP)
    }

    @Test
    fun `only censored and replaced suppress the skip verdict`() {
        assertThat(suppressesSkipVerdict(ListenEndCause.CENSORED)).isTrue()
        assertThat(suppressesSkipVerdict(ListenEndCause.REPLACED)).isTrue()
        assertThat(suppressesSkipVerdict(ListenEndCause.SKIP)).isFalse()
        assertThat(suppressesSkipVerdict(ListenEndCause.COMPLETED)).isFalse()
        assertThat(suppressesSkipVerdict(ListenEndCause.REPEAT_ONE)).isFalse()
    }

    @Test
    fun `repeat-one recount needs same track inside the session gap`() {
        assertThat(isRepeatOneRecount(ListenEndCause.REPEAT_ONE, "t1", "t1", withinSessionGap = true)).isTrue()
        assertThat(isRepeatOneRecount(ListenEndCause.REPEAT_ONE, "t1", "t1", withinSessionGap = false)).isFalse()
        assertThat(isRepeatOneRecount(ListenEndCause.REPEAT_ONE, "t2", "t1", withinSessionGap = true)).isFalse()
        assertThat(isRepeatOneRecount(ListenEndCause.SKIP, "t1", "t1", withinSessionGap = true)).isFalse()
        assertThat(isRepeatOneRecount(ListenEndCause.REPEAT_ONE, null, "t1", withinSessionGap = true)).isFalse()
    }
}
