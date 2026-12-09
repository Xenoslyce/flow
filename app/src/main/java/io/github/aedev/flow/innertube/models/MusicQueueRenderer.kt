package io.github.aedev.flow.innertube.models

import kotlinx.serialization.Serializable

@Serializable
data class MusicQueueRenderer(
    val content: Content?,
    val header: Header?,
    val subHeaderChipCloud: SubHeaderChipCloud? = null,
) {
    @Serializable
    data class SubHeaderChipCloud(
        val chipCloudRenderer: SectionListRenderer.Header.ChipCloudRenderer? = null,
    )

    @Serializable
    data class Content(
        val playlistPanelRenderer: PlaylistPanelRenderer,
    )

    @Serializable
    data class Header(
        val musicQueueHeaderRenderer: MusicQueueHeaderRenderer?,
    ) {
        @Serializable
        data class MusicQueueHeaderRenderer(
            val title: Runs?,
            val subtitle: Runs?,
        )
    }
}
