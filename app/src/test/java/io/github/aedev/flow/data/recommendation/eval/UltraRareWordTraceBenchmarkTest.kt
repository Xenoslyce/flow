package io.github.aedev.flow.data.recommendation.eval

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.FlowNeuroEngine
import io.github.aedev.flow.data.recommendation.IdfSnapshot
import io.github.aedev.flow.data.recommendation.NeuroTokenizer
import io.github.aedev.flow.data.recommendation.NeuroVectorMath
import io.github.aedev.flow.data.recommendation.RankTrace
import io.github.aedev.flow.data.recommendation.eval.NeuroLearningBenchmark.watch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

/**
 * Flow Ultra (fork only): where the off-subject tournaments of [UltraRareWordBenchmarkTest] come from.
 * The same history, then one rank with a [RankTrace] (which diversity phase placed each video, and
 * which were admitted as unrelated), each family's taste similarity, the strongest learned topics with
 * how many videos back them, and the discovery queries of three refreshes, which decide what Home's
 * pool holds in the app. A trace, not a measure: it only prints.
 * Writes app/build/reports/ultra-benchmark/rare-word-trace.txt.
 */
class UltraRareWordTraceBenchmarkTest {
    private val family = HashMap<String, String>()

    private fun video(
        id: String,
        tag: String,
        title: String,
        channel: String,
    ): Video {
        family[id] = tag
        return Video(
            id = id,
            title = title,
            channelName = channel,
            channelId = "ch-${channel.lowercase().replace(' ', '-')}",
            thumbnailUrl = "",
            duration = 900,
            viewCount = 350_000,
            uploadDate = "4 days ago",
        )
    }

    private val minecraftTitles =
        listOf(
            "Minecraft hardcore survival day %d",
            "I built a castle in Minecraft survival (part %d)",
            "Minecraft redstone tutorial %d: automatic farm",
            "100 days in Minecraft hardcore, episode %d",
            "Minecraft speedrun attempt %d",
            "Building a mega base in Minecraft, build %d",
            "Minecraft villager trading hall guide %d",
            "Surviving the Minecraft nether, part %d",
        )
    private val minecraftChannels = listOf("Block Builders", "Redstone Lab", "Hardcore Days", "Creeper Craft")
    private val cookingTitles =
        listOf(
            "Easy weeknight pasta recipe %d",
            "How to bake sourdough bread, try %d",
            "Ramen from scratch at home %d",
            "Cooking a sunday roast dinner %d",
            "Knife skills for home cooks %d",
            "Baking chocolate chip cookies %d",
        )
    private val cookingChannels = listOf("Home Kitchen", "Bread Bakes", "Pan and Pot")

    private val pools =
        mapOf(
            "MINECRAFT" to
                listOf(
                    "Minecraft survival let's play, the first night",
                    "Best Minecraft seeds for survival",
                    "Minecraft redstone door you can build",
                    "Minecraft hardcore world tour",
                    "Minecraft speedrun world record explained",
                    "Building a Minecraft village from scratch",
                    "Minecraft nether fortress guide",
                    "Minecraft automatic sugar cane farm",
                    "Minecraft ocean monument raid",
                    "Minecraft end city loot run",
                ),
            "COOKING" to
                listOf(
                    "One pot pasta recipe",
                    "Sourdough starter for beginners",
                    "Homemade ramen broth",
                    "Roast chicken dinner recipe",
                    "Baking a lemon cake",
                    "Weeknight curry recipe",
                    "Fresh pasta dough by hand",
                    "Chocolate brownies recipe",
                    "Knife skills: dicing onions",
                    "Sunday roast potatoes",
                ),
            "TOURNAMENT" to
                listOf(
                    "Chess tournament final round highlights",
                    "Football tournament quarter final recap",
                    "Esports tournament grand final",
                    "Poker tournament final table",
                    "Tennis tournament semi final highlights",
                    "Badminton tournament doubles final",
                    "Kids football tournament day vlog",
                    "Golf tournament round three highlights",
                    "Fighting game tournament top 8",
                    "Rugby sevens tournament final",
                ),
            "CHESS" to
                listOf(
                    "Chess openings every beginner should know",
                    "Chess endgame technique: king and pawn",
                    "Chess tactics puzzle rush",
                    "The best chess traps in the opening",
                    "Chess middlegame plans explained",
                    "Speed chess against a grandmaster",
                    "Chess blunders and how to avoid them",
                    "Learning the Sicilian defence in chess",
                    "Chess strategy: pawn structures",
                    "Classic chess games analysed",
                ),
            "OTHER" to
                listOf(
                    "City walking tour at night",
                    "Electric car road trip review",
                    "Morning news briefing",
                    "Budget travel tips for europe",
                    "Home workout for beginners",
                    "Gardening in small spaces",
                    "History of the roman empire",
                    "Learning piano in a month",
                    "Photography tips for phones",
                    "Space telescope new images",
                ),
        )
    private val poolChannel =
        mapOf(
            "MINECRAFT" to "Mine Weekly",
            "COOKING" to "Kitchen Club",
            "TOURNAMENT" to "Sport Desk",
            "CHESS" to "Chess Corner",
            "OTHER" to "Daily Mix",
        )

    private fun pool(): List<Video> =
        (0 until 20).flatMap { i ->
            pools.map { (tag, titles) ->
                video(
                    "pool-${tag.lowercase()}-$i",
                    tag,
                    titles[i % 10] +
                        if (i >=
                            10
                        ) {
                            " 2"
                        } else {
                            ""
                        },
                    "${poolChannel.getValue(tag)} ${i % 7}",
                )
            }
        }

    private suspend fun FlowNeuroEngine.history() {
        for (i in 0 until 60) {
            watch(video("mc-$i", "MINECRAFT", minecraftTitles[i % 8].format(i / 8 + 1), minecraftChannels[i % 4]))
            if (i % 2 == 0) {
                val c = i / 2
                watch(video("cook-$c", "COOKING", cookingTitles[c % 6].format(c / 6 + 1), cookingChannels[c % 3]))
            }
            if (i == 30) watch(video("mc-tournament", "MINECRAFT", "DOMINATING THIS TOURNAMENT", "Block Builders"), 1f)
        }
    }

    @Test
    fun `rare word trace - report`() {
        val report =
            runBlocking {
                val engine = NeuroLearningBenchmark.engine()
                engine.history()
                engine.resetSession()
                val brain = engine.getBrainSnapshot()
                buildString {
                    appendLine("ULTRA RARE WORD TRACE (one rank of the rare-word pool after the history)")
                    val trace = RankTrace()
                    val ranked = engine.rank(pool(), emptySet(), trace = trace)
                    ranked.take(25).forEachIndexed { i, v ->
                        val unrelated = if (trace.isPadding(v.id)) " unrelated" else ""
                        appendLine("  #%02d %-10s %-9s%s  %s".format(i + 1, family[v.id], trace.phases[v.id], unrelated, v.title))
                    }
                    appendLine("TASTE SIMILARITY BY FAMILY (mean cosine of the blended taste with each pool video)")
                    val tokenizer = NeuroTokenizer()
                    val idf = IdfSnapshot(brain.idfWordFrequency, brain.idfTotalDocuments)
                    val taste = NeuroVectorMath.PreparedVector(NeuroVectorMath.blend(brain.globalVector, brain.recentVector))
                    val interests = NeuroVectorMath.PreparedVector(brain.interests)
                    pool().groupBy { family[it.id] }.forEach { (tag, videos) ->
                        val vectors = videos.map { tokenizer.extractFeatures(it, idf) }
                        val cosine = vectors.map { NeuroVectorMath.calculateCosineSimilarity(taste, it) }.average()
                        val related = vectors.map { NeuroVectorMath.topicSimilarity(interests, it, tokenizer::specificity) }.average()
                        appendLine("  %-10s taste %.4f  interest %.4f".format(tag, cosine, related))
                    }
                    val sample = pool().first { family[it.id] == "TOURNAMENT" }
                    appendLine("ONE TOURNAMENT VIDEO'S VECTOR (${sample.title})")
                    tokenizer.extractFeatures(sample, idf).topics.entries.sortedByDescending { it.value }.forEach { (k, w) ->
                        appendLine("  %-24s %.3f  learned %.4f".format(k, w, brain.globalVector.topics[k] ?: 0.0))
                    }
                    val mc = pool().first { family[it.id] == "MINECRAFT" }
                    appendLine("ONE MINECRAFT VIDEO'S VECTOR (${mc.title})")
                    tokenizer.extractFeatures(mc, idf).topics.entries.sortedByDescending { it.value }.forEach { (k, w) ->
                        appendLine("  %-24s %.3f  learned %.4f".format(k, w, brain.globalVector.topics[k] ?: 0.0))
                    }
                    appendLine("STRONGEST LEARNED TOPICS (weight, videos and channels behind it)")
                    brain.globalVector.topics.entries.sortedByDescending { it.value }.take(30).forEach { (k, w) ->
                        val e = brain.topicEvidence[k]
                        appendLine("  %-24s %.4f  videos %d  channels %d".format(k, w, e?.videoIds?.size ?: 0, e?.channelIds?.size ?: 0))
                    }
                    val tour = brain.topicEvidence["tournament"]
                    appendLine("TOURNAMENT EVIDENCE")
                    appendLine("  $tour")
                    appendLine("DISCOVERY QUERIES (three refreshes)")
                    repeat(3) { round ->
                        engine.generateDiscoveryQueries(resetDepth = round == 0).forEach { appendLine("  [$round] $it") }
                    }
                    engine.shutdown()
                }
            }
        println(report)
        val out = File("build/reports/ultra-benchmark").apply { mkdirs() }
        File(out, "rare-word-trace.txt").writeText(report)
    }
}
