package io.github.aedev.flow.data.audio.eq

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.audioSettingsDataStore
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fork: an equalizer preset per output, as Poweramp has. When the phone switches to an output that
 * has a preset, that preset plays; an output set to off turns the equalizer off; any other output
 * leaves the equalizer as it is. The choices live beside the equalizer in audio_settings.
 */
@Singleton
class OutputDeviceEq
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val repository: EqualizerRepository,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val store = context.audioSettingsDataStore
        private val _current = MutableStateFlow<OutputDevice?>(null)

        /** The output music plays through now, or null before it is known or for one Flow can't follow. */
        val current: StateFlow<OutputDevice?> = _current.asStateFlow()

        /** Every output with a choice, by [OutputDevice.key]. */
        val assignments: StateFlow<Map<String, OutputEqAssignment>> =
            store.data
                .map { OutputEqAssignmentsJson.decode(it[KEY]) }
                .distinctUntilChanged()
                .stateIn(scope, SharingStarted.Eagerly, emptyMap())

        private var installed = false

        /** Starts following the output; the system tells Flow when devices come and go, so nothing polls. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun install() {
            if (installed) return
            installed = true
            val manager = context.getSystemService(AudioManager::class.java) ?: return
            scope.launch {
                outputsChanged(manager)
                    .mapLatest {
                        // A new device is listed a moment before media is routed to it.
                        delay(ROUTE_SETTLE_MS)
                        currentOutput(manager)
                    }.distinctUntilChanged()
                    .collect { device ->
                        _current.value = device
                        if (device != null) apply(device, readAssignments()[device.key])
                    }
            }
        }

        /** Plays [presetId] whenever [device] starts playing, or turns the equalizer off there when it is null. */
        fun assign(
            device: OutputDevice,
            presetId: String?,
        ) {
            val assignment = OutputEqAssignment(name = device.name, kind = device.kind, presetId = presetId)
            scope.launch {
                write { it + (device.key to assignment) }
                if (_current.value?.key == device.key) apply(device, assignment)
            }
        }

        /** [key]'s output leaves the equalizer as it is again. */
        fun forget(key: String) {
            scope.launch { write { it - key } }
        }

        private suspend fun readAssignments(): Map<String, OutputEqAssignment> = OutputEqAssignmentsJson.decode(store.data.first()[KEY])

        private suspend fun write(change: (Map<String, OutputEqAssignment>) -> Map<String, OutputEqAssignment>) {
            store.edit { prefs ->
                val next = change(OutputEqAssignmentsJson.decode(prefs[KEY]))
                if (next.isEmpty()) prefs.remove(KEY) else prefs[KEY] = OutputEqAssignmentsJson.encode(next)
            }
        }

        private suspend fun apply(
            device: OutputDevice,
            assignment: OutputEqAssignment?,
        ) {
            if (assignment == null) return
            Log.d(TAG, "Output ${device.kind} has a preset; applying it")
            // The equalizer's state belongs to the main thread, like every edit the screen makes.
            withContext(Dispatchers.Main.immediate) { repository.update { it.forOutput(assignment) } }
        }

        private fun outputsChanged(manager: AudioManager): Flow<Unit> =
            callbackFlow {
                val callback =
                    object : AudioDeviceCallback() {
                        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                            trySend(Unit)
                        }

                        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                            trySend(Unit)
                        }
                    }
                // Registering reports the devices already connected, so the first output is known at once.
                manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
                awaitClose { manager.unregisterAudioDeviceCallback(callback) }
            }

        private companion object {
            const val TAG = "OutputDeviceEq"
            const val ROUTE_SETTLE_MS = 600L
            val KEY = stringPreferencesKey("fork_eq_output_presets")
        }
    }

/** The output media plays through: the system's own answer on Android 13 and later, the likeliest one before. */
internal fun currentOutput(manager: AudioManager): OutputDevice? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val routed = runCatching { manager.getAudioDevicesForAttributes(attributes) }.getOrNull()
        routed?.firstNotNullOfOrNull(::outputOf)?.let { return it }
    }
    return manager
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .mapNotNull(::outputOf)
        .maxByOrNull { OUTPUT_PRIORITY.indexOf(it.kind) }
}

/** Android sends media to the newest kind of output connected, roughly in this order. */
private val OUTPUT_PRIORITY =
    listOf(OutputKind.SPEAKER, OutputKind.HDMI, OutputKind.LINE, OutputKind.WIRED, OutputKind.USB, OutputKind.BLUETOOTH)

private fun outputOf(info: AudioDeviceInfo): OutputDevice? {
    val kind = outputKindOf(info.type) ?: return null
    return OutputDevice.of(kind, info.productName?.toString())
}

/** Null for outputs no one listens on directly, such as an earpiece or a cast session. */
internal fun outputKindOf(type: Int): OutputKind? =
    when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> OutputKind.SPEAKER

        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> OutputKind.WIRED

        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST,
        -> OutputKind.BLUETOOTH

        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputKind.USB

        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> OutputKind.LINE

        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> OutputKind.HDMI

        else -> null
    }
