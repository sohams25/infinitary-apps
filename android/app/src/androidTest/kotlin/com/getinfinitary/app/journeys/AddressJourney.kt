package com.getinfinitary.app.journeys

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The address part (docs/android.md, "Joining by its address"; the iPhone's `testJoinByAddress`). Intent: the phone joins
 * a computer by its address over SSH, signing in with its own Keystore key, asks the computer's fingerprint once and
 * sends nothing until the person says yes, refuses a wrong password in plain words and keeps nothing, and joins with the
 * link the computer answers, never shown. Data: the test home's own sshd, run as the test's user on a port of its own,
 * which offers a password and takes none (tests/helpers/phoneSsh.ts). Completion: the first sign-in shows a `SHA256:`
 * fingerprint, and Not this one closes the sheet with no device joined; asked again, Trust asks for the password beside
 * the phone's key line; a wrong one is said; once the home's account lets that key in, Try again joins, Home shows the
 * home's card, and the home lists one view device whose system is Android.
 */
@RunWith(AndroidJUnit4::class)
class AddressJourney : JoinedJourney() {
    @Test
    fun testJoinByAddress() {
        val ssh = JourneyHome.call("ssh-start")
        val account = ssh.getString("address").substringBefore('@')
        val port = ssh.getInt("port").toString()

        typeAddress(account, port)
        assertTrue(text("ssh-fingerprint").startsWith("SHA256:"))
        picture("address-fingerprint")
        tap("ssh-not-this-one")
        waitFor("the sheet to close") { !exists(hasTestTag("ssh-fingerprint")) && exists(hasTestTag("join-address")) }
        assertEquals("Not this one sends nothing", 0, devices())

        // Asked again, since no yes was kept; then trusted, and the computer does not know the phone's key yet.
        typeAddress(account, port)
        tap("ssh-trust")
        waitFor("the password the computer takes") { exists(hasTestTag("ssh-password")) && exists(hasTestTag("ssh-public-key")) }
        compose.onNodeWithTag("ssh-password").performTextInput("not the password")
        tap("ssh-send-password")
        waitFor("the wrong password said") {
            exists(hasTestTag("ssh-problem") and hasText("${JourneyHome.HOST} did not take that password. Nothing was kept."))
        }
        picture("address-wrong-password")

        // The person adds the key the phone shows to their account there, then tries again.
        JourneyHome.call("ssh-authorize", body = text("ssh-public-key"))
        tap("ssh-try-again")
        waitFor("the joined computer's first card", 60_000) { exists(hasTestTag("card-title") and hasText(FIRST_CARD)) }
        val joined = JourneyHome.call("state", method = "GET").getJSONArray("devices")
        assertEquals(1, joined.length())
        assertEquals("view", joined.getJSONObject(0).getString("kind"))
        assertEquals("android", joined.getJSONObject(0).getString("system"))
    }

    private fun typeAddress(account: String, port: String) {
        tap("join-address")
        compose.onNodeWithTag("ssh-port").performTextInput(port)
        compose.onNodeWithTag("ssh-address").performTextInput("$account@${JourneyHome.HOST}")
        picture("address-typed")
        tap("ssh-continue")
        waitFor("the computer's fingerprint") { exists(hasTestTag("ssh-fingerprint")) }
    }

    private fun text(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun devices() = JourneyHome.call("state", method = "GET").getJSONArray("devices").length()
}
