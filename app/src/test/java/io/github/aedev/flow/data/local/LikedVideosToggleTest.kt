package io.github.aedev.flow.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory

class LikedVideosToggleTest {
    private val dir = createTempDirectory("liked-videos-toggle").toFile()
    private val jobs = mutableListOf<Job>()

    @After
    fun cleanUp() =
        runBlocking<Unit> {
            jobs.forEach { it.cancelAndJoin() }
            dir.deleteRecursively()
        }

    private fun repository(): Pair<LikedVideosRepository, DataStore<Preferences>> {
        val job = Job().also(jobs::add)
        val store =
            PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + job),
                produceFile = { File(dir, "liked_videos.preferences_pb") },
            )
        return LikedVideosRepository(store) to store
    }

    private fun info(
        videoId: String,
        likedAt: Long,
    ) = LikedVideoInfo(
        videoId = videoId,
        title = "Title $videoId",
        thumbnail = "https://img.example/$videoId.jpg",
        channelName = "Channel $videoId",
        likedAt = likedAt,
        isMusic = true,
        channelId = "UC$videoId",
        durationSeconds = 180,
    )

    @Test
    fun `toggle on stores the info, the LIKED state and the front of the order`() =
        runBlocking<Unit> {
            val (repository, store) = repository()
            repository.likeVideo(info("vid0", 500L))
            val builds = AtomicInteger(0)

            val nowLiked =
                repository.toggleLike("vid1") {
                    builds.incrementAndGet()
                    info("vid1", 1_000L)
                }

            assertThat(nowLiked).isTrue()
            assertThat(builds.get()).isEqualTo(1)
            assertThat(repository.getLikeState("vid1").first()).isEqualTo("LIKED")
            val liked = repository.getAllLikedVideos().first()
            assertThat(liked.first().videoId).isEqualTo("vid1")
            assertThat(liked.first().title).isEqualTo("Title vid1")
            val preferences = store.data.first()
            assertThat(preferences[stringPreferencesKey("liked_videos_order")]).isEqualTo("vid1,vid0")
            val stored = deserializeVideo(checkNotNull(preferences[stringPreferencesKey("video_vid1")]))
            assertThat(stored?.likedAt).isEqualTo(1_000L)
            assertThat(stored?.isMusic).isTrue()
        }

    @Test
    fun `toggle off removes the state and the order entry and keeps the video JSON`() =
        runBlocking<Unit> {
            val (repository, store) = repository()
            repository.likeVideo(info("vid0", 500L))
            repository.likeVideo(info("vid1", 1_000L))
            val builds = AtomicInteger(0)

            val nowLiked =
                repository.toggleLike("vid1") {
                    builds.incrementAndGet()
                    info("vid1", 2_000L)
                }

            assertThat(nowLiked).isFalse()
            assertThat(builds.get()).isEqualTo(0)
            assertThat(repository.getLikeState("vid1").first()).isNull()
            val preferences = store.data.first()
            assertThat(preferences[stringPreferencesKey("liked_videos_order")]).isEqualTo("vid0")
            val kept = deserializeVideo(checkNotNull(preferences[stringPreferencesKey("video_vid1")]))
            assertThat(kept?.videoId).isEqualTo("vid1")
            assertThat(repository.getAllLikedVideos().first().map { it.videoId }).containsExactly("vid0")
        }

    @Test
    fun `two concurrent toggles from unliked land unliked with one true and one false`() =
        runBlocking<Unit> {
            val (repository, store) = repository()
            val builds = AtomicInteger(0)

            val results =
                coroutineScope {
                    (1..2)
                        .map {
                            async {
                                repository.toggleLike("vid1") {
                                    builds.incrementAndGet()
                                    info("vid1", 1_000L)
                                }
                            }
                        }.awaitAll()
                }

            assertThat(results).containsExactly(true, false).inAnyOrder()
            assertThat(builds.get()).isEqualTo(1)
            assertThat(repository.getLikeState("vid1").first()).isNull()
            assertThat(store.data.first()[stringPreferencesKey("liked_videos_order")].orEmpty()).isEmpty()
        }

    @Test
    fun `re-like with poorer info keeps the stored details`() =
        runBlocking<Unit> {
            val (repository, store) = repository()
            val rich =
                LikedVideoInfo(
                    videoId = "vid1",
                    title = "Rich Title",
                    thumbnail = "https://img.example/rich.jpg",
                    channelName = "The Artist",
                    likedAt = 1_000L,
                    isMusic = true,
                    channelId = "UC1",
                    durationSeconds = 200,
                )
            assertThat(repository.toggleLike("vid1") { rich }).isTrue()
            assertThat(repository.toggleLike("vid1") { rich }).isFalse()

            val nowLiked =
                repository.toggleLike("vid1") {
                    LikedVideoInfo(
                        videoId = "vid1",
                        title = "vid1",
                        thumbnail = "",
                        channelName = "",
                        likedAt = 2_000L,
                        isMusic = true,
                        channelId = null,
                        durationSeconds = 0,
                    )
                }

            assertThat(nowLiked).isTrue()
            val stored = deserializeVideo(checkNotNull(store.data.first()[stringPreferencesKey("video_vid1")]))
            assertThat(stored?.title).isEqualTo("Rich Title")
            assertThat(stored?.thumbnail).isEqualTo("https://img.example/rich.jpg")
            assertThat(stored?.channelName).isEqualTo("The Artist")
            assertThat(stored?.channelId).isEqualTo("UC1")
            assertThat(stored?.durationSeconds).isEqualTo(200)
            assertThat(stored?.likedAt).isEqualTo(2_000L)
        }
}
