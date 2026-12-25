package io.github.aedev.flow.ui.components.library

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.ui.components.shared.card.CardProgressRows
import io.github.aedev.flow.ui.components.shared.card.LocalVideoCardPreferences
import io.github.aedev.flow.ui.components.shared.card.LocalVideoWatchProgress
import io.github.aedev.flow.ui.components.shared.card.VideoCardPreferences
import io.github.aedev.flow.ui.components.shared.card.VideoWatchProgressStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class PlaylistSpoilerGuardTest {
    @get:Rule
    val rule = createComposeRule()

    private val video =
        Video(
            id = "episode-2",
            title = "The Episode Title That Spoils It",
            channelName = "Channel",
            channelId = "ch",
            thumbnailUrl = "",
            duration = 600,
            viewCount = 1_000L,
            uploadDate = "1 day ago",
        )

    @Test
    fun `masked Watch Later row reveals its title without opening the video`() {
        var opens = 0
        val store = VideoWatchProgressStore(mutableStateOf(CardProgressRows()))
        rule.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalVideoCardPreferences provides VideoCardPreferences(hideSpoilers = true),
                    LocalVideoWatchProgress provides store,
                ) {
                    PlaylistVideoRow(
                        video = video,
                        isSelected = false,
                        inSelectionMode = false,
                        canModify = true,
                        dragHandleModifier = androidx.compose.ui.Modifier,
                        showDragHandle = false,
                        showAddedDate = false,
                        isWatchLater = true,
                        onRemove = {},
                        onClick = { opens++ },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Hidden to avoid spoilers").assertIsDisplayed()
        rule.onNodeWithContentDescription("Reveal title and artwork").assertIsDisplayed()
        assertThat(opens).isEqualTo(0)

        rule.onNodeWithContentDescription("Reveal title and artwork").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("The Episode Title That Spoils It").assertIsDisplayed()
        assertThat(opens).isEqualTo(0)
    }
}
