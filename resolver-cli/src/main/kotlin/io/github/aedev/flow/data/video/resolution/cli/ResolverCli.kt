package io.github.aedev.flow.data.video.resolution.cli

import io.github.aedev.flow.data.video.resolution.FixtureFileSource
import io.github.aedev.flow.data.video.resolution.FixtureSource
import io.github.aedev.flow.data.video.resolution.FixtureStudy
import java.nio.file.Path

class FixtureClasspathSource : FixtureSource {
    override fun readText(relativePath: String): String {
        val stream =
            javaClass.classLoader.getResourceAsStream("fixtures/$relativePath")
                ?: error("missing fixture resource $relativePath")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}

fun main(args: Array<String>) {
    var fixtures: Path? = null
    var order = "forward"
    var index = 0
    while (index < args.size) {
        when (args[index]) {
            "--fixtures" -> {
                require(index + 1 < args.size) { "--fixtures requires a path" }
                fixtures = Path.of(args[index + 1])
                index += 2
            }

            "--order" -> {
                require(index + 1 < args.size) { "--order requires forward|reverse" }
                order = args[index + 1]
                index += 2
            }

            else -> {
                error("unknown argument ${args[index]}")
            }
        }
    }
    val source: FixtureSource = fixtures?.let { FixtureFileSource(it) } ?: FixtureClasspathSource()
    val result = FixtureStudy.runStudy(source, order = order, checkTruth = true)
    println("order=${result.order}")
    println("cases=${result.casesRun}")
    println("truthRows=${result.truthRows} matched=${result.matched}")
    println("candidateAssetsResolved=${result.candidateAssets}")
    println("referenceObservations=0 (fixture harness target absent; not simulated)")
    for (mismatch in result.mismatches) println("MISMATCH $mismatch")
    check(result.mismatches.isEmpty() && result.matched == result.truthRows) {
        "shared resolver CLI truth mismatch"
    }
    println("PASS shared resolver library CLI matches independent truth on all ${result.truthRows} synthetic fixtures")
}
