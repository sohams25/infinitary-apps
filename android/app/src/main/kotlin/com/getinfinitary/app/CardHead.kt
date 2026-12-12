package com.getinfinitary.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneFormats
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.get
import com.getinfinitary.kit.list
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.numeric
import com.getinfinitary.kit.text
import kotlinx.serialization.json.JsonElement
import java.time.Instant
import java.time.ZoneId

/**
 * The one row of a card's head that stays in place (INF-6136): the kind of card, its marks, the task's key, which opens
 * its record, and where the task runs, which shortens first, then the minus that puts the card aside.
 */
@Composable
internal fun CardBar(card: PhoneCard, openTask: ((String) -> Unit)?, minus: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = PhoneTheme.space4, end = PhoneTheme.space2),
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically,
    ) {
        CardKind(card)
        if (card.reviewTaskId != null) Text(PhoneCardWords.reviewFinding, style = PhoneFonts.caption, color = palette.warning, maxLines = 1)
        if (card.isQuick) Chip(PhoneMessages.`cardQuickAnswer`(), "card-quick")
        val key = card.value["taskKey"].text
        val task = card.taskId ?: card.reviewTaskId
        if (key != null) {
            Text(
                key, style = PhoneFonts.mono, color = palette.secondary, maxLines = 1,
                modifier = Modifier.heightIn(min = 48.dp).then(
                    if (openTask != null && task != null) Modifier.clickable(role = Role.Button) { openTask(task) } else Modifier,
                ).wrapContentHeight(Alignment.CenterVertically).testTag("card-task-key"),
            )
        }
        card.place?.let { Text(it, style = PhoneFonts.mono, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).testTag("card-place")) }
        Spacer(Modifier.weight(1f))
        minus()
    }
}

/** The kind chip: Attention in the danger color, a note or a past card in the secondary, a decision in the accent. */
@Composable
private fun CardKind(card: PhoneCard) {
    val palette = LocalPalette.current
    val (words, color) = when (card.kind) {
        PhoneCard.Kind.Past -> PhoneMessages.`cardPastMark`() to palette.secondary
        PhoneCard.Kind.Ended -> PhoneMessages.`phoneCardsKindEnded`() to palette.secondary
        PhoneCard.Kind.Attention -> PhoneMessages.`uiCardKindAttention`() to palette.danger
        PhoneCard.Kind.Note -> PhoneMessages.`uiCardKindNote`() to palette.secondary
        PhoneCard.Kind.Decision -> PhoneMessages.`uiCardKindDecision`() to palette.accent
    }
    Text(
        words, style = PhoneFonts.micro, color = color, maxLines = 1,
        modifier = Modifier.background(palette.background, RoundedCornerShape(PhoneTheme.controlRadius))
            .padding(horizontal = PhoneTheme.space2, vertical = 4.dp).testTag("card-kind"),
    )
}

@Composable
private fun Chip(words: String, tag: String) {
    val palette = LocalPalette.current
    Text(
        words, style = PhoneFonts.micro, color = palette.secondary, maxLines = 1,
        modifier = Modifier.border(1.dp, palette.line, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp).testTag(tag),
    )
}

/** The rest of the head, which scrolls away with the body: the model and risk, the title and the revised line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardHeadRest(card: PhoneCard) {
    val palette = LocalPalette.current
    val risk = card.riskDeclared
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space3), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        if (card.model != null || risk != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                card.model?.let { Chip(it, "card-model") }
                risk?.let { RiskDots(it) }
            }
        }
        Text(card.title, style = PhoneFonts.headline, color = palette.text, modifier = Modifier.testTag("card-title"))
        revised(card)?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.testTag("card-revised")) }
    }
}

/** The Mac's revised line under the title: when the card last changed, and how much of it. */
internal fun revised(card: PhoneCard): String? {
    val changes = card.value["changes"]
    val at = changes["at"].numeric ?: return null
    if (card.isPast) return null
    val day = Instant.ofEpochMilli(at.toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
    val time = if (day == java.time.LocalDate.now()) PhoneFormats.time(at) else PhoneFormats.dateTime(at)
    return PhoneCardWords.revisedLine(time, changes["added"].numeric?.toInt() ?: 0, changes["removed"].numeric?.toInt() ?: 0, changes["rewritten"].flag)
}

@Composable
private fun levelColor(level: String?): Color {
    val palette = LocalPalette.current
    return when (PhoneCardWords.riskTone[level ?: ""]) {
        "ok" -> palette.ok
        "warn" -> palette.warning
        "danger" -> palette.danger
        else -> palette.muted
    }
}

/**
 * A merge card's risk as one row of seven dots, one per dimension in the Mac's order and in its level's color
 * (INF-1524 piece 3). A press opens a sheet naming each dimension, its level's words and the crewmate's why.
 */
@Composable
internal fun RiskDots(declared: JsonElement) {
    var open by remember { mutableStateOf(false) }
    val summary = PhoneCardWords.riskDimensions.mapNotNull { dimension ->
        declared[dimension.id]["level"].text?.let { dimension.levels[it] }?.let { "${dimension.label}: $it" }
    }.joinToString(", ")
    Row(
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(PhoneTheme.controlRadius))
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = PhoneTheme.space2).semantics { contentDescription = PhoneMessages.`phoneCardRisk`(); stateDescription = summary }
            .testTag("card-risk"),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        for (dimension in PhoneCardWords.riskDimensions) {
            Box(Modifier.size(8.dp).background(levelColor(declared[dimension.id]["level"].text), CircleShape))
        }
    }
    if (open) RiskSheet(declared) { open = false }
}

/** Each dimension as the Mac's note reads it: "Label · level words", then the line the crewmate gave. */
@Composable
private fun RiskSheet(declared: JsonElement, onClose: () -> Unit) {
    val palette = LocalPalette.current
    PhoneSheet(frosted = false, onClose = onClose) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space5).testTag("risk-sheet"),
            verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
        ) {
            Text(PhoneMessages.`phoneCardRisk`(), style = PhoneFonts.headline, color = palette.text)
            for (dimension in PhoneCardWords.riskDimensions) {
                val level = declared[dimension.id]["level"].text
                Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3), modifier = Modifier.testTag("risk-${dimension.id}")) {
                    Box(Modifier.padding(top = 6.dp).size(8.dp).background(levelColor(level), CircleShape))
                    Column(Modifier.weight(1f)) {
                        Text("${dimension.label} · ${level?.let { dimension.levels[it] }.orEmpty()}", style = PhoneFonts.callout, color = palette.text)
                        Text(declared[dimension.id]["why"].text.orEmpty(), style = PhoneFonts.caption, color = palette.secondary)
                    }
                }
            }
        }
    }
}

/**
 * What happens after the merge, below a merge card's body (INF-3149): the captain's own actions first under a lead in the
 * warning color, then the steps the crew starts on its own, each with its goal, what it waits for and who does it. A card
 * that merges nothing, such as a plan, leads its body with the steps for the captain, in the words that say no merge
 * comes first. A card with neither draws nothing.
 */
@Composable
internal fun AfterMerge(actions: List<JsonElement>, steps: List<JsonElement>, merges: Boolean) {
    if (actions.isEmpty() && steps.isEmpty()) return
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().border(BorderStroke(1.dp, palette.line), RoundedCornerShape(PhoneTheme.controlRadius)).padding(PhoneTheme.space3),
        verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
    ) {
        if (actions.isNotEmpty()) {
            Group(if (merges) PhoneCardWords.requiredActionsLead else PhoneCardWords.captainStepsLead, palette.warning, "card-required-actions") {
                for (action in actions) {
                    Entry(
                        "${action["title"].text.orEmpty()} · ${action["target"].text.orEmpty()}",
                        listOfNotNull(action["consequence"].text, action["whyOnlyYou"].text?.let { PhoneMessages.`cardWhyOnlyYou`(`reason` = it) }),
                    )
                }
            }
        }
        if (steps.isNotEmpty()) {
            Group(PhoneCardWords.afterMergeLead, palette.text, "card-after-merge") {
                for (step in steps) {
                    val waits = step["waitsFor"].list.mapNotNull { it.text }
                    Entry(
                        (step["key"].text?.let { "$it " } ?: "") + step["title"].text.orEmpty(),
                        listOfNotNull(step["goal"].text, waits.takeIf { it.isNotEmpty() }?.let(PhoneCardWords::afterMergeWait), PhoneCardWords.afterMergeDoer[step["doer"].text ?: "crewmate"]),
                    )
                }
            }
        }
    }
}

@Composable
private fun Group(lead: String, color: Color, tag: String, rows: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        Text(lead, style = PhoneFonts.callout, color = color)
        rows()
    }
}

@Composable
private fun Entry(title: String, lines: List<String>) {
    val palette = LocalPalette.current
    Column {
        Text(title, style = PhoneFonts.callout, color = palette.text)
        for (line in lines) Text(line, style = PhoneFonts.caption, color = palette.secondary)
    }
}
