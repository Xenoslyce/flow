package io.github.aedev.flow.ui.components.shared.musicoverride

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.scrobble.override.MusicOverrideStore
import io.github.aedev.flow.data.scrobble.override.MusicOverrides
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedChannel
import io.github.aedev.flow.data.scrobble.override.MusicOverrides.MarkedVideo
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The "treat as music" marks, for the video menu, the player settings and the Scrobbling page. */
@HiltViewModel
class MusicOverrideViewModel
    @Inject
    constructor(
        private val store: MusicOverrideStore,
    ) : ViewModel() {
        /** Already loaded eagerly by the store, which the media services read too. */
        val overrides: StateFlow<MusicOverrides> = store.overrides

        fun setVideo(
            video: Video,
            marked: Boolean,
        ) = setVideo(MarkedVideo(video.id, video.title, video.channelName), marked)

        fun setVideo(
            video: MarkedVideo,
            marked: Boolean,
        ) {
            viewModelScope.launch { store.setVideo(video, marked) }
        }

        fun setChannel(
            video: Video,
            marked: Boolean,
        ) = setChannel(MarkedChannel(video.channelId, video.channelName), marked)

        fun setChannel(
            channel: MarkedChannel,
            marked: Boolean,
        ) {
            viewModelScope.launch { store.setChannel(channel, marked) }
        }
    }
