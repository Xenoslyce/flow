package io.github.aedev.flow.ui.screens.equalizer

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cable
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.audio.eq.BuiltInEqPresets
import io.github.aedev.flow.data.audio.eq.EqState
import io.github.aedev.flow.data.audio.eq.OutputDevice
import io.github.aedev.flow.data.audio.eq.OutputDeviceEq
import io.github.aedev.flow.data.audio.eq.OutputEqAssignment
import io.github.aedev.flow.data.audio.eq.OutputKind
import io.github.aedev.flow.ui.components.shared.FlowChoice
import io.github.aedev.flow.ui.components.shared.FlowChoiceDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

private const val KEEP = "fork:keep"
private const val OFF = "fork:off"

@HiltViewModel
class OutputEqViewModel
    @Inject
    constructor(
        private val outputs: OutputDeviceEq,
    ) : ViewModel() {
        val current: StateFlow<OutputDevice?> = outputs.current
        val assignments: StateFlow<Map<String, OutputEqAssignment>> = outputs.assignments

        fun choose(
            device: OutputDevice,
            choice: String,
        ) {
            when (choice) {
                KEEP -> outputs.forget(device.key)
                OFF -> outputs.assign(device, null)
                else -> outputs.assign(device, choice)
            }
        }
    }

/**
 * Fork: which preset each output plays, as in Poweramp. The output playing now comes first, then every
 * other output that has a choice. Hidden until Flow knows an output.
 */
@Composable
internal fun EqualizerOutputsSection(
    state: EqState,
    viewModel: OutputEqViewModel = hiltViewModel(),
) {
    val current by viewModel.current.collectAsStateWithLifecycle()
    val assignments by viewModel.assignments.collectAsStateWithLifecycle()
    val devices =
        buildList {
            current?.let(::add)
            assignments.forEach { (key, assignment) ->
                if (key != current?.key) add(OutputDevice(key, assignment.kind, assignment.name))
            }
        }
    if (devices.isEmpty()) return
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }

    Column {
        FlowSectionHeader(stringResource(R.string.eq_outputs_section))
        FlowRowGroup {
            devices.forEachIndexed { index, device ->
                FlowNavRow(
                    title = outputName(device),
                    supportingText = if (device.key == current?.key) stringResource(R.string.eq_outputs_now) else null,
                    trailingText = choiceLabel(assignments[device.key], state),
                    onClick = { choosing = device.key },
                    leadingIcon = outputIcon(device.kind),
                    shape = flowRowGroupShape(index, devices.size),
                )
            }
        }
    }

    val device = devices.firstOrNull { it.key == choosing } ?: return
    // The user's presets first, then the built-ins, as on the presets page.
    val options =
        listOf(
            FlowChoice(KEEP, stringResource(R.string.eq_outputs_keep), stringResource(R.string.eq_outputs_keep_desc)),
            FlowChoice(OFF, stringResource(R.string.eq_outputs_off)),
        ) + state.userPresets.map { FlowChoice(it.id, it.name) } +
            BuiltInEqPresets.all.map { FlowChoice(it.id, stringResource(it.nameRes)) }
    FlowChoiceDialog(
        title = outputName(device),
        description = stringResource(R.string.eq_outputs_desc),
        options = options,
        selected = assignments[device.key]?.let { it.presetId ?: OFF } ?: KEEP,
        onSelect = { viewModel.choose(device, it) },
        onDismiss = { choosing = null },
    )
}

@Composable
private fun outputName(device: OutputDevice): String =
    when (device.kind) {
        OutputKind.SPEAKER -> stringResource(R.string.eq_output_speaker)
        OutputKind.WIRED -> stringResource(R.string.eq_output_wired)
        OutputKind.LINE -> stringResource(R.string.eq_output_line)
        OutputKind.HDMI -> stringResource(R.string.eq_output_hdmi)
        OutputKind.BLUETOOTH, OutputKind.USB -> device.name
    }

private fun outputIcon(kind: OutputKind): ImageVector =
    when (kind) {
        OutputKind.SPEAKER -> Icons.Outlined.Speaker
        OutputKind.WIRED -> Icons.Outlined.Headphones
        OutputKind.BLUETOOTH -> Icons.Outlined.Bluetooth
        OutputKind.USB -> Icons.Outlined.Usb
        OutputKind.LINE -> Icons.Outlined.Cable
        OutputKind.HDMI -> Icons.Outlined.Tv
    }

@Composable
private fun choiceLabel(
    assignment: OutputEqAssignment?,
    state: EqState,
): String {
    val id = assignment?.presetId
    val builtIn = BuiltInEqPresets.byId(id)?.nameRes
    val presetName = if (builtIn != null) stringResource(builtIn) else state.userPresets.firstOrNull { it.id == id }?.name
    return when {
        assignment == null -> stringResource(R.string.eq_outputs_keep)
        id == null -> stringResource(R.string.eq_outputs_off)
        else -> presetName ?: stringResource(R.string.eq_outputs_missing)
    }
}
