package io.github.aedev.flow.data.localmedia.covers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CoverArtSearchTest {
    @Test
    fun `album query groups each field's words`() {
        assertThat(MusicBrainzQuery.releaseGroups("Daft Punk", "Discovery (Remastered)"))
            .isEqualTo("releasegroup:(Discovery \\(Remastered\\)) AND artist:(Daft Punk)")
    }

    @Test
    fun `a missing artist searches by album alone`() {
        assertThat(MusicBrainzQuery.releaseGroups("  ", "Homework")).isEqualTo("releasegroup:(Homework)")
    }

    @Test
    fun `no album or title means no search`() {
        assertThat(MusicBrainzQuery.releaseGroups("Daft Punk", " ")).isNull()
        assertThat(MusicBrainzQuery.recordings("Daft Punk", "")).isNull()
    }

    @Test
    fun `operators and lone punctuation are dropped, specials escaped`() {
        assertThat(MusicBrainzQuery.words("Rock AND Roll - Live: 1999 \"x\" / OR not"))
            .containsExactly("Rock", "Roll", "Live\\:", "1999", "\\\"x\\\"")
            .inOrder()
    }

    @Test
    fun `release group results read title, credit, year and type, best first`() {
        val body =
            """
            {"created":"2026-01-01T00:00:00.000Z","count":2,"offset":0,"release-groups":[
              {"id":"11111111-2222-3333-4444-555555555555","score":72,"title":"Discovery Live","primary-type":"Album",
               "artist-credit":[{"name":"Daft Punk","artist":{"id":"x","name":"Daft Punk"}}]},
              {"id":"48117b82-8c4f-3a2c-9f3c-cb2c1b7ef0b3","score":100,"title":"Discovery","primary-type":"Album",
               "first-release-date":"2001-02-26","secondary-types":[],
               "artist-credit":[{"name":"Daft Punk","joinphrase":" & ","artist":{"id":"x"}},{"name":"Friends"}]}
            ]}
            """.trimIndent()
        val results = MusicBrainzResults.releaseGroups(body)
        assertThat(results.map { it.title }).containsExactly("Discovery", "Discovery Live").inOrder()
        assertThat(results.first().artist).isEqualTo("Daft Punk & Friends")
        assertThat(results.first().year).isEqualTo("2001")
        assertThat(results.first().type).isEqualTo("Album")
        assertThat(results.first().thumbnailUrl)
            .isEqualTo("https://coverartarchive.org/release-group/48117b82-8c4f-3a2c-9f3c-cb2c1b7ef0b3/front-250")
    }

    @Test
    fun `ids that aren't MusicBrainz ids never reach a URL`() {
        val body = """{"release-groups":[{"id":"../../evil","title":"X","score":100},{"id":"","title":"Y"}]}"""
        assertThat(MusicBrainzResults.releaseGroups(body)).isEmpty()
    }

    @Test
    fun `recording results offer each album once, official albums first`() {
        val body =
            """
            {"recordings":[{"score":100,"title":"One More Time","artist-credit":[{"name":"Daft Punk"}],"releases":[
              {"title":"Hits 2001","status":"Official","date":"2001",
               "release-group":{"id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa","primary-type":"Album","secondary-types":["Compilation"]}},
              {"title":"One More Time","status":"Official","date":"2000-11-13",
               "release-group":{"id":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb","title":"One More Time","primary-type":"Single"}},
              {"title":"Discovery","status":"Official","date":"2001-03-12",
               "release-group":{"id":"cccccccc-cccc-cccc-cccc-cccccccccccc","title":"Discovery","primary-type":"Album"}},
              {"title":"Discovery","status":"Official","date":"2001-02-26",
               "release-group":{"id":"cccccccc-cccc-cccc-cccc-cccccccccccc","title":"Discovery","primary-type":"Album"}}
            ]}]}
            """.trimIndent()
        val results = MusicBrainzResults.recordings(body)
        assertThat(results.map { it.releaseGroupId })
            .containsExactly(
                "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                "cccccccc-cccc-cccc-cccc-cccccccccccc",
                "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
            ).inOrder()
        assertThat(results.first().title).isEqualTo("Hits 2001")
        assertThat(results[1].year).isEqualTo("2001")
    }

    @Test
    fun `a broken response finds nothing rather than failing`() {
        assertThat(MusicBrainzResults.releaseGroups("<html>busy</html>")).isEmpty()
        assertThat(MusicBrainzResults.recordings("{\"recordings\":")).isEmpty()
    }
}
