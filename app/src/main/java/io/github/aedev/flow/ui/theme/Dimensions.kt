package io.github.aedev.flow.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object Dimensions {
    val ListItemHeight: Dp = 64.dp
    val ListThumbnailSize: Dp = 48.dp
    val SuggestionItemHeight: Dp = 56.dp

    val GridThumbnailHeightBig: Dp = 128.dp
    val GridThumbnailHeightSmall: Dp = 104.dp
    val AlbumThumbnailSize: Dp = 144.dp

    // Fork: on the 4dp grid and equal to MaterialTheme.shapes.small, the list thumbnail shape (OMEGA 3.6, 7.13).
    val ThumbnailCornerRadius: Dp = 8.dp
    val CardCornerRadius: Dp = 8.dp

    val MoodButtonHeight: Dp = 48.dp

    val ContentPaddingHorizontal: Dp = 12.dp
    val ContentPaddingVertical: Dp = 12.dp
    val ItemSpacing: Dp = 12.dp
    val SectionSpacing: Dp = 16.dp

    val PlayerHorizontalPadding: Dp = 32.dp
}

/** Named sizes for the restrained Flow Next surfaces. Call sites reference these, never literals. */
object FlowNextDimensions {
    val FeedbackButtonHeight: Dp = 40.dp
    val FilterChipHeight: Dp = 32.dp
    val ActionIconSize: Dp = 40.dp
    val ActionGlyphSize: Dp = 20.dp
    val SectionGlyphSize: Dp = 20.dp
    val ListRowHeight: Dp = 60.dp
    val ListRowMinHeight: Dp = 56.dp
    val ListRowMaxHeight: Dp = 64.dp
    val MiniPlayerHeight: Dp = 56.dp
    val MiniPlayerTransportSize: Dp = 40.dp
    val AlbumPrimaryActionHeight: Dp = 40.dp
    val CardRadius: Dp = 20.dp
    val ThumbnailRadius: Dp = 12.dp
    val PagePadding: Dp = 16.dp
    val RowSpacing: Dp = 12.dp
    val PrimaryActionHeight: Dp = 40.dp
    val MinimumTouchTarget: Dp = 48.dp
}

enum class GridItemSize {
    BIG,
    SMALL,
    ;

    val thumbnailHeight: Dp
        get() =
            when (this) {
                BIG -> Dimensions.GridThumbnailHeightBig
                SMALL -> Dimensions.GridThumbnailHeightSmall
            }
}
