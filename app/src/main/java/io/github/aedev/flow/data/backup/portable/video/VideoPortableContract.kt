package io.github.aedev.flow.data.backup.portable.video

import io.github.aedev.flow.data.backup.portable.PortableManifestSpec
import kotlinx.serialization.Serializable

/**
 * Video-owned rows for the shared portable archive v1 (ULTRA-061).
 *
 * Pure models + validation/policy helpers and synthetic fixtures only: no writer, restore or
 * storage mutation lives here. The common manifest envelope belongs to Music
 * (`PortableManifest.kt`); Video owns these domain row shapes, edition progress, consent-off
 * planning and tombstone precedence.
 */
object VideoPortableSpec {
    const val SCHEMA = 1
    const val MAX_INTERVALS_PER_EDITION = 512
    const val MAX_INTERVAL_EDITIONS = 2_000

    val COMPLETION_STATES = setOf("unstarted", "inProgress", "complete", "partial", "unknown")
    val INTERVAL_STATES = setOf("complete", "partial", "truncated", "evicted", "absent", "redacted")
    val SPAN_BASES = setOf("VERIFIED", "INFERRED")
    val INTENT_KINDS = setOf("savedPreset", "excludedVideo", "excludedChannel", "excludedTopic")
    val INTENT_SCOPES = setOf("profile", "edition")
    val DELETION_SCOPES = setOf("profile", "edition")
    val HISTORY_EVENT_KINDS = setOf("WATCHED", "CLICK", "LIKED", "SAVED", "SKIPPED", "DISLIKED")
    val LEARNING_COMPLETENESS = setOf("complete", "partial", "absent", "redacted", "failed")
    val DELETION_TARGET_DOMAINS =
        setOf("video.identity", "video.intent", "video.history", "video.progress", "video.intervals", "video.learning")

    fun payloadPath(domain: String): String = PortableManifestSpec.videoPayloadPath(domain)
}

@Serializable
data class VideoIdentityRow(
    val portableId: String,
    val workId: String? = null,
    val seriesId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val absoluteNumber: Int? = null,
    val recordingId: String? = null,
    val editionId: String? = null,
    val audioEditionId: String? = null,
    /** Known duration in ms; null means unknown (zero is not a valid duration). */
    val durationMs: Long? = null,
    val providerIds: Map<String, String> = emptyMap(),
    val editionVersion: Int = 1,
    val revision: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class VideoIntentRow(
    val intentId: String,
    val kind: String,
    val targetId: String? = null,
    val scope: String = "profile",
    val revision: Long = 0L,
    val updatedAtMs: Long = 0L,
    val expiresAtMs: Long? = null,
    /** Only explicit/saved curation; inferred intent never travels in a portable archive. */
    val origin: String = "explicit",
    val consentEpoch: String? = null,
)

@Serializable
data class VideoHistoryRow(
    val eventId: String,
    val videoId: String,
    val editionId: String,
    val audioEditionId: String? = null,
    val eventKind: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val positionMs: Long? = null,
    val completion: String = "unknown",
    val source: String = "import",
    val dedupeVersion: Int = 1,
    val observedAtMs: Long = 0L,
    val revision: Long = 0L,
    val consentEpoch: String? = null,
)

@Serializable
data class VideoIntervalSpan(
    val startMs: Long,
    val endMs: Long,
    val basis: String,
    val evidence: String? = null,
)

@Serializable
data class VideoIntervalsRow(
    val portableId: String,
    val editionId: String,
    val audioEditionId: String? = null,
    val durationMs: Long? = null,
    val state: String = "partial",
    val spans: List<VideoIntervalSpan> = emptyList(),
    val updatedAtMs: Long = 0L,
    val revision: Long = 0L,
    val deviceReplica: String? = null,
)

@Serializable
data class VideoProgressRow(
    val portableId: String,
    val editionId: String,
    val audioEditionId: String? = null,
    /** Known duration in ms; null means unknown. */
    val durationMs: Long? = null,
    /** Seek cursor in ms; null means unknown, 0 is a real start position. */
    val cursorPositionMs: Long? = null,
    val completion: String = "unstarted",
    val rewatchGeneration: Int = 0,
    val resetGeneration: Int = 0,
    val updatedAtMs: Long = 0L,
    val revision: Long = 0L,
    /** Only written for an approved sync replica; never inferred by cold archive restore. */
    val deviceReplica: String? = null,
)

@Serializable
data class VideoDeletionRow(
    val tombstoneId: String,
    val targetDomain: String,
    val targetId: String,
    val deletedAtMs: Long,
    val deletionRevision: Long,
    val scope: String = "profile",
    val resetWatermark: Long? = null,
    val origin: String = "userDelete",
    val deviceReplica: String? = null,
)

@Serializable
data class VideoLearningRow(
    val portableId: String? = null,
    val neuroKeySpec: String,
    val reducerVersion: String? = null,
    val languageProfile: String? = null,
    val completeness: String = "complete",
    val consentEpoch: String? = null,
    val updatedAtMs: Long = 0L,
    val revision: Long = 0L,
)

data class VideoContractIssue(
    val code: String,
    val detail: String,
)

data class VideoContractValidation(
    val errors: List<VideoContractIssue> = emptyList(),
    val warnings: List<VideoContractIssue> = emptyList(),
) {
    val valid: Boolean get() = errors.isEmpty()
}

data class VideoRestoreConsent(
    /** Destination permission for explicit library/curation rows (identity/intent). */
    val libraryCurationEnabled: Boolean,
    /** Destination permission for history, progress, intervals and learning. */
    val historyAndLearningEnabled: Boolean,
    /** Destination permission for sync-authority archives and replica fields. */
    val syncEnabled: Boolean,
)

/**
 * Consent-off restore decision. Destination consent wins: a backup never enables history,
 * learning or sync, and skipped domains are reported. Deletions/tombstones are processed
 * first for an accepted archive even when data restore is refused, so an old archive cannot
 * resurrect deleted material later.
 */
data class VideoRestoreDecision(
    val tombstonesFirst: Boolean,
    val applyDomains: List<String>,
    val skippedDomains: List<String>,
    val warnings: List<String>,
)

object VideoPortableValidator {
    private val LIBRARY_DOMAINS = setOf("video.identity", "video.intent")
    private val HISTORY_DOMAINS = setOf("video.history", "video.progress", "video.intervals", "video.learning")

    fun validateIdentity(rows: List<VideoIdentityRow>): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.portableId.isBlank()) errors += VideoContractIssue("IDENTITY_ID", "portableId is blank")
            if (!seen.add(row.portableId)) errors += VideoContractIssue("IDENTITY_DUP", "duplicate portableId ${row.portableId}")
            if (row.seasonNumber != null && row.seasonNumber < 0) errors += VideoContractIssue("SEASON", "negative seasonNumber")
            if (row.episodeNumber != null && row.episodeNumber < 0) errors += VideoContractIssue("EPISODE", "negative episodeNumber")
            if (row.absoluteNumber != null && row.absoluteNumber < 0) errors += VideoContractIssue("ABSOLUTE", "negative absoluteNumber")
            if (row.durationMs != null && row.durationMs <= 0L) errors += VideoContractIssue("DURATION", "known durationMs must be > 0")
            if (row.editionVersion < 1) errors += VideoContractIssue("EDITION_VERSION", "editionVersion must be >= 1")
            if (row.revision < 0L) errors += VideoContractIssue("REVISION", "negative revision")
            if (row.updatedAtMs < 0L) errors += VideoContractIssue("UPDATED_AT", "negative updatedAtMs")
            row.providerIds.forEach { (provider, id) ->
                if (provider.isBlank() || id.isBlank()) {
                    errors += VideoContractIssue("PROVIDER_IDS", "provider id entries must be non-blank")
                }
            }
        }
        return VideoContractValidation(errors = errors)
    }

    fun validateIntent(rows: List<VideoIntentRow>): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.intentId.isBlank()) errors += VideoContractIssue("INTENT_ID", "intentId is blank")
            if (!seen.add(row.intentId)) errors += VideoContractIssue("INTENT_DUP", "duplicate intentId ${row.intentId}")
            if (row.kind !in VideoPortableSpec.INTENT_KINDS) errors += VideoContractIssue("INTENT_KIND", "unknown intent kind ${row.kind}")
            if (row.kind.startsWith("excluded") && row.targetId.isNullOrBlank()) {
                errors += VideoContractIssue("INTENT_TARGET", "exclusion intent needs targetId")
            }
            if (row.scope !in VideoPortableSpec.INTENT_SCOPES) errors += VideoContractIssue("INTENT_SCOPE", "unknown scope ${row.scope}")
            if (row.origin != "explicit" && row.origin != "saved") {
                errors += VideoContractIssue("INTENT_ORIGIN", "only explicit/saved intent may travel; got ${row.origin}")
            }
            if (row.revision < 0L) errors += VideoContractIssue("INTENT_REVISION", "negative revision")
            if (row.updatedAtMs < 0L) errors += VideoContractIssue("INTENT_TIME", "negative updatedAtMs")
            if (row.expiresAtMs != null && row.expiresAtMs < 0L) errors += VideoContractIssue("INTENT_EXPIRY", "negative expiresAtMs")
        }
        return VideoContractValidation(errors = errors)
    }

    fun validateHistory(rows: List<VideoHistoryRow>): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.eventId.isBlank() || row.videoId.isBlank() || row.editionId.isBlank()) {
                errors += VideoContractIssue("HISTORY_ID", "history ids must be non-blank")
            }
            if (!seen.add(row.eventId)) errors += VideoContractIssue("HISTORY_DUP", "duplicate eventId ${row.eventId}")
            if (row.eventKind !in VideoPortableSpec.HISTORY_EVENT_KINDS) {
                errors += VideoContractIssue("HISTORY_KIND", "unknown eventKind ${row.eventKind}")
            }
            if (row.completion !in VideoPortableSpec.COMPLETION_STATES) {
                errors += VideoContractIssue("HISTORY_COMPLETION", "unknown completion ${row.completion}")
            }
            if (row.startMs != null && row.startMs < 0L) errors += VideoContractIssue("HISTORY_START", "negative startMs")
            if (row.endMs != null && row.endMs < 0L) errors += VideoContractIssue("HISTORY_END", "negative endMs")
            if (row.startMs != null && row.endMs != null && row.endMs <= row.startMs) {
                errors += VideoContractIssue("HISTORY_RANGE", "endMs must be > startMs")
            }
            if (row.positionMs != null && row.positionMs < 0L) errors += VideoContractIssue("HISTORY_POSITION", "negative positionMs")
            if (row.dedupeVersion < 1) errors += VideoContractIssue("HISTORY_DEDUPE", "dedupeVersion must be >= 1")
            if (row.source.isBlank()) errors += VideoContractIssue("HISTORY_SOURCE", "source is blank")
            if (row.observedAtMs < 0L) errors += VideoContractIssue("HISTORY_TIME", "negative observedAtMs")
            if (row.revision < 0L) errors += VideoContractIssue("HISTORY_REVISION", "negative revision")
        }
        return VideoContractValidation(errors = errors)
    }

    fun validateProgress(
        rows: List<VideoProgressRow>,
        authority: String = "coldArchive",
    ): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val warnings = ArrayList<VideoContractIssue>()
        val seen = HashSet<Pair<String, String>>()
        for (row in rows) {
            if (row.portableId.isBlank() || row.editionId.isBlank()) {
                errors += VideoContractIssue("PROGRESS_ID", "progress ids must be non-blank")
            }
            if (!seen.add(row.portableId to row.editionId)) {
                errors += VideoContractIssue("PROGRESS_DUP", "duplicate progress for ${row.portableId}/${row.editionId}")
            }
            if (row.completion !in VideoPortableSpec.COMPLETION_STATES) {
                errors += VideoContractIssue("PROGRESS_COMPLETION", "unknown completion ${row.completion}")
            }
            if (row.durationMs != null &&
                row.durationMs <= 0L
            ) {
                errors += VideoContractIssue("PROGRESS_DURATION", "known durationMs must be > 0")
            }
            if (row.cursorPositionMs != null &&
                row.cursorPositionMs < 0L
            ) {
                errors += VideoContractIssue("PROGRESS_CURSOR", "negative cursorPositionMs")
            }
            if (row.cursorPositionMs != null && row.durationMs != null && row.cursorPositionMs > row.durationMs) {
                errors += VideoContractIssue("PROGRESS_PAST_END", "cursorPositionMs exceeds known durationMs")
            }
            if (row.rewatchGeneration < 0) errors += VideoContractIssue("PROGRESS_REWATCH", "negative rewatchGeneration")
            if (row.resetGeneration < 0) errors += VideoContractIssue("PROGRESS_RESET", "negative resetGeneration")
            if (row.updatedAtMs < 0L) errors += VideoContractIssue("PROGRESS_TIME", "negative updatedAtMs")
            if (row.revision < 0L) errors += VideoContractIssue("PROGRESS_REVISION", "negative revision")
            if (row.deviceReplica != null && authority == "coldArchive") {
                warnings += VideoContractIssue("PROGRESS_REPLICA", "deviceReplica on a cold archive is ignored")
            }
        }
        return VideoContractValidation(errors = errors, warnings = warnings)
    }

    fun validateIntervals(
        rows: List<VideoIntervalsRow>,
        authority: String = "coldArchive",
    ): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val warnings = ArrayList<VideoContractIssue>()
        val editions = HashSet<String>()
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.portableId.isBlank() || row.editionId.isBlank()) {
                errors += VideoContractIssue("INTERVALS_ID", "interval ids must be non-blank")
            }
            if (!seen.add(row.editionId)) errors += VideoContractIssue("INTERVALS_DUP", "duplicate editionId ${row.editionId}")
            editions += "${row.portableId}/${row.editionId}"
            if (row.state !in VideoPortableSpec.INTERVAL_STATES) {
                errors += VideoContractIssue("INTERVALS_STATE", "unknown intervals state ${row.state}")
            }
            if (row.spans.size > VideoPortableSpec.MAX_INTERVALS_PER_EDITION) {
                errors += VideoContractIssue("INTERVALS_CAP", "per-edition span cap exceeded (${row.spans.size})")
            }
            if (row.durationMs != null &&
                row.durationMs <= 0L
            ) {
                errors += VideoContractIssue("INTERVALS_DURATION", "known durationMs must be > 0")
            }
            if (row.state == "evicted" || row.state == "truncated") {
                warnings += VideoContractIssue("INTERVALS_INCOMPLETE", "state ${row.state} does not guarantee complete watched coverage")
            }
            if (row.deviceReplica != null && authority == "coldArchive") {
                warnings += VideoContractIssue("INTERVALS_REPLICA", "deviceReplica on a cold archive is ignored")
            }
            if (row.revision < 0L) errors += VideoContractIssue("INTERVALS_REVISION", "negative revision")
            if (row.updatedAtMs < 0L) errors += VideoContractIssue("INTERVALS_TIME", "negative updatedAtMs")
            for (span in row.spans) {
                if (span.startMs < 0L) errors += VideoContractIssue("SPAN_START", "negative span startMs")
                if (span.endMs <= span.startMs) errors += VideoContractIssue("SPAN_RANGE", "span endMs must be > startMs")
                if (span.basis !in
                    VideoPortableSpec.SPAN_BASES
                ) {
                    errors += VideoContractIssue("SPAN_BASIS", "unknown span basis ${span.basis}")
                }
                if (row.durationMs != null && span.endMs > row.durationMs) {
                    errors += VideoContractIssue("SPAN_PAST_END", "span exceeds known durationMs")
                }
            }
        }
        if (editions.size > VideoPortableSpec.MAX_INTERVAL_EDITIONS) {
            errors += VideoContractIssue("INTERVALS_EDITIONS_CAP", "edition cap exceeded (${editions.size})")
        }
        return VideoContractValidation(errors = errors, warnings = warnings)
    }

    fun validateDeletions(rows: List<VideoDeletionRow>): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val seen = HashSet<String>()
        for (row in rows) {
            if (row.tombstoneId.isBlank() || row.targetId.isBlank()) {
                errors += VideoContractIssue("DELETION_ID", "tombstoneId and targetId must be non-blank")
            }
            if (!seen.add(row.tombstoneId)) errors += VideoContractIssue("DELETION_DUP", "duplicate tombstoneId ${row.tombstoneId}")
            if (row.targetDomain !in VideoPortableSpec.DELETION_TARGET_DOMAINS) {
                errors += VideoContractIssue("DELETION_DOMAIN", "unknown targetDomain ${row.targetDomain}")
            }
            if (row.scope !in
                VideoPortableSpec.DELETION_SCOPES
            ) {
                errors += VideoContractIssue("DELETION_SCOPE", "unknown scope ${row.scope}")
            }
            if (row.deletionRevision < 0L) errors += VideoContractIssue("DELETION_REVISION", "negative deletionRevision")
            if (row.deletedAtMs < 0L) errors += VideoContractIssue("DELETION_TIME", "negative deletedAtMs")
            if (row.resetWatermark != null &&
                row.resetWatermark < 0L
            ) {
                errors += VideoContractIssue("DELETION_WATERMARK", "negative resetWatermark")
            }
            if (row.origin.isBlank()) errors += VideoContractIssue("DELETION_ORIGIN", "origin is blank")
        }
        return VideoContractValidation(errors = errors)
    }

    fun validateLearning(rows: List<VideoLearningRow>): VideoContractValidation {
        val errors = ArrayList<VideoContractIssue>()
        val seen = HashSet<String>()
        for (row in rows) {
            val key = row.portableId ?: "profile"
            if (!seen.add(key)) errors += VideoContractIssue("LEARNING_DUP", "duplicate learning row $key")
            if (row.neuroKeySpec.isBlank()) errors += VideoContractIssue("LEARNING_KEY_SPEC", "neuroKeySpec is blank")
            if (row.completeness !in VideoPortableSpec.LEARNING_COMPLETENESS) {
                errors += VideoContractIssue("LEARNING_COMPLETENESS", "unknown completeness ${row.completeness}")
            }
            if (row.updatedAtMs < 0L) errors += VideoContractIssue("LEARNING_TIME", "negative updatedAtMs")
            if (row.revision < 0L) errors += VideoContractIssue("LEARNING_REVISION", "negative revision")
        }
        return VideoContractValidation(errors = errors)
    }

    /**
     * Only VERIFIED spans for the exact non-blank audio edition may suppress watched material;
     * inferred spans, unknown audio editions and other dubs remain distinguishable.
     */
    fun suppressibleSpans(
        rows: List<VideoIntervalsRow>,
        targetAudioEditionId: String?,
    ): List<VideoIntervalSpan> {
        if (targetAudioEditionId.isNullOrBlank()) return emptyList()
        return rows
            .filter { it.audioEditionId == targetAudioEditionId && it.state != "evicted" && it.state != "redacted" }
            .flatMap { it.spans }
            .filter { it.basis == "VERIFIED" }
            .sortedWith(compareBy<VideoIntervalSpan> { it.startMs }.thenBy { it.endMs })
    }

    fun restoreDecision(
        authority: String,
        presentDomains: Collection<String>,
        consent: VideoRestoreConsent,
    ): VideoRestoreDecision {
        val domains = presentDomains.filter { it.isNotBlank() }.distinct().sorted()
        val warnings = ArrayList<String>()
        if (authority == "sync" && !consent.syncEnabled) {
            warnings += "SYNC_DISABLED_BY_DESTINATION"
            return VideoRestoreDecision(
                tombstonesFirst = false,
                applyDomains = emptyList(),
                skippedDomains = domains,
                warnings = warnings,
            )
        }
        val apply = ArrayList<String>()
        val skipped = ArrayList<String>()
        for (domain in domains) {
            when (domain) {
                "video.deletions" -> {
                    // Tombstones are applied before reconstruction even when data restore is off.
                }

                in LIBRARY_DOMAINS -> {
                    if (consent.libraryCurationEnabled) apply += domain else skipped += domain
                }

                in HISTORY_DOMAINS -> {
                    if (consent.historyAndLearningEnabled) apply += domain else skipped += domain
                }

                else -> {
                    skipped += domain
                    warnings += "UNKNOWN_VIDEO_DOMAIN:$domain"
                }
            }
        }
        if (!consent.historyAndLearningEnabled && domains.any { it in HISTORY_DOMAINS }) {
            warnings += "HISTORY_LEARNING_SKIPPED_BY_DESTINATION"
        }
        if (!consent.libraryCurationEnabled && domains.any { it in LIBRARY_DOMAINS }) {
            warnings += "LIBRARY_CURATION_SKIPPED_BY_DESTINATION"
        }
        return VideoRestoreDecision(
            tombstonesFirst = domains.contains("video.deletions"),
            applyDomains = apply.sorted(),
            skippedDomains = skipped.sorted(),
            warnings = warnings,
        )
    }

    /**
     * Tombstone precedence: tombstones apply before reconstruction. A row is suppressed when a
     * tombstone for the same target has deletionRevision >= row revision, or the tombstone reset
     * watermark covers the row's update time. A strictly newer revision after deletion survives.
     */
    fun tombstoneSuppresses(
        targetDomain: String,
        targetId: String,
        rowRevision: Long,
        rowUpdatedAtMs: Long,
        tombstones: List<VideoDeletionRow>,
    ): Boolean {
        val matching = tombstones.filter { it.targetDomain == targetDomain && it.targetId == targetId }
        if (matching.isEmpty()) return false
        if (matching.any { it.resetWatermark != null && rowUpdatedAtMs <= it.resetWatermark }) return true
        val newest =
            matching.maxWithOrNull(
                compareBy<VideoDeletionRow> { it.deletionRevision }.thenBy { it.deletedAtMs },
            ) ?: return false
        return rowRevision <= newest.deletionRevision
    }
}
