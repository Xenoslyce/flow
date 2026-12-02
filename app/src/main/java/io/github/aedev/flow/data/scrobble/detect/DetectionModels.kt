package io.github.aedev.flow.data.scrobble.detect

/** What the player should do with a playing video before any scrobble goes out. */
enum class ScrobbleDecision {
    /** The video looks like music but is unconfirmed: show the confirmation prompt. */
    SHOULD_ASK,

    /** Podcast, episode, commentary or view-count junk: never scrobble and never prompt. */
    NO,

    /** No prompt: an override already answers it, or the item is out of scope. */
    SKIP,
}

/** How strong the evidence behind a [ScrobbleDecision] is. */
enum class DetectionConfidence {
    HIGH,
    MEDIUM,
    LOW,
}

/** The strongest reason for a detection; diagnostics only, never artist or title metadata. */
enum class DetectionSignal {
    MARKED_MUSIC,
    OUT_OF_SCOPE,
    GOOGLE_MUSIC_CATEGORY,
    GOOGLE_MUSIC_VIDEO_TYPE,
    GOOGLE_PODCAST_VIDEO_TYPE,
    GOOGLE_PODCAST_SHOW,
    OFFICIAL_MUSIC_TAG,
    ARTIST_TITLE_UPLOAD,
    CHANNEL_ARTIST_BADGE,
    TOPIC_OR_VEVO_CHANNEL,
    YOUTUBE_MUSIC_ITEM,
    PODCAST_OR_EPISODE,
    VIEW_COUNT_ARTIST,
    FULL_TITLE_ARTIST,
    NO_SIGNAL,
}

/** A pure detection result; none of it is persisted or sent to a scrobbling service. */
data class MusicDetection(
    val decision: ScrobbleDecision,
    val confidence: DetectionConfidence,
    val signal: DetectionSignal,
)
