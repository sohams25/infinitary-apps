package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneCardNotes
import com.getinfinitary.kit.PhoneChoiceCarry
import com.getinfinitary.kit.PhoneMessages
import kotlinx.serialization.json.JsonElement

/**
 * The card's one reply field (docs/card-authoring.md, "The card's one field"), drawn on the face and on the back: the
 * photos it holds as chips, then the capsule with Photos and Camera at its start, Point at while the card takes notes
 * and the reply is not typing, and the send circle at its end. Its words, photos and queued notes go with its send, or
 * with a choice.
 */
@Composable
fun CardReplyField(
    words: String,
    photos: List<PhonePhoto>,
    refusal: String?,
    canSend: Boolean,
    takesNotes: Boolean,
    pointAt: Boolean,
    typing: Boolean,
    focusing: Boolean,
    onWords: (String) -> Unit,
    onFocus: (Boolean) -> Unit,
    onFocused: () -> Unit,
    onRemovePhoto: (PhonePhoto) -> Unit,
    onLibrary: () -> Unit,
    onCamera: () -> Unit,
    onPointAt: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val live = refusal == null
    val focus = remember { FocusRequester() }
    // The card turned while the reply typed: this side's field takes the caret the other side's let go.
    LaunchedEffect(focusing) { if (focusing) { focus.requestFocus(); onFocused() } }
    Column(modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space3), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        if (photos.isNotEmpty()) PhotoChips(photos, "reply-photo", onRemovePhoto)
        Row(
            Modifier.fillMaxWidth().alpha(if (live) 1f else 0.5f).background(palette.panel, RoundedCornerShape(24.dp))
                .border(1.dp, palette.line, RoundedCornerShape(24.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReplyIcon(PhoneIcons.image, PhoneMessages.`phoneComposerPhotos`(), "reply-photos", live, onLibrary)
            ReplyIcon(PhoneIcons.camera, PhoneMessages.`phoneCardsTakePhoto`(), "reply-camera", live, onCamera)
            Box(Modifier.weight(1f).padding(vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
                if (words.isEmpty()) Text(PhoneMessages.`cardReplyHint`(), style = PhoneFonts.callout, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = words, onValueChange = onWords, enabled = live, maxLines = 6,
                    textStyle = PhoneFonts.callout.copy(color = palette.text), cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }.testTag("card-reply"),
                )
            }
            // Point at steps aside while the reply types, as the iPhone's does, so a tap meant for the field never lands on it.
            if (takesNotes && !typing) {
                // Lit in a 32 dp circle inside the field's rounded end, as the iPhone's, on a full-size touch target.
                IconButton(
                    onClick = onPointAt, enabled = live,
                    modifier = Modifier.size(44.dp).testTag("point-at").semantics { contentDescription = PhoneCardWords.pointAt; selected = pointAt },
                ) {
                    Box(
                        Modifier.size(32.dp).background(if (pointAt) palette.accentDim else palette.panel, CircleShape)
                            .border(1.dp, if (pointAt) palette.accent else palette.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(PhoneIcons.pointer, contentDescription = null, tint = if (pointAt) palette.accent else palette.secondary, modifier = Modifier.size(16.dp)) }
                }
            }
            IconButton(
                onClick = onSend, enabled = live && canSend,
                modifier = Modifier.padding(end = 4.dp).size(48.dp).testTag("card-send").semantics { contentDescription = PhoneMessages.`phoneCardsSendReply`() },
            ) {
                val lit = live && canSend
                Box(Modifier.size(32.dp).background(if (lit) palette.accent else palette.line, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(PhoneIcons.send, contentDescription = null, tint = if (lit) palette.onAccent else palette.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
        refusal?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.testTag("changes-off")) }
    }
}

@Composable
private fun ReplyIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp).testTag(tag).semantics { contentDescription = label }) {
        Icon(icon, contentDescription = null, tint = LocalPalette.current.secondary, modifier = Modifier.size(20.dp))
    }
}

/**
 * The footer's line while a photo or note waits in a card's field: what goes with whichever button is pressed, or, against
 * a computer without `choice-attachments`, the Mac's words for why the buttons wait.
 */
@Composable
fun CardCarryLine(carry: PhoneChoiceCarry) {
    val palette = LocalPalette.current
    val (words, tag) = when (carry) {
        PhoneChoiceCarry.Nothing -> return
        is PhoneChoiceCarry.Carries -> carry.line to "carried-line"
        is PhoneChoiceCarry.Holds -> (if (carry.notesFirst) PhoneMessages.`shellCardNotesFirst`() else PhoneCardWords.filesFirst) to "carried-hold"
    }
    Text(words, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.padding(horizontal = PhoneTheme.space4).testTag(tag))
}

/** The notes waiting for the reply, above the card's field: how many, then each with what it points at on one line, its comment on at most two, and Edit and Remove. */
@Composable
fun QueuedNotes(notes: List<JsonElement>, enabled: Boolean, failures: Map<String, String>, onEdit: (JsonElement) -> Unit, onRemove: (JsonElement) -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        Text(PhoneCardWords.queuedNotes(notes.size), style = PhoneFonts.mono, color = palette.accent, modifier = Modifier.testTag("queued-notes-count"))
        notes.forEach { note ->
            Box(Modifier.testTag("queued-note")) {
                NoteRow(note, queued = true, commentLines = 2, label = { Text(it, style = PhoneFonts.caption, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }) {
                    failures[PhoneCardNotes.id(note)]?.let { Text(it, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.testTag("queued-note-status")) }
                    Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space4, Alignment.End)) {
                        Text(PhoneCardWords.noteEdit, style = PhoneFonts.caption, color = palette.accent,
                            modifier = Modifier.heightIn(min = 32.dp).clickable(enabled = enabled) { onEdit(note) }.padding(vertical = 8.dp).testTag("queued-note-edit"))
                        Text(PhoneCardWords.noteRemove, style = PhoneFonts.caption, color = palette.accent,
                            modifier = Modifier.heightIn(min = 32.dp).clickable(enabled = enabled) { onRemove(note) }.padding(vertical = 8.dp).testTag("queued-note-remove"))
                    }
                }
            }
        }
    }
}
