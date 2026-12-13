package com.getinfinitary.app

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardRing
import com.getinfinitary.kit.PhoneCardRowGlide
import com.getinfinitary.kit.PhoneCardRowMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/** The gap between two cards in the row, in dp, which leaves a neighbour's edge showing in the stage's side margin. */
internal val CARD_GAP = PhoneTheme.space2.value.toDouble()

/**
 * Where the row of cards stands while a finger or a page turn moves it (the iPhone's `PhoneCardRow`). The cards read it
 * in their draw step only, so a finger's every move redraws them and recomposes nothing. Distances are dp.
 */
internal class CardRowState {
    /** How far the row has moved sideways from the shown card's place. */
    var offset by mutableDoubleStateOf(0.0)
    var lean by mutableDoubleStateOf(0.0)
    /** Under Reduce Motion: how far the shown card has dimmed, the side the finger heads to, and that side's chevron. */
    var dim by mutableDoubleStateOf(0.0)
    var heading by mutableIntStateOf(1)
    var hint by mutableDoubleStateOf(0.0)
    /** The row fading in under Reduce Motion after a page turn. */
    var fade by mutableDoubleStateOf(1.0)
    /** The shown card's width, which is also one step of the row less the gap. */
    var width by mutableDoubleStateOf(0.0)
    /** The shown card's height in pixels, which the plain edges beside it take while the row is still. */
    var height by mutableIntStateOf(0)
    /** The card the finger took hold of, which leans by the whole angle until the row rests; every other card by its share. */
    var grabbed by mutableStateOf<String?>(null)

    fun settle() { offset = 0.0; lean = 0.0; dim = 0.0; hint = 0.0; fade = 1.0 }
}

/**
 * Home's row of cards and how it moves: a swipe, a chevron or a key turns the page and the row glides there, going round
 * past either end (the iPhone's `PhoneCards`, INF-3110, INF-3460 and INF-4541). The count moves the moment a finger lifts
 * or a chevron is pressed and the row catches up, so `base` is the card the row is still built around while it glides.
 */
internal class CardRowModel(
    private val scope: CoroutineScope,
    private val stack: () -> List<PhoneCard>,
    private val selected: () -> String?,
    private val select: (String) -> Unit,
    private val reduceMotion: () -> Boolean,
) {
    val row = CardRowState()
    /** The card the row is built around while it glides on to the card the count already names, `target`. */
    private var base by mutableStateOf<String?>(null)
    private var target: String? = null
    /** The way the glide from `base` heads, so a turn round the ring counts one card, not the whole row. */
    private var baseHeading = 1
    /** With two cards the row's other card sits on one side only: 1 after the shown card, -1 before it; null leaves it in the stack's. */
    private var ringSide by mutableStateOf<Int?>(null)
    /** The cards built as real panes beside the shown one while the row moves; at rest they are plain edges. */
    var built by mutableStateOf(emptySet<String>())
        private set
    var moving by mutableStateOf(false)
        private set
    /** The card a swipe started on; a swipe whose card left the stack meanwhile lets go without paging. */
    private var swipedFrom: String? = null
    private var job: Job? = null

    private val cards get() = stack()
    val index: Int get() = cards.indexOfFirst { it.id == selected() }.coerceAtLeast(0)
    val shown: PhoneCard? get() = cards.getOrNull(index)
    private val rowIndex: Int get() = base?.let { id -> cards.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: index
    val slots: List<PhoneCardRing.Slot> get() = PhoneCardRing.slots(rowIndex, cards.size, ringSide)
    private val step get() = row.width + CARD_GAP
    private val room get() = cards.size > 1

    /** Shows a card with the row still, as a pick from the count's menu, "N new" or a Tasks row does; a glide or swipe under way stops. */
    fun show(id: String) {
        select(id)
        if (!moving) return
        job?.cancel(); swipedFrom = null
        stopped(); row.settle()
    }

    /** A finger takes the row, where the count already points. */
    fun began() {
        job?.cancel(); rebase()
        swipedFrom = shown?.id; buildBeside(); row.settle(); row.grabbed = shown?.id
        moving = true
    }

    fun swiped(drag: Double) {
        if (swipedFrom != shown?.id || row.width <= 0) return
        val moved = PhoneCardRowMotion.travel(drag, room)
        // With two cards the other one moves to the side the finger brings it in from.
        if (cards.size == 2 && moved != 0.0) ringSide = if (moved < 0) 1 else -1
        if (reduceMotion()) {
            val progress = PhoneCardRowMotion.progress(moved, row.width)
            row.dim = PhoneCardRowMotion.dim(progress)
            row.heading = if (moved < 0) 1 else -1
            row.hint = PhoneCardRowMotion.hint(progress, room)
        } else {
            row.offset = moved
            row.lean = PhoneCardRowMotion.lean(moved, row.width)
        }
    }

    /** A drag past the slide-on point, or a flick, slides to the next card and changes the count at once; anything less glides back. */
    fun released(drag: Double, speed: Double?) {
        val moved = PhoneCardRowMotion.travel(drag, room)
        val release = PhoneCardRowMotion.release(moved, speed, row.width, room, kept = swipedFrom == shown?.id)
        swipedFrom = null
        when {
            release is PhoneCardRowMotion.Release.Turn -> turn(release.toward, speed)
            reduceMotion() -> job = scope.launch { settleWithFade() }
            else -> glide(0.0, speed)
        }
    }

    /**
     * Changes the card the count names now, and moves the row there from where it stands: the rest of a swipe's slide at
     * the finger's speed, a chevron's whole slide, or under Reduce Motion a fade into the new row.
     */
    fun turn(delta: Int, speed: Double? = null) {
        val cards = cards
        if (cards.size < 2) return
        val next = cards[PhoneCardRing.index(index + delta, cards.size)].id
        val heading = if (delta > 0) 1 else -1
        // A turn while the row still glides takes it on from where it stands.
        job?.cancel(); rebase()
        moving = true
        if (cards.size == 2) ringSide = heading
        buildBeside()
        if (reduceMotion()) {
            // The card it left sits on the side it came from.
            if (cards.size == 2) ringSide = -heading
            select(next)
            row.settle(); row.fade = 0.0
            job = scope.launch { fadeIn(); stopped() }
            return
        }
        base = shown?.id; target = next; baseHeading = heading; select(next)
        glide(-delta * step, speed)
    }

    /**
     * The stack changed: a swipe on a card that left lets go, and a glide stops where the count points, since a card that
     * came or went between the glide's two cards changes how many cards apart they stand.
     */
    fun restacked(ids: List<String>) {
        val gone = swipedFrom?.takeIf { it !in ids }
        if (gone == null && base == null) return
        swipedFrom = null; base = null
        job?.cancel()
        job = scope.launch { settleWithFade() }
    }

    private fun buildBeside() {
        built = PhoneCardRing.slots(index, cards.size, ringSide).map { cards[it.place].id }.toSet()
    }

    /** The row is built again around the card the count names, every card staying where it stands on the screen. */
    private fun rebase() {
        val from = base ?: return
        base = null
        // A card the stack's rule picked meanwhile is not where the glide was heading: the row stands still around it.
        if (selected() != target) { row.offset = 0.0; return }
        val steps = PhoneCardRing.steps(cards.indexOfFirst { it.id == from }.coerceAtLeast(0), index, cards.size, baseHeading)
        // With two cards the one the glide left sits on the side it came from.
        if (cards.size == 2 && steps != 0) ringSide = -baseHeading
        row.offset += steps * step
    }

    /** The row glides to `aim` on the release spring from where it stands, at the finger's speed, frame by frame. */
    private fun glide(aim: Double, speed: Double?) {
        val glide = PhoneCardRowGlide(row.offset, aim, speed ?: 0.0, row.lean, PhoneTheme.pageMillis / 1000.0)
        job?.cancel()
        job = scope.launch {
            var elapsed = 0.0
            var last = 0L
            do {
                val now = withFrameNanos { it }
                // The glide's clock counts drawn frames: a late frame slows the glide for that frame and never makes it jump.
                elapsed += if (last == 0L) FIRST_FRAME else min((now - last) / 1e9, LONGEST_FRAME)
                last = now
                val done = glide.done(elapsed)
                row.offset = if (done) aim else glide.place(elapsed)
                row.lean = if (done) 0.0 else glide.leaning(elapsed)
            } while (!done)
            stopped()
        }
    }

    private suspend fun fadeIn() {
        withFrameNanos { }
        val from = row.fade.toFloat()
        animate(from, 1f, animationSpec = tween(PhoneTheme.fadeMillis)) { value, _ -> row.fade = value.toDouble() }
    }

    /** Glides nothing: the row, its lean and Reduce Motion's dim and hint fade back to rest over the fade time. */
    private suspend fun settleWithFade() {
        val (offset, lean, dim, hint) = listOf(row.offset, row.lean, row.dim, row.hint)
        animate(1f, 0f, animationSpec = tween(PhoneTheme.fadeMillis)) { share, _ ->
            val value = share.toDouble()
            row.offset = offset * value; row.lean = lean * value; row.dim = dim * value; row.hint = hint * value
        }
        row.settle()
        stopped()
    }

    /** The row came to rest: it is built again around the shown card and the cards beside it are plain edges again, unless a finger moves it. */
    private fun stopped() {
        rebase()
        moving = false
        row.grabbed = null
        if (swipedFrom == null) built = emptySet()
    }

    private companion object {
        const val FIRST_FRAME = 1.0 / 60
        const val LONGEST_FRAME = 1.0 / 30
    }
}
