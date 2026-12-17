package io.github.aedev.flow.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.QueuePersistence
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.player.queue.QueueOccurrence
import io.github.aedev.flow.player.queue.QueueProjection
import io.github.aedev.flow.player.queue.QueueShadowTracker
import io.github.aedev.flow.player.radio.MusicRadioSession
import io.github.aedev.flow.player.radio.RadioCopySwitch
import io.github.aedev.flow.player.radio.RadioLane
import io.github.aedev.flow.player.radio.RadioLanes
import io.github.aedev.flow.player.radio.RadioPick
import io.github.aedev.flow.player.radio.RadioSignal
import io.github.aedev.flow.player.radio.RadioWhy
import io.github.aedev.flow.player.radio.YouTubeRadioFeed
import io.mockk.coEvery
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.suspendCoroutine

/**
 * Local deterministic differential verification (2026-12-17): the queue occurrence shadow and
 * the legacy manager/radio/reason surface are driven through duplicate manual/radio adds,
 * play-next, shuffle, copy substitution, tune, stale publish cancellation, restore and stale
 * reason cleanup.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QueueDifferentialVerificationTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val scopes = ArrayList<CoroutineScope>()

    private fun track(
        id: String,
        title: String = id,
        artist: String = "Artist",
    ) = MusicTrack(videoId = id, title = title, artist = artist, thumbnailUrl = "", duration = 180)

    private fun field(
        owner: Any,
        name: String,
    ) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun <T> state(name: String): MutableStateFlow<T> =
        field(EnhancedMusicPlayerManager, name).get(EnhancedMusicPlayerManager) as MutableStateFlow<T>

    private fun shadowEntries(): List<QueueOccurrence> {
        val tracker = field(EnhancedMusicPlayerManager, "queueShadowTracker").get(EnhancedMusicPlayerManager) ?: return emptyList()
        val model = field(tracker, "model").get(tracker) ?: return emptyList()
        @Suppress("UNCHECKED_CAST")
        return model.javaClass.getMethod("entries").invoke(model) as List<QueueOccurrence>
    }

    private fun seedManager(
        queue: List<MusicTrack>,
        currentIndex: Int = 0,
    ) {
        EnhancedMusicPlayerManager.updateQueue(queue)
        state<MusicTrack?>("_currentTrack").value = queue[currentIndex]
        state<Int>("_currentQueueIndex").value = currentIndex
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
    }

    private fun installPlayer(): Player {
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
        return player
    }

    private fun assertShadowProjectionAndTitlesMatch() {
        val queue = EnhancedMusicPlayerManager.queue.value
        val entries = shadowEntries()
        assertThat(entries.map { it.track.videoId }).isEqualTo(queue.map { it.videoId })
        assertThat(entries.map { it.track.title }).isEqualTo(queue.map { it.title })
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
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

    private fun runsField(session: MusicRadioSession): Any = field(session, "runs").get(session)!!

    private fun generation(session: MusicRadioSession): Long =
        runsField(session).javaClass.getMethod("generation").invoke(runsField(session)) as Long

    private fun invalidateRuns(session: MusicRadioSession): Long =
        runsField(session).javaClass.getMethod("invalidate").invoke(runsField(session)) as Long

    private fun applyTunedPool(session: MusicRadioSession) {
        MusicRadioSession::class.java
            .getDeclaredMethod("applyTunedPool")
            .apply { isAccessible = true }
            .invoke(session)
    }

    private suspend fun callPrivateSuspend(
        owner: Any,
        name: String,
        vararg args: Any?,
    ): Any? =
        suspendCoroutine { continuation ->
            val method =
                owner.javaClass.declaredMethods.firstOrNull {
                    it.name == name &&
                        it.parameterCount == args.size + 1 &&
                        Continuation::class.java.isAssignableFrom(it.parameterTypes.last())
                } ?: error("missing suspend method $name(${args.size}) on ${owner.javaClass.name}")
            method.isAccessible = true
            val result = method.invoke(owner, *(args.toList() + continuation).toTypedArray())
            if (result !== COROUTINE_SUSPENDED) continuation.resumeWith(Result.success(result))
        }

    @Before
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        Dispatchers.setMain(dispatcher)
        field(EnhancedMusicPlayerManager, "player").set(EnhancedMusicPlayerManager, null)
        field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, null)
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        field(EnhancedMusicPlayerManager, "player").set(EnhancedMusicPlayerManager, null)
        field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, null)
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())
        Dispatchers.resetMain()
        unmockkStatic(Uri::class)
    }

    @Test
    fun `duplicate adds play-next undo restore and copy switch keep shadow aligned`() {
        val c = track("c", "current")
        val radioX = track("x", "radio X")
        val manualX = track("x", "manual X")
        val tail = track("t", "tail")
        seedManager(listOf(c, radioX, manualX, tail), currentIndex = 0)
        assertShadowProjectionAndTitlesMatch()

        EnhancedMusicPlayerManager.addToQueue(track("a", "manual A"))
        EnhancedMusicPlayerManager.playNext(track("p", "play-next P"))
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
            .containsExactly("c", "p", "x", "x", "t", "a")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()

        val removed = EnhancedMusicPlayerManager.removeFromQueue(2)!!
        assertThat(removed.track.title).isEqualTo("radio X")
        EnhancedMusicPlayerManager.addToQueue(track("e", "extra tail"))
        EnhancedMusicPlayerManager.restoreToQueue(removed)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "play-next P", "radio X", "manual X", "tail", "manual A", "extra tail")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()

        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, original = track("xalt", "alt X"))),
        )
        installPlayer()
        assertThat(RadioCopySwitch.switch("x")).isTrue()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId })
            .containsExactly("c", "p", "xalt", "x", "t", "a", "e")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `shuffle projection stays aligned while duplicate video ids are present`() {
        val c = track("c", "current")
        seedManager(listOf(c, track("x", "radio X"), track("x", "manual X"), track("y", "Y")), currentIndex = 0)
        repeat(5) {
            EnhancedMusicPlayerManager.shuffleQueue()
            val queue = EnhancedMusicPlayerManager.queue.value
            assertThat(queue.first().videoId).isEqualTo("c")
            assertThat(queue.map { it.videoId }).containsExactly("c", "x", "x", "y")
            assertThat(shadowEntries().map { it.track.videoId }).isEqualTo(queue.map { it.videoId })
            assertThat(shadowEntries().map { it.track.title }).isEqualTo(queue.map { it.title })
            assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
        }
    }

    @Test
    fun `shuffle keeps duplicate occurrence metadata in shadow`() {
        val tracker = QueueShadowTracker()
        val current = track("c", "current")
        val radio = track("x", "radio X")
        val manual = track("x", "manual X")
        tracker.replaceAll(listOf(current, radio, manual))
        val actual = listOf(current, manual, radio)

        tracker.shuffled(actual)

        val model = field(tracker, "model").get(tracker)!!

        @Suppress("UNCHECKED_CAST")
        val entries = model.javaClass.getMethod("entries").invoke(model) as List<QueueOccurrence>
        assertThat(tracker.driftCount).isEqualTo(0)
        assertThat(QueueProjection.compare(entries, actual).matches).isTrue()
        assertThat(entries.map { it.track.title }).isEqualTo(actual.map { it.title })
    }

    @Test
    fun `explicit shuffle permutation keeps duplicate occurrence metadata in shadow`() {
        val tracker = QueueShadowTracker()
        val current = track("c", "current")
        val radio = track("x", "radio X")
        val manual = track("x", "manual X")
        tracker.replaceAll(listOf(current, radio, manual))
        val actual = listOf(current, manual, radio)

        tracker.shuffled(actual, "shuffleQueue", permutation = listOf(0, 2, 1))

        val model = field(tracker, "model").get(tracker)!!

        @Suppress("UNCHECKED_CAST")
        val entries = model.javaClass.getMethod("entries").invoke(model) as List<QueueOccurrence>
        assertThat(tracker.driftCount).isEqualTo(0)
        assertThat(entries.map { it.track.title }).isEqualTo(listOf("current", "manual X", "radio X"))
    }

    @Test
    fun `tune pool removes only the radio occurrence and keeps manual duplicate`() {
        val c = track("c", "current")
        val radioX = track("x", "radio X")
        val manualX = track("x", "manual X")
        val tail = track("t", "tail")
        seedManager(listOf(c, radioX, manualX, tail), currentIndex = 0)
        val new1 = track("n1", "new 1", artist = "Artist One")
        val new2 = track("n2", "new 2", artist = "Artist Two")
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(new1, new2))
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        val session = newSession()
        addedIds(session).add("x")

        applyTunedPool(session)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "manual X", "tail", "new 1", "new 2")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `tune does not keep stale reason for removed radio pick`() {
        val c = track("c", "current")
        val radioX = track("x", "radio X")
        seedManager(listOf(c, radioX, track("t", "tail")), currentIndex = 0)
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(track("n1", "new 1", artist = "Artist One")))
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf(
                "x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED),
                "n1" to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO),
            ),
        )
        val session = newSession()
        addedIds(session).add("x")

        applyTunedPool(session)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).doesNotContain("x")
        assertShadowProjectionAndTitlesMatch()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("n1")
    }

    @Test
    fun `copy switch does not leave stale reason on manual duplicate`() {
        val radioY = track("cy", "radio Y")
        val manualY = track("cy", "manual Y")
        seedManager(listOf(radioY, manualY), currentIndex = 0)
        installPlayer()
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf("cy" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, original = track("cx", "copy X"))),
        )

        assertThat(RadioCopySwitch.switch("cy")).isTrue()

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("cx", "cy").inOrder()
        assertShadowProjectionAndTitlesMatch()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("cy")
    }

    @Test
    fun `re-added manual occurrence does not resurrect stale reason`() {
        val c = track("c", "current")
        seedManager(listOf(c, track("x", "radio X")), currentIndex = 0)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        assertThat(EnhancedMusicPlayerManager.radioReasons.value).containsKey("x")

        assertThat(EnhancedMusicPlayerManager.removeFromQueue(1)).isNotNull()
        EnhancedMusicPlayerManager.addToQueue(track("x", "manual X"))
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())

        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
    }

    @Test
    fun `stale publish after tune invalidation drops without queue or reason changes`() {
        val c = track("c", "current")
        seedManager(listOf(c), currentIndex = 0)
        val oldPick = track("oldp", "old pool")
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(oldPick))
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("oldp" to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO)))
        val session = newSession()
        val staleGeneration = generation(session)
        invalidateRuns(session)

        runBlocking {
            callPrivateSuspend(
                session,
                "publish",
                listOf(RadioPick(track("stale", "stale pick"), RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO))),
                true,
                2,
                staleGeneration,
            )
        }

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("c")
        assertThat(EnhancedMusicPlayerManager.automixItems.value.map { it.videoId }).containsExactly("oldp")
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("oldp")
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `restore saved queue rebuilds shadow and prunes old reasons`() =
        runBlocking<Unit> {
            val old = track("old", "old")
            seedManager(listOf(old), currentIndex = 0)
            EnhancedMusicPlayerManager.addRadioReasons(
                mapOf(
                    "old" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED),
                    "ghost" to RadioWhy(RadioLane.FILES, RadioSignal.SAME_ARTIST),
                ),
            )
            val restoredQueue = listOf(track("b", "B"), track("c", "C"), track("a", "A"))
            val saved =
                QueuePersistence.QueueState(
                    queue = restoredQueue,
                    currentIndex = 2,
                    currentPosition = 12_000L,
                    currentTrackId = "a",
                    shuffleEnabled = true,
                    repeatMode = 1,
                    savedAt = 1L,
                    automix = listOf(track("pool", "P")),
                    radioCopies =
                        mapOf(
                            "c" to
                                QueuePersistence.SavedRadioCopy(
                                    original = track("z", "Z copy"),
                                    playedFrom = "FILES",
                                    lane = "SOUNDCLOUD",
                                    signal = "RELATED",
                                ),
                        ),
                )
            val persistence = mockk<QueuePersistence>(relaxed = true)
            coEvery { persistence.restoreQueue() } returns saved
            field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, persistence)

            callPrivateSuspend(EnhancedMusicPlayerManager, "restoreSavedQueue")

            assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("b", "c", "a").inOrder()
            assertShadowProjectionAndTitlesMatch()
            assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("c")
            assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsNoneOf("old", "ghost")
            assertThat(
                EnhancedMusicPlayerManager.radioReasons.value
                    .getValue("c")
                    .original
                    ?.videoId,
            ).isEqualTo("z")
            assertThat(EnhancedMusicPlayerManager.automixItems.value.map { it.videoId }).contains("pool")
            assertThat(EnhancedMusicPlayerManager.shuffleEnabled.value).isTrue()
            assertThat(EnhancedMusicPlayerManager.currentTrack.value?.videoId).isEqualTo("a")
        }

    @Test
    fun `tune keeps manual duplicate when manual is first and removes the radio occurrence`() {
        val c = track("c", "current")
        val radioX = track("x", "radio X")
        val manualX = track("x", "manual X")
        val tail = track("t", "tail")
        seedManager(listOf(c, radioX, manualX, tail), currentIndex = 0)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        EnhancedMusicPlayerManager.moveMediaItem(2, 1)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "manual X", "radio X", "tail")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(track("n1", "new 1", artist = "Artist One")))
        val session = newSession()
        addedIds(session).add("x")

        applyTunedPool(session)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "manual X", "tail", "new 1")
            .inOrder()
        assertShadowProjectionAndTitlesMatch()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
    }

    @Test
    fun `removing manual duplicate preserves radio occurrence reason and owner removal prunes it`() {
        val c = track("c", "current")
        val radioX = track("x", "radio X")
        val manualX = track("x", "manual X")
        seedManager(listOf(c, radioX, manualX), currentIndex = 0)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))

        assertThat(EnhancedMusicPlayerManager.removeFromQueue(2)).isNotNull()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("current", "radio X").inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("x")
        assertShadowProjectionAndTitlesMatch()

        assertThat(EnhancedMusicPlayerManager.removeFromQueue(1)).isNotNull()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("current")
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `undo restore returns reason to same occurrence and manual readd does not inherit it`() {
        seedManager(listOf(track("c", "current"), track("x", "radio X")), currentIndex = 0)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        val removed = EnhancedMusicPlayerManager.removeFromQueue(1)!!
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")

        EnhancedMusicPlayerManager.restoreToQueue(removed)
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("c", "x").inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("x")
        assertShadowProjectionAndTitlesMatch()

        assertThat(EnhancedMusicPlayerManager.removeFromQueue(1)).isNotNull()
        EnhancedMusicPlayerManager.addToQueue(track("x", "manual X"))
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `copy switch toggles back on same occurrence and removal prunes metadata before readd`() {
        val radioY = track("cy", "radio Y")
        val manualY = track("cy", "manual Y")
        seedManager(listOf(radioY, manualY), currentIndex = 0)
        installPlayer()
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

        assertThat(RadioCopySwitch.switch("cy")).isTrue()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("cx", "cy").inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("cx")
        assertShadowProjectionAndTitlesMatch()

        assertThat(RadioCopySwitch.switch("cx")).isTrue()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("radio Y", "manual Y").inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("cy")
        assertShadowProjectionAndTitlesMatch()

        state<Int>("_currentQueueIndex").value = 1
        state<MusicTrack?>("_currentTrack").value = manualY
        assertThat(EnhancedMusicPlayerManager.removeFromQueue(0)).isNotNull()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("manual Y")
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("cy")
        EnhancedMusicPlayerManager.addToQueue(track("cy", "manual Y2"))
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("cy")
        assertShadowProjectionAndTitlesMatch()
    }

    @Test
    fun `restore drops ambiguous copy metadata for duplicate video ids`() =
        runBlocking<Unit> {
            seedManager(listOf(track("old", "old")), currentIndex = 0)
            EnhancedMusicPlayerManager.addRadioReasons(
                mapOf(
                    "old" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED),
                    "ghost" to RadioWhy(RadioLane.FILES, RadioSignal.SAME_ARTIST),
                ),
            )
            val restoredQueue = listOf(track("dup", "dup 1"), track("dup", "dup 2"), track("u", "U"))
            val saved =
                QueuePersistence.QueueState(
                    queue = restoredQueue,
                    currentIndex = 2,
                    currentPosition = 0L,
                    currentTrackId = "u",
                    shuffleEnabled = false,
                    repeatMode = 0,
                    savedAt = 1L,
                    radioCopies =
                        mapOf(
                            "dup" to
                                QueuePersistence.SavedRadioCopy(
                                    original = track("origDup", "orig dup"),
                                    playedFrom = "FILES",
                                    lane = "SOUNDCLOUD",
                                    signal = "RELATED",
                                ),
                            "u" to
                                QueuePersistence.SavedRadioCopy(
                                    original = track("origU", "orig U"),
                                    playedFrom = "FILES",
                                    lane = "SOUNDCLOUD",
                                    signal = "RELATED",
                                ),
                        ),
                )
            val persistence = mockk<QueuePersistence>(relaxed = true)
            coEvery { persistence.restoreQueue() } returns saved
            field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, persistence)

            callPrivateSuspend(EnhancedMusicPlayerManager, "restoreSavedQueue")

            assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
                .containsExactly("dup 1", "dup 2", "U")
                .inOrder()
            assertShadowProjectionAndTitlesMatch()
            assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("u")
            assertThat(
                EnhancedMusicPlayerManager.radioReasons.value
                    .getValue("u")
                    .original
                    ?.videoId,
            ).isEqualTo("origU")
        }

    @Test
    fun `moving pool pick to queue preserves reason and removing queue occurrence prunes it`() {
        seedManager(listOf(track("c", "current")), currentIndex = 0)
        val poolTrack = track("pool", "pool song")
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(poolTrack))
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("pool" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("pool")

        EnhancedMusicPlayerManager.addAutomixTrackToQueue(poolTrack, radioOwned = true)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("c", "pool").inOrder()
        assertThat(EnhancedMusicPlayerManager.automixItems.value).isEmpty()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("pool")
        assertShadowProjectionAndTitlesMatch()

        assertThat(EnhancedMusicPlayerManager.removeFromQueue(1)).isNotNull()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("pool")
        assertShadowProjectionAndTitlesMatch()
    }
}
