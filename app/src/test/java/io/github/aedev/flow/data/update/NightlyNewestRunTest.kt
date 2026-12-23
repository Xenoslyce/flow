package io.github.aedev.flow.data.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** While CI swaps the nightly's APK the release briefly holds two; the newest run is the one offered. */
class NightlyNewestRunTest {
    private fun asset(name: String) = GitHubAsset(name, "https://example.test/$name", 1, null)

    @Test
    fun `the newest run wins while the old apk is still attached`() {
        val nightly = GitHubRelease(tagName = "nightly", assets = listOf(asset("flow-nightly-250.apk"), asset("flow-nightly-252.apk")))

        val release = nightly.toNightlyReleaseIfNewer(currentRun = 250)

        assertThat(release?.version).isEqualTo("nightly.252")
        assertThat(release?.apk?.name).isEqualTo("flow-nightly-252.apk")
    }

    @Test
    fun `build metadata doesn't hide the patch number`() {
        assertThat(AppVersions.isNewer("v3.1.2+7", "3.1.1")).isTrue()
        assertThat(AppVersions.normalize("v3.1.2+7")).isEqualTo("3.1.2")
    }
}
