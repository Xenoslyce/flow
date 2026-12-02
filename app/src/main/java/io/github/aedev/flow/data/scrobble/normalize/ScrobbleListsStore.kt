package io.github.aedev.flow.data.scrobble.normalize

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Kind
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.Annotation
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.scrobbleListsDataStore by safePreferencesDataStore(name = "scrobble_lists", scope = StoreScope.DEVICE)

private val LINES_KEY = stringPreferencesKey(ScrobbleLists.KEY)

/** How often a feat. credit must appear in past plays before it is filled in. */
enum class FeatCreditThreshold(
    val key: String,
) {
    ONE_THIRD("one_third"),
    MAJORITY("majority"),
    ALWAYS("always"),
    ;

    companion object {
        fun fromKey(key: String?): FeatCreditThreshold = entries.firstOrNull { it.key == key } ?: ONE_THIRD
    }
}

/** Stores an unknown threshold as the default instead of discarding the whole record. */
internal object FeatCreditThresholdSerializer : KSerializer<FeatCreditThreshold> {
    override val descriptor: SerialDescriptor = object : SerialDescriptor {
        override val name: String = "FeatCreditThreshold"
        override val kind: Kind = PrimitiveKind.STRING
        override val elementsCount: Int = 0
        override fun getElementDescriptor(index: Int): SerialDescriptor =
            throw UnsupportedOperationException()
        override fun getElementIndex(name: String): Int = throw UnsupportedOperationException()
        override fun getElementNames(): List<String> = emptyList()
        override fun annotations(index: Int): List<Annotation> = emptyList()
    }

    override fun serialize(
        encoder: Encoder,
        value: FeatCreditThreshold,
    ) = encoder.encodeString(value.key)

    override fun deserialize(decoder: Decoder): FeatCreditThreshold = FeatCreditThreshold.fromKey(decoder.decodeString())
}

/**
 * Bandit's editable naming lists and the feat-credit threshold, as one JSON string in the device store.
 * Lines are capped and de-duplicated on both read and write so a pasted block or a bad sync record
 * cannot grow the value without bound.
 */
@Serializable
data class ScrobbleLists(
    val v: Int = VERSION,
    val canon: String = DEFAULT_CANON,
    val joint: String = DEFAULT_JOINT,
    val protect: String = DEFAULT_PROTECT,
    val notArtists: String = "",
    @Serializable(with = FeatCreditThresholdSerializer::class)
    val featThreshold: FeatCreditThreshold = FeatCreditThreshold.ONE_THIRD,
) {
    val canonLines: List<String> get() = canon.lines()
    val jointLines: List<String> get() = joint.lines()
    val protectLines: List<String> get() = protect.lines()
    val notArtistLines: List<String> get() = notArtists.lines()

    companion object {
        const val VERSION = 1
        const val KEY = "lists_json"
        const val MAX_LINES = 300
        const val MAX_LINE_LENGTH = 200
        const val MAX_TEXT_LENGTH = 40_000

        val EMPTY = ScrobbleLists()

        const val DEFAULT_CANON = "Ye => Kanye West"

        val DEFAULT_JOINT =
            """
            Wiki & Tony Seltzer
            Mike & Venna
            Simon & Garfunkel
            Earth, Wind & Fire
            Crosby, Stills, Nash & Young
            Tyler, The Creator
            Joey Valence & Brae
            Captain Beefheart & His Magic Band
            Grover Washington, Jr.
            ¥${'$'}
            Clipse
            JACKBOYS
            100 gecs
            Future & Metro Boomin
            Drake & 21 Savage
            """.trimIndent()

        val DEFAULT_PROTECT =
            """
            keyon christ
            meat computer
            Che
            prettifun
            ITSOKTOCRY
            Kahlil blu
            r u s s e l b u c k
            YAYAYI
            天気予報
            Yedits
            Chuck Person
            """.trimIndent()

        private val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        /** Missing, blank or unreadable values become the seeds rather than breaking a scrobble. */
        fun decode(raw: String?): ScrobbleLists {
            if (raw.isNullOrBlank()) return ScrobbleLists()
            val decoded = runCatching { json.decodeFromString(serializer(), raw) }.getOrNull() ?: return ScrobbleLists()
            return decoded.copy(
                v = VERSION,
                canon = cap(decoded.canon),
                joint = cap(decoded.joint),
                protect = cap(decoded.protect),
                notArtists = cap(decoded.notArtists),
            )
        }

        fun encode(lists: ScrobbleLists): String =
            json.encodeToString(
                serializer(),
                lists.copy(
                    v = VERSION,
                    canon = cap(lists.canon),
                    joint = cap(lists.joint),
                    protect = cap(lists.protect),
                    notArtists = cap(lists.notArtists),
                ),
            )

        private fun cap(text: String): String {
            if (text.isEmpty()) return ""
            val clipped = text.take(MAX_TEXT_LENGTH)
            return buildString {
                clipped
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .take(MAX_LINES)
                    .forEachIndexed { index, line ->
                        if (index > 0) append('\n')
                        append(line.take(MAX_LINE_LENGTH))
                    }
            }
        }
    }
}

/**
 * Device-scoped lists: one copy per install, shared by every profile. Loaded eagerly because the
 * normaliser reads [lists] synchronously when a listen goes out.
 */
@Singleton
class ScrobbleListsStore internal constructor(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) : this(context.scrobbleListsDataStore, scope)

    val lists: StateFlow<ScrobbleLists> =
        store.data
            .map { ScrobbleLists.decode(it[LINES_KEY]) }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, ScrobbleLists())

    suspend fun setCanon(text: String) = update { it.copy(canon = text) }

    suspend fun setJoint(text: String) = update { it.copy(joint = text) }

    suspend fun setProtect(text: String) = update { it.copy(protect = text) }

    suspend fun setNotArtists(text: String) = update { it.copy(notArtists = text) }

    suspend fun setFeatThreshold(threshold: FeatCreditThreshold) = update { it.copy(featThreshold = threshold) }

    private suspend fun update(change: (ScrobbleLists) -> ScrobbleLists) {
        store.edit { prefs -> prefs[LINES_KEY] = ScrobbleLists.encode(change(ScrobbleLists.decode(prefs[LINES_KEY]))) }
    }
}
