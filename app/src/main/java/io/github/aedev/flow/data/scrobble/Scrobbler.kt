package io.github.aedev.flow.data.scrobble

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.data.local.PrivacyGate
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.podcasts.PodcastAudio
import io.github.aedev.flow.data.scrobble.normalize.NormalizationConfidence
import io.github.aedev.flow.data.scrobble.normalize.NormalizedTrack
import io.github.aedev.flow.data.scrobble.normalize.ScrobbleListsStore
import io.github.aedev.flow.data.scrobble.normalize.ScrobbleNormalizer
import io.github.aedev.flow.network.ProxyAwareClient
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Whether the service can page an account's whole history (fork, Milestone 2 A0). */
val ScrobbleService.hasHistoryPages: Boolean get() = this != ScrobbleService.LISTENBRAINZ

/**
 * Sends what the music player plays to every signed-in service and webhook. Finished listens are queued on the
 * device first and sent by [ScrobbleWorker], so listening offline loses nothing. During Deep Flow
 * nothing is sent unless the user allowed it.
 */
@Singleton
class Scrobbler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val store: ScrobbleStore,
        private val privacyGate: PrivacyGate,
        private val listsStore: ScrobbleListsStore,
    ) {
        private val work = SupervisorJob()

        // Fork: one failed send (an odd reply, a store read error) is logged, never a crash mid-playback.
        private val scope =
            CoroutineScope(work + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Scrobble work failed", e) })

        // Fork: now-playing goes out one at a time, newest only, so a quick skip can't leave the old song showing.
        private val nowPlayingLock = Mutex()
        private val nowPlayingSeq = AtomicLong()
        private val http = ProxyAwareClient()

        /** Waits for listens and loves still being queued, before a profile switch restarts the process. */
        suspend fun awaitWrites() = work.children.toList().joinAll()

        private val lastFm = AudioscrobblerClient(AudioscrobblerClient.LASTFM_URL, http::get)
        private val libreFm = AudioscrobblerClient(AudioscrobblerClient.LIBREFM_URL, http::get, MobileSessionAuth.AUTH_TOKEN)
        private val listenBrainz = ListenBrainzClient(http::get)
        private val webhookClient = WebhookClient(http::get)

        /** The key Last.fm calls are signed with: the viewer's own when they turned it on, else the build's. */
        fun lastFmKeys(settings: ScrobbleSettings): AudioscrobblerKeys? =
            if (settings.ownKeyEnabled) {
                settings.ownKeys.takeIf { it.isUsable }
            } else {
                BundledLastFmKeys.takeIf { it.isUsable }
            }

        /**
         * Clean artist/title/album before any service sees them. Only high-confidence formatting is
         * applied; null means nothing is sent: no artist and title, or the normaliser judged it not a
         * song (a view-count "artist", a numbered episode, a name on the not-artists list).
         */
        private fun normalized(track: MusicTrack): NormalizedTrack? {
            val (artist, title) = ScrobbleRules.artistAndTitle(track) ?: return null
            val result =
                ScrobbleNormalizer.normalize(
                    artist = artist,
                    title = title,
                    album = track.album,
                    lists = listsStore.lists.value,
                    credited = track.isCatalogueSong(),
                )
            return result.takeIf { it.confidence != NormalizationConfidence.NONE }
        }

        fun onNowPlaying(
            track: MusicTrack,
            durationMs: Long,
        ) {
            val seq = nowPlayingSeq.incrementAndGet()
            scope.launch {
                nowPlayingLock.withLock { sendNowPlaying(track, durationMs, seq) }
            }
        }

        private suspend fun sendNowPlaying(
            track: MusicTrack,
            durationMs: Long,
            seq: Long,
        ) {
            if (seq != nowPlayingSeq.get()) return
            val settings = store.current()
            if (!settings.nowPlaying || !settings.accepts(track) || !privacyGate.allowsScrobbling()) return
            val normalized = normalized(track) ?: return
            val entry = ScrobbleRules.entryFor(track, durationMs, System.currentTimeMillis(), normalized) ?: return
            settings.accounts.forEach { (service, account) ->
                if (seq != nowPlayingSeq.get()) return
                val outcome =
                    when (service) {
                        ScrobbleService.LASTFM -> lastFmKeys(settings)?.let { lastFm.nowPlaying(entry, account, it) }
                        ScrobbleService.LIBREFM -> libreFm.nowPlaying(entry, account, AudioscrobblerClient.LibreFmKeys)
                        ScrobbleService.LISTENBRAINZ -> listenBrainz.nowPlaying(entry, account)
                    }
                if (outcome == SendOutcome.SignedOut) store.setAccount(service, null, keepQueue = true)
            }
            settings.webhooks.forEach { webhookClient.nowPlaying(it.url, entry, System.currentTimeMillis()) }
        }

        fun onListened(
            track: MusicTrack,
            durationMs: Long,
            playedMs: Long,
            startedAtMs: Long,
        ) {
            if (!ScrobbleRules.counts(durationMs, playedMs)) return
            scope.launch {
                val settings = store.current()
                val targets = settings.targets
                if (targets.isEmpty() || !settings.accepts(track) || !privacyGate.allowsScrobbling()) return@launch
                val normalized = normalized(track) ?: return@launch
                val entry = ScrobbleRules.entryFor(track, durationMs, startedAtMs, normalized) ?: return@launch
                targets.forEach { store.enqueue(it, entry) }
                ScrobbleWorker.enqueue(context)
            }
        }

        /** Mirrors a like or unlike as a love on the services and webhooks; ListenBrainz needs MusicBrainz ids instead. */
        fun onLikeChanged(
            track: MusicTrack,
            liked: Boolean,
        ) {
            scope.launch {
                val settings = store.current()
                if (!settings.sendLikes || !settings.accepts(track) || !privacyGate.allowsScrobbling()) return@launch
                val normalized = normalized(track) ?: return@launch
                val love = ScrobbleRules.loveFor(track, liked, normalized) ?: return@launch
                val targets = settings.targets.filter { it != ScrobbleTarget.Service(ScrobbleService.LISTENBRAINZ) }
                if (targets.isEmpty()) return@launch
                targets.forEach { store.enqueueLove(it, love) }
                ScrobbleWorker.enqueue(context)
            }
        }

        /** Sends every queued listen and love; false when something is left to retry. */
        suspend fun flush(): Boolean {
            val settings = store.current()
            var done = true
            settings.accounts.forEach { (service, account) ->
                if (!flushLoves(service, account, settings)) done = false
                val target = ScrobbleTarget.Service(service)
                while (true) {
                    val batch = store.pending(target).take(batchSize(service))
                    if (batch.isEmpty()) break
                    when (send(service, batch, account, settings)) {
                        SendOutcome.Sent -> {
                            store.drop(target, batch)
                        }

                        SendOutcome.Retry -> {
                            done = false
                            break
                        }

                        SendOutcome.SignedOut -> {
                            Log.w(TAG, "$service signed the account out")
                            store.setAccount(service, null, keepQueue = true)
                            break
                        }
                    }
                }
            }
            settings.webhooks.forEach { if (!flushWebhook(it)) done = false }
            return done
        }

        /** One event per request, oldest first; stops at the first one to retry so the order holds. */
        private suspend fun flushWebhook(webhook: ScrobbleWebhook): Boolean {
            val target = ScrobbleTarget.Webhook(webhook.id)
            for (love in store.pendingLoves(target)) {
                if (webhookClient.setLoved(webhook.url, love, System.currentTimeMillis()) == SendOutcome.Retry) return false
                store.dropLove(target, love)
            }
            for (entry in store.pending(target)) {
                if (webhookClient.scrobble(webhook.url, entry, System.currentTimeMillis()) == SendOutcome.Retry) return false
                store.drop(target, listOf(entry))
            }
            return true
        }

        private suspend fun flushLoves(
            service: ScrobbleService,
            account: ScrobbleAccount,
            settings: ScrobbleSettings,
        ): Boolean {
            if (service == ScrobbleService.LISTENBRAINZ) return true
            val client = if (service == ScrobbleService.LIBREFM) libreFm else lastFm
            val keys = if (service == ScrobbleService.LIBREFM) AudioscrobblerClient.LibreFmKeys else lastFmKeys(settings)
            val target = ScrobbleTarget.Service(service)
            for (love in store.pendingLoves(target)) {
                // Fork: a missing own key is a settings problem, not a sign-out: the loves wait for it.
                when (keys?.let { client.setLoved(love, account, it) } ?: SendOutcome.Retry) {
                    SendOutcome.Sent -> store.dropLove(target, love)
                    SendOutcome.Retry -> return false
                    SendOutcome.SignedOut -> return true
                }
            }
            return true
        }

        suspend fun signIn(
            service: ScrobbleService,
            userName: String,
            passwordOrToken: String,
        ): Result<ScrobbleAccount> {
            val result =
                when (service) {
                    ScrobbleService.LASTFM -> {
                        val keys = lastFmKeys(store.current()) ?: return Result.failure(IllegalStateException("No API key"))
                        lastFm.signIn(userName.trim(), passwordOrToken, keys)
                    }

                    ScrobbleService.LIBREFM -> {
                        libreFm.signIn(userName.trim(), passwordOrToken, AudioscrobblerClient.LibreFmKeys)
                    }

                    ScrobbleService.LISTENBRAINZ -> {
                        listenBrainz.signIn(passwordOrToken.trim())
                    }
                }
            result.onSuccess { store.setAccount(service, it) }
            return result
        }

        suspend fun signOut(service: ScrobbleService) = store.setAccount(service, null)

        /** Last.fm only: Libre.fm and ListenBrainz have no similar-track data to read. */
        suspend fun similarTracks(
            artist: String,
            title: String,
            limit: Int,
        ): Result<List<Pair<String, String>>> {
            val settings = store.current()
            if (ScrobbleService.LASTFM !in settings.accounts) return Result.failure(IllegalStateException("Not signed in"))
            val keys = lastFmKeys(settings) ?: return Result.failure(IllegalStateException("No API key"))
            return lastFm.similarTracks(artist, title, keys, limit)
        }

        /** A page of the account's whole history (fork, Milestone 2 A0); ListenBrainz has no Audioscrobbler history to page. */
        suspend fun historyPage(
            service: ScrobbleService,
            loved: Boolean,
            page: Int,
        ): Result<AccountHistoryPage> {
            val settings = store.current()
            val account = settings.accounts[service] ?: return Result.failure(IllegalStateException("Not signed in"))
            return when (service) {
                ScrobbleService.LASTFM -> {
                    val keys = lastFmKeys(settings) ?: return Result.failure(IllegalStateException("No API key"))
                    lastFm.historyPage(account.userName, keys, loved, page, account.secret)
                }

                ScrobbleService.LIBREFM -> {
                    libreFm.historyPage(account.userName, AudioscrobblerClient.LibreFmKeys, loved, page)
                }

                ScrobbleService.LISTENBRAINZ -> {
                    Result.failure(UnsupportedOperationException("No history paging"))
                }
            }
        }

        suspend fun topArtists(
            service: ScrobbleService,
            limit: Int,
        ): Result<List<String>> {
            val settings = store.current()
            val account = settings.accounts[service] ?: return Result.failure(IllegalStateException("Not signed in"))
            return when (service) {
                ScrobbleService.LASTFM -> {
                    val keys = lastFmKeys(settings) ?: return Result.failure(IllegalStateException("No API key"))
                    lastFm.topArtists(account.userName, keys, limit)
                }

                ScrobbleService.LIBREFM -> {
                    libreFm.topArtists(account.userName, AudioscrobblerClient.LibreFmKeys, limit)
                }

                ScrobbleService.LISTENBRAINZ -> {
                    listenBrainz.topArtists(account, limit)
                }
            }
        }

        private suspend fun send(
            service: ScrobbleService,
            batch: List<ScrobbleEntry>,
            account: ScrobbleAccount,
            settings: ScrobbleSettings,
        ): SendOutcome =
            when (service) {
                ScrobbleService.LASTFM -> lastFmKeys(settings)?.let { lastFm.scrobble(batch, account, it) } ?: SendOutcome.Retry
                ScrobbleService.LIBREFM -> libreFm.scrobble(batch, account, AudioscrobblerClient.LibreFmKeys)
                ScrobbleService.LISTENBRAINZ -> listenBrainz.scrobble(batch, account)
            }

        // A YouTube Music song's artist is a credit; a video's, an upload's or a file's may be a channel name.
        private fun MusicTrack.isCatalogueSong() =
            !isVideoSong && artists.isNotEmpty() && !MusicIds.isOffYouTube(videoId) && !LocalMediaIds.isLocal(videoId)

        private fun batchSize(service: ScrobbleService) =
            if (service == ScrobbleService.LISTENBRAINZ) ListenBrainzClient.MAX_BATCH else AudioscrobblerClient.MAX_BATCH

        // A podcast episode from a feed is never a song (Last.fm cleanup rules).
        private fun ScrobbleSettings.accepts(track: MusicTrack) =
            !PodcastAudio.isFeedEpisode(track) && (scrobbleLocal || !LocalMediaIds.isLocal(track.videoId))

        private companion object {
            const val TAG = "Scrobbler"
            val BundledLastFmKeys = AudioscrobblerKeys(BuildConfig.LASTFM_API_KEY, BuildConfig.LASTFM_API_SECRET)
        }
    }
