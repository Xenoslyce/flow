package io.github.aedev.flow.ui.screens.music

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.screens.library.MediaAccess
import io.github.aedev.flow.ui.screens.library.musicAccess
import io.github.aedev.flow.ui.screens.library.openAppPermissionSettings

private val RowPadding = 16.dp
private val RowGap = 12.dp

/**
 * Fork (Dec 27): music search shows your files only when Flow may read them, and the only screen that asked was the local
 * media page Library no longer opens. Without that access the "On this device" shelf just never appeared, so search says so
 * here and asks; after a "Don't allow" the system won't show its prompt again, so the button opens Flow's app settings.
 */
@Composable
internal fun MusicSearchFilesAccess(onGranted: () -> Unit) {
    val context = LocalContext.current
    var check by remember { mutableIntStateOf(0) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val access = remember(check) { context.musicAccess() }
    val permission =
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.TIRAMISU
        ) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            asked = true
            check++
            if (granted) onGranted()
        }
    // Access granted in app settings arrives while search is paused; look again on return.
    LifecycleResumeEffect(access) {
        if (context.musicAccess() != access) {
            check++
            onGranted()
        }
        onPauseOrDispose {}
    }
    if (access != MediaAccess.NONE) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = RowPadding, vertical = RowGap),
        horizontalArrangement = Arrangement.spacedBy(RowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.music_search_files_access_title), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.music_search_files_access_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(
            onClick = {
                val activity = context as? Activity
                val canAsk = !asked || activity?.shouldShowRequestPermissionRationale(permission) == true
                if (canAsk) launcher.launch(permission) else context.openAppPermissionSettings()
            },
        ) { Text(stringResource(R.string.music_search_files_access_allow)) }
    }
}
