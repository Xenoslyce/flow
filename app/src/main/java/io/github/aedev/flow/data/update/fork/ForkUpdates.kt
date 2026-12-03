package io.github.aedev.flow.data.update.fork

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

// Earlier builds kept the token in SharedPreferences of the same name; the migration moves it here and deletes that file.
private val Context.forkUpdatesDataStore: DataStore<Preferences> by safePreferencesDataStore(
    name = "fork_updates",
    scope = StoreScope.DEVICE,
    produceMigrations = { listOf(SharedPreferencesMigration(it, "fork_updates")) },
)

/** The fork this build updates from. Its releases are public; a GitHub token is only needed if it goes private again. */
object ForkUpdates {
    const val REPO = "Xenoslyce/flow"
    const val API = "https://api.github.com/repos/$REPO"
    internal const val API_HOST = "api.github.com"
    internal const val ASSET_ACCEPT = "application/octet-stream"

    /** A release asset's API address answers with the file only when asked for octet-stream, then redirects to storage. */
    fun downloadRequest(url: String): Request.Builder =
        Request.Builder().url(url).apply {
            if (url.toHttpUrlOrNull()?.host == API_HOST) header("Accept", ASSET_ACCEPT)
        }
}

/**
 * Keeps the optional GitHub token for the fork's releases and adds it to requests for the GitHub API.
 *
 * The token sits in its own device store. The backup rules list every file that may leave the device and this
 * one is not among them, and it is not a player preference, so cloud backup, device transfer, settings export
 * and sync all leave it behind.
 */
@Singleton
class ForkUpdateAuth
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
    ) {
        private val store = context.applicationContext.forkUpdatesDataStore

        /** Whether a token is saved. The token itself never leaves this class except in a request header. */
        val hasToken: StateFlow<Boolean> =
            store.data
                .map { !it[KEY_TOKEN].isNullOrBlank() }
                .stateIn(scope, SharingStarted.Eagerly, false)

        suspend fun setToken(value: String?) {
            val trimmed = value?.trim()?.takeIf { it.isNotEmpty() }
            store.edit { prefs ->
                if (trimmed == null) {
                    prefs.remove(KEY_TOKEN)
                } else {
                    prefs[KEY_TOKEN] = trimmed
                }
            }
        }

        /**
         * Runs [builder]'s request, with the token when it goes to the GitHub API. When GitHub turns the token
         * down, as it does once a token expires, the request runs again without it. OkHttp drops the token on
         * a redirect to another host, such as an APK download's storage link.
         */
        suspend fun execute(
            client: OkHttpClient,
            builder: Request.Builder,
        ): Response {
            val request = builder.build()
            val token = token()
            if (token == null || request.url.host != ForkUpdates.API_HOST) return client.newCall(request).execute()
            val signed = client.newCall(request.newBuilder().header("Authorization", "Bearer $token").build()).execute()
            if (signed.code != HTTP_UNAUTHORIZED) return signed
            signed.close()
            return client.newCall(request).execute()
        }

        private suspend fun token(): String? = store.data.first()[KEY_TOKEN]?.takeIf { it.isNotBlank() }

        companion object {
            private val KEY_TOKEN = stringPreferencesKey("github_token")
            private const val HTTP_UNAUTHORIZED = 401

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
