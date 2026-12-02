package io.github.aedev.flow.data.audio.eq

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GraphicEqFormatTest {
    @Test
    fun `text without a GraphicEQ line is left to the parametric reader`() {
        assertThat(GraphicEqFormat.parse("Preamp: -2 dB\nFilter 1: ON PK Fc 60 Hz Gain 4 dB Q 0.7")).isNull()
        assertThat(GraphicEqFormat.parse("GraphicEQ: ; nonsense")).isNull()
    }

    @Test
    fun `a flat line becomes flat sliders with its level in the preamp`() {
        val result = GraphicEqFormat.parse("GraphicEQ: 20 -6.2; 1000 -6.2; 20000 -6.2")!!

        assertThat(result.graphicPoints).isEqualTo(3)
        assertThat(result.curve.bands.map { it.frequency }).isEqualTo(GraphicEq.FREQUENCIES)
        assertThat(GraphicEq.gainsOf(result.curve)).containsExactlyElementsIn(List(10) { 0.0 })
        assertThat(result.curve.preamp).isWithin(1e-9).of(-6.2)
    }

    @Test
    fun `a bass lift lands on the low sliders and leaves the top flat`() {
        val result = GraphicEqFormat.parse("GraphicEQ: 20 6; 80 6; 250 0; 20000 0")!!
        val gains = GraphicEq.gainsOf(result.curve)

        assertThat(gains[0]).isGreaterThan(4.0)
        assertThat(gains[1]).isGreaterThan(3.0)
        assertThat(gains.subList(5, 10).map { kotlin.math.abs(it) }.max()).isAtMost(0.5)
        assertThat(result.curve.preamp).isWithin(1e-9).of(0.0)
    }

    @Test
    fun `points join in straight lines on a log scale and hold beyond the ends`() {
        val (points, bad) = GraphicEqFormat.pointsOf(" 1000 10; 100 0 ")

        assertThat(bad).isEqualTo(0)
        assertThat(points.map { it.frequency }).containsExactly(100.0, 1_000.0).inOrder()
        assertThat(GraphicEqFormat.interpolate(points, 316.227766)).isWithin(1e-3).of(5.0)
        assertThat(GraphicEqFormat.interpolate(points, 20.0)).isEqualTo(0.0)
        assertThat(GraphicEqFormat.interpolate(points, 20_000.0)).isEqualTo(10.0)
    }

    @Test
    fun `unreadable pairs are counted and the rest still import`() {
        val result = GraphicEqFormat.parse("GraphicEQ: 20 1; abc 2; 0 3; 500; 20000 1,5; 1,000 1")!!

        assertThat(result.graphicPoints).isEqualTo(3)
        assertThat(result.skippedFilters).isEqualTo(3)
    }

    @Test
    fun `a preamp line next to the curve adds to its level`() {
        val result = GraphicEqFormat.parse("Preamp: -3 dB\nGraphicEQ: 20 -1; 20000 -1")!!

        assertThat(result.curve.preamp).isWithin(1e-9).of(-4.0)
        assertThat(GraphicEq.gainsOf(result.curve)).containsExactlyElementsIn(List(10) { 0.0 })
    }

    @Test
    fun `an imported curve becomes a graphic preset and plays on the sliders`() {
        val curve = GraphicEq.curveOf(listOf(3.0, 2.0, 1.0, 0.0, 0.0, 0.0, 0.0, -1.0, -2.0, -3.0), preamp = -2.0)

        val state = EqState().importGraphicPreset("g1", "Headphones", curve)

        assertThat(state.mode).isEqualTo(EqMode.GRAPHIC)
        assertThat(state.userPresets.single().mode).isEqualTo(EqMode.GRAPHIC)
        assertThat(state.userPresets.single().imported).isTrue()
        assertThat(state.graphic.presetId).isEqualTo("g1")
        assertThat(state.graphic.curve).isEqualTo(curve)
        assertThat(state.isEdited).isFalse()
    }
}
