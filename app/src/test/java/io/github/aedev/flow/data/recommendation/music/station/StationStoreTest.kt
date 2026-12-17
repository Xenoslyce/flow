package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Test

class StationStoreTest {
    private val state =
        StationState(
            seeds = listOf(StationSeed.track(song("v1", "Lantern", channelId = "UClantern")), StationSeed.Liked),
            depth = StationDepth.WIDER.hop,
            weights = StationWeights(coListen = 4.0),
            filledDepth = 1,
            pending = listOf(stationTrack("p1", "Ash").copy(ring = 2)),
            offered = listOf(stationTrack("o1", "Ash")),
            emitted = listOf("song|lantern"),
            recentArtists = listOf("lantern"),
            active = true,
            startedAt = 10,
            updatedAt = 20,
        )

    @Test
    fun theRowRoundTripsThroughItsColumns() {
        assertThat(state.toEntity().toState()).isEqualTo(state)
    }

    @Test
    fun aColumnThatNoLongerParsesLosesOnlyItself() {
        val read = state.toEntity().copy(pending = "{oops", weights = "[]").toState()

        assertThat(read.pending).isEmpty()
        assertThat(read.offered).isEmpty()
        assertThat(read.weights).isEqualTo(StationWeights())
        assertThat(read.seeds).isEqualTo(state.seeds)
        assertThat(read.emitted).isEqualTo(state.emitted)
        assertThat(read.active).isTrue()
    }

    @Test
    fun aLegacyPendingListStillReadsAsTheReserve() {
        val reserve = listOf(stationTrack("p1", "Ash").copy(ring = 2))
        val legacy = StationJson.encodeToString(ListSerializer(StationTrack.serializer()), reserve)

        val read = state.toEntity().copy(pending = legacy).toState()

        assertThat(read.pending).isEqualTo(reserve)
        assertThat(read.offered).isEmpty()
    }

    @Test
    fun thePendingWrapperCarriesItsSchemaVersion() {
        val encoded = state.toEntity().pending

        assertThat(encoded).contains("\"version\":1")
        assertThat(state.toEntity().toState().pending).isEqualTo(state.pending)
        assertThat(state.toEntity().toState().offered).isEqualTo(state.offered)
    }

    @Test
    fun anUnversionedPendingWrapperStillReadsAndAnUnknownVersionReadsEmpty() {
        val encoded = state.toEntity().pending
        val unversioned = encoded.replace(",\"version\":1", "")

        val readOld = state.toEntity().copy(pending = unversioned).toState()
        val future = state.toEntity().copy(pending = "{\"version\":2,\"reserve\":[],\"offered\":[]}").toState()

        assertThat(readOld.pending).isEqualTo(state.pending)
        assertThat(readOld.offered).isEqualTo(state.offered)
        assertThat(future.pending).isEmpty()
        assertThat(future.offered).isEmpty()
    }
}
