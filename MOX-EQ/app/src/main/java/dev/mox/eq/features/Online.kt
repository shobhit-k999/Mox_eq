package dev.mox.eq.features

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.mox.eq.BuildConfig
import dev.mox.eq.core.Online
import dev.mox.eq.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OnlinePage() {
    val ctx = LocalContext.current
    var tries by remember { mutableIntStateOf(0) }
    var update by remember { mutableStateOf("Checking…") }
    var release by remember { mutableStateOf<Online.Release?>(null) }
    var messages by remember { mutableStateOf(listOf<Online.Message>()) }
    var messageState by remember { mutableStateOf("Loading…") }
    LaunchedEffect(tries) {
        release = null; update = "Checking…"; messageState = "Loading…"; messages = emptyList()
        if (!Online.configured) { update = "This build has no GitHub repository set."; messageState = update; return@LaunchedEffect }
        try {
            val r = withContext(Dispatchers.IO) { Online.latest() }
            release = r?.takeIf { Online.isNewer(it.version, BuildConfig.VERSION_NAME) }
            update = if (r == null) "No release published yet." else if (release == null) "You have the latest version." else "Version ${r.version} is available."
        } catch (e: Exception) { update = "Could not check. Is the internet on?" }
        try {
            messages = withContext(Dispatchers.IO) { Online.messages() }
            messageState = if (messages.isEmpty()) "No messages." else ""
        } catch (e: Exception) { messageState = "Could not load messages." }
    }
    Panel(title = "Update", trailing = { Link("REFRESH") { tries++ } }) {
        Note("Installed: ${BuildConfig.VERSION_NAME}")
        T(update, size = 14)
        release?.let { r ->
            if (r.notes.isNotBlank()) Note(r.notes)
            Btn("Download", primary = true) {
                try {
                    check(r.link.startsWith("https://github.com/"))
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.link)))
                } catch (e: Exception) { Ui.say("Could not open the download link") }
            }
        }
    }
    Panel(title = "Messages from the developer") {
        if (messageState.isNotEmpty()) Note(messageState)
        messages.forEach { m ->
            T(m.title, size = 14)
            Note(m.date)
            T(m.text, size = 12)
        }
    }
}
