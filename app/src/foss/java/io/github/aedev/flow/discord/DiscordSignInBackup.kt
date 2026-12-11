package io.github.aedev.flow.discord

import android.content.Context
import io.github.aedev.flow.data.backup.SealedSignIns

/** This build has no Discord presence, so a sealed backup carries no Discord link and restores none (Flow Ultra). */
object DiscordSignInBackup {
    suspend fun read(context: Context): SealedSignIns.Discord? = null

    suspend fun restore(
        context: Context,
        signIn: SealedSignIns.Discord,
    ): Boolean = false
}
