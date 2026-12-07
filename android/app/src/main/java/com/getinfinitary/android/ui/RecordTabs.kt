package com.getinfinitary.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.R
import com.getinfinitary.android.tasks.Board
import com.getinfinitary.android.tasks.BoardTask
import com.getinfinitary.android.tasks.TaskFacts
import com.getinfinitary.android.tasks.TaskRecordRules
import com.getinfinitary.android.tasks.Words
import org.json.JSONObject

/** The record's Activity shows its last eight rows and keeps the rest behind Show earlier, as the Mac's does. */
private const val ACTIVITY_TAIL = 8
private val LABEL_WIDTH = 66.dp

/**
 * Info, as the Mac's record card orders it (docs/ios.md, "Talk and tasks"): what needs attention, how a closed task closed,
 * then Part of, Waits on, Holds up and Parts, each key opening that task's record; the goal with the captain's words
 * folded under it; Project, Tags, Now and Progress; and the row of facts (Model, Reasoning, the change with its checks
 * and a review's verdict). Every word comes from the ported record rules (`TaskRecordRules`, `TaskFacts`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordInfo(words: Words, task: BoardTask, json: JSONObject, board: List<JSONObject>, projects: List<JSONObject>, now: Double, onKey: (JSONObject) -> Unit) {
    val palette = LocalPalette.current
    val attention = TaskRecordRules.attention(words, task, now)
    val facts = TaskFacts(words, task, { model -> json.str("modelLabel") ?: model }, now)
    var foldOpen by remember(task.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(DesignTokens.space5), verticalArrangement = Arrangement.spacedBy(DesignTokens.space4)) {
        attention?.let { AttentionBox(it) }
        if (attention == null) TaskRecordRules.closedLine(words, task)?.let { Text(it.words(words, now), style = Type.callout, color = palette.muted) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fun taskByKey(key: String) = board.firstOrNull { it.optString("key") == key }
            task.parentId?.let { id -> board.firstOrNull { it.optString("id") == id } }?.let { parent ->
                FactRow(words(R.string.phoneRecordPartOf), keys = true) { Keys(listOf(parent.optString("key")), ::taskByKey, onKey) }
            }
            if (task.blockedBy.isNotEmpty()) FactRow(words(R.string.phoneRecordWaitsOn), keys = true) { Keys(task.blockedBy, ::taskByKey, onKey) }
            val blocks = json.optJSONArray("blocks")?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty()
            if (blocks.isNotEmpty()) FactRow(words(R.string.phoneRecordHoldsUp), keys = true) { Keys(blocks, ::taskByKey, onKey) }
            task.children?.takeIf { it.total > 0 }?.let { children ->
                FactRow(words(R.string.phoneRecordParts)) {
                    Text(words(R.string.phoneRecordPartsClosed, "closed" to children.closed, "total" to children.total), style = Type.callout, color = palette.text)
                }
            }
            val fold = TaskRecordRules.wordsFoldName(words, task)
            if (task.goal != null || fold != null) FactRow(words(R.string.phoneRecordGoal)) {
                Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                    task.goal?.let { SelectionContainer { Text(it, style = Type.callout, color = palette.text) } }
                    fold?.let { name ->
                        Text(name, style = Type.caption, color = palette.secondary, modifier = Modifier.heightIn(min = 44.dp).clickable { foldOpen = !foldOpen }
                            .wrapContentHeight(Alignment.CenterVertically))
                        if (foldOpen) YouSaid(words, task, now)
                    }
                }
            }
            val project = projects.firstOrNull { it.optString("id") == task.projectId }
            val boardProject = remember(projects, task.projectId) { Board.of(emptyList(), projects).projects.firstOrNull { it.id == task.projectId } }
            TaskRecordRules.projectFact(words, task, boardProject)?.let { FactRow(words(R.string.phoneRecordProject)) { Text(it, style = Type.callout, color = palette.text) } }
            val projectTags = project?.optJSONArray("tags")?.length() ?: 0
            val carried = task.tags.orEmpty()
            if (carried.isNotEmpty() || projectTags > 0) FactRow(words(R.string.recordFactTags)) {
                Text(if (carried.isEmpty()) words(R.string.recordTagsNone) else carried.joinToString(", ") { it.name }, style = Type.callout,
                    color = if (carried.isEmpty()) palette.muted else palette.text)
            }
            facts.now?.let { current ->
                FactRow(words(R.string.phoneRecordNow)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                        Text(current.text, style = Type.callout, color = palette.text, modifier = Modifier.weight(1f))
                        Text(TaskFacts.relativeAge(words, current.at, maxOf(now, current.at)), style = Type.micro, color = palette.muted)
                    }
                }
            }
            facts.plan?.takeIf { it.items.isNotEmpty() }?.let { plan ->
                val counts = TaskFacts.planCounts(plan.items)
                FactRow(words(R.string.phoneRecordProgress)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(words(R.string.phoneRecordPlanCount, "done" to counts.done, "total" to counts.total), style = Type.micro, color = palette.muted)
                        for (item in plan.items) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                                Dot(when (item.state) { "done" -> palette.ok; "current" -> palette.accent; else -> palette.idle })
                                Text(item.label + if (item.state == "skipped") " " + words(R.string.phoneRecordPlanSkipped) else "", style = Type.callout,
                                    color = if (item.state == "current") palette.text else palette.secondary, modifier = Modifier.weight(1f))
                                if (item.state == "done") item.since?.let { Text(TaskFacts.relativeAge(words, it, maxOf(now, it)), style = Type.micro, color = palette.muted) }
                            }
                        }
                    }
                }
            }
        }
        FactStrip(words, facts, now)
    }
}

@Composable
private fun AttentionBox(attention: TaskRecordRules.Attention) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().background((if (attention.danger) palette.danger else palette.warning).copy(alpha = 0.14f), RoundedCornerShape(DesignTokens.controlRadius))
        .padding(DesignTokens.space3), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(attention.title, style = Type.callout, color = palette.text)
        if (attention.guidance.isNotEmpty()) Text(attention.guidance, style = Type.callout, color = palette.secondary)
    }
}

@Composable
private fun FactRow(label: String, keys: Boolean = false, value: @Composable () -> Unit) {
    // A row of keys gives each key a 44 dp touch target with the key at its middle, so its label sits at that middle too.
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = if (keys) Alignment.CenterVertically else Alignment.Top) {
        Micro(label, Modifier.width(LABEL_WIDTH).padding(top = if (keys) 0.dp else 3.dp))
        Column(Modifier.weight(1f)) { value() }
    }
}

/** Task keys, each opening its record in this sheet when the board holds it; any other stays plain. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Keys(keys: List<String>, find: (String) -> JSONObject?, onKey: (JSONObject) -> Unit) {
    val palette = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        for (key in keys) {
            val other = find(key)
            if (other != null) Text(key, style = Type.data, color = palette.accent,
                modifier = Modifier.heightIn(min = 44.dp).clickable { onKey(other) }.wrapContentHeight(Alignment.CenterVertically))
            else Text(key, style = Type.data, color = palette.secondary)
        }
    }
}

/** The fold under the goal: why it was filed, why there was no plan, and what the captain said, each ask with its age. */
@Composable
private fun YouSaid(words: Words, task: BoardTask, now: Double) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        task.filing?.takeIf { task.status != "open" }?.let { filing ->
            Column {
                Micro(words(R.string.phoneRecordWhyFiled))
                Text(filing.why.ifEmpty { words(R.string.phoneRecordNoReason) }, style = Type.callout, color = palette.secondary)
            }
        }
        task.skippedPlanBecause?.takeIf { it.isNotEmpty() }?.let {
            Column { Micro(words(R.string.phoneRecordWhyNoPlan)); Text(it, style = Type.callout, color = palette.secondary) }
        }
        val started = task.userWords.orEmpty()
        val asks = TaskRecordRules.asks(task)
        if (started.isNotEmpty() || asks.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Micro(words(R.string.phoneRecordYouSaid))
            if (started.isNotEmpty()) SelectionContainer { Text(started, style = Type.callout, color = palette.text) }
            for (ask in asks) Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                Text(TaskFacts.relativeAge(words, ask.at, maxOf(now, ask.at)), style = Type.micro, color = palette.muted)
                Text(ask.text, style = Type.callout, color = palette.text)
            }
        }
    }
}

/** The row of facts under a hairline: Model, Reasoning, the change with its checks and a review's verdict, then the reasoning's footnote. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FactStrip(words: Words, facts: TaskFacts, now: Double) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val change = facts.delivery?.change
    val checks = facts.delivery?.checks
    val review = facts.delivery?.review
    if (facts.model == null && facts.reasoning == null && change == null && checks == null && review == null) return
    HorizontalDivider(color = palette.line)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(DesignTokens.space4), verticalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        facts.model?.let { Cell(words(R.string.phoneRecordModel)) { Text(it, style = Type.callout, color = palette.text, maxLines = 1) } }
        facts.reasoning?.let { Cell(words(R.string.phoneRecordReasoning)) { Text(it, style = Type.callout, color = palette.text) } }
        if (change != null || checks != null) Cell(change?.noun ?: words(R.string.phoneRecordChecks)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                change?.let { made ->
                    val label = made.label ?: made.noun
                    val url = made.url
                    if (url != null) Text(label, style = Type.callout, color = palette.accent,
                        modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } })
                    else Text(label, style = Type.callout, color = palette.text)
                }
                checks?.let { Dot(factTone(it.dot)); Text(it.spanWords(words, now), style = Type.callout, color = palette.text) }
            }
        }
        review?.let { Cell(words(R.string.phoneRecordReview)) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Dot(factTone(it.dot)); Text(it.words, style = Type.callout, color = palette.text)
        } } }
    }
    facts.reason?.let { Text(it, style = Type.caption, color = palette.muted) }
}

@Composable
private fun Cell(label: String, value: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { Micro(label); value() }
}

@Composable
private fun factTone(state: String): Color {
    val palette = LocalPalette.current
    return when (state) { "ok" -> palette.ok; "failed" -> palette.danger; "warn" -> palette.warning; else -> palette.muted }
}

/** Cards: every card the task showed, newest first, open on the stage, put aside, or closed with how it ended. An open one shows on Home. */
@Composable
fun RecordCards(words: Words, task: BoardTask, now: Double, canChange: Boolean, onCard: (BoardTask.CardRow) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = DesignTokens.space5)) {
        for (card in task.cards.orEmpty()) {
            val open = card.state == "open"
            val usable = open && (card.minimized != true || canChange)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = usable) { onCard(card) }.padding(vertical = DesignTokens.space3),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
                Text(words(if (card.kind == "note") R.string.phoneRecordCardNote else R.string.phoneRecordCardDecision), style = Type.data, color = palette.muted)
                Text(card.title, style = Type.callout, color = palette.text, modifier = Modifier.weight(1f))
                Text(when {
                    open && card.minimized == true -> words(R.string.phoneRecordCardAside)
                    open -> words(R.string.phoneRecordCardOnStage)
                    else -> words(R.string.phoneRecordCardEnded, "age" to TaskFacts.relativeAge(words, card.at, maxOf(now, card.at)),
                        "ending" to (card.ending ?: words(R.string.phoneRecordCardClosed)))
                }, style = Type.caption, color = palette.muted)
            }
            HorizontalDivider(color = palette.line)
        }
    }
}

/** Activity: the task's rows oldest first, the last eight shown and the rest behind Show earlier; each with its age, words and the task it came from. */
@Composable
fun RecordActivity(words: Words, task: BoardTask, now: Double, onKey: (String) -> Unit) {
    val palette = LocalPalette.current
    val rows = task.activityLog.orEmpty()
    val earlier = maxOf(0, rows.size - ACTIVITY_TAIL)
    var showEarlier by remember(task.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(DesignTokens.space5), verticalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        if (earlier > 0 && !showEarlier) Text(words(R.string.phoneRecordShowEarlier, "count" to earlier), style = Type.caption, color = palette.secondary,
            modifier = Modifier.heightIn(min = 44.dp).clickable { showEarlier = true }.wrapContentHeight(Alignment.CenterVertically))
        rows.forEachIndexed { index, row ->
            if (!showEarlier && index < earlier) return@forEachIndexed
            Row(horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                Text(TaskFacts.relativeAge(words, row.at, maxOf(now, row.at)), style = Type.micro, color = palette.muted, modifier = Modifier.width(30.dp))
                SelectionContainer(Modifier.weight(1f)) { Text(row.text, style = Type.callout, color = palette.text) }
                row.from?.let { key -> Text(key, style = Type.data, color = palette.accent, modifier = Modifier.clickable { onKey(key) }) }
            }
            for (line in row.actions.orEmpty()) Row(Modifier.padding(start = 38.dp), horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                Text(TaskFacts.relativeAge(words, line.at, maxOf(now, line.at)), style = Type.micro, color = palette.muted, modifier = Modifier.width(30.dp))
                Text(line.text, style = Type.callout, color = palette.secondary)
            }
        }
        Spacer(Modifier.heightIn(min = DesignTokens.space2))
    }
}
