package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.ui.theme.GraphiteKeyShape
import io.github.aedev.flow.ui.theme.keyFace
import io.github.aedev.flow.ui.theme.keyLift
import io.github.aedev.flow.ui.theme.keyMount
import io.github.aedev.flow.ui.theme.sunkFace

/**
 * Fork (Milestone 2): a switch as Graphite draws one (the launcher's TCAP): off, a raised key with a grey glyph; on,
 * sunk flush into a dark well with the glyph lit and a small accent marker in its corner. It snaps with a toggle
 * click rather than the plain key tap.
 */
@Composable
fun GraphiteSwitchKey(
    checked: Boolean,
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val lift by keyLift(down, sunk = checked)
    Box(
        modifier =
            modifier
                .keyMount(GraphiteKeyShape) { lift }
                .clip(GraphiteKeyShape)
                .then(
                    if (checked) {
                        Modifier.sunkFace(colors.surface, colors.surfaceContainerLowest, GraphiteKeyShape)
                    } else {
                        Modifier.keyFace(colors.surface, GraphiteKeyShape, graphite = true)
                    },
                ).toggleable(value = checked, interactionSource = interaction, indication = null, role = Role.Switch) { on ->
                    haptic.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    onClick()
                },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (checked) colors.onSurface else colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .size(6.dp)
                .background(if (checked) colors.primary else colors.onSurfaceVariant.copy(alpha = MARKER_OFF), CircleShape),
        )
    }
}

private const val MARKER_OFF = 0.3f
