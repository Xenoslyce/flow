package io.github.aedev.flow.data.music.sources

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** SoundCloud's charts and Bandcamp's discover list, read from answers shaped like NewPipe's and Camper's. */
class SourceChartsTest {
    @Test
    fun `a charts page gives each row's track and skips rows without one`() {
        val body =
            """
            {"collection":[
              {"score":1200.0,"track":{"kind":"track","id":11,"title":"Hot One","streamable":true,"policy":"ALLOW",
                "duration":180000,"user":{"username":"maker"}}},
              {"score":900.0},
              {"score":800.0,"track":{"kind":"track","id":12,"title":"Preview","streamable":true,"policy":"SNIP",
                "user":{"username":"other"}}},
              {"score":700.0,"track":{"kind":"track","id":13,"title":"Second","streamable":true,"policy":"MONETIZE",
                "user":{"username":"maker"}}}
            ],"next_href":"https://api-v2.soundcloud.com/charts?offset=20"}
            """.trimIndent()

        val songs = SoundCloudJson.chartSongs(body)

        assertThat(songs.map { it.title }).containsExactly("Hot One", "Second").inOrder()
        assertThat(songs.first().id).isEqualTo(ExternalMusicIds.soundCloud(11L))
        assertThat(SoundCloudJson.chartSongs("not json")).isEmpty()
        assertThat(SoundCloudJson.chartSongs("""{"collection":[]}""")).isEmpty()
    }

    @Test
    fun `the discover list names each release's page from its url hints`() {
        val body =
            """
            {"items":[
              {"primary_text":"Album","secondary_text":"Band","band_id":5,"id":9,"type":"a",
                "url_hints":{"subdomain":"someband","slug":"an-album","item_type":"a"}},
              {"primary_text":"Single","secondary_text":"Solo","band_id":6,"id":10,"type":"t",
                "url_hints":{"subdomain":"solo-act","slug":"a-single","item_type":"t"}},
              {"primary_text":"Custom","url_hints":{"custom_domain":"music.example.com","slug":"x","item_type":"a"}},
              {"primary_text":"Odd","url_hints":{"subdomain":"evil.example.com/","slug":"x","item_type":"a"}},
              {"primary_text":"Odd slug","url_hints":{"subdomain":"band","slug":"../x","item_type":"a"}},
              {"primary_text":"Again","url_hints":{"subdomain":"someband","slug":"an-album","item_type":"a"}}
            ]}
            """.trimIndent()

        assertThat(BandcampJson.discoverLinks(body))
            .containsExactly("https://someband.bandcamp.com/album/an-album", "https://solo-act.bandcamp.com/track/a-single")
            .inOrder()
        assertThat(BandcampJson.discoverLinks("""{"items":[]}""")).isEmpty()
        assertThat(BandcampJson.discoverLinks("<html>")).isEmpty()
        assertThat(BandcampJson.discoverUrl("top")).isEqualTo("https://bandcamp.com/api/discover/2/get?g=all&s=top&p=0&f=all&w=0")
    }
}
