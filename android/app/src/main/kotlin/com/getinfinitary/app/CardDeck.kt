package com.getinfinitary.app

import android.app.ActivityManager
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardRing
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneNewCards
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSwipeBookmark
import com.getinfinitary.kit.PhoneSwipeDecideMotion
import com.getinfinitary.kit.PhoneSwipeSide
import com.getinfinitary.kit.PhoneSwipeCardVersion
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The gutter on each side of the deck, as the row's: the cards take the stage's width less it. */
private val GUTTER = PhoneTheme.space4

/**
 * Home's deck while Swipe to decide is on (the iPhone's `cardDeck`, INF-9611): the shown card with up to two card edges
 * peeking 8 dp above it at 97%, a sideways swipe throwing the shown card, and the chevrons, the count's menu and the paging
 * keys changing cards. `chosen` is the card the person or the stack's rule keeps shown; `crew` draws the empty stage while
 * the last card waits on Undo, whose hold the deck owns.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardDeck(
    session: PhoneSession, stage: List<PhoneCard>, paging: CardPaging, shared: SwipeReason, chosen: MutableState<String?>,
    bodies: MutableMap<String, Int>, crew: @Composable (Modifier) -> Unit, modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val typing = WindowInsets.isImeVisible
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = rememberReduceMotion()
    val ids = stage.map { it.id }
    val stackNow by rememberUpdatedState(stage)
    val reduceNow by rememberUpdatedState(reduceMotion)
    val rtlNow by rememberUpdatedState(rtl)
    val bridge = remember { DeckBridge() }
    val model = remember(scope, session) {
        CardDeckModel(scope, session, bridge, { stackNow }, { chosen.value }, { chosen.value = it }, { reduceNow }, { rtlNow })
    }
    val state = model.state
    val everyCard by session.cards.collectAsState()
    val held = everyCard.map { it.id }.toSet() - ids.toSet()
    val previousHeld = remember { arrayOf(held) }
    val typingNow by rememberUpdatedState(typing)

    // The stack changed: a marked arrival comes forward unless a text box holds the keyboard, and the deck's one order
    // keeps the shown card while it is on the deck, else brings up the card drawn under it (INF-11143).
    LaunchedEffect(ids) {
        val arrival = stage.firstOrNull { it.id !in model.previousIds && it.id !in previousHeld[0] && it.value["holdsPlace"].flag }
        model.idsChanged(ids, arrival?.id?.takeIf { !typingNow })
        previousHeld[0] = held
    }
    val versions = stage.map(::PhoneSwipeCardVersion)
    LaunchedEffect(versions) { model.reconcileStack() }
    val reach by session.reach.collectAsState()
    val refusal by session.changesOff.collectAsState()
    LaunchedEffect(reach, refusal) { model.reconcileReach() }
    // Leaving the front sends the held choice at once, as turning the switch off, which leaves this composition, does.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.flushHeld(); model.dismissMenu(glideBack = false) }
    DisposableEffect(model) { onDispose { model.flushHeld(); model.release(); model.stop(); shared.hidden = emptySet() } }
    LaunchedEffect(state.hidden) { shared.hidden = state.hidden }

    // A card another screen showed, such as a Tasks row's, turns Home to it; one brought back at the tap joins the stage a moment later.
    val command by session.shownCard.collectAsState()
    val commanded = command?.let { it.card in ids } == true
    LaunchedEffect(command, commanded) { if (commanded) command?.let { if (!model.waits(it.card)) chosen.value = it.card } }

    val neighbours = remember { context.getSystemService(ActivityManager::class.java).memoryClass >= 192 }
    val newCards = remember { PhoneNewCards() }
    var newVersion by remember { mutableIntStateOf(0) }
    val shown = model.shown
    val atRest = shown != null && !state.holdsDeck && LocalHomeShown.current
    LaunchedEffect(shown?.id, atRest, shown?.let { bodies[it.id] }) {
        if (shown != null && atRest && (bodies[shown.id] ?: 0) > 0) { newCards.drew(shown); newVersion += 1 }
    }
    fun showNew() {
        newCards.press(stackNow, model.shown)?.let { if (!model.waits(it.id)) chosen.value = it.id; newVersion += 1 }
    }
    val visible = model.visibleStack
    val unshown = remember(newVersion, stage, shown?.id, state.hidden) { newCards.unshown(visible, shown) }
    fun page(delta: Int) {
        val cards = model.visibleStack
        if (cards.size < 2) return
        model.pageTo(cards[PhoneCardRing.index(model.visibleIndex + delta, cards.size)].id)
    }
    SideEffect {
        paging.previous = { page(-1) }
        paging.next = { page(1) }
        paging.fresh = if (unshown.isEmpty()) null else ::showNew
        // Undo with a thrown choice held; a text field keeps Ctrl+Z for its own typing.
        paging.undo = if (state.heldEntry != null) ({ if (typingNow) false else { model.undoHeld(); true } }) else null
    }
    DisposableEffect(paging) { onDispose { paging.clear() } }

    // The tick as a drag crosses the decide line, one each way.
    val view = LocalView.current
    val ticks = state.tickCount
    LaunchedEffect(ticks) {
        if (ticks > 0) view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    }
    // A held throw's reason shows in the workspace's tab strip, and Reduce Motion's chip carries it on the stage instead.
    LaunchedEffect(model, reduceMotion) {
        snapshotFlow {
            val side = state.stampSide
            if (!reduceNow && state.resisted && state.stampOpacity > 0 && state.stampWords.isNotEmpty() && side != null) {
                SwipeReasonShown(state.stampWords, side.physicalDirection(rtlNow) > 0)
            } else null
        }.collect { shared.shown = it }
    }
    LaunchedEffect(model) { snapshotFlow { if (shared.shown == null) 0.0 else state.stampOpacity }.collect { shared.opacity = it } }
    DisposableEffect(shared) { onDispose { shared.shown = null; shared.opacity = 0.0 } }

    val placed = remember { Placed() }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (visible.isEmpty()) {
            crew(Modifier.weight(1f))
        } else BoxWithConstraints(
            Modifier.weight(1f).widthIn(max = 576.dp).fillMaxWidth().testTag("card-deck")
                .onGloballyPositioned { placed.coordinates = it }
                .phoneSwipe(
                    // Typing a reply keeps the card where it is until the keyboard closes.
                    allowed = { !typing && model.shown != null && !state.inFlight },
                    claimed = { at -> val card = model.shown?.id; card != null && placed.coordinates?.localToWindow(at)?.let { CardBody.claimedAt(card, it.x, it.y) } == true },
                    began = model::began, moved = model::swiped, ended = model::released,
                ),
        ) {
            val cardWidth = maxWidth - GUTTER * 2
            SideEffect { model.width = cardWidth.value.toDouble() }
            val under = model.underneath()
            val peek = min(max(visible.size - 1, 0), 2)
            // The cards stand in a column whose top leaves room for the edges peeking above the shown card.
            Box(Modifier.fillMaxSize().padding(top = (PhoneSwipeDecideMotion.PEEK * peek).dp)) {
                val slots = (under.mapIndexed { index, card -> card to index + 1 }.reversed() + listOfNotNull(shown?.let { it to 0 }))
                for ((card, depth) in slots) key(card.id) {
                    DeckSlot(session, card, depth, state, bridge, cardWidth, rtl, reduceMotion, neighbours, bodies, atRest)
                }
            }
            if (reduceMotion) SwipeChip(state)
        }
        // As the row's, a lone card has no pager, unless a held choice or a not-sent line takes the count's place.
        if (visible.size > 1 || state.heldEntry != null || state.notSent != null) DeckPager(model, visible, if (unshown.isEmpty()) 0 else newCards.fresh(visible, shown).size, ::showNew, reduceMotion, ::page)
    }
}

/**
 * One card of the deck. Under the shown card it is drawn smaller and higher, a plain edge two cards down and a real card
 * one down, so the card that comes up keeps its page; on top it takes the throw: its offset, its tap fly-off, a lean about
 * the foot of its unmoved place, Reduce Motion's darkening, and the bookmark behind its face and above the next card.
 */
@Composable
private fun DeckSlot(
    session: PhoneSession, card: PhoneCard, depth: Int, state: DeckState, bridge: DeckBridge, cardWidth: androidx.compose.ui.unit.Dp,
    rtl: Boolean, reduceMotion: Boolean, neighbours: Boolean, bodies: MutableMap<String, Int>, atRest: Boolean,
) {
    val density = LocalDensity.current.density
    val isShown = depth == 0
    val moves = isShown && !reduceMotion
    var size by remember { mutableStateOf(IntSize.Zero) }
    val peekPx = PhoneSwipeDecideMotion.PEEK.toFloat() * density
    val behind = Modifier.graphicsLayer {
        // The card rises toward its place as the top card moves, which a held throw does not do.
        val advance = if (state.resisted) 0.0 else state.progress
        val effective = max(0.0, depth - advance).toFloat()
        val scale = 1f - (1f - PhoneSwipeDecideMotion.PEEK_SCALE.toFloat()) * effective
        scaleX = scale; scaleY = scale
        transformOrigin = TransformOrigin(0.5f, 0f)
        translationY = -peekPx * effective
    }
    // The lean turns the moved card about the foot of its unmoved place: the outer layer leans, the inner one moves.
    val outer = if (isShown) Modifier.graphicsLayer {
        rotationZ = if (moves) state.lean.toFloat() else 0f
        transformOrigin = TransformOrigin(0.5f, 1f)
    } else behind
    val inner = if (isShown) Modifier.graphicsLayer {
        translationX = if (moves) (state.offset * density).toFloat() else 0f
        translationY = if (moves) (state.offsetY * density).toFloat() else 0f
        alpha = state.tapOpacity.toFloat()
    } else Modifier
    Box(
        Modifier.fillMaxSize().zIndex(if (isShown) 4f else (3 - depth).toFloat()).then(outer).onSizeChanged { size = it }
            .then(if (isShown) Modifier.testTag("card-shown-frame") else Modifier)
            .then(if (isShown) Modifier else Modifier.clearAndSetSemantics { testTag = "card-edge" }.blockTouches()),
    ) {
        Box(Modifier.fillMaxSize().then(inner).padding(horizontal = GUTTER)) {
            if (moves) Bookmark(state, size, density)
            if (depth >= 2) DeckEdge()
            else CardPage(
                session, card, shown = isShown && atRest, keepsBody = isShown || neighbours, bodies = bodies, deck = if (isShown) bridge else null,
            )
            // Reduce Motion darkens the shown card where the bookmark would sit.
            if (isShown && reduceMotion) Box(Modifier.fillMaxSize().graphicsLayer { alpha = state.dim.toFloat() }.background(LocalPalette.current.background, RoundedCornerShape(PhoneTheme.cardRadius)))
        }
    }
}

/** Takes the touches that land on a card the deck holds underneath, so only the shown card's controls are reachable. */
private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
}

/** A peeking card edge two cards down: a plain raised surface, drawn as the card's own. */
@Composable
private fun DeckEdge() {
    Box(Modifier.fillMaxSize().cardSurface(LocalDark.current, LocalPalette.current))
}

/** The bookmark's outline: a band whose outer end is a notched ribbon tail, cut [PhoneSwipeBookmark.NOTCH] deep. */
private class BookmarkShape(private val tailLeft: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: androidx.compose.ui.unit.Density): Outline {
        val notch = PhoneSwipeBookmark.NOTCH.toFloat() * density.density
        val path = Path().apply {
            if (tailLeft) {
                moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); lineTo(notch, size.height / 2)
            } else {
                moveTo(size.width, 0f); lineTo(0f, 0f); lineTo(0f, size.height); lineTo(size.width, size.height); lineTo(size.width - notch, size.height / 2)
            }
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * INF-10660's bookmark: the choice's label on a tab behind the card's trailing edge, the edge the card moves away from,
 * sliding out as the card travels so the label stays on screen. One shape, its notched ribbon tail included, takes one fill
 * and one border: outlined while dragging, filled at the decide line. It is placed by screen sides, since the card's travel
 * and lean are measured on screen; its words keep the phone's own direction.
 */
@Composable
private fun Bookmark(state: DeckState, slot: IntSize, density: Float) {
    val palette = LocalPalette.current
    val words = state.stampWords
    if (state.resisted || words.isEmpty() || slot == IntSize.Zero) return
    val isMain = (state.stampSide ?: PhoneSwipeSide.TowardMain) == PhoneSwipeSide.TowardMain
    val armed = state.armed
    val fill = if (armed) (if (isMain) palette.accent else palette.text) else palette.surface
    val tint = if (armed || !isMain) Color.Transparent else palette.accentDim
    val ink = if (armed) (if (isMain) palette.onAccent else palette.background) else (if (isMain) palette.accent else palette.text)
    val border = if (isMain) palette.accent else if (armed) palette.text else palette.secondary
    val tailLeft = state.offset > 0
    val shape = remember(tailLeft) { BookmarkShape(tailLeft) }
    val inner = (PhoneSwipeBookmark.TAIL + 3).dp
    val direction = if (tailLeft) 1.0 else -1.0
    val real = LocalLayoutDirection.current
    val gutter = GUTTER.value.toDouble()
    val rim = PhoneTheme.space2.value.toDouble()
    // Placed by screen sides: the card's offset and lean are measured on screen.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints())
                    val cardWidth = slot.width / density.toDouble() - 2 * gutter
                    // The card is the slot less the room its shadow takes above and below it.
                    val cardHeight = slot.height / density.toDouble() - 2 * rim
                    val slide = PhoneSwipeBookmark.slide(
                        placeable.width / density.toDouble(), direction, state.offset, state.lean, gutter, cardWidth, cardHeight, cardWidth + 2 * gutter,
                    )
                    val x = if (tailLeft) -slide else cardWidth - placeable.width / density.toDouble() + slide
                    layout(placeable.width, placeable.height) { placeable.place((x * density).roundToInt(), ((rim + PhoneSwipeBookmark.TOP) * density).roundToInt()) }
                }
                .graphicsLayer { alpha = state.stampOpacity.toFloat() }
                .shadow(3.dp, shape, ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.18f))
                .background(fill, shape).background(tint, shape).border(2.dp, border, shape)
                .height(PhoneSwipeBookmark.HEIGHT.dp)
                .padding(start = if (tailLeft) inner else PhoneSwipeBookmark.PADDING.dp, end = if (tailLeft) PhoneSwipeBookmark.PADDING.dp else inner)
                .testTag("swipe-stamp"),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides real) {
                Text(
                    words, style = PhoneFonts.headline.copy(fontSize = with(LocalDensity.current) { 20.dp.toSp() }, textDirection = TextDirection.Content),
                    color = ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

/** Under Reduce Motion the card stays still and darkens while this pill chip at the logical side carries the label. */
@Composable
private fun SwipeChip(state: DeckState) {
    val palette = LocalPalette.current
    val side = state.stampSide ?: return
    if (state.stampOpacity <= 0 || state.stampWords.isEmpty()) return
    val isMain = side == PhoneSwipeSide.TowardMain
    val resisted = state.resisted
    val armed = state.armed
    val fill = if (resisted) palette.panel else if (armed) (if (isMain) palette.accent else palette.text) else palette.panel
    val ink = if (resisted) palette.secondary else if (armed) (if (isMain) palette.onAccent else palette.background) else palette.text
    val border = if (resisted) palette.muted else if (isMain) palette.accent else if (armed) palette.text else palette.secondary
    // The logical side: the end edge sits toward the main button in both directions of layout.
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp).graphicsLayer { alpha = state.stampOpacity.toFloat() }, contentAlignment = if (isMain) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(
            Modifier.height(32.dp).background(fill, CircleShape)
                .then(if (resisted) Modifier.dashedOutline(border, 1.5.dp, 5.dp, 3.dp) else Modifier.border(1.5.dp, border, CircleShape))
                .padding(horizontal = 12.dp).testTag("swipe-chip"),
            contentAlignment = Alignment.Center,
        ) {
            Text(state.stampWords, style = PhoneFonts.callout.copy(fontWeight = FontWeight.Medium), color = ink, maxLines = 1)
        }
    }
}

/** A capsule outline drawn in dashes inside the box's edge. */
private fun Modifier.dashedOutline(color: Color, width: androidx.compose.ui.unit.Dp, dash: androidx.compose.ui.unit.Dp, gap: androidx.compose.ui.unit.Dp): Modifier = drawWithContent {
    drawContent()
    val stroke = width.toPx()
    drawRoundRect(
        color, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(size.height / 2, size.height / 2),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx()))),
    )
}

/** What the reason pill says while a held throw resists, drawn where the tab strip is and fading in over it. */
@Composable
internal fun SwipeReasonPill(reason: SwipeReasonShown, opacity: Double) {
    val palette = LocalPalette.current
    Row(
        Modifier.graphicsLayer { alpha = opacity.toFloat(); scaleX = 0.9f + 0.1f * opacity.toFloat(); scaleY = scaleX }
            .height(PhoneSwipeBookmark.REASON_PILL.dp).background(palette.surface, CircleShape)
            .dashedOutline(palette.muted, 2.dp, 6.dp, 4.dp).padding(horizontal = 20.dp).testTag("swipe-stamp"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
    ) {
        if (!reason.right) Icon(PhoneIcons.arrowLeft, null, tint = palette.secondary, modifier = Modifier.size(20.dp))
        Text(reason.words, style = PhoneFonts.headline, color = palette.secondary, maxLines = 1, softWrap = false)
        if (reason.right) Icon(PhoneIcons.arrowRight, null, tint = palette.secondary, modifier = Modifier.size(20.dp))
    }
}

/**
 * The deck's pager: the chevrons, which go round, the count and its menu of titles, or while a choice is held the Undo
 * capsule in the count's place, or why a held choice did not go, and "N new". The popover menu of a throw's other choices
 * opens above the count.
 */
@Composable
private fun DeckPager(model: CardDeckModel, stack: List<PhoneCard>, fresh: Int, onNew: () -> Unit, reduceMotion: Boolean, page: (Int) -> Unit) {
    val palette = LocalPalette.current
    val state = model.state
    val at = model.visibleIndex
    var menu by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(IntRect.Zero) }
    Row(Modifier.height(48.dp).testTag("card-pager"), verticalAlignment = Alignment.CenterVertically) {
        Chevron(PhoneIcons.chevronLeft, PhoneMessages.`uiCardStackPrevious`(), "previous-card", stack.take(at).any { !it.currentUpdateSeen }) { page(-1) }
        Box(Modifier.onGloballyPositioned { anchor = it.boundsInWindow().let { r -> IntRect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt()) } }) {
            val held = state.heldEntry
            val notSent = state.notSent
            when {
                held != null -> UndoCapsule(held.label, state.holdStartedAt, reduceMotion) { model.undoHeld() }
                notSent != null -> Box(Modifier.heightIn(min = 48.dp).padding(horizontal = PhoneTheme.space3), contentAlignment = Alignment.Center) {
                    Text(notSent, style = PhoneFonts.mono, color = palette.muted, maxLines = 1, modifier = Modifier.testTag("swipe-not-sent"))
                }
                else -> {
                    Text(
                        PhoneMessages.`phoneCardsPagerPosition`(`position` = (at + 1).toString(), `total` = stack.size.toString()),
                        style = PhoneFonts.mono, color = palette.secondary,
                        modifier = Modifier.clickable(role = Role.Button) { menu = true }.padding(horizontal = PhoneTheme.space3, vertical = PhoneTheme.space3).testTag("card-count"),
                    )
                    androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                        for (card in stack) androidx.compose.material3.DropdownMenuItem(
                            text = { Text(card.title, maxLines = 1, color = if (card.id == model.shown?.id) palette.accent else palette.text) },
                            onClick = { menu = false; model.pageTo(card.id) },
                            modifier = Modifier.testTag("card-menu-${card.id}"),
                        )
                    }
                }
            }
            if (state.menuOpen) state.menuVersion?.cardId?.let { id -> stack.firstOrNull { it.id == id } }?.let { card ->
                SwipeMenu(card, state, anchor, dismiss = { model.dismissMenu(glideBack = true) }) { row -> model.pickMenuRow(row, card) }
            }
        }
        Chevron(PhoneIcons.chevronRight, PhoneMessages.`uiCardStackNext`(), "next-card", stack.drop(at + 1).any { !it.currentUpdateSeen }) { page(1) }
        // The Mac's badge look, 48 dp tall to press.
        if (fresh > 0) Box(Modifier.height(48.dp).clickable(role = Role.Button, onClick = onNew).testTag("card-new"), contentAlignment = Alignment.Center) {
            Text(
                PhoneMessages.`uiCardStackNew`(`count` = fresh).uppercase(), style = PhoneFonts.micro, color = palette.accent, maxLines = 1,
                modifier = Modifier.background(palette.accentDim, RoundedCornerShape(6.dp)).padding(horizontal = PhoneTheme.space2, vertical = 3.dp),
            )
        }
    }
}

/**
 * The popover of the card's other footer buttons, above the pager's centre: danger rows sit highest, set apart, the others
 * follow in footer order and the card's no sits lowest, nearest the thumb. Rows ignore a press for 300 ms after it opens.
 * Up and Down move focus among the rows and Enter picks one; a tap outside or Escape closes it and glides the card back.
 */
@Composable
private fun SwipeMenu(card: PhoneCard, state: DeckState, anchor: IntRect, dismiss: () -> Unit, pick: (com.getinfinitary.kit.PhoneSwipeMenuRow) -> Unit) {
    val palette = LocalPalette.current
    val rows = state.menuRows
    var focused by remember { mutableStateOf<Int?>(null) }
    val above = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = (anchor.center.x - popupContentSize.width / 2).coerceIn(8, max(8, windowSize.width - popupContentSize.width - 8))
                return IntOffset(x, max(8, anchor.top - popupContentSize.height - 8))
            }
        }
    }
    Popup(above, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        val shape = RoundedCornerShape(PhoneTheme.cardRadius)
        Column(
            Modifier.widthIn(min = 200.dp).shadow(8.dp, shape).clip(shape).background(palette.panel).border(1.dp, palette.line, shape).testTag("swipe-menu")
                .semantics { contentDescription = PhoneMessages.`phoneCardsSwipeOtherChoices`() }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> { focused = focused?.let { max(0, it - 1) } ?: (rows.size - 1); true }
                        Key.DirectionDown -> { focused = focused?.let { min(rows.size - 1, it + 1) } ?: 0; true }
                        Key.Enter, Key.NumPadEnter -> { focused?.let { if (state.menuReady) rows.getOrNull(it)?.let(pick) }; true }
                        Key.Escape -> { dismiss(); true }
                        else -> false
                    }
                },
        ) {
            rows.forEachIndexed { index, row ->
                if (index > 0) {
                    if (rows[index - 1].isDanger && !row.isDanger) Box(Modifier.fillMaxWidth().height(5.dp).background(palette.background))
                    else Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
                }
                Text(
                    card.label(row.action) ?: PhoneMessages.`phoneCardsChooseFallback`(), style = PhoneFonts.callout,
                    color = if (row.isDanger) palette.danger else palette.text,
                    modifier = Modifier.fillMaxWidth()
                        .then(if (focused == index) Modifier.border(1.5.dp, palette.accent, RoundedCornerShape(PhoneTheme.controlRadius)) else Modifier)
                        .clickable(role = Role.Button) { if (state.menuReady) pick(row) }
                        .heightIn(min = 44.dp).padding(horizontal = PhoneTheme.space4).wrapContentHeight(Alignment.CenterVertically)
                        .testTag("swipe-menu-row-${row.id}"),
                )
            }
        }
    }
}

/** The Undo capsule taking the count's place during the 4-second hold: a revert icon, "Undo - choice" and a draining ring. */
@Composable
private fun UndoCapsule(label: String, startedAt: Long, reduceMotion: Boolean, undo: () -> Unit) {
    val palette = LocalPalette.current
    val words = PhoneMessages.`phoneCardsSwipeUndoChoice`(`choice` = label)
    var remaining by remember(startedAt) { mutableStateOf(1f) }
    LaunchedEffect(startedAt, reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        val seconds = PhoneSwipeDecideMotion.UNDO_HOLD_SECONDS
        while (remaining > 0f) {
            androidx.compose.runtime.withFrameNanos { }
            remaining = max(0.0, min(1.0, 1 - (SystemClock.uptimeMillis() - startedAt) / 1000.0 / max(seconds, 0.01))).toFloat()
        }
    }
    Box(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = undo).semantics { contentDescription = words }.testTag("swipe-undo"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(30.dp).widthIn(max = 220.dp).background(palette.surface, CircleShape).border(1.dp, palette.lineStrong, CircleShape)
                .padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(PhoneIcons.undo, null, tint = palette.text, modifier = Modifier.size(14.dp))
            Text(words, style = PhoneFonts.caption.copy(fontWeight = FontWeight.Medium), color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Canvas(Modifier.size(16.dp)) {
                val stroke = Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                if (reduceMotion) drawCircle(palette.accent, style = Stroke(2.dp.toPx()), radius = size.minDimension / 2 - 1.dp.toPx())
                else {
                    drawCircle(palette.lineStrong, style = Stroke(2.dp.toPx()), radius = size.minDimension / 2 - 1.dp.toPx())
                    drawArc(palette.accent, -90f, 360f * remaining, false, style = stroke, topLeft = Offset(1.dp.toPx(), 1.dp.toPx()), size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()))
                }
            }
        }
    }
}
