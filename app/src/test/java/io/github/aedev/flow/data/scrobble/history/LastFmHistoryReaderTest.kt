package io.github.aedev.flow.data.scrobble.history

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant

class LastFmHistoryReaderTest {
    private fun read(vararg files: Pair<String, String>): HistoryBatch {
        val batch = HistoryBatch()
        val reader = LastFmHistoryReader(batch)
        files.forEach { (name, content) -> reader.read(name, content.toByteArray().inputStream()) }
        reader.finish()
        return batch
    }

    @Test
    fun `ghan csv reads quoted rows with their unix times`() {
        val batch =
            read(
                "scrobbles.csv" to
                    """
                    uts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid
                    "1700000000","14 Nov 2023, 22:13","Night Bus","e4e2","Late Shift","","Late Shift (feat. Guest)",""
                    "1570632448","09 Oct 2019, 14:47","Duo One;Duo Two","","Split EP","","Rodeo, ""live"" mix",""
                    """.trimIndent(),
            )

        assertThat(batch.listens.map { Triple(it.artist, it.title, it.atMs) })
            .containsExactly(
                Triple("Night Bus", "Late Shift (feat. Guest)", 1_700_000_000_000L),
                Triple("Duo One;Duo Two", "Rodeo, \"live\" mix", 1_570_632_448_000L),
            ).inOrder()
        assertThat(batch.likes).isEmpty()
        assertThat(batch.unreadable).isEqualTo(0)
    }

    @Test
    fun `a csv without unix times falls back to the written date`() {
        val batch = read("export.csv" to "artist,album,title,date\nBjörk,Post,Hyperballad,\"09 Oct 2019, 14:47\"\n")

        assertThat(batch.listens.single().atMs).isEqualTo(Instant.parse("2019-10-09T14:47:00Z").toEpochMilli())
    }

    @Test
    fun `the older headerless csv is artist, album, track, date`() {
        val batch = read("lastfm.csv" to "Radiohead,OK Computer,Airbag,31 Jan 2020 12:34\r\nBadRow\r\n")

        val listen = batch.listens.single()
        assertThat(listen.artist).isEqualTo("Radiohead")
        assertThat(listen.title).isEqualTo("Airbag")
        assertThat(listen.atMs).isEqualTo(Instant.parse("2020-01-31T12:34:00Z").toEpochMilli())
    }

    @Test
    fun `loved tracks are told by the file name or by a missing album column`() {
        val named =
            read("someone_loved.csv" to "uts,utc_time,artist,artist_mbid,album,track\n1700000000,x,Clams Casino,,,Motivation\n")
        val noAlbum = read("export.csv" to "uts,utc_time,artist,artist_mbid,track,track_mbid\n1700000000,x,Clams Casino,,Motivation,\n")

        for (batch in listOf(named, noAlbum)) {
            assertThat(batch.listens).isEmpty()
            assertThat(batch.likes.single().title).isEqualTo("Motivation")
        }
    }

    @Test
    fun `json pages skip now playing and tell loved tracks by their missing album`() {
        val batch =
            read(
                "scrobbles.json" to
                    """
                    [{"track":[
                      {"artist":{"#text":"Yeat","mbid":""},"album":{"#text":"2093"},"name":"Psycho CEO","@attr":{"nowplaying":"true"}},
                      {"artist":{"#text":"Yeat","mbid":""},"album":{"#text":"2093"},"name":"Breathe","date":{"uts":"1700000000","#text":"x"}}
                    ],"@attr":{"page":"1"}},
                    {"lovedtracks":{"track":[{"artist":{"name":"Yeat","url":"u"},"album":"","name":"Monëy so big","date":{"uts":"1600000000"}}]}}]
                    """.trimIndent(),
            )

        assertThat(batch.listens.map { it.title to it.atMs }).containsExactly("Breathe" to 1_700_000_000_000L)
        assertThat(batch.likes.map { it.title to it.atMs }).containsExactly("Monëy so big" to 1_600_000_000_000L)
    }

    @Test
    fun `a file with nothing known in it counts as unreadable`() {
        val batch = read("notes.json" to """{"hello":"world"}""", "empty.csv" to "", "other.csv" to "a,b\n1,2\n")

        assertThat(batch.unreadable).isEqualTo(3)
        assertThat(batch.listens).isEmpty()
    }

    @Test
    fun `a cut off json file keeps what came before the break`() {
        val whole = """[{"artist":"A","album":"B","name":"One","date":{"uts":"1700000000"}},{"artist":"A","album":"B","name":"Two"}]"""
        val batch = read("scrobbles.json" to whole.substringBefore("wo"))

        assertThat(batch.listens.map { it.title }).containsExactly("One")
    }

    @Test
    fun `a malformed row is skipped, not the rest of the file`() {
        val batch = read("scrobbles.csv" to "uts,artist,album,track\n1700000000,A,B,Bad \"quote\" here\n1700000300,A,B,Good\n")

        assertThat(batch.listens.map { it.title }).contains("Good")
    }

    @Test
    fun `dates in the forms exporters write them`() {
        assertThat(LastFmHistoryReader.parseTime("2023-05-01 21:15")).isEqualTo(Instant.parse("2023-05-01T21:15:00Z").toEpochMilli())
        assertThat(LastFmHistoryReader.parseTime("1 Feb 2021, 09:05")).isEqualTo(Instant.parse("2021-02-01T09:05:00Z").toEpochMilli())
        assertThat(LastFmHistoryReader.parseTime("1700000000")).isEqualTo(1_700_000_000_000L)
        assertThat(LastFmHistoryReader.parseTime("1700000000123")).isEqualTo(1_700_000_000_123L)
        assertThat(LastFmHistoryReader.parseTime("yesterday")).isNull()
    }
}
