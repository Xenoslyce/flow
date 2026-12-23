package io.github.aedev.flow.data.video.downloader.work

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.local.entity.DownloadWithItems
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.video.RecoveredDownload
import io.github.aedev.flow.data.video.VideoDownloadManager
import io.github.aedev.flow.data.video.storage.DownloadFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * The repair page's check. It reads every download record, every media file in the download folders
 * and every liked song, and counts what each tier would do. It writes nothing and asks nothing of
 * the network, so a check can be run as often as the viewer likes (OMEGA 9.4, 9.6).
 *
 * Files are found the way the Downloads page finds them: by listing the folders, then through the
 * media index for files the folders do not list, as under scoped storage. Each file's tags are read
 * once and shared by every count, without its cover picture (see [RepairTagCache]).
 */
@Singleton
class DownloadRepairPlanner
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val downloadDao: DownloadDao,
        private val store: DownloadTagRepairStore,
        private val validator: DownloadValidator,
        private val likes: LikedVideosRepository,
        private val downloads: VideoDownloadManager,
        private val preferences: PlayerPreferences,
    ) {
        suspend fun plan(): RepairPlan =
            withContext(Dispatchers.IO) {
                val tags = RepairTagCache { store.readTags(it) }
                val records = downloadDao.getAllDownloadsWithItemsOnce().filterNot { it.download.videoId.startsWith(RECOVERED_ID_PREFIX) }
                val recordedPaths = records.flatMap { it.items }.mapTo(HashSet()) { it.filePath }
                val found =
                    mediaFiles().map { file ->
                        coroutineContext.ensureActive()
                        val embedded = tags.of(file)
                        FoundRepairFile(
                            path = file.absolutePath,
                            name = file.name,
                            hasRecord = file.absolutePath in recordedPaths,
                            hasMarker = embedded?.flow != null,
                            videoId = RecoveredDownload.knownIdFor(embedded?.flow, embedded?.comment),
                        )
                    }
                val finished = records.filter { it.overallStatus == DownloadItemStatus.COMPLETED }
                val present = finished.filter { row -> row.items.any { DownloadFiles.exists(context, it.filePath) } }
                val skipped = mutableMapOf<RepairSkip, Int>()
                val retag = mutableListOf<DownloadRepairCandidate>()
                val redownload = mutableListOf<RedownloadCandidate>()
                for (row in records) {
                    coroutineContext.ensureActive()
                    val skip = repairSkipOf(row)
                    if (skip != null) {
                        skipped.merge(skip, 1, Int::plus)
                        continue
                    }
                    val file = File(row.items.single().filePath)
                    if (!file.isFile) {
                        skipped.merge(RepairSkip.FILE_MISSING, 1, Int::plus)
                        redownload += RedownloadCandidate(row, missing = true, bytes = redownloadBytesOf(row))
                        continue
                    }
                    // A file with no tags at all may simply be untagged, or may not open: only the
                    // second is broken, so only it is offered to fetch again.
                    if (tags.of(file) == null && !validator.isPlayable(file, expectVideo = !row.isAudioOnly, expectedDurationMs = 0L)) {
                        skipped.merge(RepairSkip.UNREADABLE, 1, Int::plus)
                        redownload += RedownloadCandidate(row, missing = false, bytes = redownloadBytesOf(row))
                        continue
                    }
                    if (!isFlowsFile(row, tags)) continue
                    store.inspect(row, lookUp = false) { tags.of(it) }?.takeIf { it.willWrite }?.let(retag::add)
                }
                val liked = likes.getLikedMusicFlow().first()
                val joined = likesFilledFromRows(liked, records.associate { it.download.videoId to it.download }, TrackRecords.all.value)
                val owned = found.filter { it.isOwned }
                RepairPlan(
                    inventory =
                        RepairInventory(
                            records = records.size,
                            markedFiles = found.count { it.hasMarker },
                            describedFiles = present.count { isKnownTitle(it.download.title, it.download.videoId) },
                            orphans = owned.count { !it.hasRecord },
                            unresolved = finished.size - present.size,
                            notOwned = found.size - owned.size,
                        ),
                    adopt = owned.count { !it.hasRecord },
                    joined = joined,
                    lookups = idsToLookUp(liked, records.map { it.download }, joined.mapTo(HashSet()) { it.videoId }),
                    retag = retag,
                    redownload = redownload,
                    skipped = skipped,
                    untitledLikes = liked.count { !isKnownTitle(it.title, it.videoId) },
                )
            }

        /** A recovered row's file is retagged only when it carries Flow's own tag; anything else isn't Flow's to write. */
        private suspend fun isFlowsFile(
            row: DownloadWithItems,
            tags: RepairTagCache,
        ): Boolean =
            row.items.none(RecoveredDownload::isRecovered) ||
                row.items
                    .firstOrNull()
                    ?.let { tags.of(File(it.filePath)) }
                    ?.flow != null

        /** The downloads with tags to write, read again after the free and cheap tiers changed the records. */
        suspend fun retagCandidates(): List<DownloadRepairCandidate> =
            withContext(Dispatchers.IO) {
                val tags = RepairTagCache { store.readTags(it) }
                downloadDao
                    .getAllDownloadsWithItemsOnce()
                    .filter { !it.download.videoId.startsWith(RECOVERED_ID_PREFIX) && repairSkipOf(it) == null }
                    .filter { isFlowsFile(it, tags) }
                    .mapNotNull { row ->
                        coroutineContext.ensureActive()
                        store.inspect(row, lookUp = false) { tags.of(it) }?.takeIf { it.willWrite }
                    }
            }

        /** The finished downloads still missing or broken, read again just before the expensive tier queues them. */
        suspend fun redownloadCandidates(): List<RedownloadCandidate> =
            withContext(Dispatchers.IO) {
                val tags = RepairTagCache { store.readTags(it) }
                downloadDao
                    .getAllDownloadsWithItemsOnce()
                    .filter { !it.download.videoId.startsWith(RECOVERED_ID_PREFIX) && repairSkipOf(it) == null }
                    .mapNotNull { row ->
                        coroutineContext.ensureActive()
                        val file = File(row.items.single().filePath)
                        when {
                            !file.isFile -> {
                                RedownloadCandidate(row, missing = true, bytes = redownloadBytesOf(row))
                            }

                            tags.of(file) == null && !validator.isPlayable(file, !row.isAudioOnly, 0L) -> {
                                RedownloadCandidate(row, missing = false, bytes = redownloadBytesOf(row))
                            }

                            else -> {
                                null
                            }
                        }
                    }
            }

        /** Every media file in the download folders and the folders inside them, each once. */
        private suspend fun mediaFiles(): List<File> {
            val roots = roots()
            val listed =
                roots.flatMap { root ->
                    if (!root.isDirectory) return@flatMap emptyList()
                    root
                        .walkTopDown()
                        .maxDepth(COLLECTION_DEPTH)
                        .filter { it.isFile && !it.name.startsWith('.') && RecoveredDownload.isMedia(it.name) }
                        .toList()
                }
            val indexed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) indexedFiles(roots) else emptyList()
            return (listed + indexed).distinctBy { it.absolutePath }
        }

        /** The default folders for audio and video, and the folders picked in Settings that are plain paths. */
        private suspend fun roots(): List<File> {
            val picked =
                listOf(preferences.downloadLocation.first(), preferences.musicDownloadLocation.first())
                    .mapNotNull { it.path?.takeIf(String::isNotBlank)?.let(::File) }
            return (downloads.downloadRoots() + picked).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        }

        /** The same folders read through the media index, which lists files Flow may read but not list. */
        @RequiresApi(Build.VERSION_CODES.Q)
        private fun indexedFiles(roots: List<File>): List<File> {
            val prefixes = roots.map { it.absolutePath + File.separator }
            val projection = arrayOf(MediaStore.MediaColumns.DATA)
            return listOf(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).flatMap { collection ->
                try {
                    context.contentResolver
                        .query(collection, projection, null, null, null)
                        ?.use { cursor ->
                            val data = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                            buildList {
                                while (cursor.moveToNext()) {
                                    val path = cursor.getString(data) ?: continue
                                    val name = path.substringAfterLast(File.separatorChar)
                                    if (prefixes.any(path::startsWith) && !name.startsWith('.') &&
                                        RecoveredDownload.isMedia(name)
                                    ) {
                                        add(File(path))
                                    }
                                }
                            }
                        }.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Media index query failed for $collection", e)
                    emptyList()
                }
            }
        }

        private companion object {
            const val TAG = "DownloadRepairPlanner"

            // A download folder and the playlist and album folders directly inside it.
            const val COLLECTION_DEPTH = 2
        }
    }
