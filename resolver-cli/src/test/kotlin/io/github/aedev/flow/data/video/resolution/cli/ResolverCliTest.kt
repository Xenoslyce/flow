package io.github.aedev.flow.data.video.resolution.cli

import io.github.aedev.flow.data.video.resolution.FixtureStudy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverCliTest {
    @Test
    fun allFixturesMatchIndependentTruthAndReverseOrder() {
        val source = FixtureClasspathSource()
        val forward = FixtureStudy.runStudy(source, order = "forward", checkTruth = true)
        assertEquals(60, forward.casesRun)
        assertEquals(60, forward.truthRows)
        assertEquals(60, forward.matched)
        assertTrue(forward.mismatches.isEmpty())
        assertEquals(44, forward.candidateAssets)
        val reverse = FixtureStudy.runStudy(source, order = "reverse", checkTruth = true)
        assertEquals(60, reverse.matched)
        assertTrue(reverse.mismatches.isEmpty())
        assertEquals(forward.outcomes, reverse.outcomes)
    }
}
