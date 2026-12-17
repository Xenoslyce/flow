package io.github.aedev.flow.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.player.queue.QueueOccurrence
import io.github.aedev.flow.player.radio.MusicRadioSession
import io.github.aedev.flow.player.radio.RadioCopySwitch
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioLanes
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import io.github.aedev.flow.player.radio.YouTubeRadioFeed
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RadioOccurrenceWorkloadTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val scopes = ArrayList<CoroutineScope>()

    private fun track(
        id: String,
        title: String = id,
    ) = MusicTrack(videoId = id, title = title, artist = "Artist", thumbnailUrl = "", duration = 180)

    private fun field(
        owner: Any,
        name: String,
    ) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun <T> state(name: String): MutableStateFlow<T> =
        field(EnhancedMusicPlayerManager, name).get(EnhancedMusicPlayerManager) as MutableStateFlow<T>

    private fun store(): RadioReasonOccurrences =
        field(EnhancedMusicPlayerManager, "radioOccurrences").get(EnhancedMusicPlayerManager) as RadioReasonOccurrences

    @Suppress("UNCHECKED_CAST")
    private fun storePoolSlots(store: RadioReasonOccurrences): List<RadioReasonSlot> =
        (field(store, "pool").get(store) as List<RadioReasonSlot>).toList()

    private fun shadowEntries(): List<QueueOccurrence> {
        val tracker = field(EnhancedMusicPlayerManager, "queueShadowTracker").get(EnhancedMusicPlayerManager) ?: return emptyList()
        val model = field(tracker, "model").get(tracker) ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        return model.javaClass.getMethod("entries").invoke(model) as List<QueueOccurrence>
    }

    private fun installPlayer() {
        val player = mockk<Player>(relaxed = true)
        every { player.mediaItemCount } answers { EnhancedMusicPlayerManager.queue.value.size }
        every { player.getMediaItemAt(any()) } answers {
            val index = firstArg<Int>()
            val id =
                EnhancedMusicPlayerManager.queue.value
                    .getOrNull(index)
                    ?.videoId
                    .orEmpty()
            MediaItem.Builder().setMediaId(id).build()
        }
        every { player.currentMediaItemIndex } answers { EnhancedMusicPlayerManager.currentQueueIndex.value }
        every { player.currentPosition } returns 0L
        field(EnhancedMusicPlayerManager, "player").set(EnhancedMusicPlayerManager, player)
    }

    private fun newSession(): MusicRadioSession {
        val scope = CoroutineScope(SupervisorJob() + dispatcher).also(scopes::add)
        val stations = mockk<StationEngine>(relaxed = true) { every { active } returns MutableStateFlow(false) }
        return MusicRadioSession(
            scope = scope,
            feed = mockk<YouTubeRadioFeed>(relaxed = true),
            lanes = mockk<RadioLanes>(relaxed = true),
            brain = mockk<MusicBrainEngine>(relaxed = true),
            stations = stations,
            host =
                object : MusicRadioSession.Host {
                    override val player: Player? = null

                    override fun listenId(mediaId: String): String = mediaId
                },
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun addedIds(session: MusicRadioSession): MutableList<String> = field(session, "addedIds").get(session) as MutableList<String>

    private fun applyTunedPool(session: MusicRadioSession) {
        MusicRadioSession::class.java
            .getDeclaredMethod("applyTunedPool")
            .apply { isAccessible = true }
            .invoke(session)
    }

    private fun resetManager() {
        field(EnhancedMusicPlayerManager, "player").set(EnhancedMusicPlayerManager, null)
        field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, null)
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())
    }

    private fun seedQueue(queue: List<MusicTrack>) {
        EnhancedMusicPlayerManager.updateQueue(queue)
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = queue.first()
    }

    private fun assertBounded(
        expectedQueueSize: Int,
        expectedPoolSize: Int,
    ) {
        val store = store()
        val queueSlots = store.queueSlots()
        val poolSlots = storePoolSlots(store)
        assertThat(queueSlots).hasSize(expectedQueueSize)
        assertThat(poolSlots).hasSize(expectedPoolSize)
        val ids = queueSlots.map { it.id } + poolSlots.map { it.id }
        assertThat(ids.toSet()).hasSize(ids.size)
        val activeIds = (queueSlots.map { it.track.videoId } + poolSlots.map { it.track.videoId }).toSet()
        assertThat(activeIds).containsAtLeastElementsIn(EnhancedMusicPlayerManager.radioReasons.value.keys)
        assertThat(shadowEntries().map { it.track.videoId }).isEqualTo(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
        assertThat(EnhancedMusicPlayerManager.queue.value).hasSize(expectedQueueSize)
        assertThat(EnhancedMusicPlayerManager.automixItems.value).hasSize(expectedPoolSize)
    }

    @Before
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        Dispatchers.setMain(dispatcher)
        resetManager()
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        resetManager()
        Dispatchers.resetMain()
        unmockkStatic(Uri::class)
    }

    @Test
    fun `large queue append and trim workload`() {
        seedQueue(listOf(track("current", "current")))
        val additions = 2_500
        val removals = 1_250
        val addStarted = System.nanoTime()
        repeat(additions) { index -> EnhancedMusicPlayerManager.addToQueue(track("w-$index", "w-$index")) }
        val addMs = (System.nanoTime() - addStarted) / 1_000_000.0
        assertBounded(additions + 1, 0)
        val removeStarted = System.nanoTime()
        repeat(removals) {
            val size = EnhancedMusicPlayerManager.queue.value.size
            assertThat(EnhancedMusicPlayerManager.removeFromQueue(size - 1)).isNotNull()
        }
        val removeMs = (System.nanoTime() - removeStarted) / 1_000_000.0
        assertBounded(additions + 1 - removals, 0)
        println(
            "WORKLOAD[queue-append-remove] additions=$additions removals=$removals " +
                "addMs=${"%.2f".format(addMs)} removeMs=${"%.2f".format(removeMs)}",
        )
    }

    @Test
    fun `repeated reason and pool churn stays bounded`() {
        seedQueue(List(200) { i -> track("q-$i", "q-$i") })
        val initialPool = List(100) { i -> track("p-$i", "p-$i") }
        EnhancedMusicPlayerManager.updateAutomixItems(initialPool, artistCap = Int.MAX_VALUE)
        val started = System.nanoTime()
        for (index in initialPool.indices) {
            val id = initialPool[index].videoId
            EnhancedMusicPlayerManager.addRadioReasons(
                mapOf(id to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, about = "pool-$index")),
            )
        }
        val cycles = 500
        var created = 0
        repeat(cycles) { cycle ->
            val poolId = "p-${cycle % 100}"
            EnhancedMusicPlayerManager.removeAutomixItem(poolId)
            val replacement = track("p-$poolId-$created", "p-$poolId-$created")
            created++
            EnhancedMusicPlayerManager.appendAutomixItems(listOf(replacement), artistCap = Int.MAX_VALUE)
            EnhancedMusicPlayerManager.addRadioReasons(
                mapOf(replacement.videoId to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO, about = "cycle-$cycle")),
            )
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
        val poolSize = EnhancedMusicPlayerManager.automixItems.value.size
        assertThat(poolSize).isAtMost(100)
        assertBounded(200, poolSize)
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.size).isEqualTo(poolSize)
        println(
            "WORKLOAD[reason-pool-churn] cycles=$cycles queue=200 pool=$poolSize " +
                "elapsedMs=${"%.2f".format(elapsedMs)} storeSlots=${store().queueSlots().size + storePoolSlots(store()).size}",
        )
    }

    @Test
    fun `copy switch churn stays bounded and consistent`() {
        installPlayer()
        val radioY = track("cy", "radio Y")
        val manualY = track("cy", "manual Y")
        seedQueue(listOf(radioY, manualY))
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf(
                "cy" to
                    RadioWhy(
                        RadioLane.SOUNDCLOUD,
                        RadioSignal.RELATED,
                        playedFrom = RadioLane.FILES,
                        original = track("cx", "copy X"),
                    ),
            ),
        )
        val switches = 1_000
        val started = System.nanoTime()
        repeat(switches) { index ->
            val id = if (index % 2 == 0) "cy" else "cx"
            assertThat(RadioCopySwitch.switch(id)).isTrue()
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
        assertBounded(2, 0)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("cy", "cy").inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("cy")
        assertThat(
            EnhancedMusicPlayerManager.radioReasons.value
                .getValue("cy")
                .original
                ?.videoId,
        ).isEqualTo("cx")
        println("WORKLOAD[copy-switch-churn] switches=$switches elapsedMs=${"%.2f".format(elapsedMs)}")
    }

    @Test
    fun `tune removes many radio picks while preserving manual queue`() {
        seedQueue(listOf(track("current", "current")) + List(1_500) { i -> track("m-$i", "m-$i") })
        val session = newSession()
        val radioPool = List(10) { i -> track("r-$i", "r-$i") }
        EnhancedMusicPlayerManager.updateAutomixItems(radioPool, artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(
            radioPool.associate { it.videoId to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO) },
        )
        radioPool.forEach { track ->
            EnhancedMusicPlayerManager.addAutomixTrackToQueue(track, radioOwned = true)
            addedIds(session).add(track.videoId)
        }
        assertThat(EnhancedMusicPlayerManager.queue.value).hasSize(1_511)
        val started = System.nanoTime()
        applyTunedPool(session)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000.0
        assertBounded(1_501, 0)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).isEqualTo(
            listOf("current") + List(1_500) { i -> "m-$i" },
        )
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("r-0")
        println("WORKLOAD[tune-large-batch] removed=10 remaining=1501 elapsedMs=${"%.2f".format(elapsedMs)}")
    }
}
