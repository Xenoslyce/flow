package io.github.aedev.flow.data.recommendation.music.company

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Fork (Dec 27): songs that keep company in your sittings, from the whole ledger. */
class SongCompanyTest {
    private val minute = 60_000L
    private val hour = 60 * minute

    /** Each list is one sitting, a few minutes a song, with hours between sittings. */
    private fun company(vararg sittings: List<Long>): SongCompany {
        val builder = SongCompanyBuilder()
        var at = 0L
        sittings.forEach { sitting ->
            sitting.forEach { song ->
                builder.add(song, at)
                at += 3 * minute
            }
            at += 5 * hour
        }
        return builder.build()
    }

    @Test
    fun `songs that share sittings keep company, closest first, and a single meeting doesn't count`() {
        val built = company(listOf(1L, 2L, 3L), listOf(1L, 2L, 4L), listOf(1L, 2L, 3L), listOf(8L, 9L))

        assertThat(built.neighbours(1L).map { it.first }).containsExactly(2L, 3L).inOrder()
        assertThat(built.neighbours(4L)).isEmpty()
    }

    @Test
    fun `a song played with everything is nobody's closest`() {
        val everywhere = 100L
        val built =
            company(
                listOf(1L, 2L, everywhere),
                listOf(1L, 2L, everywhere),
                listOf(5L, everywhere, 6L),
                listOf(7L, everywhere, 8L),
                listOf(9L, everywhere, 10L),
            )

        assertThat(built.neighbours(1L).first().first).isEqualTo(2L)
    }

    @Test
    fun `old sittings like this one bring back the songs that were in them`() {
        val built = company(listOf(1L, 2L, 3L), listOf(4L, 5L), listOf(1L, 6L))

        assertThat(built.recall(longArrayOf(1L), limit = 5).map { it.first }).containsAtLeast(2L, 3L, 6L)
        assertThat(built.recall(longArrayOf(1L), limit = 5).map { it.first }).containsNoneOf(4L, 5L)
    }

    @Test
    fun `it reads back as it was written`() {
        val built = company(listOf(1L, 2L, 3L), listOf(1L, 2L, 3L))
        val bytes = ByteArrayOutputStream().also { built.write(DataOutputStream(it)) }.toByteArray()
        val read = SongCompany.read(DataInputStream(ByteArrayInputStream(bytes)))!!

        assertThat(read.neighbours(1L)).isEqualTo(built.neighbours(1L))
        assertThat(read.sittings).isEqualTo(2)
    }
}
