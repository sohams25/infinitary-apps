package com.getinfinitary.app.journeys

import android.Manifest
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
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
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import com.getinfinitary.app.MainActivity
import com.getinfinitary.testhome.TestHome
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import java.util.regex.Pattern

/**
 * What a card journey shares: the phone joined to a disposable test home (`TestHome`), the compose tree's reads and the
 * accessibility tree's reads of a card's body, which is a web page the compose tree cannot see into.
 */
abstract class CardJourney {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    /** A failed journey leaves the screen and the accessibility tree where it stopped, which a failure's words alone do not show. */
    @get:Rule val leaveTheScreenOnFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description?) {
            val folder = instrumentation.targetContext.getExternalFilesDir(null) ?: return
            val name = description?.methodName ?: "journey"
            runCatching { device.takeScreenshot(File(folder, "$name.png")) }
            runCatching { device.dumpWindowHierarchy(File(folder, "$name.xml")) }
        }
    }

    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val device: UiDevice = UiDevice.getInstance(instrumentation)

    @Before fun joinTheTestHome() {
        TestHome.require()
        // The first join asks Android for notifications once; its system dialog would hold the window until the journey gave up.
        if (Build.VERSION.SDK_INT >= 33)
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS)
        if (exists(hasTestTag("settings-button"))) return
        compose.runOnUiThread {
            compose.activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TestHome.joinLink)).setClass(compose.activity, MainActivity::class.java))
        }
        waitFor("the question to join the test home") { exists(hasTestTag("join-confirm")) }
        compose.onNodeWithTag("join-confirm").performClick()
        waitFor("Home after joining") { exists(hasTestTag("settings-button")) }
    }

    /** Whether a node matches; false while the activity is being recreated, when no compose hierarchy is attached. */
    protected fun exists(matcher: SemanticsMatcher): Boolean = try {
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    } catch (_: IllegalStateException) {
        false
    }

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
            .filter { node -> boundsOf(node)?.let { !it.isEmpty && room.contains(it) } == true }.sortedBy { it.visibleBounds.top }
    }

    /** Whether the change notice says these words: the notice's tag sits on its box and the words on the text inside it. */
    protected fun noticeSays(words: String): Boolean = exists(hasTestTag("change-notice") and hasAnyDescendant(hasText(words)))

    /** A node's bounds, or none when the page redrew it away between the search and the read. */
    private fun boundsOf(node: UiObject2): Rect? = try { node.visibleBounds } catch (_: StaleObjectException) { null }

    /** One finger's drag down the front card's room, which moves the card's content down by about a third of the room. */
    protected fun scrollCardUp() {
        val room = cardRoom() ?: throw AssertionError("No card scroller on screen")
        device.swipe(room.centerX(), room.top + room.height() / 6, room.centerX(), room.bottom - room.height() / 2, SWIPE_STEPS)
        compose.waitForIdle()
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
        // Home draws while the joined computer's cards are still arriving, so the count may not be there yet.
        waitFor("the cards to arrive") { frontTitled(title) || exists(hasTestTag("card-count")) }
        if (frontTitled(title)) return
        compose.onNodeWithTag("card-count", useUnmergedTree = true).performClick()
        compose.onNode(MENU_ENTRY and hasText(title), useUnmergedTree = false).performClick()
        waitFor("the card \"$title\" to show") { frontTitled(title) }
        compose.waitForIdle()
    }

    /** Whether the card with this title is the one in front: the cards beside it are drawn too, a page's width off the screen. */
    private fun frontTitled(title: String): Boolean =
        compose.onAllNodes(hasTestTag("card-title") and hasText(title), useUnmergedTree = true).fetchSemanticsNodes()
            .any { it.positionOnScreen.x.toInt() in 0 until device.displayWidth }

    /** Waits for a body node of these words in the front card's room, then taps it once the card's scroll has settled. */
    protected fun tapBody(words: String, what: String = words) {
        waitInView(words, what)
        shown(Pattern.compile(Pattern.quote(words)))!!.click()
        compose.waitForIdle()
    }

    /** Scrolls the card, down and then back up, to bring body words into its room, then waits for them; a body is taller than the room. */
    protected fun scrollToBody(words: String) {
        // A body that is still being drawn has no scroller to move yet.
        waitFor("the card's body to draw") { cardRoom() != null }
        repeat(MAX_SCROLLS) {
            if (inView(words)) return
            scrollCardDown()
        }
        repeat(2 * MAX_SCROLLS) {
            if (inView(words)) return
            scrollCardUp()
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
