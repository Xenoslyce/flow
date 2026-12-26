package io.github.aedev.flow.ui.screens.live

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Fork: percent-encoding for the fields of a recipe route, the same as `android.net.Uri.encode` and `decode` but in
 * plain Kotlin. On a JVM unit test Android's `Uri` is a stub that returns null, which crashed every plain test that
 * built a fallback route (Dec 25, LiveStreamPlayerLifecycleTest); here the phone and the tests agree.
 */
internal object RecipeFieldCodec {
    /** Characters `Uri.encode` leaves as they are, besides ASCII letters and digits. */
    private const val KEEP = "_-!.~'()*"
    private const val HEX = "0123456789ABCDEF"
    private const val ASCII = 0x80
    private const val BYTE = 0xFF
    private const val NIBBLE = 4
    private const val LOW = 0xF
    private const val RADIX = 16

    fun encode(text: String): String =
        buildString {
            for (byte in text.toByteArray(Charsets.UTF_8)) {
                val value = byte.toInt() and BYTE
                val char = value.toChar()
                if (value < ASCII && (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char in KEEP)) {
                    append(char)
                } else {
                    append('%')
                    append(HEX[value shr NIBBLE])
                    append(HEX[value and LOW])
                }
            }
        }

    /** [text] with its percent escapes read back as UTF-8; null when an escape is cut short or isn't UTF-8. */
    fun decode(text: String): String? {
        val bytes = ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val char = text[i]
            if (char == '%') {
                val high = text.getOrNull(i + 1)?.digitToIntOrNull(RADIX) ?: return null
                val low = text.getOrNull(i + 2)?.digitToIntOrNull(RADIX) ?: return null
                bytes.write((high shl NIBBLE) or low)
                i += 3
            } else {
                val end = if (char.isHighSurrogate() && i + 1 < text.length) i + 2 else i + 1
                bytes.write(text.substring(i, end).toByteArray(Charsets.UTF_8))
                i = end
            }
        }
        return try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray()))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}
