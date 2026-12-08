package com.getinfinitary.android.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import com.getinfinitary.android.net.LastTurn
import com.getinfinitary.android.net.Round
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.getinfinitary.android.R
import com.getinfinitary.android.net.PhoneError
import com.getinfinitary.android.net.PhonePhoto
import com.getinfinitary.android.net.Reach
import com.getinfinitary.android.net.holds
import com.getinfinitary.android.net.noteId
import com.getinfinitary.android.net.queuing
import com.getinfinitary.android.net.replyFits
import com.getinfinitary.android.net.sameNote
import com.getinfinitary.android.net.takesReplies
import com.getinfinitary.android.net.withComment
import com.getinfinitary.android.net.cardWorking
import com.getinfinitary.android.net.hasBack
import com.getinfinitary.android.net.offerOf
import com.getinfinitary.android.net.threadState
import com.getinfinitary.android.net.updatedBehind
import com.getinfinitary.android.net.Session
import com.getinfinitary.android.net.objects
import com.getinfinitary.android.net.pageOf
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Home: the cards waiting on the captain, one at a time, a swipe to the next, and the message box under them. A card body's
 * draft starts the message box, and a task key it links opens that task's record ([onTask], with the key).
 */
@Composable
fun HomeScreen(
    session: Session, openCard: String? = null, focusMessage: Boolean = false, onFocused: () -> Unit = {},
    onTask: (String) -> Unit = {}, onOpened: () -> Unit = {},
) {
    val palette = LocalPalette.current
    val stack = session.stack
    var draft by remember { mutableStateOf<String?>(null) }
    // Home's own height, the keyboard and the bars already taken out, says how much the last turn may take.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = HomeRoom.of(maxHeight)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (stack.isEmpty()) {
                    Column(Modifier.align(Alignment.Center).padding(DesignTokens.space5), horizontalAlignment = Alignment.CenterHorizontally) {
                        Tesseract(Modifier.size(112.dp))
                        Spacer(Modifier.height(DesignTokens.space4))
                        Text(words(R.string.phoneShortcutNothingWaiting, "computer" to session.computerName), style = Type.body,
                            color = palette.secondary, textAlign = TextAlign.Center)
                    }
                } else {
                    val pager = rememberPagerState { stack.size }
                    // A notification's tap names a card: Home shows it, or just Home when it has since left the stack.
                    LaunchedEffect(openCard, stack.map { it.optString("id") }) {
                        val page = openCard?.let { pageOf(stack, it) } ?: return@LaunchedEffect
                        pager.scrollToPage(page); onOpened()
                    }
                    Column {
                        HorizontalPager(pager, Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = DesignTokens.space4),
                            pageSpacing = DesignTokens.space3, key = { stack.getOrNull(it)?.optString("id") ?: it }) { index ->
                            stack.getOrNull(index)?.let { CardPage(session, it, onDraft = { words -> draft = words }, onTask = onTask) }
                        }
                        if (stack.size > 1) {
                            Text(words(R.string.phoneCardsPagerPosition, "position" to (pager.currentPage + 1).toString(), "total" to stack.size.toString()),
                                style = Type.data, color = palette.muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = DesignTokens.space2))
                        }
                    }
                }
            }
            MessageBox(session, room, focusMessage, onFocused, draft) { draft = null }
        }
    }
    // Once the computer's cards are read, a card that is not on the stack is not coming: the tap ends at Home.
    LaunchedEffect(openCard, session.cardsRead, stack.isEmpty()) {
        if (openCard != null && session.cardsRead && pageOf(stack, openCard) == null) onOpened()
    }
}

/** One card: its title, its body drawn by the card runtime, its choices in a row and a reply field under them. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CardPage(session: Session, card: JSONObject, onDraft: (String) -> Unit, onTask: (String) -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = LocalDark.current
    var height by remember { mutableIntStateOf(48) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<NotePick?>(null) }
    var noteFailures by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val draftTo by rememberUpdatedState(onDraft)
    val taskTo by rememberUpdatedState(onTask)
    // A card whose actions or offer change is drawn afresh, so its buttons and what a press says are never stale.
    val web = remember(card.optString("id"), card.optString("body"), card.optJSONArray("actions")?.toString(), card.opt("offerId")?.toString()) {
        CardWebView(context, session, card).apply {
            onHeight = { height = it }
            // Set before the body mounts: a body links task keys only when a press on one has somewhere to go.
            this.onDraft = { draftTo(it) }
            this.onTask = { taskTo(it) }
        }
    }
    // What waits in the field and the card's one change at a time, kept with the card while it pages (`PhoneCardPane`).
    val drawn by rememberUpdatedState(web)
    val answer = remember(card.optString("id")) { CardAnswer(card.optString("id"), { drawn }, session::ask) }
    val busy = answer.busy
    DisposableEffect(web) { onDispose { web.close() } }
    val colors = LocalColorTheme.current
    LaunchedEffect(web) { web.load(if (dark) "dark" else "light", colors) }
    LaunchedEffect(dark, colors) { web.theme(if (dark) "dark" else "light", colors) }

    // The thread: read once while the card is shown, again each time the computer comes back in reach, and followed by its pushes.
    val id = card.optString("id")
    val side = session.side(id)
    val thread = session.threads[id]
    val messages = thread ?: emptyList()
    val offer = offerOf(card)
    val showsBack = side.turned && hasBack(messages)
    val working = cardWorking(card, session.firstmateBusy, session.tasks)
    val bodyScroll = rememberScrollState()
    val threadScroll = rememberScrollState()
    LaunchedEffect(id, session.reach) { if (session.reach == com.getinfinitary.android.net.Reach.Live) runCatching { session.readThread(id) } }
    // A reply that lands while the face shows lights the latest line and never turns the card.
    LaunchedEffect(thread?.size, showsBack) { if (thread != null) side.heard(thread.size, showsBack) }

    val takesNotes = takesReplies(card) && session.home.cardNotes
    val carry = answer.carry(session.home.choiceAttachments)
    // The body lights what Point at, the queue and the open note say, and tells the card what the person picked.
    SideEffect {
        web.lock = answer
        web.annotates = takesNotes
        web.onAnnotate = { note, _, _ ->
            if (takesNotes && !busy && pick?.comment.isNullOrEmpty()) {
                if (showsBack) side.turn(false, messages.size, offer)
                answer.pointAt = false
                pick = NotePick(note, note.optString("comment"), answer.notes.any { sameNote(it, note) })
            }
        }
        web.onPointExit = { answer.pointAt = false }
        web.onMacOnly = { notice = context.getString(R.string.phoneCardWebMacOnly).fill("computer" to session.computerName) }
    }
    LaunchedEffect(web.drawn, takesNotes, answer.pointAt, answer.notes, pick?.note) {
        if (takesNotes) web.annotate(answer.pointAt && pick == null, answer.notes, pick?.note) else web.annotate(false, emptyList(), null)
    }
    val failure = answer.problem?.let { error ->
        (error as? PhoneError)?.let { it.detail ?: context.getString(it.words) } ?: context.getString(R.string.phoneCardWebNoAnswer)
    }
    fun pressing(send: suspend () -> Unit) { notice = null; scope.launch { send() } }

    fun choose(action: JSONObject) {
        val kind = action.optJSONObject("effect")?.optString("kind")
        // A choice that opens something on the computer, such as its settings, is done there.
        if (kind == "open" || kind == "host") { notice = context.getString(R.string.phoneCardsDoThisOn).fill("computer" to session.computerName); return }
        pressing { answer.choose(action, session.home.choiceAttachments) }
    }

    // The card's own height, the keyboard and the last turn already taken out: with too little for a body beside a fixed
    // footer, the whole card scrolls as one.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wholeScroll = !showsBack && maxHeight < WHOLE_SCROLL_BELOW
        // The keyboard a reply brings up is what makes the card scroll as one, so the field it types in stays in view while it is up.
        var replying by remember { mutableStateOf(false) }
        val typing = replying && WindowInsets.isImeVisible
        LaunchedEffect(wholeScroll, typing) {
            if (wholeScroll && typing) snapshotFlow { bodyScroll.maxValue }.collect { bodyScroll.scrollTo(it) }
        }
        Panel(Modifier.fillMaxSize().padding(vertical = DesignTokens.space2)) {
          Column(if (wholeScroll) Modifier.fillMaxWidth().verticalScroll(bodyScroll) else Modifier.fillMaxSize()) {
            if (showsBack) {
                ThreadHead(card.optString("title"), messages.size, updatedBehind(true, side.faceOffer, offer)) { side.turn(false, messages.size, offer) }
                ThreadMessages(messages, working, threadScroll, Modifier.weight(1f))
            }
            // The body stays drawn on the hidden face, so turning back to it rebuilds nothing.
            Column(when {
                showsBack -> Modifier.height(0.dp).clipToBounds()
                wholeScroll -> Modifier.padding(DesignTokens.space4)
                else -> Modifier.weight(1f).verticalScroll(bodyScroll).padding(DesignTokens.space4)
            }) {
                card.optString("meta").takeIf { it.isNotEmpty() }?.let { Micro(it) }
                Spacer(Modifier.height(DesignTokens.space2))
                Text(card.optString("title"), style = Type.title, color = palette.text)
                card.optJSONObject("changes")?.let { changes ->
                    Text(revisedLine(context, changes), style = Type.caption, color = palette.secondary, modifier = Modifier.testTag("card-revised"))
                }
                Spacer(Modifier.height(DesignTokens.space3))
                val heightDp = with(LocalDensity.current) { height.dp }
                AndroidView({ web.apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) } },
                    Modifier.fillMaxWidth().height(heightDp))
            }
            if (!showsBack && messages.isNotEmpty()) {
                LatestLine(messages, threadState(messages, side.readCount, working)) { side.turn(true, messages.size, offer) }
            }
            Column(Modifier.padding(horizontal = DesignTokens.space4).padding(bottom = DesignTokens.space4).onFocusChanged { replying = it.hasFocus }) {
                (notice ?: failure)?.let { Callout(it) }
                card.optJSONObject("attachment")?.let { attachment ->
                    BrowserStrip(session, attachment) { notice = context.getString(R.string.phoneCardsDoThisOn).fill("computer" to session.computerName) }
                }
                pick?.let { open ->
                    NoteEditor(open, { words -> pick = open.copy(comment = words) }, { pick = null }) {
                        val written = withComment(open.note, open.comment)
                        answer.notes = queuing(written, answer.notes)
                        noteFailures = noteFailures - noteId(open.note)
                        pick = null
                        web.annotate(answer.pointAt, answer.notes, null, clearsSelection = written.has("span"))
                    }
                    Spacer(Modifier.height(DesignTokens.space2))
                }
                if (answer.notes.isNotEmpty()) {
                    QueuedNotes(answer.notes, !busy && pick == null, noteFailures, onEdit = { note ->
                        scope.launch {
                            if (showsBack) side.turn(false, messages.size, offer)
                            when (web.reveal(note)) {
                                is CardWebView.Reveal.Shown -> { noteFailures = noteFailures - noteId(note); pick = NotePick(note, note.optString("comment"), true) }
                                CardWebView.Reveal.Missing -> noteFailures = noteFailures + (noteId(note) to context.getString(R.string.cardNoteStale))
                                CardWebView.Reveal.Unavailable -> noteFailures = noteFailures + (noteId(note) to context.getString(R.string.cardNoteUnavailable))
                            }
                        }
                    }, onRemove = { note -> answer.notes = answer.notes.filterNot { sameNote(it, note) }; noteFailures = noteFailures - noteId(note) })
                }
                if (answer.photos.isNotEmpty()) PhotoStrip(answer.photos, !busy) { gone -> answer.photos = answer.photos.filterNot { it.id == gone.id } }
                CarryLine(carry)
                val actions = card.optJSONArray("actions")?.objects() ?: emptyList()
                if (actions.isNotEmpty()) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(DesignTokens.space2)) {
                        // The default goes last, at the trailing edge, as on the Mac.
                        for (action in actions.sortedBy { it.optBoolean("default") }) {
                            val kind = when {
                                action.optBoolean("default") -> Choice.Primary
                                action.optBoolean("danger") || action.optString("variant") == "danger" -> Choice.Danger
                                else -> Choice.Secondary
                            }
                            ChoiceButton(action.optString("label").ifEmpty { action.optString("id") }, kind, enabled = !busy && session.canChange && !carry.holds) { choose(action) }
                        }
                    }
                    Spacer(Modifier.height(DesignTokens.space3))
                } else {
                    // The iPhone's rule: a live note without choices carries its own button, which the computer words.
                    card.optJSONObject("noteDone")?.optString("label")?.takeIf { it.isNotEmpty() }?.let { label ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            ChoiceButton(label, Choice.Primary, enabled = !busy && session.canChange && !carry.holds) {
                                pressing { answer.pressNote(session.home.choiceAttachments) }
                            }
                        }
                        Spacer(Modifier.height(DesignTokens.space3))
                    }
                }
                val canTake = takesReplies(card)
                Capsule(answer.reply, { answer.reply = it }, stringResource(R.string.cardThreadReplyField), stringResource(R.string.phoneCardsSendReply),
                    enabled = !busy && session.canChange, canSend = replyFits(answer.reply, answer.photos.size, answer.notes.size),
                    leading = if (!canTake) null else ({
                        Row {
                            PhotoButton(PhonePhoto.MAX_PHOTOS - answer.photos.size, !busy, { answer.photos = (answer.photos + it).take(PhonePhoto.MAX_PHOTOS) }) { notice = it }
                            if (takesNotes) PointButton(answer.pointAt, !busy && pick == null) { answer.pointAt = !answer.pointAt }
                        }
                    })) { pressing { answer.sendReply() } }
            }
          }
        }
    }
}

/** The Mac's input on a phone: a pill at one line and a 22 dp rounded rectangle as it grows, its send circle inside. */
@Composable
fun Capsule(
    text: String, onText: (String) -> Unit, placeholder: String, sendLabel: String, enabled: Boolean,
    canSend: Boolean = text.isNotBlank(), leading: (@Composable () -> Unit)? = null,
    focuser: androidx.compose.ui.focus.FocusRequester? = null, onSend: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(text, onText, Modifier.weight(1f).then(if (focuser != null) Modifier.focusRequester(focuser) else Modifier), textStyle = Type.callout, maxLines = 6,
            placeholder = { Text(placeholder, style = Type.callout) }, shape = RoundedCornerShape(22.dp), colors = fieldColors(),
            leadingIcon = leading,
            trailingIcon = {
                FilledIconButton(onSend, Modifier.size(32.dp), enabled = enabled && canSend, shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = palette.accent, contentColor = palette.onAccent,
                        disabledContainerColor = palette.raised, disabledContentColor = palette.muted)) {
                    Icon(Icons.arrowUp, sendLabel, Modifier.size(18.dp))
                }
            })
    }
}

/**
 * The message box: the conversation's last turn above it, then words and photos to the first mate, the way the Mac's
 * composer sends them (docs/android-app.md, "The message box"). A send clears the box at the tap; a refusal puts the words
 * and photos back in front of anything typed since.
 */
@Composable
private fun MessageBox(session: Session, room: HomeRoom, focus: Boolean = false, onFocused: () -> Unit = {}, draft: String? = null, onDrafted: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var photos by remember { mutableStateOf<List<PhonePhoto>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    // The widget's message box only opens Home ready to type (docs/android-app.md, "The widget and the shortcuts").
    val focuser = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focus) { if (focus) { runCatching { focuser.requestFocus() }; onFocused() } }
    // A card's draft is put in the box unsent, for the captain to finish (docs/android-app.md, "Drafts, task keys and the browser strip").
    LaunchedEffect(draft) { if (draft != null) { text = draftInto(text, draft); onDrafted(); runCatching { focuser.requestFocus() } } }
    val live = session.reach == com.getinfinitary.android.net.Reach.Live
    Column(Modifier.padding(horizontal = DesignTokens.space4, vertical = DesignTokens.space2)) {
        if (room != HomeRoom.Cramped) session.lastTurn?.let { LastTurnStrip(it, session.firstmateBusy, previous = room == HomeRoom.Roomy) }
        notice?.let { Callout(it) }
        if (photos.isNotEmpty()) PhotoStrip(photos, !sending) { gone -> photos = photos.filterNot { it.id == gone.id } }
        Capsule(text, { text = it }, stringResource(R.string.phoneComposerPlaceholder), stringResource(R.string.phoneCommonSend), focuser = focuser,
            enabled = !sending && live, canSend = text.isNotBlank() || photos.isNotEmpty(),
            leading = {
                PhotoButton(PhonePhoto.MAX_PHOTOS - photos.size, !sending && live, { photos = (photos + it).take(PhonePhoto.MAX_PHOTOS) }) { notice = it }
            }) {
            val words = text
            val sent = photos
            text = ""; photos = emptyList()
            scope.launch {
                sending = true; notice = null
                runCatching { session.converse(words.trim(), sent.map { it.wire() }) }
                    .onFailure {
                        text = if (text.isBlank()) words else "$words\n$text"
                        photos = (sent + photos).take(PhonePhoto.MAX_PHOTOS)
                        notice = (it as? PhoneError)?.let { error -> error.detail ?: context.getString(error.words) } ?: context.getString(R.string.phoneSessionChangeFailed)
                    }
                sending = false
            }
        }
    }
}

/** Below this height a card's choices and reply field leave its body no room, so the whole card scrolls as one. */
private val WHOLE_SCROLL_BELOW = 360.dp

/**
 * How much of Home the last turn may take, read from the height Home is given - the screen less its bars and the keyboard
 * - so a keyboard that comes up counts as a shorter phone (the iPhone's compact height).
 */
enum class HomeRoom {
    /** Both rounds of the last turn show above the message box. */
    Roomy,
    /** Only the newest round shows, so the card keeps room for its body. */
    Short,
    /** No round shows: the card needs every bit of the height. */
    Cramped;

    companion object {
        /** Below this, a round of the last turn takes height the card cannot spare. */
        val CRAMPED_BELOW = 400.dp
        /** Below this, the last turn's older round takes height a card's body needs. */
        val SHORT_BELOW = 600.dp

        fun of(height: Dp): HomeRoom = when {
            height < CRAMPED_BELOW -> Cramped
            height < SHORT_BELOW -> Short
            else -> Roomy
        }
    }
}

/** The last two rounds, the older at half strength: the captain's words on the right, the first mate's reply on the left. */
@Composable
private fun LastTurnStrip(turn: LastTurn, busy: Boolean, previous: Boolean) {
    Column(Modifier.fillMaxWidth().padding(bottom = DesignTokens.space3).testTag("last-turn"), verticalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        if (previous) turn.previous?.let { RoundRows(it, working = false, Modifier.alpha(0.5f)) }
        RoundRows(turn.newest, working = busy && turn.newest.reply == null)
    }
}

@Composable
private fun RoundRows(round: Round, working: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(round.you ?: stringResource(R.string.phoneComposerPictureOnly), style = Type.callout, color = palette.text, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(0.75f).wrapContentWidth(Alignment.End)
                    .background(palette.raised, RoundedCornerShape(14.dp)).padding(horizontal = DesignTokens.space3, vertical = 4.dp))
        }
        val reply = round.reply ?: if (working) stringResource(R.string.phoneComposerWorking) else null
        reply?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tesseract(Modifier.size(18.dp))
                Spacer(Modifier.width(DesignTokens.space2))
                Text(it, style = Type.callout, color = if (round.problem) palette.danger else palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
