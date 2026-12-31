package dev.mox.eq.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** App-wide dialogs and transient messages, so any code can ask a question without owning UI state. */
object Ui {
    class Confirm(val title: String, val text: String, val yes: String, val go: () -> Unit)
    class Prompt(val title: String, val initial: String, val hint: String, val number: Boolean, val go: (String) -> Unit)
    class Pick(val title: String, val options: List<String>, val go: (Int) -> Unit)
    var confirm by mutableStateOf<Confirm?>(null)
    var prompt by mutableStateOf<Prompt?>(null)
    var pick by mutableStateOf<Pick?>(null)
    var info by mutableStateOf<Pair<String, String>?>(null)
    var toast by mutableStateOf<String?>(null)
    fun ask(title: String, text: String = "", yes: String = "OK", go: () -> Unit) { confirm = Confirm(title, text, yes, go) }
    fun input(title: String, initial: String = "", hint: String = "", number: Boolean = false, go: (String) -> Unit) { prompt = Prompt(title, initial, hint, number, go) }
    fun choose(title: String, options: List<String>, go: (Int) -> Unit) { pick = Pick(title, options, go) }
    fun say(s: String) { toast = s }
}

@Composable
fun DialogHost() {
    val lk = LocalLook.current
    Ui.info?.let { (t, x) -> AlertDialog({ Ui.info = null }, { Link("Close") { Ui.info = null } }, title = { T(t, size = 18) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { T(x, size = 14, color = lk.muted) } }) }
    Ui.confirm?.let { c -> AlertDialog({ Ui.confirm = null }, { Link(c.yes) { Ui.confirm = null; c.go() } }, dismissButton = { Link("Cancel", color = lk.muted) { Ui.confirm = null } },
        title = { T(c.title, size = 18) }, text = if (c.text.isEmpty()) null else ({ T(c.text, size = 14, color = lk.muted) })) }
    Ui.prompt?.let { p ->
        var v by remember(p) { mutableStateOf(p.initial) }
        AlertDialog({ Ui.prompt = null }, { Link("OK") { Ui.prompt = null; p.go(v.trim()) } }, dismissButton = { Link("Cancel", color = lk.muted) { Ui.prompt = null } },
            title = { T(p.title, size = 18) }, text = { OutlinedTextField(v, { v = it.take(64) }, singleLine = true, placeholder = { T(p.hint, color = lk.muted) },
                keyboardOptions = if (p.number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default) })
    }
    Ui.pick?.let { p -> AlertDialog({ Ui.pick = null }, { Link("Cancel", color = lk.muted) { Ui.pick = null } }, title = { T(p.title, size = 18) },
        text = { Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            p.options.forEachIndexed { i, o -> Box(Modifier.fillMaxWidth().heightIn(min = lk.touch).tap { Ui.pick = null; p.go(i) }.padding(vertical = 10.dp)) { T(o, size = 15) } } } }) }
    Ui.toast?.let { LaunchedEffect(it) { delay(2600); Ui.toast = null } }
}
