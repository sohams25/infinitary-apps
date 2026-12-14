package com.getinfinitary.app.journeys

import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The `keyboard-pinned` part, the iPhone's `testKeyboardOverPinnedCard`. INF-2568, the captain: "both the main chat
 * input and a card's reply input don't always stay in viewport when ios keyboard is up. that makes typing very
 * difficult"; on Android, "If I'm trying to type something the card goes away". Data: the hero card, a decision with two
 * choices. Completion: with the keyboard up on the message box the box stays above it; with it up on the card's reply
 * the pager, last turn and message box step aside, the card keeps its shape and the reply stays inside it above the
 * keyboard, at one line and at five, and everything comes back once the keyboard closes. Platform: an emulator with
 * its software keyboard. Resources: the disposable test home; no photo, signing material or real account.
 */
@RunWith(AndroidJUnit4::class)
class KeyboardPinnedJourney : KeyboardJourney() {
    @Test
    fun testKeyboardOverPinnedCard() {
        val card = face(showOnly("hero-card"))
        val shaped = pinned("card-action-keep")

        focus("message-input")
        assertTrue("The message box is under the keyboard: ${place("message-box")}, keyboard ${keyboardTop()}", place("message-box").bottom <= keyboardTop() + 1)
        closeKeyboard()
        assertSteppedAside(false, "message box closed", pager = false)

        focus("card-reply")
        assertSteppedAside(true, "reply focused", pager = false)
        assertEquals("The frame reshaped as the reply took the keyboard", shaped, pinned("card-action-keep"))
        assertTyping("reply, hero card", card, place("card-reply"), inFoot = true)

        node("card-reply").performTextInput("one\ntwo\nthree\nfour\nfive")
        compose.waitForIdle()
        assertEquals("The frame reshaped while the reply grew", shaped, pinned("card-action-keep"))
        assertTyping("reply, hero card, five lines", card, place("card-reply"), inFoot = true)

        closeKeyboard()
        assertSteppedAside(false, "reply closed", pager = false)
        // Back put the keyboard away; the reply lets the focus go with it, as the iPhone's does.
        node("card-reply").assertIsNotFocused()
        focus("message-input")
        assertTrue("The message box is under the keyboard: ${place("message-box")}, keyboard ${keyboardTop()}", place("message-box").bottom <= keyboardTop() + 1)
        closeKeyboard()
    }
}
