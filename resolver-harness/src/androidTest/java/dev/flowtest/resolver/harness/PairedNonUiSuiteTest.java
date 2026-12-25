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
public final class PairedNonUiSuiteTest {
    @Test
    public void pairedFixtures() {
        AssetFixtureSource source = new AssetFixtureSource(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets());
        FixtureStudyResult forward = FixtureStudy.runStudy(source, "forward", true);
        FixtureStudyResult reverse = FixtureStudy.runStudy(source, "reverse", true);
        assertEquals(60, forward.getMatched());
        assertEquals(60, reverse.getMatched());
        assertTrue(forward.getMismatches().isEmpty());
        assertTrue(reverse.getMismatches().isEmpty());
        assertEquals(forward.getOutcomes(), reverse.getOutcomes());
        assertEquals(60, forward.getOutcomes().size());
    }
}
