package com.getinfinitary.android.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.R
import com.getinfinitary.android.net.Session
import kotlinx.coroutines.delay
import org.json.JSONObject
import com.getinfinitary.android.tasks.Formats
import com.getinfinitary.android.tasks.Words

/** An Activity line's exact local time, which its age stands for and its summary shows. */
private fun exactTime(context: Context, at: Double): String = DateUtils.formatDateTime(context, at.toLong(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)

/**
 * Activity as the Mac's panel draws it, with the computer's own words (docs/ios.md, "Reading and returning"): the newest
 * line at the bottom, each line one row of its dot, its key, its words cut with an ellipsis and its age. The list opens at
 * its newest line and follows each new one while the reader is at the bottom; scrolled up, it stays where they read. A tap
 * on a line opens its summary; a tap on its key opens the task's record.
 */
@Composable
fun ActivityScreen(session: Session, onShowCard: (String) -> Unit = {}) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val words = remember(context) { Words(context) }
    var summary by remember { mutableStateOf<JSONObject?>(null) }
    var record by remember { mutableStateOf<String?>(null) }
    // Ages move on once a minute, as the iPhone's timeline does.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    if (session.feed.isEmpty()) {
        Text(stringResource(R.string.phoneActivityEmpty), style = Type.body, color = palette.secondary, modifier = Modifier.padding(DesignTokens.space5))
        return
    }
    // The session holds the feed newest first; a reversed list puts it at the bottom.
    // One copy of the feed for both the rows and their keys: the list reads its items again after newer lines arrive,
    // and keys worked out from an older read of a live feed then run short of the rows it reads.
    val lines = session.feed.toList()
    val keys = remember(lines) { lineKeys(lines) }
    val list = rememberLazyListState()
    var shownNewest by remember { mutableStateOf(keys.firstOrNull()) }
    if (keys.firstOrNull() != shownNewest) {
        // A keyed lazy list stays on the line it showed when a newer one arrives below it, so following the newest line
        // is asked for here, before the list lays out, while the reader still sat at the bottom of the last layout.
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
        shownNewest = keys.firstOrNull()
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = PaddingValues(DesignTokens.space4)) {
        itemsIndexed(lines, key = { index, _ -> keys[index] }) { _, line ->
            val key = line.str("taskKey")
            val task = key?.let { k -> session.tasks.firstOrNull { it.optString("key") == k } }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { summary = line }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2),
            ) {
                Dot(tone(line.optString("kind")))
                if (key != null) {
                    val hint = stringResource(R.string.phoneActivityOpenTaskHint)
                    if (task != null) Text(key, style = Type.micro, color = palette.muted, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { record = task.optString("id") }.semantics { onClick(hint) { record = task.optString("id"); true } }
                            .heightIn(min = 44.dp).wrapContentHeight(Alignment.CenterVertically))
                    else Text(key, style = Type.micro, color = palette.muted)
                }
                Text(line.optString("text"), style = Type.callout, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val exact = exactTime(context, line.optDouble("at"))
                Text(Formats.relativeAge(words, line.optDouble("at"), now.toDouble()), style = Type.micro, color = palette.muted,
                    modifier = Modifier.semantics { contentDescription = exact })
            }
        }
    }
    summary?.let { line ->
        val task = line.str("taskKey")?.let { k -> session.tasks.firstOrNull { it.optString("key") == k } }
        val project = task?.let { t -> session.projects.firstOrNull { it.optString("id") == t.optString("projectId") }?.str("name") }
        LineSummary(line, task?.str("title"), project) { summary = null }
    }
    record?.let { id -> session.tasks.firstOrNull { it.optString("id") == id }?.let { TaskSheet(session, it, { card -> record = null; onShowCard(card) }) { record = null } } }
}

/**
 * A line has no id of its own: its time, kind and words name it, and a repeat of the same line counts the older ones
 * before it, so a line keeps its key as newer lines arrive above it in the list.
 */
private fun lineKeys(feed: List<JSONObject>): List<String> {
    val seen = mutableMapOf<String, Int>()
    return feed.asReversed().map { line ->
        val name = "${line.optDouble("at")}|${line.optString("kind")}|${line.optString("text")}"
        val repeat = seen.merge(name, 1, Int::plus)!!
        "$name|$repeat"
    }.asReversed()
}

@Composable
private fun tone(kind: String): Color {
    val palette = LocalPalette.current
    return when (kind) {
        "ok" -> palette.accent
        "warn" -> palette.warning
        "danger" -> palette.danger
        "you" -> palette.captain
        else -> palette.muted
    }
}

/** The Mac's line summary for the line a tap chose: its key, dot and exact time, its whole words, and the task and project it is about. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LineSummary(line: JSONObject, task: String?, project: String?, onClose: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    ModalBottomSheet(onClose, containerColor = palette.panel) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = DesignTokens.space5).padding(bottom = DesignTokens.space5),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                line.str("taskKey")?.let { Text(it, style = Type.micro, color = palette.muted) }
                Dot(tone(line.optString("kind")))
                Text(exactTime(context, line.optDouble("at")), style = Type.micro, color = palette.muted)
                Spacer(Modifier.weight(1f))
                TextButton(onClose) { Text(stringResource(R.string.phoneCommonClose), style = Type.callout, color = palette.accent) }
            }
            SelectionContainer { Text(line.optString("text"), style = Type.body, color = palette.text) }
            task?.let { Fact(stringResource(R.string.phoneActivityTask), it) }
            project?.let { Fact(stringResource(R.string.phoneActivityProject), it) }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        Micro(label, Modifier.width(64.dp))
        Text(value, style = Type.callout, color = palette.secondary)
    }
}
