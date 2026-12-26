package io.github.aedev.flow.data.recommendation.catchup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Fork (Milestone 2): the songs one model's history catch-up has already tried, by history key hash, so a song with no
 * lyrics or no stream isn't fetched again every run. Kept as a plain list of longs.
 */
internal class TriedSongs(
    private val file: File,
) {
    private val hashes = HashSet<Long>()
    private var loaded = false
    private var changed = false

    @Synchronized
    fun contains(hash: Long): Boolean {
        load()
        return hash in hashes
    }

    @Synchronized
    fun add(hash: Long) {
        load()
        changed = hashes.add(hash) || changed
    }

    @Synchronized
    fun save() {
        if (!changed) return
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(hashes.size)
            hashes.forEach(out::writeLong)
        }
        if (temp.renameTo(file)) changed = false
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!file.isFile) return
        runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                repeat(input.readInt()) { hashes += input.readLong() }
            }
        }
    }
}
