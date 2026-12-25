package io.github.aedev.flow.data.video.resolution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventEndExclusiveTest {
    private val registry = OwnedMediaRegistry.ownedFixtures()

    private fun ticket(
        request: String = "req-end",
        eventEnd: Long? = null,
    ) = Ticket(
        profileEpoch = 1L,
        sourceGeneration = 7L,
        requestId = request,
        occurrenceId = "occ-1",
        playbackId = "play-1",
        providerId = "B",
        workId = "work-00",
        episodeId = "ep-01",
        editionId = "cut-a",
        audioEdition = "ja",
        subtitleLanguage = "en",
        eventEndExclusiveUtcMs = eventEnd,
    )

    private fun candidate(
        eventEnd: Long? = null,
        expiresElapsed: Long? = null,
    ) = Candidate(
        workId = "work-00",
        episodeId = "ep-01",
        editionId = "cut-a",
        audioEdition = "ja",
        subtitleLanguage = "en",
        language = "en",
        mediaUri = "https://fixture.invalid/media/clip.mp4",
        mime = "video/mp4",
        capabilities = setOf(Capability.PLAY),
        authorized = true,
        expiresElapsedExclusiveMs = expiresElapsed,
        eventEndExclusiveUtcMs = eventEnd,
        drm = null,
        subtitleUris = emptyList(),
        cutDurationMs = 3_000L,
    )

    private fun proposal(
        ticket: Ticket,
        candidate: Candidate,
    ) = ProviderProposal.candidate("test-v1", ticket, candidate, Evidence.PROVIDER_API)

    private fun admit(
        ticket: Ticket,
        candidate: Candidate,
        nowUtcMs: Long,
        nowElapsedMs: Long = 100L,
    ): ResolutionResult {
        val owner = ResolutionOwner(registry)
        owner.begin(ticket, nowElapsedMs, nowUtcMs)
        return owner.admit(proposal(ticket, candidate), nowElapsedMs, nowUtcMs)
    }

    private fun assertSecondaryReason(
        expected: String,
        actual: FixtureCaseOutcome,
    ) {
        assertEquals("unavailable", actual.result)
        assertEquals("expired", actual.fallback)
        assertEquals(expected, actual.reason)
        assertNull(actual.asset)
    }

    private fun fixtureOutcome(
        caseId: String,
        ticket: Ticket,
        nowUtcMs: Long,
        eventEnd: Long?,
        nowElapsedMs: Long = 100L,
        expiresElapsed: Long? = null,
    ): FixtureCaseOutcome {
        val doc =
            FixtureDocument(
                "docs/end.json",
                "{\"schema\":1,\"episode\":\"ep-01\",\"edition\":\"cut-a\",\"audioEdition\":\"ja\"," +
                    "\"language\":\"en\",\"subtitleLanguage\":\"en\"," +
                    "\"media\":\"https://fixture.invalid/media/clip.mp4\",\"mime\":\"video/mp4\"," +
                    "\"capabilities\":[\"PLAY\"],\"authorized\":true," +
                    "\"expiresElapsedExclusiveMs\":${expiresElapsed ?: "null"}," +
                    "\"eventEndExclusiveUtcMs\":${eventEnd ?: "null"}}",
            )
        val runtime = FixtureRuntime(registry)
        return runtime.runSynchronously(
            FixtureCase(
                caseId = caseId,
                workKey = "work-00",
                provider = "B",
                docPath = "docs/end.json",
                method = "provider_json",
                season = 1,
                episode = 1,
                ticket = ticket,
                clock = ResolverClock(nowElapsedMs, nowUtcMs),
                callback = null,
            ),
            doc,
        )
    }

    @Test
    fun ticketEndEarlierThanCandidateEndControlsAdmissionAndMediaResolution() {
        val request = ticket(eventEnd = 1_000L)
        val candidate = candidate(eventEnd = 2_000L)

        val atEnd = admit(request, candidate, nowUtcMs = 1_000L)
        assertTrue(atEnd is ResolutionResult.Stop)
        assertEquals(Reason.EXPIRED, (atEnd as ResolutionResult.Stop).reason)

        val beforeEnd = admit(request, candidate, nowUtcMs = 999L)
        assertTrue(beforeEnd is ResolutionResult.Ready)
        assertEquals(1_000L, (beforeEnd as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)
    }

    @Test
    fun candidateEndEarlierThanTicketEndControlsAdmissionAndMediaResolution() {
        val request = ticket(eventEnd = 2_000L)
        val candidate = candidate(eventEnd = 1_000L)

        val atEnd = admit(request, candidate, nowUtcMs = 1_000L)
        assertTrue(atEnd is ResolutionResult.Stop)
        assertEquals(Reason.EXPIRED, (atEnd as ResolutionResult.Stop).reason)

        val beforeEnd = admit(request, candidate, nowUtcMs = 999L)
        assertTrue(beforeEnd is ResolutionResult.Ready)
        assertEquals(1_000L, (beforeEnd as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)
    }

    @Test
    fun singleTicketAndCandidateEndsAndAbsentEnd() {
        val ticketOnly = ticket(eventEnd = 1_000L)
        val atTicketEnd = admit(ticketOnly, candidate(), nowUtcMs = 1_000L)
        assertTrue(atTicketEnd is ResolutionResult.Stop)
        assertEquals(Reason.EXPIRED, (atTicketEnd as ResolutionResult.Stop).reason)
        val beforeTicketEnd = admit(ticketOnly, candidate(), nowUtcMs = 999L)
        assertTrue(beforeTicketEnd is ResolutionResult.Ready)
        assertEquals(1_000L, (beforeTicketEnd as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)

        val candidateOnly = candidate(eventEnd = 1_000L)
        val atCandidateEnd = admit(ticket(), candidateOnly, nowUtcMs = 1_000L)
        assertTrue(atCandidateEnd is ResolutionResult.Stop)
        assertEquals(Reason.EXPIRED, (atCandidateEnd as ResolutionResult.Stop).reason)
        val beforeCandidateEnd = admit(ticket(), candidateOnly, nowUtcMs = 999L)
        assertTrue(beforeCandidateEnd is ResolutionResult.Ready)
        assertEquals(1_000L, (beforeCandidateEnd as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)

        val absent = admit(ticket(), candidate(), nowUtcMs = Long.MAX_VALUE)
        assertTrue(absent is ResolutionResult.Ready)
        assertNull((absent as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)
    }

    @Test
    fun negativeEndsAreInvalidAndZeroIsValid() {
        val negativeCandidate = candidate(eventEnd = -1L)
        val withTicket = admit(ticket(eventEnd = 1_000L), negativeCandidate, nowUtcMs = 999L)
        assertTrue(withTicket is ResolutionResult.Ready)
        assertEquals(1_000L, (withTicket as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)

        val ticketAbsent = admit(ticket(), negativeCandidate, nowUtcMs = Long.MAX_VALUE)
        assertTrue(ticketAbsent is ResolutionResult.Ready)
        assertNull((ticketAbsent as ResolutionResult.Ready).resolution.eventEndExclusiveUtcMs)

        val zeroCandidate = candidate(eventEnd = 0L)
        val atZero = admit(ticket(), zeroCandidate, nowUtcMs = 0L)
        assertTrue(atZero is ResolutionResult.Stop)
        assertEquals(Reason.EXPIRED, (atZero as ResolutionResult.Stop).reason)
    }

    @Test
    fun fixtureOutcomeClassifiesEarliestEndInBothOrders() {
        val ticketEarlier =
            fixtureOutcome(
                caseId = "ticket-earlier",
                ticket = ticket(eventEnd = 1_000L),
                nowUtcMs = 1_000L,
                eventEnd = 2_000L,
            )
        assertSecondaryReason("EVENT_ENDED_EXCLUSIVE", ticketEarlier)

        val ticketEarlierBefore =
            fixtureOutcome(
                caseId = "ticket-earlier-before",
                ticket = ticket(eventEnd = 1_000L),
                nowUtcMs = 999L,
                eventEnd = 2_000L,
            )
        assertEquals("candidate", ticketEarlierBefore.result)
        assertEquals("none", ticketEarlierBefore.fallback)
        assertEquals("OK", ticketEarlierBefore.reason)

        val candidateEarlier =
            fixtureOutcome(
                caseId = "candidate-earlier",
                ticket = ticket(eventEnd = 2_000L),
                nowUtcMs = 1_000L,
                eventEnd = 1_000L,
            )
        assertSecondaryReason("EVENT_ENDED_EXCLUSIVE", candidateEarlier)

        val candidateEarlierBefore =
            fixtureOutcome(
                caseId = "candidate-earlier-before",
                ticket = ticket(eventEnd = 2_000L),
                nowUtcMs = 999L,
                eventEnd = 1_000L,
            )
        assertEquals("candidate", candidateEarlierBefore.result)
        assertEquals("OK", candidateEarlierBefore.reason)
    }

    @Test
    fun fixtureOutcomeClassifiesSingleAndAbsentEnds() {
        val candidateOnly =
            fixtureOutcome(
                caseId = "candidate-only",
                ticket = ticket(),
                nowUtcMs = 1_000L,
                eventEnd = 1_000L,
            )
        assertSecondaryReason("EVENT_ENDED_EXCLUSIVE", candidateOnly)

        val candidateOnlyBefore =
            fixtureOutcome(
                caseId = "candidate-only-before",
                ticket = ticket(),
                nowUtcMs = 999L,
                eventEnd = 1_000L,
            )
        assertEquals("candidate", candidateOnlyBefore.result)
        assertEquals("OK", candidateOnlyBefore.reason)

        val absent =
            fixtureOutcome(
                caseId = "absent",
                ticket = ticket(),
                nowUtcMs = Long.MAX_VALUE,
                eventEnd = null,
            )
        assertEquals("candidate", absent.result)
        assertEquals("OK", absent.reason)
    }

    @Test
    fun fixtureOutcomeKeepsMonotonicGrantExpiryDistinctFromEventEnd() {
        val atGrantExpiry =
            fixtureOutcome(
                caseId = "grant-expired",
                ticket = ticket(eventEnd = 2_000L),
                nowUtcMs = 1_000L,
                eventEnd = 1_500L,
                nowElapsedMs = 100L,
                expiresElapsed = 100L,
            )
        assertSecondaryReason("GRANT_EXPIRED", atGrantExpiry)

        val beforeGrantExpiry =
            fixtureOutcome(
                caseId = "grant-expired-before",
                ticket = ticket(eventEnd = 2_000L),
                nowUtcMs = 1_000L,
                eventEnd = 1_500L,
                nowElapsedMs = 99L,
                expiresElapsed = 100L,
            )
        assertEquals("candidate", beforeGrantExpiry.result)
        assertEquals("OK", beforeGrantExpiry.reason)
    }
}
