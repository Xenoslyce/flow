package io.github.aedev.flow.data.audio.eq

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OutputEqAssignmentsTest {
    private val graphic = EqPreset("user:g", "Buds", GraphicEq.curveOf(List(10) { if (it < 2) 4.0 else 0.0 }), mode = EqMode.GRAPHIC)
    private val parametric = EqPreset("user:p", "Desk", EqCurve(bands = listOf(EqBand(1_000.0, -3.0))))
    private val base = EqState(userPresets = listOf(graphic, parametric))

    @Test
    fun `an output without a choice leaves the equalizer alone`() {
        assertThat(base.forOutput(null)).isSameInstanceAs(base)
    }

    @Test
    fun `an output set to off turns the equalizer off and keeps the rest`() {
        val state = base.forOutput(OutputEqAssignment("Phone speaker", OutputKind.SPEAKER, presetId = null))

        assertThat(state.enabled).isFalse()
        assertThat(state.copy(enabled = true)).isEqualTo(base)
    }

    @Test
    fun `a graphic preset switches the mode and plays on the sliders`() {
        val state = base.copy(enabled = false).forOutput(OutputEqAssignment("Buds", OutputKind.BLUETOOTH, graphic.id))

        assertThat(state.enabled).isTrue()
        assertThat(state.mode).isEqualTo(EqMode.GRAPHIC)
        assertThat(state.graphic.presetId).isEqualTo(graphic.id)
        assertThat(state.graphic.curve).isEqualTo(graphic.curve)
    }

    @Test
    fun `a built-in preset plays as parametric`() {
        val start = base.copy(mode = EqMode.GRAPHIC)
        val rock = BuiltInEqPresets.all.last().id

        val state = start.forOutput(OutputEqAssignment("Wired headphones", OutputKind.WIRED, rock))

        assertThat(state.mode).isEqualTo(EqMode.PARAMETRIC)
        assertThat(state.parametric.presetId).isEqualTo(rock)
    }

    @Test
    fun `the preset already playing keeps its unsaved edits`() {
        val playing = base.selectPreset(parametric.id)
        val edited = playing.withActiveCurve(EqCurve(bands = listOf(EqBand(2_000.0, 5.0))))

        val state = edited.forOutput(OutputEqAssignment("Desk DAC", OutputKind.USB, parametric.id))

        assertThat(state).isEqualTo(edited)
    }

    @Test
    fun `a deleted preset changes nothing`() {
        assertThat(base.forOutput(OutputEqAssignment("Buds", OutputKind.BLUETOOTH, "user:gone"))).isSameInstanceAs(base)
    }

    @Test
    fun `named outputs are told apart by name and the rest by kind`() {
        val buds = OutputDevice("bluetooth:Pixel Buds", OutputKind.BLUETOOTH, "Pixel Buds")
        assertThat(OutputDevice.of(OutputKind.BLUETOOTH, " Pixel Buds ")).isEqualTo(buds)
        assertThat(OutputDevice.of(OutputKind.BLUETOOTH, "")).isNull()
        assertThat(OutputDevice.of(OutputKind.USB, null)).isNull()
        assertThat(OutputDevice.of(OutputKind.SPEAKER, "Pixel 9")?.key).isEqualTo("speaker")
        assertThat(OutputDevice.of(OutputKind.WIRED, null)?.key).isEqualTo("wired")
    }

    @Test
    fun `choices survive a round trip and anything unreadable is empty`() {
        val choices =
            mapOf(
                "speaker" to OutputEqAssignment("", OutputKind.SPEAKER, null),
                "bluetooth:Pixel Buds" to OutputEqAssignment("Pixel Buds", OutputKind.BLUETOOTH, graphic.id),
            )

        assertThat(OutputEqAssignmentsJson.decode(OutputEqAssignmentsJson.encode(choices))).isEqualTo(choices)
        assertThat(OutputEqAssignmentsJson.decode("not json")).isEmpty()
        assertThat(OutputEqAssignmentsJson.decode(null)).isEmpty()
    }
}
