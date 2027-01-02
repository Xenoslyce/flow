package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.NamedMusicQueues
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.queue.LiveQueue
import io.github.aedev.flow.player.queue.keeping
import org.junit.Test

/**
 * Jan 2 on nightly 364: Start radio on IanPlug's "Higher Than U" played Baby Shark, New Year's songs and the Clyde Cline
 * meme, where the official app played the song's own scene. A cold radio restarts from a song near the seed by an artist you
 * play; and a saved queue keeps its radio songs too.
 */
class ColdRadioTest {
    private fun track(
        id: String,
        artist: String,
    ) = MusicTrack(videoId = id, title = id, artist = artist, thumbnailUrl = "", duration = 180)

    private val played = (1..400).map { "artist $it" } + listOf("Ken Carson", "Playboi Carti", "Destroy Lonely")
    private val known = played.flatMap { listOf(SongIdentity.nameKey(it), it.lowercase()) }.toSet()
    private val seed = track("higher", "IanPlug")

    private val filler =
        listOf(
            "Shakira",
            "Internacional Orquesta la Típica",
            "Derick van",
            "Los Hermanos Flores",
            "Dellafire",
            "Alan Walker",
            "Ricardo Legleu",
            "LaRussell",
            "Bill Smith",
            "B2K",
            "Danna Colman",
            "Franche Jr",
            "Foreignn",
            "planetboom",
            "DJ Raphi",
            "The Wiggles",
            "IanPlug",
            "IanPlug",
            "IanPlug",
            "HELYUM",
        ).mapIndexed { i, artist -> track("f$i", artist) }

    @Test
    fun `filler from everywhere is cold, the seed's own scene is not, and a new listener is never judged`() {
        assertThat(ColdRadio.isCold(filler, seed, known)).isTrue()
        val scene = filler.take(17) + listOf(track("k", "Ken Carson"), track("c", "Playboi Carti"), track("d", "Destroy Lonely"))
        assertThat(ColdRadio.isCold(scene, seed, known)).isFalse()
        assertThat(ColdRadio.isCold(filler, seed, known.take(10).toSet())).isFalse()
    }

    @Test
    fun `a cold radio restarts from a near song on YouTube by an artist you play`() {
        val near =
            listOf(track("higher", "IanPlug"), track("soundcloud_1", "Ken Carson"), track("x", "halfadedd"), track("y", "Playboi Carti"))
        assertThat(ColdRadio.anchors(near, seed, known).map { it.videoId }).containsExactly("y")
    }

    @Test
    fun `a switched-to queue's radio songs wait for its song, are taken once, and not for long`() {
        KeptRadioPool.leave("a", listOf(track("p", "x")), radio = true, nowMs = 0)
        assertThat(KeptRadioPool.take("b", null, nowMs = 1)).isNull()
        assertThat(KeptRadioPool.take("a", null, nowMs = 2)?.second).isTrue()
        assertThat(KeptRadioPool.take("a", null, nowMs = 3)).isNull()
        KeptRadioPool.leave("a", listOf(track("p", "x")), radio = false, nowMs = 0)
        assertThat(KeptRadioPool.take("a", null, nowMs = KeptRadioPool.WAIT_MS + 1)).isNull()
    }

    @Test
    fun `a saved queue keeps its radio songs, so switching back plays on from them`() {
        val live = LiveQueue(listOf(track("a", "x")), "a", 0, "Radio", radio = true, pool = listOf(track("p", "y")))
        val queue = NamedMusicQueues().keeping(live, "Mine", "Queue", activate = true, now = 1) { "id" }.queue("id")!!
        assertThat(queue.pool.map { it.videoId }).containsExactly("p")
        assertThat(queue.restartsRadio).isFalse()
        assertThat(queue.copy(pool = emptyList()).restartsRadio).isTrue()
    }
}
