package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Fork: the song menu's switch between the copy a radio song plays and the other one its reason
 * holds ([RadioWhy.original]): the SoundCloud or Bandcamp song radio found, and back to the file or
 * YouTube Music song that played in its place. The queue entry, or the up-next pool song, is swapped
 * where it stands, the playing one keeping its place in the song, and the reason moves with it.
 */
internal object RadioCopySwitch {
    /** The copy a switched song replaced, by its id, and where that copy played from, to name it again on the way back. */
    private val copyLanes = ConcurrentHashMap<String, RadioLane>()

    /** Plays the other copy of [videoId]; false when it has none or left the queue and the pool. Main thread only. */
    fun switch(videoId: String): Boolean {
        val manager = EnhancedMusicPlayerManager
        val why = manager.radioReasons.value[videoId] ?: return false
        val other = why.original ?: return false
        val playing =
            manager.queue.value.firstOrNull { it.videoId == videoId }
                ?: manager.automixItems.value.firstOrNull { it.videoId == videoId }
                ?: return false
        if (!replace(videoId, other)) return false
        why.playedFrom?.let { copyLanes[videoId] = it }
        manager.addRadioReasons(mapOf(other.videoId to switched(why, playing, copyLanes.remove(other.videoId))))
        return true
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

    /** The playing entry first, then any queue entry, then the pool. */
    private fun replace(
        videoId: String,
        other: MusicTrack,
    ): Boolean {
        val manager = EnhancedMusicPlayerManager
        val queue = manager.queue.value
        val index =
            manager.currentQueueIndex.value.takeIf { queue.getOrNull(it)?.videoId == videoId }
                ?: queue.indexOfFirst { it.videoId == videoId }
        if (index >= 0) return manager.replaceQueueTrack(index, videoId, other, showsVideo = false)
        return manager.replaceAutomixItem(videoId, other)
    }
}
