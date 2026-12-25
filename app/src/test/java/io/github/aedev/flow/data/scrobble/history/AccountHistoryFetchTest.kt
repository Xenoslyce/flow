package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.AccountHistoryPage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import java.io.IOException

/** Milestone 2, A0: an account's whole history comes in page by page, and a lost page keeps what arrived. */
class AccountHistoryFetchTest {
    private fun recent(
        page: Int,
        pages: Int,
        vararg tracks: String,
    ) = AccountHistoryPage(
        Json
            .parseToJsonElement(
                """{"recenttracks":{"track":[${tracks.joinToString()}],"@attr":{"page":"$page","totalPages":"$pages"}}}""",
            ).jsonObject,
        pages,
    )

    private fun scrobble(
        title: String,
        uts: Long,
    ) = """{"artist":{"#text":"Artist A"},"name":"$title","album":{"#text":""},"date":{"uts":"$uts"}}"""

    private val nowPlaying = """{"artist":{"#text":"Artist A"},"name":"Live now","album":{"#text":""},"@attr":{"nowplaying":"true"}}"""

    private val loved =
        AccountHistoryPage(
            Json
                .parseToJsonElement(
                    """{"lovedtracks":{"track":[{"artist":{"name":"Artist A"},"name":"Song 1","date":{"uts":"1700000000"}}],"@attr":{"totalPages":"1"}}}""",
                ).jsonObject,
            1,
        )

    @Test
    fun `every page and the loved tracks are read`() =
        runBlocking<Unit> {
            val fetched =
                fetchAccountHistory({ isLoved, page ->
                    Result.success(
                        when {
                            isLoved -> loved
                            page == 1 -> recent(1, 2, nowPlaying, scrobble("Song 1", 1_700_000_000))
                            else -> recent(2, 2, scrobble("Song 2", 1_699_000_000))
                        },
                    )
                }, { _, _ -> }, pauseMs = 0)

            assertThat(fetched.complete).isTrue()
            assertThat(fetched.batch.listens.map { it.title }).containsExactly("Song 1", "Song 2")
            assertThat(fetched.batch.likes.map { it.title }).containsExactly("Song 1")
        }

    @Test
    fun `a page that never arrives keeps the plays already read`() =
        runBlocking<Unit> {
            val fetched =
                fetchAccountHistory({ isLoved, page ->
                    when {
                        isLoved -> Result.success(loved)
                        page == 1 -> Result.success(recent(1, 3, scrobble("Song 1", 1_700_000_000)))
                        else -> Result.failure(IOException("rate limited"))
                    }
                }, { _, _ -> }, pauseMs = 0)

            assertThat(fetched.complete).isFalse()
            assertThat(fetched.batch.listens.map { it.title }).containsExactly("Song 1")
            assertThat(fetched.batch.likes).hasSize(1)
        }
}
