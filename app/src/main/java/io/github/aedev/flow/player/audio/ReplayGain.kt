package io.github.aedev.flow.player.audio

import kotlin.math.abs

/**
 * A file's ReplayGain in dB, against the ReplayGain 2.0 reference of -18 LUFS. Read from
 * `REPLAYGAIN_TRACK_GAIN` and `REPLAYGAIN_ALBUM_GAIN` ("-6.48 dB"), or from Opus's
 * `R128_TRACK_GAIN` and `R128_ALBUM_GAIN` (Q7.8 integers against -23 LUFS).
 */
data class ReplayGainTags(
    val trackDb: Float?,
    val albumDb: Float?,
) {
    companion object {
        private const val TRACK = "REPLAYGAIN_TRACK_GAIN"
        private const val ALBUM = "REPLAYGAIN_ALBUM_GAIN"
        private const val R128_TRACK = "R128_TRACK_GAIN"
        private const val R128_ALBUM = "R128_ALBUM_GAIN"
        private const val Q78_ONE = 256f

        // R128 levels to -23 LUFS, five decibels below ReplayGain's -18.
        private const val R128_TO_REPLAYGAIN_DB = 5f

        // Anything bigger is a broken tag, not a gain.
        private const val MAX_ABS_DB = 64f
        private val DECIBELS = Regex("""^\s*([+-]?(?:\d+(?:[.,]\d*)?|[.,]\d+))""")

        /** From tag names and values in any case, as the file lists them; null when none holds a gain. */
        fun parse(tags: Iterable<Pair<String, String>>): ReplayGainTags? {
            var track: Float? = null
            var album: Float? = null
            var r128Track: Float? = null
            var r128Album: Float? = null
            for ((name, value) in tags) {
                when (name.trim().uppercase()) {
                    TRACK -> track = track ?: decibels(value)
                    ALBUM -> album = album ?: decibels(value)
                    R128_TRACK -> r128Track = r128Track ?: r128(value)
                    R128_ALBUM -> r128Album = r128Album ?: r128(value)
                }
            }
            val found = ReplayGainTags(trackDb = track ?: r128Track, albumDb = album ?: r128Album)
            return found.takeIf { it.trackDb != null || it.albumDb != null }
        }

        internal fun decibels(value: String): Float? =
            DECIBELS
                .find(value.replace('−', '-'))
                ?.groupValues
                ?.get(1)
                ?.replace(',', '.')
                ?.toFloatOrNull()
                ?.takeIf { abs(it) <= MAX_ABS_DB }

        internal fun r128(value: String): Float? =
            value
                .trim()
                .toIntOrNull()
                ?.let { it / Q78_ONE + R128_TO_REPLAYGAIN_DB }
                ?.takeIf { abs(it) <= MAX_ABS_DB }
    }
}

/** Which of a file's two gains to use. [AUTO] keeps an album's own dynamics when it plays in order. */
enum class ReplayGainMode {
    OFF,
    AUTO,
    TRACK,
    ALBUM,
    ;

    companion object {
        fun fromString(name: String?): ReplayGainMode = entries.firstOrNull { it.name == name } ?: AUTO
    }
}

/** How files on this device are levelled. [preampDb] 0 plays them at the level of streamed songs. */
data class ReplayGainSettings(
    val mode: ReplayGainMode = ReplayGainMode.AUTO,
    val preampDb: Float = 0f,
    val untaggedDb: Float = 0f,
)

/** ReplayGain for files on this device, levelled to match [LoudnessGain]'s streamed songs. */
object ReplayGain {
    /** ReplayGain levels to -18 LUFS and streamed songs go to -14 LKFS, 4 dB louder. */
    const val STREAM_MATCH_DB = 4f
    val PREAMP_RANGE = -6f..6f
    val UNTAGGED_RANGE = -12f..0f
    private const val MIN_GAIN_DB = -24f

    /**
     * The gain for a file with [tags], or null to play it as it is. Like streamed songs, files are only
     * ever turned down: the player's volume can't go above 1, and a boost could clip.
     */
    fun gainDb(
        tags: ReplayGainTags?,
        settings: ReplayGainSettings,
        shuffled: Boolean,
    ): Float? {
        val preferAlbum =
            when (settings.mode) {
                ReplayGainMode.OFF -> return null
                ReplayGainMode.AUTO -> !shuffled
                ReplayGainMode.TRACK -> false
                ReplayGainMode.ALBUM -> true
            }
        val tagged = if (preferAlbum) tags?.albumDb ?: tags?.trackDb else tags?.trackDb ?: tags?.albumDb
        val gainDb = tagged?.let { it + STREAM_MATCH_DB + settings.preampDb } ?: settings.untaggedDb
        // Adding 0 turns -0 into 0.
        return gainDb.coerceIn(MIN_GAIN_DB, 0f) + 0f
    }

    /** Fork: streamed songs are levelled to -14 LKFS ([LoudnessGain]). */
    const val STREAM_LKFS = -14f

    /** Fork: a file plays a dB above streamed songs: a file a touch loud beats one a touch quiet. */
    const val FILE_LEAN_DB = 1f

    /** Fork: the most a quiet file is lifted, on the equalizer, whose soft knee keeps the peaks from clipping. */
    const val FILE_MAX_LIFT_DB = LoudnessGain.SMART_MAX_GAIN_DB

    /**
     * Fork: the gain for a file on this device, or null to play it as it is. Its ReplayGain [tags]
     * come first; a file with none goes by [measuredLkfs], Flow's own measure of it ([LoudnessMeter]),
     * and until that is known by the level set for untagged files. Unlike [gainDb], a quiet file is
     * lifted, up to [FILE_MAX_LIFT_DB], so it plays as loud as the streamed songs around it.
     */
    fun fileGainDb(
        tags: ReplayGainTags?,
        measuredLkfs: Float?,
        settings: ReplayGainSettings,
        shuffled: Boolean,
    ): Float? {
        val preferAlbum =
            when (settings.mode) {
                ReplayGainMode.OFF -> return null
                ReplayGainMode.AUTO -> !shuffled
                ReplayGainMode.TRACK -> false
                ReplayGainMode.ALBUM -> true
            }
        val tagged = if (preferAlbum) tags?.albumDb ?: tags?.trackDb else tags?.trackDb ?: tags?.albumDb
        val levelled =
            tagged?.let { it + STREAM_MATCH_DB } ?: measuredLkfs?.let { STREAM_LKFS - it }
                ?: return settings.untaggedDb.coerceIn(MIN_GAIN_DB, 0f) + 0f
        return (levelled + FILE_LEAN_DB + settings.preampDb).coerceIn(MIN_GAIN_DB, FILE_MAX_LIFT_DB) + 0f
    }
}
