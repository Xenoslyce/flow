package io.github.aedev.flow.utils

import android.icu.text.CompactDecimalFormat
import android.icu.text.RelativeDateTimeFormatter
import java.text.ParsePosition
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.TemporalAccessor
import java.time.temporal.TemporalQueries
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Format a duration as `H:MM:SS` or `M:SS`.
 *
 * @param padMinutes when true the no-hours form is zero-padded (`MM:SS`), which is what the
 *   on-video player controls render; every other caller keeps the unpadded default.
 */
fun formatDuration(
    seconds: Int,
    padMinutes: Boolean = false,
): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60

    return when {
        hours > 0 -> String.format("%d:%02d:%02d", hours, minutes, secs)
        padMinutes -> String.format("%02d:%02d", minutes, secs)
        else -> String.format("%d:%02d", minutes, secs)
    }
}

fun formatDurationMillis(
    millis: Long,
    padMinutes: Boolean = false,
): String = formatDuration((millis / 1000L).toInt(), padMinutes)

/**
 * Format a multiplier as a compact label, e.g. `2x`, `1.5x`, `0.75x`.
 * Trailing zeros are trimmed and the value is clamped to `0.1..maxValue`.
 */
fun formatMultiplierLabel(
    value: Float,
    maxValue: Float = 10.0f,
): String {
    val clamped = value.coerceIn(0.1f, maxValue)
    return if (kotlin.math.abs(clamped - clamped.toInt()) < 0.01f) {
        "${clamped.toInt()}x"
    } else {
        val rounded = kotlin.math.round(clamped * 100f) / 100f
        "${rounded.toString().trimEnd('0').trimEnd('.')}x"
    }
}

fun formatViewCount(count: Long): String = formatCompactCount(count)

fun formatSubscriberCount(count: Long): String {
    if (count <= 0L) return ""
    return formatCompactCount(count)
}

private val CompactCounts =
    LocaleSlot<CompactDecimalFormat> { locale ->
        CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
    }

internal fun formatCompactCount(
    count: Long,
    locale: Locale = Locale.getDefault(),
): String = CompactCounts.use(locale) { it.format(count) }

/**
 * The ICU formatter behind every "3 days ago". Building one reads locale data, and the result is not
 * thread-safe, so each locale's is built once and [LocaleSlot] serialises access to it.
 */
private val RelativeTimes = LocaleSlot(RelativeDateTimeFormatter::getInstance)

/**
 * The forms an absolute date is read in, in UTC: the API's ISO timestamps, then a bare date at its
 * midnight. `uuuu` rather than `yyyy`, which a strict resolver reads as a year that needs an era.
 */
private val UtcDateForms =
    listOf(
        "uuuu-M-d'T'H:m:sXXX",
        "uuuu-M-d'T'H:m:sX",
        "uuuu-M-d'T'H:m:s.SSSXXX",
        "uuuu-M-d'T'H:m:s.SSSX",
        "uuuu-M-d'T'H:m:s.SSS",
        "uuuu-M-d'T'H:m:s",
        "uuuu-M-d",
    ).map(::dateForm)

/**
 * The forms a scheduled premiere date is written in. One without an offset is read in the device's
 * zone, which is what the same patterns read through `SimpleDateFormat` did.
 */
private val PremiereDateForms =
    listOf(
        "uuuu-M-d H:m",
        "uuuu-M-d'T'H:m:sXXX",
        "uuuu-M-d'T'H:m:sX",
        "uuuu-M-d'T'H:m:s.SSSXXX",
        "uuuu-M-d'T'H:m:s.SSSX",
        "uuuu-M-d'T'H:m:s.SSS",
        "uuuu-M-d'T'H:m:s",
        "uuuu-M-d",
    ).map(::dateForm)

private fun dateForm(pattern: String): DateTimeFormatter =
    DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern(pattern)
        .toFormatter(Locale.US)

/**
 * [text] read whole by [form], or null on any text it does not consume to the end. This is what
 * `SimpleDateFormat.parse(String)` required, so text only part of a form covers is not a date.
 */
private fun DateTimeFormatter.consume(text: String): TemporalAccessor? {
    val position = ParsePosition(0)
    val parsed = runCatching { parse(text, position) }.getOrNull() ?: return null
    return parsed.takeIf { position.index == text.length }
}

/** The moment a parsed form names, in [zone] when it carries no offset of its own. */
private fun TemporalAccessor.toInstantIn(zone: ZoneId): Instant? {
    val date = query(TemporalQueries.localDate()) ?: return null
    val time = query(TemporalQueries.localTime()) ?: LocalTime.MIDNIGHT
    val dateTime = LocalDateTime.of(date, time)
    val offset = query(TemporalQueries.offset())
    return if (offset != null) dateTime.toInstant(offset) else dateTime.atZone(zone).toInstant()
}

fun formatYouTubeRelativeTime(
    timestampMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault(),
): String =
    formatRelativeSpan(
        spanMillis = (nowMillis - timestampMillis).coerceAtLeast(0L),
        direction = RelativeDateTimeFormatter.Direction.LAST,
        locale = locale,
    )

/** "in 4 hours" for a moment still ahead: the mirror of [formatYouTubeRelativeTime]. */
fun formatTimeUntil(
    timestampMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault(),
): String =
    formatRelativeSpan(
        spanMillis = (timestampMillis - nowMillis).coerceAtLeast(0L),
        direction = RelativeDateTimeFormatter.Direction.NEXT,
        locale = locale,
    )

private fun formatRelativeSpan(
    spanMillis: Long,
    direction: RelativeDateTimeFormatter.Direction,
    locale: Locale,
): String {
    val seconds = spanMillis / 1000L
    val minutes = seconds / 60L
    val hours = minutes / 60L
    val days = hours / 24L
    val weeks = days / 7L
    val months = days / 30L
    val years = days / 365L

    return when {
        years > 0L -> {
            formatRelativeTime(years, RelativeDateTimeFormatter.RelativeUnit.YEARS, direction, locale)
        }

        months > 0L -> {
            formatRelativeTime(months, RelativeDateTimeFormatter.RelativeUnit.MONTHS, direction, locale)
        }

        weeks > 0L -> {
            formatRelativeTime(weeks, RelativeDateTimeFormatter.RelativeUnit.WEEKS, direction, locale)
        }

        days > 0L -> {
            formatRelativeTime(days, RelativeDateTimeFormatter.RelativeUnit.DAYS, direction, locale)
        }

        hours > 0L -> {
            formatRelativeTime(hours, RelativeDateTimeFormatter.RelativeUnit.HOURS, direction, locale)
        }

        minutes > 0L -> {
            formatRelativeTime(minutes, RelativeDateTimeFormatter.RelativeUnit.MINUTES, direction, locale)
        }

        else -> {
            RelativeTimes.use(locale) {
                it.format(
                    RelativeDateTimeFormatter.Direction.PLAIN,
                    RelativeDateTimeFormatter.AbsoluteUnit.NOW,
                )
            }
        }
    }
}

fun formatTimeAgo(
    dateString: String?,
    locale: Locale = Locale.getDefault(),
): String {
    if (dateString.isNullOrBlank()) return ""

    normalizeRelativeTimeText(dateString, locale)?.let { return it }
    if (dateString.contains("前")) return dateString

    val date = UtcDateForms.firstNotNullOfOrNull { form -> form.consume(dateString)?.toInstantIn(ZoneOffset.UTC) }

    if (date == null) return dateString

    return try {
        formatYouTubeRelativeTime(date.toEpochMilli(), locale = locale)
    } catch (e: Exception) {
        dateString
    }
}

/** `5 minutes ago` / `5m ago`, read once the text is known to be an age. */
private val RelativeAge =
    Regex(
        """(\d+)\s*(mo|sec|secs|second|seconds|min|mins|minute|minutes|hr|hrs|hour|hours|day|days|week|weeks|month|months|year|years|[smhdwy])\b""",
    )

private fun normalizeRelativeTimeText(
    value: String,
    locale: Locale,
): String? {
    val text = value.trim()
    val lower = text.lowercase(java.util.Locale.US)
    if (!lower.contains("ago") && !lower.contains("just now")) return null
    val prefix =
        when {
            lower.startsWith("streamed ") -> "Streamed"
            lower.startsWith("premiered ") -> "Premiered"
            else -> null
        }
    if (lower.contains("just now")) {
        val relative =
            RelativeTimes.use(locale) {
                it.format(
                    RelativeDateTimeFormatter.Direction.PLAIN,
                    RelativeDateTimeFormatter.AbsoluteUnit.NOW,
                )
            }
        return if (prefix != null) "$prefix $relative" else relative
    }

    val match = RelativeAge.find(lower) ?: return text
    val count = match.groupValues[1].toLongOrNull() ?: return text
    val unit =
        when (match.groupValues[2]) {
            "s", "sec", "secs", "second", "seconds" -> RelativeDateTimeFormatter.RelativeUnit.SECONDS
            "m", "min", "mins", "minute", "minutes" -> RelativeDateTimeFormatter.RelativeUnit.MINUTES
            "h", "hr", "hrs", "hour", "hours" -> RelativeDateTimeFormatter.RelativeUnit.HOURS
            "d", "day", "days" -> RelativeDateTimeFormatter.RelativeUnit.DAYS
            "w", "week", "weeks" -> RelativeDateTimeFormatter.RelativeUnit.WEEKS
            "mo", "month", "months" -> RelativeDateTimeFormatter.RelativeUnit.MONTHS
            "y", "year", "years" -> RelativeDateTimeFormatter.RelativeUnit.YEARS
            else -> return text
        }
    val relative = formatRelativeTime(count, unit, RelativeDateTimeFormatter.Direction.LAST, locale)
    return if (prefix != null) "$prefix $relative" else relative
}

private fun formatRelativeTime(
    value: Long,
    unit: RelativeDateTimeFormatter.RelativeUnit,
    direction: RelativeDateTimeFormatter.Direction,
    locale: Locale,
): String =
    RelativeTimes.use(locale) {
        it.format(
            value.toDouble(),
            direction,
            unit,
        )
    }

fun formatLikeCount(count: Int): String =
    when {
        count >= 1_000_000 -> "${(count / 1_000_000.0 * 10).roundToInt() / 10.0}M"
        count >= 1_000 -> "${(count / 1_000.0 * 10).roundToInt() / 10.0}K"
        else -> "$count"
    }

/**
 * Formats a scheduled premiere date string (from NewPipe extractor) into YouTube-style:
 * "Premieres M/d/yy, h:mm a"  e.g. "Premieres 4/1/26, 9:00 AM"
 *
 * Returns "Premieres soon" if the date cannot be parsed.
 */
fun formatPremiereDate(dateString: String): String? {
    if (dateString.isBlank()) return null
    return parsePremiereDate(dateString)?.time?.let(::formatPremiereDate)
}

/** `4/1/26, 9:00 AM`, in the device's zone read at call time so a zone change is honoured. */
private val PremiereOutput = DateTimeFormatter.ofPattern("M/d/yy, h:mm a", Locale.US)

fun formatPremiereDate(timestampMs: Long): String {
    val moment = Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault())
    return moment.format(PremiereOutput)
}

/** The form [formatPremiereDate] reads back, in the device's zone. */
fun premiereDateText(epochMs: Long): String = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(PREMIERE_DATE_FORMAT)

private val PREMIERE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun parsePremiereTimestamp(dateString: String): Long? = parsePremiereDate(dateString)?.time

private fun parsePremiereDate(dateString: String): java.util.Date? {
    if (dateString.isBlank()) return null
    return PremiereDateForms
        .firstNotNullOfOrNull { form -> form.consume(dateString)?.toInstantIn(ZoneId.systemDefault()) }
        ?.let(java.util.Date::from)
}
