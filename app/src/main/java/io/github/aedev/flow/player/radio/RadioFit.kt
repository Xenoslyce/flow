package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.mood.MoodMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongMemory
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongView
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.data.scrobble.history.HistoryKeys
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork (Dec 27): whether a song from the listener's own history or files fits the song a radio started from. Radio drifted
 * off its seed when "your listening" brought songs in on reasons about the listener rather than the song: what plays at
 * this hour, a past month's top song, a cover in the seed's colours, a song played in the same sitting as everything. Such
 * a song now comes in only on a tie to the seed:
 * - its artist is the seed's, or one YouTube Music's radio (or the station) played for this radio ([learn]): the crowd
 *   that listens to the seed says it belongs;
 * - the next-song model, trained on every listen in the ledger with the Last.fm years in it, has it among its likeliest
 *   songs after the seed and the sitting so far ([NextSongMemory]): the listener's own sittings say it belongs;
 * - its sound fingerprint is close to the seed's ([MoodMemory.alike]).
 * Each of the three is one tie, and a song needs two of them: an artist's crossover song shares the artist and nothing else,
 * the next-song model also reads the hour, and a fingerprint alone is not sure enough. The reason a pick shows still comes
 * from [WildRadio]: it labels a song that fits and never brings one in.
 */
@Singleton
class RadioFit
    @Inject
    constructor(
        private val nextSongs: NextSongMemory,
        private val moods: MoodMemory,
    ) {
        private val artists = HashSet<String>()

        /** A new radio from [seed]: until YouTube Music's radio answers, only the seed's own artist is known to fit. */
        fun reset(seed: MusicTrack?) {
            synchronized(artists) {
                artists.clear()
                seed?.let { add(it.artist) }
            }
        }

        /** Songs YouTube Music's radio or the station served this radio: their artists fit it. */
        fun learn(tracks: List<MusicTrack>) {
            synchronized(artists) { tracks.forEach { add(it.artist) } }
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
            val view = nextSongs.view(seed.songKey(), System.currentTimeMillis())
            val company = view.top(COMPANY) { false }.mapTo(HashSet()) { it.key }
            val known = synchronized(artists) { HashSet(artists) }
            if (!RadioPlaceholders.isPlaceholder(seed.artist)) {
                SongIdentity.credit(seed.artist).let {
                    known += it.name
                    known += it.artists
                }
            }
            known -= ""
            return Gate(seed, known, company, view !== NextSongView.NONE)
        }

        inner class Gate internal constructor(
            private val seed: MusicTrack,
            private val artists: Set<String>,
            private val company: Set<Long>,
            /** Whether the next-song model had a view; without one, a song played right after the seed is the sittings tie. */
            val learned: Boolean,
        ) {
            private val credits = SongIdentity.Batch()

            /** The next-song model has [track] among its likeliest after the seed. */
            fun company(track: MusicTrack): Boolean = company.isNotEmpty() && HistoryKeys.hash(track.songKey()) in company

            /** Whether [track] has two ties to the seed; [sittings] stands in for the next-song model when it has no view. */
            fun fits(
                track: MusicTrack,
                sittings: Boolean = false,
            ): Boolean {
                val credit = credits.credit(track.artist)
                var ties = 0
                if (credit.name in artists || credit.artists.any { it in artists }) ties++
                if (company(track) || sittings) ties++
                if (ties == 1 && moods.alike(seed, track) >= SOUND_FIT) ties++
                return ties >= TIES
            }
        }

        private companion object {
            /** How many of the next-song model's likeliest songs keep the seed company. */
            const val COMPANY = 150

            /** Closer than "sounds like" on a song's page: a fingerprint alone has to be sure to bring a song in. */
            const val SOUND_FIT = 0.6

            /** How many ties bring a song in. */
            const val TIES = 2
        }
    }
