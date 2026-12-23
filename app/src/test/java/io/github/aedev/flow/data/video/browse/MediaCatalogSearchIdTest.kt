package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Opaque ids find their film only whole: a word or a year that happens to sit inside a hash or a number finds nothing. */
class MediaCatalogSearchIdTest {
    private fun film(
        key: String,
        title: String,
        recipeId: String,
        titleId: String,
        providerIds: Map<String, String> = emptyMap(),
    ): Pair<MediaCatalogItem, Pair<String, MediaCatalogEntryMetadata>> {
        val entry =
            VideoCatalogEntry(
                key = key,
                thumbnailId = key,
                title = title,
                channelName = "",
                thumbnailUrl = "",
                durationSeconds = 0,
                availability = VideoEntryAvailability.UNAVAILABLE,
                playback =
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId,
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, titleId),
                    ),
            )
        val metadata = MediaCatalogEntryMetadata(identity = VideoCatalogIdentity(providerIds = providerIds))
        return MediaCatalogItem(VideoBrowseCategory.MOVIES, entry) to (key to metadata)
    }

    private val films =
        listOf(
            film("b98:1", "Nosferatu", recipeId = "e9019bee9e27", titleId = "772001"),
            film("okru:2", "Metropolis", recipeId = "a1b2c3d4", titleId = "o1", providerIds = mapOf("okru" to "320019")),
            film("arte:3", "The Bee Keeper", recipeId = "ffff0000", titleId = "bk"),
        )
    private val index =
        MediaCatalogSearch.index(
            items = films.map { it.first },
            metadata = MediaCatalogMetadata(entries = films.associate { it.second }),
        )

    private fun keys(query: String) = index.search(query).map { it.primary.key }

    @Test
    fun `a word inside a recipe hash finds only the film with that word in its title`() {
        assertThat(keys("bee")).containsExactly("arte:3")
    }

    @Test
    fun `a year inside a numeric id finds nothing`() {
        assertThat(keys("2001")).isEmpty()
    }

    @Test
    fun `a whole id still finds its film`() {
        assertThat(keys("e9019bee9e27")).containsExactly("b98:1")
        assertThat(keys("772001")).containsExactly("b98:1")
        assertThat(keys("okru:320019")).containsExactly("okru:2")
        assertThat(keys("okru")).containsExactly("okru:2")
    }
}
