package io.github.aedev.flow.ui.screens.settings.taste

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class MusicBlendCardTest {
    @get:Rule
    val rule = createComposeRule()

    private var music by
        mutableStateOf(
            MusicTaste(
                maturity = "warming",
                appetite = 0.55f,
                plays = 24,
                genres = emptyList(),
            ),
        )
    private val previews = mutableListOf<Pair<Float, Float>>()
    private var commits = 0

    private val actions =
        TasteActions(
            onTopicPreferred = { _, _ -> },
            onBlockTopic = {},
            onBlockChannel = {},
            onForgetChannel = {},
            onClearChannelMemory = {},
            onOpenHidden = {},
            onOpenFavouriteArtists = {},
            onOpenDiscoverChannels = {},
            onOpenRecap = {},
            onExportVideo = null,
            onImportVideo = null,
            onResetVideo = {},
            onExportMusic = null,
            onImportMusic = null,
            onResetMusic = {},
            onBlendPreview = { discovery, wild ->
                previews += discovery to wild
                music = music.copy(blendDiscovery = discovery, blendWild = wild)
            },
            onBlendCommit = { commits++ },
            onBlendPreset = { discovery, wild ->
                previews += discovery to wild
                music = music.copy(blendDiscovery = discovery, blendWild = wild)
            },
        )

    private fun show() {
        rule.setContent { MaterialTheme { MusicBlendCard(music, actions) } }
    }

    private fun sliders() =
        rule.onAllNodes(
            SemanticsMatcher("is a slider") { node ->
                SemanticsProperties.ProgressBarRangeInfo in node.config
            },
        )

    private fun preview(
        known: Int,
        fresh: Int,
        wild: Int,
    ) = "About $known known, $fresh new and $wild wild in every 10 songs"

    @Test
    fun `auto follows the learned appetite and marks itself selected`() {
        show()

        rule.onNodeWithText("Auto").assertIsSelected()
        rule.onNodeWithText("55%").assertExists()
        rule.onNodeWithText("35%").assertExists()
        rule.onNodeWithText(preview(5, 3, 2)).assertExists()
    }

    @Test
    fun `presets move both dials and update the preview`() {
        show()

        rule.onNodeWithText("Comfort").performClick()
        rule.onNodeWithText("Comfort").assertIsSelected()
        rule.onNodeWithText("Auto").assertIsNotSelected()
        rule.onNodeWithText("15%").assertExists()
        rule.onNodeWithText("20%").assertExists()
        rule.onNodeWithText(preview(9, 1, 0)).assertExists()

        rule.onNodeWithText("Blend").performClick()
        rule.onNodeWithText("Blend").assertIsSelected()
        rule.onNodeWithText(preview(6, 2, 2)).assertExists()

        rule.onNodeWithText("Wild").performClick()
        rule.onNodeWithText("Wild").assertIsSelected()
        rule.onNodeWithText(preview(2, 1, 7)).assertExists()
    }

    @Test
    fun `moving the discovery slider updates the preview`() {
        music = music.copy(blendDiscovery = 0.45f, blendWild = 0.40f)
        show()

        assertThat(sliders().fetchSemanticsNodes()).hasSize(2)
        sliders()[0].performSemanticsAction(SemanticsActions.SetProgress) { it(0.70f) }
        rule.waitForIdle()

        assertThat(previews.last().first).isWithin(0.001f).of(0.70f)
        assertThat(previews.last().second).isWithin(0.001f).of(0.40f)
        rule.onNodeWithText("70%").assertExists()
        rule.onNodeWithText(preview(3, 4, 3)).assertExists()
    }

    @Test
    fun `moving the curveballs slider updates the preview and reports the commit`() {
        music = music.copy(blendDiscovery = 0.45f, blendWild = 0.40f)
        show()

        sliders()[1].performSemanticsAction(SemanticsActions.SetProgress) { it(0.80f) }
        rule.waitForIdle()

        assertThat(previews.last()).isEqualTo(0.45f to 0.80f)
        rule.onNodeWithText("80%").assertExists()
        rule.onNodeWithText(preview(6, 0, 4)).assertExists()
        assertThat(commits).isEqualTo(1)
    }
}
