package io.github.aedev.flow.data.localmedia

import jdk.jfr.Recording
import jdk.jfr.consumer.RecordedEvent
import jdk.jfr.consumer.RecordedFrame
import jdk.jfr.consumer.RecordingFile
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.util.Random

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md, "Floors"): what the gap between the device library's cost and
 * its floor is made of, by method. The JDK's own Flight Recorder samples this test's thread every millisecond while
 * the same 10,000-song library as [UltraLibraryFloorBenchmarkTest] is built, and then built and folded for search,
 * again and again. Each part lists the methods most samples were in (their own code) and under (their code and
 * what it calls). A JDK without the recorder says so in the report instead. Nothing here changes what the library
 * does. Writes app/build/reports/ultra-benchmark/local-library-profile.txt.
 */
class UltraLibraryProfileBenchmarkTest {
    private var sink = 0L

    @Test
    fun `local library profile - report`() {
        val items = library(Random(7))
        repeat(WARMUPS) {
            sink +=
                LocalMusicLibrary
                    .fromItems(items)
                    .searchIndex.songs.size
        }
        val report =
            StringBuilder("LOCAL LIBRARY PROFILE (${items.size} songs; JVM, Flight Recorder, one sample a millisecond)\n")
        report.append(
            profile("BUILD LIBRARY", null) {
                repeat(ROUNDS) { sink += LocalMusicLibrary.fromItems(items).songs.size }
            },
        )
        report.append(
            profile("FOLD FOR SEARCH (samples under LocalSearchIndex only)", SEARCH_INDEX) {
                repeat(ROUNDS) {
                    sink +=
                        LocalMusicLibrary
                            .fromItems(items)
                            .searchIndex.songs.size
                }
            },
        )
        println(report)
        println("(checksum $sink)")
        File("build/reports/ultra-benchmark").apply { mkdirs() }.resolve("local-library-profile.txt").writeText(report.toString())
    }

    /**
     * Runs [work] under the recorder and lists where this thread's samples fell. With [under] set, only samples whose
     * stack holds a frame of a class named with it count, so a part can leave out the work set up around it.
     */
    private fun profile(
        label: String,
        under: String?,
        work: () -> Unit,
    ): String {
        val samples =
            try {
                record(work)
            } catch (e: Exception) {
                return "\n$label\n  no profile: the recorder didn't run here (${e.javaClass.simpleName}: ${e.message})\n"
            } catch (e: LinkageError) {
                return "\n$label\n  no profile: this JDK has no recorder (${e.javaClass.simpleName})\n"
            }
        val kept = samples.filter { stack -> under == null || stack.any { it.className.contains(under) } }
        if (kept.isEmpty()) return "\n$label\n  no samples (of ${samples.size}) on this thread\n"
        val self = HashMap<String, Int>()
        val total = HashMap<String, Int>()
        kept.forEach { stack ->
            self.merge(stack.first().name, 1, Int::plus)
            stack.mapTo(HashSet()) { it.name }.forEach { total.merge(it, 1, Int::plus) }
        }
        val out = StringBuilder("\n$label: ${kept.size} samples\n  in (own code):\n")
        self.entries.sortedByDescending { it.value }.take(TOP_SELF).forEach { (name, count) ->
            out.append("    %5.1f%%  %s\n".format(100.0 * count / kept.size, name))
        }
        out.append("  under (own code and what it calls), Flow's methods:\n")
        total.entries
            .filter { it.key.startsWith(APP_PACKAGE) }
            .sortedByDescending { it.value }
            .take(TOP_TOTAL)
            .forEach { (name, count) -> out.append("    %5.1f%%  %s\n".format(100.0 * count / kept.size, name)) }
        return out.toString()
    }

    /** This thread's sampled stacks while [work] runs, each from the running method out. */
    private fun record(work: () -> Unit): List<List<Frame>> {
        val file = Files.createTempFile("ultra-library", ".jfr")
        try {
            Recording().use { recording ->
                recording.enable(EXECUTION_SAMPLE).withPeriod(Duration.ofMillis(1))
                recording.start()
                work()
                recording.stop()
                recording.dump(file)
            }
            val thread = Thread.currentThread().id
            return RecordingFile
                .readAllEvents(file)
                .filter { it.eventType.name == EXECUTION_SAMPLE && it.sampledThreadId() == thread }
                .mapNotNull { event ->
                    event.stackTrace
                        ?.frames
                        ?.map(::Frame)
                        ?.takeIf { it.isNotEmpty() }
                }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun RecordedEvent.sampledThreadId(): Long? = getThread("sampledThread")?.javaThreadId

    private class Frame(
        frame: RecordedFrame,
    ) {
        val className: String = frame.method.type.name
        val name: String = "$className.${frame.method.name}"
    }

    private fun library(random: Random): List<LocalMediaItem> =
        (0 until SONGS).map { i ->
            val album = random.nextInt(ALBUMS)
            val artist = album % ARTISTS
            LocalMediaItem(
                id = i.toLong(),
                isVideo = false,
                contentUri = "content://media/external/audio/media/$i",
                title = (0 until 1 + random.nextInt(4)).joinToString(" ") { WORDS[random.nextInt(WORDS.size)] },
                fileName = "track$i.flac",
                durationMs = 120_000L + random.nextInt(240_000),
                sizeBytes = 8_000_000L,
                dateAddedMs = 1_700_000_000_000L + i,
                folderId = "folder$album",
                folderName = "Album $album",
                path = "Music/Artist $artist/Album $album/",
                artist = if (random.nextInt(10) == 0) "Artist $artist feat. Artist ${random.nextInt(ARTISTS)}" else "Artist $artist",
                album = "Album $album ${WORDS[album % WORDS.size]}",
                genre = GENRES[artist % GENRES.size],
                year = 1970 + album % 55,
                track = 1000 + 1 + random.nextInt(14),
            )
        }

    private companion object {
        const val SONGS = 10_000
        const val ARTISTS = 400
        const val ALBUMS = 900
        const val WARMUPS = 15
        const val ROUNDS = 60
        const val TOP_SELF = 25
        const val TOP_TOTAL = 30
        const val EXECUTION_SAMPLE = "jdk.ExecutionSample"
        const val SEARCH_INDEX = "LocalSearchIndex"
        const val APP_PACKAGE = "io.github.aedev.flow."
        val WORDS =
            "love night Beyoncé fire café río dream heart summer rain Mötley city light blue gold road star ghost dance home".split(" ")
        val GENRES = listOf("Rock", "Pop", "Hip-Hop", "Jazz", "Electronic", "Metal", "Soul", "Folk")
    }
}
