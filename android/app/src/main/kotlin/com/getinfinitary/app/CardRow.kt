package com.getinfinitary.app

import android.app.ActivityManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardDeparture
import com.getinfinitary.kit.PhoneCardRowMotion
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneNewCards
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/**
 * What Home's row offers the workspace's keys while it is on screen: Ctrl or Meta with Shift and [ or ] turn one page,
 * and with Alt too ] shows the next new card, as the Mac's `cards.previous`, `cards.next` and `cards.next-new` do.
 */
internal class CardPaging {
    var previous: (() -> Unit)? = null
    var next: (() -> Unit)? = null
    var fresh: (() -> Unit)? = null
    /** Ctrl or Meta with Z presses Undo while a thrown choice is held; it answers whether the key was taken. */
    var undo: (() -> Boolean)? = null
    /** The keys of the card in front, which only that card sets, so a key never reaches a card behind another. */
    var front: CardKeys? = null

    fun clear() { previous = null; next = null; fresh = null; undo = null }
}

internal class Placed { var coordinates: LayoutCoordinates? = null }

/** The stage as it stood when the row last drew, which the stack's departure and arrival rules read the change against. */
private class PreviousStage(var ids: List<String>, var held: Set<String>)

/** Home's cards: the paging row, or the deck Swipe to decide throws when that switch is on; either keeps the card the person left shown. */
@Composable
internal fun CardRow(
    session: PhoneSession, stage: List<PhoneCard>, bodies: MutableMap<String, Int>, paging: CardPaging,
    swipeToDecide: Boolean, shared: SwipeReason, crew: @Composable (Modifier) -> Unit, modifier: Modifier,
    openTask: ((String) -> Unit)? = null,
) {
    // The card the person or the stack's rule keeps shown, which switching Swipe to decide on or off keeps.
    val chosen = rememberSaveable { mutableStateOf<String?>(null) }
    if (swipeToDecide) CardDeck(session, stage, paging, shared, chosen, bodies, crew, modifier, openTask)
    else CardRing(session, stage, bodies, paging, chosen, modifier, openTask)
}

/**
 * Home's row of cards (the iPhone's, INF-3110 "Row with a lean"): one card shown, the neighbours going round beside it as
 * plain edges while it is still and real panes while it moves, and a pager under it. A sideways swipe anywhere on the
 * shown card, outside its body's own controls, moves the row with the finger and leans every card; the chevrons and the
 * paging keys slide it one card, and the count's menu shows any card with no slide.
 *
 * A card keeps its body only while it is shown or, where the phone's memory class allows, one of its neighbours; the row
 * composes the neighbours whose edges show either way, so the cap is held here, not by the cards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardRing(session: PhoneSession, stage: List<PhoneCard>, bodies: MutableMap<String, Int>, paging: CardPaging, chosen: MutableState<String?>, modifier: Modifier, openTask: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val typing = WindowInsets.isImeVisible
    val ids = stage.map { it.id }
    val everyCard by session.cards.collectAsState()
    val held = everyCard.map { it.id }.toSet() - ids.toSet()
    val previous = remember { PreviousStage(ids, held) }
    // The card the stack's rule keeps shown: a marked arrival comes forward unless a text box in the shown card types, then
    // it waits as new; and when the shown card leaves, the unread card first, else the card after it, as on the Mac.
    val cardTyping = LocalCardTyping.current.cardTyping
    val resolved = remember(ids, chosen.value, cardTyping) {
        val arrival = stage.firstOrNull { it.id !in previous.ids && it.id !in previous.held && it.value["holdsPlace"].flag }
        if (arrival != null && !cardTyping) arrival.id
        else chosen.value?.takeIf { it in ids } ?: PhoneCardDeparture.comesUp(chosen.value, previous.ids, ids) { id -> stage.first { it.id == id }.currentUpdateSeen.not() }
    }
    SideEffect {
        previous.ids = ids; previous.held = held
        if (chosen.value != resolved) chosen.value = resolved
    }
    val stackNow by rememberUpdatedState(stage)
    val resolvedNow by rememberUpdatedState(resolved)
    val reduceMotion = rememberReduceMotion()
    val reduceNow by rememberUpdatedState(reduceMotion)
    val model = remember(scope) {
        CardRowModel(scope, { stackNow }, { chosen.value?.takeIf { id -> stackNow.any { it.id == id } } ?: resolvedNow }, { chosen.value = it }, { reduceNow })
    }
    val row = model.row
    LaunchedEffect(ids) { model.restacked(ids) }
    // Each card's side, read count and field photos outlive its pane, which a revision or a swipe builds again.
    val panes = remember { mutableMapOf<String, CardPaneState>() }
    LaunchedEffect(ids) { panes.keys.retainAll(ids.toSet()) }
    // A card another screen showed, such as a Tasks row's, turns Home to it; one brought back at the tap joins the stage a moment later.
    val command by session.shownCard.collectAsState()
    val commanded = command?.let { it.card in ids } == true
    LaunchedEffect(command, commanded) { if (commanded) command?.let { model.show(it.card) } }

    // A phone with less memory for the app keeps only the card shown; one with more keeps its neighbours drawn too.
    val neighbours = remember { context.getSystemService(ActivityManager::class.java).memoryClass >= 192 }
    val newCards = remember { PhoneNewCards() }
    var newVersion by remember { mutableIntStateOf(0) }
    val shown = model.shown
    // A Home kept under another tab shows nothing at rest, so it neither reads a card nor counts it seen.
    val atRest = shown != null && !model.moving && LocalHomeShown.current
    LaunchedEffect(shown?.id, atRest, shown?.let { bodies[it.id] }) {
        // A body that finished drawing while its card is shown at rest is read, as "N new" counts it.
        if (shown != null && atRest && (bodies[shown.id] ?: 0) > 0) { newCards.drew(shown); newVersion += 1 }
    }
    fun showNew() {
        newCards.press(stackNow, model.shown)?.let { model.show(it.id); newVersion += 1 }
    }
    val unshown = remember(newVersion, stage, shown?.id) { newCards.unshown(stage, shown) }
    SideEffect {
        paging.previous = { model.turn(-1) }
        paging.next = { model.turn(1) }
        paging.fresh = if (unshown.isEmpty()) null else ::showNew
    }
    DisposableEffect(paging) { onDispose { paging.clear() } }

    val density = LocalDensity.current.density
    // Where the row sits in the window, which a body's claimed controls are measured in.
    val placed = remember { Placed() }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier.weight(1f).widthIn(max = 576.dp).fillMaxWidth().clipToBounds().testTag("card-row")
                .onGloballyPositioned { placed.coordinates = it }
                .phoneSwipe(
                    // Typing a reply keeps the card where it is until the keyboard closes.
                    allowed = { !typing },
                    claimed = { at -> val card = model.shown?.id; card != null && placed.coordinates?.localToWindow(at)?.let { CardBody.claimedAt(card, it.x, it.y) } == true },
                    began = model::began, moved = model::swiped, ended = model::released,
                ),
        ) {
            val cardWidth = maxWidth - EDGE * 2
            SideEffect { row.width = cardWidth.value.toDouble() }
            for (slot in model.slots) {
                val card = stage[slot.place]
                key(card.id) {
                    val isShown = slot.slot == 0
                    val beside = !isShown && card.id !in model.built
                    // A side card is a plain edge, as tall as the shown card, until it is built for a swipe.
                    val aside = if (beside && row.height > 0) Modifier.height((row.height / density).dp) else Modifier
                    Box(
                        Modifier.offset(x = EDGE).width(cardWidth).then(aside).zIndex(if (isShown) 1f else 0f)
                            .then(if (isShown) Modifier.onSizeChanged { row.height = it.height }.testTag("card-shown-frame") else Modifier)
                            // A side card is no card to a screen reader or a search: only its edge is.
                            .then(if (beside) Modifier.clearAndSetSemantics { testTag = "card-edge" } else Modifier)
                            .graphicsLayer {
                                translationX = ((slot.slot * (row.width + CARD_GAP) + row.offset) * density).toFloat()
                                rotationZ = PhoneCardRowMotion.leaning(row.lean, card.id, row.grabbed).toFloat()
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                alpha = ((if (isShown) 1 - row.dim else 1.0) * row.fade).toFloat()
                            },
                    ) {
                        CardPage(
                            session, card, panes.getOrPut(card.id) { CardPaneState() }, shown = isShown && atRest,
                            keepsBody = isShown || neighbours || card.id in model.built, bodies, paging, openTask,
                        )
                    }
                }
            }
            for (side in listOf(-1, 1)) {
                Icon(
                    if (side > 0) PhoneIcons.chevronRight else PhoneIcons.chevronLeft, contentDescription = null, tint = LocalPalette.current.secondary,
                    modifier = Modifier.align(if (side > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(PhoneTheme.space3).size(20.dp)
                        .graphicsLayer { alpha = if (row.heading == side) row.hint.toFloat() else 0f },
                )
            }
        }
        if (stage.size > 1 && !LocalCardTyping.current.pagerAside) CardPager(stage, model.index, model.shown?.id, if (unshown.isEmpty()) 0 else newCards.fresh(stage, shown).size, ::showNew, { model.turn(-1) }, { model.turn(1) }, model::show)
    }
}

/** The gutter on each side of the row: a neighbour's edge shows in what the gap leaves of it. */
private val EDGE = PhoneTheme.space4

/**
 * The pager under the row or the deck: the chevrons, which go round and carry a dot toward unread cards, the count and its
 * menu of titles, and "N new", whose `fresh` count is 0 while it has nothing left to show. `instead` draws in the count's
 * place, such as the deck's Undo capsule.
 */
@Composable
internal fun CardPager(
    stack: List<PhoneCard>, at: Int, shownId: String?, fresh: Int, onNew: () -> Unit,
    previous: () -> Unit, next: () -> Unit, show: (String) -> Unit, countModifier: Modifier = Modifier, instead: (@Composable () -> Unit)? = null,
) {
    val palette = LocalPalette.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.height(48.dp).testTag("card-pager"), verticalAlignment = Alignment.CenterVertically) {
        Chevron(PhoneIcons.chevronLeft, PhoneMessages.`uiCardStackPrevious`(), "previous-card", stack.take(at).any { !it.currentUpdateSeen }, previous)
        Box(countModifier) {
            if (instead != null) instead()
            else {
                Text(
                    PhoneMessages.`phoneCardsPagerPosition`(`position` = (at + 1).toString(), `total` = stack.size.toString()),
                    style = PhoneFonts.mono, color = palette.secondary,
                    modifier = Modifier.clickable(role = Role.Button) { menu = true }.padding(horizontal = PhoneTheme.space3, vertical = PhoneTheme.space3).testTag("card-count"),
                )
                DropdownMenu(menu, { menu = false }) {
                    for (card in stack) DropdownMenuItem(
                        text = { Text(card.title, maxLines = 1, color = if (card.id == shownId) palette.accent else palette.text) },
                        onClick = { menu = false; show(card.id) },
                        modifier = Modifier.testTag("card-menu-${card.id}"),
                    )
                }
            }
        }
        Chevron(PhoneIcons.chevronRight, PhoneMessages.`uiCardStackNext`(), "next-card", stack.drop(at + 1).any { !it.currentUpdateSeen }, next)
        // The Mac's badge look, 48 dp tall to press.
        if (fresh > 0) Box(Modifier.height(48.dp).clickable(role = Role.Button, onClick = onNew).testTag("card-new"), contentAlignment = Alignment.Center) {
            Text(
                PhoneMessages.`uiCardStackNew`(`count` = fresh).uppercase(), style = PhoneFonts.micro, color = palette.accent, maxLines = 1,
                modifier = Modifier.background(palette.accentDim, RoundedCornerShape(6.dp)).padding(horizontal = PhoneTheme.space2, vertical = 3.dp),
            )
        }
    }
}

/** A chevron: never greyed with two cards or more, and dotted while a new card lies that way. */
@Composable
internal fun Chevron(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, dot: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    IconButton(onClick, Modifier.testTag(tag).semantics { contentDescription = label }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(18.dp))
            if (dot) Box(Modifier.align(Alignment.TopEnd).padding(PhoneTheme.space2).size(6.dp).background(palette.accent, CircleShape).testTag("$tag-dot"))
        }
    }
}

/** Under Reduce Motion the row stays still: the shown card dims and a chevron brightens as the finger moves, and a page turn fades in. */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    fun off() = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduce by remember { mutableStateOf(off()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduce = off() }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return reduce
}
