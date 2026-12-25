package io.github.aedev.flow.data.shorts

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.pages.channel.ChannelShortsPage
import io.github.aedev.flow.innertube.pages.reel.ReelLockup
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Fork (#66 9.5): an upload newer than the cached Shorts tab read is looked up again, not filed as a video. */
class ChannelReelIndexNewUploadTest {
    private val channelId = "UCnew"

    @After
    fun tearDown() = unmockkAll()

    private fun video(
        id: String,
        at: Long,
    ) = Video(
        id = id,
        title = id,
        channelName = "Chan",
        channelId = channelId,
        thumbnailUrl = "",
        duration = 0,
        viewCount = 0L,
        uploadDate = "",
        timestamp = at,
        timestampIsExact = true,
    )

    private fun page(vararg ids: String) =
        ChannelShortsPage(shorts = ids.map { ReelLockup(id = it, title = it, viewCount = 0L) }, sorts = emptyList(), continuation = null)

    @Test
    fun `a Short uploaded after the cached read is found on a fresh read`() =
        runTest {
            mockkObject(YouTube)
            coEvery { YouTube.channelShorts(channelId) } returnsMany listOf(Result.success(page("old")), Result.success(page("old", "new")))
            val index = ChannelReelIndex()
            index.markReels(channelId, listOf(video("old", at = 500L)), nowMillis = 1_000L)

            val fresh = listOf(video("new", at = 1_500L))

            assertNull(index.markReelsIfCached(channelId, fresh, nowMillis = 2_000L))
            assertEquals(true, index.markReels(channelId, fresh, nowMillis = 2_000L)!!.single().isShort)
        }
}
