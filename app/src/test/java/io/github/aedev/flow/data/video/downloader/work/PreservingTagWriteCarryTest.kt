package io.github.aedev.flow.data.video.downloader.work

import androidx.media3.common.Metadata
import androidx.media3.common.util.Log
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.container.Mp4Box
import androidx.media3.extractor.mp4.BoxParser
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.DownloadTags
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.Mp4Fixtures
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshot
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.data
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.entry
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.text
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshotTest.Companion.unmarkedUdta
import io.github.aedev.flow.data.video.downloader.tags.Mp4TagWriter
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A repair write keeps what another tagger put in an M4A that Flow does not write itself (a composer,
 * ReplayGain and MusicBrainz freeform values), and a Flow download a user retagged elsewhere keeps the
 * user's shown values instead of Flow's old ones.
 */
class PreservingTagWriteCarryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val writer = Mp4TagWriter()
    private val preserving = PreservingTagWrite(writer) { file -> entriesOf(file) }
    private val record =
        DownloadTags(kind = DownloadKind.MUSIC, videoId = "abcdefghijk", title = "Record title", artists = listOf("Record Artist"))

    @Before
    fun configureMedia3ForJvm() {
        ParsableByteArray.setShouldEnforceLimitOnLegacyMethods(true)
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
    }

    @After
    fun restoreMedia3Defaults() {
        ParsableByteArray.setShouldEnforceLimitOnLegacyMethods(null)
        Log.setLogLevel(Log.LOG_LEVEL_ALL)
    }

    @Test
    fun `a composer, ReplayGain and another app's freeform values survive a repair byte for byte`() =
        runTest {
            val composer = entry("\u00A9wrt", text("Some Composer"))
            val replayGain = freeform("com.apple.iTunes", "replaygain_track_gain", "-7.12 dB")
            val udta = unmarkedUdta(entry("\u00A9nam", text("File title")), composer, replayGain)
            val file = m4a(Mp4Fixtures.moovLast(moovExtras = arrayOf(udta)).bytes)

            val plan = preserving.plan(file, mapOf(DownloadTagField.ALBUM to "Album"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.kept).hasSize(2)
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            val staged = Mp4IlstSnapshot.read(copy) as Mp4IlstSnapshot.Tags
            assertThat(staged.kept.map { it.toList() }).containsExactly(composer.toList(), replayGain.toList()).inOrder()
            assertThat(read(copy).album).isEqualTo("Album")
        }

    @Test
    fun `a flow download retitled in another app keeps the new title through a repair`() =
        runTest {
            val file = m4a(Mp4Fixtures.moovLast().bytes)
            writer.write(file, record.copy(title = "Flow title", artists = listOf("A", "B")))
            val marker = (Mp4IlstSnapshot.read(file) as Mp4IlstSnapshot.Tags)
            assertThat(marker.kept).isEmpty()
            retitle(file, "Retitled")

            val plan = preserving.plan(file, mapOf(DownloadTagField.GENRE to "Pop"), record, overridePopulated = false)

            plan as PreservingTagWrite.Plan.Write
            assertThat(plan.tags.title).isEqualTo("Retitled")
            assertThat(plan.tags.artists).containsExactly("A", "B").inOrder()
            val copy = copyOf(file)
            assertThat(preserving.writeAndVerify(copy, plan)).isNull()
            assertThat(read(copy).title).isEqualTo("Retitled")
            assertThat(read(copy).genre).isEqualTo("Pop")
        }

    /** Another app's edit: the shown title changes, Flow's own marker is left as it was. */
    private fun retitle(
        file: File,
        title: String,
    ) {
        val bytes = file.readBytes()
        val old = "Flow title".toByteArray(Charsets.UTF_8)
        val index = indexOf(bytes, old)
        check(index >= 0)
        // Same length so no box size moves: the shown ©nam changes, the marker's own copy comes later and stays.
        val replacement = title.padEnd(old.size).take(old.size).toByteArray(Charsets.UTF_8)
        replacement.copyInto(bytes, index)
        file.writeBytes(bytes)
    }

    private fun indexOf(
        haystack: ByteArray,
        needle: ByteArray,
    ): Int = (0..haystack.size - needle.size).firstOrNull { start -> needle.indices.all { haystack[start + it] == needle[it] } } ?: -1

    private fun freeform(
        mean: String,
        name: String,
        value: String,
    ): ByteArray =
        Mp4Fixtures.box(
            "----",
            Mp4Fixtures.box("mean", ByteArray(4), mean.toByteArray(Charsets.UTF_8)),
            Mp4Fixtures.box("name", ByteArray(4), name.toByteArray(Charsets.UTF_8)),
            data(1, value.toByteArray(Charsets.UTF_8)),
        )

    private fun m4a(bytes: ByteArray): File = folder.newFile("song-${System.nanoTime()}.m4a").apply { writeBytes(bytes) }

    private fun copyOf(file: File): File = File(folder.root, ".${file.name}.flowrepair").also { file.copyTo(it, overwrite = true) }

    private fun read(file: File): EmbeddedTags = EmbeddedTags.fromEntries(entriesOf(file))

    private fun entriesOf(file: File): List<Metadata.Entry> {
        val bytes = file.readBytes()
        val udta = Mp4Fixtures.find(bytes, "moov", "udta") ?: return emptyList()
        val metadata =
            BoxParser.parseUdta(
                Mp4Box.LeafBox(Mp4Box.TYPE_udta, ParsableByteArray(udta.bytes.copyOfRange(udta.start, udta.end))),
                false,
            )
        return List(metadata.length()) { metadata[it] }
    }
}
