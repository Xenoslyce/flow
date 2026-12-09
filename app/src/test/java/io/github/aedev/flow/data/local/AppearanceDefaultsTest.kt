package io.github.aedev.flow.data.local

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** What a fresh install sees: the restrained looks of OMEGA 8.3, and every mode where it shipped (8.5, 8.9). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppearanceDefaultsTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun freshStore() =
        runBlocking {
            app.playerPreferencesDataStore.edit { it.clear() }
            Unit
        }

    @Test
    fun `a fresh install gets the restrained looks`() =
        runBlocking {
            val prefs = PlayerPreferences(app)

            assertThat(prefs.musicArtworkControlColors.first()).isFalse()
            assertThat(prefs.musicPlainControlColors.first()).isEqualTo(MusicPlainControlColors.MONOCHROME)
            assertThat(prefs.musicPlayerBackgroundStyle.first()).isEqualTo(MusicPlayerBackgroundStyle.DEFAULT)
            assertThat(prefs.gridItemSize.first()).isEqualTo("SMALL")
            assertThat(prefs.miniCoverMotion.first()).isEqualTo(MiniCoverMotion.ON_PLAY)
            assertThat(prefs.miniCoverShape.first()).isEqualTo(MiniCoverShape.MORPHING)
            assertThat(prefs.miniCoverShapes.first()).containsExactly(CoverShape.COOKIE_9)
            assertThat(prefs.sliderStyle.first()).isEqualTo(SliderStyle.COMPACT)
            assertThat(prefs.portraitSeekbarPaddingMode.first()).isEqualTo(SeekbarPaddingMode.FULL_WIDTH)
            assertThat(prefs.fullscreenSeekbarPaddingMode.first()).isEqualTo(SeekbarPaddingMode.DEFAULT)
            assertThat(prefs.idleProgressBar.first()).isEqualTo(IdleProgressBar.BELOW_VIDEO)
            assertThat(prefs.scrubPreviewStyle.first()).isEqualTo(ScrubPreviewStyle.FRAME)
            assertThat(prefs.frameStepButtonsEnabled.first()).isFalse()
            assertThat(prefs.lyricsAnimationStyle.first()).isEqualTo(LyricsAnimationStyle.CALM)
            assertThat(prefs.lyricsGlow.first()).isEqualTo(LyricsGlow.OFF)
            assertThat(prefs.lyricsBlurOtherLines.first()).isFalse()
            assertThat(prefs.lyricsTextAlign.first()).isEqualTo(LYRICS_ALIGN_LEFT)
            assertThat(prefs.lyricsBackground.first()).isEqualTo(LyricsBackgroundStyle.SOLID)
            assertThat(prefs.miniBarBackground.first()).isEqualTo(MiniBarBackground.APP_THEME)
            assertThat(prefs.videoArtworkColors.first()).isFalse()
            assertThat(prefs.musicPlayerTitleAlign.first()).isEqualTo(MusicPlayerTitleAlign.START)
        }

    @Test
    fun `no mode moved from where it shipped`() =
        runBlocking {
            val prefs = PlayerPreferences(app)

            assertThat(prefs.homeViewMode.first()).isEqualTo(HomeViewMode.GRID)
            assertThat(prefs.homeFeedColumns.first()).isEqualTo(HomeFeedColumns.AUTO)
            assertThat(prefs.videoCardStyle.first()).isEqualTo(VideoCardStyle.ROUNDED)
            assertThat(prefs.musicPlayerLayoutStyle.first()).isEqualTo(MusicPlayerLayoutStyle.DEFAULT)
            assertThat(prefs.hideMusicPlayerArtwork.first()).isFalse()
            assertThat(prefs.immersiveLyricsOnCover.first()).isFalse()
            assertThat(prefs.adaptivePlayerSizeEnabled.first()).isTrue()
            assertThat(prefs.fullscreenZoomToFill.first()).isFalse()
            assertThat(prefs.miniBarButtons.first()).containsExactly(MiniBarButton.PLAY_PAUSE, MiniBarButton.NEXT).inOrder()
            assertThat(prefs.miniCoverTap.first()).isEqualTo(MiniCoverTap.OPEN)
            assertThat(prefs.separatePlaylistKinds.first()).isFalse()
            assertThat(prefs.bottomNavHideOnScroll.first()).isTrue()
        }

    @Test
    fun `a value someone chose is left alone`() =
        runBlocking {
            val prefs = PlayerPreferences(app)
            prefs.setLyricsGlow(LyricsGlow.BRIGHT)
            prefs.setGridItemSize("BIG")

            assertThat(prefs.lyricsGlow.first()).isEqualTo(LyricsGlow.BRIGHT)
            assertThat(prefs.gridItemSize.first()).isEqualTo("BIG")
        }
}
