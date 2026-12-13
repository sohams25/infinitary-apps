package com.getinfinitary.app.journeys

import android.app.Instrumentation
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.getinfinitary.app.MainActivity
import org.junit.Rule

/**
 * What the journeys that run in the sample share: a launched app with no computer joined, which the emulator starts with
 * the app's data cleared, the sample's three cards (docs/android.md, "The sample"), and the waits and hardware keys a
 * journey reads the screen with.
 */
abstract class SampleHomeJourney {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    protected val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()

    /** The sample's cards in the stack's order, by the test tag of the card each one draws. */
    protected val photoCard = "card-sample-photo"
    protected val fridayCard = "card-sample-friday"
    protected val swapCard = "card-sample-swap"

    protected fun openSample() {
        compose.onNodeWithTag("open-sample").performClick()
        waitFor("the sample's photo card") { shows(photoCard) }
    }

    protected fun isFocused() = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Focused, true)

    /**
     * Whether the screen shows a node, on the merged tree a person and a screen reader meet: a card beside the shown one
     * keeps its own nodes under its edge in the unmerged tree, where `exists` would find them.
     */
    protected fun shows(tag: String): Boolean = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    protected fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    protected fun waitFor(what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(WAIT_MS, condition)
        } catch (error: ComposeTimeoutException) {
            throw AssertionError("Waited for $what", error)
        }
    }

    /** One key pressed on a hardware keyboard, through the system's input path to the focused window. */
    protected fun key(code: Int, meta: Int = 0) {
        val now = SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        instrumentation.sendKeySync(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
        compose.waitForIdle()
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
