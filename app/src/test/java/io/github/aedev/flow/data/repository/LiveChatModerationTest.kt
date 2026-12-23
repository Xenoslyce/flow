package io.github.aedev.flow.data.repository

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.innertube.models.response.GetLiveChatResponse
import io.mockk.mockk
import kotlinx.serialization.json.Json
import org.junit.Test

/** D1 review: a message a moderator takes down, or a viewer timed out or banned, leaves YouTube live chat. */
class LiveChatModerationTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun text(
        id: String,
        channel: String,
    ) = """{"addChatItemAction": {"item": {"liveChatTextMessageRenderer": {
        "id": "$id", "message": {"runs": [{"text": "hi"}]}, "authorName": {"simpleText": "@viewer"},
        "authorExternalChannelId": "$channel"}}}}"""

    private val response =
        """
        {"continuationContents": {"liveChatContinuation": {
          "continuations": [{"timedContinuationData": {"continuation": "next", "timeoutMs": 4000}}],
          "actions": [
            ${text("a", "UCone")},
            ${text("b", "UCtwo")},
            {"markChatItemAsDeletedAction": {"targetItemId": "old-1"}},
            {"removeChatItemAction": {"targetItemId": "old-2"}},
            {"markChatItemsByAuthorAsDeletedAction": {"externalChannelId": "UCbanned"}},
            {"removeChatItemByAuthorAction": {"externalChannelId": "UCtimeout"}}
          ]
        }}}
        """.trimIndent()

    @Test
    fun `a live page carries what moderators took down and each sender's channel`() {
        val continuation =
            json
                .decodeFromString<GetLiveChatResponse>(response)
                .continuationContents!!
                .liveChatContinuation!!

        val page = LiveChatRepository(mockk(relaxed = true)).livePageOf(continuation)

        assertThat(page.messages.map { it.id to it.authorChannelId }).containsExactly("a" to "UCone", "b" to "UCtwo").inOrder()
        assertThat(page.removedIds).containsExactly("old-1", "old-2")
        assertThat(page.removedAuthors).containsExactly("UCbanned", "UCtimeout")
        assertThat(page.nextContinuation).isEqualTo("next")
    }
}
