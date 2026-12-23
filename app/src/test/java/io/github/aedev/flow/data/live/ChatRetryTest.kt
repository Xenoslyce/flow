package io.github.aedev.flow.data.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** D1 rows 21 and 23: chat retries start over after a good connection and stop on a handshake Flow can't read. */
class ChatRetryTest {
    @Test
    fun `waits grow while failures run together and cap at thirty seconds`() {
        val retry = ChatRetry()
        val waits = List(7) { retry.nextDelayMs(IOException("drop")) }
        assertThat(waits).containsExactly(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L).inOrder()
    }

    @Test
    fun `a good connection starts the waits over`() {
        val retry = ChatRetry()
        repeat(5) { retry.nextDelayMs(IOException("drop")) }
        retry.connected()
        assertThat(retry.nextDelayMs(IOException("drop"))).isEqualTo(2_000L)
    }

    @Test
    fun `refusal and cancellation stop at once`() {
        assertThat(ChatRetry().nextDelayMs(LiveStreamError.Refused("refused"))).isNull()
        assertThat(ChatRetry().nextDelayMs(CancellationException("gone"))).isNull()
    }

    @Test
    fun `an unrecognised handshake gets three tries in a row`() {
        val retry = ChatRetry()
        assertThat(retry.nextDelayMs(ChatHandshakeUnknown("odd"))).isNotNull()
        assertThat(retry.nextDelayMs(ChatHandshakeUnknown("odd"))).isNotNull()
        assertThat(retry.nextDelayMs(ChatHandshakeUnknown("odd"))).isNull()
    }

    @Test
    fun `a handshake that once worked earns three fresh tries`() {
        val retry = ChatRetry()
        retry.nextDelayMs(ChatHandshakeUnknown("odd"))
        retry.nextDelayMs(ChatHandshakeUnknown("odd"))
        retry.connected()
        assertThat(retry.nextDelayMs(ChatHandshakeUnknown("odd"))).isNotNull()
        assertThat(retry.nextDelayMs(ChatHandshakeUnknown("odd"))).isNotNull()
    }
}
