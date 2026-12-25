package io.github.aedev.flow.ui.screens.recap

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RecapSpoilerPolicyTest {
    @Test
    fun `ranked titles become the hidden label while spoilers are hidden`() {
        assertThat(
            rankRowTitle(
                name = "Secret Finale",
                hideSpoilers = true,
                hiddenLabel = "Hidden to avoid spoilers",
                unnamedLabel = "Unnamed",
            ),
        ).isEqualTo("Hidden to avoid spoilers")
        assertThat(
            rankRowTitle(
                name = "Secret Finale",
                hideSpoilers = false,
                hiddenLabel = "Hidden to avoid spoilers",
                unnamedLabel = "Unnamed",
            ),
        ).isEqualTo("Secret Finale")
        assertThat(
            rankRowTitle(
                name = "",
                hideSpoilers = false,
                hiddenLabel = "Hidden to avoid spoilers",
                unnamedLabel = "Unnamed",
            ),
        ).isEqualTo("Unnamed")
    }

    @Test
    fun `ranked artwork and detail are hidden with the title`() {
        assertThat(rankRowImageUrl("https://example.com/a.jpg", hideSpoilers = true)).isEmpty()
        assertThat(rankRowImageUrl("https://example.com/a.jpg", hideSpoilers = false)).isEqualTo("https://example.com/a.jpg")
        assertThat(rankRowDetail("Finale detail", hideSpoilers = true)).isNull()
        assertThat(rankRowDetail("Finale detail", hideSpoilers = false)).isEqualTo("Finale detail")
    }
}
