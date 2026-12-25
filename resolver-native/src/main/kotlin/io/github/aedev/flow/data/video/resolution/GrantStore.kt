package io.github.aedev.flow.data.video.resolution

class GrantStore {
    private data class Grant(
        val handle: String,
        val profileEpoch: Long,
        val requestId: String,
        val playbackId: String,
        val providerId: String,
        val mediaRef: String,
        val mime: String,
        val capabilities: Set<Capability>,
        var revoked: Boolean = false,
    )

    data class BoundMedia(
        val mediaRef: String,
        val mime: String,
        val capabilities: Set<Capability>,
    ) {
        override fun toString(): String = "BoundMedia(<redacted>, mime=$mime)"
    }

    private val grants = HashMap<String, Grant>()
    private var sequence = 0L

    @Synchronized
    fun issueMedia(
        ticket: Ticket,
        candidate: Candidate,
        capabilities: Set<Capability>,
    ): String {
        val handle = "mh-${++sequence}"
        grants[handle] =
            Grant(
                handle = handle,
                profileEpoch = ticket.profileEpoch,
                requestId = ticket.requestId,
                playbackId = ticket.playbackId,
                providerId = ticket.providerId,
                mediaRef = requireNotNull(candidate.mediaUri) { "mediaUri" },
                mime = requireNotNull(candidate.mime) { "mime" },
                capabilities = capabilities.toSet(),
            )
        return handle
    }

    @Synchronized
    fun issueSubtitle(
        ticket: Ticket,
        subtitleRef: String,
    ): String {
        val handle = "sh-${++sequence}"
        grants[handle] =
            Grant(
                handle = handle,
                profileEpoch = ticket.profileEpoch,
                requestId = ticket.requestId,
                playbackId = ticket.playbackId,
                providerId = ticket.providerId,
                mediaRef = subtitleRef,
                mime = "text/vtt",
                capabilities = emptySet(),
            )
        return handle
    }

    @Synchronized
    fun resolve(
        handle: String,
        profileEpoch: Long,
        requestId: String,
        playbackId: String,
        providerId: String,
    ): BoundMedia? {
        val grant = grants[handle] ?: return null
        if (grant.revoked) return null
        if (grant.profileEpoch != profileEpoch) return null
        if (grant.requestId != requestId || grant.playbackId != playbackId) return null
        if (grant.providerId != providerId) return null
        return BoundMedia(grant.mediaRef, grant.mime, grant.capabilities)
    }

    @Synchronized
    fun revokeProvider(providerId: String) {
        grants.values.filter { it.providerId == providerId }.forEach { it.revoked = true }
    }

    @Synchronized
    fun revokeRequest(requestId: String) {
        grants.values.filter { it.requestId == requestId }.forEach { it.revoked = true }
    }

    @Synchronized
    fun revokeAll() {
        grants.values.forEach { it.revoked = true }
    }

    @Synchronized
    fun activeCount(): Int = grants.values.count { !it.revoked }
}
