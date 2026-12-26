/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import okhttp3.HttpUrl

/** Exact query shape for one typed server-side search route on an approved page path. */
data class NativePageSearchQueryRule(
    val fixedParameters: Map<String, String>,
    val queryParameter: String? = "query",
    val pageParameter: String? = "page",
    val maxQueryLength: Int = 200,
    val maxPage: Int = 100,
) {
    fun allows(url: HttpUrl): Boolean {
        val variableNames = listOfNotNull(queryParameter, pageParameter)
        val expectedNames = (fixedParameters.keys + variableNames).toSet()
        if (url.queryParameterNames != expectedNames) return false
        if (fixedParameters.any { (name, value) -> url.queryParameterValues(name) != listOf(value) }) {
            return false
        }
        if (queryParameter != null) {
            val values = url.queryParameterValues(queryParameter)
            if (values.size != 1) return false
            val query = values.single() ?: return false
            if (
                query.isBlank() ||
                query.length > maxQueryLength ||
                query != normalizeNativeCatalogQuery(query) ||
                query.any { it.isISOControl() }
            ) {
                return false
            }
        }
        if (pageParameter != null) {
            val values = url.queryParameterValues(pageParameter)
            if (values.size != 1) return false
            val rawPage = values.single() ?: return false
            val page = rawPage.toIntOrNull() ?: return false
            if (page !in 1..maxPage || rawPage != page.toString()) return false
        }
        return true
    }
}
