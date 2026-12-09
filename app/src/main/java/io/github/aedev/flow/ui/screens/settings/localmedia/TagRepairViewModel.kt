package io.github.aedev.flow.ui.screens.settings.localmedia

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.localmedia.LocalMediaRepository
import io.github.aedev.flow.data.video.downloader.work.DownloadTagRepairStore
import io.github.aedev.flow.data.video.downloader.work.DownloadTagRepairWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the repair of old downloads: a dry run that counts what would change, the confirmed run
 * itself in WorkManager, and the result WorkManager writes to its own output data.
 */
@HiltViewModel
class TagRepairViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val store: DownloadTagRepairStore,
        private val localLibrary: LocalMediaRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(TagRepairUiState())

        /** Every plan the dry run found, kept for the confirmation sheet. */
        val state: StateFlow<TagRepairUiState> = _state.asStateFlow()

        init {
            viewModelScope.launch { observeWork() }
        }

        /** Reads every download and counts what a repair would write, without writing anything. */
        fun scan() {
            if (_state.value.scanning || _state.value.running) return
            _state.value = _state.value.copy(scanning = true, scanFailed = false, finished = false, confirmed = false)
            viewModelScope.launch {
                val scan =
                    try {
                        store.scan()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Repair check failed", e)
                        null
                    }
                val toWrite = scan?.toWrite.orEmpty()
                _state.value =
                    _state.value.copy(
                        scanning = false,
                        scanned = scan != null,
                        scanFailed = scan == null,
                        candidates = toWrite.size,
                        kept = toWrite.count { it.keptFields.isNotEmpty() },
                        skipped = scan?.skipped.orEmpty(),
                    )
            }
        }

        /** Starts the repair the viewer agreed to, then refreshes the library so the new tags show. */
        fun startRepair() {
            if (_state.value.running) return
            _state.value = _state.value.copy(running = true, finished = false, done = 0, confirmed = true)
            DownloadTagRepairWorker.start(context)
        }

        /** Keeps the dialog down until the next dry run. No count changes. */
        fun dismissConfirm() {
            _state.value = _state.value.copy(confirmed = true)
        }

        private suspend fun observeWork() {
            WorkManager
                .getInstance(context)
                .getWorkInfosForUniqueWorkFlow(DownloadTagRepairWorker.UNIQUE_NAME)
                .map { list -> list.maxByOrNull { it.runAttemptCount } }
                .filterNotNull()
                .collect { info -> apply(info) }
        }

        /** Mirrors WorkManager's progress and output onto the page, while the pass runs and when it ends. */
        private fun apply(info: WorkInfo) {
            if (info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING) {
                _state.value =
                    _state.value.copy(
                        running = true,
                        finished = false,
                        done = info.progress.getInt(DownloadTagRepairWorker.KEY_DONE, 0),
                        total = info.progress.getInt(DownloadTagRepairWorker.KEY_TOTAL, _state.value.total),
                    )
                return
            }
            if (!info.state.isFinished) return
            val data = info.outputData
            val finished =
                _state.value.copy(
                    running = false,
                    finished = true,
                    done = data.getInt(DownloadTagRepairWorker.KEY_DONE, _state.value.done),
                    total = data.getInt(DownloadTagRepairWorker.KEY_TOTAL, _state.value.total),
                    repaired = data.getInt(DownloadTagRepairWorker.KEY_TAGGED, 0),
                    unchanged = data.getInt(DownloadTagRepairWorker.KEY_UNCHANGED, 0),
                    unsupported = data.getInt(DownloadTagRepairWorker.KEY_UNSUPPORTED, 0),
                    failed = data.getInt(DownloadTagRepairWorker.KEY_FAILED, 0),
                )
            _state.value = finished
            if (finished.repaired > 0) localLibrary.refresh()
        }
    }

private const val TAG = "TagRepairViewModel"
