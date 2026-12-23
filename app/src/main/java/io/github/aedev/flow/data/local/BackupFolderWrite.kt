package io.github.aedev.flow.data.local

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import io.github.aedev.flow.data.local.dao.PlaylistDao
import io.github.aedev.flow.data.local.entity.PlaylistEntity
import io.github.aedev.flow.data.local.entity.PlaylistVideoCrossRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

private const val PARTIAL_SUFFIX = ".partial"

/**
 * Fork: writes [filename] in the backup folder without risking the copy already there. The new backup goes to a
 * file of its own first; only once it is written whole does it take the old one's place, by a rename where the
 * folder allows one and by a copy otherwise. A write that fails (storage full, a provider error, the process
 * killed) leaves the last good backup untouched, never a truncated one.
 */
internal suspend fun writeBackupToFolder(
    context: Context,
    folderUri: Uri,
    filename: String,
    mimeType: String,
    write: (OutputStream) -> Unit,
): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(folderUri)
            val treeUri = DocumentsContract.buildDocumentUriUsingTree(folderUri, treeDocId)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(folderUri, treeDocId)

            fun find(name: String): Uri? =
                resolver
                    .query(
                        children,
                        arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        var found: String? = null
                        while (found == null && cursor.moveToNext()) {
                            if (cursor.getString(nameCol) == name) found = cursor.getString(idCol)
                        }
                        found?.let { DocumentsContract.buildDocumentUriUsingTree(folderUri, it) }
                    }

            // A partial file a killed run left behind goes first, so the new one keeps its exact name.
            find(filename + PARTIAL_SUFFIX)?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            val partial =
                DocumentsContract.createDocument(resolver, treeUri, mimeType, filename + PARTIAL_SUFFIX)
                    ?: error("Failed to create document: $filename")
            try {
                resolver.openOutputStream(partial, "wt")?.use(write) ?: error("Could not open output stream for $filename")
            } catch (e: Throwable) {
                runCatching { DocumentsContract.deleteDocument(resolver, partial) }
                throw e
            }

            val existing = find(filename)
            val renamed =
                runCatching {
                    existing?.let { DocumentsContract.deleteDocument(resolver, it) }
                    DocumentsContract.renameDocument(resolver, partial, filename)
                }.getOrNull()
            if (renamed == null) {
                // No rename here: the whole new backup is copied over the old one, then its own file goes.
                val target =
                    find(filename) ?: DocumentsContract.createDocument(resolver, treeUri, mimeType, filename)
                        ?: error("Failed to create document: $filename")
                resolver.openInputStream(partial)?.use { input ->
                    resolver.openOutputStream(target, "wt")?.use { input.copyTo(it) } ?: error("Could not open output stream for $filename")
                } ?: error("Could not read back $filename")
                runCatching { DocumentsContract.deleteDocument(resolver, partial) }
            }
            Unit
        }
    }

/**
 * Fork: puts a backup's playlists back without taking anything away. A playlist missing here comes back as the backup
 * had it; one still here keeps its row and its entries, and each entry the backup has that it lacks goes back in its
 * old place when that is free, after the last one otherwise.
 */
internal suspend fun restorePlaylists(
    dao: PlaylistDao,
    playlists: List<PlaylistEntity>,
    entries: List<PlaylistVideoCrossRef>,
) {
    val kept = playlists.filter { dao.getPlaylist(it.id) != null }.mapTo(HashSet()) { it.id }
    playlists.filterNot { it.id in kept }.forEach { dao.insertPlaylist(it) }
    val (merged, fresh) = entries.partition { it.playlistId in kept }
    fresh.forEach { dao.insertPlaylistVideoCrossRef(it) }
    merged.groupBy { it.playlistId }.forEach { (playlistId, backedUp) ->
        val held = dao.getVideoIdsInPlaylist(playlistId).toHashSet()
        val missing = backedUp.sortedBy { it.position }.filter { held.add(it.videoId) }
        if (missing.isNotEmpty()) dao.restorePlaylistVideos(missing)
    }
}
