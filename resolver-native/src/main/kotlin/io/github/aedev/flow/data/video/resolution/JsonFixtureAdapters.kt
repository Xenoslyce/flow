package io.github.aedev.flow.data.video.resolution

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal object JsonFixtureParser {
    private fun JsonObject.stringValue(name: String): String? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        if (primitive is JsonNull || !primitive.isString) return null
        return primitive.content
    }

    private fun JsonObject.hasNonNull(name: String): Boolean = containsKey(name) && this[name] !is JsonNull

    private fun JsonObject.longValue(name: String): Long? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return primitive.content.toLongOrNull()
    }

    private fun JsonObject.intValue(name: String): Int? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return primitive.content.toIntOrNull()
    }

    private fun JsonObject.boolValue(name: String): Boolean? {
        val primitive = this[name] as? JsonPrimitive ?: return null
        if (primitive is JsonNull || primitive.isString) return null
        return when (primitive.content) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    fun parseProposal(
        version: String,
        ticket: Ticket,
        document: FixtureDocument,
        budget: RequestBudget,
        mediaRegistry: OwnedMediaRegistry,
        evidence: Evidence,
    ): ProviderProposal {
        if (document.utf8Bytes > budget.maxMetadataBytes) return ProviderProposal.stop(version, ticket, Reason.BUDGET)
        val data =
            (
                try {
                    Json.parseToJsonElement(document.text) as? JsonObject
                } catch (_: Exception) {
                    null
                }
            ) ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)

        val schema = data.intValue("schema") ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
        if (schema != 1) return ProviderProposal.stop(version, ticket, Reason.UNKNOWN_SCHEMA)
        val edition =
            when {
                !data.hasNonNull("edition") -> return ProviderProposal.stop(version, ticket, Reason.MISSING_EDITION)
                else -> data.stringValue("edition") ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
            }
        if (edition.isBlank()) return ProviderProposal.stop(version, ticket, Reason.MISSING_EDITION)
        val episode = data.stringValue("episode")
        val audio = data.stringValue("audioEdition")
        val language = data.stringValue("language")
        val subtitleLanguage = data.stringValue("subtitleLanguage")
        val media = data.stringValue("media")
        val mime = data.stringValue("mime")
        if (episode.isNullOrBlank() || audio.isNullOrBlank() || language.isNullOrBlank() ||
            subtitleLanguage.isNullOrBlank() || media.isNullOrBlank() || mime.isNullOrBlank()
        ) {
            return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
        }
        val authorized =
            data.boolValue("authorized")
                ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
        val capsArray =
            data["capabilities"] as? JsonArray
                ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
        val capabilities = LinkedHashSet<Capability>()
        for (element in capsArray) {
            val text =
                (element as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
                    ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
            val capability =
                Capability.entries.firstOrNull { it.name == text }
                    ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
            capabilities.add(capability)
        }
        val expires =
            if (data.hasNonNull("expiresElapsedExclusiveMs")) {
                val value =
                    data.longValue("expiresElapsedExclusiveMs")
                        ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
                if (value < 0) return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
                value
            } else {
                null
            }
        val eventEnd =
            if (data.hasNonNull("eventEndExclusiveUtcMs")) {
                val value =
                    data.longValue("eventEndExclusiveUtcMs")
                        ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
                if (value < 0) return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
                value
            } else {
                null
            }
        val drm =
            if (data.hasNonNull("drm")) {
                data.stringValue("drm") ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
            } else {
                null
            }
        val subtitleUris = ArrayList<String>()
        if (data.hasNonNull("subtitleUris")) {
            val subs =
                data["subtitleUris"] as? JsonArray
                    ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
            for (element in subs) {
                val uri =
                    (element as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
                        ?: return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
                if (!mediaRegistry.approved(uri)) return ProviderProposal.stop(version, ticket, Reason.UNSUPPORTED)
                subtitleUris.add(uri)
            }
        }
        val asset =
            mediaRegistry.asset(media)
                ?: return ProviderProposal.stop(version, ticket, Reason.UNSUPPORTED)
        if (asset.mime != mime) return ProviderProposal.stop(version, ticket, Reason.MALFORMED)
        val cutDurationMs = data.longValue("cutDurationMs") ?: 0L
        val candidate =
            Candidate(
                workId = ticket.workId,
                episodeId = episode,
                editionId = edition,
                audioEdition = audio,
                subtitleLanguage = subtitleLanguage,
                language = language,
                mediaUri = media,
                mime = mime,
                capabilities = capabilities,
                authorized = authorized,
                expiresElapsedExclusiveMs = expires,
                eventEndExclusiveUtcMs = eventEnd,
                drm = drm,
                subtitleUris = subtitleUris,
                cutDurationMs = cutDurationMs,
            )
        return ProviderProposal.candidate(version, ticket, candidate, evidence)
    }

    fun callbackTokens(document: FixtureDocument): List<String> {
        val data =
            (
                try {
                    Json.parseToJsonElement(document.text) as? JsonObject
                } catch (_: Exception) {
                    null
                }
            ) ?: return emptyList()
        val deliveries = data["deliveries"] as? JsonArray ?: return emptyList()
        val tokens = ArrayList<String>()
        for (element in deliveries) {
            val item = element as? JsonObject ?: return emptyList()
            val token = item.stringValue("token") ?: return emptyList()
            tokens.add(token)
        }
        return tokens
    }
}

class ProviderJsonAdapter : ProviderAdapter {
    override val version: String = "provider-json-v1"

    override suspend fun propose(
        request: Ticket,
        budget: RequestBudget,
        document: FixtureDocument,
        mediaRegistry: OwnedMediaRegistry,
    ): ProviderProposal = JsonFixtureParser.parseProposal(version, request, document, budget, mediaRegistry, Evidence.PROVIDER_API)
}

class MockCallbackAdapter : ProviderAdapter {
    override val version: String = "mock-callback-v1"

    override suspend fun propose(
        request: Ticket,
        budget: RequestBudget,
        document: FixtureDocument,
        mediaRegistry: OwnedMediaRegistry,
    ): ProviderProposal = JsonFixtureParser.parseProposal(version, request, document, budget, mediaRegistry, Evidence.PROVIDER_HANDOFF)

    fun deliveryTokens(document: FixtureDocument): List<String> = JsonFixtureParser.callbackTokens(document)
}

class ProviderRegistry(
    private val adapters: Map<String, ProviderAdapter>,
) {
    fun adapterFor(providerId: String): ProviderAdapter? = adapters[providerId]

    fun providerIds(): Set<String> = adapters.keys

    companion object {
        @JvmStatic
        fun fixtureDefault(): ProviderRegistry =
            ProviderRegistry(
                mapOf(
                    "A" to StaticHtmlAdapter(),
                    "B" to ProviderJsonAdapter(),
                    "C" to MockCallbackAdapter(),
                ),
            )
    }
}
