package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneLimits
import com.getinfinitary.kit.get
import com.getinfinitary.kit.text

/**
 * The Mac's annotation popover, drawn as the iPhone does (INF-3746): a raised panel inside the card, under the part it
 * notes and as wide as the reply box, so nothing floats past the card. It holds what is picked, a comment that may stay
 * empty, Cancel and Queue. Return in the comment queues it, Ctrl or Meta with Enter queues it and sends every queued
 * note, and Escape closes it while the comment is empty.
 */
@Composable
fun CardNoteEditor(
    pick: CardNotePick,
    onComment: (String) -> Unit,
    onFocus: (Boolean) -> Unit,
    onQueue: (send: Boolean) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(PhoneTheme.cardRadius)
    val focus = remember { FocusRequester() }
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space3).shadow(12.dp, shape).background(palette.raised, shape).border(1.dp, palette.lineStrong, shape)
            .padding(PhoneTheme.space3).testTag("note-editor"),
        verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
    ) {
        Text("${PhoneCardWords.annotate} ${pick.note["kind"].text.orEmpty()}", style = PhoneFonts.headline, color = palette.text)
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(palette.line))
            Text(pick.note["excerpt"].text.orEmpty(), style = PhoneFonts.caption, color = palette.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = PhoneTheme.space2).testTag("note-excerpt"))
        }
        Box(Modifier.fillMaxWidth().background(palette.panel, RoundedCornerShape(PhoneTheme.controlRadius)).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.controlRadius))
            .padding(horizontal = PhoneTheme.space3, vertical = 13.dp)) {
            if (pick.comment.isEmpty()) Text(PhoneCardWords.notePlaceholder, style = PhoneFonts.callout, color = palette.muted)
            BasicTextField(
                value = pick.comment, onValueChange = { hint = false; onComment(it.take(PhoneLimits.reply)) },
                textStyle = PhoneFonts.callout.copy(color = palette.text), cursorBrush = SolidColor(palette.accent), maxLines = 4,
                // Return queues, as the Mac's Enter does; the keyboard's own action is the same.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onQueue(false) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }.testTag("note-comment")
                    .semantics { contentDescription = PhoneCardWords.noteCommentLabel }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed) -> { onQueue(true); true }
                            event.key == Key.Enter -> { onQueue(false); true }
                            event.key == Key.Escape -> { if (pick.comment.isEmpty()) onCancel() else hint = true; true }
                            else -> false
                        }
                    },
            )
        }
        if (hint) Text(PhoneCardWords.noteDiscardHint, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.testTag("note-hint"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, androidx.compose.ui.Alignment.End)) {
            PhoneButton(PhoneCardWords.noteCancel, tag = "note-cancel", onClick = onCancel)
            PhoneButton(PhoneCardWords.queueNote, primary = true, tag = "note-queue") { onQueue(false) }
        }
    }
}
