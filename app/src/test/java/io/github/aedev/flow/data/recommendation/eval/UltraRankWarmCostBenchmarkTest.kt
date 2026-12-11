package io.github.aedev.flow.data.recommendation.eval

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.ContentVector
import io.github.aedev.flow.data.recommendation.NeuroMaintenance
import io.github.aedev.flow.data.recommendation.NeuroScoring
import io.github.aedev.flow.data.recommendation.UserBrain
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): the rank cost of [NeuroRankCostBenchmarkTest], on
 * the same brain and pool, after 200 warm-ups in place of 5 and over 60 runs in place of 20. Five
 * warm-ups can leave the JIT mid-way, so a rank cost change there can be when the JIT gets to the
 * code rather than what the code costs; a change that holds here is in the code, or in whether the
 * JIT compiles it at all. Writes app/build/reports/ultra-benchmark/rank-warm-cost.txt.
 */
class UltraRankWarmCostBenchmarkTest {
    private val words =
        listOf(
            "guitar",
            "comedy",
            "recipe",
            "pixel",
            "review",
            "android",
            "camera",
            "pasta",
            "drift",
            "football",
            "anime",
            "chess",
            "physics",
            "history",
            "travel",
            "mma",
            "boxing",
            "linux",
            "kotlin",
            "rust",
            "gaming",
            "minecraft",
            "piano",
            "jazz",
            "coffee",
            "baking",
            "budget",
            "investing",
            "cars",
            "engine",
            "hiking",
            "camping",
            "fishing",
            "drawing",
            "painting",
            "lego",
            "space",
            "rocket",
            "nasa",
            "biology",
        )

    private fun brain(random: Random): UserBrain {
        val topics = HashMap<String, Double>()
        while (topics.size < 200) {
            val a = words[random.nextInt(words.size)]
            val key = if (random.nextBoolean()) a else "$a ${words[random.nextInt(words.size)]}"
            topics[key] = 0.03 + random.nextDouble() * 0.6
        }
        val affinities = HashMap<String, Double>()
        while (affinities.size < 500) {
            val (a, b) = listOf(words[random.nextInt(words.size)], words[random.nextInt(words.size)]).sorted()
            if (a != b) affinities["$a|$b"] = random.nextDouble() * 0.5
        }
        // A mature brain's IDF table: every word and pair it has ever learned from.
        val idf = HashMap<String, Int>()
        while (idf.size < 15_000) idf["w${idf.size}"] = 1 + random.nextInt(40)
        return UserBrain(
            schemaVersion = NeuroMaintenance.TARGET_SCHEMA_VERSION,
            totalInteractions = 2_000,
            globalVector = ContentVector(topics = topics),
            topicAffinities = affinities,
            idfWordFrequency = idf,
            idfTotalDocuments = 3_000,
        )
    }

    private fun pool(random: Random): List<Video> =
        (0 until 600).map { i ->
            Video(
                id = "v$i",
                title = (0 until 8).joinToString(" ") { words[random.nextInt(words.size)] },
                channelName = "Channel ${i % 40}",
                channelId = "ch${i % 40}",
                thumbnailUrl = "",
                duration = 600,
                viewCount = 100_000,
                uploadDate = "2 days ago",
            )
        }

    @Test
    fun `rank cost after a long warm-up - report`() {
        val random = Random(42)
        val engine = NeuroLearningBenchmark.engine(brain(random))
        val pool = pool(random)

        fun time(minRelevance: Double) =
            runBlocking {
                val start = System.nanoTime()
                engine.rank(pool, emptySet(), minRelevance)
                (System.nanoTime() - start) / 1_000_000.0
            }
        repeat(WARM_UPS) {
            time(0.0)
            time(NeuroScoring.LANE_RELEVANCE_FLOOR)
        }
        val runs = (0 until RUNS).map { time(0.0) to time(NeuroScoring.LANE_RELEVANCE_FLOOR) }
        val timings = runs.map { it.first }.sorted()
        val floored = runs.map { it.second }.sorted()
        engine.shutdown()
        val report =
            "RANK WARM COST (the rank cost brain and pool; JVM, $RUNS runs after $WARM_UPS warm-ups)\n" +
                "  median ms = %.1f\n".format(timings[timings.size / 2]) +
                "  p90 ms    = %.1f\n".format(timings[(timings.size * 9) / 10]) +
                "  median ms with the lane floor = %.1f\n".format(floored[floored.size / 2])
        println(report)
        val out = File("build/reports/ultra-benchmark").apply { mkdirs() }
        File(out, "rank-warm-cost.txt").writeText(report)
    }

    private companion object {
        const val WARM_UPS = 200
        const val RUNS = 60
    }
}
