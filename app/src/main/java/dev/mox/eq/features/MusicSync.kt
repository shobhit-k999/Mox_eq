package dev.mox.eq.features

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.mox.eq.ui.Btn

/** Without the audio permission the visuals only run a demo wave, so say so on the screen itself. */
@Composable
fun MusicSyncHint(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(hasMic(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (!allowed) Btn("Allow audio to sync with music", modifier, primary = true) { ask.launch(Manifest.permission.RECORD_AUDIO) }
}
