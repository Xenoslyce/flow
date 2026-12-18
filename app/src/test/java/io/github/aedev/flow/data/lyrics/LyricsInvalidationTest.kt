package io.github.aedev.flow.data.lyrics

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Late lyrics answers must not land after their song or provider was invalidated (ULTRA-048b):
 * delete/refresh bumps the song's epoch, disabling/purging a provider bumps that provider's epoch,
 * and a provider disabled while a run is in flight fails the enabled check.
 */
class LyricsInvalidationTest {
    @Test
    fun `a token taken before delete no longer accepts answers or saved copies`() {
        val invalidation = LyricsInvalidation()
        val epoch = invalidation.currentVideoEpoch("song")
        val providers = invalidation.currentProviderEpochs(listOf("LrcLib", "KuGou"))

        invalidation.invalidateVideo("song")

        assertThat(invalidation.videoStillCurrent("song", epoch)).isFalse()
        assertThat(invalidation.acceptsAnswer("song", "LrcLib", epoch, providers, enabledNow = true)).isFalse()
        assertThat(invalidation.acceptsSaved("song", "LrcLib", epoch, providers, enabledNow = true)).isFalse()
        assertThat(invalidation.currentVideoEpoch("other")).isEqualTo(0L)
    }

    @Test
    fun `purging one provider rejects its late answer but not another provider's`() {
        val invalidation = LyricsInvalidation()
        val epoch = invalidation.currentVideoEpoch("song")
        val providers = invalidation.currentProviderEpochs(listOf("LrcLib", "KuGou"))

        invalidation.invalidateProvider("KuGou")

        assertThat(invalidation.acceptsAnswer("song", "KuGou", epoch, providers, enabledNow = true)).isFalse()
        assertThat(invalidation.acceptsSaved("song", "KuGou", epoch, providers, enabledNow = true)).isFalse()
        assertThat(invalidation.acceptsAnswer("song", "LrcLib", epoch, providers, enabledNow = true)).isTrue()
        assertThat(invalidation.providersStillCurrent(providers)).isFalse()
    }

    @Test
    fun `disabling a provider rejects an answer even when no purge arrived yet`() {
        val invalidation = LyricsInvalidation()
        val epoch = invalidation.currentVideoEpoch("song")
        val providers = invalidation.currentProviderEpochs(listOf("LrcLib"))

        assertThat(invalidation.acceptsAnswer("song", "LrcLib", epoch, providers, enabledNow = false)).isFalse()
        assertThat(invalidation.acceptsSaved("song", "LrcLib", epoch, providers, enabledNow = false)).isFalse()
    }

    @Test
    fun `manual saved lyrics remain valid across provider purges`() {
        val invalidation = LyricsInvalidation()
        val epoch = invalidation.currentVideoEpoch("song")
        val providers = invalidation.currentProviderEpochs(listOf("LrcLib"))

        invalidation.invalidateProvider("LrcLib")

        assertThat(
            invalidation.acceptsSaved("song", LyricsInvalidation.MANUAL_PROVIDER, epoch, providers, enabledNow = false),
        ).isTrue()
    }
}
