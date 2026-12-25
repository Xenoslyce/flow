package io.github.aedev.flow.data.video.resolution

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverCoreTest {
    private val registry = OwnedMediaRegistry.ownedFixtures()
    private val html = StaticHtmlAdapter()
    private val json = ProviderJsonAdapter()
    private val callback = MockCallbackAdapter()
    private val budget = RequestBudget.labDefault()

    private fun ticket(
        profile: String = "profile-a",
        generation: Long = 7,
        request: String = "req-1",
        occurrence: String = "occ-1",
        playback: String = "play-1",
        provider: String = "A",
        episode: String? = "ep-01",
        edition: String = "cut-a",
        audio: String = "ja",
        subtitle: String = "en",
        eventEnd: Long? = null,
    ) = Ticket(
        profileEpoch = if (profile == "profile-a") 1L else 2L,
        sourceGeneration = generation,
        requestId = request,
        occurrenceId = occurrence,
        playbackId = playback,
        providerId = provider,
        workId = "work-00",
        episodeId = episode,
        editionId = edition,
        audioEdition = audio,
        subtitleLanguage = subtitle,
        eventEndExclusiveUtcMs = eventEnd,
    )

    private fun htmlDoc(
        attrs: String = "data-episode=\"ep-01\" data-edition=\"cut-a\" data-audio=\"ja\" data-subtitle=\"en\"",
        src: String = "/media/master.m3u8",
        mime: String = "application/x-mpegURL",
    ) = FixtureDocument(
        "docs/test.html",
        "<!doctype html><html><body><video $attrs><source src=\"$src\" type=\"$mime\"></video></body></html>",
    )

    private fun validJson() =
        FixtureDocument(
            "docs/test.json",
            "{\"schema\":1,\"episode\":\"ep-01\",\"edition\":\"cut-a\",\"audioEdition\":\"ja\",\"language\":\"en\"," +
                "\"subtitleLanguage\":\"en\",\"media\":\"https://fixture.invalid/media/manifest.mpd\"," +
                "\"mime\":\"application/dash+xml\",\"capabilities\":[\"PLAY\",\"SEEK\"],\"authorized\":true," +
                "\"expiresElapsedExclusiveMs\":60000}",
        )

    private fun callbackDoc(
        authorized: Boolean = true,
        edition: String = "cut-a",
        audio: String = "ja",
        token: String = "tok-c",
        expires: Long? = 60000L,
        drm: String? = null,
    ) = FixtureDocument(
        "docs/cb.json",
        "{\"schema\":1,\"episode\":\"ep-01\",\"edition\":\"$edition\",\"audioEdition\":\"$audio\"," +
            "\"language\":\"en\",\"subtitleLanguage\":\"en\",\"media\":\"https://fixture.invalid/media/clip.mp4\"," +
            "\"mime\":\"video/mp4\",\"capabilities\":[\"PLAY\",\"SEEK\"],\"authorized\":$authorized," +
            "\"expiresElapsedExclusiveMs\":${expires ?: "null"},\"drm\":${drm?.let { "\"$it\"" } ?: "null"}," +
            "\"deliveries\":[{\"token\":\"$token\",\"delayRank\":1}]}",
    )

    private fun propose(
        adapter: ProviderAdapter,
        ticket: Ticket,
        doc: FixtureDocument,
    ): ProviderProposal = runBlocking { adapter.propose(ticket, budget, doc, registry) }

    private fun andWith(
        proposal: ProviderProposal,
        evidence: Evidence,
    ): ProviderProposal = ProviderProposal.candidate(proposal.adapterVersion, proposal.ticket, proposal.candidate!!, evidence)

    private fun Reason.assertStop(result: ResolutionResult) {
        assertTrue(result is ResolutionResult.Stop)
        assertEquals(this, (result as ResolutionResult.Stop).reason)
    }

    @Test
    fun happyPathsAndHandles() {
        val owner = ResolutionOwner(registry)
        val t0 = ticket()
        owner.begin(t0, 100, 1_800_000_000_000L)
        val result = owner.admit(propose(html, t0, htmlDoc()), 100, 1_800_000_000_000L)
        assertTrue(result is ResolutionResult.Ready)
        val resolution = (result as ResolutionResult.Ready).resolution
        assertEquals("application/x-mpegURL", resolution.mime)
        assertEquals(Evidence.VERIFIED_PAGE, resolution.evidence)
        assertTrue(resolution.capabilities.containsAll(setOf(Capability.PLAY, Capability.SEEK)))
        assertFalse(resolution.toString().contains("fixture.invalid"))
        assertFalse(resolution.toString().contains(resolution.mediaHandle))
        assertEquals(1L, owner.acceptedCount())
        assertTrue(owner.isAccepted("req-1"))
        assertTrue(owner.admit(propose(html, t0, htmlDoc()), 100, 1_800_000_000_000L) is ResolutionResult.Stop)
        assertEquals(1L, owner.acceptedCount())

        val tJson = ticket(generation = 8, request = "req-2", provider = "B")
        owner.begin(tJson, 100, 1_800_000_000_000L)
        val jsonResult = owner.admit(propose(json, tJson, validJson()), 100, 1_800_000_000_000L)
        assertTrue(jsonResult is ResolutionResult.Ready)
        assertEquals("application/dash+xml", (jsonResult as ResolutionResult.Ready).resolution.mime)
        assertEquals(Evidence.PROVIDER_API, jsonResult.resolution.evidence)

        val tCb = ticket(generation = 9, request = "req-3", provider = "C")
        owner.begin(tCb, 100, 1_800_000_000_000L)
        val cbDoc = callbackDoc()
        val cbProposal = propose(callback, tCb, cbDoc)
        assertEquals(listOf("tok-c"), callback.deliveryTokens(cbDoc))
        owner.offerPendingCallback("tok-c")
        val cbResult = owner.deliverCallback("tok-c", cbProposal, 100, 1_800_000_000_000L)
        assertTrue(cbResult is ResolutionResult.Ready)
        assertEquals(Evidence.PROVIDER_HANDOFF, (cbResult as ResolutionResult.Ready).resolution.evidence)
        assertTrue(owner.deliverCallback("tok-c", cbProposal, 100, 1_800_000_000_000L) is ResolutionResult.Stop)
        assertEquals(3L, owner.acceptedCount())
        assertNull(cbProposal.candidate?.drm)
    }

    @Test
    fun grantsBindToProfileRequestPlaybackProviderAndRevoke() {
        val owner = ResolutionOwner(registry)
        val t0 = ticket()
        owner.begin(t0, 100, 1_800_000_000_000L)
        val resolution = (owner.admit(propose(html, t0, htmlDoc()), 100, 1_800_000_000_000L) as ResolutionResult.Ready).resolution
        val handle = resolution.mediaHandle
        assertNull(owner.grants.resolve(handle, 2L, "req-1", "play-1", "A"))
        assertNotNull(owner.grants.resolve(handle, 1L, "req-1", "play-1", "A"))
        assertNull(owner.grants.resolve(handle, 1L, "req-1", "play-other", "A"))
        assertNull(owner.grants.resolve(handle, 1L, "req-1", "play-1", "B"))
        val bound = owner.grants.resolve(handle, 1L, "req-1", "play-1", "A")!!
        assertFalse(bound.toString().contains("fixture.invalid"))
        owner.grants.revokeProvider("A")
        assertNull(owner.grants.resolve(handle, 1L, "req-1", "play-1", "A"))
        val tNext = ticket(generation = 8, request = "req-2")
        owner.begin(tNext, 100, 1_800_000_000_000L)
        assertNull(owner.grants.resolve(handle, 1L, "req-1", "play-1", "A"))
    }

    @Test
    fun parserRejectionsAndBudget() {
        val t0 = ticket()
        assertEquals(
            Reason.UNSUPPORTED,
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/js.html",
                    "<html><body><div id='app'></div><script>startPlayer()</script></body></html>",
                ),
            ).reason,
        )
        val interaction =
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/list.html",
                    "<html><body><ul><li><a href='/title/1'>Entry</a></li></ul></body></html>",
                ),
            )
        assertEquals(ProposalKind.INTERACTION, interaction.kind)
        assertEquals("interaction", interaction.action?.actionKind)
        assertEquals(
            Reason.CHALLENGE,
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/challenge.html",
                    "<html><head><meta name='fixture-challenge' content='true'></head><body>no</body></html>",
                ),
            ).reason,
        )
        assertEquals(
            Reason.AMBIGUOUS,
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/amb.html",
                    "<html><body><video src='/media/clip.mp4'></video><video src='/media/clip.mp4'></video></body></html>",
                ),
            ).reason,
        )
        assertEquals(
            Reason.UNSUPPORTED,
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/unknown.html",
                    "<html><body><video src='https://else.invalid/clip.mp4'></video></body></html>",
                ),
            ).reason,
        )
        assertEquals(Reason.MALFORMED, propose(json, t0, FixtureDocument("docs/bad.json", "{\"schema\":1")).reason)
        assertEquals(
            Reason.UNKNOWN_SCHEMA,
            propose(
                json,
                t0,
                FixtureDocument(
                    "docs/future.json",
                    "{\"schema\":2,\"edition\":\"cut-a\"}",
                ),
            ).reason,
        )
        assertEquals(
            Reason.MISSING_EDITION,
            propose(
                json,
                t0,
                FixtureDocument(
                    "docs/missing.json",
                    "{\"schema\":1,\"episode\":\"ep-01\",\"audioEdition\":\"ja\",\"language\":\"en\"," +
                        "\"subtitleLanguage\":\"en\",\"media\":\"https://fixture.invalid/media/clip.mp4\"," +
                        "\"mime\":\"video/mp4\",\"capabilities\":[\"PLAY\"],\"authorized\":true}",
                ),
            ).reason,
        )
        assertEquals(
            Reason.UNSUPPORTED,
            propose(
                json,
                t0,
                FixtureDocument(
                    "docs/nested.json",
                    "{\"schema\":1,\"episode\":\"ep-01\",\"edition\":\"cut-a\",\"audioEdition\":\"ja\"," +
                        "\"language\":\"en\",\"subtitleLanguage\":\"en\",\"media\":\"https://fixture.invalid/media/clip.mp4\"," +
                        "\"mime\":\"video/mp4\",\"capabilities\":[\"PLAY\"],\"authorized\":true," +
                        "\"subtitleUris\":[\"https://else.invalid/sub.vtt\"]}",
                ),
            ).reason,
        )
        assertTrue(
            propose(
                json,
                t0,
                FixtureDocument(
                    "docs/huge.json",
                    "{\"schema\":1}" + " ".repeat(256 * 1024),
                ),
            ).reason == Reason.BUDGET,
        )
        assertTrue(
            propose(
                html,
                t0,
                FixtureDocument(
                    "docs/huge.html",
                    "<html><body><video></video></body></html>" + " ".repeat(256 * 1024),
                ),
            ).reason == Reason.BUDGET,
        )
    }

    @Test
    fun ownerEditionEpisodeSubtitleBarriersAndStaleIdentity() {
        val owner = ResolutionOwner(registry)
        val t0 = ticket()
        owner.begin(t0, 100, 1_800_000_000_000L)
        Reason.EDITION_MISMATCH.assertStop(
            owner.admit(
                propose(
                    html,
                    t0,
                    htmlDoc("data-episode=\"ep-01\" data-edition=\"cut-b\" data-audio=\"ja\" data-subtitle=\"en\""),
                ),
                100,
                1_800_000_000_000L,
            ),
        )
        Reason.EDITION_MISMATCH.assertStop(
            owner.admit(
                propose(
                    html,
                    t0,
                    htmlDoc("data-episode=\"ep-01\" data-edition=\"cut-a\" data-audio=\"en\" data-subtitle=\"en\""),
                ),
                100,
                1_800_000_000_000L,
            ),
        )
        Reason.EPISODE_MISMATCH.assertStop(
            owner.admit(
                propose(
                    html,
                    t0,
                    htmlDoc("data-episode=\"ep-02\" data-edition=\"cut-a\" data-audio=\"ja\" data-subtitle=\"en\""),
                ),
                100,
                1_800_000_000_000L,
            ),
        )
        Reason.STALE_SUBTITLES.assertStop(
            owner.admit(
                propose(
                    html,
                    t0,
                    htmlDoc("data-episode=\"ep-01\" data-edition=\"cut-a\" data-audio=\"ja\" data-subtitle=\"fr\""),
                ),
                100,
                1_800_000_000_000L,
            ),
        )
        assertEquals(0L, owner.acceptedCount())

        val staleTickets =
            listOf(
                ticket(profile = "profile-b"),
                ticket(generation = 8),
                ticket(occurrence = "occ-2"),
                ticket(edition = "cut-b"),
                ticket(playback = "play-2"),
                ticket(provider = "B"),
            )
        for (stale in staleTickets) {
            owner.begin(t0, 100, 1_800_000_000_000L)
            val proposal = propose(html, stale, htmlDoc())
            Reason.STALE.assertStop(owner.admit(proposal, 100, 1_800_000_000_000L))
        }
    }

    @Test
    fun liveEndExclusiveAndGrantExpiry() {
        val owner = ResolutionOwner(registry)
        val live = ticket(provider = "A", eventEnd = 1_800_000_000_000L, request = "req-live")
        owner.begin(live, 100, 1_800_000_000_000L)
        Reason.EXPIRED.assertStop(owner.admit(propose(html, live, htmlDoc()), 100, 1_800_000_000_000L))
        owner.begin(live, 100, 1_799_999_999_999L)
        val liveReady = owner.admit(propose(html, live, htmlDoc()), 100, 1_799_999_999_999L)
        assertTrue(liveReady is ResolutionResult.Ready)
        assertEquals(1_800_000_000_000L, (liveReady as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)

        val expiryTicket = ticket(provider = "C", request = "req-exp")
        val expDoc = callbackDoc(expires = 100L)
        owner.begin(expiryTicket, 100, 1_800_000_000_000L)
        owner.offerPendingCallback("tok-c")
        Reason.EXPIRED.assertStop(
            owner.deliverCallback(
                "tok-c",
                propose(callback, expiryTicket, expDoc),
                100,
                1_800_000_000_000L,
            ),
        )
        owner.begin(expiryTicket, 99, 1_800_000_000_000L)
        owner.offerPendingCallback("tok-c")
        val beforeExpiry =
            owner.deliverCallback(
                "tok-c",
                propose(callback, expiryTicket, expDoc),
                99,
                1_800_000_000_000L,
            )
        assertTrue(beforeExpiry is ResolutionResult.Ready)
    }

    @Test
    fun revokedDrmCancellationAndOneShotCallbacks() {
        val owner = ResolutionOwner(registry)
        val revokedTicket = ticket(provider = "C", request = "req-rev")
        owner.begin(revokedTicket, 100, 1_800_000_000_000L)
        owner.offerPendingCallback("tok-c")
        Reason.REVOKED.assertStop(
            owner.deliverCallback(
                "tok-c",
                propose(callback, revokedTicket, callbackDoc(authorized = false)),
                100,
                1_800_000_000_000L,
            ),
        )

        val drmTicket = ticket(provider = "C", request = "req-drm")
        owner.begin(drmTicket, 100, 1_800_000_000_000L)
        owner.offerPendingCallback("tok-c")
        Reason.UNSUPPORTED_DRM.assertStop(
            owner.deliverCallback(
                "tok-c",
                propose(callback, drmTicket, callbackDoc(drm = "widevine")),
                100,
                1_800_000_000_000L,
            ),
        )

        val cancelTicket = ticket(provider = "A", request = "req-cancel")
        owner.begin(cancelTicket, 100, 1_800_000_000_000L)
        owner.cancel("req-cancel")
        Reason.CANCELLED.assertStop(owner.admit(propose(html, cancelTicket, htmlDoc()), 100, 1_800_000_000_000L))
        val nextTicket = ticket(provider = "A", request = "req-next")
        owner.begin(nextTicket, 100, 1_800_000_000_000L)
        owner.cancel("req-cancel")
        assertTrue(owner.admit(propose(html, nextTicket, htmlDoc()), 100, 1_800_000_000_000L) is ResolutionResult.Ready)

        val delayedTicket = ticket(provider = "C", request = "req-delay")
        owner.begin(delayedTicket, 100, 1_800_000_000_000L)
        val delayedProposal = propose(callback, delayedTicket, callbackDoc(token = "tok-new"))
        owner.offerPendingCallback("tok-old")
        owner.offerPendingCallback("tok-new")
        Reason.STALE.assertStop(owner.deliverCallback("tok-old", delayedProposal, 100, 1_800_000_000_000L))
        Reason.STALE.assertStop(owner.deliverCallback("tok-wrong", delayedProposal, 100, 1_800_000_000_000L))
        assertTrue(owner.deliverCallback("tok-new", delayedProposal, 100, 1_800_000_000_000L) is ResolutionResult.Ready)
        assertTrue(owner.deliverCallback("tok-new", delayedProposal, 100, 1_800_000_000_000L) is ResolutionResult.Stop)
        assertTrue(owner.acceptedResolution() != null)
        assertTrue(owner.scenarioSequence() > 0)
    }
}
