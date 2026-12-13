/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

/**
 * ULTRA-036 T5: a name-keyed row is provisional. An id-keyed play must not absorb
 * it just because the display name matches — which channel id owns a name is not
 * provable from the name alone (an impersonator can share it).
 */
class MusicBrainNameKeyProvisionalTest {
    private val now = 1_700_000_000_000L

    private fun signal(
        trackId: String,
        artistKey: String,
        display: String = "Aurelia Vale",
        pct: Double = 1.0,
        like: Boolean = false,
    ) = MusicSignal(
        trackId = trackId,
        artistKey = artistKey,
        artistDisplay = display,
        percentPlayed = pct,
        isExplicitLike = like,
        title = "Song $trackId",
        thumbnail = "thumb",
    )

    private fun listen(
        brain: MusicBrain,
        sig: MusicSignal,
        at: Long = now,
    ): Boolean = MusicBrainLearn.applyMusicSignal(brain, sig, MusicBrainLearn.newlyCrossed(0.0, sig.percentPlayed), at, null)

    /** One id-less play plus explicit like recorded under the lowercased display name. */
    private fun recordNameKeyedLike(brain: MusicBrain) {
        listen(brain, signal(trackId = "n1", artistKey = "aurelia vale", like = true), at = now)
        val nameRow = brain.artistAffinity.getValue("aurelia vale")
        assertThat(nameRow.plays).isEqualTo(1)
        assertThat(nameRow.liked).isTrue()
        assertThat(nameRow.score).isAtLeast(MusicBrainParams.LIKE_SCORE_FLOOR)
    }

    @Test
    fun `impersonator id play does not inherit name-keyed like history`() {
        val brain = MusicBrain()
        recordNameKeyedLike(brain)

        listen(brain, signal(trackId = "i1", artistKey = "UCfakeAurelia"), at = now + 1_000)

        // The impersonator channel starts from zero: only its own play counts, no
        // inherited like, and its score is a fresh EMA far below the like floor.
        val fakeRow = brain.artistAffinity.getValue("UCfakeAurelia")
        assertThat(fakeRow.plays).isEqualTo(1)
        assertThat(fakeRow.liked).isFalse()
        assertThat(fakeRow.score).isLessThan(MusicBrainParams.LIKE_SCORE_FLOOR)

        // The provisional name-keyed row is untouched, meta included.
        val nameRow = brain.artistAffinity.getValue("aurelia vale")
        assertThat(nameRow.plays).isEqualTo(1)
        assertThat(nameRow.liked).isTrue()
        assertThat(brain.recentRotation).containsKey("aurelia vale")
        assertThat(brain.trackMeta.getValue("n1").artistKey).isEqualTo("aurelia vale")
    }

    @Test
    fun `real channel id play also does not inherit name-keyed history`() {
        val brain = MusicBrain()
        recordNameKeyedLike(brain)

        listen(brain, signal(trackId = "i1", artistKey = "UCfakeAurelia"), at = now + 1_000)
        listen(brain, signal(trackId = "r1", artistKey = "UCrealAurelia"), at = now + 2_000)

        // Symmetry pin: neither id inherits, so the provisional row cannot be
        // claimed by whichever channel happens to play first.
        val realRow = brain.artistAffinity.getValue("UCrealAurelia")
        assertThat(realRow.plays).isEqualTo(1)
        assertThat(realRow.liked).isFalse()
        assertThat(realRow.score).isLessThan(MusicBrainParams.LIKE_SCORE_FLOOR)
        assertThat(brain.artistAffinity.getValue("aurelia vale").plays).isEqualTo(1)
        assertThat(brain.artistAffinity.getValue("aurelia vale").liked).isTrue()
    }

    @Test
    fun `id-less play still accumulates on the name-keyed row`() {
        val brain = MusicBrain()
        recordNameKeyedLike(brain)

        listen(brain, signal(trackId = "n2", artistKey = "aurelia vale"), at = now + 1_000)

        val nameRow = brain.artistAffinity.getValue("aurelia vale")
        assertThat(nameRow.plays).isEqualTo(2)
        assertThat(nameRow.liked).isTrue()
    }

    @Test
    fun `blocked name-keyed artist stays blocked for id-less candidates`() {
        val brain = MusicBrain()
        recordNameKeyedLike(brain)
        MusicBrainLearn.blockArtist(brain, "aurelia vale")

        // An id-keyed play afterwards must not migrate the block onto that id.
        listen(brain, signal(trackId = "i1", artistKey = "UCfakeAurelia"), at = now + 1_000)
        assertThat(brain.blockedArtists).containsExactly("aurelia vale")

        val hidden = MusicBrainLearn.hiddenArtistKeys(brain, now + 2_000)
        assertThat(hidden).contains("aurelia vale")

        val idLessTrack =
            MusicTrack(videoId = "x1", title = "Song x1", artist = "Aurelia Vale", thumbnailUrl = "", duration = 0)
        assertThat(idLessTrack.isHiddenArtist(hidden)).isTrue()
    }
}
