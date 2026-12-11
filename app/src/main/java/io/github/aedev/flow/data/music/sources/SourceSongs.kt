package io.github.aedev.flow.data.music.sources

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack

/** A SoundCloud or Bandcamp song as a queue entry; its page goes in [MusicTrack.sourceUrl] for Share. */
fun SourceSong.toMusicTrack(): MusicTrack =
    MusicTrack(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = artworkUrl,
        duration = durationSeconds,
        views = plays,
        likes = likes,
        sourceUrl = pageUrl,
        album = album,
        artists = listOfNotNull(MusicArtist(artist).takeIf { artist.isNotBlank() }),
        year = year,
    )
