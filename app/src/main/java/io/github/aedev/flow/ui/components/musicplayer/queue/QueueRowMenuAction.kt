package io.github.aedev.flow.ui.components.musicplayer.queue

/** What a queue row's menu offers on a remote, which can't swipe or drag the row. */
internal enum class QueueRowMenuAction {
    PLAY_NEXT,
    ADD_TO_QUEUE,
    MOVE_UP,
    MOVE_DOWN,
    MOVE_TO_END,
    REMOVE,
    SELECT,

    /** Fork: a radio pick that missed. It leaves, and the radio stops picking it. */
    NOT_THIS,
}

/** A radio suggestion can only join the queue; a queued row moves within it or leaves it. */
internal fun queueRowMenuActions(
    isRadioItem: Boolean,
    index: Int,
    lastIndex: Int,
): List<QueueRowMenuAction> =
    if (isRadioItem) {
        listOf(QueueRowMenuAction.PLAY_NEXT, QueueRowMenuAction.ADD_TO_QUEUE)
    } else {
        buildList {
            add(QueueRowMenuAction.PLAY_NEXT)
            if (index > 0) add(QueueRowMenuAction.MOVE_UP)
            if (index < lastIndex) {
                add(QueueRowMenuAction.MOVE_DOWN)
                add(QueueRowMenuAction.MOVE_TO_END)
            }
            add(QueueRowMenuAction.REMOVE)
            add(QueueRowMenuAction.SELECT)
        }
    }

/** Fork: a radio pick's menu can also turn it down, offered just before Remove or else last. */
internal fun withNotThis(actions: List<QueueRowMenuAction>): List<QueueRowMenuAction> {
    if (QueueRowMenuAction.NOT_THIS in actions) return actions
    val at = actions.indexOf(QueueRowMenuAction.REMOVE).takeIf { it >= 0 } ?: actions.size
    return actions.take(at) + QueueRowMenuAction.NOT_THIS + actions.drop(at)
}
