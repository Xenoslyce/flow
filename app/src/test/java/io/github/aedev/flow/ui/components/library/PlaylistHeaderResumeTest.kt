package io.github.aedev.flow.ui.components.library

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class PlaylistHeaderResumeTest {
    @get:Rule
    val rule = createComposeRule()

    private fun state(resume: PlaylistResumeState?) =
        PlaylistHeaderState(
            name = "Watch later",
            metadata = "12 videos",
            description = "",
            thumbnailUrl = "",
            resume = resume,
        )

    private fun actions(onResume: () -> Unit = {}) =
        PlaylistHeaderActions(
            onPlayAll = {},
            onShuffle = {},
            onDownloadAll = {},
            onSaveToggle = {},
            onAddAll = {},
            onShare = {},
            onExport = {},
            onEdit = {},
            onDelete = {},
            onMoveLibrary = {},
            onResume = onResume,
        )

    @Test
    fun `shows unfinished video title remaining time and progress and resumes on tap`() {
        var resumed = 0
        rule.setContent {
            MaterialTheme {
                PlaylistHeader(
                    state =
                        state(
                            PlaylistResumeState(
                                title = "Saved talk",
                                progress = 0.4f,
                                remainingMs = 12 * 60_000L,
                            ),
                        ),
                    actions = actions(onResume = { resumed++ }),
                    sortChip = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Continue watching").assertIsDisplayed()
        rule.onNodeWithText("Saved talk").assertIsDisplayed()
        rule.onNodeWithText("12 min left").assertIsDisplayed()
        rule.onNodeWithText("Resume").assertIsDisplayed()
        val bars =
            rule
                .onAllNodes(
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.ProgressBarRangeInfo,
                        ProgressBarRangeInfo(current = 0.4f, range = 0f..1f),
                    ),
                ).fetchSemanticsNodes()
        assertThat(bars).isNotEmpty()

        rule.onNodeWithText("Saved talk").performClick()
        rule.waitForIdle()
        assertThat(resumed).isEqualTo(1)
    }

    @Test
    fun `formats hour remaining labels for the resume card`() {
        rule.setContent {
            MaterialTheme {
                PlaylistHeader(
                    state =
                        state(
                            PlaylistResumeState(
                                title = "Long video",
                                progress = 0.2f,
                                remainingMs = 125 * 60_000L,
                            ),
                        ),
                    actions = actions(),
                    sortChip = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("2 hr 5 min left").assertIsDisplayed()
        rule.onAllNodesWithText("Continue watching").assertCountEquals(1)
    }

    @Test
    fun `hides the resume card when there is no unfinished saved video`() {
        rule.setContent {
            MaterialTheme {
                PlaylistHeader(
                    state = state(null),
                    actions = actions(),
                    sortChip = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onAllNodesWithText("Continue watching").assertCountEquals(0)
        rule.onAllNodesWithText("Resume").assertCountEquals(0)
    }
}
