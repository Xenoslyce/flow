/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.ui.theme.FlowNextDimensions
import io.github.aedev.flow.ui.theme.FlowNextStandardMotion
import io.github.aedev.flow.ui.theme.LocalFlowNextUi
import io.github.aedev.flow.ui.theme.LocalGraphite

/**
 * The single filter chip for every surface: home feed chips, search filters, browse tabs,
 * library content filters. Selection shows through the shape and the fill, with no check, so a
 * chip keeps its width when it is picked.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FlowFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowNextStandardMotion {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = {
                Text(
                    // Fork: Graphite's chips read as mono key labels, in capitals.
                    text = if (LocalGraphite.current) label.uppercase() else label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            shapes =
                if (LocalFlowNextUi.current) {
                    FilterChipDefaults.shapes(
                        RoundedCornerShape(8.dp),
                        RoundedCornerShape(8.dp),
                        RoundedCornerShape(8.dp),
                    )
                } else {
                    FilterChipDefaults.shapes()
                },
            modifier = if (LocalFlowNextUi.current) modifier.height(FlowNextDimensions.FilterChipHeight) else modifier,
        )
    }
}

/**
 * A filter chip that opens a menu instead of toggling. [selected] marks that a non-default option is
 * active; the chevron tells it apart from a chip that toggles.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FlowDropdownFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowNextStandardMotion {
        FilterChip(
            selected = selected,
            onClick = onClick,
            label = {
                Text(
                    // Fork: Graphite's chips read as mono key labels, in capitals.
                    text = if (LocalGraphite.current) label.uppercase() else label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            shapes =
                if (LocalFlowNextUi.current) {
                    FilterChipDefaults.shapes(
                        RoundedCornerShape(8.dp),
                        RoundedCornerShape(8.dp),
                        RoundedCornerShape(8.dp),
                    )
                } else {
                    FilterChipDefaults.shapes()
                },
            modifier = if (LocalFlowNextUi.current) modifier.height(FlowNextDimensions.FilterChipHeight) else modifier,
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize),
                )
            },
        )
    }
}
