package io.github.aedev.flow.innertube.models

/**
 * One tune chip YouTube serves above a radio queue. The chip is a server-issued watch endpoint,
 * not a local filter: applying it asks `next` for that playlist and parameters.
 */
data class MusicQueueFilter(
    val title: String,
    val playlistId: String,
    val params: String? = null,
    val selected: Boolean = false,
)
