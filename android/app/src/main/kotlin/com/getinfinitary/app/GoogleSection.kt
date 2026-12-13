package com.getinfinitary.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.getinfinitary.kit.PhoneGoogle
import com.getinfinitary.kit.PhoneGoogleClientState
import com.getinfinitary.kit.PhoneGoogleWords
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import kotlinx.coroutines.launch

/**
 * Google's row in Settings, under Integrations as on the computer (docs/android.md, "Google in Settings"): who is signed
 * in, the computer's one next step for the person's own client, and Sign in or out. The sign-in and Google's keys stay on
 * the computer; this row shows its notice and page and passes the browser's return back.
 */
@Composable
fun GoogleSection(session: PhoneSession, google: PhoneGoogle) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by google.state.collectAsState()
    val mac by session.mac.collectAsState()
    val changesOff by session.changesOff.collectAsState()
    val takesReturn by session.homeTakesSignInReturn.collectAsState()
    var signingOut by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    val computer = mac.name
    val changes = changesOff == null

    // The page the computer's sign-in opened; the browser is another app, so this phone's loopback listener waits for its return.
    LaunchedEffect(state.showing) { state.showing?.let { url -> google.shown(); open(context, url) } }
    // Back from Google Cloud, the computer checks Google again (docs/integrations.md, "Google").
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (state.returning) scope.launch { google.returned() } }

    Column(Modifier.fillMaxWidth().testTag("google-section"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        Text(PhoneGoogleWords.name, style = PhoneFonts.headline, color = palette.text)
        val waiting = state.stage as? PhoneGoogle.Stage.Waiting
        if (waiting != null) Waiting(google, waiting, address, { address = it }, computer, state.busy, state.refused)
        else Standing(google, state, computer, takesReturn, changes) { signingOut = true }
        state.problem?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("google-problem")) }
    }

    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            containerColor = palette.panel,
            title = { Text(PhoneMessages.`phoneGoogleSignOutAsk`(`computer` = computer), style = PhoneFonts.headline, color = palette.text) },
            text = { Text(PhoneMessages.`phoneGoogleSignOutWarning`(), style = PhoneFonts.callout, color = palette.secondary) },
            dismissButton = { PhoneButton(PhoneMessages.`phoneComputerKeep`()) { signingOut = false } },
            confirmButton = {
                PhoneButton(PhoneMessages.`phoneGoogleSignOut`(), danger = true, tag = "google-sign-out-confirm") {
                    signingOut = false
                    scope.launch { google.signOut() }
                }
            },
        )
    }
    when (state.stage) {
        PhoneGoogle.Stage.Setup -> GoogleSetup(google, computer, state)
        PhoneGoogle.Stage.Notice -> GoogleNotice(google)
        else -> {}
    }
}

@Composable
private fun Standing(google: PhoneGoogle, state: PhoneGoogle.State, computer: String, takesReturn: Boolean, changes: Boolean, askSignOut: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val row = state.row
    val client = google.clientState
    val tone = when (client?.tone) {
        PhoneGoogleClientState.Tone.Danger -> palette.danger
        PhoneGoogleClientState.Tone.Warning -> palette.warning
        else -> palette.secondary
    }
    if (row != null) {
        Text(
            row.account?.let { PhoneMessages.`phoneGoogleSignedInAs`(`account` = it, `computer` = computer) } ?: PhoneMessages.`phoneGoogleSignedIn`(`computer` = computer),
            style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-account"),
        )
        if (client != null) {
            Text(client.words, style = PhoneFonts.callout, color = tone, modifier = Modifier.testTag("google-client-state"))
            Text(google.waitingDetail() ?: client.detail, style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-client-detail"))
        } else if (row.health == "needs_reauth") {
            Text(PhoneMessages.`phoneGoogleSignInAgainNeeded`(), style = PhoneFonts.callout, color = palette.warning)
        }
        state.cleared?.takeIf { client?.link == null }?.let {
            Text(it, style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-client-cleared").semantics { contentDescription = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            if (client != null) {
                PhoneButton(
                    if (state.checking) PhoneMessages.`integrationsGoogleChecking`() else client.nextWords,
                    primary = client.tone != PhoneGoogleClientState.Tone.Quiet,
                    enabled = !state.checking && (client.link != null || (!state.busy && changes && takesReturn)),
                    tag = "google-client-next",
                ) {
                    when (val next = client.next) {
                        is PhoneGoogleClientState.Next.Open -> { google.pressedGoogleCloud(); open(context, next.link) }
                        is PhoneGoogleClientState.Next.TurnOn -> { google.pressedGoogleCloud(); open(context, next.link) }
                        PhoneGoogleClientState.Next.SetUpAgain -> google.beginSetup()
                        PhoneGoogleClientState.Next.SignInAgain -> google.begin()
                    }
                }
            } else if (row.health == "needs_reauth") {
                PhoneButton(PhoneMessages.`phoneGoogleSignInAgain`(), primary = true, enabled = !state.busy && changes && takesReturn, tag = "google-sign-in") { google.begin() }
            }
            PhoneButton(PhoneMessages.`phoneGoogleSignOut`(), enabled = !state.busy && changes, tag = "google-sign-out", onClick = askSignOut)
        }
    } else {
        Text(PhoneMessages.`phoneGoogleInvite`(`computer` = computer), style = PhoneFonts.callout, color = palette.secondary)
        if (takesReturn) {
            if (state.needsSetup) {
                PhoneButton(PhoneMessages.`integrationsGoogleSetUp`(), primary = true, enabled = !state.busy && changes, tag = "google-set-up") { google.begin() }
            } else {
                PhoneButton(PhoneMessages.`phoneGoogleSignIn`(), primary = true, enabled = !state.busy && changes, tag = "google-sign-in") { google.begin() }
            }
        } else {
            Text(PhoneGoogleWords.updateThere(computer), style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-update-there"))
        }
    }
}

@Composable
private fun Waiting(
    google: PhoneGoogle, waiting: PhoneGoogle.Stage.Waiting, address: String, setAddress: (String) -> Unit, computer: String,
    busy: Boolean, refused: String?,
) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    Text(PhoneGoogleWords.waiting, style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-waiting"))
    Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        PhoneButton(PhoneGoogleWords.again, enabled = waiting.page != null, tag = "google-open-again") { google.openAgain() }
        PhoneButton(PhoneGoogleWords.stop, enabled = !busy, tag = "google-cancel") { scope.launch { google.cancel() } }
    }
    if (waiting.page != null && !waiting.caught) {
        Text(PhoneGoogleWords.pasteLead, style = PhoneFonts.callout, color = palette.secondary)
        PhoneField(address, setAddress, PhoneGoogleWords.pastePlaceholder, tag = "google-paste", singleLine = true)
        refused?.let { Text(it, style = PhoneFonts.callout, color = palette.danger, modifier = Modifier.testTag("google-paste-refused")) }
        PhoneButton(PhoneGoogleWords.send(computer), primary = true, enabled = !busy && address.isNotBlank(), tag = "google-paste-send") {
            scope.launch { google.paste(address) }
        }
    }
}

/**
 * The setup of the person's own Google client, in the computer's Settings words: Google's page opens in the browser,
 * where the person makes a Desktop app client, and the file Google gives for it is chosen or pasted here. The file goes
 * to the computer whole, which keeps its secret in Secrets; the field clears either way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoogleSetup(google: PhoneGoogle, computer: String, state: PhoneGoogle.State) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    var unread by remember { mutableStateOf<String?>(null) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        unread = null
        // Google's client file is a few hundred bytes; a larger file is not one, and is never read.
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readNBytes(PhoneGoogleWords.clientFileBytes + 1).toString(Charsets.UTF_8) }
        }.getOrNull()
        if (text == null || text.length > PhoneGoogleWords.clientFileBytes) unread = PhoneMessages.`integrationsGoogleClientFileNotJson`()
        else { file = text; chosen = uri.lastPathSegment }
    }
    // A sheet, as the join link's paste is, so the keyboard lifts the field, its refusal and Keep with it.
    ModalBottomSheet(onDismissRequest = google::declineSetup, containerColor = palette.panel) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space5),
            verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
        ) {
            Text(PhoneMessages.`integrationsGoogleSetupTitle`(), style = PhoneFonts.headline, color = palette.text)
            if (state.client?.refused != null) {
                Text(PhoneMessages.`integrationsGoogleStoppedDetail`(), style = PhoneFonts.callout, color = palette.danger, modifier = Modifier.testTag("google-setup-refused"))
            }
            Text(PhoneMessages.`integrationsGoogleSetupLead`(), style = PhoneFonts.callout, color = palette.secondary)
            Step(1, PhoneMessages.`integrationsGoogleSetupStepPage`())
            Column(Modifier.padding(start = PhoneTheme.space4).testTag("google-setup-page-steps"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
                for (line in listOf(
                    PhoneMessages.`integrationsGoogleSetupStepName`(), PhoneMessages.`integrationsGoogleSetupStepPolicy`(),
                    PhoneMessages.`integrationsGoogleSetupStepContinue`(),
                )) Text("• $line", style = PhoneFonts.callout, color = palette.text)
                Text(PhoneMessages.`integrationsGoogleSetupStepLeave`(), style = PhoneFonts.callout, color = palette.text)
            }
            PhoneButton(PhoneMessages.`integrationsGoogleSetupOpenPage`(), tag = "google-setup-page") { open(context, PhoneGoogleWords.setupPage) }
            Step(2, PhoneMessages.`phoneGoogleSetupStepFile`())
            PhoneField(file, { file = it; if (it.isEmpty()) chosen = null }, PhoneMessages.`integrationsGoogleSetupField`(), tag = "google-setup-file", singleLine = true)
            PhoneButton(PhoneMessages.`integrationsGoogleSetupChoose`(), enabled = !state.busy, tag = "google-setup-choose") { choose.launch("*/*") }
            chosen?.let {
                Text(PhoneMessages.`integrationsGoogleSetupChosen`(`name` = it), style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("google-setup-chosen"))
            }
            (unread ?: state.setupProblem)?.let {
                Text(it, style = PhoneFonts.callout, color = palette.danger, modifier = Modifier.testTag("google-setup-problem"))
            }
            Text(PhoneMessages.`phoneGoogleSetupStays`(`computer` = computer), style = PhoneFonts.callout, color = palette.secondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End)) {
                PhoneButton(PhoneMessages.`integrationsSignInCancel`(), tag = "google-setup-cancel", onClick = google::declineSetup)
                PhoneButton(
                    if (state.busy) PhoneMessages.`integrationsGoogleSetupKeeping`() else PhoneMessages.`integrationsGoogleSetupKeep`(),
                    primary = true, enabled = file.isNotBlank() && !state.busy, tag = "google-setup-keep",
                ) {
                    val text = file
                    file = ""; chosen = null; unread = null
                    scope.launch { google.keepClient(text) }
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, words: String) {
    Text(
        buildAnnotatedString { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$number. ") }; append(words) },
        style = PhoneFonts.callout, color = LocalPalette.current.text,
    )
}

/** Google's notice, word for word as the computer's Settings shows it; nothing is asked of the computer until Accept. */
@Composable
private fun GoogleNotice(google: PhoneGoogle) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = google::declineNotice,
        containerColor = palette.panel,
        title = { Text(PhoneGoogleWords.noticeTitle, style = PhoneFonts.headline, color = palette.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
                Text(PhoneGoogleWords.noticeLead, style = PhoneFonts.callout, color = palette.secondary)
                for (group in PhoneGoogleWords.noticeGroups) {
                    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
                        Text(group.heading, style = PhoneFonts.headline, color = palette.text)
                        for (item in group.items) {
                            Text(
                                buildAnnotatedString {
                                    item.name?.let { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$it. ") } }
                                    append(item.text)
                                },
                                style = PhoneFonts.callout, color = palette.text,
                            )
                        }
                    }
                }
                Text(PhoneGoogleWords.noticeClosing, style = PhoneFonts.callout, color = palette.secondary)
            }
        },
        dismissButton = { PhoneButton(PhoneGoogleWords.cancel, tag = "google-notice-cancel", onClick = google::declineNotice) },
        confirmButton = { PhoneButton(PhoneGoogleWords.accept, primary = true, tag = "google-accept", onClick = google::accept) },
    )
}

/** A page of Google's or Google Cloud's opens in the person's browser; a phone with none leaves the row as it was. */
private fun open(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
