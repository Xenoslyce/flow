package io.github.aedev.flow.data.lyrics

import java.util.concurrent.ConcurrentHashMap

/**
 * Invalidation epochs for one lyrics lookup (ULTRA-048b). A provider run can last up to 9 seconds;
 * an answer that lands after its song's cached copy was deleted or refreshed, or after its
 * provider was disabled and purged, must not be saved, cached or returned as the run's answer.
 *
 * The run captures the song's epoch and the provider epochs when it starts; every late decision
 * compares against those captured values.
 */
internal class LyricsInvalidation {
    private val videos = ConcurrentHashMap<String, Long>()
    private val providers = ConcurrentHashMap<String, Long>()

    fun currentVideoEpoch(videoId: String): Long = videos[videoId] ?: 0L

    fun currentProviderEpochs(providerNames: Collection<String>): Map<String, Long> = providerNames.associateWith { providers[it] ?: 0L }

    fun invalidateVideo(videoId: String) {
        videos.merge(videoId, 1L) { old, _ -> old + 1 }
    }

    fun invalidateProvider(provider: String) {
        providers.merge(provider, 1L) { old, _ -> old + 1 }
    }

    fun videoStillCurrent(
        videoId: String,
        videoEpoch: Long,
    ): Boolean = currentVideoEpoch(videoId) == videoEpoch

    fun providersStillCurrent(providerEpochs: Map<String, Long>): Boolean =
        providerEpochs.all { (provider, epoch) -> (providers[provider] ?: 0L) == epoch }

    /** Whether a provider answer may still be kept: song and provider not invalidated, provider enabled. */
    fun acceptsAnswer(
        videoId: String,
        provider: String,
        videoEpoch: Long,
        providerEpochs: Map<String, Long>,
        enabledNow: Boolean,
    ): Boolean =
        enabledNow &&
            videoStillCurrent(videoId, videoEpoch) &&
            (providers[provider] ?: 0L) == (providerEpochs[provider] ?: 0L)

    /** Whether a disk copy from [provider] may still be returned: manual copies always stand. */
    fun acceptsSaved(
        videoId: String,
        provider: String?,
        videoEpoch: Long,
        providerEpochs: Map<String, Long>,
        enabledNow: Boolean,
    ): Boolean {
        if (!videoStillCurrent(videoId, videoEpoch)) return false
        if (provider.isNullOrBlank() || provider == MANUAL_PROVIDER) return true
        if (!enabledNow) return false
        return (providers[provider] ?: 0L) == (providerEpochs[provider] ?: 0L)
    }

    companion object {
        const val MANUAL_PROVIDER = "manual"
    }
}
