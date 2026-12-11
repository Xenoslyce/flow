package io.github.aedev.flow.data.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class SealedBundleTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val signIns =
        SealedSignIns(
            profileId = "p1",
            wasDefault = true,
            accounts = listOf(SealedSignIns.Account("LASTFM", "someone", "session-key")),
            ownKeyEnabled = true,
            ownApiKey = "api",
            ownSecret = "secret",
            sendLikes = true,
            webhooks = listOf(SealedSignIns.Webhook("w1", "Hook", "https://example.invalid/hook")),
            sponsorBlockUserId = "sb-private-id",
            translationApiKey = "translate-key",
            discord = SealedSignIns.Discord("access", "refresh", 1_900_000_000L, accountLabel = "someone", enabled = true),
        )

    @Test
    fun `a bundle gives back its manifest and the master backup byte for byte`() {
        val master = temp.newFile("master.zip").apply { writeBytes(Random(1).nextBytes(300_000)) }
        val bundle = temp.newFile("bundle.zip")
        bundle.outputStream().use { SealedBundle.write(it, SealedManifest(signIns = signIns), master) }

        val out = temp.newFile("out.zip")
        val manifest = SealedBundle.read(bundle, out)

        assertThat(manifest.version).isEqualTo(SealedBundle.VERSION)
        assertThat(manifest.signIns).isEqualTo(signIns)
        assertThat(out.readBytes()).isEqualTo(master.readBytes())
    }

    @Test
    fun `a bundle without sign-ins reads as none`() {
        val master = temp.newFile("master.zip").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val bundle = temp.newFile("bundle.zip")
        bundle.outputStream().use { SealedBundle.write(it, SealedManifest(), master) }
        assertThat(SealedBundle.read(bundle, temp.newFile("out.zip")).signIns).isNull()
    }

    @Test
    fun `writing leaves the stream open for the seal to finish`() {
        val master = temp.newFile("master.zip").apply { writeBytes(byteArrayOf(9)) }
        var closed = false
        val out =
            object : ByteArrayOutputStream() {
                override fun close() {
                    closed = true
                }
            }
        SealedBundle.write(out, SealedManifest(), master)
        assertThat(closed).isFalse()
        assertThat(out.size()).isGreaterThan(0)
    }

    @Test
    fun `a bundle from a newer app is refused`() {
        val bundle = temp.newFile("bundle.zip")
        ZipOutputStream(bundle.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("flow-sealed.json"))
            zip.write("""{"version":${SealedBundle.VERSION + 1}}""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("master.zip"))
            zip.write(byteArrayOf(1))
            zip.closeEntry()
        }
        assertThrows(IOException::class.java) { SealedBundle.read(bundle, temp.newFile("out.zip")) }
    }

    @Test
    fun `a bundle missing its master backup is refused`() {
        val bundle = temp.newFile("bundle.zip")
        ZipOutputStream(bundle.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("flow-sealed.json"))
            zip.write("""{"version":1}""".toByteArray())
            zip.closeEntry()
        }
        assertThrows(IOException::class.java) { SealedBundle.read(bundle, temp.newFile("out.zip")) }
    }

    @Test
    fun `sign-ins go back to the profile they came from`() {
        val fromDefault = signIns.copy(profileId = "old-default", wasDefault = true)
        assertThat(fromDefault.belongsTo(runningId = "new-default", runningIsDefault = true)).isTrue()
        assertThat(fromDefault.belongsTo(runningId = "old-default", runningIsDefault = false)).isFalse()

        val fromOther = signIns.copy(profileId = "kid", wasDefault = false)
        assertThat(fromOther.belongsTo(runningId = "kid", runningIsDefault = false)).isTrue()
        assertThat(fromOther.belongsTo(runningId = "someone-else", runningIsDefault = false)).isFalse()
        assertThat(fromOther.belongsTo(runningId = "new-default", runningIsDefault = true)).isFalse()
    }

    @Test
    fun `sign-ins written before Discord and the keys were carried read with nothing for them`() {
        val bundle = temp.newFile("bundle.zip")
        ZipOutputStream(bundle.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("flow-sealed.json"))
            zip.write("""{"version":1,"signIns":{"profileId":"p1","wasDefault":true}}""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("master.zip"))
            zip.write(byteArrayOf(1))
            zip.closeEntry()
        }
        val read = SealedBundle.read(bundle, temp.newFile("out.zip")).signIns

        assertThat(read).isEqualTo(SealedSignIns(profileId = "p1", wasDefault = true))
        assertThat(read?.discord).isNull()
        assertThat(read?.sponsorBlockUserId).isEmpty()
        assertThat(read?.translationApiKey).isEmpty()
    }
}
