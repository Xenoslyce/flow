package io.github.aedev.flow.data.backup.portable.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.backup.portable.PortableManifestSpec
import org.junit.Test

/**
 * Multi-year synthetic fixtures for the Video portable contract (ULTRA-061 follow-up).
 * Pure validation/policy only: no archive writer, restore, or live store is exercised.
 */
class VideoPortableMultiYearTest {
    private val json = PortableManifestSpec.json

    private fun fixture(name: String): List<String> =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("portable/video/multiyear/$name.jsonl")) {
            "missing fixture portable/video/multiyear/$name.jsonl"
        }.bufferedReader().use { it.readLines() }.map { it.trim() }.filter { it.isNotEmpty() }

    private inline fun <reified T> rows(name: String): List<T> = fixture(name).map { json.decodeFromString<T>(it) }

    private fun identity() = rows<VideoIdentityRow>("identity")

    private fun history() = rows<VideoHistoryRow>("history")

    private fun progress() = rows<VideoProgressRow>("progress")

    private fun intervals() = rows<VideoIntervalsRow>("intervals")

    private fun deletions() = rows<VideoDeletionRow>("deletions")

    private val allDomains =
        listOf(
            "video.identity",
            "video.intent",
            "video.history",
            "video.progress",
            "video.intervals",
            "video.learning",
            "video.deletions",
        )

    @Test
    fun `synthetic multi-year rows validate across every video domain`() {
        val histories = history()
        val progressRows = progress()
        val intervalRows = intervals()

        assertThat(VideoPortableValidator.validateIdentity(identity()).valid).isTrue()
        assertThat(VideoPortableValidator.validateHistory(histories).valid).isTrue()
        assertThat(VideoPortableValidator.validateProgress(progressRows).valid).isTrue()
        assertThat(VideoPortableValidator.validateIntervals(intervalRows).valid).isTrue()
        assertThat(VideoPortableValidator.validateDeletions(deletions()).valid).isTrue()

        val years = histories.map { it.observedAtMs / 1000L }.distinct()
        assertThat(years.any { it < 1_700_000_000L }).isTrue()
        assertThat(years.any { it > 1_790_000_000L }).isTrue()
        assertThat(histories.map { it.eventId }).containsAtLeast("evt:2023:watch:1", "evt:2026:interrupted:7")
        assertThat(intervalRows.filter { it.state == "truncated" || it.state == "evicted" }).hasSize(2)
        assertThat(VideoPortableValidator.validateIntervals(intervalRows).warnings.map { it.code })
            .contains("INTERVALS_INCOMPLETE")
    }

    @Test
    fun `unknown identity and audio editions stay valid but never suppress watched material`() {
        val unknownIdentity = identity().single { it.portableId == "video:yt:unknown" }
        assertThat(unknownIdentity.editionId).isNull()
        assertThat(unknownIdentity.audioEditionId).isNull()
        assertThat(unknownIdentity.durationMs).isNull()

        val intervalRows = intervals()
        assertThat(intervalRows.single { it.portableId == "video:yt:doc" }.audioEditionId).isNull()
        assertThat(intervalRows.single { it.editionId == "yt:lecture:v2" }.audioEditionId).isNull()

        assertThat(VideoPortableValidator.suppressibleSpans(intervalRows, null)).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(intervalRows, " ")).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(intervalRows, "unknown")).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(intervalRows, "dub-fr")).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(intervalRows, "dub-en"))
            .containsExactly(VideoIntervalSpan(0L, 90_000L, "VERIFIED", "player"))

        val unknownRow = intervalRows.single { it.portableId == "video:yt:doc" }.copy(state = "complete")
        val unknownEditionsOnly = intervalRows.filter { it.audioEditionId == null } + unknownRow
        assertThat(VideoPortableValidator.suppressibleSpans(unknownEditionsOnly, "unknown")).isEmpty()
        assertThat(VideoPortableValidator.suppressibleSpans(unknownEditionsOnly, null)).isEmpty()
    }

    @Test
    fun `interrupted progress keeps unknown and zero distinct across years`() {
        val rows = progress()
        val doc = rows.single { it.portableId == "video:yt:doc" }
        val concert = rows.single { it.portableId == "video:yt:concert" }
        val lecture = rows.single { it.portableId == "video:yt:lecture" }

        assertThat(doc.durationMs).isNotNull()
        assertThat(doc.cursorPositionMs).isNull()
        assertThat(doc.completion).isEqualTo("unknown")
        assertThat(concert.cursorPositionMs).isEqualTo(0L)
        assertThat(concert.completion).isEqualTo("inProgress")
        assertThat(lecture.durationMs).isNull()
        assertThat(lecture.cursorPositionMs).isEqualTo(45_000L)
        assertThat(lecture.completion).isEqualTo("partial")
        assertThat(rows.map { it.completion }).containsExactly("unknown", "inProgress", "partial").inOrder()

        val valid = VideoPortableValidator.validateProgress(rows)
        assertThat(valid.valid).isTrue()
        assertThat(valid.warnings).isEmpty()

        val interruptedHistory = history().filter { it.completion != "complete" }
        assertThat(interruptedHistory.map { it.eventId }).containsAtLeast("evt:2024:interrupted:3", "evt:2026:interrupted:7")
        assertThat(VideoPortableValidator.validateHistory(interruptedHistory).valid).isTrue()

        val pastKnownEnd = concert.copy(cursorPositionMs = 2_400_001L)
        assertThat(VideoPortableValidator.validateProgress(listOf(pastKnownEnd)).errors.map { it.code })
            .contains("PROGRESS_PAST_END")
        val zeroCursorOnKnownDuration = doc.copy(cursorPositionMs = 0L, completion = "inProgress")
        assertThat(VideoPortableValidator.validateProgress(listOf(zeroCursorOnKnownDuration)).valid).isTrue()
        val truncatedIntervals =
            intervals().map {
                if (it.state == "truncated") it.copy(state = "truncated") else it
            }
        assertThat(VideoPortableValidator.validateIntervals(truncatedIntervals).warnings.map { it.code })
            .contains("INTERVALS_INCOMPLETE")
    }

    @Test
    fun `consent-off decisions skip domains, report them and always order tombstones first for cold archives`() {
        val allOff = VideoRestoreConsent(libraryCurationEnabled = false, historyAndLearningEnabled = false, syncEnabled = false)

        val coldOff = VideoPortableValidator.restoreDecision("coldArchive", allDomains, allOff)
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
        assertThat(coldOff.warnings)
            .containsExactly("HISTORY_LEARNING_SKIPPED_BY_DESTINATION", "LIBRARY_CURATION_SKIPPED_BY_DESTINATION")

        val libraryOnly = allOff.copy(libraryCurationEnabled = true)
        val coldLibrary = VideoPortableValidator.restoreDecision("coldArchive", allDomains, libraryOnly)
        assertThat(coldLibrary.tombstonesFirst).isTrue()
        assertThat(coldLibrary.applyDomains).containsExactly("video.identity", "video.intent").inOrder()
        assertThat(coldLibrary.skippedDomains)
            .containsExactly("video.history", "video.intervals", "video.learning", "video.progress")
            .inOrder()
        assertThat(coldLibrary.warnings).containsExactly("HISTORY_LEARNING_SKIPPED_BY_DESTINATION")

        val historyOnly = allOff.copy(historyAndLearningEnabled = true)
        val coldHistory = VideoPortableValidator.restoreDecision("coldArchive", allDomains, historyOnly)
        assertThat(coldHistory.tombstonesFirst).isTrue()
        assertThat(coldHistory.applyDomains)
            .containsExactly("video.history", "video.intervals", "video.learning", "video.progress")
            .inOrder()
        assertThat(coldHistory.skippedDomains).containsExactly("video.identity", "video.intent").inOrder()
        assertThat(coldHistory.warnings).containsExactly("LIBRARY_CURATION_SKIPPED_BY_DESTINATION")

        val allOn = VideoRestoreConsent(libraryCurationEnabled = true, historyAndLearningEnabled = true, syncEnabled = true)
        val coldAll = VideoPortableValidator.restoreDecision("coldArchive", allDomains, allOn)
        assertThat(coldAll.applyDomains).hasSize(6)
        assertThat(coldAll.skippedDomains).isEmpty()
        assertThat(coldAll.tombstonesFirst).isTrue()
        assertThat(coldAll.warnings).isEmpty()

        val syncDisabled = VideoPortableValidator.restoreDecision("sync", allDomains, allOn.copy(syncEnabled = false))
        assertThat(syncDisabled.tombstonesFirst).isFalse()
        assertThat(syncDisabled.applyDomains).isEmpty()
        assertThat(syncDisabled.skippedDomains).hasSize(7)
        assertThat(syncDisabled.warnings).containsExactly("SYNC_DISABLED_BY_DESTINATION")

        val syncNoHistory = VideoPortableValidator.restoreDecision("sync", allDomains, allOn.copy(historyAndLearningEnabled = false))
        assertThat(syncNoHistory.tombstonesFirst).isTrue()
        assertThat(syncNoHistory.applyDomains).containsExactly("video.identity", "video.intent").inOrder()
        assertThat(syncNoHistory.skippedDomains)
            .containsExactly("video.history", "video.intervals", "video.learning", "video.progress")
            .inOrder()

        val deduped =
            VideoPortableValidator.restoreDecision(
                "coldArchive",
                listOf("video.identity", "video.identity", " ", "video.unknown"),
                libraryOnly,
            )
        assertThat(deduped.applyDomains).containsExactly("video.identity")
        assertThat(deduped.skippedDomains).containsExactly("video.unknown")
        assertThat(deduped.warnings).contains("UNKNOWN_VIDEO_DOMAIN:video.unknown")
    }

    @Test
    fun `tombstone precedence holds across multi-year identity history progress and interval rows`() {
        val tombstones = deletions()
        assertThat(VideoPortableValidator.validateDeletions(tombstones).valid).isTrue()

        val identities = identity().associateBy { it.portableId }
        val docIdentity = identities.getValue("video:yt:doc")
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                docIdentity.portableId,
                docIdentity.revision,
                docIdentity.updatedAtMs,
                tombstones,
            ),
        ).isTrue()
        val concertIdentity = identities.getValue("video:yt:concert")
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                concertIdentity.portableId,
                concertIdentity.revision,
                concertIdentity.updatedAtMs,
                tombstones,
            ),
        ).isFalse()
        val lectureIdentity = identities.getValue("video:yt:lecture")
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                lectureIdentity.portableId,
                lectureIdentity.revision,
                lectureIdentity.updatedAtMs,
                tombstones,
            ),
        ).isFalse()

        val docProgress = progress().single { it.portableId == "video:yt:doc" }
        val concertProgress = progress().single { it.portableId == "video:yt:concert" }
        val lectureProgress = progress().single { it.portableId == "video:yt:lecture" }

        fun progressSuppressed(row: VideoProgressRow) =
            VideoPortableValidator.tombstoneSuppresses(
                "video.progress",
                row.portableId,
                row.revision,
                row.updatedAtMs,
                tombstones,
            )
        assertThat(progressSuppressed(docProgress)).isFalse()
        assertThat(progressSuppressed(concertProgress)).isTrue()
        assertThat(progressSuppressed(concertProgress.copy(revision = 3L))).isFalse()
        assertThat(progressSuppressed(lectureProgress)).isFalse()

        val historyRows = history().associateBy { it.eventId }

        fun historySuppressed(row: VideoHistoryRow) =
            VideoPortableValidator.tombstoneSuppresses(
                "video.history",
                row.eventId,
                row.revision,
                row.observedAtMs,
                tombstones,
            )
        assertThat(historySuppressed(historyRows.getValue("evt:2023:watch:1"))).isTrue()
        assertThat(historySuppressed(historyRows.getValue("evt:2024:watch:2"))).isTrue()
        assertThat(historySuppressed(historyRows.getValue("evt:2025:click:4"))).isFalse()
        assertThat(historySuppressed(historyRows.getValue("evt:2026:watch:6"))).isFalse()
        assertThat(historySuppressed(historyRows.getValue("evt:2026:interrupted:7"))).isFalse()

        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.intervals",
                "video:yt:lecture",
                rowRevision = 6L,
                rowUpdatedAtMs = 1793904300000L,
                tombstones = tombstones,
            ),
        ).isFalse()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.intervals",
                "video:yt:lecture",
                rowRevision = 1L,
                rowUpdatedAtMs = 1673308800000L,
                tombstones = tombstones,
            ),
        ).isTrue()

        // Reset watermark covers old updates regardless of revision; a strictly newer revision past
        // the watermark survives, while a same-revision row using only the deletion rule is removed.
        val resetWatermark = 1_717_200_000_000L
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                "video:yt:doc",
                rowRevision = 99L,
                rowUpdatedAtMs = resetWatermark,
                tombstones = tombstones,
            ),
        ).isTrue()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                "video:yt:doc",
                rowRevision = 2L,
                rowUpdatedAtMs = resetWatermark + 1L,
                tombstones = tombstones,
            ),
        ).isFalse()
        assertThat(
            VideoPortableValidator.tombstoneSuppresses(
                "video.identity",
                "video:yt:doc",
                rowRevision = 1L,
                rowUpdatedAtMs = resetWatermark + 1L,
                tombstones = tombstones,
            ),
        ).isTrue()
    }

    @Test
    fun `multi-year history validation rejects duplicates and invalid interrupted ranges`() {
        val rows = history()
        assertThat(VideoPortableValidator.validateHistory(rows).valid).isTrue()

        val duplicate = rows + rows.first()
        assertThat(VideoPortableValidator.validateHistory(duplicate).errors.map { it.code })
            .contains("HISTORY_DUP")

        val reversed = rows.last().copy(startMs = 10_000L, endMs = 10_000L)
        assertThat(VideoPortableValidator.validateHistory(listOf(reversed)).errors.map { it.code })
            .contains("HISTORY_RANGE")
        val negativeStart = rows.last().copy(startMs = -1L)
        assertThat(VideoPortableValidator.validateHistory(listOf(negativeStart)).errors.map { it.code })
            .contains("HISTORY_START")

        val unknownEdition = rows.first().copy(eventId = "evt:unknown-edition", editionId = "unknown")
        assertThat(VideoPortableValidator.validateHistory(listOf(unknownEdition)).valid).isTrue()
    }

    @Test
    fun `progress and interval caps and replica warnings apply to multi-year synthetic rows`() {
        val progressRows = progress()
        val replicas = progressRows.first().copy(deviceReplica = "laptop-2")
        assertThat(VideoPortableValidator.validateProgress(listOf(replicas), authority = "coldArchive").warnings.map { it.code })
            .contains("PROGRESS_REPLICA")
        assertThat(VideoPortableValidator.validateProgress(listOf(replicas), authority = "sync").warnings.map { it.code })
            .doesNotContain("PROGRESS_REPLICA")

        val intervalRows = intervals()
        val replicaIntervals = intervalRows.first().copy(deviceReplica = "laptop-2")
        assertThat(VideoPortableValidator.validateIntervals(listOf(replicaIntervals), authority = "coldArchive").warnings.map { it.code })
            .contains("INTERVALS_REPLICA")
        assertThat(VideoPortableValidator.validateIntervals(intervalRows, authority = "sync").warnings.map { it.code })
            .doesNotContain("INTERVALS_REPLICA")

        val tooManySpans =
            intervalRows.first().copy(
                spans = List(VideoPortableSpec.MAX_INTERVALS_PER_EDITION + 1) { VideoIntervalSpan(0L, 1L, "VERIFIED") },
            )
        assertThat(VideoPortableValidator.validateIntervals(listOf(tooManySpans)).errors.map { it.code })
            .contains("INTERVALS_CAP")
        val pastEnd =
            intervalRows.first().copy(durationMs = 100_000L).let {
                it.copy(spans = listOf(VideoIntervalSpan(0L, 100_001L, "VERIFIED")))
            }
        assertThat(VideoPortableValidator.validateIntervals(listOf(pastEnd)).errors.map { it.code })
            .contains("SPAN_PAST_END")
    }
}
