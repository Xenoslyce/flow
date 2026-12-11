package io.github.aedev.flow.data.music.sources

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The SoundCloud and Bandcamp readers against answers shaped like the sites' own. */
class SourceJsonTest {
    @Test
    fun `ids round trip and never look like a YouTube id`() {
        val sc = ExternalMusicIds.soundCloud(1_234_567_890L)
        val bc = ExternalMusicIds.bandcamp(42L, 777L)
        assertThat(ExternalMusicIds.soundCloudTrackId(sc)).isEqualTo(1_234_567_890L)
        assertThat(ExternalMusicIds.bandcampIds(bc)).isEqualTo(42L to 777L)
        assertThat(ExternalMusicIds.kindOf("dQw4w9WgXcQ")).isNull()
        assertThat(ExternalMusicIds.kindOf("local_12")).isNull()
        assertThat(ExternalMusicIds.bandcampIds("bandcamp_1_2_3")).isNull()
        assertThat(ExternalMusicIds.streamAddress(sc)).isEqualTo("webmusic:$sc")
        assertThat(ExternalMusicIds.idOfStream("webmusic:$bc")).isEqualTo(bc)
        assertThat(ExternalMusicIds.idOfStream("music://abc")).isNull()
        assertThat(sc.length).isNotEqualTo(11)
    }

    @Test
    fun `a pasted link is told apart from search text by its host`() {
        assertThat(ExternalMusicIds.linkKind("https://soundcloud.com/artist/song")).isEqualTo(MusicSourceKind.SOUNDCLOUD)
        assertThat(ExternalMusicIds.linkKind(" https://m.soundcloud.com/artist/song ")).isEqualTo(MusicSourceKind.SOUNDCLOUD)
        assertThat(ExternalMusicIds.linkKind("https://band.bandcamp.com/track/song")).isEqualTo(MusicSourceKind.BANDCAMP)
        assertThat(ExternalMusicIds.linkKind("https://notsoundcloud.com/x")).isNull()
        assertThat(ExternalMusicIds.linkKind("https://soundcloud.com.evil.example/x")).isNull()
        assertThat(ExternalMusicIds.linkKind("soundcloud.com is cool")).isNull()
    }

    @Test
    fun `the client id is found in the last script that has it`() {
        val html =
            """<script crossorigin src="https://a-v2.sndcdn.com/assets/0-aaa.js"></script>
               <script crossorigin src="https://a-v2.sndcdn.com/assets/49-bbb.js"></script>"""
        assertThat(SoundCloudJson.scriptUrls(html))
            .containsExactly("https://a-v2.sndcdn.com/assets/49-bbb.js", "https://a-v2.sndcdn.com/assets/0-aaa.js")
            .inOrder()
        assertThat(SoundCloudJson.clientIdIn("""x={client_id:"abcdefghijABCDEFGHIJ0123456789xy",env:"production"}"""))
            .isEqualTo("abcdefghijABCDEFGHIJ0123456789xy")
        assertThat(SoundCloudJson.clientIdIn("""?client_id=abcdefghijABCDEFGHIJ0123456789xy&"""))
            .isEqualTo("abcdefghijABCDEFGHIJ0123456789xy")
        assertThat(SoundCloudJson.clientIdIn("nothing here")).isNull()
    }

    @Test
    fun `the phone site's page names the client id in its own data`() {
        val page = """<script id="__NEXT_DATA__">{"props":{"pageProps":{"clientId":"abcdefghijABCDEFGHIJ0123456789xy"}}}</script>"""
        assertThat(SoundCloudJson.clientIdInPage(page)).isEqualTo("abcdefghijABCDEFGHIJ0123456789xy")
        assertThat(SoundCloudJson.clientIdInPage("""<a href="/x?client_id=abcdefghijABCDEFGHIJ0123456789xy">""")).isEqualTo(
            "abcdefghijABCDEFGHIJ0123456789xy",
        )
        assertThat(SoundCloudJson.clientIdInPage("<html></html>")).isNull()
        // Scripts may come from any of the site's asset hosts.
        assertThat(SoundCloudJson.scriptUrls("""<script src="https://a-v2.sndcdn.com/assets/app-1.js"></script>"""))
            .containsExactly("https://a-v2.sndcdn.com/assets/app-1.js")
    }

    @Test
    fun `search keeps playable tracks and reads the publisher's artist`() {
        val songs = SoundCloudJson.songs(SC_SEARCH)
        assertThat(songs.map { it.id }).containsExactly("soundcloud_101", "soundcloud_103", "soundcloud_105").inOrder()
        val first = songs.first()
        assertThat(first.title).isEqualTo("See You Again")
        assertThat(first.artist).isEqualTo("Tyler, The Creator")
        assertThat(first.artworkUrl).isEqualTo("https://i1.sndcdn.com/artworks-abc-t500x500.jpg")
        assertThat(first.durationSeconds).isEqualTo(180)
        assertThat(first.year).isEqualTo(2017)
        assertThat(first.album).isEqualTo("Flower Boy")
        // No publisher artist: the uploader stands in, and the avatar stands in for missing artwork.
        assertThat(songs[1].artist).isEqualTo("someuploader")
        assertThat(songs[1].artworkUrl).isEqualTo("https://i1.sndcdn.com/avatars-x-t500x500.jpg")
        // A label's upload with no credit names the artist in its title.
        assertThat(songs[2].artist).isEqualTo("Night Owl")
        assertThat(songs[2].title).isEqualTo("Midnight Run")
    }

    @Test
    fun `the stream pick prefers AAC over HLS and skips encrypted and preview streams`() {
        val pick = SoundCloudJson.pick(SC_TRACK)!!
        assertThat(pick.transcodingUrl).isEqualTo("https://api-v2.soundcloud.com/media/soundcloud:tracks:101/aac/stream/hls")
        assertThat(pick.isHls).isTrue()
        assertThat(pick.trackAuthorization).isEqualTo("auth-token")
        assertThat(SoundCloudJson.streamUrl("""{"url":"https://playback.media-streaming.soundcloud.cloud/x/playlist.m3u8"}"""))
            .isEqualTo("https://playback.media-streaming.soundcloud.cloud/x/playlist.m3u8")
        assertThat(
            SoundCloudJson.pick(
                """{"media":{"transcodings":[{"url":"u","snipped":true,"format":{"protocol":"hls","mime_type":"audio/mpeg"}}]}}""",
            ),
        ).isNull()
    }

    @Test
    fun `bandcamp search keeps tracks only`() {
        val songs = BandcampJson.searchSongs(BC_SEARCH)
        assertThat(songs).hasSize(1)
        val song = songs.single()
        assertThat(song.id).isEqualTo("bandcamp_555_9001")
        assertThat(song.title).isEqualTo("Night Drive")
        assertThat(song.artist).isEqualTo("Some Band")
        assertThat(song.album).isEqualTo("Roads")
        assertThat(song.pageUrl).isEqualTo("https://someband.bandcamp.com/track/night-drive")
        // The cover is built from the art id: the answer's own "img" address no longer opens.
        assertThat(song.artworkUrl).isEqualTo("https://f4.bcbits.com/img/a123_16.jpg")
        assertThat(
            BandcampJson.searchRequest("a \"b\""),
        ).isEqualTo("""{"search_text":"a \"b\"","search_filter":"t","full_page":true,"fan_id":null}""")
    }

    @Test
    fun `bandcamp details give the mp3 and the full song`() {
        assertThat(BandcampJson.detailsStream(BC_DETAILS)).isEqualTo("https://t4.bcbits.com/stream/abc/mp3-128/9001?p=0&ts=1&t=x")
        val song = BandcampJson.detailsSong(BC_DETAILS)!!
        assertThat(song.id).isEqualTo("bandcamp_555_9001")
        assertThat(song.durationSeconds).isEqualTo(245)
        assertThat(song.artworkUrl).isEqualTo("https://f4.bcbits.com/img/a123_16.jpg")
        assertThat(song.year).isEqualTo(2021)
        assertThat(BandcampJson.detailsUrl(555, 9001))
            .isEqualTo("https://bandcamp.com/api/mobile/24/tralbum_details?band_id=555&tralbum_type=t&tralbum_id=9001")
        assertThat(BandcampJson.detailsUrl(555, 9001, version = 22))
            .isEqualTo("https://bandcamp.com/api/mobile/22/tralbum_details?band_id=555&tralbum_type=t&tralbum_id=9001")
    }

    @Test
    fun `a track page's own player gives the mp3 when the details do not`() {
        val file = """{"mp3-128":"https://t4.bcbits.com/stream/p/mp3-128/9001"}"""
        val tralbum = """{"item_type":"track","trackinfo":[{"track_id":9001,"file":$file}]}"""
        val html = """<script data-tralbum="${tralbum.replace("\"", "&quot;")}"></script>"""
        assertThat(BandcampJson.pageStream(html)).isEqualTo("https://t4.bcbits.com/stream/p/mp3-128/9001")
        assertThat(BandcampJson.pageStream("<html></html>")).isNull()
    }

    @Test
    fun `a track page is read from its own player data`() {
        val tralbum =
            """{"item_type":"track","id":9001,"artist":"Some Band","art_id":123,
               "current":{"band_id":555,"title":"Night Drive","release_date":"07 Mar 2021 00:00:00 GMT"},
               "trackinfo":[{"id":9001,"track_id":9001,"title":"Night Drive","duration":245.5}]}"""
        val html = """<div id="pagedata" data-tralbum="${tralbum.replace("&", "&amp;").replace("\"", "&quot;")}"></div>"""
        val song = BandcampJson.pageSong(html, "https://someband.bandcamp.com/track/night-drive")!!
        assertThat(song.id).isEqualTo("bandcamp_555_9001")
        assertThat(song.durationSeconds).isEqualTo(245)
        assertThat(song.year).isEqualTo(2021)
        assertThat(BandcampJson.pageSong(html.replace("track", "album"), "x")).isNull()
        assertThat(BandcampJson.unescape("&amp;quot;")).isEqualTo("&quot;")
    }

    @Test
    fun `a page's recommendations are the release links after they begin`() {
        val html =
            """<a href="https://someband.bandcamp.com/album/older">discography</a>
               <ol class="recommendations-container">
               <li class="recommended-album"><a class="album-link" href="https://other.bandcamp.com/album/blue-hour?from=footer-cc-a1">x</a></li>
               <li class="recommended-album"><a href="https://other.bandcamp.com/album/blue-hour?from=footer-cc-a1">again</a></li>
               <li class="recommended-album"><a href="https://third.bandcamp.com/track/one-song?from=fa">y</a></li>
               <li><a href="https://someband.bandcamp.com/track/night-drive">self</a></li>
               <li><a href="https://bandcamp.com/discover">not a release</a></li>
               </ol>"""
        assertThat(BandcampJson.recommendedLinks(html, "https://someband.bandcamp.com/track/night-drive"))
            .containsExactly("https://other.bandcamp.com/album/blue-hour", "https://third.bandcamp.com/track/one-song")
            .inOrder()
        assertThat(BandcampJson.recommendedLinks("""<a href="https://other.bandcamp.com/album/a">a</a>""", "x")).isEmpty()
    }

    @Test
    fun `an album page offers its featured track, else its first free one`() {
        val tralbum =
            """{"item_type":"album","id":77,"artist":"Other Band","art_id":321,"featured_track_id":12,
               "current":{"band_id":444,"title":"Blue Hour","release_date":"01 Jan 2019 00:00:00 GMT"},
               "trackinfo":[
                 {"track_id":11,"title":"Locked","duration":100,"file":null},
                 {"track_id":12,"title":"Featured","duration":201.2,"title_link":"/track/featured","file":{"mp3-128":"https://t4.bcbits.com/x"}},
                 {"track_id":13,"title":"Later","duration":150,"file":{"mp3-128":"https://t4.bcbits.com/y"}}]}"""
        val page = "https://other.bandcamp.com/album/blue-hour"
        val html = """<div data-tralbum="${tralbum.replace("&", "&amp;").replace("\"", "&quot;")}"></div>"""
        val song = BandcampJson.featuredSong(html, page)!!
        assertThat(song.id).isEqualTo("bandcamp_444_12")
        assertThat(song.title).isEqualTo("Featured")
        assertThat(song.artist).isEqualTo("Other Band")
        assertThat(song.pageUrl).isEqualTo("https://other.bandcamp.com/track/featured")
        assertThat(song.album).isEqualTo("Blue Hour")

        val noFeature = BandcampJson.featuredSong(html.replace("featured_track_id", "x"), page)!!
        assertThat(noFeature.id).isEqualTo("bandcamp_444_12")
        val nothingFree = html.replace("mp3-128", "mp3-v0")
        assertThat(BandcampJson.featuredSong(nothingFree, page)).isNull()
    }

    private companion object {
        val SC_SEARCH =
            """{"collection":[
                {"kind":"track","id":101,"title":"See You Again","streamable":true,"policy":"ALLOW",
                 "full_duration":180000,"duration":180000,"release_date":"2017-07-21T00:00:00Z",
                 "artwork_url":"https://i1.sndcdn.com/artworks-abc-large.jpg","permalink_url":"https://soundcloud.com/t/see-you-again",
                 "publisher_metadata":{"artist":"Tyler, The Creator","album_title":"Flower Boy"},
                 "user":{"username":"tylerthecreator","avatar_url":"https://i1.sndcdn.com/avatars-t-large.jpg"}},
                {"kind":"track","id":102,"title":"Go+ only","streamable":true,"policy":"SNIP","duration":30000,"user":{"username":"label"}},
                {"kind":"track","id":103,"title":"Bedroom demo","streamable":true,"policy":"ALLOW","duration":95000,
                 "created_at":"2024-01-02T00:00:00Z","artwork_url":null,"permalink_url":"https://soundcloud.com/u/demo",
                 "user":{"username":"someuploader","avatar_url":"https://i1.sndcdn.com/avatars-x-large.jpg"}},
                {"kind":"track","id":105,"title":"Night Owl - Midnight Run","streamable":true,"policy":"ALLOW","duration":200000,
                 "user":{"username":"somelabel"}},
                {"kind":"playlist","id":104,"title":"A set"}
               ],"next_href":null}"""

        val SC_TRACK =
            """{"kind":"track","id":101,"track_authorization":"auth-token","media":{"transcodings":[
                {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:101/enc/stream/hls","snipped":false,
                 "format":{"protocol":"ctr-encrypted-hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""}},
                {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:101/opus/stream/hls","snipped":false,
                 "format":{"protocol":"hls","mime_type":"audio/ogg; codecs=\"opus\""}},
                {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:101/preview/stream/hls","snipped":true,
                 "format":{"protocol":"hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""}},
                {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:101/mp3/stream/hls","snipped":false,
                 "format":{"protocol":"hls","mime_type":"audio/mpeg"}},
                {"url":"https://api-v2.soundcloud.com/media/soundcloud:tracks:101/aac/stream/hls","snipped":false,
                 "format":{"protocol":"hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""}}
               ]}}"""

        val BC_SEARCH =
            """{"auto":{"results":[
                {"type":"b","id":555,"name":"Some Band"},
                {"type":"t","id":9001,"name":"Night Drive","band_id":555,"band_name":"Some Band","album_name":"Roads",
                 "img":"https://f4.bcbits.com/img/a123_2.jpg","art_id":123,"item_url_root":"https://someband.bandcamp.com",
                 "item_url_path":"https://someband.bandcamp.com/track/night-drive"},
                {"type":"a","id":8000,"name":"Roads","band_id":555}
               ]}}"""

        val BC_DETAILS =
            """{"id":9001,"type":"t","title":"Night Drive","tralbum_artist":"Some Band","art_id":123,
               "album_title":"Roads","release_date":1615075200,"bandcamp_url":"https://someband.bandcamp.com/track/night-drive",
               "band":{"band_id":555,"name":"Some Band"},
               "tracks":[{"track_id":9001,"title":"Night Drive","duration":245.5,"is_streamable":true,
                          "streaming_url":{"mp3-128":"https://t4.bcbits.com/stream/abc/mp3-128/9001?p=0&ts=1&t=x"}}]}"""
    }

    @Test
    fun `a SoundCloud song keeps its plays, likes and tags for the radio's tune chips`() {
        val body =
            """{"collection":[{"kind":"track","id":5,"title":"Night Drive","streamable":true,
               "user":{"username":"Producer"},"duration":180000,"permalink_url":"https://soundcloud.com/p/night-drive",
               "playback_count":123456,"likes_count":789,"genre":"Lo-Fi","tag_list":"chill \"late night\""}]}"""
        val song = SoundCloudJson.songs(body).single()
        assertThat(song.plays).isEqualTo(123_456L)
        assertThat(song.likes).isEqualTo(789L)
        assertThat(song.tags).contains("Lo-Fi")
        assertThat(song.tags).contains("chill")
        assertThat(song.toMusicTrack().views).isEqualTo(123_456L)
    }
}
