package io.github.aedev.flow.discord

import android.content.Context
import io.github.aedev.flow.data.backup.SealedSignIns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The open profile's Discord link for a sealed backup (Flow Ultra, docs/ultra/encrypted-backups.md). The tokens come
 * out of [DiscordTokenStore] only to go into the sealed file, and go back in sealed with this phone's own Keystore.
 */
object DiscordSignInBackup {
    suspend fun read(context: Context): SealedSignIns.Discord? {
        val tokens = withContext(Dispatchers.IO) { DiscordTokenStore(context).load() } ?: return null
        val preferences = DiscordPreferences(context)
        return SealedSignIns.Discord(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            expiresAtEpochSeconds = tokens.expiresAtEpochSeconds,
            accountLabel = preferences.linkedAccountLabel.first(),
            enabled = preferences.enabled.first(),
        )
    }

    /** Puts the link back; presence reconnects with it the next time it is on and something plays. */
    suspend fun restore(
        context: Context,
        signIn: SealedSignIns.Discord,
    ): Boolean {
        withContext(Dispatchers.IO) {
            DiscordTokenStore(context).save(
                DiscordAuthTokens(
                    accessToken = signIn.accessToken,
                    refreshToken = signIn.refreshToken,
                    expiresAtEpochSeconds = signIn.expiresAtEpochSeconds,
                ),
            )
        }
        val preferences = DiscordPreferences(context)
        preferences.setLinkedAccountLabel(signIn.accountLabel)
        preferences.setEnabled(signIn.enabled)
        return true
    }
}
