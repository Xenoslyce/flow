package io.github.aedev.flow.ui.screens.settings.localmedia

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.data.video.downloader.work.DownloadRepairPlanner
import io.github.aedev.flow.data.video.downloader.work.DownloadTagRepairWorker
import io.github.aedev.flow.data.video.downloader.work.RepairChoice
import io.github.aedev.flow.data.video.downloader.work.RepairTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the repair page: a check that counts every tier without writing or asking anything, one
 * confirmation with those counts, the confirmed run in WorkManager, and what it reports back. The
 * library is not indexed again afterwards: each written file is handed to the media index on its
 * own, and the library reads again only the files whose date changed (OMEGA 9.15).
 */
@HiltViewModel
class TagRepairViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val planner: DownloadRepairPlanner,
    ) : ViewModel() {
        private val _state = MutableStateFlow(TagRepairUiState())
        val state: StateFlow<TagRepairUiState> = _state.asStateFlow()

        init {
            viewModelScope.launch { observeWork() }
        }

        /** Counts what each tier would do. Nothing is written and no request is made. */
        fun scan() {
            val phase = _state.value.phase
            if (phase == RepairPhase.SCANNING || phase == RepairPhase.RUNNING) return
            _state.update { it.copy(phase = RepairPhase.SCANNING, scanFailed = false, confirming = false) }
            viewModelScope.launch {
                val plan =
                    try {
                        planner.plan()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Repair check failed", e)
                        null
                    }
                _state.update { state ->
                    when {
                        plan == null -> state.copy(phase = RepairPhase.IDLE, scanFailed = true)
                        plan.isEmpty -> state.copy(phase = RepairPhase.NOTHING, counts = RepairCounts.of(plan))
                        else -> state.copy(phase = RepairPhase.FOUND, counts = RepairCounts.of(plan))
                    }
                }
            }
        }

        /** Opens the one confirmation, with the expensive tier unticked. */
        fun askToRepair() {
            if (_state.value.phase != RepairPhase.FOUND) return
            _state.update { it.copy(confirming = true, redownload = false) }
        }

        fun setRedownload(chosen: Boolean) = _state.update { it.copy(redownload = chosen) }

        /** Debug builds only; a release build never runs dry. */
        fun setDryRun(dryRun: Boolean) = _state.update { it.copy(dryRun = BuildConfig.DEBUG && dryRun) }

        fun dismissConfirm() = _state.update { it.copy(confirming = false) }

        /** Starts the repair the confirmation showed, never more of any tier than it counted. */
        fun startRepair() {
            val state = _state.value
            if (!state.confirming) return
            val counts = state.counts
            val choice =
                RepairChoice(
                    adopt = counts.adopt,
                    joined = counts.joined,
                    lookups = counts.lookups,
                    retag = counts.retag,
                    redownload = if (state.redownload) counts.redownload else 0,
                    dryRun = state.dryRun,
                )
            _state.update { it.copy(confirming = false, phase = RepairPhase.RUNNING, tier = RepairTier.ADOPT, done = 0, total = 0) }
            DownloadTagRepairWorker.start(context, choice)
        }

        fun cancel() = DownloadTagRepairWorker.cancel(context)

        private suspend fun observeWork() {
            WorkManager
                .getInstance(context)
                .getWorkInfosForUniqueWorkFlow(DownloadTagRepairWorker.UNIQUE_NAME)
                .map { list -> list.lastOrNull() }
                .filterNotNull()
                .collect { info -> apply(info) }
        }

        /** Mirrors WorkManager's progress and output onto the page, while the run goes and when it ends. */
        private fun apply(info: WorkInfo) {
            when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED -> {
                    val progress = info.progress
                    _state.update {
                        it.copy(
                            phase = RepairPhase.RUNNING,
                            tier =
                                progress.getString(DownloadTagRepairWorker.KEY_TIER)?.let { name ->
                                    RepairTier.entries.firstOrNull { tier -> tier.name == name }
                                } ?: it.tier,
                            done = progress.getInt(DownloadTagRepairWorker.KEY_DONE, it.done),
                            total = progress.getInt(DownloadTagRepairWorker.KEY_TOTAL, it.total),
                        )
                    }
                }

                WorkInfo.State.CANCELLED -> {
                    if (_state.value.phase == RepairPhase.RUNNING) {
                        _state.update { it.copy(phase = RepairPhase.FINISHED, result = RepairResult(cancelled = true)) }
                    }
                }

                WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED -> {
                    if (_state.value.phase == RepairPhase.SCANNING || _state.value.confirming) return
                    val data = info.outputData
                    _state.update {
                        it.copy(
                            phase = RepairPhase.FINISHED,
                            result =
                                RepairResult(
                                    adopted = data.getInt(DownloadTagRepairWorker.KEY_ADOPTED, 0),
                                    joined = data.getInt(DownloadTagRepairWorker.KEY_JOINED, 0),
                                    answered = data.getInt(DownloadTagRepairWorker.KEY_ANSWERED, 0),
                                    unanswered = data.getInt(DownloadTagRepairWorker.KEY_UNANSWERED, 0),
                                    requests = data.getInt(DownloadTagRepairWorker.KEY_REQUESTS, 0),
                                    tagged = data.getInt(DownloadTagRepairWorker.KEY_TAGGED, 0),
                                    unchanged = data.getInt(DownloadTagRepairWorker.KEY_UNCHANGED, 0),
                                    unsupported = data.getInt(DownloadTagRepairWorker.KEY_UNSUPPORTED, 0),
                                    failed = data.getInt(DownloadTagRepairWorker.KEY_FAILED, 0),
                                    queued = data.getInt(DownloadTagRepairWorker.KEY_QUEUED, 0),
                                    files = DownloadTagRepairWorker.filesOf(data),
                                    dryRun = data.getBoolean(DownloadTagRepairWorker.KEY_DRY_RUN, false),
                                    stopped = data.getString(DownloadTagRepairWorker.KEY_ERROR) != null,
                                ),
                        )
                    }
                }
            }
        }
    }

private const val TAG = "TagRepairViewModel"
