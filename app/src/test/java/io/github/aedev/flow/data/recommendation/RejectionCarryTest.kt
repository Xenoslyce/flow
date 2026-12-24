package io.github.aedev.flow.data.recommendation

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Fork (#66 B.6): blocks and "Not interested" marks reach a new phone without the engine. */
class RejectionCarryTest {
    private val dir = Files.createTempDirectory("carry").toFile()

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private val hides =
        CarriedRejections(
            blockedChannels = setOf("UCblocked"),
            blockedTopics = setOf("asmr"),
            suppressedVideoIds = mapOf("dQw4w9WgXcQ" to 1_766_000_000_000L),
            suppressedChannels = mapOf("UCsoft" to 1_766_000_100_000L),
        )

    @Test
    fun `what a brain hides is written and read back`() {
        val file = File(dir, "datastore/${RejectionCarry.FILE_NAME}")
        val brain = hides.seed().copy(totalInteractions = 40, preferredTopics = setOf("jazz"))

        assertThat(RejectionCarry.write(file, CarriedRejections.of(brain))).isTrue()
        assertThat(RejectionCarry.read(file)).isEqualTo(hides)
        assertThat(File(dir, "datastore/${RejectionCarry.FILE_NAME}.partial").exists()).isFalse()
    }

    @Test
    fun `a seeded brain hides the same things and has learned nothing`() {
        val seeded = hides.seed()

        assertThat(seeded.blockedChannels).containsExactly("UCblocked")
        assertThat(seeded.blockedTopics).containsExactly("asmr")
        assertThat(seeded.suppressedVideoIds).containsExactly("dQw4w9WgXcQ", 1_766_000_000_000L)
        assertThat(seeded.suppressedChannels).containsExactly("UCsoft", 1_766_000_100_000L)
        assertThat(seeded.totalInteractions).isEqualTo(0)
        assertThat(seeded.hasCompletedOnboarding).isFalse()
        assertThat(seeded.preferredTopics).isEmpty()
    }

    @Test
    fun `a missing or unreadable file carries nothing`() {
        assertThat(RejectionCarry.read(File(dir, "missing.json"))).isNull()
        val broken = File(dir, "broken.json").apply { writeText("{not json") }
        assertThat(RejectionCarry.read(broken)).isNull()
        assertThat(CarriedRejections().isEmpty).isTrue()
        assertThat(hides.isEmpty).isFalse()
    }
}
