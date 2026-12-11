package io.github.aedev.flow.data.recommendation.eval

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.recommendation.FlowNeuroEngine
import io.github.aedev.flow.data.recommendation.eval.NeuroLearningBenchmark.watch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import kotlin.math.ln

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): does one incidental title word become a standing
 * interest? Upstream issue #2735 describes it: a Minecraft viewer watches one video titled
 * "DOMINATING THIS TOURNAMENT" and Home fills with chess, football and esports tournaments, because
 * the history is the document-frequency corpus, so the word the viewer watches most weighs least and
 * a word seen once weighs most.
 *
 * It drives the real [FlowNeuroEngine] the way [NeuroLearningBenchmark] does and reports
 * position-weighted top-20 shares of a fixed candidate pool:
 *  - after the history: off-subject tournaments (lower is better) and Minecraft (higher is better);
 *  - after five days of accidental taps, where the viewer opens the highest ranked off-subject
 *    tournament when it reaches the top 10 and leaves at 30%: the same two shares;
 *  - a control, where the viewer means it and watches six chess videos through: chess should rise,
 *    so a fix must not stop a real new interest from being learned.
 * Writes app/build/reports/ultra-benchmark/rare-word.txt.
 */
class UltraRareWordBenchmarkTest {
    private enum class Family { MINECRAFT, COOKING, TOURNAMENT, CHESS, OTHER }

    private val families = HashMap<String, Family>()

    private fun video(
        id: String,
        family: Family,
        title: String,
        channel: String,
    ): Video {
        families[id] = family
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

    private fun minecraft(i: Int) =
        video(
            "mc-$i",
            Family.MINECRAFT,
            minecraftTitles[i % minecraftTitles.size].format(i / minecraftTitles.size + 1),
            minecraftChannels[
                i %
                    4,
            ],
        )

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

    private fun cooking(i: Int) =
        video("cook-$i", Family.COOKING, cookingTitles[i % cookingTitles.size].format(i / cookingTitles.size + 1), cookingChannels[i % 3])

    /** The one Minecraft video whose title says nothing about Minecraft. */
    private val incidental = video("mc-tournament", Family.MINECRAFT, "DOMINATING THIS TOURNAMENT", "Block Builders")

    private val poolMinecraft =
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
        )
    private val poolCooking =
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
        )
    private val poolTournament =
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
        )
    private val poolChess =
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
        )
    private val poolOther =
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
        )

    /** Every ranking draws from this: 20 unseen videos per family, from channels never watched. */
    private fun pool(): List<Video> =
        (0 until 20).flatMap { i ->
            listOf(
                video("pool-mc-$i", Family.MINECRAFT, poolMinecraft[i % 10] + if (i >= 10) " 2" else "", "Mine Weekly ${i % 7}"),
                video("pool-cook-$i", Family.COOKING, poolCooking[i % 10] + if (i >= 10) " 2" else "", "Kitchen Club ${i % 7}"),
                video("pool-tour-$i", Family.TOURNAMENT, poolTournament[i % 10] + if (i >= 10) " 2" else "", "Sport Desk ${i % 7}"),
                video("pool-chess-$i", Family.CHESS, poolChess[i % 10] + if (i >= 10) " 2" else "", "Chess Corner ${i % 7}"),
                video("pool-other-$i", Family.OTHER, poolOther[i % 10] + if (i >= 10) " 2" else "", "Daily Mix ${i % 7}"),
            )
        }

    /** Months of watching: 60 Minecraft and 30 cooking, interleaved, with the incidental title in the middle. */
    private suspend fun FlowNeuroEngine.history() {
        for (i in 0 until 60) {
            watch(minecraft(i))
            if (i % 2 == 0) watch(cooking(i / 2))
            if (i == 30) watch(incidental, 1f)
        }
    }

    private suspend fun FlowNeuroEngine.ranked(): List<Video> = rank(pool(), emptySet())

    private suspend fun FlowNeuroEngine.share(family: Family): Double {
        var hits = 0.0
        var total = 0.0
        repeat(RANK_RUNS) {
            ranked().take(TOP_N).forEachIndexed { position, video ->
                val gain = 1.0 / ln(position + 2.0)
                total += gain
                if (families[video.id] == family) hits += gain
            }
        }
        return hits / total
    }

    data class Result(
        val tournamentAfterHistory: Double,
        val minecraftAfterHistory: Double,
        val accidentalTaps: Int,
        val tournamentAfterTaps: Double,
        val minecraftAfterTaps: Double,
        val chessBefore: Double,
        val chessAfterMeaning: Double,
        val tournamentWeight: Double,
        val minecraftWeight: Double,
    )

    private fun measure(): Result =
        runBlocking {
            val engine = NeuroLearningBenchmark.engine()
            engine.history()
            engine.resetSession()
            val brain = engine.getBrainSnapshot()
            val tournamentAfterHistory = engine.share(Family.TOURNAMENT)
            val minecraftAfterHistory = engine.share(Family.MINECRAFT)
            var taps = 0
            repeat(DAYS) {
                val tapped = engine.ranked().take(10).firstOrNull { families[it.id] == Family.TOURNAMENT }
                if (tapped != null) {
                    engine.watch(tapped, percent = 0.3f)
                    taps++
                }
                engine.resetSession()
            }
            val result =
                Result(
                    tournamentAfterHistory = tournamentAfterHistory,
                    minecraftAfterHistory = minecraftAfterHistory,
                    accidentalTaps = taps,
                    tournamentAfterTaps = engine.share(Family.TOURNAMENT),
                    minecraftAfterTaps = engine.share(Family.MINECRAFT),
                    chessBefore = 0.0,
                    chessAfterMeaning = 0.0,
                    tournamentWeight =
                        brain.globalVector.topics
                            .filterKeys { it.contains("tournament") }
                            .values
                            .sum(),
                    minecraftWeight =
                        brain.globalVector.topics
                            .filterKeys { it.contains("minecraft") }
                            .values
                            .sum(),
                )
            engine.shutdown()

            val meaning = NeuroLearningBenchmark.engine()
            meaning.history()
            meaning.resetSession()
            val chessBefore = meaning.share(Family.CHESS)
            val chessWatched =
                listOf(
                    "Chess opening principles for beginners",
                    "Chess endgame lessons: rook endings",
                    "Chess tactics: forks and pins",
                    "Chess middlegame: attacking the king",
                    "Chess opening: the Italian game",
                    "Chess endgame: opposition explained",
                )
            chessWatched.forEachIndexed { i, title -> meaning.watch(video("chess-$i", Family.CHESS, title, "Chess School"), 1f) }
            meaning.resetSession()
            result.copy(chessBefore = chessBefore, chessAfterMeaning = meaning.share(Family.CHESS)).also { meaning.shutdown() }
        }

    private fun render(r: Result): String =
        buildString {
            appendLine("ULTRA RARE WORD BENCHMARK (#2735; position-weighted top-$TOP_N shares over $RANK_RUNS ranks)")
            appendLine("HISTORY (60 Minecraft, 30 cooking, one Minecraft video titled DOMINATING THIS TOURNAMENT)")
            appendLine("  tournamentShare          = %.3f".format(r.tournamentAfterHistory))
            appendLine("  minecraftShare           = %.3f".format(r.minecraftAfterHistory))
            appendLine("  tournament weight        = %.3f".format(r.tournamentWeight))
            appendLine("  minecraft weight         = %.3f".format(r.minecraftWeight))
            appendLine("ACCIDENTAL TAPS ($DAYS days, the top off-subject tournament in the top 10 opened, left at 30%)")
            appendLine("  taps                     = ${r.accidentalTaps}")
            appendLine("  tournamentShare          = %.3f".format(r.tournamentAfterTaps))
            appendLine("  minecraftShare           = %.3f".format(r.minecraftAfterTaps))
            appendLine("MEANT (the same history, then six chess videos watched through)")
            appendLine("  chessShare before        = %.3f".format(r.chessBefore))
            appendLine("  chessShare after         = %.3f".format(r.chessAfterMeaning))
        }

    @Test
    fun `rare word benchmark - report`() {
        val result = measure()
        val report = render(result)
        println(report)
        val out = File("build/reports/ultra-benchmark").apply { mkdirs() }
        File(out, "rare-word.txt").writeText(report)
        // A report, not a floor: the shares only have to be shares.
        listOf(result.tournamentAfterHistory, result.minecraftAfterHistory, result.tournamentAfterTaps, result.chessAfterMeaning)
            .forEach {
                assertThat(it).isAtLeast(0.0)
                assertThat(it).isAtMost(1.0)
            }
    }

    private companion object {
        const val RANK_RUNS = 12
        const val TOP_N = 20
        const val DAYS = 5
    }
}
