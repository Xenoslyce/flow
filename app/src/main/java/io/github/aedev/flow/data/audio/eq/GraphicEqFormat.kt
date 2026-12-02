package io.github.aedev.flow.data.audio.eq

import kotlin.math.ln

/**
 * Fork: reads EqualizerAPO's graphic equalizer line, `GraphicEQ: 20 -5.6; 21 -5.5; ...`, which AutoEQ
 * publishes as `GraphicEQ.txt` and Wavelet imports, and fits it onto the ten graphic bands.
 *
 * EqualizerAPO joins the points with straight lines on a log frequency scale and holds the first and
 * last gain outside them. Several GraphicEQ lines add up, and any `Preamp:` and `Filter` lines in the
 * same text play on top, as they would in an EqualizerAPO config.
 */
object GraphicEqFormat {
    private val PREFIX = Regex("^graphiceq\\s*:", RegexOption.IGNORE_CASE)
    private val NUMBER = Regex("^[-+]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+)$")
    private val THOUSANDS = Regex("^\\d{1,2},\\d{3}$")

    /** Beyond anything a real curve asks for; a typo past it would only swamp the fit. */
    private const val MAX_POINT_DB = 30.0
    private const val LEVEL_POINTS = 96

    internal data class Point(
        val frequency: Double,
        val gain: Double,
    )

    /** Null when the text has no GraphicEQ line with a usable point. */
    fun parse(text: String): AutoEqImport? {
        val lines = mutableListOf<List<Point>>()
        var skipped = 0
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (!PREFIX.containsMatchIn(line)) continue
            val (points, bad) = pointsOf(line.substringAfter(':'))
            skipped += bad
            if (points.isNotEmpty()) lines += points
        }
        if (lines.isEmpty()) return null
        val extra = AutoEqFormat.parse(text)
        val extraBands = extra?.curve?.bands.orEmpty()
        val response = { frequency: Double ->
            lines.sumOf { interpolate(it, frequency) } + EqFilterMath.magnitudeDb(extraBands, frequency)
        }
        // AutoEQ bakes its preamp into the points. The sliders sit around 0 dB instead, and the
        // level they lose goes to the preamp, which plays only when auto preamp is off.
        val level = median(List(LEVEL_POINTS) { response(EqFilterMath.frequencyAt(it.toDouble() / (LEVEL_POINTS - 1))) })
        val curve = GraphicEq.fitResponse((extra?.curve?.preamp ?: 0.0) + level) { response(it) - level }
        return AutoEqImport(
            curve = curve.sanitized(),
            skippedFilters = skipped + (extra?.skippedFilters ?: 0),
            ignoredLines = 0,
            truncatedFilters = extra?.truncatedFilters ?: 0,
            graphicPoints = lines.sumOf { it.size },
        )
    }

    /** One line's points by frequency, the last of any repeated frequency winning, and how many pairs were unreadable. */
    internal fun pointsOf(body: String): Pair<List<Point>, Int> {
        var bad = 0
        val points = mutableMapOf<Double, Double>()
        for (pair in body.split(';')) {
            val tokens = pair.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val frequency = tokens[0].toFrequency()
            val gain = tokens.getOrNull(1)?.toNumber()
            if (frequency == null || gain == null || !frequency.isFinite() || frequency <= 0.0 || !gain.isFinite()) {
                bad++
                continue
            }
            points[frequency] = gain.coerceIn(-MAX_POINT_DB, MAX_POINT_DB)
        }
        return points.entries.sortedBy { it.key }.map { Point(it.key, it.value) } to bad
    }

    /** The line's gain at [frequency]: straight between points on a log scale, flat beyond the ends. */
    internal fun interpolate(
        points: List<Point>,
        frequency: Double,
    ): Double {
        val first = points.first()
        val last = points.last()
        if (frequency <= first.frequency) return first.gain
        if (frequency >= last.frequency) return last.gain
        val upper = points.indexOfFirst { it.frequency >= frequency }
        val a = points[upper - 1]
        val b = points[upper]
        val t = ln(frequency / a.frequency) / ln(b.frequency / a.frequency)
        return a.gain + (b.gain - a.gain) * t
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    private fun String.toNumber(): Double? = if (NUMBER.matches(this)) replace(',', '.').toDoubleOrNull() else null

    /** "1,000" in a frequency is a thousands separator, as in [AutoEqFormat]. */
    private fun String.toFrequency(): Double? = if (THOUSANDS.matches(this)) replace(",", "").toDoubleOrNull() else toNumber()
}

/** Adds an imported GraphicEQ as a graphic preset and plays it on the ten sliders. */
fun EqState.importGraphicPreset(
    id: String,
    name: String,
    curve: EqCurve,
): EqState {
    val graphic = GraphicEq.curveOf(GraphicEq.gainsOf(curve), curve.sanitized().preamp)
    return copy(
        mode = EqMode.GRAPHIC,
        userPresets = userPresets + EqPreset(id = id, name = name, curve = graphic, mode = EqMode.GRAPHIC, imported = true),
    ).selectPreset(id)
}
