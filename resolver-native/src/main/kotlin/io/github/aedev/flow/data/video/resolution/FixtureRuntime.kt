package io.github.aedev.flow.data.video.resolution

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

interface FixtureSource {
    fun readText(relativePath: String): String
}

data class ResolverClock(
    val nowElapsedMs: Long,
    val nowUtcMs: Long,
)

data class CallbackSpec(
    val mode: String,
    val tokens: List<String>,
)

data class FixtureCase(
    val caseId: String,
    val workKey: String,
    val provider: String,
    val docPath: String,
    val method: String,
    val season: Int,
    val episode: Int,
    val ticket: Ticket,
    val clock: ResolverClock,
    val callback: CallbackSpec?,
)

data class FixtureTruthRow(
    val caseId: String,
    val workKey: String,
    val provider: String,
    val season: Int,
    val episode: Int,
    val method: String,
    val result: String,
    val fallback: String,
    val needsSession: Boolean,
    val expectedAsset: String?,
    val editionId: String,
    val audioEdition: String,
    val language: String,
    val reason: String,
)

data class FixtureCaseOutcome(
    val caseId: String,
    val workKey: String,
    val provider: String,
    val method: String,
    val result: String,
    val fallback: String,
    val reason: String,
    val needsSession: Boolean,
    val observedEditionId: String?,
    val observedAudioEdition: String?,
    val observedLanguage: String?,
    val asset: String?,
)

data class FixtureStudyResult(
    val order: String,
    val casesRun: Int,
    val truthRows: Int,
    val matched: Int,
    val mismatches: List<String>,
    val candidateAssets: Int,
    val outcomes: Map<String, FixtureCaseOutcome>,
)

private object FixtureJson {
    fun str(
        obj: JsonObject,
        key: String,
    ): String? {
        val p = obj[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || !p.isString) return null
        return p.content
    }

    fun int(
        obj: JsonObject,
        key: String,
    ): Int? {
        val p = obj[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        return p.content.toIntOrNull()
    }

    fun long(
        obj: JsonObject,
        key: String,
    ): Long? {
        val p = obj[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        return p.content.toLongOrNull()
    }

    fun bool(
        obj: JsonObject,
        key: String,
    ): Boolean? {
        val p = obj[key] as? JsonPrimitive ?: return null
        if (p is JsonNull || p.isString) return null
        return when (p.content) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }
}

class FixtureRuntime(
    private val mediaRegistry: OwnedMediaRegistry = OwnedMediaRegistry.ownedFixtures(),
    private val providerRegistry: ProviderRegistry = ProviderRegistry.fixtureDefault(),
    private val budget: RequestBudget = RequestBudget.labDefault(),
) {
    fun runSynchronously(
        testCase: FixtureCase,
        document: FixtureDocument,
    ): FixtureCaseOutcome = runBlocking { run(testCase, document) }

    suspend fun run(
        testCase: FixtureCase,
        document: FixtureDocument,
    ): FixtureCaseOutcome {
        val owner = ResolutionOwner(mediaRegistry)
        owner.begin(testCase.ticket, testCase.clock.nowElapsedMs, testCase.clock.nowUtcMs)
        val adapter =
            providerRegistry.adapterFor(testCase.ticket.providerId)
                ?: error("no adapter for provider")
        val proposal = adapter.propose(testCase.ticket, budget, document, mediaRegistry)
        var specialReason: String? = null
        val result: ResolutionResult
        val callback = testCase.callback
        if (callback != null) {
            if (adapter !is MockCallbackAdapter) error("callback fixture without callback adapter")
            val docTokens = adapter.deliveryTokens(document)
            check(docTokens == callback.tokens) { "callback token mismatch" }
            when (callback.mode) {
                "delayed" -> {
                    check(callback.tokens.size == 2) { "delayed requires two tokens" }
                    owner.offerPendingCallback(callback.tokens[0])
                    owner.offerPendingCallback(callback.tokens[1])
                    val oldResult =
                        owner.deliverCallback(
                            callback.tokens[0],
                            proposal,
                            testCase.clock.nowElapsedMs,
                            testCase.clock.nowUtcMs,
                        )
                    val newResult =
                        owner.deliverCallback(
                            callback.tokens[1],
                            proposal,
                            testCase.clock.nowElapsedMs,
                            testCase.clock.nowUtcMs,
                        )
                    if (oldResult is ResolutionResult.Stop && oldResult.reason == Reason.STALE &&
                        newResult is ResolutionResult.Ready
                    ) {
                        specialReason = "DELAYED_OLD_REJECTED"
                    }
                    result = newResult
                }

                "duplicate" -> {
                    check(callback.tokens.size == 1) { "duplicate requires one token" }
                    owner.offerPendingCallback(callback.tokens[0])
                    val first =
                        owner.deliverCallback(
                            callback.tokens[0],
                            proposal,
                            testCase.clock.nowElapsedMs,
                            testCase.clock.nowUtcMs,
                        )
                    val second =
                        owner.deliverCallback(
                            callback.tokens[0],
                            proposal,
                            testCase.clock.nowElapsedMs,
                            testCase.clock.nowUtcMs,
                        )
                    if (first is ResolutionResult.Ready && second is ResolutionResult.Stop &&
                        second.reason == Reason.STALE
                    ) {
                        specialReason = "DUPLICATE_CALLBACK_IGNORED"
                    }
                    result = first
                }

                else -> {
                    check(callback.tokens.isNotEmpty()) { "callback token missing" }
                    owner.offerPendingCallback(callback.tokens[0])
                    result =
                        owner.deliverCallback(
                            callback.tokens[0],
                            proposal,
                            testCase.clock.nowElapsedMs,
                            testCase.clock.nowUtcMs,
                        )
                }
            }
        } else {
            result = owner.admit(proposal, testCase.clock.nowElapsedMs, testCase.clock.nowUtcMs)
        }
        return mapOutcome(testCase, owner, proposal, result, specialReason)
    }

    private fun mapOutcome(
        testCase: FixtureCase,
        owner: ResolutionOwner,
        proposal: ProviderProposal,
        result: ResolutionResult,
        specialReason: String?,
    ): FixtureCaseOutcome {
        val provider = testCase.provider
        val outcomeResult: String
        val fallback: String
        val reason: String
        var observedEdition: String? = null
        var observedAudio: String? = null
        var observedLanguage: String? = null
        var asset: String? = null
        when (result) {
            is ResolutionResult.Ready -> {
                val resolution = result.resolution
                outcomeResult = "candidate"
                fallback = "none"
                reason = specialReason ?: "OK"
                val candidate = proposal.candidate
                observedEdition = candidate?.editionId ?: testCase.ticket.editionId
                observedAudio = candidate?.audioEdition ?: testCase.ticket.audioEdition
                observedLanguage = candidate?.language ?: testCase.ticket.subtitleLanguage
                val bound =
                    owner.grants.resolve(
                        resolution.mediaHandle,
                        testCase.ticket.profileEpoch,
                        testCase.ticket.requestId,
                        testCase.ticket.playbackId,
                        testCase.ticket.providerId,
                    ) ?: error("issued handle did not resolve")
                asset = mediaRegistry.asset(bound.mediaRef)?.relativeFile
                    ?: bound.mediaRef.removePrefix("https://fixture.invalid/")
            }

            is ResolutionResult.Interaction -> {
                outcomeResult = "interaction"
                fallback = "none"
                reason = "LISTING_ONLY"
                check(result.action.actionKind == "interaction") { "unexpected interaction action" }
            }

            is ResolutionResult.Choose -> {
                outcomeResult = "unavailable"
                fallback = "none"
                reason = "UNSUPPORTED"
            }

            is ResolutionResult.Stop -> {
                when (result.reason) {
                    Reason.CHALLENGE -> {
                        outcomeResult = "challenge"
                        fallback = "none"
                        reason = "CHALLENGE"
                    }

                    Reason.REVOKED -> {
                        outcomeResult = "restricted"
                        fallback = "none"
                        reason = "REVOKED"
                    }

                    Reason.UNSUPPORTED_DRM -> {
                        outcomeResult = "restricted"
                        fallback = "none"
                        reason = "UNSUPPORTED_DRM"
                    }

                    Reason.UNSUPPORTED -> {
                        outcomeResult = "unavailable"
                        fallback = "unsupported"
                        reason = "UNSUPPORTED"
                    }

                    Reason.EXPIRED -> {
                        outcomeResult = "unavailable"
                        fallback = "expired"
                        val end =
                            effectiveEventEndExclusiveUtcMs(
                                testCase.ticket.eventEndExclusiveUtcMs,
                                proposal.candidate?.eventEndExclusiveUtcMs,
                            )
                        reason =
                            if (end != null && testCase.clock.nowUtcMs >= end) {
                                "EVENT_ENDED_EXCLUSIVE"
                            } else {
                                "GRANT_EXPIRED"
                            }
                    }

                    else -> {
                        outcomeResult = "unavailable"
                        fallback = "none"
                        reason = result.reason.name
                    }
                }
            }
        }
        val needsSession =
            provider == "C" ||
                outcomeResult == "interaction" ||
                outcomeResult == "challenge" ||
                outcomeResult == "restricted"
        return FixtureCaseOutcome(
            caseId = testCase.caseId,
            workKey = testCase.workKey,
            provider = provider,
            method = testCase.method,
            result = outcomeResult,
            fallback = fallback,
            reason = reason,
            needsSession = needsSession,
            observedEditionId = observedEdition,
            observedAudioEdition = observedAudio,
            observedLanguage = observedLanguage,
            asset = asset,
        )
    }
}

object FixtureStudy {
    @JvmStatic
    fun loadCases(source: FixtureSource): List<FixtureCase> {
        val root = Json.parseToJsonElement(source.readText("cases.json")) as JsonObject
        val cases = root["cases"] as? JsonArray ?: error("cases array missing")
        return cases.map { element ->
            val obj = element as JsonObject
            val ticketObj = obj["ticket"] as JsonObject
            val clockObj = obj["clock"] as JsonObject
            val profile = FixtureJson.str(ticketObj, "profile") ?: error("profile")
            val eventEnd =
                if (ticketObj.containsKey("eventEndExclusiveUtcMs") && ticketObj["eventEndExclusiveUtcMs"] !is JsonNull) {
                    FixtureJson.long(ticketObj, "eventEndExclusiveUtcMs") ?: error("eventEndExclusiveUtcMs")
                } else {
                    null
                }
            val ticket =
                Ticket(
                    profileEpoch = if (profile == "phone") 1L else 2L,
                    sourceGeneration = FixtureJson.long(ticketObj, "generation") ?: error("generation"),
                    requestId = FixtureJson.str(ticketObj, "requestId") ?: error("requestId"),
                    occurrenceId = FixtureJson.str(ticketObj, "occurrenceId") ?: error("occurrenceId"),
                    playbackId = FixtureJson.str(ticketObj, "playbackId") ?: error("playbackId"),
                    providerId = FixtureJson.str(ticketObj, "providerId") ?: error("providerId"),
                    workId = FixtureJson.str(ticketObj, "workId") ?: error("workId"),
                    episodeId = FixtureJson.str(ticketObj, "episodeId"),
                    editionId = FixtureJson.str(ticketObj, "editionId") ?: error("editionId"),
                    audioEdition = FixtureJson.str(ticketObj, "audioEdition") ?: error("audioEdition"),
                    subtitleLanguage = FixtureJson.str(ticketObj, "subtitleLanguage") ?: error("subtitleLanguage"),
                    eventEndExclusiveUtcMs = eventEnd,
                )
            val callbackObj = obj["callback"] as? JsonObject
            val callback =
                if (callbackObj != null) {
                    val tokens =
                        (callbackObj["tokens"] as? JsonArray)?.map { item ->
                            (item as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
                                ?: error("callback token")
                        } ?: error("callback tokens")
                    CallbackSpec(FixtureJson.str(callbackObj, "mode") ?: error("callback mode"), tokens)
                } else {
                    null
                }
            FixtureCase(
                caseId = FixtureJson.str(obj, "case") ?: error("case id"),
                workKey = FixtureJson.str(obj, "workKey") ?: error("workKey"),
                provider = FixtureJson.str(obj, "provider") ?: error("provider"),
                docPath = FixtureJson.str(obj, "doc") ?: error("doc"),
                method = FixtureJson.str(obj, "method") ?: error("method"),
                season = FixtureJson.int(obj, "season") ?: error("season"),
                episode = FixtureJson.int(obj, "episode") ?: error("episode"),
                ticket = ticket,
                clock =
                    ResolverClock(
                        FixtureJson.long(clockObj, "nowElapsedMs") ?: error("nowElapsedMs"),
                        FixtureJson.long(clockObj, "nowUtcMs") ?: error("nowUtcMs"),
                    ),
                callback = callback,
            )
        }
    }

    @JvmStatic
    fun loadTruth(source: FixtureSource): List<FixtureTruthRow> {
        val root = Json.parseToJsonElement(source.readText("truth.json")) as JsonObject
        val rows = root["cases"] as? JsonArray ?: error("truth cases missing")
        return rows.map { element ->
            val obj = element as JsonObject
            FixtureTruthRow(
                caseId = FixtureJson.str(obj, "case") ?: error("truth case"),
                workKey = FixtureJson.str(obj, "workKey") ?: error("truth workKey"),
                provider = FixtureJson.str(obj, "provider") ?: error("truth provider"),
                season = FixtureJson.int(obj, "season") ?: error("truth season"),
                episode = FixtureJson.int(obj, "episode") ?: error("truth episode"),
                method = FixtureJson.str(obj, "method") ?: error("truth method"),
                result = FixtureJson.str(obj, "result") ?: error("truth result"),
                fallback = FixtureJson.str(obj, "fallback") ?: error("truth fallback"),
                needsSession = FixtureJson.bool(obj, "needsSession") ?: error("truth needsSession"),
                expectedAsset = FixtureJson.str(obj, "expectedAsset"),
                editionId = FixtureJson.str(obj, "editionId") ?: error("truth editionId"),
                audioEdition = FixtureJson.str(obj, "audioEdition") ?: error("truth audioEdition"),
                language = FixtureJson.str(obj, "language") ?: error("truth language"),
                reason = FixtureJson.str(obj, "reason") ?: error("truth reason"),
            )
        }
    }

    @JvmStatic
    @JvmOverloads
    fun runStudy(
        source: FixtureSource,
        order: String = "forward",
        checkTruth: Boolean = true,
        runtime: FixtureRuntime = FixtureRuntime(),
    ): FixtureStudyResult {
        require(order == "forward" || order == "reverse") { "order must be forward or reverse" }
        val cases = loadCases(source)
        val execution = if (order == "reverse") cases.reversed() else cases
        val outcomes = LinkedHashMap<String, FixtureCaseOutcome>()
        for (testCase in execution) {
            val document = FixtureDocument(testCase.docPath, source.readText(testCase.docPath))
            outcomes[testCase.caseId] = runtime.runSynchronously(testCase, document)
        }
        val truth = if (checkTruth) loadTruth(source) else emptyList()
        val caseById = cases.associateBy { it.caseId }
        val mismatches = ArrayList<String>()
        var matched = 0
        for (expected in truth) {
            val actual = outcomes[expected.caseId]
            if (actual == null) {
                mismatches.add("${expected.caseId} missing actual")
                continue
            }
            val diff = compareTruth(expected, actual, caseById[expected.caseId]!!)
            if (diff.isEmpty()) matched++ else mismatches.add("${expected.caseId} $diff")
        }
        val candidateAssets = outcomes.values.count { it.asset != null }
        return FixtureStudyResult(
            order = order,
            casesRun = cases.size,
            truthRows = truth.size,
            matched = matched,
            mismatches = mismatches,
            candidateAssets = candidateAssets,
            outcomes = outcomes,
        )
    }

    private fun compareTruth(
        expected: FixtureTruthRow,
        actual: FixtureCaseOutcome,
        case: FixtureCase,
    ): List<String> {
        val diff = ArrayList<String>()

        fun eq(
            name: String,
            want: Any?,
            got: Any?,
        ) {
            if (want != got) diff.add("$name expected=$want actual=$got")
        }
        eq("workKey", expected.workKey, actual.workKey)
        eq("provider", expected.provider, actual.provider)
        eq("season", expected.season, case.season)
        eq("episode", expected.episode, case.episode)
        eq("method", expected.method, actual.method)
        eq("result", expected.result, actual.result)
        eq("fallback", expected.fallback, actual.fallback)
        eq("needsSession", expected.needsSession, actual.needsSession)
        eq("reason", expected.reason, actual.reason)
        eq("asset", expected.expectedAsset, actual.asset)
        if (expected.result == "candidate") {
            eq("editionId", expected.editionId, actual.observedEditionId)
            eq("audioEdition", expected.audioEdition, actual.observedAudioEdition)
            eq("language", expected.language, actual.observedLanguage)
        }
        return diff
    }
}
