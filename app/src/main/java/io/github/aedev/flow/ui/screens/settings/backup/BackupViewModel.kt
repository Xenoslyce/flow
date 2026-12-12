package io.github.aedev.flow.ui.screens.settings.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.backup.BackupCoordinator
import io.github.aedev.flow.data.backup.BackupEncryption
import io.github.aedev.flow.data.local.LocalDataManager
import io.github.aedev.flow.data.local.LocalDataManager.AutoBackupFrequency
import io.github.aedev.flow.data.local.LocalDataManager.AutoBackupType
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.playlist.PlaylistTransfer
import io.github.aedev.flow.data.profile.ProfileRepository
import io.github.aedev.flow.notification.AutoBackupWorker
import io.github.aedev.flow.notification.periodDays
import io.github.aedev.flow.ui.components.library.message
import io.github.aedev.flow.ui.screens.settings.SettingsViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backup & restore: manual exports and imports through the coordinator, and the automatic schedule. */
@HiltViewModel
class BackupViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        val coordinator: BackupCoordinator,
        private val preferences: PlayerPreferences,
        private val playlistTransfer: PlaylistTransfer,
        private val encryption: BackupEncryption,
        localDataManager: LocalDataManager,
        profiles: ProfileRepository,
    ) : SettingsViewModel() {
        val operation = coordinator.operation
        val frequency = preferences.autoBackupFrequency.asState(AutoBackupFrequency.NONE)
        val type = preferences.autoBackupType.asState(AutoBackupType.APP_DATA)
        val folder = preferences.autoBackupFolderUri.asState(null)
        val lastRun = localDataManager.autoBackupLastRun.asState(0L)

        /** The Encrypt backups switch (Flow Ultra): while it is on, the automatic backup is a sealed full one. */
        val encryptionStatus = encryption.status.asState(BackupEncryption.Status.OFF)

        private val _askingPassphrase = MutableStateFlow(false)

        /** True while the passphrase dialog that turns Encrypt backups on is open. */
        val askingPassphrase: StateFlow<Boolean> = _askingPassphrase.asStateFlow()

        private val _encryptionBusy = MutableStateFlow(false)

        /** True while the key is being derived from the passphrase, which takes a moment on purpose. */
        val encryptionBusy: StateFlow<Boolean> = _encryptionBusy.asStateFlow()

        /** Turning it on asks for the passphrase first; turning it off forgets the key. */
        fun setEncrypted(on: Boolean) {
            if (on) _askingPassphrase.value = true else write { encryption.turnOff() }
        }

        fun cancelPassphrase() {
            _askingPassphrase.value = false
        }

        /** Turns Encrypt backups on with [passphrase], which is wiped once the key is derived. */
        fun turnOnEncryption(passphrase: CharArray) {
            _askingPassphrase.value = false
            if (_encryptionBusy.value) {
                passphrase.fill(Char.MIN_VALUE)
                return
            }
            _encryptionBusy.value = true
            write {
                try {
                    encryption.turnOn(passphrase)
                } finally {
                    passphrase.fill(Char.MIN_VALUE)
                    _encryptionBusy.value = false
                }
            }
        }

        /** Two or more profiles: only a master backup holds them all, so the type is fixed. */
        val severalProfiles = profiles.state.map { it.profiles.size >= 2 }.asState(false)

        fun dismiss() = coordinator.dismiss()

        private val _csvImporting = MutableStateFlow(false)

        /** True while a CSV export's songs are being looked up, which can take a while for a long playlist. */
        val csvImporting: StateFlow<Boolean> = _csvImporting.asStateFlow()

        private val _csvMessages = Channel<String>(Channel.BUFFERED)
        val csvMessages: Flow<String> = _csvMessages.receiveAsFlow()

        fun importCsv(
            source: Uri,
            fallbackName: String,
        ) {
            if (_csvImporting.value) return
            _csvImporting.value = true
            viewModelScope.launch {
                try {
                    _csvMessages.send(playlistTransfer.importCsv(source, fallbackName).message(context))
                } finally {
                    _csvImporting.value = false
                }
            }
        }

        /** Re-picking the current schedule would restart its period, so it is a no-op. */
        fun setFrequency(value: AutoBackupFrequency) {
            if (value == frequency.value) return
            write {
                preferences.setAutoBackupFrequency(value)
                val days = value.periodDays()
                if (days == null) AutoBackupWorker.cancelBackup(context) else AutoBackupWorker.scheduleBackup(context, days)
            }
        }

        fun setType(value: AutoBackupType) = write { preferences.setAutoBackupType(value) }

        /** Keeps access to the new folder across restarts and gives up the old folder's grant. */
        fun setFolder(uri: Uri) =
            write {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                val previous = folder.value?.let(Uri::parse)
                context.contentResolver.takePersistableUriPermission(uri, flags)
                if (previous != null && previous != uri) {
                    runCatching { context.contentResolver.releasePersistableUriPermission(previous, flags) }
                }
                preferences.setAutoBackupFolderUri(uri.toString())
            }

        fun folderName(folder: String): String? =
            folderDisplayName(
                runCatching {
                    DocumentsContract.getTreeDocumentId(Uri.parse(folder))
                }.getOrNull(),
            )

        fun backUpNow() {
            val target = folder.value?.let(Uri::parse) ?: return
            coordinator.backUpNow(AutoBackupWorker.effectiveType(type.value, if (severalProfiles.value) 2 else 1), target)
        }
    }
