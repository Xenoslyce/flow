package io.github.aedev.flow.ui.screens.music

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.innertube.models.Artist
import io.github.aedev.flow.innertube.models.SongItem
import io.github.aedev.flow.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import io.github.aedev.flow.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_UGC
import org.junit.Test

class MusicSearchFillTest {
    private fun song(
        id: String,
        title: String,
        vararg artists: String,
    ) = SongItem(
        id = id,
        title = title,
        artists = artists.map { Artist(name = it, id = "UC$it") },
        duration = 200,
        musicVideoType = MUSIC_VIDEO_TYPE_ATV,
        thumbnail = "",
    )

    private fun upload(
        id: String,
        title: String,
        channel: String,
        seconds: Int? = 200,
    ) = SongItem(
        id = id,
        title = title,
        artists = listOf(Artist(name = channel, id = "UC$id")),
        duration = seconds,
        musicVideoType = MUSIC_VIDEO_TYPE_UGC,
        thumbnail = "",
    )

    private val oneDance = song("oneDance", "One Dance", "Drake", "Wizkid", "Kyla")

    @Test
    fun `a song only uploaded as a video joins the songs, read as artist and title`() {
        val views = upload("views", "Drake - Views (Audio)", "Drake - Views")

        val filled = MusicSearchFill.withMissingSongs("views drake", listOf(oneDance), listOf(views)).filterIsInstance<SongItem>()

        assertThat(filled.map { it.id }).containsExactly("views", "oneDance").inOrder()
        val song = filled.first()
        assertThat(song.title).isEqualTo("Views")
        assertThat(song.artists.map { it.name }).containsExactly("Drake")
        assertThat(song.artists.single().id).isEqualTo("UCviews")
        assertThat(song.isVideoTrack).isFalse()
    }

    @Test
    fun `slowed takes, long mixes and reviews of the song stay out`() {
        val uploads =
            listOf(
                upload("slowed", "Skrillex, Hawaii Slim - SPITFIRE (slowed + reverb)", "Night Edits"),
                upload("review", "Skrillex SPITFIRE review", "Drop Talk"),
                upload("hour", "Skrillex - SPITFIRE", "Loops", seconds = 3_600),
                upload("spitfire", "Skrillex, Hawaii Slim - SPITFIRE", "Dubstep uNk"),
            )

        val filled = MusicSearchFill.withMissingSongs("spitfire skrillex", emptyList(), uploads).filterIsInstance<SongItem>()

        assertThat(filled.map { it.id }).containsExactly("spitfire")
        assertThat(filled.single().title).isEqualTo("SPITFIRE")
        assertThat(
            filled
                .single()
                .artists
                .single()
                .name,
        ).isEqualTo("Skrillex, Hawaii Slim")
    }

    @Test
    fun `a take the query names is welcome`() {
        val slowed = upload("slowed", "Skrillex - SPITFIRE (slowed)", "Night Edits")

        val filled = MusicSearchFill.withMissingSongs("spitfire slowed", emptyList(), listOf(slowed))

        assertThat(filled.map { it.id }).containsExactly("slowed")
    }

    @Test
    fun `nothing joins when the catalog already has a song with every word`() {
        val catalogViews = song("catalogViews", "Views", "Drake")
        val views = upload("views", "Drake - Views (Audio)", "Drake - Views")

        val filled = MusicSearchFill.withMissingSongs("views drake", listOf(catalogViews, oneDance), listOf(views))

        assertThat(filled.map { it.id }).containsExactly("catalogViews", "oneDance").inOrder()
    }

    @Test
    fun `two uploads of one song join once, and at most three join`() {
        val uploads =
            listOf(
                upload("a", "Drake - Views (Audio)", "Drake - Views"),
                upload("b", "Drake - Views [HQ]", "Rap Vault"),
                upload("c", "Drake - Views Intro", "Rap Vault"),
                upload("d", "Drake - Views Outro", "Rap Vault"),
                upload("e", "Drake - Views Interlude", "Rap Vault"),
            )

        val filled = MusicSearchFill.withMissingSongs("views drake", emptyList(), uploads)

        assertThat(filled.map { it.id }).containsExactly("a", "c", "d").inOrder()
    }

    @Test
    fun `another song from a channel named after the searched one stays out`() {
        val other = upload("other", "Drake - Hotline Bling (Audio)", "Drake - Views")

        val filled = MusicSearchFill.withMissingSongs("views drake", listOf(oneDance), listOf(other))

        assertThat(filled.map { it.id }).containsExactly("oneDance")
    }

    @Test
    fun `an upload titled with the song alone takes its channel as the artist`() {
        val views = upload("views", "Views (Audio)", "Drake")

        val filled = MusicSearchFill.withMissingSongs("views drake", emptyList(), listOf(views)).filterIsInstance<SongItem>()

        assertThat(filled.single().title).isEqualTo("Views")
        assertThat(
            filled
                .single()
                .artists
                .single()
                .name,
        ).isEqualTo("Drake")
    }
}
