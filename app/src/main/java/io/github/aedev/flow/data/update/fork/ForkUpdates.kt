package io.github.aedev.flow.data.update.fork

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** The private fork this build updates from. Its releases need a GitHub token, which [ForkUpdateAuth] adds. */
object ForkUpdates {
    const val REPO = "Xenoslyce/flow"
    const val API = "https://api.github.com/repos/$REPO"
    internal const val API_HOST = "api.github.com"
    internal const val ASSET_ACCEPT = "application/octet-stream"
}

/**
 * Keeps the GitHub token for the fork's releases and signs requests to the GitHub API with it.
 *
 * The token sits in its own SharedPreferences file. The backup rules list every file that may
 * leave the device and this one is not among them, and it is not a player preference, so cloud
 * backup, device transfer, settings export and sync all leave it behind.
 */
@Singleton
class ForkUpdateAuth
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        private val _hasToken = MutableStateFlow(!token().isNullOrBlank())

        /** Whether a token is saved. The token itself never leaves this class except in a request header. */
        val hasToken: StateFlow<Boolean> = _hasToken.asStateFlow()

        fun setToken(value: String?) {
            val trimmed = value?.trim()?.takeIf { it.isNotEmpty() }
            prefs.edit { if (trimmed == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, trimmed) }
            _hasToken.value = trimmed != null
        }

        /** Adds the token to a request for the GitHub API. Other hosts never see it. */
        fun authorize(builder: Request.Builder) {
            val token = token() ?: return
            builder.header("Authorization", "Bearer $token")
        }

        /**
         * Prepares an APK download. A release asset's API address answers with the file only when asked for
         * octet-stream, then redirects to a short-lived storage link; OkHttp drops the token on that redirect.
         */
        fun authorizeDownload(
            builder: Request.Builder,
            url: String,
        ) {
            if (url.toHttpUrlOrNull()?.host != ForkUpdates.API_HOST) return
            builder.header("Accept", ForkUpdates.ASSET_ACCEPT)
            authorize(builder)
        }

        private fun token(): String? = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }

        companion object {
            private const val FILE = "fork_updates"
            private const val KEY_TOKEN = "github_token"

            /** For the download worker, which WorkManager constructs and Hilt cannot inject. */
            fun from(context: Context): ForkUpdateAuth =
                EntryPointAccessors.fromApplication(context, ForkUpdateEntryPoint::class.java).forkUpdateAuth()
        }
    }

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ForkUpdateEntryPoint {
    fun forkUpdateAuth(): ForkUpdateAuth
}
