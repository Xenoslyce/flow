// ============================================================================
// THIS IMPLEMENTATION WAS INSPIRED BY METROLIST
// ============================================================================

package io.github.aedev.flow.data.lyrics

import io.github.aedev.flow.data.localmedia.LocalMediaIds
import okhttp3.OkHttpClient

/**
 * LyricsProvider implementation for the SimpMusic service.
 * Delegates to SimpMusicLyrics service which returns structured LyricsEntry with word timestamps.
 */
class SimpMusicLyricsProvider(
    client: OkHttpClient,
) : LyricsProvider {
    override val name = "SimpMusic"

    override val answersById = true

    private val simpMusic = SimpMusicLyrics(client)

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        album: String?,
    ): Result<List<LyricsEntry>> {
        // A device file's id names no video, so an id-keyed lookup can only miss.
        if (LocalMediaIds.isLocal(id)) return Result.failure(LyricsNotFoundException())
        return simpMusic.getLyrics(id, duration)
    }
}
