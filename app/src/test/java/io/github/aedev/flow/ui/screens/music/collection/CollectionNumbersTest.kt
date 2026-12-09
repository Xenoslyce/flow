package io.github.aedev.flow.ui.screens.music.collection

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CollectionNumbersTest {
    @Test
    fun `each row's number is its place in the list`() {
        val keys = (1..1_250).map { "video$it#1" }
        val numbers = CollectionNumbers.of(keys)

        keys.forEachIndexed { index, key -> assertThat(numbers.of(key)).isEqualTo(index + 1) }
        assertThat(numbers.largest).isEqualTo(1_250)
    }

    @Test
    fun `rows past 999 keep every digit`() {
        val keys = (1..1_120).map { "video$it#1" }
        val numbers = CollectionNumbers.of(keys)
        val shown = (1_110..1_120).map { numbers.of("video$it#1").toString() }

        assertThat(shown).containsNoDuplicates()
        assertThat(shown.first()).isEqualTo("1110")
        assertThat(shown.last()).isEqualTo("1120")
    }

    @Test
    fun `a search keeps the whole list's numbers`() {
        val keys = listOf("a#1", "b#1", "a#2", "c#1")
        val numbers = CollectionNumbers.of(keys)
        val matches = listOf("a#2", "c#1")

        assertThat(matches.map(numbers::of)).containsExactly(3, 4).inOrder()
    }

    @Test
    fun `a repeated key keeps its first place`() {
        val numbers = CollectionNumbers.of(listOf("a#1", "b#1", "a#1"))

        assertThat(numbers.of("a#1")).isEqualTo(1)
        assertThat(numbers.largest).isEqualTo(3)
    }

    @Test
    fun `an unknown key has no number`() {
        assertThat(CollectionNumbers.of(listOf("a#1")).of("z#1")).isNull()
        assertThat(CollectionNumbers.Empty.largest).isEqualTo(0)
    }
}
