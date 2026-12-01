package io.github.aedev.flow.ui.screens.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.stats.RecapPeriod
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

private val ChipSpacing = 8.dp

@Composable
internal fun ReplayPeriodPicker(
    months: List<YearMonth>,
    years: List<Int>,
    period: RecapPeriod,
    onSelect: (RecapPeriod) -> Unit,
    locale: Locale,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ChipSpacing)) {
        Text(
            text = stringResource(R.string.replay_period),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (years.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(ChipSpacing)) {
                items(years, key = { it }) { year ->
                    FlowFilterChip(
                        label = year.toString(),
                        selected = period is RecapPeriod.Year && period.year == year,
                        onClick = { onSelect(RecapPeriod.Year(year)) },
                    )
                }
            }
        }
        if (months.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(ChipSpacing)) {
                items(months, key = { it.toString() }) { month ->
                    FlowFilterChip(
                        label = monthLabel(month, locale),
                        selected = period is RecapPeriod.Month && period.month == month,
                        onClick = { onSelect(RecapPeriod.Month(month)) },
                    )
                }
            }
        }
    }
}

private fun monthLabel(
    month: YearMonth,
    locale: Locale,
): String = "${month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale)} ${month.year}"
