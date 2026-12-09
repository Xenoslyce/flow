package io.github.aedev.flow.ui.components.videoplayer.info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CommentsDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Comment
import io.github.aedev.flow.data.model.plainRichText
import io.github.aedev.flow.ui.components.shared.rememberRichTextInlineContent
import io.github.aedev.flow.ui.theme.FlowNextDimensions
import io.github.aedev.flow.ui.theme.LocalFlowNextUi
import io.github.aedev.flow.utils.toAnnotatedString

private const val DISABLED_CONTENT_ALPHA = 0.38f
private val DisabledIconSize = 18.dp

@Composable
internal fun CommentsPreview(
    latestComment: Comment?,
    authorAvatar: String?,
    onClick: () -> Unit,
    totalText: String? = null,
    showPreviewText: Boolean = true,
    isDisabled: Boolean = false,
) {
    val disabledContent = MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)
    if (LocalFlowNextUi.current) {
        val title =
            if (isDisabled || totalText.isNullOrBlank()) {
                stringResource(R.string.comments)
            } else {
                stringResource(R.string.comments_with_count_template, totalText)
            }
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.10f))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = FlowNextDimensions.ListRowHeight)
                        .clickable(enabled = !isDisabled, onClick = onClick)
                        .padding(horizontal = FlowNextDimensions.PagePadding, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isDisabled) disabledContent else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text =
                            if (isDisabled) {
                                stringResource(
                                    R.string.comments_turned_off,
                                )
                            } else {
                                stringResource(R.string.add_comment_placeholder)
                            },
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(FlowNextDimensions.SectionGlyphSize),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.10f))
        }
        return
    }
    Surface(
        onClick = onClick,
        enabled = !isDisabled,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text =
                        if (isDisabled || totalText.isNullOrBlank()) {
                            stringResource(R.string.comments)
                        } else {
                            stringResource(R.string.comments_with_count_template, totalText)
                        },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isDisabled) disabledContent else MaterialTheme.colorScheme.onSurface,
                )
            }

            if (isDisabled) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CommentsDisabled,
                        contentDescription = null,
                        tint = disabledContent,
                        modifier = Modifier.size(DisabledIconSize),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.comments_turned_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = disabledContent,
                    )
                }
            } else if (showPreviewText && latestComment != null && latestComment.text.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = authorAvatar,
                        contentDescription = null,
                        modifier =
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(modifier = Modifier.width(12.dp))

                    val linkColor = MaterialTheme.colorScheme.primary
                    val textColor = MaterialTheme.colorScheme.onSurface
                    val richText = remember(latestComment) { latestComment.richText ?: plainRichText(latestComment.text) }
                    val annotatedComment =
                        remember(richText, linkColor, textColor) {
                            richText.toAnnotatedString(linkColor = linkColor, textColor = textColor)
                        }

                    Text(
                        text = annotatedComment,
                        inlineContent = rememberRichTextInlineContent(richText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (showPreviewText) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.add_comment_placeholder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
