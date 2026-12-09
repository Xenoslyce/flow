package io.github.aedev.flow.ui.screens.library

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel

/**
 * One Local media page state for the whole activity, so the pages opened from it (an artist, an
 * album) read its fetched library instead of reading the device again.
 */
@Composable
internal fun sharedLocalMediaViewModel(): LocalMediaViewModel {
    val activity = LocalContext.current as? ComponentActivity
    return if (activity != null) hiltViewModel(activity) else hiltViewModel()
}
