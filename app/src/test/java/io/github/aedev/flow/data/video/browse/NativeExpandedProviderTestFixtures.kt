/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

internal const val IA_SEARCH_URL =
    "https://archive.org/advancedsearch.php?q=collection%3Afeature_films+AND+mediatype%3Amovies" +
        "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=creator&rows=50&page=1&output=json"
internal const val IA_ID = "night_of_the_living_dead"
internal const val IA_METADATA_URL = "https://archive.org/metadata/$IA_ID"
internal const val IA_FILE_NAME = "night_of_the_living_dead.mp4"
internal const val IA_MEDIA_URL =
    "https://ia801604.us.archive.org/12/items/$IA_ID/$IA_FILE_NAME"
internal const val IA_CATALOG_JSON =
    """
    {"response":{"numFound":3,"start":0,"docs":[
      {"identifier":"$IA_ID","title":"Night of the Living Dead","year":"1968","creator":"George A. Romero"},
      {"identifier":"../bad","title":"Bad Identifier"},
      {"identifier":"another_film","title":["Another Film","Alternate Title"],"year":1927,"creator":["Fritz Lang","Writer"]}
    ]}}
    """
internal const val IA_DEFAULT_FILES_JSON =
    """
    [
      {"name":"poster.jpg","format":"JPEG"},
      {"name":"$IA_FILE_NAME","format":"MPEG4","size":"123456"}
    ]
    """

internal fun iaMetadataJson(
    identifier: String = IA_ID,
    mediaType: String = "movies",
    collection: String = "feature_films",
    accessRestricted: String = "false",
    server: String? = "ia801604.us.archive.org",
    d1: String = "ia801604",
    d2: String = "us.archive.org",
    dir: String = "/12/items/$IA_ID",
    filesJson: String = IA_DEFAULT_FILES_JSON,
): String {
    val serverJson = server?.let { "\"$it\"" } ?: "null"
    return """
        {
          "metadata": {
            "identifier": "$identifier",
            "mediatype": "$mediaType",
            "title": "Night of the Living Dead",
            "collection": "$collection",
            "access-restricted-item": "$accessRestricted"
          },
          "server": $serverJson,
          "d1": "$d1",
          "d2": "$d2",
          "dir": "$dir",
          "files": $filesJson
        }
        """
}

internal const val NASA_SEARCH_URL = "https://images-api.nasa.gov/search?media_type=video&q=NASA"
internal const val NASA_ID = "KSC-2019-fixture"
internal const val NASA_ASSET_URL = "https://images-api.nasa.gov/asset/$NASA_ID"
internal const val NASA_MEDIA_URL =
    "https://images-assets.nasa.gov/video/$NASA_ID/$NASA_ID~medium.mp4"
internal const val NASA_CATALOG_JSON =
    """
    {"collection":{"version":"1.0","items":[
      {"data":[{"nasa_id":"$NASA_ID","title":"Artemis Launch","media_type":"video","center":"KSC"}],
       "links":[{"href":"https://images-assets.nasa.gov/image/thumb.jpg"}]},
      {"data":[{"nasa_id":"audio-fixture","title":"Audio Fixture","media_type":"audio"}]},
      {"data":[{"nasa_id":"missing-title","title":" ","media_type":"video"}]}
    ]}}
    """

internal fun nasaAssetJson(
    nasaId: String = NASA_ID,
    hrefs: List<String> =
        listOf(
            "https://images-assets.nasa.gov/video/$nasaId/$nasaId~orig.mp4",
            "https://images-assets.nasa.gov/video/$nasaId/$nasaId~medium.mp4",
            "https://images-assets.nasa.gov/video/$nasaId/$nasaId~thumb.jpg",
        ),
): String {
    val items =
        hrefs.joinToString(",") { href -> """{"href":"$href"}""" }
    return """{"collection":{"version":"1.0","items":[$items]}}"""
}

internal const val NFB_CATALOG_URL =
    "https://publicapi.nfb.ca/api/v5/films?locale=en&subset=nfb/public&size=200&page=1"
internal const val NFB_SLUG = "longhouse_people"
internal const val NFB_SECOND_SLUG = "le_paysagiste"
internal const val NFB_STREAM_API_URL =
    "https://www.nfb.ca/api/v4/films/$NFB_SLUG/stream"
internal const val NFB_HLS_DIR = "409320_218101_VI18811001"
internal const val NFB_HLS_URL =
    "https://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/$NFB_HLS_DIR.m3u8?Policy=fixture&Signature=fixture"
internal const val NFB_VARIANT_URL =
    "https://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/${NFB_HLS_DIR}_270p/300Kbps.m3u8?Policy=fixture&Signature=fixture"
internal const val NFB_SEGMENT_URL =
    "https://d3acx5b8mnvbua.cloudfront.net/hls/$NFB_HLS_DIR/${NFB_HLS_DIR}_270p/300Kbps_00001.ts?Policy=fixture&Signature=fixture"
internal const val NFB_CATALOG_JSON =
    """
    {"items":[
      {"id":218101,"slug":"$NFB_SLUG","title":"The Longhouse People","category":"film",
       "duration":1382.0,"year":1951,"geoblocked":false,"coming_soon":null,
       "availability":{"is_public":true}},
      {"id":213362,"slug":"$NFB_SECOND_SLUG","title":"Le paysagiste","category":"film",
       "duration":451.0,"year":1976,"geoblocked":false,
       "availability":{"is_public":true}},
      {"id":152216,"slug":"les_histoires_quon_raconte","title":"Les histoires qu'on raconte","category":"film",
       "duration":3358.0,"geoblocked":true,"availability":{"is_public":true}},
      {"id":999001,"slug":"private_film","title":"Private Film","category":"film",
       "duration":100.0,"geoblocked":false,"availability":{"is_public":false}},
      {"id":999002,"slug":"interactive_test","title":"Interactive Test","category":"interactive",
       "duration":100.0,"geoblocked":false,"availability":{"is_public":true}},
      {"id":999003,"slug":"../bad","title":"Bad Slug","category":"film",
       "duration":100.0,"geoblocked":false,"availability":{"is_public":true}},
      {"id":999004,"slug":"$NFB_SLUG","title":"Duplicate Film","category":"film",
       "duration":100.0,"geoblocked":false,"availability":{"is_public":true}},
      {"id":999005,"slug":"missing_title","title":" ","category":"film",
       "duration":100.0,"geoblocked":false,"availability":{"is_public":true}}
    ],"meta":{"pagination":{"total":8,"pages":1,"page":1,"size":200}}}
    """

internal fun nfbStreamJson(hls: String = NFB_HLS_URL): String = """{"hls":"$hls","hls_dv":null,"trigger_warnings":[]}"""

internal const val NFB_NEIGHBOURS_ID = 146716
internal const val NFB_NEIGHBOURS_SLUG = "neighbours_voisins"
internal const val NFB_NEIGHBOURS_JSON =
    """
    {"items":[
      {"id":$NFB_NEIGHBOURS_ID,"slug":"$NFB_NEIGHBOURS_SLUG","title":"Neighbours","category":"film",
       "duration":1592.0,"year":1952,"geoblocked":false,"coming_soon":false,
       "availability":{"is_public":true}},
      {"id":152216,"slug":"les_histoires_quon_raconte","title":"Les histoires qu'on raconte","category":"film",
       "duration":3358.0,"geoblocked":true,"availability":{"is_public":true}}
    ],"meta":{"pagination":{"total":40,"pages":4,"page":1,"size":10}}}
    """
internal const val NFB_EMPTY_SEARCH_JSON = """{"items":[],"meta":{"pagination":{"total":0,"pages":0,"page":1,"size":10}}}"""

internal const val FRAMATUBE_VIDEO_ID = "77850f1e-3373-4160-a13d-5bf96b39e809"
internal const val FRAMATUBE_DETAIL_URL = "https://framatube.org/api/v1/videos/$FRAMATUBE_VIDEO_ID"
internal const val FRAMATUBE_HLS_URL =
    "https://media.tube.tchncs.de/streaming-playlists/hls/$FRAMATUBE_VIDEO_ID/c406cf0f-master.m3u8"
internal const val FRAMATUBE_MP4_URL =
    "https://media.tube.tchncs.de/videos/e1dcbf9c-5282-491d-8c36-25596e329be4-480.mp4"
internal const val FRAMATUBE_MP4_HD_URL =
    "https://media.tube.tchncs.de/videos/7f5b23f5-78ed-436a-9165-5c4d65ad19b1-1080.mp4"
internal const val FRAMATUBE_CATALOG_JSON =
    """
    {"total":1,"data":[
      {"uuid":"$FRAMATUBE_VIDEO_ID","shortUuid":"abc123",
       "name":"Open Web Documentary","duration":644,"channel":{"name":"ndwls"}},
      {"uuid":"not-a-uuid","shortUuid":"bad","name":"Broken","duration":10,"channel":{"name":"x"}}
    ]}
    """

internal fun framatubeDetailJson(
    privacyId: Int = 1,
    withHls: Boolean = true,
    withFiles: Boolean = true,
): String {
    val playlists =
        if (withHls) {
            """[{"type":1,"playlistUrl":"$FRAMATUBE_HLS_URL"}]"""
        } else {
            "[]"
        }
    val files =
        if (withFiles) {
            """[
                {"resolution":{"id":480},"fileUrl":"$FRAMATUBE_MP4_URL","mimeType":"video/mp4"},
                {"resolution":{"id":1080},"fileUrl":"$FRAMATUBE_MP4_HD_URL","mimeType":"video/mp4"}
            ]"""
        } else {
            "[]"
        }
    return """{"uuid":"$FRAMATUBE_VIDEO_ID","name":"Open Web Documentary","duration":644,""" +
        """"privacy":{"id":$privacyId,"label":"Public"},"streamingPlaylists":$playlists,"files":$files}"""
}
