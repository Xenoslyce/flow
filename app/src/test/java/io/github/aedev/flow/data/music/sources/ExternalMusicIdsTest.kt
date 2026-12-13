package io.github.aedev.flow.data.music.sources

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Strict well-formedness for trust boundaries, kept apart from the prefix routing [ExternalMusicIds.isExternal] does. */
class ExternalMusicIdsTest {
    @Test
    fun `only external ids whose numeric tail parses are well formed`() {
        assertThat(ExternalMusicIds.isWellFormed("bandcamp_111_222")).isTrue()
        assertThat(ExternalMusicIds.isWellFormed("bandcamp_abc")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("bandcamp_1_2_3")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("soundcloud_42")).isTrue()
        assertThat(ExternalMusicIds.isWellFormed("soundcloud_x")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("local_7")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("dQw4w9WgXcQ")).isFalse()
    }

    @Test
    fun `prefix routing keeps seeing a malformed external id as external`() {
        assertThat(ExternalMusicIds.isExternal("bandcamp_abc")).isTrue()
        assertThat(ExternalMusicIds.isExternal("soundcloud_x")).isTrue()
        assertThat(ExternalMusicIds.isWellFormed("soundcloud_")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("soundcloud_42_extra")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("bandcamp_1")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("bandcamp__222")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed("")).isFalse()
        assertThat(ExternalMusicIds.isWellFormed(null)).isFalse()
    }
}
