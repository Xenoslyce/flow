package dev.flowtest.resolver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import io.github.aedev.flow.data.video.resolution.FixtureStudy;
import io.github.aedev.flow.data.video.resolution.FixtureStudyResult;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ParserSuiteTest {
    @Test
    public void parserFixtures() {
        AssetFixtureSource source = new AssetFixtureSource(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets());
        FixtureStudyResult result = FixtureStudy.runStudy(source, "forward", true);
        assertEquals(60, result.getCasesRun());
        assertEquals(60, result.getTruthRows());
        assertEquals(60, result.getMatched());
        assertTrue(result.getMismatches().isEmpty());
        assertEquals(44, result.getCandidateAssets());
    }
}
