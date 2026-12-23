package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.player.EnhancedMusicPlayerManager

/**
 * Fork: the song menu's switch between the copy a radio song plays and the other one its reason
 * holds ([RadioWhy.original]): the SoundCloud or Bandcamp song radio found, and back to the file or
 * YouTube Music song that played in its place. The queue entry, or the up-next pool song, is swapped
 * where it stands, the playing one keeping its place in the song, and the reason moves with it.
 */
internal object RadioCopySwitch {
    /** Plays the other copy of [videoId]; false when it has none or left the queue and the pool. Main thread only. */
    fun switch(videoId: String): Boolean {
        val manager = EnhancedMusicPlayerManager
        // The song playing first, when it is this one: the menu row is keyed by song, not by queue entry.
        val occurrence = manager.radioCopyOccurrence(videoId) ?: return false
        val why = occurrence.why
        val other = why.original ?: return false
        val playing = occurrence.track
        val switched = switched(why, playing, occurrence.rememberedLane)
        return manager.replaceRadioCopy(occurrence.occurrenceId, videoId, other, switched, why.playedFrom)
    }

    /**
     * The reason [why]'s other copy plays under once it takes [playing]'s place: the upload plays as
     * the lane's own find, and a file or a YouTube song as the copy it is ([remembered], else read
     * from its id). Either way [playing] is kept, to switch back to.
     */
    fun switched(
        why: RadioWhy,
        playing: MusicTrack,
        remembered: RadioLane?,
    ): RadioWhy {
        val other = why.original ?: return why
        val lane = if (ExternalMusicIds.isExternal(other.videoId)) null else remembered ?: laneOf(other)
        return why.copy(playedFrom = lane, original = playing)
    }

    private fun laneOf(track: MusicTrack): RadioLane =
        when {
            LocalMediaIds.isLocal(track.videoId) -> RadioLane.FILES
            track.isVideoSong -> RadioLane.YOUTUBE_VIDEO
            else -> RadioLane.YOUTUBE_MUSIC
        }
}
