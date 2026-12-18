package io.github.aedev.flow.sync.mapping

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.recommendation.music.MusicBrainStorage
import io.github.aedev.flow.sync.merge.MusicBrainCrdtState
import org.junit.Test

class MusicBrainMapperTrackHistoryTest {
    private val hlc = "1000:0:aaaaaaaa"

    private fun localBrain() =
        MusicBrainStorage.SerializableMusicBrain(
            schemaVersion = 1,
            artistAffinity =
                mapOf(
                    "UCnf" to
                        MusicBrainStorage.SerializableAffinity(
                            plays = 5,
                            score = 0.7,
                            lastPlayed = 100,
                            liked = true,
                            display = "NF",
                        ),
                ),
            trackPlays = mapOf("t1" to listOf(1L, 2L)),
            trackHistory =
                mapOf(
                    "t1" to
                        MusicBrainStorage.SerializableTrackHistory(
                            plays = 12,
                            firstPlayedMs = 10L,
                            lastPlayedMs = 90L,
                            burstPlays = 7,
                            burstStartMs = 40L,
                        ),
                ),
            trackMeta =
                mapOf(
                    "t1" to
                        MusicBrainStorage.SerializableTrackMeta(
                            title = "Song",
                            artist = "NF",
                            artistKey = "UCnf",
                            thumbnail = "thumb",
                            album = "Record",
                            albumId = "MPRE1",
                            year = 2019,
                        ),
                ),
            restedTracks = mapOf("t1" to 5_000L),
            laneMiss = mapOf("radio" to 0.3),
            trackTransitions = mapOf("a|b" to 3.0),
            seenArtists = listOf("UCnf"),
            blockedArtists = listOf("UCbad"),
            dislikedArtists = mapOf("UCmeh" to 500L),
            artistRelated = mapOf("UCnf" to listOf("UCother")),
            discoveryAppetite = 0.4,
            blendDiscovery = 0.6,
            blendWild = 0.5,
            totalPlays = 5,
            lastRotationDecay = 999L,
            backfilled = true,
        )

    private fun attributed() =
        MusicBrainCrdtState.attributeLocal(
            state = MusicBrainCrdtState(),
            myDevice = "phone",
            totalPlaysScalar = 5,
            artistPlayScalars = mapOf("UCnf" to 5L),
            artistScores = mapOf("UCnf" to 0.7),
            seenArtists = setOf("UCnf"),
            blockedArtists = setOf("UCbad"),
            dislikedArtists = mapOf("UCmeh" to 500L),
            appetite = 0.4,
            hlc = hlc,
        )

    @Test
    fun `round trip preserves imported track history`() {
        val local = localBrain()
        val canonical = MusicBrainMapper.toCanonical(local, "phone", hlc, attributed())

        val back = MusicBrainMapper.writeBack(canonical, local)

        assertThat(back.trackHistory).isEqualTo(local.trackHistory)
    }
}
