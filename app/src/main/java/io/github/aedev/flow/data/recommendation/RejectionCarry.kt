package io.github.aedev.flow.data.recommendation

import android.content.Context
import android.util.Log
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Fork (#66 B.6, Bandit's call): what the viewer chose to hide, kept beside the engine. The engine never leaves the
 * device (#907), so a new phone used to bring back the library with every blocked channel and "Not interested" mark
 * gone. This small store moves with the library, and a first start that finds no brain to load or migrate starts
 * from it.
 */
@Serializable
internal data class CarriedRejections(
    val blockedChannels: Set<String> = emptySet(),
    val blockedTopics: Set<String> = emptySet(),
    val suppressedVideoIds: Map<String, Long> = emptyMap(),
    val suppressedChannels: Map<String, Long> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = blockedChannels.isEmpty() && blockedTopics.isEmpty() && suppressedVideoIds.isEmpty() && suppressedChannels.isEmpty()

    /** A fresh brain that hides what this held, and has learned nothing else. */
    fun seed(): UserBrain =
        UserBrain(
            blockedChannels = blockedChannels,
            blockedTopics = blockedTopics,
            suppressedVideoIds = suppressedVideoIds,
            suppressedChannels = suppressedChannels,
        )

    companion object {
        fun of(brain: UserBrain): CarriedRejections =
            CarriedRejections(
                blockedChannels = brain.blockedChannels,
                blockedTopics = brain.blockedTopics,
                suppressedVideoIds = brain.suppressedVideoIds,
                suppressedChannels = brain.suppressedChannels,
            )
    }
}

internal object RejectionCarry {
    /** In the library scope: a new phone gets it (data_extraction_rules), the cloud backup doesn't. */
    const val FILE_NAME = "flow_feed_rejections_v1.json"
    private const val TAG = "RejectionCarry"

    private val json = Json { ignoreUnknownKeys = true }
    private val lastKept = ConcurrentHashMap<String, CarriedRejections>()
    private val writing = Mutex()

    /** Keeps [brain]'s hides for a new phone; writes only when they changed since the last write in this process. */
    suspend fun keep(
        context: Context,
        brain: UserBrain,
    ) {
        val file = file(context)
        val now = CarriedRejections.of(brain)
        if (lastKept[file.path] == now) return
        writing.withLock {
            if (lastKept[file.path] == now) return
            if (now.isEmpty && !file.exists()) {
                lastKept[file.path] = now
                return
            }
            if (write(file, now)) lastKept[file.path] = now
        }
    }

    /** The brain a first start begins with when there is nothing to load or migrate: the carried hides, or null. */
    fun seedBrain(context: Context): UserBrain? =
        read(file(context))?.takeUnless { it.isEmpty }?.also { Log.i(TAG, "Starting from carried hides") }?.seed()

    internal fun read(file: File): CarriedRejections? =
        if (!file.isFile) {
            null
        } else {
            runCatching { json.decodeFromString(CarriedRejections.serializer(), file.readText()) }
                .onFailure { Log.w(TAG, "Unreadable carried hides", it) }
                .getOrNull()
        }

    internal fun write(
        file: File,
        value: CarriedRejections,
    ): Boolean =
        runCatching {
            file.parentFile?.mkdirs()
            val partial = File(file.parentFile, "${file.name}.partial")
            partial.writeText(json.encodeToString(CarriedRejections.serializer(), value))
            if (!partial.renameTo(file)) {
                partial.delete()
                error("Could not replace ${file.name}")
            }
        }.onFailure { Log.w(TAG, "Could not keep hides for a new phone", it) }
            .isSuccess

    private fun file(context: Context): File = ProfileFiles.dataStore(context, StoreScope.PROFILE_LIBRARY, FILE_NAME)
}
