package io.github.aedev.flow.ui.components.library

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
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
class WatchLaterTimeBudgetRowTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `shows the time choices with the selection and reports a tap`() {
        val selected = mutableStateOf(WatchLaterTimeBudget.NoLimit)
        rule.setContent {
            MaterialTheme {
                WatchLaterTimeBudgetRow(
                    selected = selected.value,
                    onSelected = { selected.value = it },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Time to spare").assertIsDisplayed()
        rule.onNodeWithText("Any length").assertIsSelected()
        rule.onNodeWithText("5 min").assertIsDisplayed()
        rule.onNodeWithText("15 min").assertIsDisplayed()
        rule.onNodeWithText("30 min").assertIsDisplayed()
        rule.onNodeWithText("1 hr").assertIsDisplayed()

        rule.onNodeWithText("15 min").performClick()
        rule.waitForIdle()

        assertThat(selected.value).isEqualTo(WatchLaterTimeBudget.FifteenMinutes)
        rule.onNodeWithText("15 min").assertIsSelected()
    }
}
