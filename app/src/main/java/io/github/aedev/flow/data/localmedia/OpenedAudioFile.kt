package io.github.aedev.flow.data.localmedia

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log

/**
 * An audio file another app asked Flow to open, as the MediaStore song it is. File managers hand
 * over MediaStore URIs, document URIs or their own content URIs, so each is tried in turn; a file
 * MediaStore can't see (not scanned yet, or music access not granted) has no id.
 */
internal object OpenedAudioFile {
    private const val TAG = "OpenedAudioFile"
    private const val AUDIO_PREFIX = "audio/"

    // Ogg files are often typed as application/ogg rather than audio/ogg.
    private val OTHER_AUDIO_TYPES = setOf("application/ogg", "application/x-ogg", "application/flac", "application/x-flac")

    /** The audio file [intent] opens, or null when it opens something else. */
    fun uriIn(
        resolver: ContentResolver,
        intent: Intent,
    ): Uri? {
        if (intent.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        if (uri.scheme != ContentResolver.SCHEME_CONTENT && uri.scheme != ContentResolver.SCHEME_FILE) return null
        val type = intent.type ?: runCatching { resolver.getType(uri) }.getOrNull() ?: return null
        return uri.takeIf { isAudioType(type) }
    }

    fun isAudioType(type: String): Boolean {
        val lower = type.lowercase()
        return lower.startsWith(AUDIO_PREFIX) || lower in OTHER_AUDIO_TYPES
    }

    /** The MediaStore id of the song at [uri], or null when MediaStore has no single match for it. */
    fun mediaStoreId(
        context: Context,
        uri: Uri,
    ): Long? =
        attempt { fromMediaUri(uri) }
            ?: attempt { fromDocument(context, uri) }
            ?: attempt { fromPath(context.contentResolver, uri) }
            ?: attempt { fromNameAndSize(context.contentResolver, uri) }

    /** What the file calls itself, for a song MediaStore has but the library leaves out. */
    fun displayName(
        resolver: ContentResolver,
        uri: Uri,
    ): String? =
        attempt {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun fromMediaUri(uri: Uri): Long? = uri.takeIf { it.authority == MediaStore.AUTHORITY }?.lastPathSegment?.toLongOrNull()

    private fun fromDocument(
        context: Context,
        uri: Uri,
    ): Long? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !DocumentsContract.isDocumentUri(context, uri)) return null
        return MediaStore.getMediaUri(context, uri)?.lastPathSegment?.toLongOrNull()
    }

    @Suppress("DEPRECATION")
    private fun fromPath(
        resolver: ContentResolver,
        uri: Uri,
    ): Long? {
        val path = uri.takeIf { it.scheme == ContentResolver.SCHEME_FILE }?.path ?: return null
        return singleId(resolver, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path))
    }

    private fun fromNameAndSize(
        resolver: ContentResolver,
        uri: Uri,
    ): Long? {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val (name, size) =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst() || cursor.isNull(0)) return null
                cursor.getString(0) to (if (cursor.isNull(1)) null else cursor.getLong(1))
            } ?: return null
        return if (size != null && size > 0) {
            singleId(
                resolver,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?",
                arrayOf(name, size.toString()),
            )
        } else {
            singleId(resolver, "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(name))
        }
    }

    /** The one song matching [selection]; none when two files could be it. */
    private fun singleId(
        resolver: ContentResolver,
        selection: String,
        args: Array<String>,
    ): Long? =
        resolver
            .query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID), selection, args, null)
            ?.use { cursor -> if (cursor.count == 1 && cursor.moveToFirst()) cursor.getLong(0) else null }

    /** Another app's provider can fail in any way, so one step failing moves on to the next. */
    private inline fun <T> attempt(block: () -> T?): T? =
        try {
            block()
        } catch (e: RuntimeException) {
            Log.w(TAG, "One way of finding an opened file failed", e)
            null
        }
}
