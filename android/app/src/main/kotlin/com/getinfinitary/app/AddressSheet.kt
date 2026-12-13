// Ported from the community Android app by Leonardo Diego (upstream pull request #421, MIT License).
package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneAddressJoiner
import com.getinfinitary.kit.PhoneAddressStep
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSshComputer
import com.getinfinitary.kit.PhoneSshJoin

/**
 * Join by its address (the iPhone's `PhoneAddressSheet`): one field for the account and computer, such as `kun@studio`, and
 * an optional port, with the computers on this network under them; then, as the join needs them, the computer's fingerprint
 * asked once, and the password typed once or this phone's key to copy. The link the computer answers is never shown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressSheet(home: PhoneHome, onClose: () -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val joiner = remember {
        PhoneAddressJoiner(scope, home.trusted, PhoneSshKey::loadOrCreate, PhoneSshJoin::link, PhoneSshJoin::placeKey, home::pair, home::joined)
    }
    val nearby = remember { home.nearbySsh(scope) }
    val join by joiner.current.collectAsState()
    // The list looks only while the person is typing an address with the sheet open.
    DisposableEffect(join == null) {
        if (join == null) nearby.start() else nearby.stop()
        onDispose { nearby.stop() }
    }
    ModalBottomSheet(
        onDismissRequest = { joiner.cancel(); onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.panel,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space5),
            verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
        ) {
            Text(PhoneMessages.`phoneJoinAddressTitle`(), style = PhoneFonts.headline, color = palette.text)
            val joining = join
            if (joining == null) Typing(joiner, nearby)
            else Step(joining.address.host, joining.step, joining.problem, joiner) { joiner.cancel(); onClose() }
        }
    }
}

@Composable
private fun Typing(joiner: PhoneAddressJoiner, nearby: NearbySshComputers) {
    val palette = LocalPalette.current
    var address by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    val computers by nearby.computers.collectAsState()
    val failed by nearby.failed.collectAsState()
    val sweep by nearby.sweep.collectAsState()
    val typingProblem by joiner.typingProblem.collectAsState()

    Text(PhoneMessages.`phoneAddressTypingHelp`(), style = PhoneFonts.callout, color = palette.secondary)
    PhoneField(address, { address = it }, "kun@studio", tag = "ssh-address", singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
    PhoneField(port, { port = it }, PhoneMessages.`phoneAddressPortField`(), tag = "ssh-port", singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    typingProblem?.let { Text(it.message, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("ssh-typing-problem")) }

    Text(PhoneMessages.`phoneAddressOnThisNetwork`().uppercase(), style = PhoneFonts.micro, color = palette.muted)
    if (computers.isEmpty()) {
        Text(
            if (failed) PhoneMessages.`phoneAddressLookingFailed`() else PhoneMessages.`phoneAddressLooking`(),
            style = PhoneFonts.caption, color = if (failed) palette.warning else palette.secondary,
        )
    } else {
        PhoneField(account, { account = it }, PhoneMessages.`phoneAddressAccountField`(), tag = "ssh-account", singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Text(PhoneMessages.`phoneAddressAccountHelp`(), style = PhoneFonts.caption, color = palette.secondary)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(PhoneTheme.cardRadius)).background(palette.raised).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius))) {
            computers.forEachIndexed { index, computer ->
                if (index > 0) HorizontalDivider(color = palette.line)
                NearbyRow(computer, enabled = account.isNotBlank()) {
                    address = "${account.trim()}@${computer.host}"
                    port = if (computer.port == 22) "" else computer.port.toString()
                }
            }
        }
    }
    when (val state = sweep) {
        Sweep.Idle -> Text(
            PhoneMessages.`phoneAddressSweepOffer`(), style = PhoneFonts.caption, color = palette.accent,
            modifier = Modifier.heightIn(min = 48.dp).clickable { asking = true }.testTag("ssh-sweep").padding(vertical = PhoneTheme.space3),
        )
        is Sweep.Sweeping -> Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
            Text(PhoneMessages.`phoneAddressSweeping`(`count` = state.addresses), style = PhoneFonts.caption, color = palette.secondary)
        }
        Sweep.Done -> if (computers.none { it.swept }) Text(PhoneMessages.`phoneAddressSweptNone`(), style = PhoneFonts.caption, color = palette.secondary)
        Sweep.NoNetwork -> Text(PhoneMessages.`phoneAddressNoNetwork`(), style = PhoneFonts.caption, color = palette.secondary)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        PhoneButton(PhoneMessages.`phoneCommonContinue`(), primary = true, enabled = address.isNotBlank(), tag = "ssh-continue") { joiner.join(address, port) }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        containerColor = palette.panel,
        title = { Text(PhoneMessages.`phoneAddressSweepAsk`(), style = PhoneFonts.headline, color = palette.text) },
        text = { Text(PhoneMessages.`phoneAddressSweepWarning`(), style = PhoneFonts.callout, color = palette.secondary) },
        dismissButton = { PhoneButton(PhoneMessages.`phoneCommonCancel`()) { asking = false } },
        confirmButton = { PhoneButton(PhoneMessages.`phoneAddressSweepLook`(), primary = true, tag = "ssh-sweep-confirm") { asking = false; nearby.sweepNetwork() } },
    )
}

@Composable
private fun NearbyRow(computer: PhoneSshComputer, enabled: Boolean, onPress: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, onClick = onPress).testTag("nearby-ssh-${computer.id}")
            .padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3),
    ) {
        Text(computer.name, style = PhoneFonts.headline, color = if (enabled) palette.text else palette.muted)
        Text(if (computer.swept) PhoneMessages.`phoneAddressSweptLine`() else computer.host, style = PhoneFonts.caption, color = palette.secondary)
    }
}

@Composable
private fun Step(host: String, step: PhoneAddressStep, problem: Exception?, joiner: PhoneAddressJoiner, onCancel: () -> Unit) {
    val palette = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    val keyLine by joiner.keyLine.collectAsState()
    var password by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    val said = problem?.message
    when (step) {
        PhoneAddressStep.Working -> Row(Modifier.fillMaxWidth().testTag("ssh-working"), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), color = palette.accent, strokeWidth = 2.dp)
            Text(PhoneMessages.`phoneAddressSigningIn`(`computer` = host), style = PhoneFonts.callout, color = palette.secondary)
        }
        is PhoneAddressStep.Trust -> {
            Text(PhoneMessages.`phoneAddressTrustAsk`(`computer` = host), style = PhoneFonts.headline, color = palette.text)
            Text(PhoneMessages.`phoneAddressTrustLine`(`computer` = host), style = PhoneFonts.callout, color = palette.secondary)
            Text(
                step.key.fingerprint, style = PhoneFonts.mono, color = palette.text,
                modifier = Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(PhoneTheme.controlRadius)).padding(PhoneTheme.space3).testTag("ssh-fingerprint"),
            )
            Text(PhoneMessages.`phoneAddressTrustWarning`(), style = PhoneFonts.caption, color = palette.secondary)
            said?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("ssh-problem")) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End)) {
                PhoneButton(PhoneMessages.`phoneAddressNotThisOne`(), tag = "ssh-not-this-one", onClick = onCancel)
                PhoneButton(PhoneMessages.`phoneAddressTrustNamed`(`computer` = host), primary = true, tag = "ssh-trust") { joiner.trust() }
            }
        }
        is PhoneAddressStep.KeyRefused -> {
            if (step.takesPassword) {
                Text(PhoneMessages.`phoneAddressKeyRefusedPassword`(`computer` = host), style = PhoneFonts.callout, color = palette.secondary)
                PhoneField(password, { password = it }, PhoneMessages.`phoneAddressPasswordField`(`computer` = host), tag = "ssh-password", singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false), visualTransformation = PasswordVisualTransformation())
                Text(PhoneMessages.`phoneAddressCopyKeyInstead`(), style = PhoneFonts.caption, color = palette.secondary)
            } else {
                Text(PhoneMessages.`phoneAddressKeyRefused`(`computer` = host), style = PhoneFonts.callout, color = palette.secondary)
            }
            keyLine?.let { line ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(line, style = PhoneFonts.micro, color = palette.text, maxLines = 4, modifier = Modifier.weight(1f).testTag("ssh-public-key"))
                    Spacer(Modifier.size(PhoneTheme.space2))
                    PhoneButton(if (copied) PhoneMessages.`phoneCommonCopied`() else PhoneMessages.`phoneAddressCopyKey`(), tag = "ssh-copy-key") { clipboard.setText(AnnotatedString(line)); copied = true }
                }
            }
            said?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("ssh-problem")) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End)) {
                PhoneButton(PhoneMessages.`phoneCommonTryAgain`(), primary = !step.takesPassword, tag = "ssh-try-again") { password = ""; joiner.tryAgain() }
                if (step.takesPassword) {
                    PhoneButton(PhoneMessages.`phoneAddressSignInOnce`(), primary = true, enabled = password.isNotEmpty(), tag = "ssh-send-password") {
                        val typed = password; password = ""; joiner.sendPassword(typed)
                    }
                }
            }
        }
        PhoneAddressStep.Stopped -> {
            said?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("ssh-problem")) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End)) {
                PhoneButton(PhoneMessages.`phoneCommonCancel`(), onClick = onCancel)
                PhoneButton(PhoneMessages.`phoneCommonTryAgain`(), primary = true, tag = "ssh-try-again") { password = ""; joiner.tryAgain() }
            }
        }
    }
}
