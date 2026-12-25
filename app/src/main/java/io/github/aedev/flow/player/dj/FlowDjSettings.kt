package io.github.aedev.flow.player.dj

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.profile.ProfileFiles
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Fork (Milestone 2): whether the Flow DJ talks between radio songs. Off until switched on; one word in a file. */
@Singleton
class FlowDjSettings
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val file get() = ProfileFiles.file(context, StoreScope.PROFILE_SETTINGS, FILE_NAME)
        private val on = MutableStateFlow(false)
        val enabled: StateFlow<Boolean> = on.asStateFlow()

        init {
            scope.launch(Dispatchers.IO) { on.value = runCatching { file.readText().trim() == ON }.getOrDefault(false) }
        }

        suspend fun setEnabled(enabled: Boolean) =
            withContext(Dispatchers.IO) {
                on.value = enabled
                runCatching {
                    file.parentFile?.mkdirs()
                    file.writeText(if (enabled) ON else OFF)
                }
            }

        private companion object {
            const val FILE_NAME = "flow_dj.txt"
            const val ON = "on"
            const val OFF = "off"
        }
    }
