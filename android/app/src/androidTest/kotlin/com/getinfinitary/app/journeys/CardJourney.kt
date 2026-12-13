package com.getinfinitary.app.journeys

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.getinfinitary.app.MainActivity
import com.getinfinitary.testhome.TestHome
import org.junit.Before
import org.junit.Rule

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

    protected fun waitFor(what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(WAIT_MS, condition)
        } catch (error: ComposeTimeoutException) {
            throw AssertionError("Waited for $what", error)
        }
    }

    /**
     * Whether words of the body show on the screen. The body's accessibility tree lists every node, on screen or not, and a
     * legend's words also name its group, so any node with those words that shows counts.
     */
    protected fun inView(words: String): Boolean = device.findObjects(By.text(words)).any { node ->
        val bounds = node.visibleBounds
        !bounds.isEmpty && bounds.top >= 0 && bounds.bottom <= device.displayHeight
    }

    /**
     * Waits through Compose's own clock, which the test drives: a step's scroll is a Compose animation, so a wait that does
     * not advance that clock would never see it land.
     */
    protected fun waitInView(words: String, what: String) = waitFor("\"$words\" to come into view after $what") { inView(words) }

    /** One key pressed on a hardware keyboard, through the system's input path to the focused window. */
    protected fun key(code: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
        compose.waitForIdle()
    }

    protected companion object {
        const val WAIT_MS = 20_000L
    }
}
