/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

internal const val MAX_NATIVE_PAGE_CHARS = 2 * 1024 * 1024

private val HTML_ENTITY = Regex("""&(#x[0-9A-Fa-f]{1,6}|#[0-9]{1,7}|[A-Za-z][A-Za-z0-9]{1,31});""")
private val WHITESPACE = Regex("""\s+""")
private val HTML_TAG = Regex("""<[^>]+>""")
private val JS_UNICODE_ESCAPE = Regex("""\\u([0-9A-Fa-f]{4})""")

internal suspend fun catalogCall(block: suspend () -> NativeCatalogResult): NativeCatalogResult =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: RecipePageLoginRequiredException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.REFUSED)
    } catch (error: RecipePageRefusedException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.REFUSED)
    } catch (error: RecipePageNotFoundException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
    } catch (error: RecipePageInvalidException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
    } catch (error: RecipePageHttpException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
    } catch (error: VideoRecipeRequestBlockedException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.INVALID_RESPONSE)
    } catch (error: IOException) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK)
    } catch (error: Exception) {
        NativeCatalogResult.Failed(ProviderCatalogFailure.NETWORK)
    }

internal suspend fun playbackCall(block: suspend () -> NativePlaybackResolution): NativePlaybackResolution =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: RecipePageLoginRequiredException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED)
    } catch (error: RecipePageRefusedException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED)
    } catch (error: RecipePageNotFoundException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.NOT_FOUND)
    } catch (error: RecipePageInvalidException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)
    } catch (error: RecipePageHttpException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)
    } catch (error: VideoRecipeRequestBlockedException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.REFUSED)
    } catch (error: IOException) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.NETWORK)
    } catch (error: Exception) {
        NativePlaybackResolution.Failed(NativePlaybackFailure.INVALID_RESPONSE)
    }

internal fun decodeHtmlEntities(input: String): String =
    HTML_ENTITY.replace(input) { match ->
        val token = match.groupValues[1]
        when {
            token.startsWith("#x", ignoreCase = true) -> {
                val codePoint = token.substring(2).toIntOrNull(16)
                codePoint?.let(::safeCodePointString) ?: match.value
            }

            token.startsWith("#") -> {
                val codePoint = token.substring(1).toIntOrNull()
                codePoint?.let(::safeCodePointString) ?: match.value
            }

            else -> {
                when (token.lowercase()) {
                    "amp" -> "&"
                    "quot" -> "\""
                    "apos" -> "'"
                    "lt" -> "<"
                    "gt" -> ">"
                    "nbsp" -> " "
                    "ccedil" -> "ç"
                    "eacute" -> "é"
                    "egrave" -> "è"
                    "ecirc" -> "ê"
                    "agrave" -> "à"
                    "aacute" -> "á"
                    "acirc" -> "â"
                    "auml" -> "ä"
                    "ouml" -> "ö"
                    "uuml" -> "ü"
                    "ntilde" -> "ñ"
                    "szlig" -> "ß"
                    "ndash" -> "–"
                    "mdash" -> "—"
                    "hellip" -> "…"
                    "lsquo" -> "‘"
                    "rsquo" -> "’"
                    "ldquo" -> "“"
                    "rdquo" -> "”"
                    else -> match.value
                }
            }
        }
    }

private fun safeCodePointString(codePoint: Int): String? =
    when {
        !Character.isValidCodePoint(codePoint) -> null
        codePoint in 0xD800..0xDFFF -> null
        else -> String(Character.toChars(codePoint))
    }

internal fun collapseWhitespace(input: String): String = WHITESPACE.replace(input, " ").trim()

internal fun stripHtmlTags(input: String): String = collapseWhitespace(HTML_TAG.replace(input, " "))

internal fun cleanText(
    raw: String,
    maxChars: Int = 300,
): String = collapseWhitespace(stripHtmlTags(decodeHtmlEntities(raw))).take(maxChars)

internal fun unescapeEmbedded(raw: String): String {
    val unicodeUnescaped =
        JS_UNICODE_ESCAPE.replace(raw) { match ->
            val codePoint = match.groupValues[1].toIntOrNull(16)
            codePoint?.let(::safeCodePointString) ?: match.value
        }
    return decodeHtmlEntities(
        unicodeUnescaped
            .replace("\\/", "/")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\"),
    )
}

internal fun resolveHttpsUrl(
    raw: String,
    baseHost: String,
): String? {
    val text = decodeHtmlEntities(raw.trim())
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    return when {
        text.startsWith("//") -> "https:$text"
        text.startsWith("/") -> "https://$baseHost$text"
        text.startsWith("https://") -> text
        else -> null
    }
}

internal fun parseColonDurationSeconds(raw: String): Int? {
    val match = Regex("""^\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})\s*$""").find(raw) ?: return null
    val hours = match.groupValues[1].toIntOrNull() ?: 0
    val minutes = match.groupValues[2].toIntOrNull() ?: return null
    val seconds = match.groupValues[3].toIntOrNull() ?: return null
    if (minutes > 59 || seconds > 59) return null
    return hours * 3600 + minutes * 60 + seconds
}

internal fun parseCoarseDurationSeconds(raw: String): Int? {
    val cleaned = cleanText(raw)
    parseColonDurationSeconds(cleaned)?.let { return it }
    val match =
        Regex("""^\s*(?:(\d{1,3})\s*h)?\s*(?:(\d{1,3})\s*m(?:in)?)?\s*$""", RegexOption.IGNORE_CASE).find(cleaned)
            ?: return null
    val hours = match.groupValues[1].toIntOrNull()
    val minutes = match.groupValues[2].toIntOrNull()
    if (hours == null && minutes == null) return null
    return (hours ?: 0) * 3600 + (minutes ?: 0) * 60
}

internal fun parseIso8601DurationSeconds(raw: String): Int? {
    val match =
        Regex("""^PT(?:(\d{1,3})H)?(?:(\d{1,3})M)?(?:(\d{1,3})S)?$""").find(raw.trim()) ?: return null
    val hours = match.groupValues[1].toIntOrNull()
    val minutes = match.groupValues[2].toIntOrNull()
    val seconds = match.groupValues[3].toIntOrNull()
    if (hours == null && minutes == null && seconds == null) return null
    return (hours ?: 0) * 3600 + (minutes ?: 0) * 60 + (seconds ?: 0)
}

internal val nativeJson = Json { ignoreUnknownKeys = true }

internal fun parseNativeJsonObject(raw: String): JsonObject? = runCatching { nativeJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()

internal fun parseNativeJsonElement(raw: String): JsonElement? = runCatching { nativeJson.parseToJsonElement(raw) }.getOrNull()

internal fun JsonObject.stringField(key: String): String? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    if (primitive is JsonNull || !primitive.isString) return null
    return primitive.content
}

internal fun JsonObject.numberIntField(key: String): Int? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toIntOrNull()

internal fun JsonObject.numberLongField(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toLongOrNull()

internal fun JsonObject.numberDoubleField(key: String): Double? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toDoubleOrNull()

internal fun JsonObject.boolField(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.toBooleanStrictOrNull()

internal fun JsonObject.objectField(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.arrayField(key: String): JsonArray? = this[key] as? JsonArray

internal fun parseOffsetInstant(raw: String?): Instant? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching { OffsetDateTime.parse(text).toInstant() }
        .getOrElse { runCatching { Instant.parse(text) }.getOrNull() }
}

/**
 * Fork: an HTML attribute's quoted value, read to its own closing quote, so "Don't Look Up" keeps its
 * apostrophe and "'Til Death" still matches. The value is group 1, as with the patterns it replaces.
 */
internal const val QUOTED_ATTRIBUTE_VALUE = """["']((?<=")[^"]+|(?<=')[^']+)["']"""
