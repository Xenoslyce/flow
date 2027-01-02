package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.displayTitle
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import io.github.aedev.flow.innertube.MusicRadioRequest
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.MusicQueueFilter
import io.github.aedev.flow.innertube.models.WatchEndpoint
import io.github.aedev.flow.player.MusicRadioPlanner
import javax.inject.Inject

/**
 * The YouTube Music side of radio: the mix a song or playlist seeds on its watch page, that mix's
 * continuation, the tune chips YouTube offers with it, and where to refill from once it runs out.
 * It only fetches. [MusicRadioSession] decides when to ask, ranks what comes back and owns the
 * queue. One feed serves one radio at a time; [reset] starts the next.
 */
class YouTubeRadioFeed
    @Inject
    constructor(
        private val graph: MusicGraphStore,
        private val origins: LocalSongOrigins,
    ) {
        /** A page of the radio: its songs as YouTube ordered them, and the tune chips that came with it. */
        data class Page(
            val tracks: List<MusicTrack>,
            val filters: List<MusicQueueFilter>,
        )

        @Volatile private var seedId: String? = null

        @Volatile private var streamingSeedId: String? = null

        @Volatile private var seedPlaylistId: String? = null

        @Volatile private var tuneEndpoint: WatchEndpoint? = null

        @Volatile private var continuation: String? = null

        @Volatile private var endpoint: WatchEndpoint? = null

        /**
         * The seed and the songs YouTube placed closest to it: what a radio refills from once the
         * continuation runs out, so it stays near what it was started for.
         */
        @Volatile private var anchors: List<String> = emptyList()

        @Volatile private var usedAnchors: Set<String> = emptySet()

        /** Fork (Jan 2): the radio's songs the listener played to the end, newest last: refills start from them ([more]). */
        @Volatile private var landed: List<String> = emptyList()

        /** Fork (Jan 2): this radio's mix came back cold and nothing near the seed warmed it ([warmStart]): it was dropped. */
        @Volatile var wentCold = false
            private set

        /** Forgets the last radio; [seed] is the song the next one is for. */
        fun reset(seed: String?) {
            seedId = seed
            wentCold = false
            landed = emptyList()
            streamingSeedId = null
            seedPlaylistId = null
            tuneEndpoint = null
            continuation = null
            endpoint = null
            anchors = emptyList()
            usedAnchors = emptySet()
        }

        /**
         * The first page of a radio for [rawSeedId], or for [playlistId] when the radio is a
         * playlist's (`RDAMPL`). A song with no YouTube copy and no playlist has no radio: null.
         * [current] is the track playing, which a song from another source is matched by.
         */
        suspend fun start(
            rawSeedId: String,
            playlistId: String?,
            current: MusicTrack?,
            served: Set<String>,
        ): Page? {
            val seededStreamingId = streamingSeedFor(rawSeedId, current)
            if (seededStreamingId == null && playlistId == null) return null
            // Playlist radio needs no per-track match; the track only anchors refills and chips.
            val seed = seededStreamingId ?: rawSeedId
            streamingSeedId = seededStreamingId
            seedPlaylistId = playlistId
            var page =
                (playlistId?.let(MusicRadioRequest::playlist) ?: MusicRadioRequest.song(seed)).let {
                    YouTube.next(it).getOrNull()
                }
            val nestedPlaylistId = page?.endpoint?.playlistId
            if (page != null && page.items.size <= 1 && !nestedPlaylistId.isNullOrBlank()) {
                page = YouTube.next(WatchEndpoint(playlistId = nestedPlaylistId)).getOrNull() ?: page
            }
            if (page == null || page.items.size <= 1) {
                page = YouTube.next(MusicRadioRequest.song(seed)).getOrNull() ?: page
            }

            var mapped =
                page
                    ?.items
                    .orEmpty()
                    .mapNotNull { InnertubeMusicService.convertToMusicTrack(it) }
                    .filterNot { it.videoId == seed || it.videoId == rawSeedId }
                    .distinctBy { it.videoId }
                    .let { MusicRadioPlanner.unserved(it, served) }

            if (mapped.isEmpty()) {
                // The related fallback has no continuation; refills then reseed from its closest songs.
                continuation = null
                endpoint = null
                mapped =
                    YouTubeMusicService
                        .getRelatedMusic(seed, 20, audioOnly = true)
                        .filterNot { it.videoId == seed }
                        .distinctBy { it.videoId }
                        .let { MusicRadioPlanner.unserved(it, served) }
            } else {
                continuation = page?.continuation
                endpoint = page?.endpoint
            }
            anchors = MusicRadioPlanner.radioAnchors(seed, mapped)
            usedAnchors = setOf(seed)
            return Page(mapped, page?.filters.orEmpty())
        }

        /**
         * Retunes the radio from a server-issued chip: the chip's own mix replaces the radio's, and
         * its continuation is what later refills read. Null when the chip's page did not load.
         */
        suspend fun tune(
            playlistId: String,
            params: String?,
            currentId: String?,
            queueIds: Set<String>,
            served: Set<String>,
        ): Page? {
            val tuned = WatchEndpoint(playlistId = playlistId, params = params)
            val page = YouTube.next(tuned).getOrNull() ?: return null
            tuneEndpoint = tuned
            continuation = page.continuation
            endpoint = page.endpoint
            val mapped =
                page.items
                    .mapNotNull { InnertubeMusicService.convertToMusicTrack(it) }
                    .filterNot { it.videoId == currentId || it.videoId in queueIds }
                    .distinctBy { it.videoId }
                    .let { MusicRadioPlanner.unserved(it, served) }
            anchors = MusicRadioPlanner.radioAnchors(seedId ?: currentId.orEmpty(), mapped)
            usedAnchors = setOfNotNull(seedId, currentId)
            return Page(mapped, page.filters)
        }

        /**
         * The next page: the mix's continuation while it lasts, then a fresh mix from the next
         * anchor, never from the newest tail (chaining each mix off the last walks a radio away
         * from what it is for). [tail] is the last song queued, the refill of last resort.
         */
        suspend fun more(
            tail: MusicTrack?,
            served: Set<String>,
        ): List<MusicTrack>? {
            val from = endpoint
            val token = continuation
            // Fork (Jan 2): a song the listener played to the end starts the next page, the best of its own radio, ahead of
            // the mix's deeper pages, which the Jan 2 log skipped more (35% of a second batch against 23% of the first).
            val fresh =
                landed
                    .takeIf { tuneEndpoint == null && seedPlaylistId == null }
                    ?.lastOrNull { it !in usedAnchors }
                    ?.also { usedAnchors = usedAnchors + it }
            val page =
                when {
                    fresh != null -> {
                        YouTube.next(MusicRadioRequest.song(fresh)).getOrNull()
                    }

                    from != null && token != null -> {
                        YouTube.next(from, token).getOrNull()
                    }

                    else -> {
                        // Fork: a tuned or playlist mix that ran out is read from its start once more (it may
                        // hold songs not yet served), then hands over to the anchors: read again and again it
                        // gave only served songs, and the YouTube Music lane went dry for good.
                        val mix = tuneEndpoint ?: seedPlaylistId?.let(MusicRadioRequest::playlist)
                        tuneEndpoint = null
                        seedPlaylistId = null
                        val anchorId =
                            if (mix != null) {
                                null
                            } else {
                                MusicRadioPlanner.nextAnchor(anchors, usedAnchors)?.also { usedAnchors = usedAnchors + it }
                            }
                        val next =
                            mix
                                ?: anchorId?.let(MusicRadioRequest::song)
                                ?: streamingSeedId?.let(MusicRadioRequest::song)
                                ?: tail?.videoId?.takeUnless(MusicIds::isOffYouTube)?.let(MusicRadioRequest::song)
                                ?: return null
                        YouTube.next(next).getOrNull()
                    }
                } ?: return null
            continuation = page.continuation
            endpoint = page.endpoint
            return page.items
                .mapNotNull { InnertubeMusicService.convertToMusicTrack(it) }
                .distinctBy { it.videoId }
                .let { MusicRadioPlanner.unserved(it, served) }
        }

        /**
         * Fork: one page of YouTube Music's radio for [track], apart from the radio playing, which it
         * leaves as it is: the songs a song the listener chose leans the radio toward ([RadioLeans]).
         */
        suspend fun around(
            track: MusicTrack,
            served: Set<String>,
        ): List<MusicTrack> {
            val id = streamingSeedFor(track.videoId, track) ?: return emptyList()
            val page = YouTube.next(MusicRadioRequest.song(id)).getOrNull() ?: return emptyList()
            return page.items
                .mapNotNull { InnertubeMusicService.convertToMusicTrack(it) }
                .filterNot { it.videoId == id || it.videoId == track.videoId }
                .distinctBy { it.videoId }
                .let { MusicRadioPlanner.unserved(it, served) }
        }

        /**
         * Fork (Jan 2): YouTube Music's radio for [anchorId], a song near the seed, becomes this radio's mix in place of the seed's
         * cold one, refills included; the radio is still the seed's. Null when it has nothing new.
         */
        suspend fun restart(
            anchorId: String,
            served: Set<String>,
        ): Page? {
            val page = YouTube.next(MusicRadioRequest.song(anchorId)).getOrNull() ?: return null
            val mapped =
                page.items
                    .mapNotNull { InnertubeMusicService.convertToMusicTrack(it) }
                    .filterNot { it.videoId == anchorId || it.videoId == seedId }
                    .distinctBy { it.videoId }
                    .let { MusicRadioPlanner.unserved(it, served) }
            if (mapped.isEmpty()) return null
            streamingSeedId = anchorId
            continuation = page.continuation
            endpoint = page.endpoint
            anchors = MusicRadioPlanner.radioAnchors(anchorId, mapped)
            usedAnchors = setOf(anchorId)
            return Page(mapped, page.filters)
        }

        /** Fork (Jan 2): a cold mix nothing warmed is dropped, so no refill reads it again; refills start from the radio's tail. */
        fun dropMix() {
            streamingSeedId = null
            continuation = null
            endpoint = null
            anchors = emptyList()
            wentCold = true
        }

        /** Fork (Jan 2): [track], one of this radio's songs, played to the end; the next refill starts from it. */
        fun landed(track: MusicTrack) {
            val id = track.videoId.takeUnless(MusicIds::isOffYouTube) ?: return
            if (id !in usedAnchors) landed = (landed - id + id).takeLast(MAX_LANDED)
        }

        /** Whether the next page continues the mix rather than starting another. */
        val continues: Boolean get() = continuation != null

        /** The YouTube song the radio started from, for lanes that need a YouTube id: the seed's own or its streaming copy. */
        val youTubeSeedId: String? get() = streamingSeedId ?: seedId?.takeUnless(MusicIds::isOffYouTube)

        /**
         * A local file or a SoundCloud or Bandcamp song has no watch page, so its radio starts from
         * the YouTube Music copy of the same song: the one a downloaded file's tags name, the one the
         * music graph already knows, else a search match that is credibly the same song
         * ([credibleSeedCopy]). With none, one of the same artist's songs ([artistStandIn]). Null when neither exists,
         * never just the first hit.
         */
        private suspend fun streamingSeedFor(
            rawSeedId: String,
            current: MusicTrack?,
        ): String? {
            if (!MusicIds.isOffYouTube(rawSeedId)) return rawSeedId
            // A download names the YouTube song it came from in its own tags.
            origins.youTubeId(rawSeedId)?.let { return it }
            val track = current?.takeIf { it.videoId == rawSeedId } ?: return null
            graph.youTubeCopy(track)?.let { return it.videoId }
            val title = track.displayTitle.ifBlank { return null }
            // Fork (Jan 2): SoundCloud's "user-906753258" names no artist. When the whole credit finds nothing, the first artist
            // of an upload crediting four accounts does, or the title alone past an uploader's tag ("Magic In My Cup 89gbs").
            val artist = track.artist.takeUnless(RadioPlaceholders::isPlaceholder)
            val lead = artist?.split(CreditLead)?.firstOrNull { it.isNotBlank() }?.trim()
            val queries = listOfNotNull(artist?.let { "$it $title" }, lead?.let { "$it $title" }, title).distinct()
            val copy =
                queries.firstNotNullOfOrNull { query ->
                    credibleSeedCopy(YouTubeMusicService.searchMusic(query, SEED_SEARCH), track, title, artist)
                }
            // Fork (Jan 2): with no copy of the song, one of its artist's own songs on YouTube Music starts the radio ("my back
            // hurts" for eddison's "bee sex"), so an underground upload gets its own scene, not Flow's station guessing at it.
            return copy?.videoId ?: listOfNotNull(artist, lead).distinct().firstNotNullOfOrNull { artistSong(it) }?.videoId
        }

        private suspend fun artistSong(name: String): MusicTrack? = artistStandIn(YouTubeMusicService.searchMusic(name, SEED_SEARCH), name)

        private companion object {
            const val SEED_SEARCH = 8
            const val MAX_LANDED = 5
            val CreditLead = Regex(""",|&|;|/|\s+(?:x|feat\.?|ft\.?|with)\s+""", RegexOption.IGNORE_CASE)
        }
    }

/**
 * The search hit that is credibly [track]'s own song, for seeding its radio (ULTRA-023). With an
 * artist known, the hit must be the same song by [SongIdentity]; with none, its title must match
 * exactly. Either way a known length must be close, so a live take or an extended mix does not stand
 * in for the studio song. Null rather than the first hit: a radio seeded by an unrelated song plays
 * an unrelated station.
 */
internal fun credibleSeedCopy(
    candidates: List<MusicTrack>,
    track: MusicTrack,
    title: String,
    artist: String?,
): MusicTrack? {
    val wanted = title.normalizedSeedText()
    return candidates.firstOrNull { candidate ->
        val sameSong =
            if (artist != null) {
                SongIdentity.sameSong(candidate.title, candidate.artist, title, artist) || taggedUpload(candidate, title, artist)
            } else {
                wanted.isNotEmpty() && candidate.title.normalizedSeedText() == wanted
            }
        sameSong && SongShelf.closeInLength(track, candidate)
    }
}

/**
 * Fork (Jan 2): an upload's title is the song's with an uploader's tag after it ("Magic In My Cup 89gbs" for "Magic In My
 * Cup"), by an artist the upload credits. The song's title has to be two words at least and the tag can't make the upload
 * a fan edit ([RadioEdits.markers]), so "Cup" doesn't stand in for "Cup Of Tea" and "Song Extended Intro" stays its own.
 */
private fun taggedUpload(
    candidate: MusicTrack,
    title: String,
    artist: String,
): Boolean {
    val song = candidate.title.seedWords()
    val upload = title.seedWords()
    return song.size >= 2 &&
        upload.size > song.size &&
        upload.subList(0, song.size) == song &&
        RadioEdits.markers(title) == RadioEdits.markers(candidate.title) &&
        SongIdentity.sameArtist(candidate.artist, artist)
}

/**
 * Fork (Jan 2): the search hit that stands in for a song YouTube Music doesn't carry: a song by the same [artist], their
 * own take ahead of a fan edit (8D, bass boosted, an added intro). Null when no hit is theirs, so a namesake never seeds it.
 */
internal fun artistStandIn(
    candidates: List<MusicTrack>,
    artist: String,
): MusicTrack? {
    val theirs = candidates.filter { !RadioPlaceholders.isPlaceholder(it.artist) && SongIdentity.sameArtist(it.artist, artist) }
    return theirs.firstOrNull { RadioEdits.markers(it.title).isEmpty() } ?: theirs.firstOrNull()
}

private fun String.normalizedSeedText(): String = lowercase().filter(Char::isLetterOrDigit)

private fun String.seedWords(): List<String> = lowercase().split(SeedWordGap).filter(String::isNotEmpty)

private val SeedWordGap = Regex("""[^\p{L}\p{N}]+""")
