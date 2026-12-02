package io.github.aedev.flow.data.scrobble.detect

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.toMusicTrack
import io.github.aedev.flow.data.scrobble.override.MusicOverrides
import io.github.aedev.flow.innertube.models.BrowseEndpoint.BrowseEndpointContextSupportedConfigs.BrowseEndpointContextMusicConfig.Companion.MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE
import io.github.aedev.flow.innertube.models.response.PlayerResponse
import io.github.aedev.flow.innertube.pages.ChannelBadge

/**
 * Decides, without I/O or state, whether a playing video should reach the scrobbler. Overrides win
 * first, non-song rules win over every music hint, and an unmarked video with no evidence is a NO.
 *
 * Channel and uploader text is only a hint about the *kind* of video: yt-dlp warns that "- Topic"
 * names and official channels vary, so nothing here picks an artist or title from it. The caller
 * keeps using [io.github.aedev.flow.data.scrobble.override.VideoAsSong] for the credit.
 */
object MusicVideoDetector {
    fun detect(
        track: MusicTrack,
        overrides: MusicOverrides,
        video: Video? = null,
        player: PlayerResponse? = null,
        pageType: String? = null,
        channelBadge: ChannelBadge? = null,
    ): MusicDetection {
        if (track.title.isBlank() && track.artist.isBlank()) return unconfirmed()
        if (video?.isShort == true || video?.isLive == true || video?.isUpcoming == true) {
            return MusicDetection(ScrobbleDecision.SKIP, DetectionConfidence.LOW, DetectionSignal.OUT_OF_SCOPE)
        }
        if (overrides.marks(track.videoId, track.channelId.ifBlank { video?.channelId.orEmpty() })) {
            return MusicDetection(ScrobbleDecision.SKIP, DetectionConfidence.HIGH, DetectionSignal.MARKED_MUSIC)
        }

        if (GoogleMusicSignals.podcastVideoType(player)) {
            return MusicDetection(
                ScrobbleDecision.NO,
                DetectionConfidence.HIGH,
                DetectionSignal.GOOGLE_PODCAST_VIDEO_TYPE,
            )
        }
        if (pageType == MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE) {
            return MusicDetection(ScrobbleDecision.NO, DetectionConfidence.HIGH, DetectionSignal.GOOGLE_PODCAST_SHOW)
        }
        if (LastFmSignals.viewCountArtist(track)) {
            return MusicDetection(ScrobbleDecision.NO, DetectionConfidence.HIGH, DetectionSignal.VIEW_COUNT_ARTIST)
        }
        if (LastFmSignals.fullTitleArtist(track)) {
            return MusicDetection(ScrobbleDecision.NO, DetectionConfidence.HIGH, DetectionSignal.FULL_TITLE_ARTIST)
        }
        if (LastFmSignals.noSong(track, video)) {
            return MusicDetection(ScrobbleDecision.NO, DetectionConfidence.MEDIUM, DetectionSignal.PODCAST_OR_EPISODE)
        }

        if (GoogleMusicSignals.musicCategory(video, player)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.GOOGLE_MUSIC_CATEGORY,
            )
        }
        if (GoogleMusicSignals.songVideoType(player)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.GOOGLE_MUSIC_VIDEO_TYPE,
            )
        }
        if (LastFmSignals.officialMusicTag(track, video)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.OFFICIAL_MUSIC_TAG,
            )
        }
        val credit = LastFmSignals.splitArtist(track)
        if (credit != null && LastFmSignals.channelMatchesCredit(track, credit)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.ARTIST_TITLE_UPLOAD,
            )
        }
        if (GoogleMusicSignals.artistBadge(channelBadge, video)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.CHANNEL_ARTIST_BADGE,
            )
        }
        if (track.isVideoSong) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.HIGH,
                DetectionSignal.YOUTUBE_MUSIC_ITEM,
            )
        }
        if (LastFmSignals.uploadTag(track)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.MEDIUM,
                DetectionSignal.OFFICIAL_MUSIC_TAG,
            )
        }
        if (GoogleMusicSignals.topicChannel(track.artist)) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.MEDIUM,
                DetectionSignal.TOPIC_OR_VEVO_CHANNEL,
            )
        }
        if (video?.isMusic == true) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.MEDIUM,
                DetectionSignal.OFFICIAL_MUSIC_TAG,
            )
        }
        if (credit != null) {
            return MusicDetection(
                ScrobbleDecision.SHOULD_ASK,
                DetectionConfidence.MEDIUM,
                DetectionSignal.ARTIST_TITLE_UPLOAD,
            )
        }
        return unconfirmed()
    }

    /** [video] as the track the video player has, with its richer channel and category fields. */
    fun detect(
        video: Video,
        overrides: MusicOverrides,
        player: PlayerResponse? = null,
        pageType: String? = null,
        channelBadge: ChannelBadge? = null,
    ): MusicDetection = detect(video.toMusicTrack(), overrides, video, player, pageType, channelBadge)

    /** The decision alone, for callers that do not need the confidence or the reason. */
    fun decide(
        track: MusicTrack,
        overrides: MusicOverrides,
        video: Video? = null,
        player: PlayerResponse? = null,
        pageType: String? = null,
        channelBadge: ChannelBadge? = null,
    ): ScrobbleDecision = detect(track, overrides, video, player, pageType, channelBadge).decision

    private fun unconfirmed(): MusicDetection = MusicDetection(ScrobbleDecision.NO, DetectionConfidence.LOW, DetectionSignal.NO_SIGNAL)
}
