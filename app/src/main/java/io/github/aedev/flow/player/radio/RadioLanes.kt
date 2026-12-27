package io.github.aedev.flow.player.radio

import android.util.Log
import io.github.aedev.flow.data.localmedia.FlowDownloadFiles
import io.github.aedev.flow.data.localmedia.LocalMediaPreferences
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.music.DownloadManager
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.toMusicTrack
import io.github.aedev.flow.data.music.sources.BandcampClient
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.music.sources.SoundCloudClient
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.toMusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.data.scrobble.override.MusicHeuristics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Each source's own "what comes next" for a song, as radio picks with the reason attached:
 * - YouTube videos: the up next list beside the song's video, songs only
 * - your files: [FileRadio], with Flow's own downloads among them picked as the songs they are
 * - SoundCloud: its related tracks for the same song on SoundCloud
 * - Bandcamp: its "you may also like" for the same release on Bandcamp
 * - your listening: [WildRadio] over what Flow remembers of your plays, covers coloured by [CoverColours]
 *
 * When SoundCloud or Bandcamp has no copy of the song, a search for its artist stands in. Their
 * finds play the same song from your files or YouTube Music where either has it ([RadioCopies]). A
 * lane that fails or takes too long gives nothing, and the others carry the radio. Fork: every
 * lane here leaves out fan edits of songs and, from a song, mixes and full albums ([RadioEdits]), your
 * listening included, so one radio once queued doesn't come back.
 * YouTube Music's own radio is [YouTubeRadioFeed].
 */
@Singleton
class RadioLanes
    @Inject
    constructor(
        private val youTube: YouTubeRepository,
        private val localMedia: LocalMediaRepository,
        private val localPreferences: LocalMediaPreferences,
        private val soundCloud: SoundCloudClient,
        private val bandcamp: BandcampClient,
        private val brain: MusicBrainEngine,
        private val covers: CoverColours,
        private val downloads: DownloadManager,
        private val copies: RadioCopies,
        /** Fork (Dec 27): what fits a seed, which gates your files and your listening; the radio session teaches it. */
        val fit: RadioFit,
        /** Fork (Dec 27): how each source does against YouTube Music's radio, kept for the radio session. */
        val scores: RadioScoreboard,
        /** Fork (Dec 27): what each radio decided, for judging Ultra against YouTube Music's radio later. */
        val log: RadioLog,
    ) {
        suspend fun fetch(
            lane: RadioLane,
            seed: MusicTrack,
            youTubeSeedId: String?,
            limit: Int,
        ): List<RadioPick> {
            val picks =
                guarded(lane) {
                    when (lane) {
                        RadioLane.YOUTUBE_MUSIC -> emptyList()
                        RadioLane.YOUTUBE_VIDEO -> youTubeVideos(seed, youTubeSeedId, limit)
                        RadioLane.FILES -> files(seed, limit)
                        RadioLane.SOUNDCLOUD -> soundCloud(seed, limit)
                        RadioLane.BANDCAMP -> bandcamp(seed, limit)
                        RadioLane.LISTENING -> listening(seed, limit)
                    }
                }
            if (lane != RadioLane.SOUNDCLOUD && lane != RadioLane.BANDCAMP) return picks
            // Fork (Dec 27): a search by the seed's artist name, where the source had no list of its own for the song, is no
            // tie to the song: on a fan's upload the "artist" is the uploader. Those finds have to fit too ([RadioFit]).
            val gate = if (picks.any { it.why.signal == RadioSignal.ARTIST }) fit.gate(seed) else null
            val kept = picks.filter { gate == null || it.why.signal != RadioSignal.ARTIST || gate.fits(it.track) }
            if (kept.size < picks.size) log.gated(lane, kept.size, picks.size - kept.size)
            // Fork: a SoundCloud or Bandcamp find plays your file of the song, else YouTube Music's, where either has it.
            return copies.better(kept)
        }

        private suspend fun youTubeVideos(
            seed: MusicTrack,
            youTubeSeedId: String?,
            limit: Int,
        ): List<RadioPick> {
            val id = seed.videoId.takeUnless(MusicIds::isOffYouTube) ?: youTubeSeedId ?: return emptyList()
            return youTube
                .getRelatedCandidates(id)
                .filter { MusicHeuristics.looksLikeMusicVideo(it) && RadioEdits.keeps(it.title, it.duration, seed) }
                .take(limit)
                .map { video ->
                    // A label's "Artist - Song" upload is credited to the artist it names.
                    val track = video.toMusicTrack()
                    val credited = SongIdentity.titleCredit(track.title, track.artist)
                    val named = credited?.let { (artist, song) -> track.copy(title = song, artist = artist) } ?: track
                    RadioPick(named, RadioWhy(RadioLane.YOUTUBE_VIDEO, RadioSignal.UP_NEXT, seed.title))
                }
        }

        private suspend fun files(
            seed: MusicTrack,
            limit: Int,
        ): List<RadioPick> {
            val settings = localPreferences.settings.first()
            val music =
                localMedia.library
                    .first()
                    .music
                    .filter { it.hiddenReason(settings) == null }
            val flowFiles = FlowDownloadFiles(withTimeoutOrNull(DOWNLOADS_WAIT_MS) { downloads.downloadedTracks.first() }.orEmpty())
            val gate = fit.gate(seed)
            // Fork: the files lane leaves fan edits and long mixes out too, as every other lane does; and since Dec 27 a genre
            // tag alone brings no file in: the file has to fit the seed ([RadioFit]).
            val around =
                FileRadio
                    .around(seed, music, limit * FIT_SLACK) { file -> flowFiles.downloadOf(file)?.track }
                    .filter { RadioEdits.keeps(it.track.title, it.track.duration, seed) }
            val fitting = around.filter { gate.fits(it.track) }
            log.gated(RadioLane.FILES, fitting.size, around.size - fitting.size)
            return fitting.take(limit)
        }

        private suspend fun soundCloud(
            seed: MusicTrack,
            limit: Int,
        ): List<RadioPick> {
            val trackId =
                ExternalMusicIds.soundCloudTrackId(seed.videoId)
                    ?: twin(seed, soundCloud.search(query(seed), TWIN_SEARCH))?.let { ExternalMusicIds.soundCloudTrackId(it.id) }
            if (trackId != null) {
                val related =
                    soundCloud
                        .related(trackId, limit + EDIT_SLACK)
                        // Fork (R.2): a reupload of the seed is the seed, whatever its id.
                        .filter { it.id != seed.videoId && !isSeed(seed, it) && RadioEdits.keeps(it.title, it.durationSeconds, seed) }
                        .take(limit)
                if (related.isNotEmpty()) return related.map { it.pick(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, seed.title) }
            }
            // Fork: an untagged file's "Unknown artist" is no one to search for.
            if (RadioPlaceholders.isPlaceholder(seed.artist)) return emptyList()
            return byArtist(seed, soundCloud.search(seed.artist, limit + TWIN_SEARCH), RadioLane.SOUNDCLOUD, limit)
        }

        private suspend fun bandcamp(
            seed: MusicTrack,
            limit: Int,
        ): List<RadioPick> {
            // Only the twin's page is needed from this search, so no row asks for its details.
            val page =
                seed.sourceUrl.takeIf { ExternalMusicIds.kindOf(seed.videoId) != null && it.contains("bandcamp.com") }
                    ?: twin(seed, bandcamp.search(query(seed), detailed = 0))?.pageUrl
            if (!page.isNullOrBlank()) {
                // Each recommendation is a page read, so none are asked for beyond the limit.
                val recommended =
                    bandcamp.recommended(page, limit).filter {
                        it.id != seed.videoId && !isSeed(seed, it) && RadioEdits.keeps(it.title, it.durationSeconds, seed)
                    }
                if (recommended.isNotEmpty()) return recommended.map { it.pick(RadioLane.BANDCAMP, RadioSignal.RECOMMENDED, seed.title) }
            }
            // The artist's songs the radio keeps get their length and cover; search gives neither.
            if (RadioPlaceholders.isPlaceholder(seed.artist)) return emptyList()
            val songs = artistSongs(seed, bandcamp.search(seed.artist, detailed = 0), limit)
            return bandcamp.detailed(songs).map { it.pick(RadioLane.BANDCAMP, RadioSignal.ARTIST, seed.artist) }
        }

        private suspend fun listening(
            seed: MusicTrack,
            limit: Int,
        ): List<RadioPick> {
            val pool = brain.wildPool(seed, WILD_POOL) ?: return emptyList()
            val colours = covers.of(listOf(pool.seed) + pool.songs)
            // Fork: a fan edit radio once queued doesn't come back through your plays. Since Dec 27 a song has to fit the seed
            // ([RadioFit]) before any reason can pick it; with no next-song model yet, being played right after the seed is a tie.
            val gate = fit.gate(seed)
            val after = pool.after.toHashSet()
            val kept = pool.songs.filter { RadioEdits.keeps(it.title, it.duration, seed) }
            val songs = kept.filter { gate.fits(it, sittings = !gate.learned && it.videoId in after) }
            log.gated(RadioLane.LISTENING, songs.size, kept.size - songs.size)
            // Songs your whole history ties in that the working memory forgot: the Last.fm years come back here.
            val known = songs.mapTo(HashSet()) { it.videoId } + pool.seed.videoId
            val companions = gate.companions(COMPANIONS).filter { it.videoId !in known && RadioEdits.keeps(it.title, it.duration, seed) }
            val everyone = songs + companions
            // The songs your sittings keep with the seed, or with the scene's opening songs, are played in the same sittings, so they can say so.
            val scene = everyone.mapNotNull { track -> gate.scene(track)?.let { track.videoId to it } }.toMap()
            val with = (pool.with + everyone.filter { gate.company(it) || it.videoId in scene }.map { it.videoId }).distinct()
            val links = WildLinks(pool.after, with, pool.thisHour, pool.monthTops, pool.lastYear, pool.faded, withAbout = scene)
            // A companion's cover isn't read: its colour could only label it, and reading it means fetching it.
            return WildRadio.picks(
                WildSong(pool.seed, colours[pool.seed.videoId]),
                everyone.map { WildSong(it, colours[it.videoId]) },
                links,
                limit,
            )
        }

        /** The search hit that is the seed's own song, if the source has it. */
        private fun twin(
            seed: MusicTrack,
            hits: List<SourceSong>,
        ): SourceSong? = hits.firstOrNull { SongIdentity.sameSong(seed.title, seed.artist, it.title, it.artist) }

        private fun isSeed(
            seed: MusicTrack,
            song: SourceSong,
        ) = SongIdentity.sameSong(seed.title, seed.artist, song.title, song.artist)

        /** The artist's other songs a search found, the seed itself left out. */
        private fun byArtist(
            seed: MusicTrack,
            hits: List<SourceSong>,
            lane: RadioLane,
            limit: Int,
        ): List<RadioPick> = artistSongs(seed, hits, limit).map { it.pick(lane, RadioSignal.ARTIST, seed.artist) }

        private fun artistSongs(
            seed: MusicTrack,
            hits: List<SourceSong>,
            limit: Int,
        ): List<SourceSong> =
            hits
                .filter {
                    SongIdentity.sameArtist(it.artist, seed.artist) &&
                        !SongIdentity.sameSong(seed.title, seed.artist, it.title, it.artist) &&
                        RadioEdits.keeps(it.title, it.durationSeconds, seed)
                }.take(limit)

        private fun query(seed: MusicTrack): String =
            listOf(seed.artist, seed.title).filterNot(RadioPlaceholders::isPlaceholder).joinToString(" ").trim()

        private fun SourceSong.pick(
            lane: RadioLane,
            signal: RadioSignal,
            about: String,
        ) = RadioPick(toMusicTrack(), RadioWhy(lane, signal, about), tags)

        private suspend fun guarded(
            lane: RadioLane,
            block: suspend () -> List<RadioPick>,
        ): List<RadioPick> =
            try {
                withTimeoutOrNull(LANE_TIMEOUT_MS) { block() }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Radio lane $lane failed: ${e.message}")
                emptyList()
            }

        private companion object {
            const val TAG = "RadioLanes"
            const val LANE_TIMEOUT_MS = 12_000L
            const val TWIN_SEARCH = 10

            /** Fork: how many more a list is asked for than radio keeps, so the fan edits left out ([RadioEdits]) leave it full. */
            const val EDIT_SLACK = 10
            const val DOWNLOADS_WAIT_MS = 3_000L

            /** Fork: how many more files are asked for than radio keeps, so the ones that don't fit the seed leave it full. */
            const val FIT_SLACK = 4

            /** Fork: how many songs your whole history ties in may join one batch's pool. */
            const val COMPANIONS = 40

            /** How many remembered songs your listening chooses from. */
            const val WILD_POOL = 400
        }
    }
