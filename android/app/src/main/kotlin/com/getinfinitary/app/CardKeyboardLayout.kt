package com.getinfinitary.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Slot { Bar, Scroller, Foot }

/**
 * One card's frame, the iPhone's `PhoneCardPane` (docs/ios.md, "Cards"): the top bar, the scroller holding the rest of
 * the head, the body and the thread, and the foot, the reply and the choices. The frame is the room the stage offers and
 * never reshapes while a box in the card holds the keyboard.
 *
 * The reply always sits whole at the foot, so a long body never pushes it out of the card. The choices stay at the foot
 * with it only while the bar and the foot take at most a quarter of the room (`CardKeyboard.PIN_SHARE`); otherwise they
 * come after the body inside the scroller, and the bar stays above it unless the phone is on its side.
 * While a box in the card types, the card's scroller keeps the box in view with `CardKeyboard.MARGIN` under it, and a
 * person starting to scroll, pulling down anywhere on the card or tapping its head puts the keyboard away.
 */
@Composable
internal fun CardKeyboardLayout(
    fields: CardFields,
    shown: Boolean,
    surface: Modifier,
    bar: @Composable () -> Unit,
    scrolled: @Composable () -> Unit,
    reply: @Composable () -> Unit,
    choices: @Composable () -> Unit,
    after: @Composable () -> Unit,
) {
    val typing = LocalCardTyping.current
    val density = LocalDensity.current
    val margin = with(density) { CardKeyboard.MARGIN.roundToPx() }
    val compact = typing.compactHeight()
    val scroll = rememberScrollState()
    val line = LocalPalette.current.line

    var barHeight by remember { mutableIntStateOf(0) }
    var footHeight by remember { mutableIntStateOf(0) }
    var choicesHeight by remember { mutableIntStateOf(0) }
    var viewport by remember { mutableIntStateOf(0) }
    var content by remember { mutableIntStateOf(0) }
    var pinned by remember { mutableStateOf(false) }
    var contentCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var footCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var replyInFoot by remember { mutableStateOf<Span?>(null) }

    // Only the shown card speaks for the keyboard; one that slides aside lets its box go.
    LaunchedEffect(shown, fields.fieldFocused) {
        if (shown) typing.fieldFocused = fields.fieldFocused else if (fields.fieldFocused) fields.closeKeyboard()
    }
    DisposableEffect(shown) { onDispose { if (shown) typing.fieldFocused = false } }
    // Back puts the keyboard away and leaves the box focused, its caret blinking in a frame held for typing; the card lets
    // the box go with the keyboard, as the iPhone ends typing when its keyboard goes.
    LaunchedEffect(fields) {
        var wasUp = false
        snapshotFlow { typing.keyboardUp() }.collect { up ->
            if (wasUp && !up && fields.fieldFocused) fields.closeKeyboard()
            wasUp = up
        }
    }

    // The frame's shape holds while a box in the card types: the keyboard its focus raised shortens the room, which must
    // never reshape the frame.
    val frozen = fields.fieldFocused
    val barStays = pinned || !compact

    // While a box in the body types the content runs a margin further, so the box can rest with it under it; a card that
    // fits whole keeps still.
    val runsFurther = fields.bodyBox != null && typing.keyboardUp() && content > viewport
    LaunchedEffect(scroll, fields) {
        snapshotFlow { listOf(fields.bodyBox, viewport, content) }.collect {
            val box = bodyBox(fields, contentCoords, density.density) ?: return@collect
            val to = CardKeyboard.restingScroll(scroll.value, viewport, content, box, margin)
            if (to != scroll.value) scroll.scrollTo(to)
        }
    }
    LaunchedEffect(fields, footHeight) {
        replyInFoot = footCoords?.let { foot ->
            fields.replyBounds?.takeIf { it.isAttached && foot.isAttached }?.let {
                val box = foot.localBoundingBoxOf(it)
                Span(box.top.roundToInt(), box.bottom.roundToInt())
            }
        }
    }

    val head = Modifier.then(fields.closesOnTap(typing.keyboardUp))
    val barBlock: @Composable () -> Unit = {
        Box(Modifier.onSizeChanged { barHeight = it.height }.then(head)) { bar() }
    }
    val choicesBlock: @Composable () -> Unit = {
        Box(Modifier.onSizeChanged { choicesHeight = it.height }) { choices() }
    }
    val footBlock: @Composable () -> Unit = {
        Column(
            Modifier.onSizeChanged { footHeight = it.height }.onGloballyPositioned { footCoords = it }
                .drawBehind { if (scroll.canScrollForward) drawLine(line, Offset.Zero, Offset(size.width, 0f), 1f) }
                .padding(vertical = PhoneTheme.space2),
        ) {
            reply()
            if (pinned) choicesBlock()
        }
    }

    // The card is as tall as its parts, up to the room the stage offers, so the row's edges beside it take its height.
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = PhoneTheme.space2).closesOnPull(typing.keyboardUp, fields::closeKeyboard)) {
        val room = constraints.maxHeight
        // The rule reads the whole foot, the choices included wherever they stand.
        val wholeFoot = footHeight + if (pinned) 0 else choicesHeight
        LaunchedEffect(room, barHeight, wholeFoot, frozen) {
            if (!frozen) pinned = CardKeyboard.pins(room, barHeight, wholeFoot)
        }
        CardFace(
            modifier = surface, barStays = barStays,
            rise = if (fields.replyFocused) replyInFoot else null, margin = margin,
            bar = barBlock,
            scroller = {
                Column(Modifier.fillMaxWidth().onSizeChanged { viewport = it.height }.verticalScroll(scroll).testTag("card-scroll")) {
                    Column(Modifier.fillMaxWidth().onSizeChanged { content = it.height }.onGloballyPositioned { contentCoords = it }) {
                        if (!barStays) barBlock()
                        scrolled()
                        if (!pinned) choicesBlock()
                        after()
                        if (runsFurther) Spacer(Modifier.height(CardKeyboard.MARGIN))
                    }
                }
            },
            foot = footBlock,
        )
    }
}

/** The three parts of the face, placed by their ids so that the scroller, which holds the body, keeps its place when the bar moves. */
@Composable
private fun CardFace(
    modifier: Modifier,
    barStays: Boolean,
    rise: Span?,
    margin: Int,
    bar: @Composable () -> Unit,
    scroller: @Composable () -> Unit,
    foot: @Composable () -> Unit,
) {
    Layout(
        content = {
            if (barStays) Box(Modifier.layoutId(Slot.Bar)) { bar() }
            Box(Modifier.layoutId(Slot.Scroller)) { scroller() }
            Box(Modifier.layoutId(Slot.Foot)) { foot() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val natural = Constraints(minWidth = width, maxWidth = width, maxHeight = Constraints.Infinity)
        val barPlaceable = measurables.firstOrNull { it.layoutId == Slot.Bar }?.measure(natural)
        val footPlaceable = measurables.firstOrNull { it.layoutId == Slot.Foot }?.measure(natural)
        val head = barPlaceable?.height ?: 0
        val tail = footPlaceable?.height ?: 0
        val scrollerPlaceable = measurables.first { it.layoutId == Slot.Scroller }
            .measure(natural.copy(maxHeight = (constraints.maxHeight - head - tail).coerceAtLeast(0)))
        val total = head + scrollerPlaceable.height + tail
        val lift = rise?.let { CardKeyboard.lift(total - constraints.maxHeight, Span(head + scrollerPlaceable.height + it.top, head + scrollerPlaceable.height + it.bottom), constraints.maxHeight, margin) } ?: 0
        layout(width, minOf(total, constraints.maxHeight)) {
            barPlaceable?.place(0, -lift)
            scrollerPlaceable.place(0, head - lift)
            footPlaceable?.place(0, head + scrollerPlaceable.height - lift)
        }
    }
}

/**
 * A person starting to scroll the card puts the keyboard away, and so does a pull down that starts anywhere on it, the
 * head included; a scroller that follows the caret never touches the screen, so it does not. Read before the card's own
 * parts take the touch, and never consumed, so the card scrolls on as it did.
 */
private fun Modifier.closesOnPull(keyboardUp: () -> Boolean, close: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var travelled = Offset.Zero
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            if (change == null || !change.pressed) return@awaitEachGesture
            travelled += change.positionChange()
            if (abs(travelled.y) > viewConfiguration.touchSlop && abs(travelled.y) > abs(travelled.x)) {
                if (keyboardUp()) close()
                return@awaitEachGesture
            }
        }
    }
}

/** The body's box that holds the keyboard, in the scroller's content, or null while none types. */
private fun bodyBox(fields: CardFields, content: LayoutCoordinates?, density: Float): Span? {
    val box = fields.bodyBox ?: return null
    val bounds = fields.bodyBounds
    if (content == null || !content.isAttached || bounds == null || !bounds.isAttached) return null
    val top = content.localPositionOf(bounds, Offset(0f, box.top * density)).y
    return Span(top.roundToInt(), (top + box.height * density).roundToInt())
}
