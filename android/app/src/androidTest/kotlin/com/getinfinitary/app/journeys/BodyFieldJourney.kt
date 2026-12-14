package com.getinfinitary.app.journeys

import com.getinfinitary.testhome.TestHome
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The `body-field` part, the iPhone's `testCardBodyFieldKeyboard`. INF-3427, the captain's report: "when i tap on a
 * textbox inside of a card body, the keyboard pops up, and the textbox would no longer be in the viewport.. it gets
 * scrolled away. so i can't see what i type". Data: the field card, a decision whose text box sits at the end of a
 * longer body. Completion: with the keyboard up on the box, the box lies wholly inside the card's visible scroller above
 * the keyboard, with 16 dp under it where the room holds it, keeps the keyboard's focus and shows the typed words, the
 * card's pager and the message box having stepped aside (INF-3468); the same holds with the card scrolled so that the
 * box sits high. A marked (`holdsPlace`) card arriving while the box holds the keyboard waits: the field card and the
 * keyboard stay. Platform and resources as `KeyboardPinnedJourney`.
 */
@RunWith(AndroidJUnit4::class)
class BodyFieldJourney : KeyboardJourney() {
    @Test
    fun testCardBodyFieldKeyboard() {
        card = face(showOnly("field-card"))
        val box = reveal()

        keyboard(up = true) { box.click() }
        assertSteppedAside(true, "body box focused", pager = false)
        assertTyping("body box, focused", card, box.visibleBounds, inFoot = false)

        box.text = "Watch the first hour"
        compose.waitForIdle()
        assertTyping("body box, typed", card, box.visibleBounds, inFoot = false)
        assertTrue("The box lost the keyboard's focus", box.isFocused)
        assertEquals("Watch the first hour", box.text)

        // A marked arrival waits as new while a text box in the shown card holds the keyboard.
        TestHome.post("marked-card")
        compose.waitForIdle()
        // The marked card is composed beside the shown one, so the field card's place tells which card holds the stage.
        assertTrue("A marked arrival took the stage", place(card).left in 0 until compose.activity.window.decorView.width / 2)
        assertTrue("A marked arrival took the keyboard", keyboardUp())
        assertTrue("A marked arrival took the box's focus", box.isFocused)
        closeKeyboard()
        assertSteppedAside(false, "body box closed", pager = false)
        // The message box takes the keyboard after the body box let go of it, and stays to show its words.
        focus("message-input")
        node("message-input").performTextInput("Check the north buoy")
        assertTrue("The message box left while it typed", shows("message-input"))
        assertEquals("Check the north buoy", node("message-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        closeKeyboard()

        // The card scrolled on, so that the box sits high, as after reading down past it.
        node("card-scroll").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 40f, durationMillis = 300) }
        compose.waitForIdle()
        val high = reveal()
        keyboard(up = true) { high.click() }
        assertTyping("body box, high in the card", card, high.visibleBounds, inFoot = false)
        closeKeyboard()
    }

    // The marked card, once it arrives, is composed beside the shown one and draws a scroller of its own.
    override fun node(tag: String) =
        if (tag == "card-scroll") compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag(card)), useUnmergedTree = true) else super.node(tag)

    private lateinit var card: String

    /**
     * The body's one text box, scrolled into the card's visible room; the web page tells the accessibility tree of it under
     * the body's web view, where none of the card's or Home's own text boxes sit.
     */
    private fun reveal(): UiObject2 {
        repeat(10) {
            // The page reports a box as visible while the card's foot still covers it; only the scroller's own room counts.
            val room = place("card-scroll")
            device.findObjects(By.clazz("android.webkit.WebView")).flatMap { it.findObjects(By.clazz("android.widget.EditText")) }
                .firstOrNull { it.visibleBounds.let { box -> box.height() > 0 && box.top >= room.top && box.bottom <= room.bottom } }?.let { return it }
            node("card-scroll").performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 80f, durationMillis = 300) }
            compose.waitForIdle()
        }
        throw AssertionError("The body's text box never showed")
    }
}
