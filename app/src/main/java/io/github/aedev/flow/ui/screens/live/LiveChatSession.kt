package io.github.aedev.flow.ui.screens.live

import io.github.aedev.flow.data.live.EmoteSet
import io.github.aedev.flow.data.live.LiveChatEvent
import io.github.aedev.flow.data.live.LivePlatform
import io.github.aedev.flow.data.live.LiveStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private const val PUBLISH_EVERY_MS = 250L

/** Do not open a socket or fetch emotes until the saved preference and the lifecycle both allow it. */
internal suspend fun collectLiveChat(
    load: Flow<LiveLoad>,
    inFront: Flow<Boolean>,
    enabled: Flow<Boolean>,
    read: (LiveStream, () -> EmoteSet) -> Flow<LiveChatEvent>,
    loadEmotes: suspend (LiveStream) -> EmoteSet,
    publish: (LiveChatState?) -> Unit,
) {
    var buffer = LiveChatBuffer()
    val emotes = MutableStateFlow(EmoteSet.EMPTY)
    var loadedFor: LiveStream? = null
    combine(load, inFront, enabled) { state, front, allowed -> Triple((state as? LiveLoad.Ready)?.stream, front, allowed) }
        .collectLatest { (stream, front, allowed) ->
            if (!allowed || stream == null) {
                buffer = LiveChatBuffer()
                loadedFor = null
                emotes.value = EmoteSet.EMPTY
                publish(null)
                return@collectLatest
            }
            if (!front) return@collectLatest
            if (stream.channel.platform == LivePlatform.KICK && stream.chatroomId == null) {
                publish(LiveChatState(status = LiveChatStatus.UNAVAILABLE))
                return@collectLatest
            }
            publish(LiveChatState(buffer.lines()))
            coroutineScope {
                if (loadedFor != stream) {
                    launch {
                        emotes.value = loadEmotes(stream)
                        loadedFor = stream
                    }
                }
                var pending: Job? = null
                read(stream) { emotes.value }.collect { event ->
                    if (!buffer.apply(event) || pending?.isActive == true) return@collect
                    // Scope the redraw to this connection so it cannot repopulate a disabled chat.
                    pending =
                        launch {
                            delay(PUBLISH_EVERY_MS)
                            publish(LiveChatState(buffer.lines(), buffer.status))
                        }
                }
            }
        }
}
