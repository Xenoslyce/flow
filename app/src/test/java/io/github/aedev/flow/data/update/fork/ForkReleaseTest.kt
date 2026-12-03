package io.github.aedev.flow.data.update.fork

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.update.parseGitHubRelease
import io.github.aedev.flow.data.update.toNightlyReleaseIfNewer
import org.junit.Test

class ForkReleaseTest {
    @Test
    fun `a private release downloads from the asset's API address`() {
        val json =
            """
            {"tag_name":"nightly","html_url":"https://github.com/Xenoslyce/flow/releases/tag/nightly",
             "assets":[{"name":"flow-nightly-12.apk","url":"https://api.github.com/repos/Xenoslyce/flow/releases/assets/7",
                        "browser_download_url":"https://github.com/Xenoslyce/flow/releases/download/nightly/flow-nightly-12.apk",
                        "size":5,"digest":"sha256:AB"}]}
            """.trimIndent()

        val release = parseGitHubRelease(json).toNightlyReleaseIfNewer(currentRun = 11)

        assertThat(release?.apk?.url).isEqualTo("https://api.github.com/repos/Xenoslyce/flow/releases/assets/7")
        assertThat(release?.apk?.sha256).isEqualTo("ab")
    }

    @Test
    fun `the releases come from the fork`() {
        assertThat(ForkUpdates.API).isEqualTo("https://api.github.com/repos/Xenoslyce/flow")
    }
}
