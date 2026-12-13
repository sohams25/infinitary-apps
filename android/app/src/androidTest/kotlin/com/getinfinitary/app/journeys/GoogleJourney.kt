package com.getinfinitary.app.journeys

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.getinfinitary.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Socket
import java.net.URI

/**
 * The google part (docs/android.md, "Google in Settings"; the iPhone's `testGoogleSignInAndOut`). Intent: INF-3454's
 * phone part, a Google row under Integrations with who is signed in and Sign in and out; INF-6342, the person's own
 * client set up from the phone first, a file Google does not give refused; INF-7009, a sign-in that left Drive out keeps
 * Gmail and Calendar and says so with Sign in again; INF-7012 and INF-7536, the computer's refusal line and the check
 * when the person comes back from Google Cloud. Data: the test home signs in to a stand-in Google, whose page the journey
 * approves as the person's browser would. The emulator's loopback is its own, so the phone listens there at the port the
 * page names and the journey sends the browser's return to it: this is the caught way end to end, where the iPhone's
 * simulator shares the home's loopback and pastes; `PhoneGoogleTest` holds the pasted way. Completion: the home keeps the
 * client and the sign-in, the row names its account and each line in turn, and Sign out removes both there.
 */
@RunWith(AndroidJUnit4::class)
class GoogleJourney : JoinedJourney() {
    @Test
    fun testGoogleSignInAndOut() {
        joinByLink(JourneyHome.link())
        tap("settings-button")
        // The captain's reply on the iPhone's merge card: Google sits under Integrations, as in the computer's Settings.
        waitFor("Integrations naming no sign-in") { exists(hasTestTag("settings-integrations") and hasDescendantText("Google: Not signed in")) }
        tap("settings-integrations")
        waitFor("Set up") { exists(hasTestTag("google-set-up") and hasDescendantText("Set up")) }
        picture("google-signed-out")

        // The setup comes first: a file that is not Google's is refused, and the computer keeps nothing.
        tap("google-set-up")
        waitFor("the setup") { exists(hasTestTag("google-setup-file")) && exists(hasText("Set up your own Google connection")) }
        assertTrue(exists(hasTestTag("google-setup-page")))
        compose.onNodeWithTag("google-setup-keep", useUnmergedTree = true).assertIsNotEnabled()
        picture("google-setup")
        compose.onNodeWithTag("google-setup-file").performTextInput("client_id=1")
        waitFor("Keep to take the typed file") { exists(hasTestTag("google-setup-keep") and isEnabled()) }
        tap("google-setup-keep")
        waitFor("the refusal") { exists(hasTestTag("google-setup-problem") and hasTextStarting("That isn't a Google client file.")) }
        val unkept = JourneyHome.call("google-state", method = "GET")
        assertFalse(unkept.getBoolean("kept"))
        picture("google-setup-refused")

        // The client file Google gives is kept on the computer, and the sign-in goes on to Google's notice.
        val own = unkept.getJSONObject("own")
        compose.onNodeWithTag("google-setup-file").performTextInput(own.getString("file"))
        tap("google-setup-keep")

        // The notice comes next; nothing is asked of the computer until it is accepted.
        waitFor("the notice") { exists(hasTestTag("google-accept")) && exists(hasText("Before you connect Google")) }
        val unasked = JourneyHome.call("google-state", method = "GET")
        assertEquals(0, unasked.getInt("pages"))
        assertTrue(unasked.getBoolean("kept"))
        picture("google-notice")
        // INF-7009, the captain's answer 2a ("Keep Gmail and Calendar; Drive waits for a new sign-in"): this first sign-in
        // leaves Drive unticked on Google's page.
        JourneyHome.call("google-without-drive")
        tap("google-accept")

        // The computer's sign-in opened its page for this phone, which listens for the return on its own loopback.
        // The page opens in the browser, which takes the front until the person comes back.
        waitFor("the computer's sign-in page") { pages() == 1 }
        val asked = JourneyHome.call("google-state", method = "GET")
        // Google's page names the person's own client, from the file this phone handed the computer.
        assertEquals(own.getString("id"), asked.getString("client"))
        backToApp()
        waitFor("the sign-in to wait") { exists(hasTestTag("google-waiting")) }
        assertFalse("This phone listens, so it asks for no address", exists(hasTestTag("google-paste")))
        picture("google-waiting")
        // A window made again, as a rotation or a theme change makes it, finds the sign-in still waiting and listening.
        compose.activityRule.scenario.recreate()
        waitFor("the sign-in to wait in the new window") { exists(hasTestTag("google-waiting")) }
        assertFalse("The new window still listens", exists(hasTestTag("google-paste")))
        val approved = JourneyHome.call("google-approve")

        // A return from another sign-in is refused there, and the sign-in still waits.
        assertFalse("Another sign-in's return is refused", browserReturn(approved.getString("other")).startsWith("HTTP/1.1 200"))
        assertTrue("The sign-in still waits for its own return", exists(hasTestTag("google-waiting")))

        // The browser's own return signs in there; the row names who it is.
        assertTrue("The computer's page answers the browser", browserReturn(approved.getString("address")).startsWith("HTTP/1.1 200"))
        backToApp()
        waitFor("the account", 30_000) { exists(hasTestTag("google-account")) }
        val kept = JourneyHome.call("google-state", method = "GET")
        val who = kept.getString("account")
        waitFor("the row to name $who") { exists(hasTestTag("google-account") and hasTextContaining(who)) }
        assertTrue(kept.getBoolean("withoutDrive"))
        // The row keeps the sign-in and says quietly that Drive, Docs and Sheets were left out, with Sign in again.
        waitFor("the Drive line") { exists(hasTestTag("google-client-state") and hasText("Drive, Docs and Sheets not added")) }
        assertTrue(exists(hasTestTag("google-client-detail") and hasTextStarting("Your Google sign-in on $FIRST_HOME leaves out Drive, Docs and Sheets.")))
        assertTrue(exists(hasTestTag("google-client-next") and hasDescendantText("Sign in again")))
        picture("google-signed-in-without-drive")

        // Sign in again with every box ticked: the stand-in's client in Testing brings back the date it stops, a line that
        // outranks the Drive line, so the computer's own sign-in says whether Drive was added.
        JourneyHome.call("google-every-box")
        tap("google-client-next")
        tap("google-accept")
        waitFor("the second sign-in page") { pages() == 2 }
        val again = JourneyHome.call("google-approve")
        assertTrue(browserReturn(again.getString("address")).startsWith("HTTP/1.1 200"))
        backToApp()
        waitFor("the date the client stops", 30_000) { exists(hasTestTag("google-client-state") and hasTextStarting("Stops ")) }
        assertTrue(exists(hasTestTag("google-account") and hasTextContaining(who)))
        assertFalse(JourneyHome.call("google-state", method = "GET").getBoolean("withoutDrive"))
        picture("google-signed-in")

        // INF-7012's approved plan, piece 1: a row line with a link appears when Google refuses an unmarked client, and the
        // row keeps its sign-in. Settings reads its computer's rows as it opens, so it opens again after each answer.
        assertEquals("agent", JourneyHome.call("google-agent-refused").getString("refused"))
        openIntegrationsAgain()
        waitFor("the agent line") { exists(hasTestTag("google-client-state") and hasText("Mark your client for agents")) }
        assertTrue(exists(hasTestTag("google-client-detail") and hasTextStarting("Google's Gmail, Calendar and Drive servers only take a client marked")))
        assertTrue(exists(hasTestTag("google-client-next") and hasDescendantText("Open Google Cloud")))
        compose.onNodeWithTag("google-client-next", useUnmergedTree = true).assertIsEnabled()
        assertTrue("The row keeps its sign-in", exists(hasTestTag("google-account") and hasTextContaining(who)))
        picture("google-agent-refused")
        // INF-7536's plan, A4 and A6: the row's button opens Google Cloud outside the app; once the person marks the client
        // there and comes back, the phone asks its computer to check again, and the row says Google takes the client.
        tap("google-client-next")
        waitFor("the browser to take the front") { device.currentPackageName != PACKAGE }
        assertTrue("Google's next answer clears the line", JourneyHome.call("google-agent-marked").isNull("refused"))
        backToApp()
        waitFor("the cleared line", 30_000) { exists(hasTestTag("google-client-cleared") and hasText("Google now takes your client.")) }
        waitFor("the client's own line to come back") { exists(hasTestTag("google-client-next") and hasDescendantText("Set up again")) }

        // The careful review of INF-7536's plan, A5 and A6: Google often applies Enable a while after the person comes back,
        // so the return check still finds Calendar off and the row waits; the computer's own follow-up check then sees it on.
        val off = JourneyHome.call("google-calendar-off").getJSONArray("off")
        assertEquals(listOf("calendar"), List(off.length()) { off.getString(it) })
        openIntegrationsAgain()
        waitFor("the Calendar line") { exists(hasTestTag("google-client-state") and hasText("Turn on Calendar")) }
        assertTrue(exists(hasTestTag("google-client-next") and hasDescendantText("Turn on in Google Cloud")))
        picture("google-service-off")
        tap("google-client-next")
        waitFor("the browser to take the front") { device.currentPackageName != PACKAGE }
        backToApp()
        waitFor("the row to wait for Google", 30_000) { exists(hasTestTag("google-client-detail") and hasTextStarting("Google has not switched it on yet")) }
        picture("google-service-waiting")
        assertEquals(0, JourneyHome.call("google-calendar-on").getJSONArray("off").length())
        waitFor("Calendar on", 60_000) { exists(hasTestTag("google-client-cleared") and hasText("Calendar is on.")) }
        picture("google-service-cleared")

        tap("google-sign-out")
        tap("google-sign-out-confirm")
        // Removing Google forgets the person's own client too (docs/integrations.md), so the row offers Set up again.
        waitFor("Set up after signing out") { exists(hasTestTag("google-set-up") and hasDescendantText("Set up")) }
        val signedOut = JourneyHome.call("google-state", method = "GET")
        assertTrue(signedOut.isNull("account"))
        assertFalse(signedOut.getBoolean("kept"))
    }

    private fun pages() = JourneyHome.call("google-state", method = "GET").getInt("pages")

    /** Settings closed and opened again on Integrations, which reads the computer's rows as it opens. */
    private fun openIntegrationsAgain() {
        back()
        back()
        waitFor("Settings to close") { !exists(hasTestTag("settings-sheet")) }
        tap("settings-button")
        tap("settings-integrations")
        waitFor("the row") { exists(hasTestTag("google-account")) }
    }

    /**
     * What the person's browser does when Google sends it back: asks this phone's own loopback, at the port and path the
     * address names, for the page; the status line and page it was answered. A plain socket, as the app's network rules
     * refuse cleartext HTTP in its process.
     */
    private fun browserReturn(address: String): String {
        val url = URI(address)
        val target = url.rawPath.ifEmpty { "/" } + (url.rawQuery?.let { "?$it" } ?: "")
        return Socket("127.0.0.1", url.port).use { socket ->
            socket.soTimeout = 60_000
            socket.getOutputStream().apply {
                write("GET $target HTTP/1.1\r\nHost: 127.0.0.1:${url.port}\r\nConnection: close\r\n\r\n".toByteArray())
                flush()
            }
            socket.getInputStream().readBytes().decodeToString()
        }
    }

    /** The app back in front, as the person returns to it from the browser. */
    private fun backToApp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor("the app in front") { device.currentPackageName == PACKAGE }
        compose.waitForIdle()
    }

    private fun hasDescendantText(text: String) = hasAnyDescendant(hasText(text)) or hasText(text)
    private fun hasTextStarting(prefix: String) = SemanticsMatcher("text starts with $prefix") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(prefix) }
    }
    private fun hasTextContaining(part: String) = hasText(part, substring = true)

    private companion object {
        const val PACKAGE = "com.getinfinitary.app"
    }
}
