package io.github.aedev.flow.data.localmedia.covers

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import java.io.File

/**
 * Fork: covers picked in Flow for songs on the device, kept in the app's own files, never written
 * into the songs. A song's own pick wins over its album's, and either wins over the cover in the
 * file. Android's backup rules list what leaves the device, and this folder isn't on them.
 */
object PickedCovers {
    /** Which picks the songs looked up so far could use, read once from the folder; null until then. */
    @Volatile
    private var names: Set<String>? = null

    fun find(
        context: Context,
        uri: Uri,
    ): ByteArray? {
        val names = names(context)
        if (names.isEmpty()) return null
        val id = uri.lastPathSegment?.toLongOrNull() ?: return null
        PickedCoverKeys.song(id).takeIf { it in names }?.let { return read(context, it) }
        if (names.none(PickedCoverKeys::isAlbum)) return null
        val album = albumKeyOf(context, uri)?.takeIf { it in names } ?: return null
        return read(context, album)
    }

    fun has(
        context: Context,
        item: LocalMediaItem,
    ): Boolean = keysOf(item).any { it in names(context) }

    /** Keeps [cover] for the song alone, or for every song on its album. */
    fun save(
        context: Context,
        item: LocalMediaItem,
        wholeAlbum: Boolean,
        cover: ByteArray,
    ) {
        val name = if (wholeAlbum) albumKey(item) else PickedCoverKeys.song(item.id)
        val folder = folder(context).apply { mkdirs() }
        val temp = File(folder, "$name.tmp")
        temp.writeBytes(cover)
        if (!temp.renameTo(File(folder, name))) {
            temp.delete()
            error("Couldn't keep the cover")
        }
        // A new album pick should show on this song too, so its own older pick goes.
        if (wholeAlbum) File(folder, PickedCoverKeys.song(item.id)).delete()
        refresh(context)
    }

    /** Drops the song's own pick and its album's, so the file's cover shows again. */
    fun remove(
        context: Context,
        item: LocalMediaItem,
    ) {
        keysOf(item).forEach { File(folder(context), it).delete() }
        refresh(context)
    }

    private fun keysOf(item: LocalMediaItem): List<String> = listOf(PickedCoverKeys.song(item.id), albumKey(item))

    private fun albumKey(item: LocalMediaItem): String = PickedCoverKeys.album(item.path, item.album)

    private fun read(
        context: Context,
        name: String,
    ): ByteArray? = runCatching { File(folder(context), name).readBytes() }.getOrNull()

    private fun names(context: Context): Set<String> = names ?: refresh(context)

    @Synchronized
    private fun refresh(context: Context): Set<String> =
        folder(context)
            .list()
            ?.filter(PickedCoverKeys::isPick)
            ?.toSet()
            .orEmpty()
            .also { names = it }

    /** The same folder and album the library reads for the song (see LocalMediaStore), so the keys agree. */
    @Suppress("DEPRECATION")
    private fun albumKeyOf(
        context: Context,
        uri: Uri,
    ): String? =
        runCatching {
            val columns =
                buildList {
                    add(MediaStore.Audio.Media.ALBUM)
                    add(MediaStore.MediaColumns.DATA)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.MediaColumns.RELATIVE_PATH)
                }
            context.contentResolver.query(uri, columns.toTypedArray(), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val relative = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH).takeIf { it >= 0 }?.let(cursor::getString)
                val path =
                    relative ?: cursor
                        .getString(1)
                        ?.substringBeforeLast('/')
                        ?.plus('/')
                        .orEmpty()
                PickedCoverKeys.album(path, cursor.getString(0).orEmpty())
            }
        }.getOrNull()

    private fun folder(context: Context): File = File(context.filesDir, FOLDER)

    private const val FOLDER = "cover_picks"
}
