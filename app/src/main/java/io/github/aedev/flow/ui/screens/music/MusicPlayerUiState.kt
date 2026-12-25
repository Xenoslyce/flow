package io.github.aedev.flow.ui.screens.music

import io.github.aedev.flow.data.local.AppearanceDefaults
import io.github.aedev.flow.data.local.LyricsAnimationStyle
import io.github.aedev.flow.data.local.LyricsBackgroundStyle
import io.github.aedev.flow.data.local.LyricsGlow
import io.github.aedev.flow.data.local.NamedMusicQueues
import io.github.aedev.flow.data.lyrics.LyricsCandidate
import io.github.aedev.flow.data.lyrics.LyricsEntry
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.RepeatMode

data class MusicPlayerUiState(
    val currentTrack: MusicTrack? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val playWhenReady: Boolean = false,
    val duration: Long = 0,
    val queue: List<MusicTrack> = emptyList(),
    val namedQueues: NamedMusicQueues = NamedMusicQueues(),
    val autoplaySuggestions: List<MusicTrack> = emptyList(),
    /** Why each radio song is there, by video id. */
    val radioReasons: Map<String, io.github.aedev.flow.player.radio.RadioWhy> = emptyMap(),
    val currentQueueIndex: Int = 0,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isLiked: Boolean = false,
    /** Fork (Milestone 2): the playing song has the player's thumbs-down. */
    val isDisliked: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
    val lyrics: String? = null,
    val syncedLyrics: List<LyricsEntry> = emptyList(),
    val isLyricsLoading: Boolean = false,
    val playingFrom: String = "",
    val endlessRadioEnabled: Boolean = true,
    val relatedContent: List<MusicTrack> = emptyList(),
    val isRelatedLoading: Boolean = false,
    val isRadioLoading: Boolean = false,
    val downloadedTrackIds: Set<String> = emptySet(),
    val lyricsProviderName: String = "",
    val lyricsSyncOffsetMs: Long = 0L,
    val lyricsTextAlign: String = AppearanceDefaults.LYRICS_TEXT_ALIGN,
    val lyricsShowTranslation: Boolean = true,
    val lyricsShowRomanization: Boolean = true,
    val lyricsAutoRomanize: Boolean = false,
    val lyricsRomanizationOnly: Boolean = false,
    val lyricsKeepScreenOn: Boolean = false,
    val lyricsBlurOtherLines: Boolean = AppearanceDefaults.LYRICS_BLUR_OTHER_LINES,
    val lyricsAnimationStyle: LyricsAnimationStyle = AppearanceDefaults.lyricsAnimation,
    val lyricsGlow: LyricsGlow = AppearanceDefaults.lyricsGlow,
    val lyricsBackground: LyricsBackgroundStyle = LyricsBackgroundStyle.SOLID,
    val lyricsCandidates: List<LyricsCandidate> = emptyList(),
    val isBrowsingLyrics: Boolean = false,
) {
    /**
     * Playing, or only buffering on the way to playing (a seek buffers even inside the loaded range). Motion
     * that follows playback keys off this, so a seek doesn't stop and restart it.
     */
    val isPlaybackActive: Boolean get() = isPlaying || (playWhenReady && isBuffering)
}
