package io.github.aedev.flow.data.profile

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Fork (#66 6.1): a slice a switch couldn't replace is dated in the manifest, and older manifests still read. */
class MasterManifestSavedAtTest {
    private val dir = Files.createTempDirectory("saved-at").toFile()

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `the time an older slice was kept comes back out of the manifest`() {
        val study = File(dir, "s.zip").apply { ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry("app_data.json")) } }
        val file = File(dir, "master.zip")
        file.outputStream().use { out ->
            MasterBackupZip.write(
                out,
                MasterManifest(
                    defaultId = "d",
                    profiles = listOf(Profile("d"), Profile("study", name = "Study")),
                    included = listOf("study"),
                    savedAt = mapOf("study" to 1_766_000_000_000L),
                ),
                null,
                mapOf("study" to study),
                emptyMap(),
            )
        }

        assertThat(MasterBackupZip.readManifest(file)?.savedAt).containsExactly("study", 1_766_000_000_000L)
    }

    @Test
    fun `a manifest written before the field reads with no dated profiles`() {
        val file = File(dir, "older.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(MasterBackupZip.MANIFEST))
            zip.write("""{"format":"flow-master","version":1,"defaultId":"d","profiles":[],"included":[]}""".toByteArray())
            zip.closeEntry()
        }

        val manifest = MasterBackupZip.readManifest(file)

        assertThat(manifest).isNotNull()
        assertThat(manifest?.savedAt).isEmpty()
    }
}
