package io.github.aedev.flow.data.recommendation

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID

/**
 * A channel identity in one provider's namespace. The same human can hold several
 * (YouTube channel, Twitch login, Kick slug); display names are never identity.
 */
data class ChannelRef(
    val provider: String,
    val channelId: String,
) {
    init {
        require(provider.isNotBlank() && ':' !in provider) { "provider must be non-blank without ':'" }
        require(channelId.isNotBlank()) { "channelId must be non-blank" }
    }

    val key: String get() = "$provider:$channelId"
}

/** How a cross-provider link is known. Only the top two may merge profiles. */
enum class LinkEvidence {
    /** Provider-verified link (e.g. intra-platform CMS managed channels). */

    VERIFIED_LINK,

    /** The viewer explicitly confirmed these accounts are the same creator. */
    USER_LINK,

    /** Co-appearance or a self-asserted URL: a candidate edge, never a merge. */
    CO_APPEARANCE,

    /** Matching display name only: always abstain (ULTRA-054, case V07). */
    NAME_ONLY,
}

/**
 * How likely two accounts are the same creator, from names and audience size alone.
 *
 * Audience is a factor, never a ruling: an exact handle match with millions of followers
 * on one side and tens of thousands on the other (e.g. a 5M-subscriber YouTube channel
 * and a 50K-follower Twitch account with the same handle) is very probably one person,
 * while the same name pair at a dozen followers could easily be an impostor. Even a
 * high score never merges — it only prioritizes the user-confirmation prompt.
 */
internal object CreatorMatchConfidence {
    /** Minimum smaller-side audience for a "probable" suggestion. */
    const val PROBABLE_MIN_FOLLOWERS = 10_000L

    fun score(
        displayNameA: String,
        displayNameB: String,
        handleA: String,
        handleB: String,
        followersA: Long,
        followersB: Long,
    ): Double {
        fun norm(s: String) = s.trim().trimStart('@').lowercase(Locale.ROOT)
        var score = 0.0
        if (norm(handleA) == norm(handleB) && norm(handleA).isNotEmpty()) score += 0.5
        if (norm(displayNameA) == norm(displayNameB) && norm(displayNameA).isNotEmpty()) score += 0.3
        score +=
            when (minOf(followersA, followersB)) {
                in 1_000_000..Long.MAX_VALUE -> 0.2
                in 100_000..999_999 -> 0.15
                in 10_000..99_999 -> 0.1
                in 1_000..9_999 -> 0.05
                else -> 0.0
            }
        return score.coerceAtMost(1.0)
    }

    fun isProbableMatch(
        displayNameA: String,
        displayNameB: String,
        handleA: String,
        handleB: String,
        followersA: Long,
        followersB: Long,
    ): Boolean =
        score(displayNameA, displayNameB, handleA, handleB, followersA, followersB) >= 0.8 &&
            minOf(followersA, followersB) >= PROBABLE_MIN_FOLLOWERS
}

/**
 * Creator identity groups (ULTRA-054). Profile-scoped, device-local, never synced:
 * linking the same creator across providers is a private correction, not an export.
 *
 * Official provider APIs expose no cross-platform verified links (verified 2026-12-13:
 * YouTube `contentOwnerDetails` is intra-platform CMS only, Twitch/Kick expose free-text
 * descriptions), so in practice merges come from explicit user confirmation.
 */
internal class CreatorIdentityStore(
    private val appContext: Context,
    private val injectedDataStore: DataStore<CreatorLinkIndex>? = null,
) {
    companion object {
        private const val TAG = "FlowNeuroEngine"
        const val MAX_GROUPS = 500
    }

    // Serializes load/link/unlink including persist: without it concurrent links read the
    // same snapshot, lose updates in memory, and can persist an older snapshot last.
    private val mutex = Mutex()

    @Serializable
    data class LinkGroup(
        /** Immutable, member-independent unique group id (repr. as creator:<id>). */
        val groupId: String = "",
        val members: List<String> = emptyList(),
        val evidence: String = LinkEvidence.USER_LINK.name,
        val createdAt: Long = 0L,
    ) {
        val canonical: String get() = groupId.ifBlank { members.minOrNull().orEmpty() }
    }

    @Serializable
    data class CreatorLinkIndex(
        val groups: List<LinkGroup> = emptyList(),
    )

    internal object LinkSerializer : Serializer<CreatorLinkIndex> {
        override val defaultValue: CreatorLinkIndex = CreatorLinkIndex()

        override suspend fun readFrom(input: InputStream): CreatorLinkIndex =
            try {
                val text = input.bufferedReader().readText()
                if (text.isBlank()) defaultValue else Json { ignoreUnknownKeys = true }.decodeFromString<CreatorLinkIndex>(text)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to read creator link index", e)
                defaultValue
            }

        override suspend fun writeTo(
            t: CreatorLinkIndex,
            output: OutputStream,
        ) {
            output.write(Json.encodeToString(t).toByteArray())
        }
    }

    private val linkDataStore: DataStore<CreatorLinkIndex> by lazy {
        injectedDataStore ?: DataStoreFactory.create(
            serializer = LinkSerializer,
            produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, "flow_neuro_creator_links_v1.json") },
        )
    }

    @Volatile
    private var groups: List<LinkGroup> = emptyList()

    suspend fun load() {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val raw = linkDataStore.data.first().groups
                    val sanitized = sanitizeLoadedGroups(raw)
                    groups = sanitized
                    // Repair legacy collisions/duplicates durably without transferring
                    // evidence: colliding ids are assigned fresh immutable unique ids.
                    if (sanitized != raw) {
                        if (!persist(sanitized)) {
                            Log.e(TAG, "Failed to persist repaired creator links")
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load creator links", e)
                }
            }
        }
    }

    private fun generateGroupId(): String = "g-" + UUID.randomUUID().toString()

    /**
     * Validates persisted groups: unique non-blank immutable group ids, members unique
     * across groups, at least two members per group. Legacy member-derived colliding ids
     * are replaced by fresh unique ids (membership and evidence retained).
     */
    private fun sanitizeLoadedGroups(raw: List<LinkGroup>): List<LinkGroup> {
        val result = mutableListOf<LinkGroup>()
        val usedIds = mutableSetOf<String>()
        val claimedMembers = mutableSetOf<String>()
        for (g in raw) {
            val members =
                g.members
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .filter { claimedMembers.add(it) }
            if (members.size < 2) {
                members.forEach { claimedMembers.remove(it) }
                continue
            }
            var id = g.groupId.trim()
            if (id.isEmpty() || !usedIds.add(id)) {
                var next = generateGroupId()
                while (!usedIds.add(next)) next = generateGroupId()
                id = next
            }
            result += g.copy(groupId = id, members = members)
        }
        return result
    }

    /** The stable immutable group key for [ref], or its raw provider key when unlinked. */
    fun canonicalKey(ref: ChannelRef): String {
        val group = groups.firstOrNull { ref.key in it.members }
        return if (group == null) ref.key else "creator:" + group.canonical
    }

    /**
     * Links [a] and [b] when [evidence] may merge. Returns false when abstaining
     * (name/co-appearance evidence), when either side is already in a different group,
     * or when the write cannot be persisted (in-memory state is rolled back).
     */
    suspend fun link(
        a: ChannelRef,
        b: ChannelRef,
        evidence: LinkEvidence,
    ): Boolean {
        if (evidence != LinkEvidence.VERIFIED_LINK && evidence != LinkEvidence.USER_LINK) return false
        if (a.key == b.key) return true
        return mutex.withLock {
            val groupA = groups.firstOrNull { a.key in it.members }
            val groupB = groups.firstOrNull { b.key in it.members }
            if (groupA != null && groupB != null && groupA !== groupB) return@withLock false
            if (groupA == null && groupB == null && groups.size >= MAX_GROUPS) return@withLock false
            val merged =
                when {
                    groupA != null && groupB != null -> (groupA.members + groupB.members).distinct()
                    groupA != null -> (groupA.members + b.key).distinct()
                    groupB != null -> (groupB.members + a.key).distinct()
                    else -> listOf(a.key, b.key)
                }
            val now = System.currentTimeMillis()
            val occupiedIds = groups.filter { it !== groupA && it !== groupB }.mapTo(HashSet()) { it.groupId }
            var groupId =
                groupA?.groupId?.takeIf { it.isNotBlank() }
                    ?: groupB?.groupId?.takeIf { it.isNotBlank() }
                    ?: generateGroupId()
            while (groupId in occupiedIds) groupId = generateGroupId()
            // Re-linking never downgrades evidence or resets the creation time.
            val strongest =
                listOfNotNull(groupA?.evidence, groupB?.evidence, evidence.name).maxByOrNull { evidenceRank(it) } ?: evidence.name
            val createdAt = listOfNotNull(groupA?.createdAt, groupB?.createdAt).minOrNull() ?: now
            val updated =
                groups.filter { it !== groupA && it !== groupB } +
                    LinkGroup(groupId = groupId, members = merged, evidence = strongest, createdAt = createdAt)
            commit(updated)
        }
    }

    /**
     * Removes [ref] from its group; a group left with one member dissolves.
     * The canonical id is retained for remaining members even when the founding
     * member leaves, so their key never changes under them.
     */
    suspend fun unlink(ref: ChannelRef): Boolean {
        return mutex.withLock {
            val group = groups.firstOrNull { ref.key in it.members } ?: return@withLock true
            val remaining = group.members.filter { it != ref.key }
            val updated =
                groups.filter { it !== group } +
                    if (remaining.size >= 2) listOf(group.copy(members = remaining)) else emptyList()
            commit(updated)
        }
    }

    /** Clears all links. Returns false (keeping state) when the wipe cannot persist. */
    suspend fun clear(): Boolean =
        mutex.withLock {
            commit(emptyList())
        }

    /**
     * Publishes [updated] under the mutex; rolls memory back on failed persist AND on
     * thrown cancellation (persist rethrows CancellationException).
     */
    private suspend fun commit(updated: List<LinkGroup>): Boolean {
        val previous = groups
        groups = updated
        return try {
            val persisted = persist(updated)
            if (!persisted) groups = previous
            persisted
        } catch (e: Throwable) {
            groups = previous
            throw e
        }
    }

    private fun evidenceRank(evidence: String): Int =
        when (evidence) {
            LinkEvidence.VERIFIED_LINK.name -> 2
            LinkEvidence.USER_LINK.name -> 1
            else -> 0
        }

    private suspend fun persist(updated: List<LinkGroup>): Boolean =
        withContext(Dispatchers.IO) {
            try {
                linkDataStore.updateData { CreatorLinkIndex(updated) }
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save creator links", e)
                false
            }
        }
}
