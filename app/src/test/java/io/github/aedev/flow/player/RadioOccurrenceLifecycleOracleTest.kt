package io.github.aedev.flow.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.aedev.flow.data.local.QueuePersistence
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.data.recommendation.music.station.StationEngine
import io.github.aedev.flow.player.queue.QueueOccurrence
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
import kotlin.random.Random

private class Oracle {
    class Slot(
        val uid: Long,
        var track: MusicTrack,
        var why: RadioWhy? = null,
        var rememberedLane: RadioLane? = null,
        var radioOwned: Boolean = false,
        var radioSourceId: String? = null,
    )

    val queue = ArrayList<Slot>()
    val pool = ArrayList<Slot>()
    val radioAdded = ArrayList<String>()
    val trace = ArrayList<String>()
    private var nextUid = 1L

    fun newSlot(
        track: MusicTrack,
        radioOwned: Boolean = false,
        radioSourceId: String? = null,
    ): Slot = Slot(nextUid++, track, radioOwned = radioOwned, radioSourceId = radioSourceId)

    fun projection(): Map<String, RadioWhy> {
        val result = LinkedHashMap<String, RadioWhy>()
        for (slot in queue) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        for (slot in pool) {
            val why = slot.why ?: continue
            result.putIfAbsent(slot.track.videoId, why)
        }
        return result
    }

    fun assignReason(
        videoId: String,
        why: RadioWhy,
    ) {
        var slot = queue.firstOrNull { it.why != null && it.track.videoId == videoId }
        if (slot == null) slot = pool.firstOrNull { it.why != null && it.track.videoId == videoId }
        if (slot == null) slot = queue.firstOrNull { it.track.videoId == videoId }
        if (slot == null) slot = pool.firstOrNull { it.track.videoId == videoId }
        slot?.why = why
    }

    fun owner(videoId: String): Pair<Slot, Boolean>? {
        queue.firstOrNull { it.track.videoId == videoId && it.why != null }?.let { return it to true }
        pool.firstOrNull { it.track.videoId == videoId && it.why != null }?.let { return it to false }
        return null
    }

    fun matchKey(slot: Slot): String? = slot.radioSourceId ?: slot.track.videoId.takeIf { slot.radioOwned || slot.why != null }

    fun consumeRadioIds(ids: List<String>): List<String> {
        val remaining = ids.groupingBy { it }.eachCount().toMutableMap()
        val consumed = ArrayList<String>()
        for (index in queue.indices) {
            if (index == 0) continue
            val key = matchKey(queue[index]) ?: continue
            val left = remaining[key] ?: 0
            if (left > 0) {
                remaining[key] = left - 1
                consumed += key
            }
        }
        val leftover = ArrayList<String>()
        val consumedCounts = consumed.groupingBy { it }.eachCount().toMutableMap()
        for (id in ids) {
            val count = consumedCounts[id] ?: 0
            if (count > 0) consumedCounts[id] = count - 1 else leftover += id
        }
        return leftover
    }

    fun radioRemoveIndices(): List<Int> {
        val remaining = radioAdded.groupingBy { it }.eachCount().toMutableMap()
        val selected = ArrayList<Int>()
        for (index in queue.indices) {
            if (index == 0) continue
            val key = matchKey(queue[index]) ?: continue
            val left = remaining[key] ?: 0
            if (left > 0) {
                selected += index
                remaining[key] = left - 1
            }
        }
        return selected
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RadioOccurrenceLifecycleOracleTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val scopes = ArrayList<CoroutineScope>()

    private fun track(
        id: String,
        title: String = id,
        artist: String = "Artist",
        isVideoSong: Boolean = false,
    ) = MusicTrack(
        videoId = id,
        title = title,
        artist = artist,
        thumbnailUrl = "",
        duration = 180,
        isVideoSong = isVideoSong,
    )

    private fun field(
        owner: Any,
        name: String,
    ) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun <T> state(name: String): MutableStateFlow<T> =
        field(EnhancedMusicPlayerManager, name).get(EnhancedMusicPlayerManager) as MutableStateFlow<T>

    private fun store(): RadioReasonOccurrences =
        field(EnhancedMusicPlayerManager, "radioOccurrences").get(EnhancedMusicPlayerManager) as RadioReasonOccurrences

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

    private fun runsField(session: MusicRadioSession): Any = field(session, "runs").get(session)!!

    private fun generation(session: MusicRadioSession): Long =
        runsField(session).javaClass.getMethod("generation").invoke(runsField(session)) as Long

    private fun invalidateRuns(session: MusicRadioSession): Long =
        runsField(session).javaClass.getMethod("invalidate").invoke(runsField(session)) as Long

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

    @Suppress("UNCHECKED_CAST")
    private fun storePoolSlots(store: RadioReasonOccurrences): List<RadioReasonSlot> {
        val pool = field(store, "pool").get(store) as List<RadioReasonSlot>
        return pool.toList()
    }

    private fun assertState(
        oracle: Oracle,
        context: String,
        session: MusicRadioSession? = null,
    ) {
        val trace = oracle.trace.takeLast(40).joinToString("\n")
        val detail = "$context\ntrace:\n$trace"
        val queue = EnhancedMusicPlayerManager.queue.value
        val pool = EnhancedMusicPlayerManager.automixItems.value
        assertWithMessage(detail).that(queue.map { it.title }).isEqualTo(oracle.queue.map { it.track.title })
        assertWithMessage(detail).that(pool.map { it.title }).isEqualTo(oracle.pool.map { it.track.title })
        assertWithMessage(detail).that(shadowEntries().map { it.track.title }).isEqualTo(oracle.queue.map { it.track.title })
        assertWithMessage(detail).that(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
        assertWithMessage(detail).that(EnhancedMusicPlayerManager.radioReasons.value).isEqualTo(oracle.projection())
        val store = field(EnhancedMusicPlayerManager, "radioOccurrences").get(EnhancedMusicPlayerManager) as RadioReasonOccurrences
        val queueSlots = store.queueSlots()
        val poolSlots = storePoolSlots(store)
        assertWithMessage(detail).that(queueSlots.map { it.track.title }).isEqualTo(oracle.queue.map { it.track.title })
        assertWithMessage(detail).that(poolSlots.map { it.track.title }).isEqualTo(oracle.pool.map { it.track.title })
        val ids = queueSlots.map { it.id } + poolSlots.map { it.id }
        assertWithMessage(detail).that(ids.size).isEqualTo(ids.toSet().size)
        assertWithMessage(detail).that(ids.size).isEqualTo(queue.size + pool.size)
        queueSlots.zip(oracle.queue).forEach { (actual, expected) ->
            assertWithMessage(detail).that(actual.track.title).isEqualTo(expected.track.title)
            assertWithMessage(detail).that(actual.why).isEqualTo(expected.why)
            assertWithMessage(detail).that(actual.rememberedLane).isEqualTo(expected.rememberedLane)
            assertWithMessage(detail).that(actual.radioOwned).isEqualTo(expected.radioOwned)
            assertWithMessage(detail).that(actual.radioSourceId).isEqualTo(expected.radioSourceId)
        }
        poolSlots.zip(oracle.pool).forEach { (actual, expected) ->
            assertWithMessage(detail).that(actual.track.title).isEqualTo(expected.track.title)
            assertWithMessage(detail).that(actual.why).isEqualTo(expected.why)
            assertWithMessage(detail).that(actual.rememberedLane).isEqualTo(expected.rememberedLane)
            assertWithMessage(detail).that(actual.radioOwned).isEqualTo(expected.radioOwned)
            assertWithMessage(detail).that(actual.radioSourceId).isEqualTo(expected.radioSourceId)
        }
        val retainedCollections =
            RadioReasonOccurrences::class.java.declaredFields.mapNotNull { f ->
                f.isAccessible = true
                val value = f.get(store)
                when {
                    value is Collection<*> -> f.name to value.size
                    value is Map<*, *> -> f.name to value.size
                    else -> null
                }
            }
        for ((name, size) in retainedCollections) {
            assertWithMessage("$detail\nside table $name").that(size).isAtMost(queue.size + pool.size)
        }
        if (session != null) {
            assertWithMessage(detail).that(addedIds(session)).isEqualTo(oracle.radioAdded)
        }
    }

    private fun resetManager() {
        field(EnhancedMusicPlayerManager, "player").set(EnhancedMusicPlayerManager, null)
        field(EnhancedMusicPlayerManager, "queuePersistence").set(EnhancedMusicPlayerManager, null)
        EnhancedMusicPlayerManager.onServiceStopped()
        EnhancedMusicPlayerManager.clearQueueShadowDrifts()
        EnhancedMusicPlayerManager.addRadioReasons(emptyMap())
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
    fun `fixed seed randomized occurrence and reason lifecycle matches oracle`() {
        for (seed in listOf(1L, 7L, 42L, 20261217L)) {
            runSeed(seed)
        }
    }

    private fun runSeed(seed: Long) {
        resetManager()
        installPlayer()
        val rnd = Random(seed)
        val oracle = Oracle()
        val session = newSession()
        val radioAdded = addedIds(session)
        var counter = 0
        val pendingQueue = ArrayList<Triple<EnhancedMusicPlayerManager.RemovedQueueTrack, Oracle.Slot, Int>>()

        fun freshTrack(
            id: String,
            prefix: String,
        ): MusicTrack {
            counter++
            return track(id, "$prefix#$counter")
        }

        val current = track("c", "current $seed")
        EnhancedMusicPlayerManager.updateQueue(listOf(current))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        oracle.queue += oracle.newSlot(current)

        val radioX = freshTrack("x", "radio X")
        val copyX = freshTrack("alt-x", "copy X")
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(radioX), artistCap = Int.MAX_VALUE)
        oracle.pool += oracle.newSlot(radioX)
        val initialWhy = RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, original = copyX)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to initialWhy))
        oracle.assignReason("x", initialWhy)
        EnhancedMusicPlayerManager.addAutomixTrackToQueue(radioX, radioOwned = true)
        run {
            val slot = oracle.pool.removeAt(0)
            slot.radioOwned = true
            slot.radioSourceId = slot.track.videoId
            oracle.queue += slot
            oracle.radioAdded += slot.track.videoId
            radioAdded += slot.track.videoId
        }
        val manualX = freshTrack("x", "manual X")
        EnhancedMusicPlayerManager.addToQueue(manualX)
        oracle.queue += oracle.newSlot(manualX)
        oracle.trace += "seed=$seed initial"
        assertState(oracle, "seed=$seed seed", session)

        for (step in 0 until 180) {
            val roll = rnd.nextInt(100)
            val size = oracle.queue.size
            val poolSize = oracle.pool.size
            var op = "noop"
            when {
                size >= 42 && roll < 95 -> {
                    op = "stationReplace"
                    counter++
                    val freshQueue =
                        List(1 + rnd.nextInt(4)) { i ->
                            freshTrack("q-$seed-$step-$i", "station queue")
                        }
                    EnhancedMusicPlayerManager.updateQueue(freshQueue)
                    state<Int>("_currentQueueIndex").value = 0
                    state<MusicTrack?>("_currentTrack").value = freshQueue.first()
                    oracle.queue.clear()
                    freshQueue.forEach { oracle.queue += oracle.newSlot(it) }
                    val freshPool = List(rnd.nextInt(4)) { i -> freshTrack("sp-$seed-$step-$i", "station pool") }
                    EnhancedMusicPlayerManager.updateAutomixItems(freshPool, artistCap = Int.MAX_VALUE)
                    oracle.pool.clear()
                    freshPool.forEach { oracle.pool += oracle.newSlot(it) }
                    radioAdded.clear()
                    oracle.radioAdded.clear()
                    if (oracle.pool.isNotEmpty() && rnd.nextBoolean()) {
                        val why = RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO)
                        val id =
                            oracle.pool
                                .first()
                                .track.videoId
                        EnhancedMusicPlayerManager.addRadioReasons(mapOf(id to why))
                        oracle.assignReason(id, why)
                    }
                }

                roll < 10 -> {
                    op = "manualAdd"
                    val id = "v${rnd.nextInt(6)}"
                    val t = freshTrack(id, "manual")
                    EnhancedMusicPlayerManager.addToQueue(t)
                    oracle.queue += oracle.newSlot(t)
                }

                roll < 14 && size < 48 -> {
                    op = "manualPlayNext"
                    val t = freshTrack("v${rnd.nextInt(6)}", "playNext")
                    EnhancedMusicPlayerManager.playNext(t)
                    oracle.queue.add(1.coerceAtMost(oracle.queue.size), oracle.newSlot(t))
                }

                roll < 17 && size < 48 -> {
                    op = "insert"
                    val index = 1 + rnd.nextInt(oracle.queue.size)
                    val t = freshTrack("v${rnd.nextInt(6)}", "insert")
                    EnhancedMusicPlayerManager.insertMediaItem(index, t)
                    oracle.queue.add(index, oracle.newSlot(t))
                }

                roll < 22 && size >= 4 -> {
                    op = "move"
                    val last = oracle.queue.lastIndex
                    val from = 1 + rnd.nextInt(last)
                    var to = 1 + rnd.nextInt(last)
                    if (to == from) to = if (to == 1) 2 else to - 1
                    EnhancedMusicPlayerManager.moveMediaItem(from, to)
                    val slot = oracle.queue.removeAt(from)
                    oracle.queue.add(to, slot)
                }

                roll < 30 && size > 2 -> {
                    op = "remove"
                    val index = 1 + rnd.nextInt(oracle.queue.lastIndex)
                    val removed = EnhancedMusicPlayerManager.removeFromQueue(index)
                    val slot = oracle.queue.removeAt(index)
                    if (removed != null) pendingQueue += Triple(removed, slot, index)
                }

                roll < 36 && pendingQueue.isNotEmpty() -> {
                    op = "undo"
                    val chosen = pendingQueue.removeAt(rnd.nextInt(pendingQueue.size))
                    val (removed, slot, removedIndex) = chosen
                    EnhancedMusicPlayerManager.restoreToQueue(removed)
                    val queueAfter = removed.queueAfter
                    if (oracle.queue.take(queueAfter.size).map { it.track.videoId } == queueAfter) {
                        if (slot.radioSourceId == null && (slot.radioOwned || slot.why != null)) {
                            slot.radioSourceId = slot.track.videoId
                        }
                        oracle.queue.add(removedIndex.coerceIn(0, oracle.queue.size), slot)
                    }
                }

                roll < 40 -> {
                    op = "poolReplace"
                    val count = 1 + rnd.nextInt(4)
                    val fresh =
                        List(count) { i ->
                            freshTrack("pool-$seed-$step-$i", "pool")
                        }
                    EnhancedMusicPlayerManager.updateAutomixItems(fresh, artistCap = Int.MAX_VALUE)
                    oracle.pool.clear()
                    fresh.forEach { oracle.pool += oracle.newSlot(it) }
                }

                roll < 45 && poolSize < 70 -> {
                    op = "poolAppend"
                    val count = 1 + rnd.nextInt(3)
                    val fresh =
                        List(count) { i ->
                            freshTrack("append-$seed-$step-$i", "append")
                        }
                    EnhancedMusicPlayerManager.appendAutomixItems(fresh, artistCap = Int.MAX_VALUE)
                    fresh.forEach { oracle.pool += oracle.newSlot(it) }
                }

                roll < 56 -> {
                    op = "reasons"
                    val ids =
                        (oracle.queue.map { it.track.videoId } + oracle.pool.map { it.track.videoId } + "ghost-$step")
                            .distinct()
                    val count = 1 + rnd.nextInt(3)
                    val reasons = LinkedHashMap<String, RadioWhy>()
                    repeat(count) {
                        val id = ids[rnd.nextInt(ids.size)]
                        val original =
                            if (rnd.nextInt(100) < 55) {
                                freshTrack("alt-$seed-$step-$it", "alt")
                            } else {
                                null
                            }
                        val why =
                            RadioWhy(
                                lane = if (rnd.nextBoolean()) RadioLane.SOUNDCLOUD else RadioLane.YOUTUBE_MUSIC,
                                signal = RadioSignal.RELATED,
                                playedFrom = if (rnd.nextBoolean()) RadioLane.FILES else null,
                                original = original,
                            )
                        reasons[id] = why
                    }
                    EnhancedMusicPlayerManager.addRadioReasons(reasons)
                    for ((id, why) in reasons) oracle.assignReason(id, why)
                }

                roll < 62 && poolSize > 0 -> {
                    op = "poolToQueueRadio"
                    val slot = oracle.pool.removeAt(rnd.nextInt(oracle.pool.size))
                    EnhancedMusicPlayerManager.addAutomixTrackToQueue(slot.track, radioOwned = true)
                    slot.radioOwned = true
                    slot.radioSourceId = slot.track.videoId
                    oracle.queue += slot
                    oracle.radioAdded += slot.track.videoId
                    radioAdded += slot.track.videoId
                }

                roll < 66 && poolSize > 0 -> {
                    op = "poolToQueueManual"
                    val slot = oracle.pool.removeAt(rnd.nextInt(oracle.pool.size))
                    EnhancedMusicPlayerManager.addAutomixTrackToQueue(slot.track)
                    slot.radioSourceId =
                        slot.radioSourceId ?: slot.track.videoId.takeIf { slot.radioOwned || slot.why != null }
                    oracle.queue += slot
                }

                roll < 70 && poolSize > 0 && size < 48 -> {
                    op = "poolPlayNext"
                    val slot = oracle.pool.removeAt(rnd.nextInt(oracle.pool.size))
                    EnhancedMusicPlayerManager.playNextAutomixTrack(slot.track)
                    slot.radioSourceId =
                        slot.radioSourceId ?: slot.track.videoId.takeIf { slot.radioOwned || slot.why != null }
                    oracle.queue.add(1.coerceAtMost(oracle.queue.size), slot)
                }

                roll < 74 && poolSize > 0 -> {
                    op = "poolRemove"
                    val id = oracle.pool[rnd.nextInt(oracle.pool.size)].track.videoId
                    EnhancedMusicPlayerManager.removeAutomixItem(id)
                    oracle.pool.removeAll { it.track.videoId == id }
                }

                roll < 82 -> {
                    val switchable =
                        oracle.projection().keys.filter { id ->
                            oracle
                                .owner(id)
                                ?.first
                                ?.why
                                ?.original != null
                        }
                    if (switchable.isNotEmpty()) {
                        op = "copySwitch"
                        val id = switchable[rnd.nextInt(switchable.size)]
                        val (slot, inQueue) = oracle.owner(id)!!
                        val ownerIndex = if (inQueue) oracle.queue.indexOf(slot) else -1
                        val why = slot.why!!
                        val other = why.original!!
                        val playing = slot.track
                        val lane =
                            if (ExternalMusicIds.isExternal(other.videoId)) {
                                null
                            } else {
                                slot.rememberedLane ?: RadioLane.YOUTUBE_MUSIC
                            }
                        val newWhy = why.copy(playedFrom = lane, original = playing)
                        val remember = why.playedFrom
                        assertWithMessage("seed=$seed step=$step copySwitch id=$id").that(RadioCopySwitch.switch(id)).isTrue()
                        slot.radioSourceId =
                            if (inQueue) {
                                slot.radioSourceId ?: slot.track.videoId.takeIf { slot.radioOwned || slot.why != null }
                            } else {
                                null
                            }
                        slot.track = other
                        slot.why = newWhy
                        slot.rememberedLane = remember
                        if (ownerIndex == 0) state<MusicTrack?>("_currentTrack").value = other
                        if (!inQueue && oracle.pool.none { it === slot }) {
                            throw AssertionError("owner vanished")
                        }
                    } else {
                        op = "copySwitchSkip"
                    }
                }

                roll < 86 && size >= 3 -> {
                    op = "replaceTrack"
                    val index = 1 + rnd.nextInt(oracle.queue.lastIndex)
                    val old = oracle.queue[index]
                    val replacement = freshTrack("v${rnd.nextInt(6)}", "replacement")
                    assertThat(
                        EnhancedMusicPlayerManager.replaceQueueTrack(
                            index,
                            old.track.videoId,
                            replacement,
                            showsVideo = false,
                        ),
                    ).isTrue()
                    old.radioSourceId = old.radioSourceId ?: old.track.videoId.takeIf { old.radioOwned || old.why != null }
                    old.track = replacement
                    old.why = null
                    old.rememberedLane = null
                }

                roll < 94 -> {
                    op = "tune"
                    val beforeRadio = radioAdded.toList()
                    val selected = oracle.radioRemoveIndices()
                    val remaining = oracle.consumeRadioIds(beforeRadio)
                    selected.asReversed().forEach { oracle.queue.removeAt(it) }
                    val batch = oracle.pool.take(10)
                    val appended = ArrayList<String>()
                    if (batch.isNotEmpty()) {
                        oracle.pool.removeAll { it in batch }
                        for (slot in batch) {
                            slot.radioOwned = true
                            slot.radioSourceId = slot.track.videoId
                            oracle.queue += slot
                            appended += slot.track.videoId
                        }
                    }
                    oracle.radioAdded.clear()
                    oracle.radioAdded += remaining
                    oracle.radioAdded += appended
                    applyTunedPool(session)
                }

                else -> {
                    op = "stationReplace"
                    val freshQueue = List(1 + rnd.nextInt(3)) { i -> freshTrack("sq-$seed-$step-$i", "sq") }
                    EnhancedMusicPlayerManager.updateQueue(freshQueue)
                    state<Int>("_currentQueueIndex").value = 0
                    state<MusicTrack?>("_currentTrack").value = freshQueue.first()
                    oracle.queue.clear()
                    freshQueue.forEach { oracle.queue += oracle.newSlot(it) }
                    val freshPool = List(rnd.nextInt(3)) { i -> freshTrack("ssp-$seed-$step-$i", "ssp") }
                    EnhancedMusicPlayerManager.updateAutomixItems(freshPool, artistCap = Int.MAX_VALUE)
                    oracle.pool.clear()
                    freshPool.forEach { oracle.pool += oracle.newSlot(it) }
                    radioAdded.clear()
                    oracle.radioAdded.clear()
                }
            }
            oracle.trace += "$seed:$step $op q=${oracle.queue.map { it.track.title }} p=${oracle.pool.map { it.track.title }}"
            assertState(oracle, "seed=$seed step=$step op=$op", session)
        }
    }

    @Test
    fun `double undo does not duplicate occurrence identity`() {
        installPlayer()
        val current = track("c", "current")
        val radio = track("x", "radio")
        EnhancedMusicPlayerManager.updateQueue(listOf(current, radio))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))

        val removed = EnhancedMusicPlayerManager.removeFromQueue(1)!!
        EnhancedMusicPlayerManager.restoreToQueue(removed)
        EnhancedMusicPlayerManager.restoreToQueue(removed)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("current", "radio", "radio").inOrder()
        val store = field(EnhancedMusicPlayerManager, "radioOccurrences").get(EnhancedMusicPlayerManager) as RadioReasonOccurrences
        val ids = store.queueSlots().map { it.id }
        assertThat(ids.toSet()).hasSize(3)
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).contains("x")
    }

    @Test
    fun `manual duplicate survives tune after radio occurrence was removed`() {
        val current = track("c", "current")
        val radioX = track("x", "radio X")
        val manualX = track("x", "manual X")
        EnhancedMusicPlayerManager.updateQueue(listOf(current))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(radioX), artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)))
        EnhancedMusicPlayerManager.addAutomixTrackToQueue(radioX, radioOwned = true)
        val session = newSession()
        addedIds(session).add("x")
        EnhancedMusicPlayerManager.addToQueue(manualX)
        assertThat(EnhancedMusicPlayerManager.removeFromQueue(1)).isNotNull()
        EnhancedMusicPlayerManager.addToQueue(track("t", "tail"))

        applyTunedPool(session)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "manual X", "tail")
            .inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("x")
    }

    @Test
    fun `tune removes copy switched radio occurrence and preserves manual duplicate`() {
        installPlayer()
        val current = track("c", "current")
        val radioX = track("x", "radio X")
        val copyX = track("alt-x", "copy X")
        EnhancedMusicPlayerManager.updateQueue(listOf(current))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(radioX), artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, original = copyX)),
        )
        EnhancedMusicPlayerManager.addAutomixTrackToQueue(radioX, radioOwned = true)
        val session = newSession()
        addedIds(session).add("x")
        val manualX = track("x", "manual X")
        EnhancedMusicPlayerManager.addToQueue(manualX)

        assertThat(RadioCopySwitch.switch("x")).isTrue()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "copy X", "manual X")
            .inOrder()
        EnhancedMusicPlayerManager.updateAutomixItems(
            listOf(track("n1", "new 1")),
            artistCap = Int.MAX_VALUE,
        )

        applyTunedPool(session)

        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title })
            .containsExactly("current", "manual X", "new 1")
            .inOrder()
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).doesNotContain("alt-x")
        assertThat(addedIds(session)).containsExactly("n1")
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
    }

    @Test
    fun `detach waiting radio pick keeps copy metadata for pool and consumes source id`() {
        installPlayer()
        val current = track("c", "current")
        val radioX = track("x", "radio X")
        val copyX = track("alt-x", "copy X")
        val manualX = track("x", "manual X")
        EnhancedMusicPlayerManager.updateQueue(listOf(current))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(radioX), artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf("x" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED, original = copyX)),
        )
        EnhancedMusicPlayerManager.addAutomixTrackToQueue(radioX, radioOwned = true)
        val session = newSession()
        addedIds(session).add("x")
        EnhancedMusicPlayerManager.addToQueue(manualX)
        assertThat(RadioCopySwitch.switch("x")).isTrue()

        val (remaining, detached) =
            EnhancedMusicPlayerManager.detachQueuedRadioPicks(addedIds(session), afterIndex = 0)
        addedIds(session).clear()
        addedIds(session).addAll(remaining)
        EnhancedMusicPlayerManager.leadAutomixItems(detached.map { it.track }, detached)

        assertThat(remaining).isEmpty()
        assertThat(addedIds(session)).isEmpty()
        assertThat(EnhancedMusicPlayerManager.queue.value.map { it.title }).containsExactly("current", "manual X").inOrder()
        assertThat(EnhancedMusicPlayerManager.automixItems.value.map { it.title }).containsExactly("copy X")
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("alt-x")
        @Suppress("UNCHECKED_CAST")
        val slot = (field(store(), "pool").get(store()) as List<RadioReasonSlot>).single()
        assertThat(slot.radioOwned).isTrue()
        assertThat(slot.radioSourceId).isEqualTo("x")
        assertThat(slot.why?.original?.videoId).isEqualTo("x")
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
    }

    @Test
    fun `delayed old publish after invalidation leaves queue pool and reasons unchanged`() {
        val current = track("c", "current")
        val oldPool = track("oldp", "old pool")
        EnhancedMusicPlayerManager.updateQueue(listOf(current))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = current
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(oldPool), artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(mapOf("oldp" to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO)))
        val session = newSession()
        val oldGeneration = generation(session)
        invalidateRuns(session)
        val beforeQueue = EnhancedMusicPlayerManager.queue.value
        val beforePool = EnhancedMusicPlayerManager.automixItems.value
        val beforeReasons = EnhancedMusicPlayerManager.radioReasons.value

        runBlocking {
            callPrivateSuspend(
                session,
                "publish",
                listOf(RadioPick(track("stale", "stale pick"), RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO))),
                true,
                2,
                oldGeneration,
            )
        }

        assertThat(EnhancedMusicPlayerManager.queue.value).isEqualTo(beforeQueue)
        assertThat(EnhancedMusicPlayerManager.automixItems.value).isEqualTo(beforePool)
        assertThat(EnhancedMusicPlayerManager.radioReasons.value).isEqualTo(beforeReasons)
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
    }

    @Test
    fun `restore drops legacy copy metadata duplicated across queue and pool`() =
        runBlocking<Unit> {
            val restoredQueue = listOf(track("u", "queue U"))
            val saved =
                QueuePersistence.QueueState(
                    queue = restoredQueue,
                    currentIndex = 0,
                    currentPosition = 0L,
                    currentTrackId = "u",
                    shuffleEnabled = false,
                    repeatMode = 0,
                    savedAt = 1L,
                    automix = listOf(track("u", "pool U")),
                    radioCopies =
                        mapOf(
                            "u" to
                                QueuePersistence.SavedRadioCopy(
                                    original = track("orig", "orig U"),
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

            assertThat(EnhancedMusicPlayerManager.queue.value.map { it.videoId }).containsExactly("u")
            assertThat(EnhancedMusicPlayerManager.automixItems.value.map { it.videoId }).containsExactly("u")
            assertThat(EnhancedMusicPlayerManager.radioReasons.value).isEmpty()
            assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
        }

    @Test
    fun `station replacement prunes old queue and pool reasons`() {
        EnhancedMusicPlayerManager.updateQueue(listOf(track("oldq", "old queue")))
        state<Int>("_currentQueueIndex").value = 0
        state<MusicTrack?>("_currentTrack").value = track("oldq", "old queue")
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(track("oldp", "old pool")), artistCap = Int.MAX_VALUE)
        EnhancedMusicPlayerManager.addRadioReasons(
            mapOf(
                "oldq" to RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED),
                "oldp" to RadioWhy(RadioLane.YOUTUBE_MUSIC, RadioSignal.RADIO),
            ),
        )
        assertThat(EnhancedMusicPlayerManager.radioReasons.value.keys).containsExactly("oldq", "oldp")

        EnhancedMusicPlayerManager.updateQueue(listOf(track("newq", "new queue")))
        EnhancedMusicPlayerManager.updateAutomixItems(listOf(track("newp", "new pool")), artistCap = Int.MAX_VALUE)

        assertThat(EnhancedMusicPlayerManager.radioReasons.value).isEmpty()
        assertThat(store().queueSlots()).hasSize(1)
        assertThat(store().queueSlots().single().why).isNull()
        assertThat(store().poolTracks()).hasSize(1)
        assertThat(EnhancedMusicPlayerManager.queueShadowDrifts).isEmpty()
    }

    @Test
    fun `projection cache avoids rebuilds without reason changes and invalidates with them`() {
        val store = RadioReasonOccurrences()
        val first = track("a", "a")
        val second = track("b", "b")
        val initial = store.queueAdd(null, first, carried = null)
        store.queueAdd(null, second, carried = null)
        val emptyProjection = store.projection()
        store.moveQueue(0, 1)
        assertThat(store.projection()).isSameInstanceAs(emptyProjection)
        store.queueRemove(0)
        assertThat(store.projection()).isSameInstanceAs(emptyProjection)

        val why = RadioWhy(RadioLane.SOUNDCLOUD, RadioSignal.RELATED)
        store.assignReason(first.videoId, why)
        val withReason = store.projection()
        assertThat(withReason).isNotSameInstanceAs(emptyProjection)
        assertThat(withReason[first.videoId]).isEqualTo(why)
        assertThat(store.projection()).isSameInstanceAs(withReason)

        store.setRememberedLane(initial.id, RadioLane.FILES)
        assertThat(store.projection()).isSameInstanceAs(withReason)
        store.setReason(initial.id, why.copy(playedFrom = RadioLane.FILES))
        val updated = store.projection()
        assertThat(updated).isNotSameInstanceAs(withReason)
        assertThat(updated[first.videoId]?.playedFrom).isEqualTo(RadioLane.FILES)
    }

    @Test
    fun `shuffle permutations preserve duplicate shadow metadata across fixed seeds`() {
        for (seed in listOf(3L, 11L, 99L)) {
            val rnd = Random(seed)
            val tracker = QueueShadowTracker()
            val tracks = List(12) { i -> track("v${i % 4}", "occ-$i") }
            tracker.replaceAll(tracks)
            repeat(200) {
                val perm = tracks.indices.shuffled(rnd)
                val actual = perm.map { tracks[it] }
                tracker.shuffled(actual, permutation = perm)
                val model = field(tracker, "model").get(tracker)!!

                @Suppress("UNCHECKED_CAST")
                val entries = model.javaClass.getMethod("entries").invoke(model) as List<QueueOccurrence>
                assertThat(entries.map { it.track.title }).isEqualTo(actual.map { it.title })
                assertThat(tracker.driftCount).isEqualTo(0)
            }
        }
    }
}
