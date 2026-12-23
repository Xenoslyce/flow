package io.github.aedev.flow.player.stats

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.aedev.flow.R
import io.github.aedev.flow.player.analytics.AutoplayPictureTrace
import io.github.aedev.flow.player.analytics.VideoStartupTrace
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private const val BITS_PER_KBIT = 1_000.0
private const val BITS_PER_MBIT = 1_000_000.0
private const val MS_PER_SECOND = 1_000.0
private const val PERCENT = 100
private const val HZ_PER_KHZ = 1_000.0

/** One moment of what the video player is doing, as "Stats for nerds" shows it. */
@Immutable
internal data class PlayerStatsSnapshot(
    val device: String,
    val videoId: String,
    val kind: String,
    val client: String?,
    val video: VideoStats?,
    val decoder: String?,
    val audio: AudioStats?,
    val volume: Float,
    val gainDb: Float?,
    val speed: Float,
    val skipSilence: Boolean,
    val bandwidthBitsPerSecond: Long,
    val bufferedMs: Long,
    val viewportWidth: Int,
    val viewportHeight: Int,
    val droppedFrames: Int,
    val renderedFrames: Int,
    /** How long this video took from the tap to its first frame, when it was opened by a tap. */
    val startup: VideoStartupTrace.Legs? = null,
    /** What happened to this video's picture, when the player moved to it by itself. */
    val autoplayPicture: AutoplayPictureTrace.Report? = null,
) {
    @Immutable
    data class VideoStats(
        val id: String?,
        val codec: String?,
        val width: Int,
        val height: Int,
        val frameRate: Float,
    )

    @Immutable
    data class AudioStats(
        val id: String?,
        val codec: String?,
        val bitrate: Int,
        val sampleRate: Int,
    )
}

@Immutable
internal data class PlayerStatLine(
    @param:StringRes val label: Int,
    val value: String,
    @param:StringRes val valueRes: Int? = null,
)

internal object PlayerStatsFormatter {
    private const val UNKNOWN = "-"

    fun lines(snapshot: PlayerStatsSnapshot): List<PlayerStatLine> =
        listOf(
            PlayerStatLine(R.string.stats_device, snapshot.device),
            PlayerStatLine(R.string.stats_video_id, videoId(snapshot)),
            PlayerStatLine(R.string.stats_video, snapshot.video?.let(::video) ?: UNKNOWN),
            PlayerStatLine(R.string.stats_decoder, snapshot.decoder ?: UNKNOWN),
            PlayerStatLine(R.string.stats_audio, snapshot.audio?.let(::audio) ?: UNKNOWN),
            PlayerStatLine(R.string.stats_volume, volume(snapshot)),
            PlayerStatLine(R.string.stats_speed, speed(snapshot.speed)),
            PlayerStatLine(
                R.string.stats_skip_silence,
                if (snapshot.skipSilence) "on" else "off",
                if (snapshot.skipSilence) R.string.on else R.string.off,
            ),
            PlayerStatLine(R.string.stats_bandwidth, bandwidth(snapshot.bandwidthBitsPerSecond)),
            PlayerStatLine(R.string.stats_buffered, String.format(Locale.US, "%.1f s", snapshot.bufferedMs / MS_PER_SECOND)),
            PlayerStatLine(R.string.stats_viewport, viewport(snapshot)),
            PlayerStatLine(R.string.stats_dropped_frames, "${snapshot.droppedFrames} / ${snapshot.renderedFrames}"),
            PlayerStatLine(R.string.stats_startup, snapshot.startup?.let(::startup) ?: UNKNOWN),
            PlayerStatLine(R.string.stats_autoplay_picture, snapshot.autoplayPicture?.let(::autoplayPicture) ?: UNKNOWN),
        )

    /**
     * "0.04 s, gapless; first 3 s: drawn 180, fed 182, ..." for a picture that came by itself, and
     * the same with what was done about it ("resync") for one that didn't.
     */
    private fun autoplayPicture(report: AutoplayPictureTrace.Report): String {
        val head = (report.pictureMs?.let(::seconds) ?: "no picture yet") + ", " + report.path
        val outcome =
            when (report.outcome) {
                AutoplayPictureTrace.Outcome.ON_TIME -> null
                AutoplayPictureTrace.Outcome.MARKED -> "frames were under the thumbnail"
                AutoplayPictureTrace.Outcome.RESYNC -> "resync"
                AutoplayPictureTrace.Outcome.RELOAD -> "reload"
                AutoplayPictureTrace.Outcome.NOTHING -> "nothing to fix it with"
            }
        val evidence =
            report.evidence?.let { e ->
                val c = e.counts
                "first ${window(e.windowMs)}: drawn ${c.drawn}, fed ${c.fed}, skipped ${c.skipped}, dropped ${c.dropped}, " +
                    "to keyframe ${c.toKeyframe}, decoder starts ${c.decoderStarts}, " +
                    "video ${if (e.videoSelected) "on" else "off"}, surface ${if (e.surfaceValid) "ok" else "none"}" +
                    if (e.markOnAnotherVideo) ", frame marked for another video" else ""
            }
        return listOfNotNull(listOfNotNull(head, outcome).joinToString(", "), evidence).joinToString("; ")
    }

    /** A watch window as "3 s" or "1.5 s". */
    private fun window(ms: Long): String = if (ms % 1_000L == 0L) "${ms / 1_000L} s" else String.format(Locale.ROOT, "%.1f s", ms / 1_000.0)

    /** "1.84 s: streams 1.21 s, setup 0.03 s, picture 0.60 s", each leg left out when it wasn't seen. */
    private fun startup(legs: VideoStartupTrace.Legs): String {
        val setup =
            if (legs.resolveMs != null && legs.prepareToFrameMs != null) {
                (legs.totalMs - legs.resolveMs - legs.prepareToFrameMs).coerceAtLeast(0L)
            } else {
                null
            }
        val parts =
            listOfNotNull(
                legs.resolveMs?.let { "streams ${seconds(it)}" },
                setup?.let { "setup ${seconds(it)}" },
                legs.prepareToFrameMs?.let { "picture ${seconds(it)}" },
            )
        return seconds(legs.totalMs) + if (parts.isEmpty()) "" else ": " + parts.joinToString(", ")
    }

    private fun seconds(ms: Long): String = String.format(Locale.US, "%.2f s", ms / MS_PER_SECOND)

    private fun viewport(snapshot: PlayerStatsSnapshot): String =
        if (snapshot.viewportWidth > 0 && snapshot.viewportHeight > 0) {
            "${snapshot.viewportWidth}x${snapshot.viewportHeight}"
        } else {
            UNKNOWN
        }

    private fun videoId(snapshot: PlayerStatsSnapshot): String =
        listOfNotNull(snapshot.videoId, "[${snapshot.kind}]", snapshot.client).joinToString(" ")

    private fun video(stats: PlayerStatsSnapshot.VideoStats): String {
        val frameRate =
            stats.frameRate
                .takeIf { it > 0f }
                ?.let { "@%.0f".format(Locale.US, it) }
                .orEmpty()
        return listOfNotNull(stats.id, stats.codec, "${stats.width}x${stats.height}$frameRate").joinToString(" ")
    }

    private fun audio(stats: PlayerStatsSnapshot.AudioStats): String =
        listOfNotNull(
            stats.id,
            stats.codec,
            stats.bitrate.takeIf { it > 0 }?.let { "%.0f kbps".format(Locale.US, it / BITS_PER_KBIT) },
            stats.sampleRate.takeIf { it > 0 }?.let { "%.1f kHz".format(Locale.US, it / HZ_PER_KHZ) },
        ).joinToString(" ")

    private fun volume(snapshot: PlayerStatsSnapshot): String {
        val percent = "${(snapshot.volume * PERCENT).toInt()}%"
        val gain = snapshot.gainDb ?: return percent
        return "$percent ${"%+.1f dB".format(Locale.US, gain)}"
    }

    private fun speed(speed: Float): String =
        BigDecimal
            .valueOf(speed.toDouble())
            .setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString() + "×"

    private fun bandwidth(bitsPerSecond: Long): String =
        if (bitsPerSecond >= BITS_PER_MBIT) {
            "%.1f Mbps".format(Locale.US, bitsPerSecond / BITS_PER_MBIT)
        } else {
            "%.0f kbps".format(Locale.US, bitsPerSecond / BITS_PER_KBIT)
        }
}
