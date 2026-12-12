package io.github.aedev.flow.ui.screens.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import io.github.aedev.flow.R
import io.github.aedev.flow.data.live.LiveLine
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.theme.tone
import io.github.aedev.flow.ui.theme.withTone
import kotlinx.coroutines.launch

/**
 * Chat the way Twitch and Kick draw it: name and message on one line, emotes inline at their own
 * width, no avatars, so a fast chat fits many lines on a phone. Follows the newest line until you
 * scroll up, then waits with a button to jump back.
 */
@Composable
internal fun LiveChatPane(
    chat: LiveChatState,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        ChatStatusLine(chat.status, empty = chat.lines.isEmpty())
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val atBottom by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                info.totalItemsCount == 0 || (last != null && last.index >= info.totalItemsCount - 2)
            }
        }
        LaunchedEffect(chat.lines.lastOrNull()?.id) {
            if (atBottom && chat.lines.isNotEmpty()) listState.scrollToItem(chat.lines.lastIndex)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, top = 6.dp, end = 12.dp, bottom = flowBottomContentPadding(6.dp)),
            ) {
                items(chat.lines, key = { it.id }) { line -> ChatLine(line) }
            }
            if (!atBottom) {
                SmallFloatingActionButton(
                    onClick = { scope.launch { listState.animateScrollToItem(chat.lines.lastIndex.coerceAtLeast(0)) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = flowBottomContentPadding(12.dp)),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.live_chat_jump_to_latest))
                }
            }
        }
    }
}

@Composable
private fun ChatStatusLine(
    status: LiveChatStatus,
    empty: Boolean,
) {
    val text =
        when (status) {
            LiveChatStatus.CONNECTING -> stringResource(R.string.live_chat_connecting)
            LiveChatStatus.RECONNECTING -> stringResource(R.string.live_stream_chat_reconnecting)
            LiveChatStatus.UNAVAILABLE -> stringResource(R.string.live_stream_chat_unavailable)
            LiveChatStatus.CONNECTED -> if (empty) stringResource(R.string.live_chat_empty) else return
        }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun ChatLine(line: LiveLine) {
    val nameColor = authorColor(line)
    val noticeColor = MaterialTheme.colorScheme.primary
    val inline = HashMap<String, InlineTextContent>()
    val text =
        buildAnnotatedString {
            if (line.notice != null) {
                withStyle(SpanStyle(color = noticeColor, fontWeight = FontWeight.SemiBold)) { append(line.notice) }
                if (line.pieces.isEmpty()) return@buildAnnotatedString
                append("\n")
            }
            if (line.isOwner || line.isModerator) {
                appendInlineContent(BADGE, " ")
                inline[BADGE] =
                    InlineTextContent(Placeholder(BADGE_EM.em, BADGE_EM.em, PlaceholderVerticalAlign.Center)) {
                        Icon(
                            imageVector = if (line.isOwner) Icons.Filled.Videocam else Icons.Filled.Shield,
                            contentDescription = null,
                            tint = noticeColor,
                        )
                    }
                append(" ")
            }
            withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Bold)) { append(line.author) }
            append(if (line.isAction) " " else ": ")
            val pieceStyle = if (line.isAction) SpanStyle(color = nameColor, fontStyle = FontStyle.Italic) else SpanStyle()
            withStyle(pieceStyle) {
                line.pieces.forEachIndexed { index, piece ->
                    val emote = piece.emote
                    if (emote == null) {
                        append(piece.text)
                    } else {
                        val key = "e$index"
                        appendInlineContent(key, piece.text)
                        inline[key] =
                            InlineTextContent(
                                Placeholder(
                                    width = (EMOTE_EM * emote.aspect).em,
                                    height = EMOTE_EM.em,
                                    placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                ),
                            ) { AsyncImage(model = emote.url, contentDescription = emote.name, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    val background = if (line.notice != null) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Text(
        text = text,
        inlineContent = inline,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(background)
                .padding(horizontal = if (line.notice != null) 8.dp else 0.dp, vertical = 2.dp),
    )
}

/**
 * The colour the person picked on Twitch or Kick, made lighter on a dark theme or darker on a light
 * one when it would be hard to read, as Chatterino does. No colour picked: one of the theme's accents.
 */
@Composable
private fun authorColor(line: LiveLine): Color {
    val scheme = MaterialTheme.colorScheme
    val picked =
        line.authorArgb?.let(::Color)
            ?: listOf(scheme.primary, scheme.secondary, scheme.tertiary)[Math.floorMod(line.author.hashCode(), 3)]
    val dark = scheme.background.luminance() < HALF
    return remember(picked, dark) {
        val tone = picked.tone()
        when {
            dark && tone < MIN_TONE_ON_DARK -> picked.withTone(MIN_TONE_ON_DARK)
            !dark && tone > MAX_TONE_ON_LIGHT -> picked.withTone(MAX_TONE_ON_LIGHT)
            else -> picked
        }
    }
}

private const val EMOTE_EM = 1.8f
private const val BADGE_EM = 1.1f
private const val BADGE = "badge"
private const val HALF = 0.5f
private const val MIN_TONE_ON_DARK = 62.0
private const val MAX_TONE_ON_LIGHT = 45.0
