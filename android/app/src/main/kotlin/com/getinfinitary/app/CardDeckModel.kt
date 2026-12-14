package com.getinfinitary.app

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardDeckOrder
import com.getinfinitary.kit.PhoneCardRequest
import com.getinfinitary.kit.PhoneCardRowGlide
import com.getinfinitary.kit.PhoneIntent
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneReach
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSwipeBlockReason
import com.getinfinitary.kit.PhoneSwipeCardState
import com.getinfinitary.kit.PhoneSwipeCardVersion
import com.getinfinitary.kit.PhoneSwipeDecideMotion
import com.getinfinitary.kit.PhoneSwipeDecision
import com.getinfinitary.kit.PhoneSwipeFlights
import com.getinfinitary.kit.PhoneSwipeHold
import com.getinfinitary.kit.PhoneSwipeMenuRow
import com.getinfinitary.kit.PhoneSwipeOutcome
import com.getinfinitary.kit.PhoneSwipeSide
import com.getinfinitary.kit.PhoneSwipeTapDirection
import com.getinfinitary.kit.PhoneSwipeWait
import com.getinfinitary.kit.get
import com.getinfinitary.kit.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What a thrown choice, menu pick or footer tap sends: the exact request, its arguments and the words it carried. */
internal class PreparedSend(
    val cardId: String,
    val intent: PhoneIntent.Kind,
    val channel: PhoneCardRequest,
    val args: List<JsonElement>,
    /** The reply field's words that went with it, put back if the computer refuses it. */
    val words: String,
    val clearsDraft: Boolean,
)

/** The one press of a prepared send, for a tap and for a throw's send: the reaction, the change with its reply put back on a refusal, then the reply cleared. */
internal suspend fun PhoneSession.press(prepared: PreparedSend, taps: Boolean) {
    com.getinfinitary.app.scene.CharacterReactions.pressed(prepared.cardId)
    try {
        change(prepared.intent, prepared.channel, prepared.args,
            restore = if (prepared.clearsDraft) { { drafts.type(prepared.cardId, prepared.words) } } else null, taps = taps)
        if (prepared.clearsDraft) drafts.type(prepared.cardId, "")
    } catch (_: Exception) {
        // The session took the card back and said why.
    }
}

/** What a throw, a menu pick or a footer tap asks the card to build into one send. */
internal sealed interface SwipeTarget {
    data class Action(val action: JsonElement, val label: String) : SwipeTarget
    data class NoteDone(val label: String) : SwipeTarget
    data class PutAside(val label: String) : SwipeTarget
}

/**
 * Joins the shown card's page with the deck, so the deck reads the page's live state, scrolls the page to the top where its required
 * question waits, gets the exact send a tap would make, and flies the card off before a tapped button's press goes (the iPhone's
 * `PhoneDeckBridge`).
 */
internal class DeckBridge {
    var cardId: String? = null
    var readState: (() -> PhoneSwipeCardState)? = null
    var stepToUnanswered: (() -> Unit)? = null
    var prepareSend: ((SwipeTarget) -> PreparedSend?)? = null
    var runDirectAction: ((JsonElement) -> Unit)? = null
    var flushBeforeTap: (() -> Unit)? = null
    /** Flies the shown card off before a tapped button's press goes; false when Undo, a chevron, the menu, the switch or a close took the deck meanwhile, and the press must not go. */
    var tapFlyOff: (suspend (String, PhoneSwipeTapDirection) -> Boolean)? = null
    /** The tapped button's press finished, was refused or never went: the deck stops leaving its card out. */
    var tapSettled: ((String) -> Unit)? = null
}

/**
 * What the deck tells the workspace around it: the reason pill a held throw shows in the tab strip's place, and the cards
 * the deck leaves out, which the stage's emptiness reads so the crew shows while the last card waits on Undo.
 */
internal class SwipeReason {
    var shown by mutableStateOf<SwipeReasonShown?>(null)
    var opacity by mutableDoubleStateOf(0.0)
    var hidden by mutableStateOf(emptySet<String>())
}

internal data class SwipeReasonShown(val words: String, val right: Boolean)

/** One flight's frame-driven move, which finishes once the card gets where it flies or the flight is cancelled. */
internal class DeckLanding {
    private val done = CompletableDeferred<Unit>()
    fun finish() { done.complete(Unit) }
    suspend fun wait() = done.await()
}

/**
 * The deck's state while Swipe to decide is on: the drag, the tap fly-off, the choice's label on its bookmark, the
 * haptic tick, the popover menu and the 4-second Undo hold (the iPhone's `PhoneCardDeckState`). Distances are dp. The
 * cards read the drag in their draw and layout steps, so a finger's every move redraws them without recomposing the stack.
 */
internal class DeckState {
    var offset by mutableDoubleStateOf(0.0)
    var offsetY by mutableDoubleStateOf(0.0)
    var tapOpacity by mutableDoubleStateOf(1.0)
    var lean by mutableDoubleStateOf(0.0)
    var progress by mutableDoubleStateOf(0.0)
    var dim by mutableDoubleStateOf(0.0)
    var stampWords by mutableStateOf("")
    var stampSide by mutableStateOf<PhoneSwipeSide?>(null)
    var stampOpacity by mutableDoubleStateOf(0.0)
    var armed by mutableStateOf(false)
    var resisted by mutableStateOf(false)
    /** From the touch that starts a drag until the deck rests again: the cards underneath stay the ones drawn at the touch. */
    var grabbed by mutableStateOf(false)
    var under by mutableStateOf(emptyList<String>())
    /** Increments each time the drag crosses the decide line, driving one haptic tick. */
    var tickCount by mutableIntStateOf(0)
    var menuOpen by mutableStateOf(false)
    var menuRows by mutableStateOf(emptyList<PhoneSwipeMenuRow>())
    var menuReady by mutableStateOf(false)
    var menuVersion by mutableStateOf<PhoneSwipeCardVersion?>(null)
    /** Why a held choice was not sent, in the count's place for the length of a hold. */
    var notSent by mutableStateOf<String?>(null)
    /** The thrown choice waiting in the Undo hold, whose card the deck leaves out. */
    var heldEntry by mutableStateOf<PhoneSwipeHold.Entry<PreparedSend>?>(null)
    /** The cards the deck leaves out: the one held for Undo and the ones whose choice went to be sent. */
    var hidden by mutableStateOf(emptySet<String>())
    /** The uptime, in milliseconds, the hold started, which the Undo ring drains from. */
    var holdStartedAt by mutableLongStateOf(0L)

    val flights = PhoneSwipeFlights()
    val hold = PhoneSwipeHold<PreparedSend>()
    var landing: DeckLanding? = null
    /** The way the held card flew, so Undo, or its return when it changed, flies it back from that side. */
    var heldSide = 1.0
    /** A held card dropped while a finger or a flight held the deck, brought back once the deck rests. */
    var returning: String? = null
    var flyingIn = false
    /** A marked arrival that came while the deck was held, shown once it rests. */
    var pendingShow: String? = null

    val inFlight: Boolean get() = flights.flying
    /** True while a finger, a flight or the parked menu holds the deck: nothing changes the shown card or the cards underneath. */
    val holdsDeck: Boolean get() = grabbed || inFlight || menuOpen

    fun syncHold() { heldEntry = hold.current; hidden = hold.hidden }

    fun resetDrag() {
        offset = 0.0; offsetY = 0.0; tapOpacity = 1.0; lean = 0.0; progress = 0.0; dim = 0.0
        stampWords = ""; stampSide = null; stampOpacity = 0.0; armed = false; resisted = false
    }
}

/**
 * The deck's rules (the iPhone's `PhoneCards` deck, INF-9611 and INF-11143): a swipe on the shown card throws it, a
 * deciding let-go flies it off at the finger's speed while its answers are read, and the choice is held 4 seconds with Undo
 * before it goes. Everything here runs on the main thread. A flight carries a token; Undo, a chevron, the count's menu,
 * turning the switch off and the card closing take it over, and a flight that lands cancelled does nothing.
 */
internal class CardDeckModel(
    private val scope: CoroutineScope,
    private val session: PhoneSession,
    private val bridge: DeckBridge,
    private val stack: () -> List<PhoneCard>,
    private val selected: () -> String?,
    private val select: (String) -> Unit,
    private val reduceMotion: () -> Boolean,
    private val rightToLeft: () -> Boolean,
) {
    val state = DeckState()
    /** The shown card's width in dp, which is also the decide line's reference. */
    var width = 0.0
    private var moves = 0
    private var driver: Job? = null
    private var swipedFrom: String? = null
    private var holdTask: Job? = null
    private var notSentTask: Job? = null
    private var menuWake: Job? = null
    /** Seeded with the stack as it stands, so a card already there on the deck's first draw is not taken for an arrival. */
    var previousIds: List<String> = stack().map { it.id }

    private val rtl get() = rightToLeft()
    private val ids get() = stack().map { it.id }

    /** The stack less the cards the deck leaves out, which the count, the chevrons and the shown card read. */
    val visibleStack: List<PhoneCard> get() = stack().filter { it.id !in state.hidden }
    val shown: PhoneCard? get() = visibleStack.let { cards -> cards.firstOrNull { it.id == selected() } ?: cards.firstOrNull() }
    val visibleIndex: Int get() = visibleStack.indexOfFirst { it.id == (selected() ?: visibleStack.firstOrNull()?.id) }.coerceAtLeast(0)

    /**
     * Up to two cards behind the shown card in the deck order, the nearest first. While a finger or a flight holds the deck
     * they stay the ones drawn when the finger touched it, so a card arriving meanwhile never changes the card about to come up.
     */
    fun underneath(): List<PhoneCard> {
        val shown = shown ?: return emptyList()
        val all = stack()
        var under = PhoneCardDeckOrder.underneath(shown.id, ids, state.hidden)
        if (state.holdsDeck) {
            val kept = state.under.filter { it != shown.id && it !in state.hidden && it in ids }
            under = (kept + under.filter { it !in kept }).take(2)
        }
        return under.mapNotNull { id -> all.firstOrNull { it.id == id } }
    }

    private val flyDistance get() = max(width, 320.0) * 1.5

    // MARK: the shown card's state, read from its page

    private fun cardState(card: PhoneCard): PhoneSwipeCardState =
        if (bridge.cardId == card.id) bridge.readState?.invoke() ?: PhoneSwipeCardState(canChange = session.canChange, changing = false, revealed = false)
        else PhoneSwipeCardState(canChange = session.canChange, changing = false, revealed = false)

    private val inReach get() = session.reach.value == PhoneReach.InReach

    // MARK: drag

    /** A drag began: the deck is held from here until it rests, with the cards underneath drawn now. */
    fun began() {
        if (state.inFlight) return
        stopDriver()
        moves += 1
        if (state.menuOpen) dismissMenu(glideBack = false)
        swipedFrom = shown?.id
        state.resetDrag()
        clearNotSent()
        state.grabbed = true
        shown?.let { state.under = PhoneCardDeckOrder.underneath(it.id, ids, state.hold.hidden) }
    }

    /** The drag moved `moved` dp past the deciding ones. */
    fun swiped(moved: Double) {
        val card = shown ?: return
        if (state.inFlight || swipedFrom != card.id || width <= 0) return
        val side = PhoneSwipeSide.from(moved, rtl)
        if (moved == 0.0 || side == null) { state.resetDrag(); return }
        val cardState = cardState(card)
        val outcome = PhoneSwipeDecision.resolve(card, side, cardState)
        val line = PhoneSwipeDecideMotion.decideDistance(width)
        if (line <= 0) return
        val p = min(1.0, abs(moved) / line)
        when (outcome) {
            is PhoneSwipeOutcome.Resist -> {
                val held = moved * PhoneSwipeDecideMotion.HELD_MOVES_PERCENT
                // A card that cannot take a press right now says why: still loading, sending or out of reach.
                val words = reasonWords(outcome.reason) ?: (if (outcome.reason == PhoneSwipeBlockReason.Unavailable) PhoneSwipeWait.of(card, cardState, inReach)?.let(::waitWords) else null)
                state.resisted = true
                state.armed = false
                state.offset = held
                state.lean = PhoneSwipeDecideMotion.LEAN_DEG * (held / line).coerceIn(-1.4, 1.4)
                state.progress = 0.0
                state.dim = if (reduceMotion()) 0.45 * p else 0.0
                state.stampSide = side
                state.stampWords = words.orEmpty()
                state.stampOpacity = if (words == null) 0.0 else min(1.0, p * 2)
            }
            else -> {
                val nowArmed = abs(moved) >= line
                if (nowArmed != state.armed) { state.armed = nowArmed; state.tickCount += 1 }
                state.resisted = false
                state.offset = moved
                state.lean = PhoneSwipeDecideMotion.LEAN_DEG * (moved / line).coerceIn(-1.4, 1.4)
                state.progress = p
                state.dim = if (reduceMotion()) 0.45 * p else 0.0
                state.stampSide = side
                state.stampWords = stampWords(outcome, card)
                // The bookmark is whole a quarter of the way to the line; Reduce Motion's chip keeps its half.
                state.stampOpacity = min(1.0, p / (if (reduceMotion()) 0.5 else com.getinfinitary.kit.PhoneSwipeBookmark.FADE_IN_SHARE))
            }
        }
    }

    /** The drag ended `moved` dp past the deciding ones at horizontal `velocity` dp a second, null if it was cancelled. */
    fun released(moved: Double, velocity: Double?) {
        val card = shown
        val from = swipedFrom
        swipedFrom = null
        if (state.inFlight || card == null || from != card.id || width <= 0) {
            if (!state.inFlight) glideBack(null)
            return
        }
        val side = PhoneSwipeSide.from(moved, rtl)
        if (moved == 0.0 || side == null) { glideBack(velocity); return }
        val outcome = PhoneSwipeDecision.resolve(card, side, cardState(card))
        if (outcome is PhoneSwipeOutcome.Resist) {
            glideBack(velocity)
            if (outcome.reason == PhoneSwipeBlockReason.AnswerFirst) bridge.stepToUnanswered?.invoke()
            return
        }
        if (!PhoneSwipeDecideMotion.decides(moved, velocity, width) || velocity == null) { glideBack(velocity); return }
        when (outcome) {
            is PhoneSwipeOutcome.OpenMenu -> openMenu(card, outcome.rows)
            is PhoneSwipeOutcome.PressAction -> {
                val label = card.label(outcome.action) ?: PhoneMessages.`phoneCardsChooseFallback`()
                commitThrow(card, side, SwipeTarget.Action(outcome.action, label), label, velocity)
            }
            is PhoneSwipeOutcome.PressNote -> commitThrow(card, side, SwipeTarget.NoteDone(outcome.label), outcome.label, velocity)
            PhoneSwipeOutcome.PutAside -> {
                val label = card.value["corner"]["label"].text ?: PhoneMessages.`cardLeaveAside`()
                commitThrow(card, side, SwipeTarget.PutAside(label), label, velocity)
            }
            is PhoneSwipeOutcome.Resist -> glideBack(velocity)
        }
    }

    private fun stampWords(outcome: PhoneSwipeOutcome, card: PhoneCard): String = when (outcome) {
        is PhoneSwipeOutcome.PressAction -> card.label(outcome.action) ?: PhoneMessages.`phoneCardsChooseFallback`()
        is PhoneSwipeOutcome.PressNote -> outcome.label
        PhoneSwipeOutcome.PutAside -> card.value["corner"]["label"].text ?: PhoneMessages.`cardLeaveAside`()
        is PhoneSwipeOutcome.OpenMenu -> PhoneMessages.`phoneCardsSwipeChoose`()
        is PhoneSwipeOutcome.Resist -> reasonWords(outcome.reason).orEmpty()
    }

    private fun reasonWords(reason: PhoneSwipeBlockReason): String? = when (reason) {
        PhoneSwipeBlockReason.TakesATap -> PhoneMessages.`phoneCardsSwipeTakesATap`()
        PhoneSwipeBlockReason.OnComputer -> PhoneMessages.`phoneCardsSwipeOnComputer`()
        PhoneSwipeBlockReason.AnswerFirst -> PhoneMessages.`phoneCardsSwipeAnswerFirst`()
        PhoneSwipeBlockReason.Unavailable -> null
    }

    private fun waitWords(wait: PhoneSwipeWait): String = when (wait) {
        PhoneSwipeWait.OutOfReach -> PhoneMessages.`phoneCardsSwipeOutOfReach`()
        PhoneSwipeWait.Sending -> PhoneMessages.`phoneCardsSwipeSending`()
        PhoneSwipeWait.Loading -> PhoneMessages.`phoneCardsSwipeStillLoading`()
    }

    // MARK: motion

    private fun stopDriver() { driver?.cancel(); driver = null }

    private fun beginFlight(): Pair<Long, DeckLanding> {
        state.landing?.finish()
        val landing = DeckLanding()
        state.landing = landing
        return state.flights.begin() to landing
    }

    /** Ends the flight in progress without landing it, so its commit does nothing. */
    private fun endFlight() {
        state.flyingIn = false
        state.flights.cancel()
        state.landing?.finish()
        state.landing = null
    }

    /**
     * Moves the shown card from where it stands to `x` on the frame clock, starting in the next frame at `speed` (the
     * finger's, in dp a second) on the row's release spring, as its lean and the card underneath rise to `lean` and
     * `progress`; `landing` finishes once it gets there, or when another move takes the clock.
     */
    private fun flyDeck(x: Double, lean: Double, progress: Double, speed: Double?, landing: DeckLanding) {
        stopDriver()
        moves += 1
        val glide = PhoneCardRowGlide(state.offset, x, speed ?: 0.0, 0.0, PhoneTheme.pageMillis / 1000.0)
        val startLean = state.lean
        val startProgress = state.progress
        driver = scope.launch {
            try {
                var elapsed = 0.0
                var last = 0L
                while (true) {
                    val now = withFrameNanos { it }
                    // The clock counts drawn frames: a late frame slows the move for that frame and never makes it jump.
                    elapsed += if (last == 0L) FIRST_FRAME else min((now - last) / 1e9, LONGEST_FRAME)
                    last = now
                    val share = glide.share(elapsed)
                    // The spring nears its end only slowly, and the last dp are off the screen or under a third of a dp.
                    val done = glide.done(elapsed) || share > 0.995
                    state.offset = if (done) x else glide.place(elapsed)
                    state.lean = if (done) lean else startLean + (lean - startLean) * share
                    state.progress = if (done) progress else startProgress + (progress - startProgress) * share
                    if (done) return@launch
                }
            } finally { landing.finish() }
        }
    }

    /** Glides the card back to rest with no overshoot, or fades its dim and chip under Reduce Motion, ending any flight, and lets the deck rest once it is back. */
    fun glideBack(speed: Double?) {
        endFlight()
        stopDriver()
        moves += 1
        val move = moves
        if (reduceMotion()) {
            driver = scope.launch { fadeOutDrag(); if (move == moves) rested() }
            return
        }
        val startProgress = state.progress
        val startOpacity = state.stampOpacity
        val glide = PhoneCardRowGlide(state.offset, 0.0, speed ?: 0.0, state.lean, PhoneTheme.pageMillis / 1000.0)
        driver = scope.launch {
            var elapsed = 0.0
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                elapsed += if (last == 0L) FIRST_FRAME else min((now - last) / 1e9, LONGEST_FRAME)
                last = now
                if (move != moves) return@launch
                val done = glide.done(elapsed)
                val share = if (done) 1.0 else glide.share(elapsed)
                if (done) state.resetDrag()
                else {
                    state.offset = glide.place(elapsed)
                    state.lean = glide.leaning(elapsed)
                    state.progress = startProgress * (1 - share)
                    state.stampOpacity = startOpacity * (1 - share)
                }
                if (done) { rested(); return@launch }
            }
        }
    }

    /** Fades the dim, the chip and any leftover move back to rest over the fade time, as Reduce Motion does. */
    private suspend fun fadeOutDrag() {
        val from = listOf(state.offset, state.lean, state.progress, state.dim, state.stampOpacity)
        val opacity = state.tapOpacity
        animate(0f, 1f, animationSpec = tween(PhoneTheme.fadeMillis)) { share, _ ->
            val rest = 1.0 - share
            state.offset = from[0] * rest; state.lean = from[1] * rest; state.progress = from[2] * rest
            state.dim = from[3] * rest; state.stampOpacity = from[4] * rest; state.tapOpacity = opacity + (1.0 - opacity) * share
        }
        state.resetDrag()
    }

    /**
     * The deck is still again: the cards underneath follow the deck order once more, a held card dropped meanwhile flies
     * back, a marked arrival that waited shows, and the bodies kept are the deck's own next cards'.
     */
    fun rested() {
        state.grabbed = false
        state.under = emptyList()
        state.returning?.let { id ->
            state.returning = null
            if (stack().any { it.id == id } && id !in state.hold.hidden) { flyIn(id); return }
        }
        // A card asked for while the deck was held flies in over the card that just came up, which stays drawn under it
        // until it lands, so the landing never swaps it out.
        state.pendingShow?.let { id ->
            state.pendingShow = null
            if (id != shown?.id && visibleStack.any { it.id == id }) { flyIn(id); return }
        }
    }

    /**
     * Undo, a chevron, the count's menu, turning the switch off or the shown card closing takes the deck from a throw or
     * tapped fly-off in flight, whose landing then does nothing, and from a parked menu; the deck rests at once.
     */
    fun release() {
        endFlight()
        closeMenuState()
        stopDriver()
        moves += 1
        state.returning = null
        state.pendingShow = null
        state.resetDrag()
        rested()
    }

    /** Brings `id` back on top of the deck, flying in from the side it was thrown to. */
    private fun flyIn(id: String) {
        if (stack().none { it.id == id }) return
        val before = shown?.id
        select(id)
        if (reduceMotion()) { state.resetDrag(); return }
        // The card shown until now stays drawn under the incoming one until it lands, as a touch draws it.
        if (before != null && before != id) state.under = listOf(before)
        val (token, landing) = beginFlight()
        state.flyingIn = true
        state.resetDrag()
        state.offset = state.heldSide * flyDistance
        state.lean = state.heldSide * PhoneSwipeDecideMotion.LEAN_DEG * 1.8
        state.progress = 1.0
        flyDeck(0.0, 0.0, 0.0, null, landing)
        scope.launch {
            landing.wait()
            if (!state.flights.land(token)) return@launch
            state.flyingIn = false
            state.landing = null
            state.resetDrag()
            rested()
        }
    }

    /** A held choice that will not be sent: the pager says why for the length of a hold, and a card still on the stack comes back on top once no finger or flight holds the deck. */
    private fun bringBack(id: String, words: String?) {
        if (words != null) showNotSent(words)
        if (stack().none { it.id == id }) return
        if (state.holdsDeck) state.returning = id else flyIn(id)
    }

    /**
     * Waits on the wall clock. A delay on the composition's own scope follows its frame clock, which a Compose test
     * fast-forwards while it waits for idle: the 4 second hold would end before the test could look at its Undo.
     */
    private suspend fun wallClockDelay(millis: Long) = withContext(Dispatchers.Default) { delay(millis) }

    // MARK: not sent

    private fun showNotSent(words: String) {
        state.notSent = words
        notSentTask?.cancel()
        notSentTask = scope.launch { wallClockDelay((PhoneSwipeDecideMotion.UNDO_HOLD_SECONDS * 1000).toLong()); state.notSent = null }
    }

    private fun clearNotSent() { notSentTask?.cancel(); notSentTask = null; state.notSent = null }

    // MARK: tap fly-off

    /**
     * Flies the shown card off the deck before a tapped footer button removes it from the stack: main choice toward the
     * main side, no toward the other side, any other choice downward. False when Undo, a chevron, the count's menu, the
     * switch or a close took the deck meanwhile, and the press must not go; otherwise the card drawn underneath comes up
     * and the tapped card stays out until its press settles.
     */
    suspend fun tapFlyOff(tapped: String, direction: PhoneSwipeTapDirection): Boolean {
        if (state.flyingIn) {
            stopDriver(); moves += 1; endFlight(); state.resetDrag()
        }
        // A throw or another fly-off already takes this card off the deck.
        if (state.inFlight) return false
        val card = shown
        if (card == null || card.id != tapped) return true
        closeMenuState()
        val (token, landing) = beginFlight()
        val previous = ids
        // Drawn now, as a touch draws it, so a card arriving in flight changes neither the card underneath nor the landing.
        state.under = PhoneCardDeckOrder.underneath(card.id, previous, state.hold.hidden)
        val drawn = state.under.firstOrNull()
        if (reduceMotion()) {
            driver = scope.launch {
                animate(1f, 0f, animationSpec = tween(PhoneTheme.fadeMillis)) { value, _ -> state.tapOpacity = value.toDouble() }
                landing.finish()
            }
        } else when (direction) {
            PhoneSwipeTapDirection.TowardMain, PhoneSwipeTapDirection.TowardOther -> {
                val side = if (direction == PhoneSwipeTapDirection.TowardMain) PhoneSwipeSide.TowardMain else PhoneSwipeSide.TowardOther
                val dir = side.physicalDirection(rtl)
                flyDeck(dir * flyDistance, dir * PhoneSwipeDecideMotion.LEAN_DEG * 1.8, 1.0, null, landing)
            }
            PhoneSwipeTapDirection.Downward -> {
                stopDriver(); moves += 1
                val startProgress = state.progress
                driver = scope.launch {
                    animate(0f, 1f, animationSpec = tween((PhoneSwipeDecideMotion.FLY_SECONDS * 1000).toInt())) { share, _ ->
                        state.offsetY = 36.0 * share; state.tapOpacity = 1.0 - share; state.progress = startProgress + (1.0 - startProgress) * share
                    }
                    landing.finish()
                }
            }
        }
        landing.wait()
        if (!state.flights.land(token)) return false
        state.landing = null
        state.hold.leave(card.id)
        state.syncHold()
        PhoneCardDeckOrder.comesUp(card.id, drawn, previous, ids, state.hold.hidden)?.let(select)
        state.resetDrag()
        rested()
        return true
    }

    /** A tapped button's press settled: the stack, not the deck, now says whether its card shows. */
    fun tapSettled(cardId: String) {
        state.hold.settled(cardId)
        state.syncHold()
    }

    // MARK: the popover menu

    /** Parks the card leaned at the decide distance on the other side and opens the popover menu above the pager. */
    private fun openMenu(card: PhoneCard, rows: List<PhoneSwipeMenuRow>) {
        flushHeld()
        val line = PhoneSwipeDecideMotion.decideDistance(width)
        val dir = PhoneSwipeSide.TowardOther.physicalDirection(rtl)
        state.stampSide = PhoneSwipeSide.TowardOther
        state.stampWords = PhoneMessages.`phoneCardsSwipeChoose`()
        state.resisted = false
        state.armed = true
        state.stampOpacity = 1.0
        if (reduceMotion()) {
            state.dim = 0.45; state.offset = 0.0; state.lean = 0.0
        } else {
            stopDriver(); moves += 1
            val from = listOf(state.offset, state.lean, state.progress)
            driver = scope.launch {
                animate(0f, 1f, animationSpec = tween(200)) { share, _ ->
                    state.offset = from[0] + (dir * line - from[0]) * share
                    state.lean = from[1] + (dir * PhoneSwipeDecideMotion.LEAN_DEG - from[1]) * share
                    state.progress = from[2] + (1.0 - from[2]) * share
                }
            }
        }
        state.menuVersion = PhoneSwipeCardVersion(card)
        state.menuRows = rows
        state.menuReady = false
        state.menuOpen = true
        menuWake?.cancel()
        menuWake = scope.launch {
            wallClockDelay((PhoneSwipeDecideMotion.MENU_WAKE_SECONDS * 1000).toLong())
            if (state.menuOpen) state.menuReady = true
        }
    }

    private fun closeMenuState() {
        menuWake?.cancel(); menuWake = null
        state.menuOpen = false; state.menuReady = false; state.menuRows = emptyList(); state.menuVersion = null
    }

    /** Closes the popover menu and glides the parked card back to rest, or, with `glideBack` false, puts it back at once. */
    fun dismissMenu(glideBack: Boolean = true) {
        val wasOpen = state.menuOpen || state.menuVersion != null
        closeMenuState()
        if (!wasOpen) return
        if (glideBack) glideBack(null) else { state.resetDrag(); rested() }
    }

    /** A tap on a row inside the popover menu. */
    fun pickMenuRow(row: PhoneSwipeMenuRow, card: PhoneCard) {
        val opened = state.menuVersion
        closeMenuState()
        val live = stack().firstOrNull { it.id == card.id }
        if (opened == null || live == null || PhoneSwipeCardVersion(live) != opened) { glideBack(null); return }
        val cardState = cardState(live)
        // Choices handled on the computer or through Secrets custody run their exact button path at once.
        if (PhoneSwipeDecision.onMac(row.action, live) || PhoneSwipeDecision.isSecretAction(row.action, cardState.isSecretsApproval)) {
            glideBack(null)
            bridge.runDirectAction?.invoke(row.action)
            return
        }
        val label = live.label(row.action) ?: PhoneMessages.`phoneCardsChooseFallback`()
        commitThrow(live, PhoneSwipeSide.TowardOther, SwipeTarget.Action(row.action, label), label, null)
    }

    // MARK: the throw and its hold

    /**
     * Flies the card off the deck from the first frame at the finger's speed while its answers are read, then holds the
     * choice for 4 seconds with Undo and shows the card that was drawn underneath. A reading that fails glides the card
     * back, its page saying why; a flight that Undo, a chevron, the count's menu, the switch or a close took over does
     * nothing when it lands.
     */
    private fun commitThrow(card: PhoneCard, side: PhoneSwipeSide, target: SwipeTarget, label: String, speed: Double?) {
        val prepare = bridge.prepareSend
        if (state.inFlight || bridge.cardId != card.id || prepare == null) {
            if (!state.inFlight) glideBack(null)
            return
        }
        val (token, landing) = beginFlight()
        val version = PhoneSwipeCardVersion(card)
        val previous = ids
        // The card drawn underneath while the finger held the deck, or for a menu pick the deck's next card now.
        val drawn = state.under.firstOrNull() ?: PhoneCardDeckOrder.underneath(card.id, previous, state.hold.hidden).firstOrNull()
        val dir = side.physicalDirection(rtl)
        state.stampSide = side
        state.stampWords = label
        state.resisted = false
        state.armed = true
        state.stampOpacity = 1.0
        if (reduceMotion()) {
            stopDriver(); moves += 1
            val fromDim = state.dim
            val fromStamp = state.stampOpacity
            driver = scope.launch {
                animate(0f, 1f, animationSpec = tween(PhoneTheme.fadeMillis)) { share, _ ->
                    state.dim = fromDim + (1.0 - fromDim) * share; state.stampOpacity = fromStamp * (1.0 - share)
                }
                landing.finish()
            }
        } else flyDeck(dir * flyDistance, dir * PhoneSwipeDecideMotion.LEAN_DEG * 1.8, 1.0, speed, landing)

        scope.launch {
            val prepared = prepare(target)
            if (!state.flights.isCurrent(token)) return@launch
            if (prepared == null) { glideBack(null); return@launch }
            landing.wait()
            if (!state.flights.isCurrent(token)) return@launch
            // The card did not change or close, and the computer is still in reach, while it flew.
            val live = stack().firstOrNull { it.id == card.id }
            if (!session.canChange || live == null || PhoneSwipeCardVersion(live) != version) {
                if (live != null) glideBack(null) else { endFlight(); state.resetDrag(); rested() }
                return@launch
            }
            if (!state.flights.land(token)) return@launch
            state.landing = null
            val (holding, effect) = state.hold.hold(version, label, prepared)
            state.syncHold()
            state.heldSide = dir
            select(PhoneCardDeckOrder.comesUp(card.id, drawn, previous, ids, state.hold.hidden) ?: card.id)
            state.resetDrag()
            holdTask?.cancel()
            state.holdStartedAt = android.os.SystemClock.uptimeMillis()
            if (effect is PhoneSwipeHold.Effect.Send) sendVerified(effect.entry)
            rested()
            holdTask = scope.launch {
                wallClockDelay((PhoneSwipeDecideMotion.UNDO_HOLD_SECONDS * 1000).toLong())
                val ended = state.hold.timerFired(holding)
                state.syncHold()
                holdTask = null
                if (ended is PhoneSwipeHold.Effect.Send) sendVerified(ended.entry)
            }
        }
    }

    /** Cancels the held thrown choice and flies its card back onto the top of the deck; a throw in flight is taken over and does nothing when it lands. */
    fun undoHeld() {
        holdTask?.cancel(); holdTask = null
        val effect = state.hold.undo()
        state.syncHold()
        if (effect !is PhoneSwipeHold.Effect.Undone) return
        release()
        clearNotSent()
        flyIn(effect.entry.version.cardId)
    }

    /** Sends any held choice at once (on the next throw, a button tap, leaving the front, or turning the switch off). */
    fun flushHeld() {
        holdTask?.cancel(); holdTask = null
        val effect = state.hold.flush()
        state.syncHold()
        if (effect is PhoneSwipeHold.Effect.Send) sendVerified(effect.entry)
    }

    /**
     * The stack's cards changed. A swipe, throw or menu on a card that left lets go and the deck rests; a marked
     * arrival comes forward unless it waits for a text box or the held deck; and otherwise the deck's one order keeps the
     * shown card while it is on the deck, else brings up the card drawn under it, unread cards waiting for "N new".
     */
    fun idsChanged(newIds: List<String>, arrival: String?) {
        // The card drawn under the shown one while a finger or a throw held the deck, read before the deck lets go of it.
        val drawn = if (state.holdsDeck) state.under.firstOrNull() else null
        val current = selected()
        if (swipedFrom != null && swipedFrom !in newIds) { swipedFrom = null; release() }
        else if (state.holdsDeck && current != null && current !in newIds) release()
        if (arrival != null) {
            if (state.holdsDeck) state.pendingShow = arrival else select(arrival)
        } else PhoneCardDeckOrder.keeps(selected(), drawn, previousIds, newIds, state.hold.hidden)?.let { if (it != selected()) select(it) }
        previousIds = newIds
        reconcileStack()
    }

    /** Shows `id` by a chevron or the count's menu: the deck lets go and the card trades with a quick fade. */
    fun pageTo(id: String) {
        release()
        driver = scope.launch {
            val half = PhoneTheme.fadeMillis / 2
            animate(1f, 0f, animationSpec = tween(half)) { value, _ -> state.tapOpacity = value.toDouble() }
            select(id)
            animate(0f, 1f, animationSpec = tween(half)) { value, _ -> state.tapOpacity = value.toDouble() }
        }
    }

    /** Reconciles the menu and the hold when any card in the stack changes (its offer, update, lifecycle, body or actions). */
    fun reconcileStack() {
        state.menuVersion?.let { opened ->
            val same = stack().firstOrNull { it.id == opened.cardId }?.let(::PhoneSwipeCardVersion) == opened
            if (!same) dismissMenu(glideBack = true)
        }
        val effect = state.hold.stackChanged(stack().map(::PhoneSwipeCardVersion))
        state.syncHold()
        if (effect is PhoneSwipeHold.Effect.Dropped) {
            holdTask?.cancel(); holdTask = null
            val open = stack().any { it.id == effect.entry.version.cardId }
            bringBack(effect.entry.version.cardId, if (open) PhoneMessages.`phoneCardsSwipeNotSentChanged`() else PhoneMessages.`phoneCardsSwipeNotSentClosed`())
        }
    }

    /** Reconciles the menu and the hold when the phone's reach changes. */
    fun reconcileReach() {
        if (!session.canChange && state.menuOpen) dismissMenu(glideBack = true)
        val effect = state.hold.reachChanged(session.canChange)
        state.syncHold()
        if (effect is PhoneSwipeHold.Effect.Dropped) {
            holdTask?.cancel(); holdTask = null
            bringBack(effect.entry.version.cardId, notSentForReach)
        }
    }

    /** Why a held choice did not go when the phone cannot change: out of reach, or nothing for a phone in reach that may only read. */
    private val notSentForReach: String? get() = if (inReach) null else PhoneMessages.`phoneCardsSwipeNotSentOutOfReach`()

    /**
     * A card asked for by "N new", a notification's or notice's tap or a Tasks row: while a finger, a flight or the parked
     * menu holds the deck it waits and flies in once the deck rests, so the landing never overrides it. False when it shows at once.
     */
    fun waits(toShow: String): Boolean {
        if (!state.holdsDeck) return false
        state.pendingShow = toShow
        return true
    }

    /** Verifies right before dispatch that the computer is still in reach and the held card has not changed or closed, then sends it. */
    private fun sendVerified(entry: PhoneSwipeHold.Entry<PreparedSend>) {
        val id = entry.version.cardId
        val live = stack().firstOrNull { it.id == id }
        if (!session.canChange || live == null || PhoneSwipeCardVersion(live) != entry.version) {
            state.hold.settled(id)
            state.syncHold()
            val words = if (!session.canChange) notSentForReach
            else if (live == null) PhoneMessages.`phoneCardsSwipeNotSentClosed`() else PhoneMessages.`phoneCardsSwipeNotSentChanged`()
            bringBack(id, words)
            return
        }
        execute(entry.payload)
    }

    /** Dispatches a prepared send through the session, as a tap on its button does. */
    private fun execute(prepared: PreparedSend) {
        session.launch {
            press(prepared, taps = true)
            // The session now holds the card back while its change is out, or brings it back on a refusal.
            withContext(Dispatchers.Main) { tapSettled(prepared.cardId) }
        }
    }

    /** The turn-off, a scene change or a closed screen: nothing of the deck outlives it. */
    fun stop() {
        stopDriver(); holdTask?.cancel(); notSentTask?.cancel(); menuWake?.cancel()
    }

    private companion object {
        const val FIRST_FRAME = 1.0 / 60
        const val LONGEST_FRAME = 1.0 / 30
    }
}
