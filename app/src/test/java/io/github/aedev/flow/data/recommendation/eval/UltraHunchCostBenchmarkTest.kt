package io.github.aedev.flow.data.recommendation.eval

import io.github.aedev.flow.data.recommendation.ContentVector
import io.github.aedev.flow.data.recommendation.NeuroMaintenance
import io.github.aedev.flow.data.recommendation.NeuroScoring
import io.github.aedev.flow.data.recommendation.TopicEvidence
import io.github.aedev.flow.data.recommendation.UserBrain
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): what the rare word fix (#2735) adds to one rank, timed on its
 * own. A rank asks [NeuroScoring.relatedInterests] once, and the topic probation asks
 * [NeuroScoring.isOneVideoHunch] at most once for each of a candidate's top four topics, so on a 600 candidate
 * pool the most it adds is one of the first and 2,400 of the second. The brain is the rank cost one (200 topics,
 * 2,000 interactions) with evidence for every topic, a third of them one video watched through, so every check
 * does all its work. Writes app/build/reports/ultra-benchmark/hunch-cost.txt.
 */
class UltraHunchCostBenchmarkTest {
    @Test
    fun `rare word fix cost per rank - report`() {
        val random = Random(42)
        val topics = HashMap<String, Double>()
        while (topics.size < TOPICS) topics["topic${topics.size}"] = 0.03 + random.nextDouble() * 0.6
        val evidence =
            topics.keys.withIndex().associate { (i, topic) ->
                val videos = if (i % 3 == 0) setOf("v$i") else setOf("v$i", "w$i", "x$i")
                topic to TopicEvidence(watchSignals = 2, videoIds = videos)
            }
        val brain =
            UserBrain(
                schemaVersion = NeuroMaintenance.TARGET_SCHEMA_VERSION,
                totalInteractions = 2_000,
                globalVector = ContentVector(topics = topics),
                topicEvidence = evidence,
            )
        val preferred = setOf("topic1", "topic2", "topic3")
        val scored =
            brain.interests.topics.entries
                .toList()

        var sink = 0

        fun related() {
            sink += NeuroScoring.relatedInterests(brain, preferred).topics.size
        }

        fun hunches() {
            for ((topic, score) in scored) if (NeuroScoring.isOneVideoHunch(topic, brain, score)) sink++
        }
        repeat(ROUNDS) {
            related()
            hunches()
        }
        val relatedNs = timed { repeat(ROUNDS) { related() } } / ROUNDS
        val hunchNs = timed { repeat(ROUNDS) { hunches() } } / (ROUNDS.toDouble() * scored.size)
        val perRankUs = (relatedNs + hunchNs * CHECKS_PER_RANK) / 1_000.0
        val report =
            "HUNCH COST (the rare word fix's own work; JVM, $ROUNDS rounds after $ROUNDS warm-ups; kept $sink)\n" +
                "  related interests us = %.1f\n".format(relatedNs / 1_000.0) +
                "  one video hunch check ns = %.1f\n".format(hunchNs) +
                "  most added per rank us = %.1f\n".format(perRankUs)
        println(report)
        val out = File("build/reports/ultra-benchmark").apply { mkdirs() }
        File(out, "hunch-cost.txt").writeText(report)
    }

    private inline fun timed(block: () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start).toDouble()
    }

    private companion object {
        const val TOPICS = 200
        const val ROUNDS = 5_000
        const val CHECKS_PER_RANK = 600 * 4
    }
}
