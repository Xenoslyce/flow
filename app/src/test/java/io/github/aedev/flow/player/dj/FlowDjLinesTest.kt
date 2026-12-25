package io.github.aedev.flow.player.dj

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioLeanKind
import io.github.aedev.flow.player.radio.RadioNote
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import org.junit.Test

/** Fork (Milestone 2): the Flow DJ says what played, what's next, and only the reason Flow already has. */
class FlowDjLinesTest {
    private fun why(
        signal: RadioSignal,
        about: String = "",
        note: RadioNote? = null,
        noteAbout: String = "",
        leanedOn: RadioLeanKind? = null,
    ) = RadioWhy(RadioLane.YOUTUBE_MUSIC, signal, about, note = note, noteAbout = noteAbout, leanedOn = leanedOn)

    @Test
    fun aBreakNamesBothSongsThenOneReason() {
        val lines = FlowDjLines.lines("Faceshopping", "SOPHIE", "Lemonade", "SOPHIE", why(RadioSignal.PLAYED_AFTER, "Faceshopping"))

        assertThat(lines.map { it.res }).containsExactly(R.string.dj_that_was, R.string.dj_up_next, R.string.dj_why_played_after).inOrder()
        assertThat(lines[1].args).containsExactly("Lemonade", "SOPHIE").inOrder()
    }

    @Test
    fun theSongsOwnNoteComesBeforeWhereItCameFrom() {
        assertThat(FlowDjLines.reason(why(RadioSignal.STATION, "Faceshopping", RadioNote.NEW_TO_YOU))?.res)
            .isEqualTo(R.string.dj_note_new_to_you)
        val repeat = FlowDjLines.reason(why(RadioSignal.STATION, "Faceshopping", RadioNote.ON_REPEAT, "7"))
        assertThat(repeat?.plural).isTrue()
        assertThat(repeat?.args).containsExactly(7)
        assertThat(FlowDjLines.reason(why(RadioSignal.RELATED, "Faceshopping", leanedOn = RadioLeanKind.ADDED))?.res)
            .isEqualTo(R.string.dj_why_you_added)
    }

    @Test
    fun noReasonMeansNoReasonSentence() {
        assertThat(FlowDjLines.reason(why(RadioSignal.STATION))).isNull()
        assertThat(FlowDjLines.reason(why(RadioSignal.COVER_COLOUR, "Faceshopping"))).isNull()
        val lines = FlowDjLines.lines("", "", "Lemonade", "", why(RadioSignal.STATION))
        assertThat(lines.map { it.res }).containsExactly(R.string.dj_up_next_untitled_artist)
    }
}
