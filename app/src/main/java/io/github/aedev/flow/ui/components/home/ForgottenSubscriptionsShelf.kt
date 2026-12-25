package io.github.aedev.flow.ui.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.ui.components.shared.card.rememberWatchProgress
import io.github.aedev.flow.ui.components.shared.dpadFocusGroup
import io.github.aedev.flow.utils.formatDuration

/** Older uploads from followed channels that are not on the current Home feed. */
@Composable
fun ForgottenSubscriptionsShelf(
    videos: List<Video>,
    onVideoClick: (Video) -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = ContinueWatchingShelfDefaults.CardWidth,
) {
    if (videos.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.VideoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.home_forgotten_subscriptions_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        LazyRow(
            modifier = Modifier.dpadFocusGroup(),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(videos, key = { it.id }) { video ->
                ShelfVideoCardContent(
                    videoId = video.id,
                    thumbnailUrl = video.thumbnailUrl,
                    title = video.title,
                    channelName = video.channelName,
                    durationText = video.duration.takeIf { it > 0 }?.let { formatDuration(it) },
                    progress = rememberWatchProgress(video.id),
                    width = cardWidth,
                    onClick = { onVideoClick(video) },
                    onLongClick = {},
                )
            }
        }
    }
}
