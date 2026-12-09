package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.innertube.pages.VideoDescriptionDisclosure
import io.github.aedev.flow.ui.theme.LocalFlowNextUi
import io.github.aedev.flow.utils.RichTextLinkActions
import io.github.aedev.flow.utils.toAnnotatedString

/** The "How this was made" disclosure: what was altered or generated, in the server's own words. */
@Composable
internal fun DescriptionDisclosureCard(
    disclosure: VideoDescriptionDisclosure,
    tint: MediaArtworkTint,
    actions: RichTextLinkActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(DescriptionChipSpacing)) {
        Text(
            text = disclosure.title ?: stringResource(R.string.description_how_this_was_made),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val flowNext = LocalFlowNextUi.current
        val bodyColor = if (flowNext) MaterialTheme.colorScheme.onSurface else tint.onContainer
        Surface(
            shape = if (flowNext) androidx.compose.ui.graphics.RectangleShape else MaterialTheme.shapes.large,
            color = if (flowNext) androidx.compose.ui.graphics.Color.Transparent else tint.container,
            contentColor = bodyColor,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = if (flowNext) Modifier else Modifier.padding(CardPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                disclosure.header?.let {
                    Text(text = it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                disclosure.body?.let { body ->
                    val text =
                        remember(body, tint, actions, bodyColor) {
                            body.toAnnotatedString(
                                linkColor = tint.accent,
                                textColor = bodyColor,
                                actions = actions,
                            )
                        }
                    Text(text = text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private val CardPadding = 16.dp
