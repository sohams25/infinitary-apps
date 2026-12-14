package com.getinfinitary.app

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.getinfinitary.kit.Confirm
import com.getinfinitary.kit.Outcome
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSecrets
import com.getinfinitary.kit.PhoneSecretsState.Standing
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.get
import com.getinfinitary.kit.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonElement
import java.security.Signature
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The system's confirmation for one signature (docs/android.md, "Secrets approvals"): BiometricPrompt over the key's own
 * `Signature`, so the key signs only for the decision the person just confirmed. A strong biometric or the screen lock
 * confirms on Android 11 and later; Android 10 takes a strong biometric alone. Each decision gets a fresh prompt.
 */
class ActivityConfirm(private val activity: FragmentActivity) : Confirm {
    override suspend fun confirm(signature: Signature, reason: String): Signature = suspendCancellableCoroutine { waiting ->
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val authorized = result.cryptoObject?.signature
                if (authorized != null) waiting.resume(authorized) else waiting.resumeWithException(notConfirmed())
            }

            // A cancel, a lockout or a sensor that failed ends the prompt; a finger that did not match leaves it open.
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (waiting.isActive) waiting.resumeWithException(notConfirmed())
            }
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(PhoneMessages.`phoneApprovalPromptTitle`())
            .setSubtitle(reason)
            .setConfirmationRequired(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                else setAllowedAuthenticators(BIOMETRIC_STRONG).setNegativeButtonText(PhoneMessages.`phoneCommonCancel`())
            }
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(signature))
        waiting.invokeOnCancellation { prompt.cancelAuthentication() }
    }

    private fun notConfirmed() = PhoneError.Refused(PhoneMessages.`phoneApprovalNotConfirmed`())
}

/** The activity a composable runs in, which the system's confirmation needs. */
internal fun Context.fragmentActivity(): FragmentActivity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is FragmentActivity) return context
        context = context.baseContext
    }
    return null
}

/** What confirms each Allow on this phone, in the words Settings and the card use: the screen lock too from Android 11. */
private fun confirmationWords(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PhoneMessages.`phoneApprovalConfirmAndroid`() else PhoneMessages.`phoneApprovalConfirmAndroidBiometric`()

/**
 * Settings, Devices: this phone's Secrets approvals (docs/secrets.md, "Remote decisions"; the iPhone's `approvals`). One
 * switch, Approves secret uses, the same one Settings, Devices shows beside this phone on the computer. Turning it on
 * offers this phone's key, and the computer's code comparison stays the one confirmation. Turning it off is the
 * computer's, which confirms that too, so here it says where. It shows only while the computer offers Secrets.
 */
@Composable
internal fun SecretsApprovalsSection(session: PhoneSession) {
    val secrets = session.secrets ?: return
    val state by secrets.state.collectAsState()
    val standing = state.standing
    if (standing == Standing.Unavailable) return
    val changesOff by session.changesOff.collectAsState()
    val palette = LocalPalette.current
    val computer = session.mac.collectAsState().value.name
    val device = PhoneMessages.`phoneSettingsThisPhone`()
    val thisDevice = PhoneMessages.`phoneSettingsThisPhoneInline`()
    val confirmation = confirmationWords()
    val code = state.key?.code.orEmpty()
    val notes = Modifier.fillMaxWidth()
    // Its steps run on the session's scope, not the page's, so leaving Settings never cancels a key being made or offered.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        Text(PhoneMessages.`phoneSettingsSecretsApprovals`(), style = PhoneFonts.headline, color = palette.text)
        if (standing == Standing.Damaged) {
            // A record this phone cannot use: only this choice replaces it, under a new device name the computer confirms like a first key.
            Note(PhoneMessages.`phoneSettingsApprovalDamaged`(`computer` = computer, `device` = device), notes.testTag("approval-damaged"))
            PhoneButton(PhoneMessages.`phoneSettingsSetUpAgain`(), primary = true, enabled = !state.busy && changesOff == null, tag = "approval-set-up") {
                session.launch { secrets.setUpAgain() }
            }
            Note(PhoneMessages.`phoneSettingsApprovalEarlierListed`(`computer` = computer, `device` = thisDevice), notes)
        } else {
            val on = standing == Standing.Enrolled || standing == Standing.Offered
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(PhoneMessages.`phoneSettingsApprovesSecretUses`(), style = PhoneFonts.body, color = palette.text, modifier = Modifier.weight(1f))
                // A switch that waits while it is on keeps its tint, dimmed, so it never reads as off.
                Switch(
                    checked = on, onCheckedChange = { turnedOn -> if (turnedOn && !on) session.launch { secrets.setUp() } },
                    enabled = !on && !state.busy && changesOff == null,
                    modifier = Modifier.testTag("approval-switch").semantics { contentDescription = PhoneMessages.`phoneSettingsApprovesSecretUses`() },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent,
                        disabledCheckedTrackColor = palette.accent.copy(alpha = 0.45f), disabledCheckedThumbColor = palette.onAccent,
                        disabledCheckedBorderColor = Color.Transparent,
                        uncheckedTrackColor = palette.raised, uncheckedThumbColor = palette.muted, uncheckedBorderColor = palette.lineStrong,
                    ),
                )
            }
            when (standing) {
                Standing.Offered -> {
                    Note(PhoneMessages.`phoneSettingsApprovalConfirmOn`(`computer` = computer), notes)
                    Text(code, style = PhoneFonts.title, color = palette.text,
                        modifier = Modifier.testTag("approval-code").semantics { contentDescription = PhoneMessages.`phoneSettingsApprovalCode`(`code` = code) })
                    Note(PhoneMessages.`phoneSettingsApprovalCodesDiffer`(), notes)
                }
                Standing.Enrolled -> {
                    Note(PhoneMessages.`phoneSettingsApprovalEnrolled`(`confirmation` = confirmation, `device` = device), notes.testTag("approval-enrolled"))
                    Text(PhoneMessages.`phoneSettingsApprovalCode`(`code` = code), style = PhoneFonts.mono, color = palette.muted, modifier = Modifier.testTag("approval-code"))
                    Note(PhoneMessages.`phoneSettingsApprovalTurnOff`(`computer` = computer), notes)
                }
                Standing.Replaced -> Note(PhoneMessages.`phoneSettingsApprovalReplaced`(`computer` = computer, `device` = thisDevice), notes)
                else -> Note(PhoneMessages.`phoneSettingsApprovalOffer`(`computer` = computer, `confirmation` = confirmation, `device` = thisDevice), notes)
            }
        }
        state.problem?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.testTag("approval-problem")) }
    }
}

@Composable
private fun Note(words: String, modifier: Modifier) {
    Text(words, style = PhoneFonts.callout, color = LocalPalette.current.secondary, modifier = modifier)
}

/** A use card's choices only the computer makes, such as Always allow: [ApprovalFoot] draws them as links, so the choices made here keep one row. */
@Composable
internal fun approvalLinks(session: PhoneSession, card: PhoneCard): List<JsonElement> {
    val secrets = session.secrets ?: return emptyList()
    val state by secrets.state.collectAsState()
    val use = state.approvals?.waiting?.firstOrNull { it.card == card.id } ?: return emptyList()
    return card.actions.filter { secrets.choice(it["id"].text, use) == PhoneSecrets.Choice.OnComputer }
}

/**
 * Under a use card's body: each secret it asks for, named as the computer's card names it, then what each Allow here asks
 * for, or where to set approvals up, with the [links] after it. It shows only for a card the computer holds a waiting use for.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApprovalFoot(session: PhoneSession, card: PhoneCard, links: List<JsonElement>, enabled: Boolean, onChoose: (JsonElement) -> Unit) {
    val secrets = session.secrets ?: return
    val state by secrets.state.collectAsState()
    val use = state.approvals?.waiting?.firstOrNull { it.card == card.id } ?: return
    val palette = LocalPalette.current
    for (secret in use.namesBeyond(card.title)) {
        Text("${secret.label}  ${use.detail(secret).joinToString(" · ")}".trim(), style = PhoneFonts.callout, color = palette.text,
            modifier = Modifier.padding(horizontal = PhoneTheme.space4).testTag("approval-secret-${secret.ref}")
                .semantics { contentDescription = use.named(secret) })
    }
    val note = when {
        secrets.shares(use) -> null
        secrets.allows(use) -> PhoneMessages.`phoneCardsApprovalAsks`(`confirmation` = confirmationWords())
        else -> PhoneMessages.`phoneCardsApprovalTurnOn`(`computer` = session.mac.value.name)
    }
    if (note == null && links.isEmpty()) return
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
        note?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.align(Alignment.CenterVertically).testTag("approval-note")) }
        for (action in links) {
            Text(
                action["label"].text ?: PhoneMessages.`phoneCardsChooseFallback`(), style = PhoneFonts.caption, color = if (enabled) palette.accent else palette.muted,
                modifier = Modifier.heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button) { onChoose(action) }
                    .wrapContentHeight(Alignment.CenterVertically).testTag("card-action-${action["id"].text}"),
            )
        }
    }
    Spacer(Modifier.height(PhoneTheme.space2))
}

/**
 * A press on a choice of a card the computer holds a Secrets use for: an enrolled phone allows it with the person's
 * confirmation and signature, any phone may refuse it, and a choice it cannot make here says where (docs/secrets.md,
 * "Remote decisions"). Returns false when the press is the card's own, which refuses or answers every row of a card that
 * lists several uses as any card's choice does. [working] tells the card to hold its choices while a decision is out.
 */
internal fun answerApproval(session: PhoneSession, card: PhoneCard, action: JsonElement, activity: FragmentActivity?, working: (Boolean) -> Unit): Boolean {
    val secrets = session.secrets ?: return false
    val use = secrets.use(card.id) ?: return false
    val computer = session.mac.value.name
    val decision: suspend () -> Outcome = when (secrets.choice(action["id"].text, use)) {
        PhoneSecrets.Choice.Card -> return false
        PhoneSecrets.Choice.SetUpFirst -> { session.say(PhoneMessages.`phoneCardsApprovalTurnOn`(`computer` = computer), card.id); return true }
        PhoneSecrets.Choice.OnComputer -> { session.say(PhoneMessages.`phoneCardsDoThisOn`(`computer` = computer), card.id); return true }
        PhoneSecrets.Choice.Deny -> ({ secrets.deny(use) })
        PhoneSecrets.Choice.Allow -> {
            if (activity == null) { session.say(PhoneMessages.`phoneApprovalNotConfirmed`(), card.id); return true }
            ({ secrets.allow(use, ActivityConfirm(activity)) })
        }
    }
    working(true)
    session.launch {
        try {
            when (val outcome = decision()) {
                Outcome.Accepted -> {}
                Outcome.StillWaiting -> say(PhoneMessages.`phoneCardsApprovalStillWaiting`(), card.id)
                is Outcome.Refused -> say(outcome.words, card.id)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Nothing leaves the phone for a decision that failed before the computer answered, so the words say so.
            say((error as? PhoneError)?.message ?: PhoneMessages.`phoneApprovalNotConfirmed`(), card.id)
        } finally { working(false) }
    }
    return true
}
