package com.getinfinitary.app.journeys

import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import com.getinfinitary.app.MainActivity
import com.getinfinitary.testhome.TestHome
import org.junit.Before
import org.junit.Rule
import java.util.regex.Pattern

/**
 * What a card journey shares: the phone joined to a disposable test home (`TestHome`), the compose tree's reads and the
 * accessibility tree's reads of a card's body, which is a web page the compose tree cannot see into.
 */
abstract class CardJourney {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val device: UiDevice = UiDevice.getInstance(instrumentation)

    @Before fun joinTheTestHome() {
        TestHome.require()
        if (exists(hasTestTag("settings-button"))) return
        compose.runOnUiThread {
            compose.activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TestHome.joinLink)).setClass(compose.activity, MainActivity::class.java))
        }
        waitFor("the question to join the test home") { exists(hasTestTag("join-confirm")) }
        compose.onNodeWithTag("join-confirm").performClick()
        waitFor("Home after joining") { exists(hasTestTag("settings-button")) }
    }

    protected fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    protected fun waitFor(what: String, millis: Long = WAIT_MS, condition: () -> Boolean) {
        try {
            compose.waitUntil(millis, condition)
        } catch (error: ComposeTimeoutException) {
            throw AssertionError("Waited for $what", error)
        }
    }

    /**
     * Whether words of the body show in the front card's room. The body's accessibility tree lists every node, on screen or
     * not, and a legend's words also name its group, so any node with those words inside the room counts. The room is the
     * card's own scroller: the body's view is as tall as its page, so a node the scroller hides under the tabs or the message
     * box still lies inside the view and the screen.
     */
    protected fun inView(words: Pattern): Boolean = shown(words) != null

    protected fun inView(words: String): Boolean = inView(Pattern.compile(Pattern.quote(words)))

    /** The first body node with these words inside the front card's room. */
    protected fun shown(words: Pattern): UiObject2? = shownAll(words).firstOrNull()

    /** Every body node with these words inside the front card's room, top first. */
    protected fun shownAll(words: Pattern): List<UiObject2> {
        val room = cardRoom() ?: return emptyList()
        // A web page names a control by its text or its description, whichever its markup gave.
        return (device.findObjects(By.text(words)) + device.findObjects(By.desc(words)))
            .filter { node -> node.visibleBounds.let { !it.isEmpty && room.contains(it) } }.sortedBy { it.visibleBounds.top }
    }

    /** One finger's drag up the front card's room, which moves the card's content up by about a third of the room. */
    protected fun scrollCardDown() {
        val room = cardRoom() ?: throw AssertionError("No card scroller on screen")
        device.swipe(room.centerX(), room.bottom - room.height() / 6, room.centerX(), room.top + room.height() / 2, SWIPE_STEPS)
        compose.waitForIdle()
    }

    /** The scroller of the card in front, on the screen: the card whose scroller shows the most of itself. */
    private fun cardRoom(): Rect? = compose.onAllNodes(CARD_SCROLLER, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
        val at = node.positionOnScreen
        Rect(at.x.toInt(), at.y.toInt(), (at.x + node.size.width).toInt(), (at.y + node.size.height).toInt())
    }.filter { it.intersect(0, 0, device.displayWidth, device.displayHeight) }.maxByOrNull { it.width() * it.height() }

    /**
     * Waits through Compose's own clock, which the test drives: a step's scroll is a Compose animation, so a wait that does
     * not advance that clock would never see it land, and a tap the system sends mid-scroll lands where the words were.
     */
    protected fun waitInView(words: String, what: String) {
        try {
            compose.waitUntil(WAIT_MS) { inView(words) }
        } catch (error: ComposeTimeoutException) {
            // Where the words were against the room says whether the step missed or the words were only hidden.
            val at = device.findObjects(By.text(words)).map { it.visibleBounds.toShortString() }
            throw AssertionError("Waited for \"$words\" to come into view after $what; the room was ${cardRoom()?.toShortString()} and the words at $at", error)
        }
        compose.waitForIdle()
    }

    /** Brings the card with this title to the front through the count's menu, which lists every card by its title. */
    protected fun showCard(title: String) {
        if (exists(hasTestTag("card-title") and hasText(title))) return
        compose.onNodeWithTag("card-count").performClick()
        compose.onNode(MENU_ENTRY and hasText(title), useUnmergedTree = false).performClick()
        waitFor("the card \"$title\" to show") { exists(hasTestTag("card-title") and hasText(title)) }
        compose.waitForIdle()
    }

    /** Waits for a body node of these words in the front card's room, then taps it once the card's scroll has settled. */
    protected fun tapBody(words: String, what: String = words) {
        waitInView(words, what)
        shown(Pattern.compile(Pattern.quote(words)))!!.click()
        compose.waitForIdle()
    }

    /** Scrolls the card to bring body words into its room, then waits for them; a body is taller than the room. */
    protected fun scrollToBody(words: String) {
        repeat(MAX_SCROLLS) {
            if (inView(words)) return
            scrollCardDown()
        }
        waitInView(words, "scrolling to it")
    }

    /** One key pressed on a hardware keyboard, through the system's input path to the focused window. */
    protected fun key(code: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
        compose.waitForIdle()
    }

    protected companion object {
        const val WAIT_MS = 20_000L
        const val MAX_SCROLLS = 8
        const val SWIPE_STEPS = 20
        /** A row of the count's menu, one per card, tagged with the card's id. */
        val MENU_ENTRY = SemanticsMatcher("a row of the card menu") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("card-menu-") == true }
        private val CARD_SCROLLER = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasTestTag("card-body"))
    }
}
