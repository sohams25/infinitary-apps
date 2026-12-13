package com.getinfinitary.app

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneCardNotes
import com.getinfinitary.kit.PhoneCardThread
import com.getinfinitary.kit.PhoneLinkedWords
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSentLine
import com.getinfinitary.kit.PhoneThreadPlace
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import com.getinfinitary.kit.list
import com.getinfinitary.kit.numeric
import com.getinfinitary.kit.text
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

/** The color a message's writer is named in: the captain's own, the author's accent, the app's quiet one. */
internal fun whoColor(who: String, palette: PhonePalette): Color = when (who) {
    "captain" -> palette.captain
    "host" -> palette.secondary
    else -> palette.accent
}

/**
 * The Mac's collapsed-thread row at the face's foot (INF-1919): who wrote last in their color and the newest words on
 * one line, then `working` with a spinner while the author is at work, the author's replies new since the back last
 * showed with a dot on the chevron, or how many messages there are. A tap turns the card over.
 */
@Composable
fun LatestLine(messages: List<JsonElement>, working: Boolean, unread: Int, onTurn: () -> Unit) {
    val palette = LocalPalette.current
    val last = messages.last()
    val who = last["who"].text ?: "host"
    val state = when {
        working -> PhoneCardWords.threadWorking
        unread > 0 -> PhoneCardWords.newCount(unread)
        else -> PhoneCardWords.messageCount(messages.size)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onTurn).padding(horizontal = PhoneTheme.space4)
            .semantics { contentDescription = PhoneCardWords.threadCount(messages.size); stateDescription = state }.testTag("thread-cue"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
    ) {
        Text(PhoneCardWords.threadWho[who] ?: who, style = PhoneFonts.mono, color = whoColor(who, palette))
        Text(
            PhoneSentLine.cue(last), style = PhoneFonts.caption, color = if (who == "host") palette.muted else palette.secondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Text(state, style = PhoneFonts.mono, color = if (unread > 0 && !working) palette.accent else palette.muted, maxLines = 1)
        if (working) CircularProgressIndicator(Modifier.size(12.dp), color = palette.muted, strokeWidth = 1.5.dp)
        Box {
            Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(14.dp))
            if (unread > 0) Dot(Modifier.align(Alignment.TopEnd))
        }
    }
}

/** The accent dot that marks something new on a chevron. */
@Composable
internal fun Dot(modifier: Modifier = Modifier) {
    Box(modifier.size(6.dp).background(LocalPalette.current.accent, CircleShape))
}

/**
 * The card back's thread (INF-3124): it opens at its foot and keeps the captain's place (`PhoneThreadPlace`), with the
 * jump down floating over the foot while they read above.
 */
@Composable
fun CardThreadScroller(messages: List<JsonElement>, working: Boolean, onReveal: (suspend (JsonElement) -> CardBody.NoteReveal)?, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val density = LocalDensity.current.density
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val place = remember { PhoneThreadPlace() }
    val tops = remember { mutableMapOf<Int, Int>() }
    var taken by remember { mutableStateOf(messages.size) }
    // The jump's own state is the place's, which a plain object cannot make the screen read.
    var follows by remember { mutableStateOf(true) }
    var unread by remember { mutableStateOf(0) }

    fun move(to: PhoneThreadPlace.Move) {
        when (to) {
            PhoneThreadPlace.Move.None -> {}
            PhoneThreadPlace.Move.Foot -> scope.launch { scroll.scrollTo(scroll.maxValue) }
            is PhoneThreadPlace.Move.Message -> scope.launch { scroll.scrollTo(minOf(tops[to.index] ?: 0, scroll.maxValue)) }
        }
        follows = place.follows; unread = place.unreadCount
    }

    LaunchedEffect(Unit) { scroll.scrollTo(scroll.maxValue) }
    LaunchedEffect(messages.size) {
        move(place.arrived(taken, messages)); taken = messages.size
    }
    // A thread that follows holds its foot through every change of size, its content's or its room's, such as the
    // keyboard or the working line coming or going.
    // A finger on the thread is read with the place it moved to, never after it: a move read as resting would pull the
    // thread back to its foot under the finger.
    LaunchedEffect(scroll) {
        var moving = false
        snapshotFlow { Triple(scroll.maxValue - scroll.value, scroll.value, scroll.isScrollInProgress) }.distinctUntilChanged().collect { (below, top, now) ->
            if (now) { moving = true; place.resting(false) }
            move(place.read(PhoneThreadPlace.Reading(below.toFloat(), top.toFloat()), density))
            if (!now && moving) { moving = false; place.resting(true); follows = place.follows }
        }
    }

    Box(modifier) {
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag("card-thread"),
                verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
            ) {
                messages.forEachIndexed { index, message ->
                    Box(Modifier.onGloballyPositioned { tops[index] = it.positionInParent().y.toInt() }) { ThreadMessage(message, onReveal) }
                }
                if (working) {
                    Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("thread-working")) {
                        Text(PhoneCardWords.threadWorking, style = PhoneFonts.mono, color = palette.secondary)
                        CircularProgressIndicator(Modifier.size(12.dp), color = palette.muted, strokeWidth = 1.5.dp)
                    }
                }
            }
        }
        if (!follows) {
            val counted = unread > 0
            Text(
                PhoneCardWords.threadJump(unread).uppercase(), style = PhoneFonts.micro, color = if (counted) palette.accent else palette.secondary,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = PhoneTheme.space2)
                    .background(if (counted) palette.accentDim else palette.surface, CircleShape).border(1.dp, palette.line, CircleShape)
                    .clickable { move(place.jump()) }.padding(horizontal = PhoneTheme.space3, vertical = 10.dp).testTag("thread-jump"),
            )
        }
    }
}

/** One thread message: who wrote it in their color with its time or Sending, its words with their links, its notes, its contributor line and a captain's settings on one line. */
@Composable
private fun ThreadMessage(message: JsonElement, onReveal: (suspend (JsonElement) -> CardBody.NoteReveal)?) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val who = message["who"].text ?: "host"
    val notes = message["notes"].list
    val words = PhoneSentLine.words(message)
    Column(Modifier.fillMaxWidth().testTag("thread-message"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.Bottom) {
            Text(PhoneCardWords.threadWho[who] ?: who, style = PhoneFonts.mono, color = whoColor(who, palette))
            // A reply the computer has not carried yet is marked sending where its time will be.
            if (message["sending"].flag) Text(PhoneMessages.`phoneCommonSendingEllipsis`(), style = PhoneFonts.micro, color = palette.muted, modifier = Modifier.testTag("thread-sending"))
            else message["at"].numeric?.let { Text(DateFormat.getTimeFormat(context).format(java.util.Date(it.toLong())), style = PhoneFonts.micro, color = palette.muted) }
        }
        if (words.isNotEmpty() || notes.isEmpty()) {
            Text(linkedWords(words, palette.accent), style = PhoneFonts.callout, color = if (who == "host") palette.secondary else palette.text)
        }
        if (notes.isNotEmpty()) SentNotes(notes, onReveal)
        val contributor = PhoneCardWords.contributor(who == "host", message["contributor"]["label"].text, message["clarification"].flag)
        if (contributor.isNotEmpty()) Text(contributor, style = PhoneFonts.micro, color = palette.muted, modifier = Modifier.testTag("thread-contributor"))
        val rows = PhoneCardThread.settingsRows(message["answers"].list)
        if (who == "captain" && rows.isNotEmpty()) Settings(rows)
    }
}

/** A reply's words with each address the safe opener takes a link, split where the Mac splits them; a tap opens it in the default browser. */
internal fun linkedWords(text: String, link: Color): AnnotatedString = buildAnnotatedString {
    for (part in PhoneLinkedWords.parts(text)) when (part) {
        is PhoneLinkedWords.Part.Text -> append(part.words)
        is PhoneLinkedWords.Part.Address -> withLink(LinkAnnotation.Url(part.address, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(part.address) }
    }
}

/** A captain's settings folded on one line, the count; a tap opens the rows. */
@Composable
private fun Settings(rows: List<Pair<String, String>>) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.testTag("thread-settings")) {
        Text(
            PhoneCardWords.settingsCount(rows.size), style = PhoneFonts.mono, color = palette.secondary,
            modifier = Modifier.heightIn(min = 32.dp).clickable { open = !open }.padding(vertical = 6.dp),
        )
        if (open) rows.forEach { (key, value) ->
            Text(buildAnnotatedString { withStyle(SpanStyle(color = palette.secondary)) { append(key) }; append("  $value") }, style = PhoneFonts.mono, color = palette.text)
        }
    }
}

/**
 * A sent reply's notes in its thread, in the queued notes' row: each names what it points at, a press lights it in the
 * card's body, and a part the card no longer has, or a body that cannot show it, says so.
 */
@Composable
private fun SentNotes(notes: List<JsonElement>, onReveal: (suspend (JsonElement) -> CardBody.NoteReveal)?) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val results = remember { mutableStateMapOf<Int, CardBody.NoteReveal>() }
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        notes.forEachIndexed { index, note ->
            NoteRow(note, queued = false, commentLines = null, label = { text ->
                Text(text, style = PhoneFonts.caption, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth()
                    .heightIn(min = 32.dp).then(if (onReveal != null) Modifier.clickable { scope.launch { results[index] = onReveal(note) } } else Modifier).padding(vertical = 6.dp)
                    .testTag("thread-note"))
            }) {
                when (results[index]) {
                    CardBody.NoteReveal.Missing -> Text(PhoneCardWords.staleNote, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.testTag("thread-note-status"))
                    CardBody.NoteReveal.Unavailable -> Text(PhoneCardWords.unavailableNote, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.testTag("thread-note-status"))
                    else -> {}
                }
            }
        }
    }
}

/**
 * One row draws a note, queued or sent (INF-3746): a bar, one line naming what it points at, then the comment. Only the
 * bar's color differs, the accent for a note waiting for the reply.
 */
@Composable
internal fun NoteRow(note: JsonElement, queued: Boolean, commentLines: Int?, label: @Composable (String) -> Unit, below: @Composable () -> Unit = {}) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(if (queued) palette.accent else palette.lineStrong, androidx.compose.foundation.shape.RoundedCornerShape(1.dp)))
        Spacer(Modifier.width(PhoneTheme.space3))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            label(PhoneCardNotes.label(note))
            Text(PhoneCardNotes.comment(note), style = PhoneFonts.caption, color = palette.text, maxLines = commentLines ?: Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            below()
        }
    }
}
