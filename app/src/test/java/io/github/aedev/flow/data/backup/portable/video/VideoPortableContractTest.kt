package io.github.aedev.flow.data.backup.portable.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.backup.portable.PortableApp
import io.github.aedev.flow.data.backup.portable.PortableEntry
import io.github.aedev.flow.data.backup.portable.PortableManifest
import io.github.aedev.flow.data.backup.portable.PortableManifestSpec
import io.github.aedev.flow.data.backup.portable.PortableManifestValidator
import io.github.aedev.flow.data.backup.portable.PortableProfile
import io.github.aedev.flow.data.backup.portable.PortableVideo
import kotlinx.serialization.encodeToString
import org.junit.Test

/**
 * Video-owned portable archive v1 fixtures and pure contract tests (ULTRA-061).
 * No archive writer/restore exists; Music owns the common manifest, Video owns these rows.
 */
class VideoPortableContractTest {
    private val json = PortableManifestSpec.json

    private fun fixtureText(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("portable/video/$name")) {
            "missing fixture portable/video/$name"
        }.bufferedReader().use { it.readText() }

    private fun fixtureBytes(name: String): ByteArray = fixtureText(name).toByteArray()

    private fun fixtureEntry(name: String): PortableEntry {
        val bytes = fixtureBytes("$name.jsonl")
        val domain = "video.$name"
        val count =
            bytes.count { it == '\n'.code.toByte() }.let { lines ->
                if (bytes.isNotEmpty() && bytes.last() == '\n'.code.toByte()) lines.toLong() else lines + 1L
            }
        return PortableEntry(
            path = VideoPortableSpec.payloadPath(domain),
            domain = domain,
            schema = VideoPortableSpec.SCHEMA,
            required = true,
            encoding = "jsonl",
            size = bytes.size.toLong(),
            count = count,
            sha256 = PortableManifestValidator.sha256(bytes),
        )
    }

    private fun commonManifest(entries: List<PortableEntry>): PortableManifest =
        PortableManifest(
            archiveId = "41394f47-b40f-4175-bf30-26791917fa49",
            createdAtMs = 1_797_465_600_000L,
            zoneId = "UTC",
            app = PortableApp("fixture", versionCode = 1, flavor = "github"),
            profile = PortableProfile(portableId = "p1"),
            authority = "coldArchive",
            video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 1),
            requiredFeatures = listOf("portableIds.v1", "videoProgress.v1", "videoIntervals.v1"),
            completeness =
                mapOf(
                    "library" to "partial",
                    "musicLedger" to "absent",
                    "musicBrain" to "absent",
                    "aliases" to "complete",
                    "fingerprints" to "absent",
                    "videoProgress" to "partial",
                    "videoIntervals" to "partial",
                    "videoDeletions" to "complete",
                    "queue" to "absent",
                ),
            entries = entries,
        )

    @Test
    fun `video fixtures use agreed paths and validate through the common manifest`() {
        val names = listOf("identity", "intent", "history", "progress", "intervals", "deletions")
        val entries = names.map(::fixtureEntry)
        val manifest = commonManifest(entries)

        val validation = PortableManifestValidator.validate(manifest)
        assertThat(validation.valid).isTrue()
        assertThat(entries.map { it.path })
            .containsExactly(
                "portable/video/identity.jsonl",
                "portable/video/intent.jsonl",
                "portable/video/history.jsonl",
                "portable/video/progress.jsonl",
                "portable/video/intervals.jsonl",
                "portable/video/deletions.jsonl",
            ).inOrder()
        entries.forEach { entry ->
            val bytes = fixtureBytes("${entry.domain.removePrefix("video.")}.jsonl")
            assertThat(PortableManifestValidator.verifyPayload(entry, bytes).valid).isTrue()
            assertThat(entry.schema).isEqualTo(1)
            assertThat(entry.encoding).isEqualTo("jsonl")
        }
        assertThat(entries.map { it.domain }).doesNotContain("video.learning")
        assertThat(VideoPortableSpec.payloadPath("video.learning")).isEqualTo("portable/video/learning.jsonl")
        assertThat(manifest.completeness).doesNotContainKey("video.learning")
    }

    @Test
    fun `fixture rows decode canonically and all validators accept them`() {
        val identities = jsonl<VideoIdentityRow>("identity.jsonl")
        val intents = jsonl<VideoIntentRow>("intent.jsonl")
        val history = jsonl<VideoHistoryRow>("history.jsonl")
        val progress = jsonl<VideoProgressRow>("progress.jsonl")
        val intervals = jsonl<VideoIntervalsRow>("intervals.jsonl")
        val deletions = jsonl<VideoDeletionRow>("deletions.jsonl")

        assertThat(VideoPortableValidator.validateIdentity(identities).valid).isTrue()
        assertThat(VideoPortableValidator.validateIntent(intents).valid).isTrue()
        assertThat(VideoPortableValidator.validateHistory(history).valid).isTrue()
        assertThat(VideoPortableValidator.validateProgress(progress).valid).isTrue()
        assertThat(VideoPortableValidator.validateIntervals(intervals).valid).isTrue()
        assertThat(VideoPortableValidator.validateDeletions(deletions).valid).isTrue()

        val progressJson = json.encodeToString(progress.first())
        assertThat(json.decodeFromString<VideoProgressRow>(progressJson)).isEqualTo(progress.first())
        assertThat(progress.map { it.completion }).containsExactly("inProgress", "unknown").inOrder()
        assertThat(progress[1].durationMs).isNull()
        assertThat(progress[1].cursorPositionMs).isNull()
    }

    @Test
    fun `edition progress keeps unknown separate from zero and rejects invalid cursor`() {
        val rows = jsonl<VideoProgressRow>("progress.jsonl")
        val zeroCursor = rows.first().copy(cursorPositionMs = 0L)
        assertThat(VideoPortableValidator.validateProgress(listOf(zeroCursor)).valid).isTrue()

        val pastEnd = rows.first().copy(cursorPositionMs = 1_200_001L)
        assertThat(VideoPortableValidator.validateProgress(listOf(pastEnd)).errors.map { it.code })
            .contains("PROGRESS_PAST_END")
        val zeroDuration = rows.first().copy(durationMs = 0L)
        assertThat(VideoPortableValidator.validateProgress(listOf(zeroDuration)).errors.map { it.code })
            .contains("PROGRESS_DURATION")
        val badCompletion = rows.first().copy(completion = "watched")
        assertThat(VideoPortableValidator.validateProgress(listOf(badCompletion)).errors.map { it.code })
            .contains("PROGRESS_COMPLETION")
        val replica = rows.first().copy(deviceReplica = "phone-2")
        assertThat(VideoPortableValidator.validateProgress(listOf(replica), authority = "coldArchive").warnings.map { it.code })
            .contains("PROGRESS_REPLICA")
        assertThat(VideoPortableValidator.validateProgress(listOf(replica), authority = "sync").warnings.map { it.code })
            .doesNotContain("PROGRESS_REPLICA")
    }

    @Test
    fun `only verified spans matching the audio edition suppress watched material`() {
        val rows = jsonl<VideoIntervalsRow>("intervals.jsonl")
        val dub = VideoPortableValidator.suppressibleSpans(rows, "dub-en")
        assertThat(dub).hasSize(1)
        assertThat(dub.first().startMs).isEqualTo(0L)
        assertThat(dub.first().endMs).isEqualTo(60_000L)
        assertThat(dub.first().basis).isEqualTo("VERIFIED")

        val original = VideoPortableValidator.suppressibleSpans(rows, "orig")
        assertThat(original).hasSize(1)
        assertThat(original.first().endMs).isEqualTo(900_000L)

        assertThat(VideoPortableValidator.suppressibleSpans(rows, null)).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(rows, " ")).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(rows, "dub-fr")).isEmpty()
    }

    @Test
    fun `interval validation enforces span geometry caps and state warnings`() {
        val row = jsonl<VideoIntervalsRow>("intervals.jsonl").first()
        val badRange = row.copy(spans = listOf(VideoIntervalSpan(100L, 100L, "VERIFIED")))
        assertThat(VideoPortableValidator.validateIntervals(listOf(badRange)).errors.map { it.code })
            .contains("SPAN_RANGE")
        val pastEnd = row.copy(spans = listOf(VideoIntervalSpan(0L, 1_200_001L, "VERIFIED")))
        assertThat(VideoPortableValidator.validateIntervals(listOf(pastEnd)).errors.map { it.code })
            .contains("SPAN_PAST_END")
        val tooMany = row.copy(spans = List(VideoPortableSpec.MAX_INTERVALS_PER_EDITION + 1) { VideoIntervalSpan(0L, 1L, "VERIFIED") })
        assertThat(VideoPortableValidator.validateIntervals(listOf(tooMany)).errors.map { it.code })
            .contains("INTERVALS_CAP")
        val evicted = row.copy(state = "evicted")
        val evictedValidation = VideoPortableValidator.validateIntervals(listOf(evicted))
        assertThat(evictedValidation.valid).isTrue()
        assertThat(evictedValidation.warnings.map { it.code }).contains("INTERVALS_INCOMPLETE")
        assertThat(VideoPortableValidator.suppressibleSpans(listOf(evicted), "dub-en")).isEmpty()

        val many =
            List(VideoPortableSpec.MAX_INTERVAL_EDITIONS + 1) { index ->
                row.copy(editionId = "ed-$index")
            }
        assertThat(VideoPortableValidator.validateIntervals(many).errors.map { it.code })
            .contains("INTERVALS_EDITIONS_CAP")
    }

    @Test
    fun `intent rejects inferred rows and exclusions need targets`() {
        val rows = jsonl<VideoIntentRow>("intent.jsonl")
        val inferred = rows.first().copy(origin = "inferred")
        assertThat(VideoPortableValidator.validateIntent(listOf(inferred)).errors.map { it.code })
            .contains("INTENT_ORIGIN")
        val missingTarget = rows.last().copy(targetId = null)
        assertThat(VideoPortableValidator.validateIntent(listOf(missingTarget)).errors.map { it.code })
            .contains("INTENT_TARGET")
        assertThat(VideoPortableValidator.validateIntent(rows).valid).isTrue()
    }

    @Test
    fun `tombstones win before reconstruction, reset watermarks cover old rows, newer revisions survive`() {
        val tombstones = jsonl<VideoDeletionRow>("deletions.jsonl")
        assertThat(VideoPortableValidator.validateDeletions(tombstones).valid).isTrue()

        val progressTombstone = tombstones.first()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.progress",
                progressTombstone.targetId,
                rowRevision = 4L,
                rowUpdatedAtMs = 1_797_465_605_000L,
                tombstones = tombstones,
            ),
        ).isTrue()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.progress",
                progressTombstone.targetId,
                rowRevision = 5L,
                rowUpdatedAtMs = 1_797_465_605_000L,
                tombstones = tombstones,
            ),
        ).isFalse()

        val resetTombstone = tombstones.last()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                resetTombstone.targetId,
                rowRevision = 99L,
                rowUpdatedAtMs = 1_000L,
                tombstones = tombstones,
            ),
        ).isTrue()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                resetTombstone.targetId,
                rowRevision = 3L,
                rowUpdatedAtMs = 1_001L,
                tombstones = tombstones,
            ),
        ).isFalse()

        val badDomain = progressTombstone.copy(targetDomain = "music.progress")
        assertThat(VideoPortableValidator.validateDeletions(listOf(badDomain)).errors.map { it.code })
            .contains("DELETION_DOMAIN")
        val dup = listOf(progressTombstone, progressTombstone)
        assertThat(VideoPortableValidator.validateDeletions(dup).errors.map { it.code })
            .contains("DELETION_DUP")
    }

    @Test
    fun `consent-off restore plan skips dependent domains, reports them and keeps tombstones first`() {
        val present =
            listOf(
                "video.identity",
                "video.intent",
                "video.history",
                "video.progress",
                "video.intervals",
                "video.learning",
                "video.deletions",
            )
        val allOff = VideoRestoreConsent(libraryCurationEnabled = false, historyAndLearningEnabled = false, syncEnabled = false)
        val coldOff = VideoPortableValidator.restoreDecision("coldArchive", present, allOff)
        assertThat(coldOff.tombstonesFirst).isTrue()
        assertThat(coldOff.applyDomains).isEmpty()
        assertThat(coldOff.skippedDomains)
            .containsExactly(
                "video.history",
                "video.identity",
                "video.intent",
                "video.intervals",
                "video.learning",
                "video.progress",
            ).inOrder()
        assertThat(coldOff.warnings).containsAtLeast("HISTORY_LEARNING_SKIPPED_BY_DESTINATION", "LIBRARY_CURATION_SKIPPED_BY_DESTINATION")

        val libraryOnly = allOff.copy(libraryCurationEnabled = true)
        val coldLibrary = VideoPortableValidator.restoreDecision("coldArchive", present, libraryOnly)
        assertThat(coldLibrary.applyDomains).containsExactly("video.identity", "video.intent").inOrder()
        assertThat(coldLibrary.skippedDomains)
            .containsExactly("video.history", "video.intervals", "video.learning", "video.progress")
            .inOrder()

        val allowed = VideoRestoreConsent(libraryCurationEnabled = true, historyAndLearningEnabled = true, syncEnabled = true)
        val coldAllowed = VideoPortableValidator.restoreDecision("coldArchive", present, allowed)
        assertThat(coldAllowed.applyDomains)
            .containsExactly(
                "video.history",
                "video.identity",
                "video.intent",
                "video.intervals",
                "video.learning",
                "video.progress",
            ).inOrder()
        assertThat(coldAllowed.skippedDomains).isEmpty()
        assertThat(coldAllowed.tombstonesFirst).isTrue()

        val syncDisabled = VideoPortableValidator.restoreDecision("sync", present, allowed.copy(syncEnabled = false))
        assertThat(syncDisabled.tombstonesFirst).isFalse()
        assertThat(syncDisabled.applyDomains).isEmpty()
        assertThat(syncDisabled.skippedDomains).hasSize(7)
        assertThat(syncDisabled.warnings).contains("SYNC_DISABLED_BY_DESTINATION")

        val syncAllowed = VideoPortableValidator.restoreDecision("sync", present, allowed)
        assertThat(syncAllowed.tombstonesFirst).isTrue()
        assertThat(syncAllowed.applyDomains).hasSize(6)

        val unknown =
            VideoPortableValidator.restoreDecision(
                "coldArchive",
                listOf("video.unknown", "video.identity"),
                libraryOnly,
            )
        assertThat(unknown.applyDomains).containsExactly("video.identity")
        assertThat(unknown.skippedDomains).containsExactly("video.unknown")
        assertThat(unknown.warnings).contains("UNKNOWN_VIDEO_DOMAIN:video.unknown")
    }

    @Test
    fun `learning is nullable and optional in v1 fixtures`() {
        val valid = VideoLearningRow(neuroKeySpec = "neuroKeySpec-1", updatedAtMs = 100L)
        assertThat(VideoPortableValidator.validateLearning(listOf(valid)).valid).isTrue()
        val invalid = valid.copy(neuroKeySpec = " ")
        assertThat(VideoPortableValidator.validateLearning(listOf(invalid)).errors.map { it.code })
            .contains("LEARNING_KEY_SPEC")
        assertThat(VideoPortableSpec.payloadPath("video.learning")).isEqualTo("portable/video/learning.jsonl")
    }

    private inline fun <reified T> jsonl(name: String): List<T> =
        fixtureText(name)
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { json.decodeFromString<T>(it) }
            .toList()
}
