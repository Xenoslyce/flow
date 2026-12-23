package io.github.aedev.flow.data.localmedia

import android.content.ContentResolver
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/**
 * ULTRA-028: MediaStore answering with no cursor is a failed read, not an empty device, so the loader
 * keeps the last good library and the kept tag reads instead of pruning them all.
 */
class LocalMediaStoreNoCursorTest {
    private val resolver =
        mockk<ContentResolver> {
            every { query(any(), any(), any(), any(), any()) } returns null
        }

    @Test
    fun `no cursor for songs is a failure`() {
        assertThrows(IOException::class.java) { LocalMediaStore(resolver).music() }
    }

    @Test
    fun `no cursor for videos is a failure`() {
        assertThrows(IOException::class.java) { LocalMediaStore(resolver).videos() }
    }
}
