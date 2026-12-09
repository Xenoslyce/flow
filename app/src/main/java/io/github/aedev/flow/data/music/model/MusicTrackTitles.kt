package io.github.aedev.flow.data.music.model

/** The title to show, never the bare video id an older like or restored queue may hold. */
val MusicTrack.displayTitle: String
    get() = title.takeUnless { it.isBlank() || it == videoId }.orEmpty()

/** This track with an id standing in for its title cleared, for a queue read back from disk. */
fun MusicTrack.withoutIdTitle(): MusicTrack = if (title == videoId) copy(title = "") else this
