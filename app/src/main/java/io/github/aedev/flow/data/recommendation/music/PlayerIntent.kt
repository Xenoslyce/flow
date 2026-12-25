package io.github.aedev.flow.data.recommendation.music

import androidx.media3.common.Player
import io.github.aedev.flow.data.music.model.MusicTrack

/** Fork (Milestone 2, A8): a deliberate player action the music engine learns from, beside the listens themselves. */
sealed interface PlayerIntent {
    val track: MusicTrack

    /** Play next or Add to queue by hand, while [after] was playing. */
    data class Queued(
        override val track: MusicTrack,
        val after: String?,
    ) : PlayerIntent

    /** The song restarted, or a part of it played again. */
    data class Replayed(
        override val track: MusicTrack,
    ) : PlayerIntent

    /** The player's thumbs-down on the song, or, with [on] false, taking it back. Learned even in Deep Flow: it was asked for. */
    data class Disliked(
        override val track: MusicTrack,
        val on: Boolean,
    ) : PlayerIntent

    companion object {
        /** A seek inside [track] that went back at least [REWIND_MS]: to its start, or to a part worth hearing again. */
        fun rewind(
            track: MusicTrack?,
            old: Player.PositionInfo,
            new: Player.PositionInfo,
        ): Replayed? =
            track
                ?.takeIf { old.mediaItemIndex == new.mediaItemIndex && new.mediaItem?.mediaId == it.videoId }
                ?.takeIf { old.positionMs - new.positionMs >= REWIND_MS }
                ?.let(::Replayed)

        const val REWIND_MS = 8_000L
    }
}
