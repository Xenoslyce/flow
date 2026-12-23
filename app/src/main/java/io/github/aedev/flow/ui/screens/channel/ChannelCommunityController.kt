package io.github.aedev.flow.ui.screens.channel

import android.util.Log
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.pages.renderer.CommunityPost
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ChannelCommunityUiState(
    val posts: List<CommunityPost> = emptyList(),
    val postsContinuation: String? = null,
    val postsLoaded: Boolean = false,
    val isLoadingPosts: Boolean = false,
    val isLoadingMorePosts: Boolean = false,
    val postsErrorLog: String? = null,
    // Fork: the last load-more failed; the footer offers Retry instead of waiting for a scroll that never comes.
    val morePostsFailed: Boolean = false,
)

internal class ChannelCommunityController(
    private val scope: CoroutineScope,
) {
    private data class ChannelContext(
        val id: String,
        val name: String,
        val avatarUrl: String,
        val postsParams: String?,
    )

    private val _state = MutableStateFlow(ChannelCommunityUiState())
    val state: StateFlow<ChannelCommunityUiState> = _state.asStateFlow()

    private var channel: ChannelContext? = null

    /** [postsParams] is the posts tab's own token from the channel's tab list, when it has one. */
    fun reset(
        channelId: String,
        channelName: String,
        avatarUrl: String,
        postsParams: String?,
    ) {
        channel = ChannelContext(channelId, channelName, avatarUrl, postsParams)
        _state.value = ChannelCommunityUiState()
    }

    fun ensurePostsLoaded() {
        val channelSnapshot = channel ?: return
        val stateSnapshot = _state.value
        if (stateSnapshot.postsLoaded || stateSnapshot.isLoadingPosts) return

        scope.launch(PerformanceDispatcher.networkIO) {
            _state.update { it.copy(isLoadingPosts = true, postsErrorLog = null) }
            YouTube
                .communityPosts(
                    channelSnapshot.id,
                    channelSnapshot.name,
                    channelSnapshot.avatarUrl,
                    channelSnapshot.postsParams,
                ).fold(
                    onSuccess = { page ->
                        if (channel?.id != channelSnapshot.id) return@fold
                        _state.update {
                            it.copy(
                                posts = page.posts,
                                postsContinuation = page.continuation,
                                postsLoaded = true,
                                isLoadingPosts = false,
                            )
                        }
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Failed to load community posts", error)
                        if (channel?.id == channelSnapshot.id) {
                            _state.update {
                                it.copy(
                                    postsLoaded = true,
                                    isLoadingPosts = false,
                                    postsErrorLog =
                                        buildChannelRequestErrorLog(
                                            operation = "community_posts",
                                            channelId = channelSnapshot.id,
                                            error = error,
                                        ),
                                )
                            }
                        }
                    },
                )
        }
    }

    fun retryPosts() {
        _state.update { it.copy(postsLoaded = false, postsErrorLog = null) }
        ensurePostsLoaded()
    }

    fun loadMorePosts() {
        val channelSnapshot = channel ?: return
        val continuation = _state.value.postsContinuation ?: return
        // Fork: claimed before the launch, so two quick calls never fetch the same page twice.
        var claimed = false
        _state.update {
            claimed = !it.isLoadingMorePosts
            if (claimed) it.copy(isLoadingMorePosts = true, morePostsFailed = false) else it
        }
        if (!claimed) return

        scope.launch(PerformanceDispatcher.networkIO) {
            YouTube
                .communityPostsContinuation(
                    continuation,
                    channelSnapshot.name,
                    channelSnapshot.avatarUrl,
                ).fold(
                    onSuccess = { page ->
                        if (channel?.id != channelSnapshot.id) return@fold
                        var grew = false
                        _state.update {
                            val merged = (it.posts + page.posts).distinctBy(CommunityPost::id)
                            grew = merged.size > it.posts.size
                            it.copy(posts = merged, postsContinuation = page.continuation, isLoadingMorePosts = false)
                        }
                        // Fork: a page of repeats moves nothing on screen, so nothing would ask for the next one.
                        if (!grew && page.continuation != null && page.continuation != continuation) loadMorePosts()
                    },
                    onFailure = { error ->
                        Log.e(TAG, "Failed to load more community posts", error)
                        _state.update { it.copy(isLoadingMorePosts = false, morePostsFailed = channel?.id == channelSnapshot.id) }
                    },
                )
        }
    }

    private companion object {
        const val TAG = "ChannelCommunity"
    }
}
