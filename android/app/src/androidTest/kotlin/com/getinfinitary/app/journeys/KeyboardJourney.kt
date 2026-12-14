package com.getinfinitary.app.journeys

import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import kotlin.math.abs

/**
 * What the card keyboard journeys share (docs/android.md, "Typing in a card"; the iPhone's `PhoneJourney+Keyboard*`):
 * where a card's parts and the keyboard sit in the window, and the rules a typing card keeps.
 */
abstract class KeyboardJourney : CardJourney() {
    /** Shows a fixture's card alone, as the iPhone's journeys do after `empty-cards`, and answers its title. */
    protected fun showOnly(card: String): String {
        TestHome.post("empty-cards")
        val title = JSONObject(TestHome.post(card)).getString("title")
        waitFor("the card \"$title\"") { exists(hasTestTag("card-title") and hasText(title)) }
        return title
    }

    /** The face of the card titled `title`, tagged with the card's id, which the computer gives it. */
    protected fun face(title: String): String {
        val parts = setOf("card-row", "card-shown-frame", "card-scroll")
        return compose.onAllNodes(hasAnyDescendant(hasTestTag("card-title") and hasText(title)), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
            .last { it.startsWith("card-") && it !in parts }
    }

    /** A node by tag; a journey with two cards on the stage scopes the tags a card's neighbour draws too. */
    protected open fun node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag, useUnmergedTree = true)

    /** Whether a node takes room in the window: the message box stays composed but unplaced while a card types, and an unplaced node keeps its measured size. */
    protected fun shows(tag: String): Boolean =
        exists(hasTestTag(tag) and SemanticsMatcher("takes room") { it.layoutInfo.isPlaced && it.boundsInWindow.height > 0f })

    /** A node's place in the window, in pixels. */
    protected fun place(tag: String): Rect {
        val bounds = node(tag).fetchSemanticsNode().boundsInWindow
        return Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
    }

    protected val density get() = compose.activity.resources.displayMetrics.density

    /** The keyboard's top in the window, or the window's foot while none is up. */
    protected fun keyboardTop(): Int {
        val view = compose.activity.window.decorView
        return view.height - (view.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0)
    }

    protected fun keyboardUp(): Boolean = compose.activity.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    /**
     * The keyboard's slides. The window reports the keyboard up or down as its slide starts, while Home's room follows the
     * slide frame by frame outside Compose's clock, so a reading taken then sees Home half moved; the journey reads only
     * once the slide has ended.
     */
    private val slides = object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        val running = AtomicInteger()
        val ended = AtomicInteger()

        override fun onPrepare(animation: WindowInsetsAnimation) {
            if ((animation.typeMask and WindowInsets.Type.ime()) != 0) running.incrementAndGet()
        }

        override fun onProgress(insets: WindowInsets, animations: List<WindowInsetsAnimation>) = insets

        override fun onEnd(animation: WindowInsetsAnimation) {
            if ((animation.typeMask and WindowInsets.Type.ime()) == 0) return
            running.decrementAndGet()
            ended.incrementAndGet()
        }
    }

    // The content view holds Home's compose view and no callback of its own; the slides pass on to Home's.
    private fun content(): View = compose.activity.findViewById(android.R.id.content)

    @Before fun watchSlides() = compose.runOnUiThread { content().setWindowInsetsAnimationCallback(slides) }

    @After fun stopWatching() = compose.runOnUiThread { content().setWindowInsetsAnimationCallback(null) }

    /** Does what raises or puts away the keyboard, and waits until its slide has ended and Home has settled. */
    protected fun keyboard(up: Boolean, situation: String = "a text box", action: () -> Unit) {
        val before = slides.ended.get()
        action()
        waitFor("$situation: the keyboard to ${if (up) "come up" else "go down"}") {
            keyboardUp() == up && slides.ended.get() > before && slides.running.get() == 0
        }
        compose.waitForIdle()
    }

    /** Taps a text box as a person does, with the card scrolled so that it shows, and waits for the keyboard. */
    protected fun focus(tag: String) {
        runCatching { node(tag).performScrollTo() }
        keyboard(up = true) { node(tag).performClick() }
    }

    protected fun closeKeyboard() = keyboard(up = false) { device.pressBack() }

    /** Whether the card's choices stand at its foot, outside its scroller, which the quarter rule decides and typing never changes. */
    protected fun pinned(choice: String): Boolean = !exists(hasTestTag(choice) and hasAnyAncestor(hasTestTag("card-scroll")))

    /** Whether the card runs past its scroller, so that it fills the room it is given. */
    private fun scrolls(): Boolean =
        node("card-scroll").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0f

    /**
     * INF-2568, INF-3468: while a box in the card types, the card stays above the keyboard, the box lies wholly inside
     * the card, and where the card's room holds a box in the body and 16 dp under it, the box keeps that margin; the
     * reply (`inFoot`) stands at the card's foot instead. A card that runs past its scroller grows down to 8 dp above the
     * keyboard.
     */
    protected fun assertTyping(situation: String, card: String, box: Rect, inFoot: Boolean) {
        val face = place(card)
        val keys = keyboardTop()
        val reading = "$situation: box $box, card $face, keyboard top $keys"
        assertTrue("$reading, the card runs under the keyboard", face.bottom <= keys + 1)
        if (scrolls()) assertTrue("$reading, the card stops short of 8 dp above the keyboard", abs(keys - 8 * density - face.bottom) <= 2)
        assertTrue("$reading, the box's top is above the card's top", box.top >= face.top - 1)
        assertTrue("$reading, the box's foot is below the card's foot", box.bottom <= face.bottom + 1)
        val margin = (16 * density).toInt()
        if (!inFoot && box.height() + margin <= face.height())
            assertTrue("$reading, the box's foot is under the 16 dp margin", box.bottom <= face.bottom - margin + 1)
    }

    /** The captain's report from the phone: the reply always sits whole inside the card, however long its body runs. */
    protected fun assertReplyWhole(situation: String, card: String) {
        val face = place(card)
        val reply = place("card-reply")
        assertTrue("$situation: reply $reply runs past the card $face", reply.top >= face.top - 1 && reply.bottom <= face.bottom + 1)
    }

    /** INF-3468: while a card's box types the pager, the last turn and the message box step aside, and come back after. */
    protected fun assertSteppedAside(aside: Boolean, situation: String, pager: Boolean) {
        assertEquals("$situation: the message box", !aside, shows("message-box"))
        assertFalse("$situation: the last turn", aside && shows("last-turn"))
        if (pager) assertEquals("$situation: the pager", !aside, exists(hasTestTag("card-pager")))
    }
}
