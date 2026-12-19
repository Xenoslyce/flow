/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import java.time.Instant

internal val NATIVE_FIXED_NOW: Instant = Instant.parse("2026-06-01T00:00:00Z")

internal class NativeFakeFetcher(
    private val responder: (String, String) -> String?,
) : RecipePageFetcher {
    val requests: MutableList<Pair<String, String>> = mutableListOf()

    override fun fetch(url: String): String = throw RecipePageInvalidException()

    override fun fetch(
        recipeId: String,
        url: String,
    ): String {
        requests += recipeId to url
        return responder(recipeId, url) ?: throw RecipePageNotFoundException()
    }
}

internal fun nativeFakeFetcher(vararg responses: Pair<String, String>): NativeFakeFetcher {
    val byUrl = responses.toMap()
    return NativeFakeFetcher { _, url -> byUrl[url] }
}

internal const val UBU_CATALOG_URL = "https://ubu.com/film/"
internal const val UBU_PAGE_URL = "https://ubu.com/film/aalto.html"
internal const val UBU_SOURCE_URL = "https://ubu-mirror.ch/hls/123456/master.m3u8"

internal const val UBU_CATALOG_HTML =
    """
    <html><body>
      <a href="../index.html">UbuWeb</a>
      <a href="aalto.html">Alvar Aalto &amp; Technology</a>
    </body></html>
    """

internal const val UBU_FILM_HTML =
    """
    <html><body>
      <video controls><source src="$UBU_SOURCE_URL" type="application/x-mpegURL"></video>
    </body></html>
    """

internal const val DVIDS_RSS_URL = "https://www.dvidshub.net/rss/video"
internal const val DVIDS_ID = "12345"
internal const val DVIDS_PAGE_URL = "https://www.dvidshub.net/video/12345/defense-health-review"
internal const val DVIDS_HLS_URL = "https://www.dvidshub.net/video/12345.m3u8"
internal const val DVIDS_MP4_URL =
    "https://d34w7g4gy10iej.cloudfront.net/video/2612/DOD_1/DOD_1.mp4"

internal const val DVIDS_RSS_XML =
    """
    <rss><channel>
      <title>DVIDS RSS Feed: Video</title>
      <item>
        <title>Defense &amp; Health Review</title>
        <link>$DVIDS_PAGE_URL</link>
        <author>U.S. Army</author>
      </item>
    </channel></rss>
    """

internal const val DVIDS_PAGE_HTML =
    """
    <html><body><video>
      <source src="/video/$DVIDS_ID.m3u8" type="application/x-mpegURL" />
      <source src="$DVIDS_MP4_URL" type="video/mp4" />
    </video></body></html>
    """

internal const val DVIDS_MP4_PAGE_HTML =
    """
    <html><body><video>
      <source src="$DVIDS_MP4_URL" type="video/mp4" />
    </video></body></html>
    """

internal const val NFAJ_CATALOG_URL = "https://meiji.filmarchives.jp/works/"
internal const val NFAJ_WORK_ID = "01"
internal const val NFAJ_WORK_URL = "https://meiji.filmarchives.jp/works/01.html"
internal const val NFAJ_PLAY_URL = "https://meiji.filmarchives.jp/works/01_play.html"
internal const val NFAJ_HASH = "0123456789abcdef0123456789abcdef"
internal const val NFAJ_IFRAME_URL =
    "https://h10.cs.nii.ac.jp/view/video_view.php?fileName=$NFAJ_HASH"
internal const val NFAJ_MASTER_URL =
    "https://h10.cs.nii.ac.jp/stream/nfc/$NFAJ_HASH/hls/auto/master.m3u8"

internal const val NFAJ_CATALOG_HTML =
    """
    <html><body>
      <h3 class="work-title"><a href="/works/01.html">Autumn Leaves</a></h3>
    </body></html>
    """

internal const val NFAJ_WORK_HTML =
    """
    <html><body><a href="/works/01_play.html">Play</a></body></html>
    """

internal const val NFAJ_PLAY_HTML =
    """
    <html><body><iframe class="video" src="//h10.cs.nii.ac.jp/view/video_view.php?fileName=$NFAJ_HASH"></iframe></body></html>
    """

internal const val NFAJ_IFRAME_HTML =
    """
    <html><body><script>
      poster = "https://h10.cs.nii.ac.jp/stream/nfc/$NFAJ_HASH/poster.png";
    </script></body></html>
    """

internal const val CINEMATA_CATALOG_URL = "https://cinemata.org/api/v1/media?page=1&page_size=24"
internal const val CINEMATA_UID = "11111111-1111-1111-1111-111111111111"
internal const val CINEMATA_PRIVATE_UID = "22222222-2222-2222-2222-222222222222"
internal const val CINEMATA_DETAIL_URL = "https://cinemata.org/api/v1/media/$CINEMATA_UID"
internal const val CINEMATA_MASTER_URL =
    "https://cinemata.org/media/hls/11111111111111111111111111111111/fixture/master.m3u8?v=fixture"

internal const val CINEMATA_CATALOG_JSON =
    """
    {"results":[
      {"uid":"$CINEMATA_UID","title":"Island Voices","media_type":"video","state":"public","duration":1457,"author_name":"Aanchal"},
      {"uid":"$CINEMATA_PRIVATE_UID","title":"Private Clip","media_type":"video","state":"private","duration":10},
      {"uid":"33333333-3333-3333-3333-333333333333","title":"Audio Clip","media_type":"audio","state":"public","duration":10}
    ]}
    """

internal fun cinemataDetailJson(
    licenseUrl: String = "https://creativecommons.org/licenses/by-nc-nd/4.0",
    state: String = "public",
    mediaType: String = "video",
    masterFile: String = "/media/hls/11111111111111111111111111111111/fixture/master.m3u8?v=fixture",
    uid: String = CINEMATA_UID,
): String =
    """
    {"uid":"$uid","title":"Island Voices","media_type":"$mediaType","state":"$state",
     "license_info":{"url":"$licenseUrl"},
     "hls_info":{"master_file":"$masterFile"}}
    """

internal const val ARTE_CATALOG_URL = "https://www.arte.tv/en/"
internal const val ARTE_PROGRAM_ID = "115532-000-A"
internal const val ARTE_CONFIG_URL =
    "https://api.arte.tv/api/player/v2/config/en/$ARTE_PROGRAM_ID"
internal const val ARTE_STREAM_URL =
    "https://manifest-arte.akamaized.net/api/manifest/v1/Generate/fixture/en/x/fixture.m3u8"

internal const val ARTE_CATALOG_HTML =
    """
    <html><body>
      <a href="/en/videos/115532-000-A/machocracy-making-the-male/"><span>Documentary</span></a>
      <a href="/en/videos/115532-000-A/machocracy-making-the-male/"><h1>Machocracy - Making the Male</h1><p>Documentary - 52 min</p></a>
      <a href="/en/videos/RC-024243/naked-above-berlin/"><span>Series</span></a>
      <a href="/en/videos/RC-024243/naked-above-berlin/"><h3>Naked Above Berlin</h3><p>Series - 45 min</p></a>
    </body></html>
    """

internal fun artePlayerJson(
    programId: String = ARTE_PROGRAM_ID,
    allowEmbed: Boolean = true,
    restrictedArea: Boolean = false,
    ageRestriction: String = "NONE",
    rightsBegin: String = "2026-01-01T00:00:00+00:00",
    rightsEnd: String = "2027-01-01T00:00:00+00:00",
    streamUrl: String = ARTE_STREAM_URL,
    providerId: String = ARTE_PROGRAM_ID,
): String =
    """
    {"data":{"id":"$programId","type":"ConfigPlayer","attributes":{
      "metadata":{"providerId":"$providerId","title":"Machocracy - Making the Male"},
      "restriction":{"allowEmbed":$allowEmbed,"ageRestriction":"$ageRestriction",
        "geoblocking":{"restrictedArea":$restrictedArea}},
      "rights":{"begin":"$rightsBegin","end":"$rightsEnd"},
      "streams":[{"url":"$streamUrl","mainQuality":true}]
    }}}
    """

internal const val OKRU_CATALOG_URL = "https://ok.ru/video"
internal const val OKRU_ID = "16863507188298"
internal const val OKRU_LIVE_ID = "16863507188299"
internal const val OKRU_PAGE_URL = "https://ok.ru/video/$OKRU_ID"
internal const val OKRU_MANIFEST_URL = "https://ok6-3.vkuser.net/video.m3u8?fixture=1"

internal const val OKRU_CATALOG_HTML =
    """
    <html><body>
      <div class="video-card js-movie-card __responsive" data-id="$OKRU_ID">
        <img alt="Morning Broadcast"><div class="vid-card_duration">41:16</div>
      </div>
      <div class="video-card js-movie-card __responsive" data-id="$OKRU_LIVE_ID">
        <img alt="Live Desk"><div class="vid-card_live __active">Live</div>
      </div>
    </body></html>
    """

internal fun okRuPageHtml(manifestUrl: String = OKRU_MANIFEST_URL): String =
    """
    <html><body><script>
      window.__cfg = "{&quot;hlsManifestUrl&quot;:&quot;$manifestUrl&quot;,&quot;autoplay&quot;:true}";
    </script></body></html>
    """

internal const val TOKY_CATALOG_URL = "https://www.tokyvideo.com/"
internal const val TOKY_SLUG = "the-eagle-fixture"
internal const val TOKY_ID = "862920"
internal const val TOKY_VIDEO_URL = "https://www.tokyvideo.com/video/$TOKY_SLUG"
internal const val TOKY_EMBED_URL = "https://www.tokyvideo.com/embed/$TOKY_ID"
internal const val TOKY_MP4_URL =
    "https://cdnst96.tokyvideo.com/videos/862/862920/mp4/fixture.mp4?fixture=1"

internal const val TOKY_CATALOG_HTML =
    """
    <html><body>
      <div class="thumb-video thumb-film">
        <a href="$TOKY_VIDEO_URL">
          <p class="info__title">The Eagle (Fixture)</p>
          <p class="info__data"><span>51m</span></p>
        </a>
      </div>
      <div class="thumb-video ">
        <a href="/video/short-film">
          <img alt="Short Film"><span class="duracion">30:07</span>
        </a>
      </div>
    </body></html>
    """

internal const val TOKY_VIDEO_HTML =
    """
    <html><body>
      <h1>The Eagle (Fixture)</h1>
      <iframe src="$TOKY_EMBED_URL"></iframe>
    </body></html>
    """

internal fun tokyEmbedHtml(mp4Url: String = TOKY_MP4_URL): String =
    """
    <html><body><video>
      <source src="$mp4Url" type="video/mp4">
    </video></body></html>
    """

internal const val B98_CATALOG_URL = "https://www.b98.tv/"
internal const val B98_SLUG = "a-scooby-fixture"
internal const val B98_PAGE_URL = "https://www.b98.tv/video/$B98_SLUG/"
internal const val B98_MP4_URL = "https://www.b98.tv/video/A-Scooby-Fixture.mp4"

internal const val B98_CATALOG_HTML =
    """
    <html><body>
      <a class="card" href="/video/$B98_SLUG/">
        <span class="art"><span class="len">20:20</span></span>
        <span class="t">A Scooby Fixture</span>
        <span class="s">What&#39;s New, Scooby-Doo?</span>
      </a>
    </body></html>
    """

internal fun b98PageHtml(
    contentUrl: String = B98_MP4_URL,
    includeJsonLd: Boolean = true,
): String =
    """
    <html><body>
      ${if (includeJsonLd) """<script type="application/ld+json">{"@context":"https://schema.org","@type":"VideoObject","contentUrl":"$contentUrl"}</script>""" else """<video src="$contentUrl"></video>"""}
    </body></html>
    """

internal const val EEM_CATALOG_URL = "https://easterneuropeanmovies.com/"
internal const val EEM_TITLE_ID = "comedy/a-happy-new-year"
internal const val EEM_PAGE_URL = "https://easterneuropeanmovies.com/$EEM_TITLE_ID"
internal const val EEM_MEDIA_URL =
    "https://vcdn.easterneuropeanmovies.com/media=hlsA/EEM/750.mp4"

internal const val EEM_CATALOG_HTML =
    """
    <html><body><section class="slide-content">
      <div class="poster"><img class="post-bg" src="poster.jpg" alt="Poster Alt"></div>
      <div class="original-title small-text">BUÉK!</div>
      <div class="title" data-swiper-parallax="300"><span>A Happy New Year!</span></div>
      <a class="watch-now-button" href="$EEM_PAGE_URL" title="Watch online"><span>Watch Now</span></a>
    </section></body></html>
    """

internal const val EEM_FILM_HTML =
    """
    <html><body><video>
      <source src="//vcdn.easterneuropeanmovies.com/media=hlsA/EEM/750.mp4" type="application/x-mpegURL">
    </video></body></html>
    """

internal const val OTCS_CATALOG_URL = "https://otcs.minuspoint.com/schedule.json"
internal const val OTCS_ROOT_URL = "https://otcs.minuspoint.com/"
internal const val OTCS_STREAM_URL = "https://otcs.minuspoint.com/hls/0/stream.m3u8"

internal const val OTCS_SCHEDULE_JSON =
    """
    {
      "video_start_time": "2026-12-19 06:54:39",
      "coming_up_next": [
        {"type":"normal","name":"Retro Lecture","time":"2026-12-19 06:54:39","unixtime":1797663279.05,"length":3547,"extra_info":""},
        {"type":"extra","name":"","time":"","unixtime":0,"length":0,"extra_info":"Day 034"},
        {"type":"normal","name":"Next Program","time":"2026-12-19 07:55:28","unixtime":1797666928.05,"length":1719,"extra_info":""}
      ],
      "previous_files": [
        {"type":"normal","name":"Previous Program","time":"2026-12-19 05:45:19","unixtime":1797659119.70,"length":1653,"extra_info":""}
      ]
    }
    """

internal const val OTCS_ROOT_HTML =
    """
    <html><body><script>var stream = "/hls/0/stream.m3u8";</script></body></html>
    """
