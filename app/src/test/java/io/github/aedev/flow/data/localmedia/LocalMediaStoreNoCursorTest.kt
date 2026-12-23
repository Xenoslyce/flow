package io.github.aedev.flow.data.localmedia

import android.content.ContentResolver
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/**
 * ULTRA-028: MediaStore answering with no cursor is a failed read, not an empty device, so the loader
 * keeps the last good library and the kept tag reads instead of pruning them all. The query is
 * called directly: MediaStore's collection URIs are null under unit tests.
 */
class LocalMediaStoreNoCursorTest {
    private val resolver =
        mockk<ContentResolver> {
            every { query(any(), any(), any(), any(), any()) } returns null
        }

    @Test
    fun `no cursor is a failure, not an empty collection`() {
        val store = LocalMediaStore(resolver)

        assertThrows(IOException::class.java) { store.query(mockk<Uri>(relaxed = true), listOf("_id"), selection = null) { it } }
    }
}
