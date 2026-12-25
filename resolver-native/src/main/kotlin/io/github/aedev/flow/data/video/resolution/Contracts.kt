package io.github.aedev.flow.data.video.resolution

import java.util.Objects

enum class Capability { PLAY, SEEK, LIVE_DVR, CAST, DOWNLOAD, RENEW }

enum class Evidence { LOCAL, PROVIDER_API, VERIFIED_PAGE, PROVIDER_HANDOFF }

enum class Reason {
    UNSUPPORTED,
    CHALLENGE,
    RESTRICTED,
    EXPIRED,
    EDITION_MISMATCH,
    EPISODE_MISMATCH,
    MISSING_EDITION,
    MALFORMED,
    AMBIGUOUS,
    UNKNOWN_SCHEMA,
    STALE_SUBTITLES,
    BUDGET,
    CANCELLED,
    STALE,
    REVOKED,
    UNSUPPORTED_DRM,
    DEVICE_CONSTRAINT,
}

data class Ticket(
    val profileEpoch: Long,
    val sourceGeneration: Long,
    val requestId: String,
    val occurrenceId: String,
    val playbackId: String,
    val providerId: String,
    val workId: String,
    val episodeId: String?,
    val editionId: String,
    val audioEdition: String,
    val subtitleLanguage: String,
    val eventEndExclusiveUtcMs: Long? = null,
) {
    init {
        requireText(requestId, "requestId")
        requireText(occurrenceId, "occurrenceId")
        requireText(playbackId, "playbackId")
        requireText(providerId, "providerId")
        requireText(workId, "workId")
        requireText(editionId, "editionId")
        requireText(audioEdition, "audioEdition")
        requireText(subtitleLanguage, "subtitleLanguage")
        require(sourceGeneration >= 0) { "sourceGeneration" }
        require(episodeId == null || episodeId.isNotBlank()) { "episodeId" }
        require(eventEndExclusiveUtcMs == null || eventEndExclusiveUtcMs >= 0) { "eventEndExclusiveUtcMs" }
    }

    private fun requireText(
        value: String,
        name: String,
    ) {
        require(value.isNotBlank()) { name }
    }
}

data class MediaResolution(
    val schema: Int = 1,
    val ticket: Ticket,
    val adapterVersion: String,
    val mediaHandle: String,
    val mime: String,
    val sessionHandle: String?,
    val subtitleHandles: List<String>,
    val drmHandle: String?,
    val issuedElapsedMs: Long,
    val expiresElapsedExclusiveMs: Long?,
    val eventEndExclusiveUtcMs: Long?,
    val capabilities: Set<Capability>,
    val evidence: Evidence,
) {
    init {
        require(schema == 1) { "schema" }
        require(adapterVersion.isNotBlank()) { "adapterVersion" }
        require(mediaHandle.isNotBlank()) { "mediaHandle" }
        require(mime.isNotBlank()) { "mime" }
        require(capabilities.contains(Capability.PLAY)) { "PLAY capability required" }
    }

    override fun toString(): String =
        "MediaResolution(schema=$schema, request=${ticket.requestId}, adapter=$adapterVersion, " +
            "mediaHandle=<redacted>, mime=$mime, sessionHandle=<redacted>, " +
            "subtitleHandles=<redacted> x${subtitleHandles.size}, drmHandle=<redacted>, " +
            "issuedElapsedMs=$issuedElapsedMs, expiresElapsedExclusiveMs=$expiresElapsedExclusiveMs, " +
            "eventEndExclusiveUtcMs=$eventEndExclusiveUtcMs, capabilities=$capabilities, evidence=$evidence)"
}

data class SourceOption(
    val optionToken: String,
    val providerId: String,
    val editionId: String,
)

data class ProviderAction(
    val actionId: String,
    val actionKind: String,
)

sealed interface ResolutionResult {
    data class Ready(
        val resolution: MediaResolution,
    ) : ResolutionResult

    data class Choose(
        val options: List<SourceOption>,
    ) : ResolutionResult

    data class Interaction(
        val action: ProviderAction,
    ) : ResolutionResult

    data class Stop(
        val reason: Reason,
    ) : ResolutionResult
}

data class RequestBudget(
    val maxSequentialAdapters: Int = 2,
    val maxRedirectsPerRequest: Int = 3,
    val maxMetadataBytes: Int = 256 * 1024,
    val maxTotalMs: Long = 5_000,
) {
    init {
        require(maxSequentialAdapters in 1..2) { "maxSequentialAdapters" }
        require(maxRedirectsPerRequest in 0..3) { "maxRedirectsPerRequest" }
        require(maxMetadataBytes in 1..(256 * 1024)) { "maxMetadataBytes" }
        require(maxTotalMs in 1..5_000) { "maxTotalMs" }
    }

    companion object {
        @JvmStatic
        fun labDefault(): RequestBudget = RequestBudget()
    }
}

data class Candidate(
    val workId: String?,
    val episodeId: String?,
    val editionId: String?,
    val audioEdition: String?,
    val subtitleLanguage: String?,
    val language: String?,
    val mediaUri: String?,
    val mime: String?,
    val capabilities: Set<Capability>,
    val authorized: Boolean,
    val expiresElapsedExclusiveMs: Long?,
    val eventEndExclusiveUtcMs: Long?,
    val drm: String?,
    val subtitleUris: List<String>,
    val cutDurationMs: Long,
)

enum class ProposalKind { CANDIDATE, INTERACTION, CHALLENGE, RESTRICTED, STOP }

class ProviderProposal private constructor(
    val adapterVersion: String,
    val ticket: Ticket,
    val kind: ProposalKind,
    val reason: Reason?,
    val candidate: Candidate?,
    val action: ProviderAction?,
    val evidence: Evidence?,
) {
    companion object {
        @JvmStatic
        fun candidate(
            version: String,
            ticket: Ticket,
            candidate: Candidate,
            evidence: Evidence,
        ): ProviderProposal {
            Objects.requireNonNull(evidence, "evidence")
            return ProviderProposal(version, ticket, ProposalKind.CANDIDATE, null, candidate, null, evidence)
        }

        @JvmStatic
        fun interaction(
            version: String,
            ticket: Ticket,
            action: ProviderAction,
        ): ProviderProposal = ProviderProposal(version, ticket, ProposalKind.INTERACTION, null, null, action, null)

        @JvmStatic
        fun stop(
            version: String,
            ticket: Ticket,
            reason: Reason,
        ): ProviderProposal = ProviderProposal(version, ticket, ProposalKind.STOP, reason, null, null, null)

        @JvmStatic
        fun stop(
            version: String,
            ticket: Ticket,
            kind: ProposalKind,
            reason: Reason,
        ): ProviderProposal {
            require(kind == ProposalKind.CHALLENGE || kind == ProposalKind.RESTRICTED) { "kind" }
            return ProviderProposal(version, ticket, kind, reason, null, null, null)
        }
    }
}

data class FixtureDocument(
    val relativePath: String,
    val text: String,
) {
    val utf8Bytes: Int get() = text.toByteArray(Charsets.UTF_8).size
}

interface ProviderAdapter {
    val version: String

    suspend fun propose(
        request: Ticket,
        budget: RequestBudget,
        document: FixtureDocument,
        mediaRegistry: OwnedMediaRegistry,
    ): ProviderProposal
}
