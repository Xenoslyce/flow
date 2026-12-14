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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * A channel identity in one provider's namespace. The same human can hold several
 * (YouTube channel, Twitch login, Kick slug); display names are never identity.
 */
data class ChannelRef(
    val provider: String,
    val channelId: String,
) {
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
        fun norm(s: String) =
            s
                .trim()
                .trimStart('@')
                .lowercase()
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "")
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
) {
    companion object {
        private const val TAG = "FlowNeuroEngine"
    }

    @Serializable
    data class LinkGroup(
        /** Founding member key; the canonical id never changes as members join. */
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

    private object LinkSerializer : Serializer<CreatorLinkIndex> {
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
        DataStoreFactory.create(
            serializer = LinkSerializer,
            produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, "flow_neuro_creator_links_v1.json") },
        )
    }

    @Volatile
    private var groups: List<LinkGroup> = emptyList()

    suspend fun load() {
        withContext(Dispatchers.IO) {
            try {
                groups = linkDataStore.data.first().groups
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load creator links", e)
            }
        }
    }

    /** The stable group key for [ref]: its founding member, prefixed. Never changes on join. */
    fun canonicalKey(ref: ChannelRef): String {
        val group = groups.firstOrNull { ref.key in it.members }
        return if (group == null) ref.key else "creator:" + group.canonical
    }

    /**
     * Links [a] and [b] when [evidence] may merge. Returns false when abstaining
     * (name/co-appearance evidence) or when either side is already in a different group.
     */
    suspend fun link(
        a: ChannelRef,
        b: ChannelRef,
        evidence: LinkEvidence,
    ): Boolean {
        if (evidence != LinkEvidence.VERIFIED_LINK && evidence != LinkEvidence.USER_LINK) return false
        if (a.key == b.key) return true
        val groupA = groups.firstOrNull { a.key in it.members }
        val groupB = groups.firstOrNull { b.key in it.members }
        if (groupA != null && groupB != null && groupA !== groupB) return false
        val merged =
            when {
                groupA != null && groupB != null -> (groupA.members + groupB.members).distinct()
                groupA != null -> (groupA.members + b.key).distinct()
                groupB != null -> (groupB.members + a.key).distinct()
                else -> listOf(a.key, b.key)
            }
        val now = System.currentTimeMillis()
        val groupId =
            groupA?.canonical?.takeIf { it.isNotEmpty() }
                ?: groupB?.canonical?.takeIf { it.isNotEmpty() }
                ?: minOf(a.key, b.key)
        val updated =
            groups.filter { it !== groupA && it !== groupB } +
                LinkGroup(groupId = groupId, members = merged, evidence = evidence.name, createdAt = now)
        groups = updated
        persist(updated)
        return true
    }

    /** Removes [ref] from its group; a group left with one member dissolves. */
    suspend fun unlink(ref: ChannelRef) {
        val group = groups.firstOrNull { ref.key in it.members } ?: return
        val remaining = group.members.filter { it != ref.key }
        val updated =
            groups.filter { it !== group } +
                if (remaining.size >= 2) listOf(group.copy(members = remaining)) else emptyList()
        groups = updated
        persist(updated)
    }

    private suspend fun persist(updated: List<LinkGroup>) {
        withContext(Dispatchers.IO) {
            try {
                linkDataStore.updateData { CreatorLinkIndex(updated) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save creator links", e)
            }
        }
    }
}
