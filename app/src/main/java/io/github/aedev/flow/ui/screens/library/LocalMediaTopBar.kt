package io.github.aedev.flow.ui.screens.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar

@Composable
internal fun LocalMediaTopBar(
    title: String,
    onBack: (() -> Unit)?,
    selectionMode: Boolean,
    canSelect: Boolean,
    showGridToggle: Boolean,
    asGrid: Boolean,
    onSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    FlowTopBar(
        title = title,
        onBack = onBack,
        crowded = true,
        actions = {
            if (selectionMode) {
                IconButton(
                    onClick = onSelectAll,
                ) { Icon(Icons.Default.SelectAll, contentDescription = stringResource(R.string.select_all)) }
                return@FlowTopBar
            }
            if (showGridToggle) {
                IconButton(onClick = onToggleGrid) {
                    Icon(
                        imageVector = if (asGrid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                        contentDescription = stringResource(if (asGrid) R.string.local_list_view else R.string.local_grid_view),
                    )
                }
            }
            if (canSelect) {
                IconButton(
                    onClick = onSelect,
                ) { Icon(Icons.Default.Checklist, contentDescription = stringResource(R.string.select_videos)) }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings_local_media_title))
            }
        },
    )
}
