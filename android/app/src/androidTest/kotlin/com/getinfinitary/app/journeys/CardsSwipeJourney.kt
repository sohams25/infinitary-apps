package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.getinfinitary.app.PhoneAppearance
import com.getinfinitary.app.PreferencesSaved
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cards-swipe part (docs/android.md, "Swipe to decide"; the iPhone's `testCardsSwipeToDecide`): INF-9611's Swipe to
 * decide. Intent: Settings, Appearance shows the switch off by default (the row still pages and answers nothing while it is
 * off) and keeps it on this phone; with it on Home draws a deck, a throw right presses the main choice with the 4-second
 * Undo, a throw left presses one non-danger other button or opens the popover menu for two or more other buttons or a red
 * one, a tap elsewhere closes the menu without sending, a choice on the computer and an unanswered required question resist
 * without sending, and a note thrown left is put aside; INF-11143, the card that comes up after a throw is the card drawn
 * under it, going round past the last, and a card changed on the computer during the hold comes back with a not-sent line
 * and sends nothing; #426, a plan card's Critique answers nothing; with the keyboard up a sideways drag leaves the card where it is, a lone card's throw left still opens its menu and a throw under Reduce Motion still decides. Data: the test home's swipe fixtures
 * (`tests/helpers/phoneSwipeFixture.ts`), real cards written by the computer. Completion: each throw shows its Undo or its
 * resistance and the computer's own record (`swipe-decide-state`) holds exactly the actions sent. The iPhone's Command-Z and
 * its touch trace have the same Android forms, Ctrl+Z and a swipe through the system's input.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardsSwipeJourney : JoinedJourney() {
    @Test
    fun testCardsSwipeToDecide() {
        joinByLink(JourneyHome.link())
        val fixture = JourneyHome.call("swipe-decide-fixture")
        val direct = fixture.getString("direct")
        val menu = fixture.getString("menu")
        val red = fixture.getString("red")
        val onMac = fixture.getString("onMac")
        val question = fixture.getString("question")
        val note = fixture.getString("note")

        // 1. With the switch off the ring still pages and a swipe answers nothing.
        showCard(direct)
        waitForBody()
        throwCard(right = false)
        waitFor("the ring to page to another card") { !shows(heading(direct)) }
        assertEquals("Switch off: a swipe answers no card", emptyMap<String, String>(), state().pastActions)
        showCard(direct)
        waitForBody()

        // 2. Settings, Appearance: the switch starts off, the keyboard turns it, and it stays on this phone.
        tap("settings-button")
        tap("settings-appearance")
        waitFor("the switch to show") { exists(hasTestTag("phone-swipe-to-decide")) }
        compose.onNodeWithTag("phone-swipe-to-decide", useUnmergedTree = true).assertIsOff()
        picture("swipe-settings-off")
        // The row sits below the fold of Appearance on a small screen: a tap at its centre would land outside the window.
        compose.onNodeWithTag("phone-swipe-to-decide", useUnmergedTree = true).performScrollTo().performClick()
        waitFor("the switch to turn on") { runCatching { compose.onNodeWithTag("phone-swipe-to-decide", useUnmergedTree = true).assertIsOn(); true }.getOrDefault(false) }
        picture("swipe-settings-on")
        assertTrue("The switch is saved on this phone", PhoneAppearance(PreferencesSaved(InstrumentationRegistry.getInstrumentation().targetContext)).swipeToDecide.value)
        back()
        back()
        waitFor("Home to show") { shows("card-deck") }

        // 3. The deck: two edges peek above the shown card; a throw right shows the Undo capsule, Undo returns the card and
        //    nothing is sent, not even after the hold's length.
        showCard(direct)
        waitForBody()
        assertEquals("The deck draws two edges beside the shown card", 2, count("card-edge"))
        picture("swipe-deck")
        throwCard(right = true)
        waitFor("the Undo capsule") { shows("swipe-undo") }
        // Ctrl+Z undoes a held choice as the capsule's tap does.
        device.pressKeyCode(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
        waitFor("Ctrl+Z to return the card") { shows(heading(direct)) && !shows("swipe-undo") }
        waitForBody()
        throwCard(right = true)
        waitFor("the Undo capsule again") { shows("swipe-undo") }
        compose.onNodeWithTag("swipe-undo").performClick()
        waitFor("the card to come back") { shows(heading(direct)) }
        Thread.sleep(4_500)
        val afterUndo = state()
        assertTrue("An undone card stays open on the computer", "swipe-direct" in afterUndo.openIds)
        assertNull("Undo sends nothing, even after the hold", afterUndo.pastActions["swipe-direct"])

        // 4. A throw left on `direct` presses its one other button, Not now, once the hold ends.
        waitForBody()
        throwCard(right = false)
        waitFor("the Undo capsule after a throw left") { shows("swipe-undo") }

        // 5. The multi-button card: a throw left opens the menu, the card's no sits lowest, a tap elsewhere closes it with
        //    nothing sent, and a pick after the wake delay holds with Undo.
        showCard(menu)
        waitForBody()
        throwCard(right = false)
        waitFor("the popover menu") { shows("swipe-menu-row-defer") }
        assertFalse("The Undo capsule is absent once the menu opens", shows("swipe-undo"))
        waitForAction("swipe-direct", "not-now")
        val deferTop = top("swipe-menu-row-defer")
        assertTrue("The card's no sits lowest, nearest the thumb", deferTop < top("swipe-menu-row-abandon"))
        picture("swipe-menu-open")
        tapAway()
        waitFor("the menu to close") { !shows("swipe-menu-row-defer") }
        waitFor("the card to stay on Home") { shows(heading(menu)) }
        assertNull("Dismissing the menu sends nothing", state().pastActions["swipe-menu"])
        throwCard(right = false)
        waitFor("the menu again") { shows("swipe-menu-row-defer") }
        Thread.sleep(400)
        compose.onNodeWithTag("swipe-menu-row-defer").performClick()
        waitFor("Undo after a menu pick") { shows("swipe-undo") }
        picture("swipe-undo-capsule")
        waitForAction("swipe-menu", "defer")

        // 6. A red-only other button opens a one-row red menu, never pressing directly.
        showCard(red)
        waitForBody()
        throwCard(right = false)
        waitFor("the red menu") { shows("swipe-menu-row-discard") }
        picture("swipe-menu-red")
        tapAway()
        waitFor("the red menu to close") { !shows("swipe-menu-row-discard") }
        assertNull("A red throw alone and its dismissed menu send nothing", state().pastActions["swipe-red"])

        // 7. A main button handled on the computer resists and sends nothing.
        showCard(onMac)
        waitForBody()
        throwCard(right = true)
        Thread.sleep(500)
        assertFalse("A throw to a choice on the computer never holds", shows("swipe-undo"))
        assertTrue("The card stays on Home", shows(heading(onMac)))
        assertNull("The resisted throw sends nothing", state().pastActions["swipe-onmac"])

        // 8. An unanswered required question resists; answering it lets the throw press the choice.
        showCard(question)
        waitForBody()
        throwCard(right = true)
        Thread.sleep(500)
        assertFalse("An unanswered required question never holds", shows("swipe-undo"))
        assertTrue("The card stays on Home", shows(heading(question)))
        picture("swipe-guard-resisted")
        assertNull("The resisted throw sends nothing", state().pastActions["swipe-question"])
        val option = device.wait(androidx.test.uiautomator.Until.findObject(By.text("Every 15 minutes")), WAIT_MS)
        assertTrue("The card's option is on screen", option != null)
        option.click()
        waitFor("the answered default to be ready") { runCatching { throwCard(right = true); waitFor("Undo", 3_000) { shows("swipe-undo") }; true }.getOrDefault(false) }
        waitForAction("swipe-question", "apply-interval")

        // 9. A note thrown left is put aside, with Undo, and the computer records it minimized.
        showCard(note)
        waitForBody()
        throwCard(right = false)
        waitFor("Undo for the note") { shows("swipe-undo") }
        waitFor("the computer to record the note minimized") { "swipe-note" in state().minimizedIds }

        deckOrder()
        heldDeck()
        planCritique()
        loneMenu()
        reduceMotion()
    }

    /**
     * INF-11143, the captain: "after i actually release the first card, it's not the previously revealed card that shows up
     * underneath". The card that comes up after a throw is the card drawn under it, going round, never an unread card
     * elsewhere, and nothing changes it when a hold ends.
     */
    private fun deckOrder() {
        // The note's hold ends first, so its send never meets the new cards.
        Thread.sleep(4_500)
        val fixture = JourneyHome.call("swipe-deck-order-fixture")
        val first = fixture.getString("first")
        val diagram = fixture.getString("diagram")
        val third = fixture.getString("third")
        val fourth = fixture.getString("fourth")
        val last = fixture.getString("last")

        // 10. The diagram card, earlier in the stack, is still unread: throwing the third brings up the fourth, the card
        //     drawn under it, and the hold's end changes nothing.
        showCard(third)
        waitForBody()
        throwCard(right = true)
        waitFor("Undo for the third card") { shows("swipe-undo") }
        waitFor("the fourth card to come up") { shows(heading(fourth)) }
        assertFalse("An unread card elsewhere waits for N new", shows(heading(diagram)))
        Thread.sleep(4_500)
        assertTrue("The hold's end leaves the shown card", shows(heading(fourth)))
        waitForAction("order-third", "book")

        // 11. With every card read, throwing the last brings up the first, going round; a second throw within the hold
        //     brings up the diagram card, the card drawn under the first.
        showCard(first); waitForBody()
        showCard(diagram); waitForBody()
        showCard(last); waitForBody()
        throwCard(right = true)
        waitFor("Undo for the last card") { shows("swipe-undo") }
        waitFor("the first card to come up") { shows(heading(first)) }
        throwCard(right = true)
        waitFor("the diagram card, drawn under the first") { shows(heading(diagram)) }
        assertFalse("The card sent first never comes back on top", shows(heading(last)))
        waitForAction("order-last", "sign")
        waitForAction("order-first", "log")
        assertNull("The diagram card stays unanswered", state().pastActions["order-diagram"])

        // 13. A tapped choice flies its card off the deck, the card drawn under it comes up, and its press goes once.
        compose.onNodeWithTag("card-action-confirm-plan").performClick()
        waitFor("the fourth card to come up after a tap") { shows(heading(fourth)) }
        assertFalse("A tapped choice takes its card off the deck", shows(heading(diagram)))
        waitForAction("order-diagram", "confirm-plan")
        assertNull("The card that came up stays unanswered", state().pastActions["order-fourth"])
    }

    /**
     * INF-11143's two moments while the deck is held: a card arriving while a throw's menu is parked leaves the card drawn
     * underneath to come up, and a card changed on the computer during the hold comes back with words saying why and sends
     * nothing.
     */
    private fun heldDeck() {
        val fixture = JourneyHome.call("swipe-held-deck-fixture")
        val first = fixture.getString("first")
        val middle = fixture.getString("middle")
        val menuCard = fixture.getString("menu")
        val arrival = fixture.getString("arrival")

        // 14. A left throw parks the last card with its menu, the first card drawn under it; a card arrives meanwhile, and
        //     picking a row brings up the first card, never the arrival.
        showCard(first); waitForBody()
        showCard(menuCard); waitForBody()
        throwCard(right = false)
        waitFor("the popover menu") { shows("swipe-menu-row-defer") }
        JourneyHome.call("swipe-held-arrival")
        waitFor("the arrival to reach the phone") { runCatching { compose.onNodeWithTag("card-count").assert(hasText(" 4", substring = true)); true }.getOrDefault(false) }
        assertTrue("A card arriving leaves the parked menu open", shows("swipe-menu-row-defer"))
        assertTrue("A card arriving leaves the parked card shown", shows(heading(menuCard)))
        assertFalse("A card arriving never comes up over the parked card", shows(heading(arrival)))
        Thread.sleep(400)
        compose.onNodeWithTag("swipe-menu-row-defer").performClick()
        waitFor("Undo after the pick") { shows("swipe-undo") }
        waitFor("the first card to come up") { shows(heading(first)) }
        assertFalse("The arrival waits for N new", shows(heading(arrival)))
        waitForAction("held-menu", "defer")
        assertTrue("The hold's end leaves the shown card", shows(heading(first)))
        assertFalse("The hold's end never brings up the arrival", shows(heading(arrival)))

        // 15. The first card, thrown and held, changes on the computer within the hold: it comes back on top, the pager says
        //     why and nothing is sent, even after the hold's length.
        waitForBody()
        throwCard(right = true)
        waitFor("Undo after the throw") { shows("swipe-undo") }
        waitFor("the card under the first to come up") { shows(heading(middle)) }
        JourneyHome.call("swipe-held-change")
        waitFor("the not-sent line") { shows("swipe-not-sent") }
        compose.onNodeWithTag("swipe-not-sent").assert(hasText("Not sent: the card changed"))
        assertFalse("A dropped hold takes its Undo away", shows("swipe-undo"))
        waitFor("the changed card to come back") { shows(heading(first)) }
        picture("swipe-not-sent-changed")
        Thread.sleep(4_500)
        assertTrue("The card that came back stays shown", shows(heading(first)))
        val after = state()
        assertNull("A held card that changed sends nothing", after.pastActions["held-first"])
        assertTrue("A held card that changed stays open on the computer", "held-first" in after.openIds)
    }

    /** #426, "Critique on plan cards": a tap sends the critique and leaves the card on the deck unanswered; a throw right still presses the plan's default. */
    private fun planCritique() {
        val fixture = JourneyHome.call("swipe-plan-fixture")
        val plan = fixture.getString("plan")
        val behind = fixture.getString("behind")

        // 16. The footer offers Critique beside its default; its tap answers nothing and flies nothing.
        showCard(plan); waitForBody()
        waitFor("Critique") { shows("card-action-critique") }
        assertTrue("The plan's own default is there", shows("card-action-approve"))
        picture("swipe-plan-critique")
        compose.onNodeWithTag("card-action-critique").performClick()
        waitFor("the computer to record the critique") { JourneyHome.call("swipe-plan-critique", method = "GET").optString("critique", "").isNotEmpty() }
        assertTrue("A Critique tap leaves its card on the deck", shows(heading(plan)))
        assertFalse("A Critique tap never brings up the card behind", shows(heading(behind)))
        assertFalse("A Critique tap answers nothing, so it has no Undo", shows("swipe-undo"))
        val afterTap = state()
        assertNull("A Critique tap does not answer the card", afterTap.pastActions["swipe-plan"])
        assertTrue("A Critique tap leaves the card open on the computer", "swipe-plan" in afterTap.openIds)

        // 17. The captain: "if i'm trying to type something the card goes away". With the keyboard up on the reply field a
        //     sideways drag leaves the card where it is.
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
        compose.onNodeWithTag("card-reply").performScrollTo().performClick()
        waitFor("the keyboard to show") { device.executeShellCommand("dumpsys input_method").contains("mInputShown=true") }
        throwCard(right = true)
        Thread.sleep(500)
        assertFalse("A drag while typing never holds a choice", shows("swipe-undo"))
        assertTrue("The card stays under the keyboard", shows(heading(plan)))
        assertNull("A drag while typing sends nothing", state().pastActions["swipe-plan"])
        device.pressBack()
        waitFor("the keyboard to close") { !device.executeShellCommand("dumpsys input_method").contains("mInputShown=true") }

        // 18. A throw right presses the plan's default, never Critique.
        waitForBody()
        throwCard(right = true)
        waitForAction("swipe-plan", "approve")
    }

    /** A lone card has no pager, yet its throw left still shows the menu of its other choices, and a pick holds with Undo. */
    private fun loneMenu() {
        val lone = JourneyHome.call("swipe-lone-fixture").getString("lone")
        waitFor("the lone card to show") { shows(heading(lone)) }
        waitForBody()
        assertFalse("A lone card has no pager", shows("card-pager"))
        throwCard(right = false)
        waitFor("the menu of a lone card") { shows("swipe-menu-row-defer") }
        picture("swipe-menu-lone")
        tapAway()
        waitFor("the lone card's menu to close") { !shows("swipe-menu-row-defer") }
        assertNull("A dismissed menu sends nothing", state().pastActions["swipe-lone"])
        waitForBody()
        throwCard(right = false)
        waitFor("the menu again") { shows("swipe-menu-row-defer") }
        Thread.sleep(400)
        compose.onNodeWithTag("swipe-menu-row-defer").performClick()
        waitFor("Undo after the lone card's pick") { shows("swipe-undo") }
        waitForAction("swipe-lone", "defer")
    }

    /** Under Reduce Motion the card stays where it is while a chip names the choice, and the throw still decides. */
    private fun reduceMotion() {
        val reduce = JourneyHome.call("swipe-reduce-fixture").getString("reduce")
        device.executeShellCommand("settings put global animator_duration_scale 0")
        try {
            waitFor("the card to show") { shows(heading(reduce)) }
            waitForBody()
            compose.onNodeWithTag("card-deck").performTouchInput {
                down(Offset(width * 0.15f, height * 0.5f))
                moveTo(Offset(width * 0.55f, height * 0.5f))
            }
            waitFor("the chip that carries the choice") { shows("swipe-chip") }
            picture("swipe-reduce-motion")
            compose.onNodeWithTag("card-deck").performTouchInput { up() }
            waitFor("the throw to hold its choice with Undo") { shows("swipe-undo") }
            waitForAction("swipe-reduce", "post-rota")
        } finally {
            device.executeShellCommand("settings put global animator_duration_scale 1")
        }
    }

    // MARK: the screen

    private fun heading(title: String) = "card-title:$title"

    /** Whether the screen shows a node, on the merged tree a person meets: a card under the shown one keeps its nodes out of it. */
    private fun shows(what: String): Boolean {
        val matcher = if (what.startsWith("card-title:")) hasTestTag("card-title") and hasText(what.removePrefix("card-title:")) else hasTestTag(what)
        return compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow.top

    private fun waitForBody() = waitFor("the shown card's body to draw") { shows("card-body") }

    /** Brings a card to the front through the count's menu, which shows it with no slide. */
    private fun showCard(title: String) {
        if (shows(heading(title))) return
        compose.onNodeWithTag("card-count").performClick()
        // A menu item merges its label into its own node, so the text is matched on the node itself, not on a descendant.
        val item = SemanticsMatcher("a menu item named $title") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("card-menu-") == true
        } and hasText(title)
        waitFor("$title in the count's menu") { compose.onAllNodes(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(item).performClick()
        waitFor("$title to show") { shows(heading(title)) }
    }

    /** Drags the shown card past the decide line toward the right or the left, the way a finger throws it. */
    private fun throwCard(right: Boolean) {
        // The deck draws only with the switch on; with it off the same swipe pages the ring.
        val surface = if (shows("card-deck")) "card-deck" else "card-row"
        compose.onNodeWithTag(surface).performTouchInput {
            val y = height * 0.5f
            if (right) swipe(Offset(width * 0.15f, y), Offset(width * 0.9f, y), durationMillis = 300)
            else swipe(Offset(width * 0.85f, y), Offset(width * 0.1f, y), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    /** A tap away from the popover, near the top of the screen, which closes it. */
    private fun tapAway() {
        device.click(device.displayWidth / 2, (device.displayHeight * 0.12).toInt())
        compose.waitForIdle()
    }

    // MARK: the computer's record

    private class Home(val openIds: List<String>, val minimizedIds: List<String>, val pastActions: Map<String, String>)

    private fun state(): Home {
        val raw = JourneyHome.call("swipe-decide-state", method = "GET")
        fun strings(name: String): List<String> = raw.optJSONArray(name)?.let { array -> (0 until array.length()).map { array.getString(it) } } ?: emptyList()
        val past = raw.optJSONObject("pastActions") ?: JSONObject()
        val actions = past.keys().asSequence().mapNotNull { id -> past.getJSONObject(id).optString("actionId").takeIf { it.isNotEmpty() }?.let { id to it } }.toMap()
        return Home(strings("openIds"), strings("minimizedIds"), actions)
    }

    private fun waitForAction(card: String, action: String) {
        waitFor("the computer to receive $action for $card", 15_000) { state().pastActions[card] == action }
    }

}
