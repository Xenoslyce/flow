package io.github.aedev.flow.data.recommendation.models

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Fork (Milestone 2): where an on-device model stands, for its settings switch. */
sealed interface ModelState {
    data object Off : ModelState

    data class Downloading(
        val percent: Int,
    ) : ModelState

    /** On, having read [count] songs. */
    data class On(
        val count: Int,
    ) : ModelState

    data object Failed : ModelState
}

/** One file a model needs: where it comes from, and the exact size and SHA-256 it must have. */
data class ModelPart(
    val url: String,
    val size: Long,
    val sha256: String,
)

/**
 * Fork (Milestone 2): fetches a model's file the first time it's turned on, from its maker's own copy, into a
 * temporary file that takes the model's place only once its size and SHA-256 match. Nothing else is trusted.
 */
object ModelDownload {
    private const val BUFFER = 64 * 1024

    fun present(
        part: ModelPart,
        target: File,
    ): Boolean = target.length() == part.size

    /** Downloads [part] into [target]; [progress] gets the bytes read so far. */
    fun fetch(
        client: OkHttpClient,
        part: ModelPart,
        target: File,
        progress: (Long) -> Unit,
    ) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".part")
        val longCalls =
            client
                .newBuilder()
                .cache(null)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        val digest = MessageDigest.getInstance("SHA-256")
        longCalls.newCall(Request.Builder().url(part.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            var read = 0L
            response.body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (read + n > part.size) throw IOException("${target.name} is larger than expected")
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        read += n
                        progress(read)
                    }
                }
            }
            if (read != part.size) throw IOException("${target.name} is $read bytes, not ${part.size}")
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        if (sha != part.sha256) {
            temp.delete()
            throw IOException("${target.name} checksum mismatch")
        }
        if (!temp.renameTo(target)) throw IOException("could not save ${target.name}")
    }
}
