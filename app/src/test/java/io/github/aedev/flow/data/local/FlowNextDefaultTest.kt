package io.github.aedev.flow.data.local

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.ui.startup.ThemeSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Fork (Flow Ultra): Flow Next is the look out of the box, and a switch someone set by hand, or a
 * backup that carries one, is never rewritten (docs/decisions/0009).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class FlowNextDefaultTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun freshStore() =
        runBlocking {
            app.dataStore.edit { it.clear() }
            Unit
        }

    @Test
    fun `a fresh install gets Flow Next`() =
        runBlocking {
            assertThat(LocalDataManager(app).flowNextUi.first()).isTrue()
            assertThat(ThemeSettings().flowNextUi).isTrue()
        }

    @Test
    fun `a switch turned off by hand stays off`() =
        runBlocking {
            val manager = LocalDataManager(app)
            manager.setFlowNextUi(false)

            assertThat(manager.flowNextUi.first()).isFalse()
            assertThat(LocalDataManager(app).flowNextUi.first()).isFalse()
        }

    @Test
    fun `a backup keeps whatever it carried and leaves the default alone when it carried nothing`() =
        runBlocking {
            val manager = LocalDataManager(app)

            manager.restoreData(SettingsBackup())
            assertThat(manager.flowNextUi.first()).isTrue()

            manager.restoreData(SettingsBackup(booleans = mapOf("flow_next_ui" to false)))
            assertThat(manager.flowNextUi.first()).isFalse()
        }
}
