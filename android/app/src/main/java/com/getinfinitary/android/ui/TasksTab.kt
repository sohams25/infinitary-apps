package com.getinfinitary.android.ui

import com.getinfinitary.android.net.PhoneRequest
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.R
import com.getinfinitary.android.net.PhoneError
import com.getinfinitary.android.net.Session
import com.getinfinitary.android.tasks.Board
import com.getinfinitary.android.tasks.BoardCard
import com.getinfinitary.android.tasks.BoardTask
import com.getinfinitary.android.tasks.NowGroup
import com.getinfinitary.android.tasks.RowMoves
import com.getinfinitary.android.tasks.RowOpening
import com.getinfinitary.android.tasks.TaskFacts
import com.getinfinitary.android.tasks.TaskList
import com.getinfinitary.android.tasks.Words
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** How long a refused move's words stay on the list's line, as the iPhone's change notice stays. */
private const val SAID_MS = 8_000L

/** A move that asks once before it runs: its sentence, its button, and the review Drop task asked about. */
private data class RowAsk(val task: BoardTask, val op: String, val sentence: String, val confirm: String, val review: Map<String, List<String>>?)

/**
 * Tasks: the Mac's Tasks panel in a phone's hands, as the iPhone's (docs/ios.md, "Talk and tasks"; docs/android-app.md,
 * "Tasks"). The groups, order, depth, words and marks come from the ported rules (`TaskList`, `TaskFacts`), a tap follows
 * the Mac's `openTask` order (`Board.opening`), and a long press offers the Mac's board menu with the row's own controls
 * (`RowMoves.longPress`). Every move runs on the computer's own channels; a refused one says why on the list's line.
 */
@Composable
fun TasksScreen(session: Session, openTask: String? = null, onTaskOpened: () -> Unit = {}, onShowCard: (String) -> Unit = {}) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val words = remember(context) { Words(context) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var opened by rememberSaveable { mutableStateOf(setOf<String>()) }
    var earlier by remember { mutableStateOf<List<BoardTask>>(emptyList()) }
    var record by remember { mutableStateOf<JSONObject?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<RowAsk?>(null) }
    var said by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    LaunchedEffect(said) { if (said != null) { delay(SAID_MS); said = null } }

    val tasks = session.tasks.toList()
    val projects = session.projects.toList()
    val board = remember(tasks, projects, session.closedLeftOut) { Board.of(tasks, projects, session.closedLeftOut) }
    val cards = session.cards.map(BoardCard::of)
    val list = remember(board, cards, query, earlier, words) { TaskList(words, board, cards, query.trim(), earlier = earlier) }

    // A widget tap's task opens once the board holds it, so a cold launch waits for the board; when it never does, the tap ends here.
    LaunchedEffect(openTask, tasks.size, session.boardRead) {
        if (openTask == null) return@LaunchedEffect
        tasks.firstOrNull { it.optString("id") == openTask }?.let { record = it; onTaskOpened() } ?: run { if (session.boardRead) onTaskOpened() }
    }
    // A search reads the closed rows whole and asks the computer for older closed matches, once the typing rests.
    LaunchedEffect(query) {
        val words = query.trim()
        // A new query never shows the last one's older matches, as the iPhone clears them before it asks again.
        earlier = emptyList()
        if (words.isEmpty()) return@LaunchedEffect
        session.readClosedRows()
        delay(300)
        earlier = runCatching { (session.ask(PhoneRequest.Search, JSONArray().put(words)) as? JSONArray)?.let { found ->
            (0 until found.length()).mapNotNull { found.optJSONObject(it)?.let(BoardTask::of) }
        } }.getOrNull() ?: emptyList()
    }

    fun failure(error: Throwable): String =
        (error as? PhoneError)?.let { it.detail ?: context.getString(it.words) } ?: context.getString(R.string.phoneTaskChangeRefused)

    fun change(call: Pair<PhoneRequest, JSONArray>, after: suspend () -> Unit = {}) {
        scope.launch { runCatching { session.ask(call.first, call.second) }.onSuccess { after() }.onFailure { said = failure(it) } }
    }

    fun openRecord(task: BoardTask) { record = task.json }

    // The record's Show the card: once the computer shows the card again, Home shows it; otherwise the row goes on as the Mac's does.
    fun showCard(task: BoardTask) {
        scope.launch {
            val card = runCatching {
                session.ask(PhoneRequest.Run, JSONArray().put(task.id).put("show-card"))
                (session.ask(PhoneRequest.Detail, JSONArray().put(task.id)) as? JSONObject)?.str("waitingCardId")
            }.getOrNull()
            if (card != null) { onShowCard(card); return@launch }
            when (val next = Board.opening(task, cards, canChange = false)) {
                is RowOpening.Card -> onShowCard(next.id)
                else -> openRecord(task)
            }
        }
    }

    // A tap: cards put aside come back first, then the decision, the step put off, the newest card, or the record.
    fun open(task: BoardTask) {
        val aside = if (session.canChange) Board.minimized(task, cards) else emptyList()
        scope.launch {
            for (card in aside) runCatching { TaskCalls.bringBack(card.id).let { (request, args) -> session.ask(request, args) } }
            when (val next = Board.opening(task, cards, aside.map { it.id }.toSet(), session.canChange)) {
                is RowOpening.Card -> onShowCard(next.id)
                RowOpening.ShowCard -> showCard(task)
                RowOpening.Record -> openRecord(task)
            }
        }
    }

    // One entry, as the Mac runs it: the board's move to its lane or to Drop task, or the row's own Open, Card, Pin, Continue and Start.
    fun act(entry: RowMoves.Entry, task: BoardTask, lane: RowMoves.Lane?) {
        when (entry.id) {
            RowMoves.Entry.Id.Open -> openRecord(task)
            RowMoves.Entry.Id.Card -> open(task)
            RowMoves.Entry.Id.Pin -> change(TaskCalls.pin(task.id, task.pinnedAt == null))
            RowMoves.Entry.Id.Continue -> change(TaskCalls.run(task.id, "continue-task"))
            RowMoves.Entry.Id.RowStart -> change(TaskCalls.start(task.id))
            else -> {
                val target = entry.target ?: return
                when (val move = RowMoves.move(words, task, lane ?: return, target)) {
                    is RowMoves.Move.None -> said = move.text
                    is RowMoves.Move.Refused -> said = move.text
                    is RowMoves.Move.Now -> change(TaskCalls.run(task.id, move.op))
                    is RowMoves.Move.Card -> onShowCard(move.cardId)
                    is RowMoves.Move.Ask -> if (move.op != "drop-task") asking = RowAsk(task, move.op, move.sentence, move.confirm, null)
                    else scope.launch {
                        // A never-started Drop task asks in its record's words, from the effects the record lists now.
                        val detail = runCatching { session.ask(PhoneRequest.Detail, JSONArray().put(task.id)) as? JSONObject }.getOrNull()
                        when (val ask = RowMoves.dropAsk(words, task.key, detail?.let(BoardTask::of)?.dropEffects)) {
                            is RowMoves.DropAsk.Refused -> said = ask.text
                            is RowMoves.DropAsk.Ask -> asking = RowAsk(task, move.op, ask.sentence, move.confirm, ask.review)
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SearchField(query) { query = it }
        said?.let { Callout(it, modifier = Modifier.fillMaxWidth().clickable { said = null }.padding(horizontal = DesignTokens.space4)) }
        if (list.isEmpty) {
            Text(stringResource(if (query.isBlank()) R.string.phoneTasksEmpty else R.string.phoneTasksNoMatch), style = Type.body,
                color = palette.secondary, modifier = Modifier.padding(DesignTokens.space5))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = DesignTokens.space4, end = DesignTokens.space4, bottom = DesignTokens.space5)) {
            for (part in list.parts) {
                val open = !part.section.folds || query.isNotBlank() || part.id in opened
                item(key = "head-${part.id}") {
                    SectionHead(words, part, open) {
                        opened = if (part.id in opened) opened - part.id else opened + part.id
                        if (part.section == TaskList.Section.Group(NowGroup.Landed)) session.readClosedRows()
                    }
                }
                if (!open) continue
                items(part.aside, key = { "aside-${it.id}" }) { card ->
                    AsideRow(card) { scope.launch { runCatching { TaskCalls.bringBack(card.id).let { (request, args) -> session.ask(request, args) } }.onSuccess { onShowCard(card.id) }.onFailure { said = failure(it) } } }
                }
                items(part.rows, key = { "${part.id}-${it.id}" }) { row ->
                    part.restStart(row)?.let { rest -> Micro(rest.title(words), Modifier.padding(top = DesignTokens.space3, bottom = DesignTokens.space2)) }
                    val task = row.task
                    val home = part.home(task)
                    val lane = RowMoves.lane(task)
                    Box {
                        TaskRow(words, list, part, row, now.toDouble(), onOpen = { open(task) }, onMenu = { menu = "${part.id}-${task.id}" })
                        DropdownMenu(menu == "${part.id}-${task.id}", onDismissRequest = { menu = null }, containerColor = palette.surface) {
                            val controls = RowMoves.rowControls(words, task, home)
                            for (item in RowMoves.longPress(words, task, lane, controls)) {
                                when (item) {
                                    RowMoves.Item.Separator -> HorizontalDivider(color = palette.line)
                                    is RowMoves.Item.Of -> {
                                        val entry = item.entry
                                        val reads = entry.id == RowMoves.Entry.Id.Open || entry.id == RowMoves.Entry.Id.Card
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(entry.label, style = Type.callout, color = if (entry.danger) palette.danger else palette.text)
                                                    entry.detail?.let { Text(it, style = Type.caption, color = palette.muted) }
                                                }
                                            },
                                            enabled = !entry.disabled && (reads || session.canChange),
                                            onClick = { menu = null; act(entry, task, lane) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    asking?.let { ask ->
        AlertDialog(
            onDismissRequest = { asking = null }, containerColor = palette.panel,
            text = { Text(ask.sentence, style = Type.callout, color = palette.text) },
            confirmButton = {
                TextButton({
                    asking = null
                    change(TaskCalls.run(ask.task.id, ask.op, ask.review?.let { review -> JSONObject(review.mapValues { JSONArray(it.value) }) }))
                }) { Text(ask.confirm, color = if (ask.op == "drop-task") palette.danger else palette.accent) }
            },
            dismissButton = { TextButton({ asking = null }) { Text(stringResource(R.string.phoneCommonCancel), color = palette.secondary) } },
        )
    }
    record?.let { row ->
        // The board keeps the record current; a closed task found by a search is not on it and shows as it was read.
        val current = tasks.firstOrNull { it.optString("id") == row.optString("id") } ?: row
        TaskSheet(session, current, onShowCard) { record = null }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(DesignTokens.controlRadius)
    val label = stringResource(R.string.phoneTasksSearch)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DesignTokens.space4, vertical = DesignTokens.space2).clip(shape)
            .background(palette.surface).border(1.dp, palette.line, shape).heightIn(min = 44.dp).padding(start = DesignTokens.space3),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2),
    ) {
        Icon(Icons.search, null, Modifier.size(18.dp), tint = palette.muted)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(stringResource(R.string.phoneTasksFind), style = Type.callout, color = palette.muted)
            BasicTextField(query, onQuery, singleLine = true, textStyle = Type.callout.copy(color = palette.text), cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
        }
        if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.close, stringResource(R.string.phoneTasksCloseSearch), Modifier.size(18.dp), tint = palette.secondary) }
    }
}

/** A group's head: its name, and for a group that folds, its count, what is new and what could not start, with the fold's chevron. */
@Composable
private fun SectionHead(words: Words, part: TaskList.Part, open: Boolean, onToggle: () -> Unit) {
    val palette = LocalPalette.current
    val title = part.section.title(words)
    val color = if (part.section == TaskList.Section.Group(NowGroup.Waiting)) palette.accent else palette.muted
    if (!part.section.folds) {
        Micro(title, Modifier.padding(top = DesignTokens.space4, bottom = DesignTokens.space2), color = color)
        return
    }
    val state = stringResource(if (open) R.string.phoneTasksGroupExpanded else R.string.phoneTasksGroupCollapsed)
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(onClick = onToggle).semantics { stateDescription = state }
        .padding(top = DesignTokens.space3), verticalAlignment = Alignment.CenterVertically) {
        Micro(title + "  ${part.count}" + (part.failedWords(words) ?: "") + (part.newWords(words) ?: ""), Modifier.weight(1f), color = color)
        Icon(if (open) Icons.chevronDown else Icons.chevronRight, null, Modifier.size(16.dp), tint = palette.muted)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskRow(words: Words, list: TaskList, part: TaskList.Part, row: TaskList.Row, now: Double, onOpen: () -> Unit, onMenu: () -> Unit) {
    val palette = LocalPalette.current
    val task = row.task
    val status = TaskFacts.status(words, task, now)
    val word = TaskList.word(words, task)
    val trailing = list.trailing(words, task)
    val wait = part.waitLine(task)
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = onMenu).padding(start = (row.depth * 16).dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = DesignTokens.space2), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
            TaskMark(status)
            Text(task.key, style = Type.data, color = palette.muted)
            Text(task.title, style = Type.callout, color = palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (word.isNotEmpty()) Text(word, style = Type.caption, color = palette.muted, maxLines = 1)
            if (trailing.outOfReach) Text(trailing.reach, style = Type.caption, color = if (trailing.connecting) palette.muted else palette.warning, maxLines = 1)
        }
        wait?.let { Text(it, style = Type.caption, color = palette.secondary, modifier = Modifier.padding(start = 24.dp, bottom = DesignTokens.space2)) }
        HorizontalDivider(color = palette.line, modifier = Modifier.padding(start = 24.dp))
    }
}

/** A card put aside that belongs to no task: the Mac's row titled by the card, which brings it back on Home. */
@Composable
private fun AsideRow(card: BoardCard, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    val hint = stringResource(R.string.phoneTasksRestoreHint)
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = hint, onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = DesignTokens.space2), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
            Dot(palette.accent)
            Text(card.title, style = Type.callout, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        HorizontalDivider(color = palette.line, modifier = Modifier.padding(start = 24.dp))
    }
}
