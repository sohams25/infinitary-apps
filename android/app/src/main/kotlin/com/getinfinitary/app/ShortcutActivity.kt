package com.getinfinitary.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import com.getinfinitary.kit.PhoneGlance
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's three launcher shortcuts (docs/android.md, "Shortcuts"), the iPhone's three Shortcuts actions: Message your
 * first mate, Check what's waiting and Open a waiting card. None answers a card, merges or changes work. Each is a small
 * dialog over whatever the person was doing, so the app itself does not open, except for Open a waiting card, which opens
 * Infinitary on the card. The window counts as one of the app's, so the phone's own connection starts for it when the app
 * is not in front and stays the short while a trip away keeps it.
 */
class ShortcutActivity : ComponentActivity() {
    private val app get() = application as PhoneApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PhoneLook(appearance = app.appearance) {
                val screen by app.home.screen.collectAsState()
                val session = (screen as? PhoneHome.Screen.Joined)?.session?.takeUnless { it.isSample }
                when {
                    session == null -> Said(PhoneMessages.phoneWidgetJoin(), ::finish)
                    intent.action == MESSAGE -> MessageDialog(session, ::finish)
                    intent.action == CHECK -> CheckDialog(session, ::finish)
                    intent.action == OPEN -> OpenDialog(::open, ::finish)
                    else -> LaunchedEffect(Unit) { finish() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.home.front()
    }

    override fun onStop() {
        app.home.back()
        super.onStop()
    }

    /** Opens Infinitary on `link`, as a tap on the widget does. */
    private fun open(link: PhoneGlanceLink) {
        startActivity(openLink(this, link))
        finish()
    }

    companion object {
        const val MESSAGE = "com.getinfinitary.app.MESSAGE"
        const val CHECK = "com.getinfinitary.app.CHECK"
        const val OPEN = "com.getinfinitary.app.OPEN"
    }
}

@Composable
private fun Said(words: String, onDone: () -> Unit) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDone, containerColor = palette.panel,
        text = { Text(words, style = PhoneFonts.callout, color = palette.text) },
        confirmButton = { PhoneButton(PhoneMessages.phoneCommonClose(), primary = true, onClick = onDone) },
    )
}

/** Sends once; the words that follow say how it ended, and nothing is queued or sent again. */
@Composable
private fun MessageDialog(session: PhoneSession, onDone: () -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var words by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    val ended = said
    if (ended != null) return Said(ended, onDone)
    AlertDialog(
        onDismissRequest = { if (!sending) onDone() }, containerColor = palette.panel,
        title = { Text(PhoneMessages.phoneShortcutMessageTitle(), style = PhoneFonts.headline, color = palette.text) },
        text = {
            LaunchedEffect(Unit) { field.requestFocus() }
            PhoneField(words, { words = it }, PhoneMessages.phoneShortcutMessageAsk(), Modifier.focusRequester(field), enabled = !sending)
        },
        dismissButton = { PhoneButton(PhoneMessages.phoneCommonCancel(), enabled = !sending, onClick = onDone) },
        confirmButton = {
            PhoneButton(PhoneMessages.phoneCommonSend(), primary = true, enabled = !sending && words.isNotBlank()) {
                sending = true
                scope.launch { said = PhoneShortcut.said(PhoneShortcut.send(words, session), session.mac.value.name) }
            }
        },
    )
}

/**
 * Says what waits and works on the computer shown: fresh facts when that computer answers within
 * `PhoneShortcut.CHECK_LIMIT_MS`, otherwise the record's, with the time they were true.
 */
@Composable
private fun CheckDialog(session: PhoneSession, onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { GlanceStore(context) }
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(session) {
        val current = PhoneShortcut.until(PhoneShortcut.CHECK_LIMIT_MS) { session.readsCurrent }
        val heard = session.heardAt.value
        val fresh = if (current && heard != null) glanceOf(session, minOf(heard, System.currentTimeMillis()), null) else null
        said = PhoneShortcut.said(fresh ?: withContext(Dispatchers.IO) { store.read() }, live = fresh != null)
    }
    Said(said ?: PhoneMessages.phoneReachReaching(), onDone)
}

/** The widget's record while the dialog reads it off the main thread: `Done(null)` is a phone that kept none. */
private sealed interface Read {
    data object Pending : Read
    data class Done(val glance: PhoneGlance?) : Read
}

/** Opens the only waiting card in the record, or the one picked from them; with none waiting it opens Home and says so. */
@Composable
private fun OpenDialog(open: (PhoneGlanceLink) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val store = remember { GlanceStore(context) }
    val read by produceState<Read>(Read.Pending) { value = Read.Done(withContext(Dispatchers.IO) { store.read() }) }
    val glance = (read as? Read.Done)?.glance
    val computer = glance?.computer
    when {
        read is Read.Pending -> Unit
        glance == null || computer == null -> Said(PhoneMessages.phoneWidgetJoin(), onDone)
        glance.cards.isEmpty() -> LaunchedEffect(Unit) {
            Toast.makeText(context, PhoneMessages.cardOverlayNothing(), Toast.LENGTH_LONG).show()
            open(PhoneGlanceLink.Home)
        }
        glance.cards.size == 1 -> LaunchedEffect(Unit) { open(PhoneGlanceLink.Card(glance.cards.single().id, computer.pin)) }
        else -> AlertDialog(
            onDismissRequest = onDone, containerColor = palette.panel,
            title = { Text(PhoneMessages.phoneShortcutOpenTitle(), style = PhoneFonts.headline, color = palette.text) },
            text = {
                Column {
                    glance.cards.forEachIndexed { index, card ->
                        if (index > 0) HorizontalDivider(color = palette.line)
                        Text(
                            titled(card.key, card.title), style = PhoneFonts.callout, color = palette.text, maxLines = 2,
                            modifier = Modifier.fillMaxWidth().clickable { open(PhoneGlanceLink.Card(card.id, computer.pin)) }.padding(vertical = PhoneTheme.space3),
                        )
                    }
                }
            },
            confirmButton = { PhoneButton(PhoneMessages.phoneCommonCancel(), onClick = onDone) },
        )
    }
}
