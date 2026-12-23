package io.github.aedev.flow.sync2.data

import io.github.aedev.flow.sync2.changes.IncomingBatch
import io.github.aedev.flow.sync2.changes.batchContent
import io.github.aedev.flow.sync2.changes.parseBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A batch kept for a linked profile that isn't active, and who sent it. */
class Kept(
    val sender: String,
    val batch: IncomingBatch,
    internal val id: Long,
)

/** Batches for linked profiles that aren't active (spec/protocol.md, Profiles), one file each under [root]. */
class KeptBatches(
    private val root: File,
    private val dao: LinkedProfileDao,
) {
    private fun file(id: Long) = File(root, id.toString())

    suspend fun keep(
        link: String,
        sender: String,
        batch: IncomingBatch,
    ) {
        val id = dao.keep(KeptBatchRow(link = link, sender = sender, collection = batch.collection))
        withContext(Dispatchers.IO) {
            root.mkdirs()
            // Fork: written aside and renamed, so a kill mid-write leaves no file (a dropped row), not a truncated one.
            val partial = File(root, "$id.partial")
            partial.writeBytes(batchContent(batch.collection, batch.head, batch.link, batch.lines))
            if (!partial.renameTo(file(id))) partial.delete()
        }
    }

    /** The oldest batch kept for [link]; a row whose file is gone is dropped. */
    suspend fun first(link: String): Kept? {
        while (true) {
            val row = dao.firstKept(link) ?: return null
            val content = withContext(Dispatchers.IO) { file(row.id).takeIf { it.isFile }?.readBytes() }
            // Fork: a file cut short by an older build fails every sync of its profile; it is dropped like a missing one.
            val parsed = content?.let { runCatching { parseBatch(it) }.getOrNull() }
            if (parsed != null) return Kept(row.sender, parsed, row.id)
            dao.applied(row.id)
            withContext(Dispatchers.IO) {
                file(row.id).delete()
                File(root, "${row.id}.partial").delete()
            }
        }
    }

    suspend fun applied(kept: Kept) {
        dao.applied(kept.id)
        withContext(Dispatchers.IO) { file(kept.id).delete() }
    }

    suspend fun count(link: String): Int = dao.keptCount(link)

    /** Drops what was kept for a link this device stopped syncing. */
    suspend fun drop(link: String) {
        for (id in dao.keptIds(link)) {
            dao.applied(id)
            withContext(Dispatchers.IO) { file(id).delete() }
        }
    }
}
