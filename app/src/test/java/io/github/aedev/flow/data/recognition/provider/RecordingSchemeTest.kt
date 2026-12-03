package io.github.aedev.flow.data.recognition.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class RecordingSchemeTest {
    @Test
    fun shazamSlicesStartWhereThePreviousStepEnded() {
        assertEquals(
            listOf(
                SliceSpec(0, 3),
                SliceSpec(0, 6),
                SliceSpec(6, 9),
                SliceSpec(6, 12),
                SliceSpec(6, 15),
            ),
            RecordingScheme.shazam().slices(),
        )
        assertEquals(15, RecordingScheme.shazam().totalSeconds())
    }

    @Test
    fun validationRejectsBadSchemes() {
        expectIllegalArgument { RecordingScheme(emptyList(), 10, false) }
        expectIllegalArgument { RecordingScheme(listOf(emptyList()), 10, false) }
        expectIllegalArgument { RecordingScheme(listOf(listOf(6, 3)), 10, false) }
        expectIllegalArgument { RecordingScheme(listOf(listOf(13)), 10, false) }
        expectIllegalArgument { RecordingScheme(listOf(listOf(3)), 11, false) }
    }

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // Expected.
        }
    }
}
