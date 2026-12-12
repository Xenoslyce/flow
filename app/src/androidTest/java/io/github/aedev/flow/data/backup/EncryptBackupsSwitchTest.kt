package io.github.aedev.flow.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.scrobble.ScrobbleAccount
import io.github.aedev.flow.data.scrobble.ScrobbleService
import io.github.aedev.flow.data.scrobble.ScrobbleStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.PushbackInputStream
import java.security.KeyStore
import javax.inject.Inject

/**
 * The Encrypt backups switch on a real phone's Keystore (Flow Ultra, docs/ultra/encrypted-backups.md). With the
 * switch on, the automatic backup is sealed with the kept key and asks for nothing; the passphrase alone restores it;
 * a restore leaves the switch as it was; and once the Keystore loses the key, nothing is written at all. The folder
 * the schedule writes into needs the system picker, so this writes the same backup into a file instead.
 * scripts/ultra/roundtrip.sh runs it with `phase=switch`; without that it skips. Every secret here is made up.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class EncryptBackupsSwitchTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject
    lateinit var encryption: BackupEncryption

    @Inject
    lateinit var sealed: SealedBackups

    @Inject
    lateinit var coordinator: BackupCoordinator

    @Inject
    lateinit var scrobbles: ScrobbleStore

    @Inject
    lateinit var preferences: PlayerPreferences

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        assumeTrue("Run by scripts/ultra/roundtrip.sh", InstrumentationRegistry.getArguments().getString("phase") == "switch")
        hilt.inject()
    }

    @Test
    fun switchOn() =
        runBlocking<Unit> {
            assertEquals(KeptBackupKey.Off, encryption.kept())
            val plainFile = File(context.cacheDir, "switch-off.zip").apply { delete() }
            assertNull("Off, the automatic backup stays as it was", sealed.exportToFileIfOn(Uri.fromFile(plainFile)))

            scrobbles.setAccount(ScrobbleService.LISTENBRAINZ, ScrobbleAccount(USER, TOKEN))
            preferences.setAutoplayEnabled(false)

            val passphrase = PASSPHRASE.toCharArray()
            encryption.turnOn(passphrase)
            assertTrue(passphrase.all { it == Char.MIN_VALUE })
            assertEquals(BackupEncryption.Status.ON, encryption.status.first())
            val kept = String(File(context.filesDir, "datastore/$STORE_FILE").readBytes(), Charsets.ISO_8859_1)
            assertTrue("The kept key is locked with the Keystore", kept.contains("ks1:"))
            assertFalse(kept.contains(PASSPHRASE))

            // The automatic backup, sealed with the kept key: no passphrase is asked for.
            val file = File(context.cacheDir, "switch.flowenc").apply { delete() }
            val result = sealed.exportToFileIfOn(Uri.fromFile(file))
            assertTrue("Sealing ended as $result", result?.isSuccess == true)
            val bytes = file.readBytes()
            assertTrue(file.inputStream().use { BackupSeal.isSealed(PushbackInputStream(it, BackupSeal.SNIFF_BYTES)) })
            val asText = String(bytes, Charsets.ISO_8859_1)
            listOf(USER, TOKEN).forEach { assertFalse("The sealed file shows a secret in the clear", asText.contains(it)) }
            Log.i(TAG, "Sealed ${bytes.size} bytes with the kept key")

            // The passphrase alone restores it, and the restore leaves the switch on.
            scrobbles.setAccount(ScrobbleService.LISTENBRAINZ, null)
            preferences.setAutoplayEnabled(true)
            assertTrue(coordinator.importSealed(Uri.fromFile(file), PASSPHRASE.toCharArray()))
            val outcome =
                withTimeout(SETTLE_MS) {
                    coordinator.operation.first {
                        it is BackupOperation.Succeeded ||
                            it is BackupOperation.Failed
                    }
                }
            assertTrue("Restore ended as $outcome", outcome is BackupOperation.Succeeded)
            coordinator.dismiss()
            assertEquals(ScrobbleAccount(USER, TOKEN), scrobbles.current().accounts[ScrobbleService.LISTENBRAINZ])
            assertFalse(preferences.autoplayEnabled.first())
            assertEquals(BackupEncryption.Status.ON, encryption.status.first())

            // The Keystore loses the key, as on a wiped phone: nothing is written, plain or sealed.
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(SECRETS_ALIAS)
            assertEquals(KeptBackupKey.Lost, encryption.kept())
            assertEquals(BackupEncryption.Status.NEEDS_PASSPHRASE, encryption.status.first())
            val lostFile = File(context.cacheDir, "switch-lost.flowenc").apply { delete() }
            val lost = sealed.exportToFileIfOn(Uri.fromFile(lostFile))
            assertTrue("A lost key ended as $lost", lost?.exceptionOrNull() is BackupKeyLostException)
            assertFalse("Nothing was written", lostFile.exists())
            Log.i(TAG, "With the key lost, the backup wrote nothing: ${!lostFile.exists()}")

            encryption.turnOff()
            assertEquals(KeptBackupKey.Off, encryption.kept())
            file.delete()
        }

    private companion object {
        const val TAG = "EncryptSwitch"
        const val STORE_FILE = "fork_backup_encryption.preferences_pb"
        const val SECRETS_ALIAS = "flow_preference_secrets"
        const val SETTLE_MS = 120_000L
        const val PASSPHRASE = "correct horse battery staple"
        const val USER = "switch-listener"
        const val TOKEN = "switch-token-not-real"
    }
}
