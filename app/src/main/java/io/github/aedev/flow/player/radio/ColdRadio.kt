package io.github.aedev.flow.player.radio

import android.util.Log
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.musicArtistKey

/**
 * Fork (Jan 2), owner: "if something is too obscure it just goes off the deep end", and "yt music officially is better". Flow
 * asks YouTube Music signed out, and signed out it has nothing to go on for a song few people play: IanPlug's "Higher Than U"
 * got Baby Shark, New Year's songs and the Clyde Cline meme, where the official app, signed in, played the song's own scene.
 * Such a radio is cold: hardly any of its first [LOOK] songs are by an artist the listener plays, or by the seed's own artist.
 */
internal object ColdRadio {
    /** How much of a radio page is judged, and how many of those songs have to be warm. */
    const val LOOK = 20
    const val WARM_MIN = 3

    /** The seed's own artist counts this often at most: an obscure artist's other uploads don't make filler warm. */
    const val OWN_MAX = 2

    /** A page shorter than this says too little to call. */
    const val MIN_PAGE = 10

    /** Artists the listener has to have played before Flow judges by them, so a new listener's radio is never called cold. */
    const val MIN_KNOWN = 300

    /** How many songs near the seed are tried as a warm radio's start. */
    const val MAX_ANCHORS = 3

    /** Songs among [page]'s first [LOOK] by an artist in [known], with the seed's own artist counted [OWN_MAX] times at most. */
    fun warmCount(
        page: List<MusicTrack>,
        seed: MusicTrack?,
        known: Set<String>,
    ): Int {
        val head = page.take(LOOK)
        val played = head.count { knows(it, known) }
        val own = if (seed == null) 0 else head.count { !knows(it, known) && SongIdentity.sameArtist(it.artist, seed.artist) }
        return played + own.coerceAtMost(OWN_MAX)
    }

    fun isCold(
        page: List<MusicTrack>,
        seed: MusicTrack?,
        known: Set<String>,
    ): Boolean = known.size >= MIN_KNOWN && page.size >= MIN_PAGE && warmCount(page, seed, known) < WARM_MIN

    /** Songs from [near] a cold radio can restart from: on YouTube, not the seed, by an artist the listener plays. */
    fun anchors(
        near: List<MusicTrack>,
        seed: MusicTrack,
        known: Set<String>,
    ): List<MusicTrack> =
        near
            .filter { it.videoId != seed.videoId && !MusicIds.isOffYouTube(it.videoId) && knows(it, known) }
            .distinctBy { it.videoId }
            .take(MAX_ANCHORS)

    /** Whether the listener plays one of [track]'s artists, matched the way the tune chips match them ([RadioTuning]). */
    fun knows(
        track: MusicTrack,
        known: Set<String>,
    ): Boolean {
        val credits = track.artists.map { it.id to it.name }.ifEmpty { listOf(null to track.artist) }
        return credits.any { (id, name) ->
            val byName = name.trim().lowercase()
            musicArtistKey(id, name) in known || (byName.isNotEmpty() && byName in known)
        }
    }
}

/**
 * YouTube Music's radio for [seedId], warmed: a cold one ([ColdRadio]) restarts from a song near the seed by an artist the
 * listener plays, found in YouTube's up next and YouTube Music's related songs for it; with none, the mix is dropped
 * ([YouTubeRadioFeed.dropMix]), so the radio's other sources open it and Flow's station, which knows no more, stays out.
 */
internal suspend fun RadioOrder.warmStart(
    feed: YouTubeRadioFeed,
    lanes: RadioLanes,
    seedId: String,
    playlistId: String?,
    seed: MusicTrack?,
    served: Set<String>,
): YouTubeRadioFeed.Page? {
    val page = feed.start(seedId, playlistId, seed, served)
    if (page == null) Log.d(COLD_TAG, "No YouTube Music radio for seed $seedId")
    if (page == null || playlistId != null || seed == null) return page
    val known = knownArtists()
    if (!ColdRadio.isCold(page.tracks, seed, known)) return page
    val near =
        lanes.fetch(RadioLane.YOUTUBE_VIDEO, seed, feed.youTubeSeedId, NEAR_SONGS).map { it.track } +
            feed.youTubeSeedId?.let { YouTubeMusicService.getRelatedMusic(it, NEAR_SONGS, audioOnly = true) }.orEmpty()
    val warm = ColdRadio.warmCount(page.tracks, seed, known)
    for (anchor in ColdRadio.anchors(near, seed, known)) {
        val restarted = feed.restart(anchor.videoId, served) ?: continue
        if (ColdRadio.isCold(restarted.tracks, seed, known)) continue
        lanes.log.cold(page.tracks, warm, anchor)
        return restarted.copy(filters = page.filters)
    }
    lanes.log.cold(page.tracks, warm, null)
    feed.dropMix()
    return null
}

/** A refill's YouTube Music songs, or none when they came back cold: a radio that drifted into filler stops there. */
internal suspend fun RadioOrder.warm(
    songs: List<MusicTrack>,
    seed: MusicTrack?,
    lanes: RadioLanes,
): List<MusicTrack> {
    if (songs.isEmpty()) return songs
    val known = knownArtists()
    if (!ColdRadio.isCold(songs, seed, known)) return songs
    lanes.log.cold(songs, ColdRadio.warmCount(songs, seed, known), null)
    return emptyList()
}

private const val COLD_TAG = "MusicRadio"
private const val NEAR_SONGS = 20
