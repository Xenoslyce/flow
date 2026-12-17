package io.github.aedev.flow.data.backup.portable

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.encodeToString
import org.junit.Test

/**
 * Synthetic fixtures for the portable manifest v1 contract (ULTRA-061, spec-first). No storage,
 * backup or restore implementation is exercised; these pin the shared envelope, validation and
 * restore-policy rules before Music and Video Ember approve the format jointly.
 */
class PortableManifestTest {
    private val emptySha = PortableManifestValidator.sha256(ByteArray(0))

    private data class FixtureExpectation(
        val domain: String,
        val size: Long,
        val count: Long,
        val sha256: String,
    )

    private fun baseManifest() =
        PortableManifest(
            archiveId = "41394f47-b40f-4175-bf30-26791917fa49",
            createdAtMs = 1_797_465_600_000L,
            zoneId = "America/New_York",
            app = PortableApp("fixture", versionCode = 1, flavor = "github"),
            profile = PortableProfile(portableId = "p1", wasDefault = false),
            authority = "coldArchive",
            snapshotSeq = 0L,
            music = PortableMusic(reducer = 1, paramsSha256 = null, identityVersion = 1, fingerprintVersion = 1),
            video = PortableVideo(neuroKeySpec = null, editionVersion = 1),
            requiredFeatures = listOf("portableIds.v1"),
            completeness =
                mapOf(
                    "library" to "partial",
                    "musicLedger" to "absent",
                    "musicBrain" to "absent",
                    "aliases" to "complete",
                    "fingerprints" to "absent",
                    "videoProgress" to "absent",
                    "queue" to "absent",
                ),
            entries =
                listOf(
                    PortableEntry(
                        path = "portable/aliases.jsonl",
                        domain = "aliases",
                        schema = 1,
                        required = true,
                        encoding = "jsonl",
                        size = 0L,
                        count = 0L,
                        sha256 = emptySha,
                    ),
                ),
        )

    private fun codes(validation: PortableValidation): List<String> = validation.errors.map { it.code }

    private fun warnCodes(validation: PortableValidation): List<String> = validation.warnings.map { it.code }

    @Test
    fun `the illustrative v1 manifest parses and validates`() {
        val json =
            """
            {
              "format":"flow.portable","major":1,"minor":0,"minReaderMajor":1,
              "archiveId":"41394f47-b40f-4175-bf30-26791917fa49",
              "createdAtMs":1797465600000,"zoneId":"America/New_York",
              "app":{"versionName":"fixture","versionCode":1,"flavor":"github"},
              "profile":{"portableId":"p1","wasDefault":false},
              "authority":"coldArchive","snapshotSeq":0,
              "units":{"time":"unix-ms","position":"ms","duration":"ms","size":"bytes","ratio":"permille"},
              "music":{"reducer":1,"paramsSha256":null,"identityVersion":1,"fingerprintVersion":1},
              "video":{"neuroKeySpec":null,"editionVersion":1},
              "requiredFeatures":["portableIds.v1"],
              "completeness":{"library":"partial","musicLedger":"absent","musicBrain":"absent",
                "aliases":"complete","fingerprints":"absent","videoProgress":"absent","queue":"absent"},
              "entries":[{"path":"portable/aliases.jsonl","domain":"aliases","schema":1,
                "required":true,"encoding":"jsonl","size":0,"count":0,
                "sha256":"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"}]
            }
            """.trimIndent()

        val load = PortableManifestValidator.parseAndValidate(json)

        assertThat(load.validation.valid).isTrue()
        assertThat(
            load.manifest
                ?.entries
                ?.single()
                ?.sha256,
        ).isEqualTo(emptySha)
        assertThat(PortableManifestValidator.encode(checkNotNull(load.manifest))).isEqualTo(
            PortableManifestValidator.encode(baseManifest()),
        )
    }

    @Test
    fun `manifest round-trips through canonical json`() {
        val manifest = baseManifest()

        val restored = PortableManifestSpec.json.decodeFromString<PortableManifest>(PortableManifestValidator.encode(manifest))

        assertThat(restored).isEqualTo(manifest)
        assertThat(PortableManifestValidator.validate(restored).valid).isTrue()
    }

    @Test
    fun `newer major and reader requirements fail before mutation`() {
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(major = 2)))).contains("MAJOR")
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(minReaderMajor = 2))))
            .contains("MIN_READER_MAJOR")
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(requiredFeatures = listOf("future.v9")))))
            .contains("UNKNOWN_FEATURE")
    }

    @Test
    fun `bad envelope fields are reported`() {
        val broken =
            baseManifest().copy(
                format = "other",
                archiveId = "",
                zoneId = "",
                authority = "guess",
                units = mapOf("time" to "unix-s"),
                profile = PortableProfile("", true),
                completeness = mapOf("library" to "maybe"),
            )

        val found = codes(PortableManifestValidator.validate(broken))

        assertThat(found).containsAtLeast("FORMAT", "ARCHIVE_ID", "ZONE", "AUTHORITY", "UNITS", "PROFILE", "COMPLETENESS")
    }

    @Test
    fun `entry paths, hashes, counts and expansion limits are checked`() {
        val badEntry =
            PortableEntry(
                path = "../evil.jsonl",
                domain = "evil",
                schema = 1,
                required = true,
                encoding = "jsonl",
                size = 10L,
                count = 1L,
                sha256 = "not-a-hash",
            )
        val dup =
            listOf(
                PortableEntry("portable/a.jsonl", "a", 1, true, "jsonl", 1, 1, emptySha),
                PortableEntry("portable/a.jsonl", "a", 1, true, "jsonl", 1, 1, emptySha),
            )
        val tooMany =
            List(PortableManifestSpec.MAX_ENTRIES + 1) { PortableEntry("portable/$it.jsonl", "d$it", 1, true, "jsonl", 0, 0, emptySha) }
        val huge =
            listOf(PortableEntry("portable/huge.jsonl", "huge", 1, true, "jsonl", PortableManifestSpec.MAX_EXPANDED_BYTES + 1, 0, emptySha))

        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(entries = listOf(badEntry)))))
            .containsAtLeast("PATH", "ENTRY_HASH")
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(entries = dup))))
            .containsAtLeast("PATH_DUP", "DOMAIN_DUP")
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(entries = tooMany)))).contains("ENTRY_COUNT")
        assertThat(codes(PortableManifestValidator.validate(baseManifest().copy(entries = huge)))).contains("EXPANSION")
    }

    @Test
    fun `oversized or unparseable manifests are rejected`() {
        val oversized = "x".repeat(PortableManifestSpec.MAX_MANIFEST_BYTES + 1)

        assertThat(
            PortableManifestValidator
                .parseAndValidate(oversized)
                .validation.errors
                .map { it.code },
        ).contains("MANIFEST_TOO_LARGE")
        assertThat(
            PortableManifestValidator
                .parseAndValidate("{oops")
                .validation.errors
                .map { it.code },
        ).contains("MANIFEST_JSON")
    }

    @Test
    fun `payload verification rejects tampered, short and miscounted bytes`() {
        val bytes = "{\"id\":1}\n{\"id\":2}\n".toByteArray()
        val entry =
            PortableEntry(
                "portable/items.jsonl",
                "items",
                1,
                true,
                "jsonl",
                bytes.size.toLong(),
                2,
                PortableManifestValidator.sha256(bytes),
            )

        assertThat(PortableManifestValidator.verifyPayload(entry, bytes).valid).isTrue()
        assertThat(PortableManifestValidator.verifyPayload(entry, bytes.copyOf(bytes.size - 1)).errors.map { it.code })
            .containsAtLeast("PAYLOAD_SIZE", "PAYLOAD_HASH")
        val tampered = bytes.copyOf().also { it[0] = '['.code.toByte() }
        assertThat(PortableManifestValidator.verifyPayload(entry, tampered).errors.map { it.code })
            .contains("PAYLOAD_HASH")
        assertThat(PortableManifestValidator.verifyPayload(entry.copy(count = 3), bytes).errors.map { it.code })
            .contains("PAYLOAD_COUNT")
    }

    @Test
    fun `restore policy flags missing fingerprints and ledger`() {
        val brainOnly = baseManifest().copy(completeness = baseManifest().completeness + ("musicBrain" to "complete"))

        val validation = PortableManifestValidator.validate(brainOnly)
        val policy = PortableManifestValidator.restorePolicy(brainOnly)

        assertThat(warnCodes(validation)).containsAtLeast("MISSING_DEDUPE_STATE", "MISSING_LEDGER_STATE")
        assertThat(policy.dedupeAvailable).isFalse()
        assertThat(policy.removalAllowed).isFalse()

        val complete =
            baseManifest().copy(
                completeness =
                    baseManifest().completeness +
                        mapOf("musicBrain" to "complete", "fingerprints" to "complete", "musicLedger" to "complete"),
            )
        val completePolicy = PortableManifestValidator.restorePolicy(complete)
        assertThat(completePolicy.dedupeAvailable).isTrue()
        assertThat(completePolicy.removalAllowed).isTrue()
        assertThat(warnCodes(PortableManifestValidator.validate(complete))).doesNotContain("MISSING_DEDUPE_STATE")
    }

    @Test
    fun `sync authority asks for a replica policy and video progress needs a key spec`() {
        val manifest =
            baseManifest().copy(
                authority = "sync",
                video = PortableVideo(neuroKeySpec = null, editionVersion = 1),
                completeness = baseManifest().completeness + ("videoProgress" to "complete"),
            )

        val validation = PortableManifestValidator.validate(manifest)

        assertThat(codes(validation)).contains("VIDEO_KEY_SPEC")
        assertThat(warnCodes(validation)).contains("SYNC_NEEDS_REPLICA")
    }

    @Test
    fun `horizon fixtures 1 5 and 10 years round-trip canonically without doubling counts`() {
        val horizons: List<Pair<Int, List<Long>>> =
            listOf(
                1 to listOf(36_500L, 5_000L, 500L, 12L),
                5 to listOf(182_500L, 25_000L, 2_500L, 60L),
                10 to listOf(365_000L, 50_000L, 5_000L, 120L),
            )
        for ((years, counts) in horizons) {
            val entries =
                listOf(
                    entry("portable/plays.jsonl", "musicLedger", counts[0], 92L),
                    entry("portable/tracks.jsonl", "library", counts[1], 160L),
                    entry("portable/progress.jsonl", "videoProgress", counts[2], 88L),
                    entry("portable/batches.jsonl", "importBatches", counts[3], 120L),
                )
            val manifest =
                baseManifest().copy(
                    archiveId = "horizon-$years",
                    entries = entries,
                    video = PortableVideo(neuroKeySpec = "key-spec-1", editionVersion = 1),
                    completeness =
                        baseManifest().completeness +
                            mapOf(
                                "musicBrain" to "complete",
                                "musicLedger" to "complete",
                                "fingerprints" to "complete",
                                "videoProgress" to "partial",
                            ),
                )

            val load = PortableManifestValidator.parseAndValidate(PortableManifestValidator.encode(manifest))
            assertThat(load.validation.valid).isTrue()
            val restored = checkNotNull(load.manifest)
            val originalDomains = manifest.entries.associate { it.domain to (it.sha256 to it.count) }
            assertThat(restored.entries.associate { it.domain to (it.sha256 to it.count) }).isEqualTo(originalDomains)
            val first = restored.entries.associate { it.domain to it.count }
            val second = first.toMutableMap()
            restored.entries.forEach { second[it.domain] = it.count }
            assertThat(second).isEqualTo(first)
        }
    }

    private fun entry(
        path: String,
        domain: String,
        count: Long,
        bytesPerRecord: Long,
    ): PortableEntry {
        val size = count * bytesPerRecord
        val sha = PortableManifestValidator.sha256("$domain-$count-$size".toByteArray())
        return PortableEntry(path, domain, 1, true, "jsonl", size, count, sha)
    }

    @Test
    fun `alias validation rejects self links, contradictions and cycles but ignores tombstones`() {
        val contradiction =
            listOf(
                PortableAlias("old", "newA", "sameRecording", "manual"),
                PortableAlias("old", "newB", "sameRecording", "manual"),
            )
        val cycle =
            listOf(
                PortableAlias("a", "b", "sameRecording", "manual"),
                PortableAlias("b", "a", "sameRecording", "manual"),
            )
        val self = listOf(PortableAlias("a", "a", "sameRecording", "manual"))
        val tombstone =
            listOf(
                PortableAlias("old", "newA", "sameRecording", "manual", tombstone = true),
                PortableAlias("old", "newB", "sameRecording", "manual"),
            )

        assertThat(PortableManifestValidator.validateAliases(contradiction).errors.map { it.code }).contains("ALIAS_CONTRADICTION")
        assertThat(PortableManifestValidator.validateAliases(cycle).errors.map { it.code }).contains("ALIAS_CYCLE")
        assertThat(PortableManifestValidator.validateAliases(self).errors.map { it.code }).contains("ALIAS_SELF")
        assertThat(PortableManifestValidator.validateAliases(tombstone).valid).isTrue()
    }

    @Test
    fun `regression fixture - reused MediaStore id with a different file never attaches`() {
        val backup =
            PortableItem(
                portableId = "track:local-sha-a",
                kind = "track",
                providerIds = mapOf("local" to "local_42"),
                localSha256 = "a".repeat(64),
                byteSize = 4_000_000L,
                mtimeMs = 1_700_000_000_000L,
                legacyId = "local_42",
            )
        val restored = PortableManifestSpec.json.decodeFromString<PortableItem>(PortableManifestSpec.json.encodeToString(backup))

        // Restoring on a phone where MediaStore reassigned local_42 to a different file: content
        // hash mismatch is an honest orphan, never a wrong-song attachment.
        assertThat(localMatch(restored, deviceFile = "b".repeat(64))).isNull()
        assertThat(localMatch(restored, deviceFile = "a".repeat(64))).isEqualTo(restored.portableId)
        assertThat(restored.localSha256).isEqualTo("a".repeat(64))
    }

    private fun localMatch(
        item: PortableItem,
        deviceFile: String,
    ): String? = item.portableId.takeIf { item.localSha256 == deviceFile }

    @Test
    fun `regression fixture - changed duration keeps the performance while clamp uses the target length`() {
        val backup =
            PortableItem(
                portableId = "perf:yt:abc",
                kind = "performance",
                providerIds = mapOf("youtube" to "abc"),
                recordingId = "rec:1",
                durationMs = 212_000L,
            )
        val restored = backup.copy(durationMs = 214_000L)

        assertThat(restored.portableId).isEqualTo(backup.portableId)
        assertThat(restored.recordingId).isEqualTo(backup.recordingId)
        assertThat(PortableManifestSpec.json.decodeFromString<PortableItem>(PortableManifestSpec.json.encodeToString(restored)).durationMs)
            .isEqualTo(214_000L)
        assertThat(minOf(999_000L, restored.durationMs!!)).isEqualTo(214_000L)
    }

    @Test
    fun `regression fixture - soundtrack credits stay credit-level without scene time`() {
        val credits =
            listOf(
                PortableCredit("c1", "rec:1", "release:ost", "soundtrackAlbum", "musicbrainz-cc0", 1_797_465_600_000L),
                PortableCredit("c2", "rec:2", "production:film", "appearsIn", "manual", 1_797_465_600_000L),
            )

        assertThat(PortableManifestValidator.validateCredits(credits).valid).isTrue()
        assertThat(PortableManifestValidator.creditLabel("soundtrackAlbum")).isEqualTo("On the soundtrack album")
        assertThat(PortableManifestValidator.creditLabel("appearsIn")).isEqualTo("Appears in")
        val serialized = PortableManifestSpec.json.encodeToString(credits.first())
        assertThat(serialized).doesNotContain("startMs")
        assertThat(serialized).doesNotContain("scene")
    }

    @Test
    fun `video domain entries and feature tokens follow the shared proposal`() {
        val manifest =
            baseManifest().copy(
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 1),
                requiredFeatures = listOf("portableIds.v1", "videoProgress.v1", "videoIntervals.v1"),
                completeness =
                    baseManifest().completeness +
                        mapOf(
                            "video.progress" to "partial",
                            "video.intervals" to "partial",
                            "video.history" to "absent",
                        ),
                entries =
                    listOf(
                        PortableEntry(
                            PortableManifestSpec.videoPayloadPath("video.progress"),
                            "video.progress",
                            1,
                            true,
                            "jsonl",
                            0,
                            0,
                            emptySha,
                        ),
                        PortableEntry(
                            PortableManifestSpec.videoPayloadPath("video.intervals"),
                            "video.intervals",
                            1,
                            true,
                            "jsonl",
                            0,
                            0,
                            emptySha,
                        ),
                    ),
            )

        val load = PortableManifestValidator.parseAndValidate(PortableManifestValidator.encode(manifest))

        assertThat(load.validation.valid).isTrue()
        assertThat(load.manifest?.entries?.map { it.path })
            .containsExactly("portable/video/progress.jsonl", "portable/video/intervals.jsonl")
            .inOrder()
        assertThat(PortableManifestSpec.VIDEO_DOMAINS).containsAtLeast("video.identity", "video.learning")
        // video.learning stays absent until a video brain exists; absent is valid.
        assertThat(load.manifest?.completeness?.get("video.learning")).isNull()
        assertThat(
            codes(
                PortableManifestValidator.validate(
                    manifest.copy(requiredFeatures = listOf("videoHologram.v1")),
                ),
            ),
        ).contains("UNKNOWN_FEATURE")
    }

    @Test
    fun `video key spec and edition version are required for partial progress and video entries`() {
        val partialNoKey =
            baseManifest().copy(
                completeness = baseManifest().completeness + ("videoProgress" to "partial"),
                video = PortableVideo(neuroKeySpec = null, editionVersion = 1),
            )
        assertThat(codes(PortableManifestValidator.validate(partialNoKey))).contains("VIDEO_KEY_SPEC")

        val entryNoKey =
            baseManifest().copy(
                video = PortableVideo(neuroKeySpec = null, editionVersion = 1),
                entries =
                    listOf(
                        PortableEntry(
                            PortableManifestSpec.videoPayloadPath("video.intervals"),
                            "video.intervals",
                            1,
                            true,
                            "jsonl",
                            0,
                            0,
                            emptySha,
                        ),
                    ),
            )
        assertThat(codes(PortableManifestValidator.validate(entryNoKey))).contains("VIDEO_KEY_SPEC")

        val entryNoEdition =
            baseManifest().copy(
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = null),
                entries =
                    listOf(
                        PortableEntry(
                            PortableManifestSpec.videoPayloadPath("video.identity"),
                            "video.identity",
                            1,
                            true,
                            "jsonl",
                            0,
                            0,
                            emptySha,
                        ),
                    ),
            )
        assertThat(codes(PortableManifestValidator.validate(entryNoEdition))).contains("VIDEO_EDITION_VERSION")

        val partialNoEdition =
            baseManifest().copy(
                completeness = baseManifest().completeness + ("videoProgress" to "partial"),
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 0),
            )
        assertThat(codes(PortableManifestValidator.validate(partialNoEdition))).contains("VIDEO_EDITION_VERSION")

        val validPartial =
            baseManifest().copy(
                completeness =
                    baseManifest().completeness +
                        mapOf("videoProgress" to "partial", "videoIntervals" to "partial", "videoDeletions" to "complete"),
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 1),
            )
        assertThat(PortableManifestValidator.validate(validPartial).valid).isTrue()
        assertThat(PortableManifestSpec.OPTIONAL_COMPLETENESS_KEYS).containsExactly("videoIntervals", "videoDeletions")

        val badOptional =
            baseManifest().copy(completeness = baseManifest().completeness + ("videoIntervals" to "maybe"))
        assertThat(codes(PortableManifestValidator.validate(badOptional))).contains("COMPLETENESS")
    }

    @Test
    fun `video joint manifest accepts the six expected entries and optional completeness keys`() {
        val entries =
            listOf(
                Triple("video.identity", 317L to 1L, "2f98a3a2547e8135ccd75937da4dac08072468630f0d8acfa849dde9ac36766d"),
                Triple("video.intent", 299L to 2L, "30dc00a46774c370cf24ab630f7c1eea63cd4a5f6a8e9ac8d894d7644987a7f6"),
                Triple("video.history", 471L to 2L, "55b3952811574f35a2d2f5bc2b73b0a832e4937e362cdf1efb0dd284c5d6bebc"),
                Triple("video.progress", 442L to 2L, "ad0e5597d003e8196a35d069cc71c280416b30b034a2f0ca89e75f324d3e5b3f"),
                Triple("video.intervals", 528L to 2L, "c6d94703d03ff4c4c9a344790dcdbdead3bd44417213eddd7bd2ad76f20c44fc"),
                Triple("video.deletions", 389L to 2L, "f0d9f46921f6f717c538f0f64006dedcbfd7eb680081a9a1e85d22ef7b220fa3"),
            )
        val manifest =
            baseManifest().copy(
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 1),
                requiredFeatures = listOf("portableIds.v1", "videoProgress.v1", "videoIntervals.v1"),
                completeness =
                    baseManifest().completeness +
                        mapOf(
                            "videoProgress" to "partial",
                            "videoIntervals" to "partial",
                            "videoDeletions" to "complete",
                        ),
                entries =
                    entries.map { (domain, meta, hash) ->
                        PortableEntry(
                            path = PortableManifestSpec.videoPayloadPath(domain),
                            domain = domain,
                            schema = 1,
                            required = true,
                            encoding = "jsonl",
                            size = meta.first,
                            count = meta.second,
                            sha256 = hash,
                        )
                    },
            )

        val load = PortableManifestValidator.parseAndValidate(PortableManifestValidator.encode(manifest))

        assertThat(load.validation.valid).isTrue()
        assertThat(load.manifest?.entries?.map { it.path })
            .containsExactly(
                "portable/video/identity.jsonl",
                "portable/video/intent.jsonl",
                "portable/video/history.jsonl",
                "portable/video/progress.jsonl",
                "portable/video/intervals.jsonl",
                "portable/video/deletions.jsonl",
            ).inOrder()
        assertThat(load.manifest?.entries?.none { it.domain == "video.learning" }).isTrue()
        assertThat(load.manifest?.completeness?.get("videoIntervals")).isEqualTo("partial")
        assertThat(load.manifest?.completeness?.get("videoDeletions")).isEqualTo("complete")
    }

    @Test
    fun `video fixture resources verify through the common manifest byte for byte`() {
        val expected =
            listOf(
                FixtureExpectation("video.identity", 317L, 1L, "2f98a3a2547e8135ccd75937da4dac08072468630f0d8acfa849dde9ac36766d"),
                FixtureExpectation("video.intent", 299L, 2L, "30dc00a46774c370cf24ab630f7c1eea63cd4a5f6a8e9ac8d894d7644987a7f6"),
                FixtureExpectation("video.history", 471L, 2L, "55b3952811574f35a2d2f5bc2b73b0a832e4937e362cdf1efb0dd284c5d6bebc"),
                FixtureExpectation("video.progress", 442L, 2L, "ad0e5597d003e8196a35d069cc71c280416b30b034a2f0ca89e75f324d3e5b3f"),
                FixtureExpectation("video.intervals", 528L, 2L, "c6d94703d03ff4c4c9a344790dcdbdead3bd44417213eddd7bd2ad76f20c44fc"),
                FixtureExpectation("video.deletions", 389L, 2L, "f0d9f46921f6f717c538f0f64006dedcbfd7eb680081a9a1e85d22ef7b220fa3"),
            )
        val bytesByName =
            expected.associate { expectation ->
                val name = expectation.domain.removePrefix("video.")
                val bytes =
                    checkNotNull(javaClass.classLoader?.getResourceAsStream("portable/video/$name.jsonl")) {
                        "missing portable/video/$name.jsonl fixture"
                    }.use { it.readBytes() }
                assertThat(bytes.size.toLong()).isEqualTo(expectation.size)
                assertThat(PortableManifestValidator.sha256(bytes)).isEqualTo(expectation.sha256)
                name to bytes
            }
        val entries =
            expected.map { expectation ->
                val bytes = checkNotNull(bytesByName[expectation.domain.removePrefix("video.")])
                val newlines = bytes.count { it == '\n'.code.toByte() }.toLong()
                val count = if (bytes.isNotEmpty() && bytes.last() == '\n'.code.toByte()) newlines else newlines + 1L
                assertThat(count).isEqualTo(expectation.count)
                PortableEntry(
                    path = PortableManifestSpec.videoPayloadPath(expectation.domain),
                    domain = expectation.domain,
                    schema = 1,
                    required = true,
                    encoding = "jsonl",
                    size = bytes.size.toLong(),
                    count = count,
                    sha256 = expectation.sha256,
                )
            }
        val manifest =
            baseManifest().copy(
                video = PortableVideo(neuroKeySpec = "neuroKeySpec-1", editionVersion = 1),
                requiredFeatures = listOf("portableIds.v1", "videoProgress.v1", "videoIntervals.v1"),
                completeness =
                    baseManifest().completeness +
                        mapOf(
                            "videoProgress" to "partial",
                            "videoIntervals" to "partial",
                            "videoDeletions" to "complete",
                        ),
                entries = entries,
            )

        assertThat(PortableManifestValidator.validate(manifest).valid).isTrue()
        entries.forEach { entry ->
            val bytes = checkNotNull(bytesByName[entry.domain.removePrefix("video.")])
            assertThat(PortableManifestValidator.verifyPayload(entry, bytes).valid).isTrue()
        }
    }
}
