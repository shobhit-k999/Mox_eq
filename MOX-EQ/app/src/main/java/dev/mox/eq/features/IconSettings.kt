package dev.mox.eq.features

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.ui.*

/** Settings, Appearance: launcher icon choice, custom icon, start animation. */
@Composable
fun IconPanel() {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) Ui.say(if (AppIcons.custom(ctx, u)) "Confirm the shortcut on your home screen" else "This launcher cannot add shortcuts, or the picture could not be read") }
    Panel(title = "App icon") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcons.variants.forEachIndexed { i, v ->
                Column(Modifier.tap { AppIcons.apply(ctx, i); Ui.say("Icon set to ${v.name}. Your launcher may take a moment to refresh.") }, horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIconArt(v, Modifier.size(58.dp).border(if (Prefs.appIcon == i) 2.dp else 0.dp, lk.accent, RoundedCornerShape(16.dp)).padding(3.dp))
                    T(v.name, size = 11, color = if (Prefs.appIcon == i) lk.text else lk.muted)
                }
            }
        }
        Btn("Custom icon from a photo") { pick.launch("image/*") }
        Note("Built-in icons switch the launcher icon of this app. A photo becomes a separate home-screen shortcut, because Android does not let an app replace its own icon with a picture. Some launchers refresh slowly or close the app when the icon changes.")
    }
    val pickAnim = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { val ok = CustomSplash.import(ctx, u); Ui.say(if (ok) "Your start animation is set" else "That file could not be used (GIF, WebP or picture, up to 15 MB)"); if (ok) Splash.show = true } }
    Panel(title = "Start animation") {
        Btn("Use my own (GIF, WebP or picture)") { pickAnim.launch("image/*") }
        Btn("Back to the built-in animation") { CustomSplash.file(ctx).delete(); Splash.show = true }
        ToggleRow("Play start animation", Prefs.startAnim) { Prefs.startAnim = it }
        Btn("Preview animation") { Splash.show = true }
        Note("Bubbles rise and pop, then the icon bars grow out of bubbles. Tap to skip. Reduce motion makes it brief.")
    }
}
