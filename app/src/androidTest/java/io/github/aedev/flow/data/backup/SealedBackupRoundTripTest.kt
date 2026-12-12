package io.github.aedev.flow.data.backup

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import io.github.aedev.flow.BuildConfig
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.scrobble.AudioscrobblerKeys
import io.github.aedev.flow.data.scrobble.ScrobbleAccount
import io.github.aedev.flow.data.scrobble.ScrobbleService
import io.github.aedev.flow.data.scrobble.ScrobbleStore
import io.github.aedev.flow.data.scrobble.ScrobbleWebhook
import io.github.aedev.flow.data.translation.TranslationServerType
import io.github.aedev.flow.discord.DiscordSignInBackup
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
import java.security.KeyStore
import javax.inject.Inject

/**
 * A sealed full backup made on one install and restored on a clean one (Flow Ultra, docs/ultra/encrypted-backups.md).
 * scripts/ultra/roundtrip.sh runs it twice: `phase=export` seeds sign-ins and a setting and seals a backup, the app is
 * uninstalled (its data and Keystore keys go with it), then `phase=restore` checks the new install is empty, refuses
 * a wrong passphrase without changing anything, and restores everything with the right one. Without a phase it skips,
 * so a plain run of the instrumented tests is unaffected. Every secret here is made up.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SealedBackupRoundTripTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @Inject
    lateinit var coordinator: BackupCoordinator

    @Inject
    lateinit var scrobbles: ScrobbleStore

    @Inject
    lateinit var preferences: PlayerPreferences

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phase = InstrumentationRegistry.getArguments().getString("phase")

    @Before
    fun setUp() {
        assumeTrue("Run by scripts/ultra/roundtrip.sh", phase != null)
        hilt.inject()
    }

    @Test
    fun roundTrip() =
        runBlocking {
            when (phase) {
                "export" -> export()
                "restore" -> restore()
                else -> throw AssertionError("Unknown phase $phase")
            }
        }

    private suspend fun export() {
        scrobbles.setAccount(ScrobbleService.LISTENBRAINZ, ScrobbleAccount(USER, TOKEN))
        scrobbles.setOwnKeys(true, AudioscrobblerKeys(OWN_API, OWN_SECRET))
        scrobbles.saveWebhook(ScrobbleWebhook(id = "w1", name = "Hook", url = HOOK))
        preferences.setSbUserId(SB_ID)
        preferences.setTranslationServer(TranslationServerType.LIBRETRANSLATE, TRANSLATE_URL, TRANSLATE_KEY)
        preferences.setTranslationUseServer(false)
        preferences.setAutoplayEnabled(false)
        if (isGithub) assertTrue(DiscordSignInBackup.restore(context, DISCORD))

        val file = File(context.cacheDir, "roundtrip.flowenc").apply { delete() }
        assertTrue(coordinator.exportSealed(Uri.fromFile(file), PASSPHRASE.toCharArray()))
        val outcome = settled()
        assertTrue("Export ended as $outcome", outcome is BackupOperation.Succeeded)

        val sealed = file.readBytes()
        val asText = String(sealed, Charsets.ISO_8859_1)
        listOf(USER, TOKEN, OWN_SECRET, HOOK, SB_ID, TRANSLATE_KEY, DISCORD.accessToken).forEach { secret ->
            assertFalse("The sealed file shows a secret in the clear", asText.contains(secret))
        }
        writeAsShell(HANDOFF, sealed)
        Log.i(TAG, "Sealed ${sealed.size} bytes for the clean install")
    }

    private suspend fun restore() {
        // A clean install: nothing from the first one, not even the Keystore key that sealed its secrets.
        assertTrue(scrobbles.current().accounts.isEmpty())
        assertTrue(preferences.autoplayEnabled.first())
        Log.i(
            TAG,
            "Keystore key from the first install present: ${KeyStore.getInstance(
                "AndroidKeyStore",
            ).apply { load(null) }.containsAlias(SECRETS_ALIAS)}",
        )

        val file = File(context.cacheDir, "roundtrip.flowenc").apply { writeBytes(readAsShell(HANDOFF)) }
        val uri = Uri.fromFile(file)

        // Picked as a plain full backup, it asks for the passphrase instead of failing.
        assertTrue(coordinator.importMaster(uri))
        assertTrue(settled() is BackupOperation.NeedsPassphrase)
        coordinator.cancelConfirmation()

        // A wrong passphrase changes nothing.
        assertTrue(coordinator.importSealed(uri, "not the passphrase".toCharArray()))
        val refused = settled()
        assertTrue("Wrong passphrase ended as $refused", refused is BackupOperation.Failed)
        assertTrue(scrobbles.current().accounts.isEmpty())
        assertTrue(preferences.autoplayEnabled.first())
        coordinator.dismiss()

        assertTrue(coordinator.importSealed(uri, PASSPHRASE.toCharArray()))
        val outcome = settled()
        assertTrue("Restore ended as $outcome", outcome is BackupOperation.Succeeded)

        val signedIn = scrobbles.current()
        assertEquals(ScrobbleAccount(USER, TOKEN), signedIn.accounts[ScrobbleService.LISTENBRAINZ])
        assertTrue(signedIn.ownKeyEnabled)
        assertEquals(AudioscrobblerKeys(OWN_API, OWN_SECRET), signedIn.ownKeys)
        assertEquals(listOf(HOOK), signedIn.webhooks.map { it.url })
        assertEquals(SB_ID, preferences.sbUserId.first())
        val translation = preferences.translationSettings.first()
        assertEquals(TRANSLATE_URL, translation.serverUrl)
        assertEquals(TRANSLATE_KEY, translation.apiKey)
        assertFalse(translation.useServer)
        assertFalse(preferences.autoplayEnabled.first())
        if (isGithub) assertEquals(DISCORD, DiscordSignInBackup.read(context)) else assertNull(DiscordSignInBackup.read(context))
        assertTrue(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(SECRETS_ALIAS))

        file.delete()
        InstrumentationRegistry
            .getInstrumentation()
            .uiAutomation
            .executeShellCommand("rm -f $HANDOFF")
            .close()
    }

    private suspend fun settled(): BackupOperation =
        withTimeout(SETTLE_MS) { coordinator.operation.first { it !is BackupOperation.Running && it !is BackupOperation.Idle } }

    private fun writeAsShell(
        path: String,
        bytes: ByteArray,
    ) {
        // The shell command is split on spaces with no shell, so no quoting or redirection: dd writes its stdin to [path].
        val (stdout, stdin) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommandRw("dd of=$path")
        ParcelFileDescriptor.AutoCloseOutputStream(stdin).use { it.write(bytes) }
        ParcelFileDescriptor.AutoCloseInputStream(stdout).use { it.readBytes() }
        assertEquals(bytes.size, readAsShell(path).size)
    }

    private fun readAsShell(path: String): ByteArray =
        ParcelFileDescriptor
            .AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cat $path"))
            .use { it.readBytes() }

    private companion object {
        const val TAG = "SealedRoundTrip"
        const val HANDOFF = "/data/local/tmp/flow-sealed-roundtrip.flowenc"
        const val SECRETS_ALIAS = "flow_preference_secrets"
        const val SETTLE_MS = 120_000L
        const val PASSPHRASE = "correct horse battery staple"
        const val USER = "roundtrip-listener"
        const val TOKEN = "roundtrip-token-not-real"
        const val OWN_API = "roundtrip-api-key"
        const val OWN_SECRET = "roundtrip-own-secret"
        const val HOOK = "https://hooks.example.invalid/roundtrip"
        const val SB_ID = "roundtrip-sponsorblock-id"
        const val TRANSLATE_URL = "https://translate.example.invalid"
        const val TRANSLATE_KEY = "roundtrip-translate-key"
        val DISCORD =
            SealedSignIns.Discord(
                accessToken = "roundtrip-discord-access",
                refreshToken = "roundtrip-discord-refresh",
                expiresAtEpochSeconds = 4_000_000_000L,
                accountLabel = "roundtrip",
                enabled = false,
            )
        val isGithub = BuildConfig.FLAVOR == "github"
    }
}
