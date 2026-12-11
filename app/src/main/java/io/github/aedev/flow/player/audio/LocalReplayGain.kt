package io.github.aedev.flow.player.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import io.github.aedev.flow.data.localmedia.LocalMediaIds

/**
 * [ReplayGain] for the file a player is playing, from the tags its extractor read: Vorbis comments
 * (FLAC, Ogg, Opus), ID3 `TXXX` frames (MP3) and iTunes `----` atoms (M4A). The tags are read again
 * only when the player's tracks change, since the volume is set on every crossfade step. A file
 * with no tags goes by Flow's own measure of it ([io.github.aedev.flow.data.audio.FileLoudness]).
 */
@OptIn(UnstableApi::class)
class LocalReplayGain {
    private var readFrom: Tracks? = null
    private var tags: ReplayGainTags? = null

    /**
     * Only files on this device: they have no YouTube level, so their own tags stand in for it, or for
     * a file with none [measuredLkfs], Flow's own measure of it ([ReplayGain.fileGainDb]).
     */
    fun localFileGainDb(
        player: Player,
        settings: ReplayGainSettings,
        measuredLkfs: Float?,
    ): Float? {
        if (player.currentMediaItem?.mediaId?.let(LocalMediaIds::isLocal) != true) return null
        return ReplayGain.fileGainDb(tagsOf(player), measuredLkfs, settings, shuffled = player.shuffleModeEnabled)
    }

    /** Fork: the playing file's tracks are read and carry no ReplayGain tags, so Flow measures it. */
    fun needsMeasuring(player: Player): Boolean = !player.currentTracks.isEmpty && tagsOf(player) == null

    private fun tagsOf(player: Player): ReplayGainTags? {
        val tracks = player.currentTracks
        if (tracks !== readFrom) {
            readFrom = tracks
            tags = ReplayGainTags.parse(entriesOf(tracks))
        }
        return tags
    }

    companion object {
        private const val ID3_USER_TEXT = "TXXX"

        private fun entriesOf(tracks: Tracks): List<Pair<String, String>> {
            val format =
                tracks.groups.firstNotNullOfOrNull { group ->
                    if (group.type != C.TRACK_TYPE_AUDIO) return@firstNotNullOfOrNull null
                    (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
                } ?: return emptyList()
            val metadata = format.metadata ?: return emptyList()
            return (0 until metadata.length()).mapNotNull { tagOf(metadata.get(it)) }
        }

        /** A metadata entry as a tag name and value, for the entries a ReplayGain tag can be. */
        internal fun tagOf(entry: Metadata.Entry): Pair<String, String>? =
            when (entry) {
                is VorbisComment -> {
                    entry.key to entry.value
                }

                is TextInformationFrame -> {
                    val name = entry.description?.takeIf { entry.id == ID3_USER_TEXT }
                    val value = entry.values.firstOrNull()
                    if (name != null && value != null) name to value else null
                }

                is InternalFrame -> {
                    entry.description to entry.text
                }

                is MdtaMetadataEntry -> {
                    if (entry.typeIndicator == MdtaMetadataEntry.TYPE_INDICATOR_STRING) {
                        entry.key.substringAfterLast('.') to String(entry.value, Charsets.UTF_8)
                    } else {
                        null
                    }
                }

                else -> {
                    null
                }
            }
    }
}
