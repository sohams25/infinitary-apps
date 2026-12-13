package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Swipe to decide (the iPhone's `PhoneSwipeToDecide`, INF-9611's approved plan): a device-only switch under Settings,
 * Appearance, off by default, saved beside this device's theme and never sent to the computer.
 */
object PhoneSwipeToDecide {
    const val KEY = "phone-swipe-to-decide"

    fun saved(saved: PhoneSaved): Boolean = saved.read(KEY) == "true"

    fun save(enabled: Boolean, saved: PhoneSaved) = saved.write(KEY, if (enabled) "true" else null)
}

/** The motion and timing constants from INF-9611's submitted `swipe-settings`, in dp and seconds. */
object PhoneSwipeDecideMotion {
    const val LEAN_DEG = 8.0
    const val DECIDE_PERCENT = 0.40
    const val DECIDE_CAP = 160.0
    const val FLICK = 800.0
    const val FLICK_MIN_PERCENT = 0.10
    const val UNDO_HOLD_SECONDS = 4.0
    const val HELD_MOVES_PERCENT = 0.30
    const val FLY_SECONDS = 0.30
    const val PEEK = 8.0
    const val PEEK_SCALE = 0.97
    const val START = 10.0
    const val FADE_SECONDS = 0.16
    const val MENU_WAKE_SECONDS = 0.30

    /** The horizontal travel in dp that arms and decides a throw on a card `cardWidth` wide. */
    fun decideDistance(cardWidth: Double): Double = if (cardWidth > 0) min(cardWidth * DECIDE_PERCENT, DECIDE_CAP) else 0.0

    /** Whether letting go at `offset` and horizontal `velocity` (dp a second, null for a cancelled drag) is a deciding throw. */
    fun decides(offset: Double, velocity: Double?, cardWidth: Double): Boolean {
        val line = decideDistance(cardWidth)
        if (cardWidth <= 0 || line <= 0 || offset == 0.0) return false
        if (abs(offset) >= line) return true
        if (velocity == null) return false
        val sameDirection = (velocity > 0 && offset > 0) || (velocity < 0 && offset < 0)
        return sameDirection && abs(velocity) >= FLICK && abs(offset) >= cardWidth * FLICK_MIN_PERCENT
    }
}

/**
 * INF-10660's bookmark, the captain's pick for the throw's label: a tab drawn behind the card's face on the edge the card
 * moves away from, which slides out as the card travels so its label stays on screen through the whole throw.
 */
object PhoneSwipeBookmark {
    /** From the card's top to the bookmark's top edge. */
    const val TOP = 40.0
    const val HEIGHT = 50.0
    /** Always under the card, so the bookmark reads as attached to it. */
    const val TUCK = 14.0
    /** The least room kept between the bookmark's outer end and the stage's edge, measured through the lean. */
    const val MARGIN = 10.0
    /** The notched ribbon tail at the outer end, and how deep its notch cuts in. */
    const val TAIL = 16.0
    const val NOTCH = 13.0
    /** Between the label and the end under the card; the label's other side keeps 3 dp beside the tail. */
    const val PADDING = 28.0
    /** A held throw's reason pill, in the tab strip's place. */
    const val REASON_PILL = 48.0
    /** The bookmark is fully shown once the card has travelled this share of the way to the decide line. */
    const val FADE_IN_SHARE = 0.25

    /**
     * How far a bookmark `width` dp long shows past the card's trailing edge: as far as the stage leaves room for, never
     * more than leaves [TUCK] under the card, and never so far that either outer corner of its tail passes [MARGIN] from
     * the stage's edge once the card is moved `offset` and leaned `leanDeg` about its unmoved foot. `direction` is the
     * card's travel on screen, +1 right and -1 left; the stage runs from 0 to `stageWidth` and the card at rest from
     * `cardMinX`, `cardWidth` wide and `cardHeight` tall.
     */
    fun slide(
        width: Double, direction: Double, offset: Double, leanDeg: Double,
        cardMinX: Double, cardWidth: Double, cardHeight: Double, stageWidth: Double,
    ): Double {
        if (width <= TUCK || direction == 0.0) return 0.0
        val angle = leanDeg * PI / 180
        val cosine = cos(angle)
        val sine = sin(angle)
        if (cosine <= 0) return 0.0
        // The deck moves the card with `offset` before it leans, and the lean turns about the foot of the card's unmoved
        // frame, so a point `dx` along the card from its moved foot's centre and `rise` above its foot lands at
        // restFootX + (offset + dx)·cos + rise·sin on screen (a positive angle turns clockwise).
        val restFootX = cardMinX + cardWidth / 2
        val rises = listOf(cardHeight - TOP, cardHeight - TOP - HEIGHT)
        val room = if (direction > 0) {
            val lowest = rises.minOf { it * sine }
            (restFootX + (offset - cardWidth / 2) * cosine + lowest - MARGIN) / cosine
        } else {
            val highest = rises.maxOf { it * sine }
            (stageWidth - MARGIN - restFootX - (offset + cardWidth / 2) * cosine - highest) / cosine
        }
        return max(0.0, min(width - TUCK, room))
    }
}

/**
 * Which logical side a horizontal throw heads toward, mirrored in right-to-left layouts so [TowardMain] always matches the
 * side where the card's main (default) button sits.
 */
enum class PhoneSwipeSide {
    TowardMain, TowardOther;

    /** Physical horizontal direction (+1 right, -1 left) for this logical side. */
    fun physicalDirection(rightToLeft: Boolean): Double {
        val mainIsRight = !rightToLeft
        return when (this) {
            TowardMain -> if (mainIsRight) 1.0 else -1.0
            TowardOther -> if (mainIsRight) -1.0 else 1.0
        }
    }

    companion object {
        fun from(horizontalDelta: Double, rightToLeft: Boolean): PhoneSwipeSide? {
            if (horizontalDelta == 0.0) return null
            return if ((horizontalDelta > 0) == !rightToLeft) TowardMain else TowardOther
        }
    }
}

/** Which way a tapped footer button flies a card off the deck: main toward the main side, a non-danger no the other way, any other choice downward. */
enum class PhoneSwipeTapDirection { TowardMain, TowardOther, Downward }

/** Why a throw toward a side cannot act directly and resists instead. */
enum class PhoneSwipeBlockReason {
    /** A danger choice, a Secrets approval, save or bring, or no eligible button. */
    TakesATap,
    /** A choice that happens on the computer. */
    OnComputer,
    /** A default choice whose card still has an unanswered required question. */
    AnswerFirst,
    /** The card cannot accept any press right now (offline, busy, past, unrevealed, or held by carried items). */
    Unavailable,
}

/** One row of the throw's popover menu, keeping its exact footer action and whether it is marked danger. */
data class PhoneSwipeMenuRow(val action: JsonElement, val isDanger: Boolean) {
    val id: String get() = action["id"].text.orEmpty()
}

/** What a throw toward one side resolves to, derived from typed card facts only. */
sealed interface PhoneSwipeOutcome {
    /** Press a specific footer action directly. */
    data class PressAction(val action: JsonElement) : PhoneSwipeOutcome
    /** Press a live note's Done or Got it button. */
    data class PressNote(val label: String) : PhoneSwipeOutcome
    /** Put a live note aside through the corner minus. */
    data object PutAside : PhoneSwipeOutcome
    /** Open the popover menu of the card's other footer buttons, already ordered: danger first, others in footer order, the card's no last. */
    data class OpenMenu(val rows: List<PhoneSwipeMenuRow>) : PhoneSwipeOutcome
    /** Resist the throw (move 30% as far as the finger and return); never sends anything. */
    data class Resist(val reason: PhoneSwipeBlockReason) : PhoneSwipeOutcome
}

/** The live card state needed to resolve a throw on a card. */
data class PhoneSwipeCardState(
    val canChange: Boolean = true,
    val changing: Boolean = false,
    val revealed: Boolean = true,
    val showsBack: Boolean = false,
    val requiredUnanswered: Boolean = false,
    val carryHolds: Boolean = false,
    val isSecretsApproval: Boolean = false,
)

/**
 * Pure typed-fact resolver for Swipe to decide (the iPhone's `PhoneSwipeDecision`): footer ordering, `onMac`, `danger`,
 * the card's "no", tap fly-off direction, and side-to-outcome mapping. It reads typed fields only, never a button's words.
 */
object PhoneSwipeDecision {
    const val APP_DECLINE_ID = "app-decline"
    const val MERGE_NOT_NOW_ID = "not-now"

    /** The Mac's footer order (`footerGroups.ts`): ghost actions first, then other non-defaults, then defaults last. */
    fun footerOrder(card: PhoneCard): List<JsonElement> {
        val quiet = card.actions.filter { it["variant"].text == "ghost" }
        val choices = card.actions.filter { it["variant"].text != "ghost" }
        return quiet + choices.filter { !it["default"].flag } + choices.filter { it["default"].flag }
    }

    /** Whether a footer action is handled only on the computer, as the card's foot reads it. */
    fun onMac(action: JsonElement, card: PhoneCard): Boolean {
        val effect = action["effect"]
        return (effect["kind"].text == "open" && !(effect["target"].text == "browser" && effect["savedSignIn"].flag)) ||
            (effect["kind"].text == "host" && effect["op"].text == "restore-account") ||
            (effect["kind"].text == "host" && effect["op"].text == "secrets-decision" &&
                !(PhoneSecretAsk.pass(card) != null && action["declines"].flag) &&
                !PhoneSecretBring.isDecision(action, card))
    }

    /** Whether a footer action is marked danger by typed fields (`danger: true` or `variant: "danger"`). */
    fun isDanger(action: JsonElement): Boolean = action["danger"].flag || action["variant"].text == "danger"

    /** Whether an action is a Secrets approval, save secret, or bring into Secrets button. */
    fun isSecretAction(action: JsonElement, isSecretsApproval: Boolean): Boolean =
        isSecretsApproval || PhoneSecretAsk.isKeep(action) || PhoneSecretBring.isBring(action)

    /** Whether the card is a merge card by typed action effect. */
    fun isMergeCard(card: PhoneCard): Boolean = card.actions.any { it["effect"]["kind"].text == "merge" }

    /** Index in `others` of the card's "no" button: the first action marked `declines`, else `app-decline`, else a merge card's `not-now`. */
    fun noActionIndex(others: List<JsonElement>, card: PhoneCard): Int? {
        others.indexOfFirst { it["declines"].flag }.takeIf { it >= 0 }?.let { return it }
        others.indexOfFirst { it["id"].text == APP_DECLINE_ID }.takeIf { it >= 0 }?.let { return it }
        if (isMergeCard(card)) others.indexOfFirst { it["id"].text == MERGE_NOT_NOW_ID }.takeIf { it >= 0 }?.let { return it }
        return null
    }

    /**
     * A plan card's Critique (#426): its press starts a critique and leaves the card up for its choice, so it is never a
     * card's answer, never flies the card off and no throw presses it.
     */
    fun isCritique(action: JsonElement): Boolean = PhoneCard.isCritique(action)

    /** Which way a tapped footer button flies a card off the deck; null when the card stays. */
    fun tapDirection(action: JsonElement, card: PhoneCard): PhoneSwipeTapDirection? {
        if (isCritique(action)) return null
        if (action["default"].flag) return PhoneSwipeTapDirection.TowardMain
        val others = footerOrder(card).filter { !it["default"].flag }
        val no = noActionIndex(others, card)
        if (no != null && others[no] == action && !isDanger(action)) return PhoneSwipeTapDirection.TowardOther
        return PhoneSwipeTapDirection.Downward
    }

    /** Orders the card's other footer buttons for the popover menu: danger rows first, then the others in footer order, then the card's no last, nearest the thumb. */
    fun menuRows(others: List<JsonElement>, card: PhoneCard): List<PhoneSwipeMenuRow> {
        val no = noActionIndex(others, card)
        val danger = mutableListOf<PhoneSwipeMenuRow>()
        val middle = mutableListOf<PhoneSwipeMenuRow>()
        val last = mutableListOf<PhoneSwipeMenuRow>()
        others.forEachIndexed { index, action ->
            val red = isDanger(action)
            val row = PhoneSwipeMenuRow(action, red)
            when {
                red -> danger += row
                index == no -> last += row
                else -> middle += row
            }
        }
        return danger + middle + last
    }

    /** Resolves a throw toward `side` on `card` in `state` using typed facts only. */
    fun resolve(card: PhoneCard, side: PhoneSwipeSide, state: PhoneSwipeCardState): PhoneSwipeOutcome {
        // The thread's foot shows the same choices as the face, so a card showing its thread takes a throw too.
        if (card.isPast || card.isPanel || !state.canChange || state.changing) return PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.Unavailable)

        // A live note has no footer actions.
        if (card.actions.isEmpty()) {
            return when (side) {
                PhoneSwipeSide.TowardMain -> {
                    val label = card.value["noteDone"]["label"].text ?: return PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap)
                    if (state.carryHolds) PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.Unavailable) else PhoneSwipeOutcome.PressNote(label)
                }
                PhoneSwipeSide.TowardOther -> PhoneSwipeOutcome.PutAside
            }
        }

        if (!state.revealed || state.carryHolds) return PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.Unavailable)

        // The thread's foot leaves out Save secret and Bring into Secrets: no throw sends a choice no button on the shown side offers.
        val hiddenOnBack = if (state.showsBack) listOfNotNull(PhoneSecretAsk.pass(card), PhoneSecretBring.pass(card)).toSet() else emptySet()
        // A throw only decides: Critique takes a tap, so neither side nor the menu ever offers it.
        val ordered = footerOrder(card).filter { it["id"].text.orEmpty() !in hiddenOnBack && !isCritique(it) }

        return when (side) {
            PhoneSwipeSide.TowardMain -> {
                val main = ordered.firstOrNull { it["default"].flag } ?: return PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap)
                when {
                    isDanger(main) || isSecretAction(main, state.isSecretsApproval) -> PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap)
                    onMac(main, card) -> PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.OnComputer)
                    state.requiredUnanswered -> PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.AnswerFirst)
                    else -> PhoneSwipeOutcome.PressAction(main)
                }
            }
            PhoneSwipeSide.TowardOther -> {
                val others = ordered.filter { !it["default"].flag }
                if (others.isEmpty()) return PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap)
                if (others.size == 1) {
                    val only = others[0]
                    val blocked = isDanger(only) || onMac(only, card) || isSecretAction(only, state.isSecretsApproval)
                    if (!blocked) return PhoneSwipeOutcome.PressAction(only)
                }
                PhoneSwipeOutcome.OpenMenu(menuRows(others, card))
            }
        }
    }
}

/** Identifies a card's exact version so a held choice is dropped if the card changes or closes before it is sent. */
data class PhoneSwipeCardVersion(
    val cardId: String,
    val offerId: String? = null,
    val lifecycleId: String? = null,
    val currentUpdateId: String? = null,
    val body: String = "",
    val actions: List<JsonElement> = emptyList(),
) {
    constructor(card: PhoneCard) : this(card.id, card.offerId, card.lifecycleId, card.currentUpdateId, card.body, card.actions)
}

/**
 * Pure state machine for the 4-second Undo hold on a thrown choice or menu pick (the iPhone's `PhoneSwipeHold`). It
 * enforces INF-9611's Rule 2: a held choice is sent at most once, and never after Undo, after its card changed or closed,
 * or after the phone lost its computer.
 */
class PhoneSwipeHold<Payload> {
    data class Entry<Payload>(val token: Long, val version: PhoneSwipeCardVersion, val label: String, val payload: Payload)

    sealed interface Effect<out Payload> {
        data object None : Effect<Nothing>
        data class Send<Payload>(val entry: Entry<Payload>) : Effect<Payload>
        data class Undone<Payload>(val entry: Entry<Payload>) : Effect<Payload>
        data class Dropped<Payload>(val entry: Entry<Payload>) : Effect<Payload>
    }

    var current: Entry<Payload>? = null
        private set

    /**
     * INF-11143: the cards whose choice went to be sent and that the stack still holds, hidden from the deck until the stack
     * drops them or their send settles, so a sent card never shows again among the cards underneath and is never the card
     * that comes up.
     */
    var leaving: Set<String> = emptySet()
        private set
    private var nextToken = 1L

    /** The cards the deck leaves out: the one held for Undo and the ones leaving. */
    val hidden: Set<String> get() = leaving + listOfNotNull(current?.version?.cardId)

    /** Starts holding a new thrown choice; an earlier choice still held is returned as a send, to go at once. */
    fun hold(version: PhoneSwipeCardVersion, label: String, payload: Payload): Pair<Long, Effect<Payload>> {
        val previous = current
        val token = nextToken++
        current = Entry(token, version, label, payload)
        return token to (previous?.let(::sending) ?: Effect.None)
    }

    /** Cancels the held choice and returns it to the stack; nothing is sent. */
    fun undo(): Effect<Payload> {
        val held = current ?: return Effect.None
        current = null
        return Effect.Undone(held)
    }

    /** Fires when the 4-second hold timer finishes; sends only if `token` still matches the held entry. */
    fun timerFired(token: Long): Effect<Payload> {
        val held = current?.takeIf { it.token == token } ?: return Effect.None
        current = null
        return sending(held)
    }

    /** Flushes the held choice at once (on the next throw, a button tap, opening the menu, leaving the front, or turning the switch off). */
    fun flush(): Effect<Payload> {
        val held = current ?: return Effect.None
        current = null
        return sending(held)
    }

    /** A tapped button's card leaving the deck as its press goes. */
    fun leave(cardId: String) { leaving = leaving + cardId }

    /** A send that finished, was refused or never went: the stack, not the deck, now says whether its card shows. */
    fun settled(cardId: String) { leaving = leaving - cardId }

    /** Reconciles the held choice against the live stack; drops it unsent if the card closed or changed. */
    fun stackChanged(versions: List<PhoneSwipeCardVersion>): Effect<Payload> {
        leaving = leaving.intersect(versions.map { it.cardId }.toSet())
        val held = current ?: return Effect.None
        val live = versions.firstOrNull { it.cardId == held.version.cardId }
        if (live == null || live != held.version) {
            current = null
            return Effect.Dropped(held)
        }
        return Effect.None
    }

    /** Drops the held choice unsent if the phone can no longer send changes to its computer. */
    fun reachChanged(canChange: Boolean): Effect<Payload> {
        val held = current
        if (canChange || held == null) return Effect.None
        current = null
        return Effect.Dropped(held)
    }

    private fun sending(entry: Entry<Payload>): Effect<Payload> {
        leaving = leaving + entry.version.cardId
        return Effect.Send(entry)
    }
}
