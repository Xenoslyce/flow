package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.company.SongCompanyMemory
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongView
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import io.github.aedev.flow.utils.ThumbnailUrlResolver
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Dec 27): whether a song from the listener's own history or files fits the radio playing. Radio drifted off its
 * seed when "your listening" brought songs in on reasons about the listener rather than the song: what plays at this
 * hour, a past month's top song, a cover in the seed's colours, a word its title shares. A song now needs two of four ties:
 * - its artist is the seed's, or one YouTube Music's radio (or the station) played for this radio ([learn]): the crowd
 *   that listens to the seed says it belongs;
 * - the owner's sittings tie it to the seed: it keeps the seed company across the whole ledger, Last.fm years included
 *   ([SongCompanyMemory]), or the next-song model has it among its likeliest after the seed ([NextSongMemory]);
 * - the owner's sittings tie it to the radio's neighbourhood: it keeps company with two or more of the songs YouTube
 *   Music's radio opened with, so a song that goes with the scene counts even when it never met the seed;
 * - its sound fingerprint is close to the seed's ([MoodMemory.alike]).
 * One tie never does it: an artist's crossover song shares only the artist, the next-song model also reads the hour, and
 * a fingerprint alone is not sure enough. The reason a pick shows still comes from [WildRadio]: it labels a song that fits
 * and never brings one in. Songs the sittings tie in that Flow's working memory has forgotten come back as [Gate.companions].
 */
@Singleton
class RadioFit
    @Inject
    constructor(
        private val nextSongs: NextSongMemory,
        private val moods: MoodMemory,
        private val company: SongCompanyMemory,
    ) {
        private val artists = HashSet<String>()

        /** The songs YouTube Music's radio opened with, by key hash, with their titles. */
        private val neighbourhood = LinkedHashMap<Long, String>()

        /** A new radio from [seed]: until YouTube Music's radio answers, only the seed's own artist is known to fit. */
        fun reset(seed: MusicTrack?) {
            synchronized(artists) {
                artists.clear()
                neighbourhood.clear()
                seed?.let { add(it.artist) }
            }
        }

        /** Songs YouTube Music's radio or the station served: their artists fit the radio, and the first ones are its neighbourhood. */
        fun learn(tracks: List<MusicTrack>) {
            synchronized(artists) {
                tracks.forEach { track ->
                    add(track.artist)
                    if (neighbourhood.size < NEIGHBOURHOOD) neighbourhood.putIfAbsent(HistoryKeys.hash(track.songKey()), track.title)
                }
            }
        }

        /** Must hold [artists]. */
        private fun add(artist: String) {
            if (RadioPlaceholders.isPlaceholder(artist)) return
            val credit = SongIdentity.credit(artist)
            if (credit.name.isNotEmpty()) artists += credit.name
            artists += credit.artists
        }

        /** What fits [seed] right now, read once for one lane's batch. */
        fun gate(seed: MusicTrack): Gate {
            val seedKey = seed.songKey()
            val view = nextSongs.view(seedKey, System.currentTimeMillis())
            val withSeed = view.top(MODEL_TOP) { false }.mapTo(HashSet()) { it.key }
            company.neighbours(seedKey).forEach { withSeed += it.first }
            val known: HashSet<String>
            val around: Map<Long, String>
            synchronized(artists) {
                known = HashSet(artists)
                around = LinkedHashMap(neighbourhood)
            }
            if (!RadioPlaceholders.isPlaceholder(seed.artist)) {
                SongIdentity.credit(seed.artist).let {
                    known += it.name
                    known += it.artists
                }
            }
            known -= ""
            // A song the neighbourhood's own songs keep company with, twice or more, and the first such song for its reason.
            val met = HashMap<Long, Int>()
            val through = HashMap<Long, String>()
            around.forEach { (key, title) ->
                company.neighbours(key).forEach { (other, _) ->
                    met[other] = (met[other] ?: 0) + 1
                    through.putIfAbsent(other, title)
                }
            }
            val seedHash = HistoryKeys.hash(seedKey)
            val withScene = met.filterValues { it >= SCENE_MEETINGS }.keys - seedHash - around.keys
            return Gate(seed, known, withSeed - seedHash, withScene, through, view !== NextSongView.NONE)
        }

        inner class Gate internal constructor(
            private val seed: MusicTrack,
            private val artists: Set<String>,
            private val withSeed: Set<Long>,
            private val withScene: Set<Long>,
            private val through: Map<Long, String>,
            /** Whether the next-song model had a view; without one, a song played right after the seed is the sittings tie. */
            val learned: Boolean,
        ) {
            private val credits = SongIdentity.Batch()

            /** The owner's sittings tie [track] to the seed. */
            fun company(track: MusicTrack): Boolean = HistoryKeys.hash(track.songKey()) in withSeed

            /** The song on YouTube Music's opening list the owner's sittings tie [track] to, when they tie it to the scene. */
            fun scene(track: MusicTrack): String? = HistoryKeys.hash(track.songKey()).takeIf { it in withScene }?.let(through::get)

            /** Whether [track] has two ties; [sittings] stands in for the seed tie when the next-song model has no view. */
            fun fits(
                track: MusicTrack,
                sittings: Boolean = false,
            ): Boolean {
                val credit = credits.credit(track.artist)
                val key = HistoryKeys.hash(track.songKey())
                var ties = 0
                if (credit.name in artists || credit.artists.any { it in artists }) ties++
                if (key in withSeed || sittings) ties++
                if (key in withScene) ties++
                if (ties == 1 && moods.alike(seed, track) >= SOUND_FIT) ties++
                return ties >= TIES
            }

            /**
             * Songs the owner's sittings tie to the seed or the scene that Flow's working memory may have forgotten, as
             * playable songs where the ledger knows a YouTube id for them, at most [limit], each fitting.
             */
            fun companions(limit: Int): List<MusicTrack> {
                val built = company.current() ?: return emptyList()
                return (withSeed + withScene)
                    .asSequence()
                    .mapNotNull { key -> built.name(key) }
                    .mapNotNull { (artist, title, id) -> id?.let { companion(it, title, artist) } }
                    .filter { fits(it) }
                    .take(limit)
                    .toList()
            }

            private fun companion(
                videoId: String,
                title: String,
                artist: String,
            ) = MusicTrack(
                videoId = videoId,
                title = title,
                artist = artist,
                thumbnailUrl = ThumbnailUrlResolver.buildFallbackYoutubeThumbnail(videoId),
                duration = 0,
            )
        }

        private companion object {
            /** How many of the next-song model's likeliest songs keep the seed company. */
            const val MODEL_TOP = 150

            /** How many of YouTube Music's opening songs make the radio's neighbourhood. */
            const val NEIGHBOURHOOD = 30

            /** How many neighbourhood songs a song must keep company with to belong to the scene. */
            const val SCENE_MEETINGS = 2

            /** Closer than "sounds like" on a song's page: a fingerprint alone has to be sure to bring a song in. */
            const val SOUND_FIT = 0.6

            /** How many ties bring a song in. */
            const val TIES = 2
        }
    }
