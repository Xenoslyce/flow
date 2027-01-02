package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.MusicBrainRanker
import io.github.aedev.flow.player.MusicRadioPlanner

/** The music brain's orders for a radio's picks, shared by the radio session and its leans (moved out of the session, Dec 27). */
internal class RadioOrder(
    private val brain: MusicBrainEngine,
) {
    /** What a tune reads about the listener for [picks]: their plays and the artists they play (moved out of the session, Dec 28). */
    suspend fun tuneTaste(picks: List<RadioPick>): RadioTaste =
        RadioTaste(brain.trackSignals(picks.map { it.track }).plays, brain.listenedArtistKeys())

    /** Fork (Jan 2): every artist the listener has played, by key and as written, which a cold radio is judged by ([ColdRadio]). */
    suspend fun knownArtists(): Set<String> = brain.listenedArtistKeys()

    /**
     * A YouTube Music radio page in Flow's taste order, less fan-edit uploads ([RadioEdits.page]); its artists fit the radio.
     * Fork (Dec 27): in YouTube Music's own order when the songs Flow's taste moves up do worse ([RadioScoreboard]). Fork (Jan 2):
     * a refill of [refillOf]'s radio that came back cold brings nothing ([warm]).
     */
    suspend fun youTubeMusic(
        songs: List<MusicTrack>,
        lanes: RadioLanes,
        seedTitle: String,
        refillOf: MusicTrack? = null,
    ): List<RadioPick> {
        val page = if (refillOf == null) songs else warm(songs, refillOf, lanes)
        lanes.fit.learn(page)
        lanes.log.page(page)
        val picks = RadioEdits.page(page, seedTitle).map { RadioPick(it, RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, seedTitle)) }
        return if (lanes.scores.raisingLoses()) unhidden(picks) else youTube(picks).also { lanes.scores.raised(picks, it) }
    }

    /** A lane's picks as the radio orders them: your listening keeps its reasons' turns, the others go in Flow's taste order. */
    suspend fun lane(
        lane: RadioLane,
        picks: List<RadioPick>,
    ): List<RadioPick> = if (lane == RadioLane.LISTENING) unhidden(picks) else taste(picks)

    /** [picks] in the music brain's order for radio (Flow's taste), the ones it hides left out. */
    suspend fun taste(picks: List<RadioPick>): List<RadioPick> {
        if (picks.isEmpty()) return picks
        val byId = picks.associateBy { it.track.videoId }
        return brain.rankTracks(picks.map { it.track }, MusicBrainRanker.SURFACE_RADIO).mapNotNull { byId[it.videoId] }
    }

    /**
     * Fork (Dec 27): YouTube Music's radio [page] in Flow's taste order, but no song more than [MAX_LIFT] places ahead of
     * where YouTube Music put it, so its order stays the backbone; a song may still drop as far as taste sends it.
     */
    suspend fun youTube(page: List<RadioPick>): List<RadioPick> {
        val was = page.withIndex().associate { it.value.track.videoId to it.index }
        val ranked = taste(page).withIndex()
        // A song sits at its taste place, or no earlier than MAX_LIFT ahead of YouTube Music's; taste breaks ties.
        val place = { song: IndexedValue<RadioPick> -> maxOf(song.index, (was[song.value.track.videoId] ?: song.index) - MAX_LIFT) }
        return ranked.sortedWith(compareBy(place).thenBy { it.index }).map { it.value }
    }

    /** [picks] in their own order, less the ones the music brain hides from radio. */
    suspend fun unhidden(picks: List<RadioPick>): List<RadioPick> {
        if (picks.isEmpty()) return picks
        val shown = brain.rankTracks(picks.map { it.track }, MusicBrainRanker.SURFACE_RADIO).mapTo(HashSet()) { it.videoId }
        return picks.filter { it.track.videoId in shown }
    }

    /** [picks] spread so no artist bunches up after [after]. */
    fun spread(
        picks: List<RadioPick>,
        after: MusicTrack?,
    ): List<RadioPick> {
        val byId = picks.associateBy { it.track.videoId }
        return brain.sequenceRadioBatch(picks.map { it.track }, after, MusicRadioPlanner.MAX_POOL_SIZE).mapNotNull { byId[it.videoId] }
    }

    private companion object {
        /** How far Flow's taste may move a YouTube Music radio song up its list. */
        const val MAX_LIFT = 5
    }
}
