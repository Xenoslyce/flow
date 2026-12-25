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
