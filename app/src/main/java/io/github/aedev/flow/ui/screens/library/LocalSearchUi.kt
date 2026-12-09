package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalSearchGroup
import io.github.aedev.flow.data.localmedia.LocalSearchPhase

/** Which search sections the viewer opened in full, kept across rotation. */
internal val LocalSearchGroupsSaver: Saver<Set<LocalSearchGroup>, Any> =
    listSaver(
        save = { groups -> groups.map(LocalSearchGroup::name) },
        restore = { names -> names.mapNotNull { name -> LocalSearchGroup.entries.firstOrNull { it.name == name } }.toSet() },
    )

/** The row under a capped search section: See all with its full count, or Show fewer once open. */
@Composable
internal fun LocalSearchMoreRow(
    total: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(onClick = onToggle, modifier = modifier.padding(horizontal = 8.dp)) {
        Text(if (expanded) stringResource(R.string.local_search_show_fewer) else stringResource(R.string.local_search_see_all, total))
    }
}

/** What a search surface shows in place of results while loading, when nothing matched, or when the library failed to load. */
@Composable
internal fun LocalSearchMessage(
    phase: LocalSearchPhase,
    modifier: Modifier = Modifier,
) {
    val text =
        when (phase) {
            LocalSearchPhase.LOADING -> R.string.local_search_searching
            LocalSearchPhase.ERROR -> R.string.local_load_failed
            else -> R.string.local_library_no_match
        }
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
