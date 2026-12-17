package io.github.aedev.flow.data.backup.portable

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * Spec-first shared portable archive contract v1 (ULTRA-061): model + pure validation only.
 * No writer, no restore implementation and no storage format changes live here; production
 * writers and destructive restore stay held until Music and Video Ember approve the manifest
 * fields jointly.
 */
object PortableManifestSpec {
    const val FORMAT = "flow.portable"
    const val MAJOR = 1
    const val MINOR = 0
    const val MIN_READER_MAJOR = 1
    const val MAX_MANIFEST_BYTES = 1_048_576
    const val MAX_ENTRIES = 512
    const val MAX_EXPANDED_BYTES = 2L * 1024 * 1024 * 1024
    const val MAX_JSONL_RECORD_BYTES = 1_048_576

    val KNOWN_FEATURES = setOf("portableIds.v1", "videoProgress.v1", "videoIntervals.v1")

    /** Video-owned payload domains (joint proposal 2026-12-17); payload path `portable/video/<name>.jsonl`. */
    val VIDEO_DOMAINS =
        listOf(
            "video.identity",
            "video.intent",
            "video.history",
            "video.progress",
            "video.intervals",
            "video.deletions",
            "video.learning",
        )

    fun videoPayloadPath(domain: String): String = "portable/video/${domain.removePrefix("video.")}.jsonl"

    val AUTHORITIES = setOf("coldArchive", "sync")
    val COMPLETENESS_VALUES = setOf("complete", "partial", "absent", "redacted", "failed")
    val REQUIRED_COMPLETENESS_KEYS =
        setOf("library", "musicLedger", "musicBrain", "aliases", "fingerprints", "videoProgress", "queue")

    /** v1 additive completeness extension point; values still use [COMPLETENESS_VALUES]. */
    val OPTIONAL_COMPLETENESS_KEYS = setOf("videoIntervals", "videoDeletions")
    val ENCODINGS = setOf("jsonl", "json", "binary")
    val UNITS =
        mapOf(
            "time" to "unix-ms",
            "position" to "ms",
            "duration" to "ms",
            "size" to "bytes",
            "ratio" to "permille",
        )
    val UNIFYING_RELATIONS = setOf("sameRecording", "alternateEdition")
    val CREDIT_KINDS = setOf("soundtrackAlbum", "appearsIn")

    val json: Json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }
}

@Serializable
data class PortableManifest(
    val format: String = PortableManifestSpec.FORMAT,
    val major: Int = PortableManifestSpec.MAJOR,
    val minor: Int = PortableManifestSpec.MINOR,
    val minReaderMajor: Int = PortableManifestSpec.MIN_READER_MAJOR,
    val archiveId: String,
    val createdAtMs: Long,
    val zoneId: String,
    val app: PortableApp,
    val profile: PortableProfile,
    val authority: String,
    val snapshotSeq: Long = 0L,
    val units: Map<String, String> = PortableManifestSpec.UNITS,
    val music: PortableMusic = PortableMusic(),
    val video: PortableVideo = PortableVideo(),
    val requiredFeatures: List<String> = emptyList(),
    val completeness: Map<String, String> = emptyMap(),
    val entries: List<PortableEntry> = emptyList(),
)

@Serializable
data class PortableApp(
    val versionName: String,
    val versionCode: Long,
    val flavor: String,
)

@Serializable
data class PortableProfile(
    val portableId: String,
    val wasDefault: Boolean = false,
)

@Serializable
data class PortableMusic(
    val reducer: Int? = null,
    val paramsSha256: String? = null,
    val identityVersion: Int? = null,
    val fingerprintVersion: Int? = null,
)

@Serializable
data class PortableVideo(
    val neuroKeySpec: String? = null,
    val editionVersion: Int? = null,
)

@Serializable
data class PortableEntry(
    val path: String,
    val domain: String,
    val schema: Int,
    val required: Boolean = true,
    val encoding: String = "jsonl",
    val size: Long = 0L,
    val count: Long = 0L,
    val sha256: String,
)

/**
 * One portable item row inside a payload (proposed row shape, not yet written): immutable
 * portable id, provider namespaces + opaque ids, content-based canonical key, and for local
 * files a content hash/size/mtime instead of trusting a MediaStore number.
 */
@Serializable
data class PortableItem(
    val portableId: String,
    val kind: String,
    val providerIds: Map<String, String> = emptyMap(),
    val canonicalKey: String? = null,
    val keyVersion: Int? = null,
    val editionId: String? = null,
    val recordingId: String? = null,
    val localSha256: String? = null,
    val byteSize: Long? = null,
    val mtimeMs: Long? = null,
    val legacyId: String? = null,
    /** Known performance duration in ms (units.duration); changed durations stay the same identity. */
    val durationMs: Long? = null,
)

/**
 * A credit-level soundtrack assertion (no scene time exists): a soundtrack album release proves
 * release membership only; an explicit production placement is reserved for "Appears in" and
 * never carries a timestamp claim.
 */
@Serializable
data class PortableCredit(
    val creditId: String,
    val recordingId: String,
    val productionId: String,
    val creditKind: String,
    val origin: String,
    val observedAtMs: Long,
    val citationUrl: String? = null,
)

/** One alias row: an old-to-new identity link with relation, provenance and tombstone. */
@Serializable
data class PortableAlias(
    val sourceId: String,
    val targetId: String,
    val relation: String,
    val origin: String,
    val confidence: String? = null,
    val manualLock: Boolean = false,
    val revision: Long = 0L,
    val tombstone: Boolean = false,
)

data class ManifestIssue(
    val code: String,
    val detail: String,
)

data class PortableValidation(
    val errors: List<ManifestIssue> = emptyList(),
    val warnings: List<ManifestIssue> = emptyList(),
) {
    val valid: Boolean get() = errors.isEmpty()

    operator fun plus(other: PortableValidation): PortableValidation = PortableValidation(errors + other.errors, warnings + other.warnings)
}

data class PortableLoad(
    val manifest: PortableManifest?,
    val validation: PortableValidation,
)

data class PortableRestorePolicy(
    val dedupeAvailable: Boolean,
    val removalAllowed: Boolean,
    val warnings: List<ManifestIssue>,
)

object PortableManifestValidator {
    private val HEX_256 = Regex("^[0-9a-f]{64}$")

    fun encode(manifest: PortableManifest): String = PortableManifestSpec.json.encodeToString(manifest)

    /** Parses [text] and validates the manifest envelope before any live store may be touched. */
    fun parseAndValidate(text: String): PortableLoad {
        val size = text.encodeToByteArray().size.toLong()
        if (size > PortableManifestSpec.MAX_MANIFEST_BYTES) {
            return PortableLoad(
                null,
                PortableValidation(errors = listOf(ManifestIssue("MANIFEST_TOO_LARGE", "manifest is $size bytes"))),
            )
        }
        val manifest =
            runCatching { PortableManifestSpec.json.decodeFromString<PortableManifest>(text) }.getOrElse { error ->
                return PortableLoad(
                    null,
                    PortableValidation(errors = listOf(ManifestIssue("MANIFEST_JSON", error.message.orEmpty()))),
                )
            }
        return PortableLoad(manifest, validate(manifest))
    }

    fun validate(manifest: PortableManifest): PortableValidation {
        val errors = ArrayList<ManifestIssue>()
        val warnings = ArrayList<ManifestIssue>()

        if (manifest.format != PortableManifestSpec.FORMAT) {
            errors += ManifestIssue("FORMAT", "expected ${PortableManifestSpec.FORMAT}, got ${manifest.format}")
        }
        if (manifest.major < 1 || manifest.major > PortableManifestSpec.MAJOR) {
            errors += ManifestIssue("MAJOR", "unsupported manifest major ${manifest.major}")
        }
        if (manifest.minReaderMajor < 1 || manifest.minReaderMajor > PortableManifestSpec.MAJOR) {
            errors += ManifestIssue("MIN_READER_MAJOR", "manifest needs reader major ${manifest.minReaderMajor}")
        }
        if (manifest.minor < 0) errors += ManifestIssue("MINOR", "negative minor ${manifest.minor}")
        if (manifest.archiveId.isBlank()) errors += ManifestIssue("ARCHIVE_ID", "archiveId is blank")
        if (manifest.createdAtMs < 0L) errors += ManifestIssue("CREATED_AT", "negative createdAtMs")
        if (manifest.zoneId.isBlank()) errors += ManifestIssue("ZONE", "zoneId is blank")
        if (manifest.app.versionName.isBlank()) errors += ManifestIssue("APP", "versionName is blank")
        if (manifest.app.flavor.isBlank()) errors += ManifestIssue("APP", "flavor is blank")
        if (manifest.profile.portableId.isBlank()) errors += ManifestIssue("PROFILE", "profile portableId is blank")
        if (manifest.authority !in PortableManifestSpec.AUTHORITIES) {
            errors += ManifestIssue("AUTHORITY", "unknown authority ${manifest.authority}")
        }
        if (manifest.snapshotSeq < 0L) errors += ManifestIssue("SNAPSHOT", "negative snapshotSeq")

        val unknownRequired = manifest.requiredFeatures - PortableManifestSpec.KNOWN_FEATURES
        if (unknownRequired.isNotEmpty()) {
            errors += ManifestIssue("UNKNOWN_FEATURE", "unsupported required features $unknownRequired")
        }
        if (manifest.units != PortableManifestSpec.UNITS) {
            errors += ManifestIssue("UNITS", "units do not declare the v1 ms/unix-ms/bytes/permille contract")
        }
        manifest.music.paramsSha256?.let { if (!HEX_256.matches(it)) errors += ManifestIssue("MUSIC", "paramsSha256 is not sha256 hex") }

        for (key in PortableManifestSpec.REQUIRED_COMPLETENESS_KEYS) {
            val value = manifest.completeness[key]
            if (value == null) {
                errors += ManifestIssue("COMPLETENESS", "completeness missing $key")
            } else if (value !in PortableManifestSpec.COMPLETENESS_VALUES) {
                errors += ManifestIssue("COMPLETENESS", "completeness[$key] has unknown value $value")
            }
        }
        for ((key, value) in manifest.completeness) {
            if (key.isNotBlank() && key !in PortableManifestSpec.REQUIRED_COMPLETENESS_KEYS &&
                value !in PortableManifestSpec.COMPLETENESS_VALUES
            ) {
                errors += ManifestIssue("COMPLETENESS", "completeness[$key] has unknown value $value")
            }
        }

        if (manifest.entries.size > PortableManifestSpec.MAX_ENTRIES) {
            errors += ManifestIssue("ENTRY_COUNT", "manifest lists ${manifest.entries.size} entries")
        }
        val paths = HashSet<String>()
        val domains = HashSet<String>()
        var expanded = 0L
        for (entry in manifest.entries) {
            val pathError = pathProblem(entry.path)
            if (pathError != null) {
                errors += ManifestIssue("PATH", pathError)
            } else if (!paths.add(entry.path)) {
                errors += ManifestIssue("PATH_DUP", "duplicate path ${entry.path}")
            }
            if (entry.domain.isBlank()) {
                errors += ManifestIssue("DOMAIN", "blank domain for ${entry.path}")
            } else if (!domains.add(entry.domain)) {
                errors += ManifestIssue("DOMAIN_DUP", "duplicate domain ${entry.domain}")
            }
            if (entry.schema < 1) errors += ManifestIssue("ENTRY_SCHEMA", "schema must be >= 1 for ${entry.path}")
            if (entry.encoding !in PortableManifestSpec.ENCODINGS) {
                errors += ManifestIssue("ENTRY_ENCODING", "unknown encoding ${entry.encoding} for ${entry.path}")
            }
            if (entry.size < 0L) errors += ManifestIssue("ENTRY_SIZE", "negative size for ${entry.path}")
            if (entry.count < 0L) errors += ManifestIssue("ENTRY_RECORD_COUNT", "negative count for ${entry.path}")
            if (!HEX_256.matches(entry.sha256)) {
                errors += ManifestIssue("ENTRY_HASH", "bad sha256 for ${entry.path}")
            }
            if (entry.size > 0L) expanded += entry.size
        }
        if (expanded > PortableManifestSpec.MAX_EXPANDED_BYTES) {
            errors += ManifestIssue("EXPANSION", "entries expand to $expanded bytes")
        }

        if (manifest.completeness["musicBrain"] in setOf("complete", "partial") && manifest.completeness["fingerprints"] != "complete") {
            warnings +=
                ManifestIssue(
                    "MISSING_DEDUPE_STATE",
                    "music brain restored without listen fingerprints: history reimport would double-learn; disable removal/reimport checks",
                )
        }
        if (manifest.completeness["musicBrain"] in setOf("complete", "partial") && manifest.completeness["musicLedger"] != "complete") {
            warnings +=
                ManifestIssue(
                    "MISSING_LEDGER_STATE",
                    "music brain restored without a complete ledger: reversible import removal is unavailable",
                )
        }
        if (manifest.authority == "sync") {
            warnings += ManifestIssue("SYNC_NEEDS_REPLICA", "sync archives require replica conflict policy before import")
        }
        val videoProgressPresent = manifest.completeness["videoProgress"] in setOf("complete", "partial")
        val videoProgressOrIntervalEntry = manifest.entries.any { it.domain == "video.progress" || it.domain == "video.intervals" }
        if ((videoProgressPresent || videoProgressOrIntervalEntry) && manifest.video.neuroKeySpec.isNullOrBlank()) {
            errors += ManifestIssue("VIDEO_KEY_SPEC", "video progress/intervals present without neuroKeySpec")
        }
        val videoDomainEntry = manifest.entries.any { it.domain in PortableManifestSpec.VIDEO_DOMAINS }
        val edition = manifest.video.editionVersion
        if ((videoDomainEntry || videoProgressPresent) && (edition == null || edition < 1)) {
            errors += ManifestIssue("VIDEO_EDITION_VERSION", "video data present without editionVersion >= 1")
        }
        return PortableValidation(errors, warnings)
    }

    /** Checks one payload's exact bytes against its manifest entry before anything is applied. */
    fun verifyPayload(
        entry: PortableEntry,
        bytes: ByteArray,
    ): PortableValidation {
        val errors = ArrayList<ManifestIssue>()
        if (bytes.size.toLong() != entry.size) {
            errors += ManifestIssue("PAYLOAD_SIZE", "${entry.path}: expected ${entry.size} bytes, got ${bytes.size}")
        }
        val digest = sha256(bytes)
        if (digest != entry.sha256) {
            errors += ManifestIssue("PAYLOAD_HASH", "${entry.path}: sha256 mismatch")
        }
        if (entry.encoding == "jsonl") {
            val records =
                if (bytes.isEmpty()) {
                    0L
                } else {
                    bytes.count { it == '\n'.code.toByte() }.let { lines ->
                        if (bytes[bytes.size - 1] == '\n'.code.toByte()) lines.toLong() else lines + 1L
                    }
                }
            if (records != entry.count) {
                errors += ManifestIssue("PAYLOAD_COUNT", "${entry.path}: expected ${entry.count} records, got $records")
            }
        } else if (entry.count != 1L && entry.size > 0L) {
            errors += ManifestIssue("PAYLOAD_COUNT", "${entry.path}: binary payload count must be 1")
        }
        return PortableValidation(errors)
    }

    fun restorePolicy(manifest: PortableManifest): PortableRestorePolicy {
        val warnings = validate(manifest).warnings
        val dedupe = manifest.completeness["fingerprints"] == "complete"
        val ledger = manifest.completeness["musicLedger"] == "complete"
        return PortableRestorePolicy(
            dedupeAvailable = dedupe,
            removalAllowed = dedupe && ledger,
            warnings = warnings,
        )
    }

    /** Rejects self aliases, duplicate/contradictory sources and merge cycles among active unifying aliases. */
    fun validateAliases(rows: List<PortableAlias>): PortableValidation {
        val errors = ArrayList<ManifestIssue>()
        val targetBySource = HashMap<String, String>()
        val edges = HashMap<String, String>()
        for (row in rows) {
            if (row.sourceId.isBlank() || row.targetId.isBlank() || row.relation.isBlank()) {
                errors += ManifestIssue("ALIAS_FIELD", "alias has blank source/target/relation")
                continue
            }
            if (row.sourceId == row.targetId) {
                errors += ManifestIssue("ALIAS_SELF", "${row.sourceId} aliases itself")
            }
            if (row.tombstone || row.relation !in PortableManifestSpec.UNIFYING_RELATIONS) continue
            val existing = targetBySource[row.sourceId]
            if (existing != null && existing != row.targetId) {
                errors += ManifestIssue("ALIAS_CONTRADICTION", "${row.sourceId} maps to both $existing and ${row.targetId}")
            }
            targetBySource[row.sourceId] = row.targetId
            edges[row.sourceId] = row.targetId
        }
        for (start in edges.keys) {
            var current: String? = start
            val seen = HashSet<String>()
            while (current != null) {
                if (!seen.add(current!!)) {
                    errors += ManifestIssue("ALIAS_CYCLE", "alias cycle through $start")
                    break
                }
                current = edges[current]
            }
        }
        return PortableValidation(errors = errors)
    }

    fun validateCredits(rows: List<PortableCredit>): PortableValidation {
        val errors = ArrayList<ManifestIssue>()
        for (row in rows) {
            if (row.creditId.isBlank() || row.recordingId.isBlank() || row.productionId.isBlank() || row.origin.isBlank()) {
                errors += ManifestIssue("CREDIT_FIELD", "credit has blank id/recording/production/origin")
            }
            if (row.creditKind !in PortableManifestSpec.CREDIT_KINDS) {
                errors += ManifestIssue("CREDIT_KIND", "unknown credit kind ${row.creditKind}")
            }
            if (row.observedAtMs < 0L) errors += ManifestIssue("CREDIT_TIME", "negative observedAtMs")
        }
        return PortableValidation(errors = errors)
    }

    /** Credit-level wording only: a soundtrack album says membership, never a placement or scene time. */
    fun creditLabel(kind: String): String =
        when (kind) {
            "soundtrackAlbum" -> "On the soundtrack album"
            "appearsIn" -> "Appears in"
            else -> "Credit"
        }

    private fun pathProblem(path: String): String? {
        if (path.isBlank()) return "blank entry path"
        if (path.startsWith("/") || path.contains('\\')) return "unsafe path $path"
        val parts = path.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return "unsafe path $path"
        return null
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
