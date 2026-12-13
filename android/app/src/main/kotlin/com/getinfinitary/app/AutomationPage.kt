package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneAutomationPage
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneRuleAction
import com.getinfinitary.kit.PhoneRulePage
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings

/**
 * Settings → Automation on the phone: each rule with its state, schedule and next run in the computer's words, and the
 * computer's own Pause, Resume, Apply and Pause all. A rule opens to what it is and what it ran; a draft turns on after
 * the computer's review. Making, changing and deleting a rule stay on the computer.
 */
@Composable
internal fun AutomationPage(
    page: PhoneAutomationPage,
    state: PhoneSettings.State,
    session: PhoneSession,
    settings: PhoneSettings,
    open: (String) -> Unit,
    review: (String) -> Unit,
) {
    val palette = LocalPalette.current
    val changes = changesOn(session)
    var confirming by remember { mutableStateOf(false) }
    NoteLine(page.lead)
    page.unreadable?.let { NoteLine(it, Modifier.testTag("automation-unreadable"), palette.warning) }
    page.empty?.let { NoteLine(it, Modifier.testTag("automation-empty"), palette.muted) }
    if (page.rules.isNotEmpty()) {
        Group {
            for (rule in page.rules) {
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { open(rule.id) }
                        .padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag("automation-rule-${rule.id}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
                        Dot(rule.tone)
                        Text(rule.title, style = PhoneFonts.body, color = palette.text, modifier = Modifier.weight(1f))
                        Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
                    }
                    Row(
                        Modifier.padding(start = 8.dp + PhoneTheme.space2),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(rule.`when`, style = PhoneFonts.caption, color = palette.secondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                rule.next.term?.let { Text(it, style = PhoneFonts.caption, color = palette.muted) }
                                Text(rule.next.value, style = PhoneFonts.caption, color = palette.secondary)
                            }
                        }
                        rule.action?.let { action ->
                            PhoneButton(
                                action.label, primary = action.id == "review" || action.id == "apply",
                                enabled = changes && rule.id !in state.changing, tag = "automation-${action.id}-${rule.id}",
                            ) { act(session, settings, rule.id, action) { review(rule.id) } }
                        }
                    }
                }
            }
        }
        PhoneButton(
            page.pauseAll.label, enabled = page.pauseAll.enabled && changes && PhoneSettings.PAUSE_ALL !in state.changing,
            tag = "automation-pause-all",
        ) { confirming = true }
    }
    ProblemLine(state.problem)
    NoteLine(page.foot, Modifier.testTag("automation-foot"))

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = palette.panel,
            title = { Text(page.pauseAll.ask, style = PhoneFonts.headline, color = palette.text) },
            dismissButton = { PhoneButton(PhoneMessages.`phoneCommonCancel`()) { confirming = false } },
            confirmButton = {
                PhoneButton(page.pauseAll.label, danger = true, tag = "automation-pause-all-confirm") {
                    confirming = false
                    session.launch { settings.pauseAll() }
                }
            },
        )
    }
}

/** One automation: its state, what it is as the computer lists it, the prompt as the first mate gets it, its one action and what it ran. */
@Composable
internal fun RulePage(page: PhoneRulePage, state: PhoneSettings.State, session: PhoneSession, settings: PhoneSettings, review: () -> Unit) {
    val palette = LocalPalette.current
    var shown by remember { mutableStateOf(emptySet<Int>()) }
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        PageName(page.title)
        Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
            Dot(page.tone)
            Text(page.state, style = PhoneFonts.callout, color = palette.text, modifier = Modifier.testTag("rule-state"))
        }
        for (note in page.notes) NoteLine(note)
    }
    Facts(page.facts, "rule")
    page.action?.let { action ->
        PhoneButton(
            action.label, primary = action.id != "pause", enabled = changesOn(session) && page.id !in state.changing, tag = "rule-${action.id}",
        ) { act(session, settings, page.id, action, review) }
    }
    ProblemLine(state.problem)
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        SectionLabel(page.history.title)
        if (page.history.runs.isEmpty()) {
            if (page.history.read) NoteLine(page.history.empty, Modifier.testTag("rule-history-empty"), palette.muted)
        } else Group {
            for (run in page.history.runs) {
                Run(run, page.history.ledTo, run.id in shown) { shown = if (run.id in shown) shown - run.id else shown + run.id }
            }
        }
    }
    NoteLine(page.foot)
}

@Composable
private fun Run(run: PhoneRulePage.Run, ledTo: String, open: Boolean, toggle: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(start = PhoneTheme.space4, end = PhoneTheme.space4, top = PhoneTheme.space3).testTag("rule-run-${run.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
            Dot(run.tone)
            Text(run.state, style = PhoneFonts.body, color = palette.text)
        }
        Text(run.line, style = PhoneFonts.mono, color = palette.secondary)
        run.note?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary) }
        if (run.led.isNotEmpty()) {
            Text(ledTo, style = PhoneFonts.caption, color = palette.muted)
            for (led in run.led) Text(led, style = PhoneFonts.caption, color = palette.text)
        }
        Row(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = toggle).testTag("rule-run-prompt-${run.id}"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
        ) {
            // The chevron points the way a line reads, so it turns down clockwise left to right and the other way right to left.
            val turn = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -90f else 90f
            Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(14.dp).rotate(if (open) turn else 0f))
            Text(run.promptTitle, style = PhoneFonts.caption, color = palette.secondary)
        }
        if (open) {
            SelectionContainer {
                Text(
                    run.prompt, style = PhoneFonts.mono, color = palette.text,
                    modifier = Modifier.fillMaxWidth().background(palette.surface, RoundedCornerShape(PhoneTheme.controlRadius)).padding(PhoneTheme.space3),
                )
            }
        }
    }
}

/**
 * The computer's review before a draft turns on: when it runs, where, its next runs and the prompt the first mate gets, in
 * the review's own words. Turn on saves it through the computer's own action; Back leaves it a draft.
 */
@Composable
internal fun RuleReviewPage(
    page: PhoneRulePage,
    review: PhoneRulePage.Review,
    state: PhoneSettings.State,
    session: PhoneSession,
    settings: PhoneSettings,
    back: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        PageName(review.title)
        Text(page.title, style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("review-rule"))
    }
    Facts(review.facts, "review")
    Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        PhoneButton(review.back, tag = "review-back", onClick = back)
        PhoneButton(review.turnOn, primary = true, enabled = review.canTurnOn && changesOn(session) && page.id !in state.changing, tag = "review-turn-on") {
            session.launch { if (settings.turnOn()) back() }
        }
    }
    ProblemLine(state.problem)
}

/** A rule's one action: a draft's review opens, Apply takes the project file's change the page showed, and the rest go to the computer as named. */
private fun act(session: PhoneSession, settings: PhoneSettings, id: String, action: PhoneRuleAction, review: () -> Unit) {
    val commit = action.commit
    when {
        action.id == "review" -> review()
        action.id == "apply" && commit != null -> session.launch { settings.applyRule(id, commit) }
        else -> session.launch { settings.setRule(id, action.id) }
    }
}
