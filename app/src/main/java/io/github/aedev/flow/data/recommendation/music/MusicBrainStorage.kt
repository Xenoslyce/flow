/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.music

import android.content.Context
import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * Whole-brain persistence: one typed-DataStore JSON document, mirroring the
 * NeuroStorage pattern. Conversions are top-level and Context-free so an
 * offline diagnostic can parse an exported brain without Android.
 */
internal class MusicBrainStorage(
    private val appContext: Context,
) {
    companion object {
        private const val TAG = "MusicBrainStorage"
        private const val FILE_NAME = "flow_music_brain_v1.json"

        private val json = Json { ignoreUnknownKeys = true }
        private val exportJson = Json { encodeDefaults = true }
    }

    @Serializable
    data class SerializableAffinity(
        val plays: Int = 0,
        val score: Double = 0.0,
        val lastPlayed: Long = 0L,
        val liked: Boolean = false,
        val display: String = "",
    )

    @Serializable
    data class SerializableTrackMeta(
        val title: String = "",
        val artist: String = "",
        val artistKey: String = "",
        val thumbnail: String = "",
        val album: String = "",
        val albumId: String = "",
        val year: Int = 0,
    )

    @Serializable
    data class SerializableTrackHistory(
        val plays: Int = 0,
        val firstPlayedMs: Long = 0L,
        val lastPlayedMs: Long = 0L,
        val burstPlays: Int = 0,
        val burstStartMs: Long = 0L,
    )

    @Serializable
    data class SerializableMusicBrain(
        val schemaVersion: Int = MusicBrainParams.SCHEMA_VERSION,
        val artistAffinity: Map<String, SerializableAffinity> = emptyMap(),
        val genreAffinity: Map<String, Double> = emptyMap(),
        val trackPlays: Map<String, List<Long>> = emptyMap(),
        val trackMeta: Map<String, SerializableTrackMeta> = emptyMap(),
        val trackHistory: Map<String, SerializableTrackHistory> = emptyMap(),
        val historyMeta: Map<String, SerializableTrackMeta> = emptyMap(),
        val recentRotation: Map<String, Double> = emptyMap(),
        val artistCooc: Map<String, Double> = emptyMap(),
        val artistRelated: Map<String, List<String>> = emptyMap(),
        val trackCooc: Map<String, Double> = emptyMap(),
        val trackTransitions: Map<String, Double> = emptyMap(),
        val albumAffinity: Map<String, Double> = emptyMap(),
        val restedTracks: Map<String, Long> = emptyMap(),
        val artistSkipEvents: Map<String, List<Long>> = emptyMap(),
        val laneMiss: Map<String, Double> = emptyMap(),
        val timeBuckets: Map<String, Map<String, Double>> = emptyMap(),
        val seenArtists: List<String> = emptyList(),
        val dislikedArtists: Map<String, Long> = emptyMap(),
        val blockedArtists: List<String> = emptyList(),
        val discoveryAppetite: Double = MusicBrainParams.DISCOVERY_NEUTRAL,
        val blendDiscovery: Double = MusicBrainParams.BLEND_AUTO,
        val blendWild: Double = MusicBrainParams.BLEND_DEFAULT_WILD,
        val totalPlays: Int = 0,
        val lastRotationDecay: Long = 0L,
        val backfilled: Boolean = false,
    )

    private object BrainSerializer : Serializer<SerializableMusicBrain> {
        override val defaultValue: SerializableMusicBrain = SerializableMusicBrain()

        override suspend fun readFrom(input: InputStream): SerializableMusicBrain =
            try {
                val text = input.readBytes().decodeToString()
                if (text.isBlank()) defaultValue else json.decodeFromString(text)
            } catch (e: SerializationException) {
                throw CorruptionException("Corrupted music brain", e)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read music brain, starting cold: ${e.message}")
                defaultValue
            }

        override suspend fun writeTo(
            t: SerializableMusicBrain,
            output: OutputStream,
        ) {
            output.write(exportJson.encodeToString(SerializableMusicBrain.serializer(), t).encodeToByteArray())
        }
    }

    private val musicBrainDataStore: DataStore<SerializableMusicBrain> by lazy {
        DataStoreFactory.create(
            serializer = BrainSerializer,
            corruptionHandler =
                androidx.datastore.core.handlers
                    .ReplaceFileCorruptionHandler { SerializableMusicBrain() },
            produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, FILE_NAME) },
        )
    }

    suspend fun save(brain: MusicBrain) =
        withContext(Dispatchers.IO) {
            try {
                musicBrainDataStore.updateData { brain.toSerializable() }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist music brain", e)
            }
        }

    suspend fun load(): MusicBrain? =
        withContext(Dispatchers.IO) {
            try {
                val stored = musicBrainDataStore.data.first()
                if (stored.hasAnyState()) stored.toMusicBrain() else null
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load music brain", e)
                null
            }
        }

    suspend fun exportToStream(out: OutputStream) =
        withContext(Dispatchers.IO) {
            val stored = musicBrainDataStore.data.first()
            out.write(exportJson.encodeToString(SerializableMusicBrain.serializer(), stored).encodeToByteArray())
        }

    /** The brain as export bytes, for import journaling snapshots (ULTRA-038). */
    fun serializeBrain(brain: MusicBrain): ByteArray =
        exportJson.encodeToString(SerializableMusicBrain.serializer(), brain.toSerializable()).encodeToByteArray()

    fun deserializeBrain(bytes: ByteArray): MusicBrain? =
        runCatching {
            json.decodeFromString<SerializableMusicBrain>(bytes.decodeToString()).toMusicBrain()
        }.getOrNull()

    suspend fun importFromStream(input: InputStream): MusicBrain =
        withContext(Dispatchers.IO) {
            val parsed = json.decodeFromString<SerializableMusicBrain>(input.readBytes().decodeToString())
            val brain = parsed.toMusicBrain()
            save(brain)
            brain
        }
}

private fun MusicBrainStorage.SerializableMusicBrain.hasAnyState(): Boolean =
    totalPlays > 0 ||
        artistAffinity.isNotEmpty() ||
        trackPlays.isNotEmpty() ||
        trackHistory.isNotEmpty() ||
        seenArtists.isNotEmpty() ||
        blockedArtists.isNotEmpty() ||
        restedTracks.isNotEmpty() ||
        artistSkipEvents.isNotEmpty() ||
        trackTransitions.isNotEmpty() ||
        albumAffinity.isNotEmpty() ||
        laneMiss.isNotEmpty() ||
        dislikedArtists.isNotEmpty() ||
        blendDiscovery >= 0.0 ||
        backfilled

internal fun MusicBrain.toSerializable(): MusicBrainStorage.SerializableMusicBrain {
    val rings = trackPlays.filterValues { it.isNotEmpty() }
    return MusicBrainStorage.SerializableMusicBrain(
        schemaVersion = schemaVersion,
        artistAffinity =
            artistAffinity.mapValues { (_, a) ->
                MusicBrainStorage.SerializableAffinity(a.plays, a.score, a.lastPlayed, a.liked, a.display)
            },
        genreAffinity = genreAffinity.toMap(),
        trackPlays = rings.mapValues { it.value.toList() },
        trackMeta =
            trackMeta
                .filterKeys { it in rings }
                .mapValues { (_, m) ->
                    MusicBrainStorage.SerializableTrackMeta(
                        title = m.title,
                        artist = m.artist,
                        artistKey = m.artistKey,
                        thumbnail = m.thumbnail,
                        album = m.album,
                        albumId = m.albumId,
                        year = m.year,
                    )
                },
        trackHistory =
            trackHistory.mapValues { (_, history) ->
                MusicBrainStorage.SerializableTrackHistory(
                    plays = history.plays,
                    firstPlayedMs = history.firstPlayedMs,
                    lastPlayedMs = history.lastPlayedMs,
                    burstPlays = history.burstPlays,
                    burstStartMs = history.burstStartMs,
                )
            },
        // Fork (#65): a history-only song keeps its name, from the live meta while its ring lasts.
        historyMeta =
            (
                historyMeta +
                    trackMeta.filterKeys {
                        it !in rings
                    }
            ).filterKeys { it in trackHistory }.mapValues { it.value.stored() },
        recentRotation = recentRotation.toMap(),
        artistCooc = artistCooc.toMap(),
        artistRelated = artistRelated.mapValues { it.value.toList() },
        trackCooc = trackCooc.toMap(),
        trackTransitions = trackTransitions.toMap(),
        albumAffinity = albumAffinity.toMap(),
        restedTracks = restedTracks.toMap(),
        artistSkipEvents = artistSkipEvents.mapValues { it.value.toList() },
        laneMiss = laneMiss.toMap(),
        timeBuckets = timeBuckets.entries.associate { (bucket, genres) -> bucket.wireName to genres.toMap() },
        seenArtists = seenArtists.toList(),
        dislikedArtists = dislikedArtists.toMap(),
        blockedArtists = blockedArtists.toList(),
        discoveryAppetite = discoveryAppetite,
        blendDiscovery = blendDiscovery,
        blendWild = blendWild,
        totalPlays = totalPlays,
        lastRotationDecay = lastRotationDecay,
        backfilled = backfilled,
    )
}

internal fun MusicBrainStorage.SerializableMusicBrain.toMusicBrain(): MusicBrain {
    val brain = MusicBrain()
    brain.schemaVersion = MusicBrainParams.SCHEMA_VERSION
    artistAffinity.forEach { (k, a) ->
        brain.artistAffinity[k] = MusicAffinity(a.plays, a.score, a.lastPlayed, a.liked, a.display)
    }
    brain.genreAffinity.putAll(genreAffinity)
    trackPlays.forEach { (k, v) ->
        if (v.isNotEmpty()) brain.trackPlays[k] = v.toMutableList()
    }
    trackMeta.forEach { (k, m) ->
        if (k in brain.trackPlays) {
            brain.trackMeta[k] =
                MusicTrackMeta(
                    title = m.title,
                    artist = m.artist,
                    artistKey = m.artistKey,
                    thumbnail = m.thumbnail,
                    album = m.album,
                    albumId = m.albumId,
                    year = m.year,
                )
        }
    }
    trackHistory.forEach { (k, history) ->
        brain.trackHistory[k] =
            MusicTrackHistory(
                plays = history.plays,
                firstPlayedMs = history.firstPlayedMs,
                lastPlayedMs = history.lastPlayedMs,
                burstPlays = history.burstPlays,
                burstStartMs = history.burstStartMs,
            )
    }
    historyMeta.forEach { (k, m) -> if (k in brain.trackHistory) brain.historyMeta[k] = m.resident() }
    brain.recentRotation.putAll(recentRotation)
    brain.artistCooc.putAll(artistCooc)
    artistRelated.forEach { (k, v) -> brain.artistRelated[k] = v.toMutableList() }
    brain.trackCooc.putAll(trackCooc)
    brain.trackTransitions.putAll(trackTransitions)
    brain.albumAffinity.putAll(albumAffinity)
    brain.restedTracks.putAll(restedTracks)
    artistSkipEvents.forEach { (k, v) -> brain.artistSkipEvents[k] = v.toMutableList() }
    brain.laneMiss.putAll(laneMiss)
    timeBuckets.forEach { (wire, genres) ->
        MusicTimeBucket.fromWire(wire)?.let { bucket -> brain.timeBuckets[bucket] = genres.toMutableMap() }
    }
    brain.seenArtists.addAll(seenArtists)
    brain.dislikedArtists.putAll(dislikedArtists)
    brain.blockedArtists.addAll(blockedArtists)
    brain.discoveryAppetite = discoveryAppetite
    brain.blendDiscovery = blendDiscovery
    brain.blendWild = blendWild
    brain.totalPlays = totalPlays
    brain.lastRotationDecay = lastRotationDecay
    brain.backfilled = backfilled
    return brain
}

private fun MusicTrackMeta.stored() =
    MusicBrainStorage.SerializableTrackMeta(
        title = title,
        artist = artist,
        artistKey = artistKey,
        thumbnail = thumbnail,
        album = album,
        albumId = albumId,
        year = year,
    )

private fun MusicBrainStorage.SerializableTrackMeta.resident() =
    MusicTrackMeta(
        title = title,
        artist = artist,
        artistKey = artistKey,
        thumbnail = thumbnail,
        album = album,
        albumId = albumId,
        year = year,
    )
