package com.getinfinitary.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneReach
import com.getinfinitary.kit.PhoneSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How often the update is read again while it moves on by itself. */
private const val POLL_MS = 3_000L

/**
 * The computer's own update, seen and started from the phone (docs/android.md, "Updating the computer"): the line under
 * the message box shows while the versions differ or an update is under way, and Settings, General always shows the row
 * (`row`). Update asks first, naming the work that finishes before the restart.
 */
@Composable
fun HomeUpdateControls(session: PhoneSession, row: Boolean = false) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val supported by session.homeUpdates.collectAsState()
    val update by session.homeUpdate.collectAsState()
    val line by session.homeUpdateLine.collectAsState()
    val reach by session.reach.collectAsState()
    val access by session.access.collectAsState()
    val restarting by session.homeRestarts.collectAsState()
    val mac by session.mac.collectAsState()
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val name = mac.name
    val inReach = reach == PhoneReach.InReach
    // The phone reads the update again only while it moves on by itself, or while the versions differ, when bringing the
    // computer up to date is the way back to changes.
    val polls = supported && inReach && (update?.underWay == true || access != "full")

    LaunchedEffect(supported && inReach) { if (supported && inReach) runCatching { session.readHomeUpdate() } }
    LaunchedEffect(polls) {
        while (polls) {
            delay(POLL_MS)
            runCatching { session.readHomeUpdate() }.onFailure { if (it is CancellationException) throw it }
        }
    }

    fun press(ask: suspend () -> Unit) {
        busy = true; problem = null
        scope.launch {
            try { ask() } catch (error: CancellationException) { throw error } catch (error: PhoneError) { problem = error.message }
            busy = false
        }
    }

    // The confirmation names what the restart stops now, so Update reads the computer again first.
    fun arm() {
        busy = true; problem = null
        scope.launch {
            try { session.readHomeUpdate() } catch (error: CancellationException) { throw error } catch (error: PhoneError) { problem = error.message }
            busy = false
            if (problem == null && session.homeUpdate.value?.offersUpdate == true) confirming = true
        }
    }

    val shown = update
    val buttons: @Composable () -> Unit = {
        if (!restarting && shown != null && (shown.offersUpdate || shown.offersLater)) {
            Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
                if (shown.offersUpdate) {
                    PhoneButton(
                        if (shown.step == "failed") PhoneMessages.`viewHomeUpdateTryAgain`() else PhoneMessages.`viewHomeUpdateButton`(`name` = name),
                        enabled = !busy, tag = "home-update",
                    ) { arm() }
                }
                if (shown.offersLater) {
                    PhoneButton(PhoneMessages.`viewHomeUpdateLater`(), enabled = !busy, tag = "home-update-later") { press { session.laterHomeUpdate() } }
                }
            }
        }
        problem?.let { Text(it, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.testTag("home-update-problem")) }
    }

    if (row) {
        Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            Text(PhoneMessages.`viewHomeUpdateRow`(`name` = name), style = PhoneFonts.headline, color = palette.text)
            Text(
                if (restarting && line != null) line!! else shown?.status(name) ?: "",
                style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("home-update-status"),
            )
            buttons()
        }
    } else if (line != null && (restarting || access != "full" || shown?.underWay == true || shown?.step == "failed")) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            Text(line!!, style = PhoneFonts.caption, color = palette.secondary, textAlign = TextAlign.Center, modifier = Modifier.testTag("home-update-line"))
            buttons()
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = palette.panel,
            title = {
                Text(
                    PhoneMessages.`viewHomeUpdateConfirmTitle`(`name` = name, `version` = shown?.offered ?: shown?.version.orEmpty()),
                    style = PhoneFonts.headline, color = palette.text,
                )
            },
            text = { Text((shown?.confirmLines(name) ?: emptyList()).joinToString("\n"), style = PhoneFonts.callout, color = palette.secondary) },
            dismissButton = { PhoneButton(PhoneMessages.`viewHomeUpdateNotNow`()) { confirming = false } },
            confirmButton = {
                PhoneButton(PhoneMessages.`viewHomeUpdateButton`(`name` = name), primary = true, tag = "home-update-confirm") {
                    confirming = false
                    press { session.installHomeUpdate() }
                }
            },
        )
    }
}
