package com.getinfinitary.app

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

/**
 * How a card keeps its text boxes in view under the keyboard, the iPhone's rules (`docs/ios.md`, "Cards";
 * `PhoneCardPane` and `PhoneTyping`) as arithmetic on pixels, so they are held without a screen.
 */
internal object CardKeyboard {
    /** The room under a typing box: 16 dp, the same as the box's inset from the card's sides (`PhoneTyping.margin`). */
    val MARGIN = 16.dp

    /**
     * The captain's share (INF-6269): the choices stay at the card's foot, under the reply, only while the top bar and the
     * foot take at most a quarter of the room the stage offers, so the body keeps three quarters.
     */
    const val PIN_SHARE = 0.25f

    fun pins(room: Int, bar: Int, foot: Int): Boolean = bar + foot <= room * PIN_SHARE

    /**
     * Where a card's scroller rests while a box in its body types, in pixels from the content's top: the least move that
     * brings the box into `viewport` with `margin` under it. `content` is the content as the scroller holds it, with the
     * margin it runs further while a box types. A box taller than the room fills it, its foot, where the caret types, at
     * the room's foot.
     */
    fun restingScroll(scroll: Int, viewport: Int, content: Int, box: Span, margin: Int): Int {
        var to = scroll
        if (box.bottom - box.top + margin > viewport) to = box.bottom - viewport
        else {
            if (box.bottom + margin > to + viewport) to = box.bottom + margin - viewport
            if (box.top < to) to = box.top
        }
        return to.coerceIn(0, (content - viewport).coerceAtLeast(0))
    }

    /**
     * How far a card rises in its room while its reply types and the card stands taller than the room the keyboard
     * leaves: as far as shows its foot, the choices under the field, but never so far that the field's top leaves the room,
     * and always far enough that the field's foot, where the caret types, stays in it (INF-2568).
     */
    fun lift(overflow: Int, field: Span, room: Int, margin: Int): Int =
        if (overflow <= 0) 0 else maxOf(minOf(overflow, field.top), field.bottom + margin - room, 0).coerceAtMost(overflow)
}

/** A stretch of the card's height, in pixels. */
internal data class Span(val top: Int, val bottom: Int)

/**
 * What Home needs to know of the shown card's text boxes: whether one holds the focus, which sends the pager, the last
 * turn and the message box aside while the keyboard is up, and whether the message box holds it, which on a phone on its
 * side sends the pager aside too. Only the card shown reports.
 */
@Stable
internal class CardTyping(val keyboardUp: () -> Boolean, val compactHeight: () -> Boolean) {
    var fieldFocused by mutableStateOf(false)
    var messageBoxFocused by mutableStateOf(false)

    /** A box in the shown card holds the keyboard: the card grows to just above it. */
    val cardTyping: Boolean get() = fieldFocused && keyboardUp()

    /** The pager steps aside while a card's box types, and on a phone on its side while the message box does. */
    val pagerAside: Boolean get() = cardTyping || (messageBoxFocused && compactHeight() && keyboardUp())
}

internal val LocalCardTyping = compositionLocalOf { CardTyping({ false }, { false }) }

/**
 * One card's text boxes: whether its reply holds the focus, the body's focused box (in dp inside the body's web view)
 * and the ways it puts the keyboard away.
 */
@Stable
internal class CardFields(
    private val clearFocus: () -> Unit,
    private val hideKeyboard: () -> Unit,
    /** Whoever drew the body clears its own focus too, which the page tells back as the box leaving. */
    private val clearBody: () -> Unit,
) {
    var replyFocused by mutableStateOf(false)
    var bodyBox by mutableStateOf<Rect?>(null)
    val fieldFocused: Boolean get() = replyFocused || bodyBox != null

    /** Where the reply and the body sit, read when a rule needs them. */
    var replyBounds: LayoutCoordinates? = null
    var bodyBounds: LayoutCoordinates? = null

    val replyField: Modifier = Modifier
        .onFocusChanged { replyFocused = it.isFocused }
        .onGloballyPositioned { replyBounds = it }
    val bodyView: Modifier = Modifier.onGloballyPositioned { bodyBounds = it }

    fun closeKeyboard() {
        clearFocus()
        clearBody()
        bodyBox = null
        hideKeyboard()
    }

    /** A tap on the card's head puts the keyboard away; the head's own buttons keep their taps. */
    fun closesOnTap(keyboardUp: () -> Boolean): Modifier =
        Modifier.pointerInput(Unit) { detectTapGestures { if (keyboardUp()) closeKeyboard() } }
}

@Composable
internal fun rememberCardFields(clearBody: () -> Unit): CardFields {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return remember(focus, keyboard) { CardFields({ focus.clearFocus() }, { keyboard?.hide() }, clearBody) }
}
