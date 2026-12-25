package io.github.aedev.flow.data.video.resolution

internal fun effectiveEventEndExclusiveUtcMs(
    ticketEndExclusiveUtcMs: Long?,
    candidateEndExclusiveUtcMs: Long?,
): Long? =
    listOfNotNull(
        ticketEndExclusiveUtcMs?.takeIf { it >= 0 },
        candidateEndExclusiveUtcMs?.takeIf { it >= 0 },
    ).minOrNull()

class ResolutionOwner(
    private val mediaRegistry: OwnedMediaRegistry = OwnedMediaRegistry.ownedFixtures(),
    val grants: GrantStore = GrantStore(),
) {
    private class Active(
        val ticket: Ticket,
        val begunElapsedMs: Long,
    ) {
        var cancelled: Boolean = false
        var accepted: Boolean = false
        var resolution: MediaResolution? = null
        var pendingCallbackToken: String? = null
    }

    private var active: Active? = null
    private var acceptedCount: Long = 0
    private var scenarioSequence: Long = 0

    @Synchronized
    fun begin(
        ticket: Ticket,
        nowElapsedMs: Long,
        @Suppress("UNUSED_PARAMETER") nowUtcMs: Long,
    ): Ticket {
        active?.let {
            it.cancelled = true
            it.pendingCallbackToken = null
            grants.revokeRequest(it.ticket.requestId)
        }
        active = Active(ticket, nowElapsedMs)
        scenarioSequence++
        return ticket
    }

    @Synchronized
    fun cancel(requestId: String) {
        val current = active ?: return
        if (current.ticket.requestId == requestId) {
            current.cancelled = true
            current.pendingCallbackToken = null
            grants.revokeRequest(requestId)
        }
    }

    @Synchronized
    fun offerPendingCallback(token: String) {
        val current = active ?: return
        if (current.cancelled) return
        require(token.isNotBlank()) { "callback token" }
        current.pendingCallbackToken = token
    }

    @Synchronized
    fun deliverCallback(
        token: String,
        proposal: ProviderProposal,
        nowElapsedMs: Long,
        nowUtcMs: Long,
    ): ResolutionResult {
        val current = active ?: return ResolutionResult.Stop(Reason.STALE)
        if (current.cancelled) return ResolutionResult.Stop(Reason.CANCELLED)
        if (current.pendingCallbackToken == null || current.pendingCallbackToken != token) {
            return ResolutionResult.Stop(Reason.STALE)
        }
        current.pendingCallbackToken = null
        return admitInternal(proposal, nowElapsedMs, nowUtcMs)
    }

    @Synchronized
    fun admit(
        proposal: ProviderProposal,
        nowElapsedMs: Long,
        nowUtcMs: Long,
    ): ResolutionResult = admitInternal(proposal, nowElapsedMs, nowUtcMs)

    private fun admitInternal(
        proposal: ProviderProposal,
        nowElapsedMs: Long,
        nowUtcMs: Long,
    ): ResolutionResult {
        val current = active ?: return ResolutionResult.Stop(Reason.STALE)
        if (current.cancelled) return ResolutionResult.Stop(Reason.CANCELLED)
        if (proposal.ticket != current.ticket) return ResolutionResult.Stop(Reason.STALE)
        if (current.accepted) return ResolutionResult.Stop(Reason.STALE)
        when (proposal.kind) {
            ProposalKind.INTERACTION -> {
                return ResolutionResult.Interaction(requireNotNull(proposal.action))
            }

            ProposalKind.CHALLENGE -> {
                return ResolutionResult.Stop(Reason.CHALLENGE)
            }

            ProposalKind.RESTRICTED -> {
                val reason = proposal.reason ?: Reason.RESTRICTED
                if (reason == Reason.REVOKED) grants.revokeProvider(current.ticket.providerId)
                return ResolutionResult.Stop(reason)
            }

            ProposalKind.STOP -> {
                return ResolutionResult.Stop(proposal.reason ?: Reason.MALFORMED)
            }

            ProposalKind.CANDIDATE -> {
                Unit
            }
        }
        val candidate = proposal.candidate ?: return ResolutionResult.Stop(Reason.MALFORMED)
        val ticket = current.ticket
        if (candidate.workId != ticket.workId) return ResolutionResult.Stop(Reason.STALE)
        if (candidate.episodeId != ticket.episodeId) return ResolutionResult.Stop(Reason.EPISODE_MISMATCH)
        if (candidate.editionId.isNullOrBlank()) return ResolutionResult.Stop(Reason.MISSING_EDITION)
        if (candidate.editionId != ticket.editionId || candidate.audioEdition != ticket.audioEdition) {
            return ResolutionResult.Stop(Reason.EDITION_MISMATCH)
        }
        if (candidate.subtitleLanguage != ticket.subtitleLanguage) {
            return ResolutionResult.Stop(Reason.STALE_SUBTITLES)
        }
        if (!candidate.drm.isNullOrBlank()) return ResolutionResult.Stop(Reason.UNSUPPORTED_DRM)
        if (!candidate.authorized) {
            grants.revokeProvider(ticket.providerId)
            return ResolutionResult.Stop(Reason.REVOKED)
        }
        val end =
            effectiveEventEndExclusiveUtcMs(
                ticket.eventEndExclusiveUtcMs,
                candidate.eventEndExclusiveUtcMs,
            )
        if (end != null && nowUtcMs >= end) return ResolutionResult.Stop(Reason.EXPIRED)
        if (candidate.expiresElapsedExclusiveMs != null && nowElapsedMs >= candidate.expiresElapsedExclusiveMs) {
            return ResolutionResult.Stop(Reason.EXPIRED)
        }
        val asset =
            mediaRegistry.asset(candidate.mediaUri.orEmpty())
                ?: return ResolutionResult.Stop(Reason.UNSUPPORTED)
        if (asset.mime != candidate.mime) return ResolutionResult.Stop(Reason.MALFORMED)
        if (!candidate.capabilities.contains(Capability.PLAY)) return ResolutionResult.Stop(Reason.UNSUPPORTED)
        for (subtitle in candidate.subtitleUris) {
            if (!mediaRegistry.approved(subtitle)) return ResolutionResult.Stop(Reason.UNSUPPORTED)
        }
        val mediaHandle = grants.issueMedia(ticket, candidate, candidate.capabilities)
        val sessionHandle =
            if (candidate.capabilities.contains(Capability.RENEW)) {
                grants.issueMedia(ticket, candidate, candidate.capabilities)
            } else {
                null
            }
        val subtitleHandles = candidate.subtitleUris.map { grants.issueSubtitle(ticket, it) }
        val resolution =
            MediaResolution(
                schema = 1,
                ticket = ticket,
                adapterVersion = proposal.adapterVersion,
                mediaHandle = mediaHandle,
                mime = requireNotNull(candidate.mime),
                sessionHandle = sessionHandle,
                subtitleHandles = subtitleHandles,
                drmHandle = null,
                issuedElapsedMs = nowElapsedMs,
                expiresElapsedExclusiveMs = candidate.expiresElapsedExclusiveMs,
                eventEndExclusiveUtcMs = end,
                capabilities = candidate.capabilities,
                evidence = requireNotNull(proposal.evidence),
            )
        current.accepted = true
        current.resolution = resolution
        current.pendingCallbackToken = null
        acceptedCount++
        return ResolutionResult.Ready(resolution)
    }

    @Synchronized
    fun acceptedCount(): Long = acceptedCount

    @Synchronized
    fun scenarioSequence(): Long = scenarioSequence

    @Synchronized
    fun isAccepted(requestId: String): Boolean = active?.let { it.accepted && it.ticket.requestId == requestId } ?: false

    @Synchronized
    fun acceptedResolution(): MediaResolution? = active?.let { if (it.accepted) it.resolution else null }
}
