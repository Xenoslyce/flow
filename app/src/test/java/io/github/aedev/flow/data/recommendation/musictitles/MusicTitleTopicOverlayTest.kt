package io.github.aedev.flow.data.recommendation.musictitles

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicTitleTopicOverlayTest {
    private val overlay = MusicTitleTopicOverlay()
    private val titles =
        listOf(
            "Calm Piano",
            "Ocean Waves",
            "Rain Sounds",
            "Morning Coffee",
            "Desert Highway",
            "Brazilian Phonk",
            "Garden Birds",
            "Winter Fireplace",
            "City Traffic",
            "Forest Stream",
        )

    @Test
    fun `a title sharing the played words climbs a little and no further`() {
        val profile = overlay.keysForTitle("Brazilian Phonk").associateWith { MusicTitleTopicOverlay.PASSIVE_MAX_WEIGHT }
        assertThat(profile).isNotEmpty()

        val order = overlay.reorder(titles, profile)

        assertThat(order.first()).isEqualTo(0)
        assertThat(order.indexOf(5)).isEqualTo(4)
        assertThat(order.sorted()).isEqualTo(titles.indices.toList())
    }

    @Test
    fun `no profile keeps the learned order`() {
        assertThat(overlay.reorder(titles, emptyMap())).isEqualTo(titles.indices.toList())
        assertThat(overlay.affinity("Brazilian Phonk", emptyMap())).isEqualTo(0.0)
    }
}
