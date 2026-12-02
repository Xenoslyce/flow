/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.recommendation.musictitles

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.data.recommendation.NeuroKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile persistence for the fork's title→topic overlay. This is separate from the music brain JSON on
 * purpose: the overlay is optional, can be cleared without touching taste, and is never exported or synced.
 */
internal class MusicTitleOverlayStore
    @Inject
    constructor(
        @ApplicationContext private val appContext: Context,
    ) {
        companion object {
            private const val TAG = "MusicTitleOverlayStore"
            private const val FILE_NAME = "flow_music_title_topics_v1.json"
            private const val MAX_ENTRIES = 1200
            private const val TOPICS_PER_ENTRY = 8
            private val json = Json { ignoreUnknownKeys = true }
        }

        @Serializable
        data class StoredTopics(
            val topics: Map<String, Double> = emptyMap(),
            val at: Long = 0L,
        )

        @Serializable
        data class TitleTopicIndex(
            val entries: Map<String, StoredTopics> = emptyMap(),
            val keySpec: Int = 0,
        )

        private object TitleTopicSerializer : Serializer<TitleTopicIndex> {
            override val defaultValue: TitleTopicIndex = TitleTopicIndex()

            override suspend fun readFrom(input: InputStream): TitleTopicIndex =
                try {
                    val text = input.readBytes().decodeToString()
                    if (text.isBlank()) defaultValue else json.decodeFromString<TitleTopicIndex>(text)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to read title topics, starting cold: ${e.message}")
                    defaultValue
                }

            override suspend fun writeTo(
                t: TitleTopicIndex,
                output: OutputStream,
            ) {
                output.write(json.encodeToString(TitleTopicIndex.serializer(), t).encodeToByteArray())
            }
        }

        private val titleTopicDataStore: DataStore<TitleTopicIndex> by lazy {
            DataStoreFactory.create(
                serializer = TitleTopicSerializer,
                produceFile = { ProfileFiles.dataStore(appContext, StoreScope.PROFILE_PRIVATE, FILE_NAME) },
            )
        }

        @Volatile
        private var entries: Map<String, StoredTopics> = emptyMap()

        @Volatile
        private var dirty = false

        suspend fun load() {
            withContext(Dispatchers.IO) {
                try {
                    val stored = titleTopicDataStore.data.first()
                    // Both older and newer key specs tokenize titles differently, so none of these keys is comparable.
                    if (stored.keySpec != NeuroKeySpec.VERSION) {
                        entries = emptyMap()
                        dirty = stored.entries.isNotEmpty()
                        return@withContext
                    }
                    val clean =
                        stored.entries
                            .mapValues { (_, value) -> value.copy(topics = sanitize(value.topics)) }
                            .filterValues { it.topics.isNotEmpty() }
                    entries =
                        clean.entries
                            .sortedByDescending { it.value.at }
                            .take(MAX_ENTRIES)
                            .associate { it.key to it.value }
                    dirty = clean.size != stored.entries.size || entries.size != clean.size
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load title topics", e)
                }
            }
        }

        /** Fast, non-suspending read for the ranking hot path. */
        fun topicsFor(titleKey: String): Map<String, Double>? = entries[titleKey]?.topics

        fun all(): Map<String, Map<String, Double>> = entries.mapValues { it.value.topics }

        fun size(): Int = entries.size

        /** Records one title's topic vector, LRU-pruned by write time. */
        fun put(
            titleKey: String,
            topics: Map<String, Double>,
            now: Long = System.currentTimeMillis(),
        ) {
            if (titleKey.isBlank()) return
            val trimmed = sanitize(topics)
            if (trimmed.isEmpty()) return
            val updated = entries.toMutableMap()
            updated[titleKey] = StoredTopics(trimmed, now)
            entries =
                if (updated.size > MAX_ENTRIES) {
                    updated.entries
                        .sortedByDescending { it.value.at }
                        .take(MAX_ENTRIES)
                        .associate { it.key to it.value }
                } else {
                    updated.toMap()
                }
            dirty = true
        }

        /** Persists the in-memory overlay if it changed; callers debounce. */
        suspend fun persistIfDirty() {
            if (!dirty) return
            dirty = false
            withContext(Dispatchers.IO) {
                try {
                    val snapshot = entries
                    titleTopicDataStore.updateData { TitleTopicIndex(snapshot, NeuroKeySpec.VERSION) }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to persist title topics", e)
                }
            }
        }

        suspend fun clear() {
            entries = emptyMap()
            dirty = false
            withContext(Dispatchers.IO) {
                try {
                    titleTopicDataStore.updateData { TitleTopicIndex() }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear title topics", e)
                }
            }
        }

        private fun sanitize(topics: Map<String, Double>): Map<String, Double> =
            topics.entries
                .filter { it.key.isNotBlank() && it.value.isFinite() && it.value > 0.0 }
                .sortedByDescending { it.value }
                .take(TOPICS_PER_ENTRY)
                .associate { it.key to it.value }
    }
