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

/**
 * Fork (Milestone 2): whether the Flow DJ talks between radio songs, and in whose voice. Off, in the phone's own voice,
 * until changed; kept as a word or two in one file: "on" or "off", then the voice if it isn't the phone's ("on micah").
 * The DJ reaches its own voices, [phonon], through here.
 */
@Singleton
class FlowDjSettings
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @ApplicationScope scope: CoroutineScope,
        val phonon: PhononVoice,
    ) {
        private val file get() = ProfileFiles.file(context, StoreScope.PROFILE_SETTINGS, FILE_NAME)
        private val on = MutableStateFlow(false)
        private val chosen = MutableStateFlow(DjVoice.PHONE)
        val enabled: StateFlow<Boolean> = on.asStateFlow()
        val voice: StateFlow<DjVoice> = chosen.asStateFlow()

        init {
            scope.launch(Dispatchers.IO) {
                val words = runCatching { file.readText().trim().split(' ') }.getOrDefault(emptyList())
                on.value = words.firstOrNull() == ON
                chosen.value = DjVoice.fromWord(words.getOrNull(1))
                phonon.start()
                // A Phonon voice you picked whose download didn't finish picks up where it stopped.
                if (chosen.value.phonon && !phonon.downloaded()) phonon.download()
            }
        }

        suspend fun setEnabled(enabled: Boolean) = save(enabled, chosen.value)

        /** Picks [voice]: a Phonon voice downloads Phonon once; the phone's voice deletes it again. */
        suspend fun setVoice(voice: DjVoice) {
            save(on.value, voice)
            if (voice.phonon) phonon.download() else phonon.delete()
        }

        private suspend fun save(
            enabled: Boolean,
            voice: DjVoice,
        ) = withContext(Dispatchers.IO) {
            on.value = enabled
            chosen.value = voice
            runCatching {
                file.parentFile?.mkdirs()
                val words = listOfNotNull(if (enabled) ON else OFF, voice.word.takeIf { voice.phonon })
                file.writeText(words.joinToString(" "))
            }
        }

        private companion object {
            const val FILE_NAME = "flow_dj.txt"
            const val ON = "on"
            const val OFF = "off"
        }
    }
