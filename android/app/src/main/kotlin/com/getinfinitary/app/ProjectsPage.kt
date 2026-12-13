package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneProjectsPage
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Settings → Projects on the phone: each project, with how it differs from a new one in the computer's row words. The
 * projects the Settings row counts come first, a project of several repositories in a list of its own named above its
 * rows, then the personal workspace in a list of its own, since it is not one of the counted projects. Adding or removing
 * a project, and its folder, need the computer and stay there.
 */
@Composable
internal fun ProjectsPage(page: PhoneProjectsPage, open: (String) -> Unit) {
    val palette = LocalPalette.current
    val lists = mutableListOf<MutableList<PhoneProjectsPage.Project>>()
    for (project in page.projects.filterNot { it.personal }) {
        val last = lists.lastOrNull()?.last()
        if (last != null && last.group?.id == project.group?.id) lists.last() += project else lists += mutableListOf(project)
    }
    page.projects.filter { it.personal }.takeIf { it.isNotEmpty() }?.let { lists += it.toMutableList() }

    page.empty?.let { NoteLine(it, Modifier.testTag("projects-empty"), palette.muted) }
    for (list in lists) {
        list.first().group?.let { named ->
            Column(Modifier.testTag("project-group-${named.id}")) {
                SectionLabel(named.name)
                Text(named.line, style = PhoneFonts.caption, color = palette.secondary)
            }
        }
        Group {
            for (project in list) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open(project.id) }
                        .padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag("project-${project.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(project.name, style = PhoneFonts.body, color = palette.text)
                        if (project.line.isNotEmpty()) Text(project.line, style = PhoneFonts.caption, color = palette.secondary)
                    }
                    Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
    NoteLine(page.foot, Modifier.testTag("projects-foot"))
}

/**
 * One project's standing choices, the ones its row on the computer holds: where its changes go, whether it asks before
 * merging, who answers its decision cards, its rigor and its cost limit. Each saves through the computer's own project
 * settings as it is chosen, and reads back what the computer kept; a choice its setup fixes shows the computer's reason.
 */
@Composable
internal fun ProjectPage(project: PhoneProjectsPage.Project, state: PhoneSettings.State, session: PhoneSession, settings: PhoneSettings) {
    val palette = LocalPalette.current
    val enabled = changesOn(session) && project.id !in state.changing
    fun configure(key: String, value: JsonElement) = session.launch { settings.configure(project.id, PhoneJson.obj(key to value)) }

    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        PageName(project.name)
        project.path?.let { path ->
            SelectionContainer { Text(path, style = PhoneFonts.mono, color = palette.muted, modifier = Modifier.testTag("project-path")) }
        }
    }

    val delivery = project.delivery
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        ChoiceHeading(delivery.title, delivery.description)
        val fixed = delivery.fixed
        if (fixed != null) Text(fixed, style = PhoneFonts.callout, color = palette.muted)
        else Group {
            Column(Modifier.selectableGroup()) {
                for (choice in delivery.choices) {
                    val picked = choice.value == delivery.value
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(picked, enabled = enabled, role = Role.RadioButton) { if (!picked) configure("delivery", JsonPrimitive(choice.value)) }
                            .padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag("project-delivery-${choice.value}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(choice.label, style = PhoneFonts.body, color = palette.text, modifier = Modifier.weight(1f))
                        Radio(picked)
                    }
                }
            }
        }
        for (note in project.notes) Text(note.text, style = PhoneFonts.caption, color = if (note.warn) palette.warning else palette.secondary)
    }

    val asks = project.asks
    Group {
        SwitchRow(asks.asksFirst, enabled = enabled && !asks.fixed, tag = "project-asks", set = { first -> configure("autonomy", JsonPrimitive(!first)) }) {
            Text(asks.title, style = PhoneFonts.headline, color = palette.text)
            Text(asks.label, style = PhoneFonts.callout, color = palette.text, modifier = Modifier.testTag("project-asks-label"))
            Text(asks.description, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.testTag("project-asks-words"))
        }
    }

    project.decisionCards?.let { cards ->
        Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            ChoiceHeading(cards.title, cards.description)
            Pills(cards.choices, cards.value, "project-decision-cards", enabled) { configure("decisionCards", JsonPrimitive(it)) }
            Text(cards.consents, style = PhoneFonts.caption, color = palette.secondary)
        }
    }

    val rigor = project.rigor
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        ChoiceHeading(rigor.title, rigor.description)
        val fixed = rigor.fixed
        if (fixed != null) Text(fixed, style = PhoneFonts.callout, color = palette.muted)
        else Pills(rigor.choices, rigor.value, "project-rigor", enabled) { configure("rigor", JsonPrimitive(it)) }
    }

    project.cost?.let { CostLimit(it, enabled) { limit -> configure("costLimit", limit) } }
    ProblemLine(state.problem)
}

@Composable
private fun ChoiceHeading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = PhoneFonts.headline, color = LocalPalette.current.text)
        Text(description, style = PhoneFonts.caption, color = LocalPalette.current.secondary)
    }
}

/** The project's cost limit: follow the computer's, none, or an amount of its own, typed and saved with its own button. */
@Composable
private fun CostLimit(cost: PhoneProjectsPage.Cost, enabled: Boolean, set: (JsonElement) -> Unit) {
    val palette = LocalPalette.current
    var amount by remember { mutableStateOf(words(cost.usd)) }
    var typing by remember { mutableStateOf(false) }
    var chose by remember { mutableStateOf(false) }
    val field = remember { BringIntoViewRequester() }
    // What the computer kept shows unless the person is typing over it.
    LaunchedEffect(cost.usd) { if (!typing) amount = words(cost.usd) }
    // Choosing an amount of its own uncovers the amount under the choices, which may sit below the sheet's edge.
    LaunchedEffect(chose, cost.value) { if (chose && cost.value == "amount") field.bringIntoView() }
    val entered = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    val canSave = enabled && entered != null && entered != cost.usd
    fun save() { if (canSave) set(PhoneJson.obj("usd" to JsonPrimitive(entered))) else amount = words(cost.usd) }

    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        ChoiceHeading(cost.title, cost.description)
        Pills(cost.choices, cost.value, "project-cost", enabled) { value ->
            chose = value == "amount"
            set(when (value) {
                "follow" -> JsonNull
                "none" -> PhoneJson.obj("none" to JsonPrimitive(true))
                else -> PhoneJson.obj("usd" to JsonPrimitive(cost.usd))
            })
        }
        if (cost.value == "amount") {
            Row(
                Modifier.bringIntoViewRequester(field),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
            ) {
                Text("$", style = PhoneFonts.body, color = palette.muted)
                PhoneField(
                    amount, { amount = it }, cost.amountLabel, Modifier.width(140.dp).onFocusChanged { typing = it.isFocused },
                    tag = "project-cost-amount", singleLine = true, enabled = enabled,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                Spacer(Modifier.weight(1f))
                PhoneButton(cost.save, enabled = canSave, tag = "project-cost-save", onClick = ::save)
            }
        }
    }
}

@Composable
private fun Radio(on: Boolean) {
    val palette = LocalPalette.current
    Box(Modifier.size(20.dp).border(1.5.dp, if (on) palette.accent else palette.lineStrong, CircleShape), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(11.dp).background(palette.accent, CircleShape))
    }
}

private fun words(usd: Double): String = if (usd == Math.rint(usd)) usd.toLong().toString() else usd.toString()
