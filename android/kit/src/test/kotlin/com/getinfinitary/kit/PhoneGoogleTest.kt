package com.getinfinitary.kit

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.Locale
import java.util.TimeZone

/**
 * Google's row in Settings (INF-3454's phone part, docs/ios.md, "Google in Settings") as the iPhone's
 * `PhoneGoogleClientTests`, `PhoneSignInReturnTests` and the part of its journey that needs no browser hold it. Data:
 * integrations views as a computer sends them (`inf:integrations:list`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneGoogleTest {
    private val computer = "Studio Mac"
    private val cloud = "https://console.cloud.google.com/flows/enableapi?apiid=drivemcp.googleapis.com,docsmcp.googleapis.com,sheetsmcp.googleapis.com&project=582093176224"

    private val zone = TimeZone.getDefault()
    private val locale = Locale.getDefault()

    @Before fun words() {
        EnglishWords.use()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After fun restoreZoneAndLocale() { TimeZone.setDefault(zone); Locale.setDefault(locale) }

    private fun view(client: String, health: String = "ok"): PhoneGoogleView = PhoneGoogleView.of(PhoneJson.parse(
        """{"integrations":[{"id":"google","kind":"google","name":"Google","account":"ada@example.com","health":"$health","client":$client}],"addable":[]}""",
    ))

    private fun state(client: String, health: String = "ok") = view(client, health).let { PhoneGoogleClientState.of(it.client, it.row?.health, computer) }

    @Test fun aComputerBeforeTheOwnClientSendsNoClientFacts() {
        val read = PhoneGoogleView.of(PhoneJson.parse("""{"integrations":[{"id":"google","kind":"google","name":"Google","account":"ada@example.com","health":"ok"}],"addable":[{"kind":"github","name":"GitHub"}]}"""))
        assertNull(read.client)
    }

    @Test fun aSignedOutRowTakesItsClientFromTheAddableEntry() {
        val read = PhoneGoogleView.of(PhoneJson.parse("""{"integrations":[],"addable":[{"kind":"google","client":{"kept":false}}]}"""))
        assertNull(read.row)
        assertEquals(false, read.client?.kept)
    }

    @Test fun aClientOutsidePersonalModeSaysWhenItStops() {
        // 2026-10-23 16:00 UTC, on the computer's clock in milliseconds.
        val stops = state("""{"kept":true,"endsAt":1792771200000}""")!!
        assertEquals("Stops Oct 23, 2026", stops.words)
        assertEquals("Set up again", stops.nextWords)
    }

    @Test fun aRefusedClientOutranksSignInAgainAndARefusedSignInShowsItsHealth() {
        val refused = state("""{"kept":true,"refused":"deleted_client"}""", health = "needs_reauth")!!
        assertEquals("Your Google client stopped", refused.words)
        assertEquals(PhoneGoogleClientState.Tone.Danger, refused.tone)
        assertEquals("Set up again", refused.nextWords)
        assertNull(state("""{"kept":true,"endsAt":1792771200000}""", health = "needs_reauth"))
    }

    /** INF-7012's approved plan, piece 1: a row line with a link appears when Google refuses an unmarked client or a service is off. */
    @Test fun googlesRefusalOfAnUnmarkedClientOpensItsPageAndOutranksWhenTheSignInStops() {
        val link = "https://console.cloud.google.com/auth/clients/582093176224-p8d0vq3hr5k1n6e2.apps.googleusercontent.com?project=582093176224"
        val agent = state("""{"kept":true,"endsAt":1792771200000,"mcp":{"refused":"agent","link":"$link"}}""")!!
        assertEquals("Mark your client for agents", agent.words)
        assertTrue(agent.detail, agent.detail.endsWith("and save. Infinitary checks again when you come back."))
        assertEquals(PhoneGoogleClientState.Tone.Warning, agent.tone)
        assertEquals(PhoneGoogleClientState.Next.Open(link), agent.next)
        assertEquals("Open Google Cloud", agent.nextWords)
    }

    @Test fun aServiceTurnedOffNamesWhatToTurnOnWhatWorksAndWhatToPress() {
        val three = state("""{"kept":true,"mcp":{"refused":"service","off":["drive","docs","sheets"],"link":"$cloud"}}""")!!
        assertEquals("Turn on Drive, Docs and Sheets", three.words)
        assertEquals(
            "Gmail and Calendar work. Drive, Docs and Sheets are switched off in your Google Cloud project. Press Turn on in Google Cloud, then Next and Enable on Google's page. Infinitary checks again when you come back.",
            three.detail,
        )
        assertEquals(PhoneGoogleClientState.Next.TurnOn(cloud), three.next)
        assertEquals("Turn on in Google Cloud", three.nextWords)
        val older = state("""{"kept":true,"mcp":{"refused":"service","services":["gmail","calendar"],"link":"$cloud"}}""")!!
        assertEquals("Turn on Gmail and Calendar", older.words)
        assertTrue(older.detail, older.detail.startsWith("Drive, Docs and Sheets work. Gmail and Calendar are switched off"))
        assertEquals("Turn on Google's services", state("""{"kept":true,"mcp":{"refused":"service","off":["gmail","drive","docs","sheets"],"link":"$cloud"}}""")!!.words)
        val drive = state("""{"kept":true,"mcp":{"refused":"service","off":["drive"],"link":"$cloud"}}""")!!
        assertEquals("Turn on Drive", drive.words)
        assertTrue(drive.detail, drive.detail.startsWith("Gmail, Calendar, Docs and Sheets work. Drive is switched off in your Google Cloud project."))
    }

    @Test fun aRefusalLinkThatIsNotHttpsOpensNothing() {
        assertNull(state("""{"kept":true,"mcp":{"refused":"agent","link":"http://console.cloud.google.com/auth/clients"}}"""))
    }

    /** The captain's answer 2a on INF-6447: Drive waits for a new sign-in. The row says so quietly, below every warning. */
    @Test fun aSignInWithoutDriveSaysSoQuietlyWithSignInAgain() {
        val without = state("""{"kept":true,"withoutDrive":true}""")!!
        assertEquals("Drive, Docs and Sheets not added", without.words)
        assertTrue(without.detail, without.detail.startsWith("Your Google sign-in on Studio Mac leaves out Drive, Docs and Sheets."))
        assertEquals(PhoneGoogleClientState.Tone.Quiet, without.tone)
        assertEquals(PhoneGoogleClientState.Next.SignInAgain, without.next)
        assertEquals("Sign in again", without.nextWords)
        assertEquals(PhoneGoogleClientState.Tone.Warning, state("""{"kept":true,"endsAt":1792771200000,"withoutDrive":true}""")!!.tone)
    }

    // The listener is the real one on this computer's loopback address; the browser is HttpURLConnection.
    private fun free(): Int = ServerSocket(0).use { it.localPort }

    private fun browse(port: Int, method: String = "GET"): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port/?state=s1&code=4%2F0Aan").openConnection() as HttpURLConnection
        connection.requestMethod = method
        if (method == "POST") { connection.doOutput = true; connection.outputStream.use { it.write("code=c".toByteArray()) } }
        val status = connection.responseCode
        return status to ((if (status == 200) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() } ?: "")
    }

    @Test fun theListenerHandsTheBrowsersReturnToTheComputerAndAnswersItsPage() {
        val given = mutableListOf<String>()
        val port = free()
        val listener = PhoneSignInReturnListener.start(port) { path -> given += path; PhoneSignInAnswer(200, "<p>Signed in to Google</p>") }!!
        try {
            assertEquals(200 to "<p>Signed in to Google</p>", browse(port))
            assertEquals(listOf("/?state=s1&code=4%2F0Aan"), given)
        } finally { listener.stop() }
    }

    @Test fun theListenerRefusesAnythingButGetAndPassesNothingOn() {
        val given = mutableListOf<String>()
        val port = free()
        val listener = PhoneSignInReturnListener.start(port) { path -> given += path; PhoneSignInAnswer(200, "") }!!
        try {
            assertEquals(405, browse(port, "POST").first)
            assertTrue(given.isEmpty())
        } finally { listener.stop() }
    }

    private fun TestScope.connected(computer: StandInComputer, access: String = "full"): PhoneSession {
        val session = PhoneSession(
            mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio"),
            dialer = { computer }, scope = backgroundScope, appVersion = "1.0.0",
            now = { testScheduler.currentTime }, wall = { testScheduler.currentTime }, random = { 1.0 },
            decoding = StandardTestDispatcher(testScheduler),
        )
        session.start(); runCurrent()
        computer.welcome(0, "reload", access = access, changes = listOf(PhoneGoogleWords.signInReturn)); runCurrent()
        computer.answer(); runCurrent()
        return session
    }

    // The listener's blocking open runs on the test's own dispatcher, so a taken port is deterministic.
    private fun TestScope.googleOf(session: PhoneSession) =
        PhoneGoogle(session, backgroundScope, now = { testScheduler.currentTime }, listening = StandardTestDispatcher(testScheduler))

    private fun TestScope.signedOut(client: String): Pair<StandInComputer, PhoneGoogle> {
        val computer = StandInComputer(mapOf(PhoneRequest.`integrations`.raw to PhoneJson.parse("""{"integrations":[],"addable":[{"kind":"google","client":$client}]}""")))
        return computer to googleOf(connected(computer))
    }

    /** Answers the phone's newest ask. */
    private fun TestScope.reply(computer: StandInComputer, value: String) {
        computer.frame("t" to "result", "id" to computer.invokes.last()["id"].whole, "ok" to true, "value" to PhoneJson.parse(value))
        runCurrent()
    }

    /** Reads the connections again and lets the stand-in computer answer, as the phone's Settings does on opening. */
    private suspend fun TestScope.refreshed(google: PhoneGoogle, computer: StandInComputer) {
        val read = backgroundScope.async { google.refresh() }
        runCurrent()
        computer.answer(); runCurrent()
        read.await()
    }

    /** INF-3454's journey as far as no browser is needed: the notice comes first, nothing is asked until Accept, and a pasted address from another sign-in is refused while the sign-in waits. */
    @Test fun aSignInWaitsOnTheNoticeThenThePageAndAPastedAddressForItsOwnReturn() = runTest {
        val (computer, google) = signedOut("""{"kept":true,"runClient":false}""")
        refreshed(google, computer)
        assertFalse("A kept client needs no setup", google.state.value.needsSetup)
        google.begin()
        assertEquals(PhoneGoogle.Stage.Notice, google.state.value.stage)
        assertTrue("Nothing is asked of the computer before Accept", computer.invokes.none { it["channel"].text == PhoneRequest.`signIn`.raw })

        google.accept(); runCurrent()
        val asked = computer.invokes.last { it["channel"].text == PhoneRequest.`signIn`.raw }
        assertEquals("""["google",{"noticeAccepted":true}]""", PhoneJson.write(asked["args"]!!))
        assertEquals(PhoneGoogle.Stage.Waiting(null, false), google.state.value.stage)

        val taken = ServerSocket(0)
        taken.use {
            val page = PhoneJson.obj("url" to PhoneJson.of("https://accounts.google.com/o/oauth2/auth?state=s1"), "id" to PhoneJson.of("s1"), "port" to PhoneJson.of(taken.localPort))
            computer.frame("t" to "push", "seq" to 1, "channel" to "inf:app:sign-in-page", "payload" to page); runCurrent()
            val waiting = google.state.value.stage as PhoneGoogle.Stage.Waiting
            assertEquals("s1", waiting.page?.id)
            assertFalse("The port is held, so the row asks for the address", waiting.caught)
            assertEquals("https://accounts.google.com/o/oauth2/auth?state=s1", google.state.value.showing)
        }

        val refused = backgroundScope.async { google.paste("http://127.0.0.1:1/?state=other&code=c") }
        runCurrent()
        val sent = computer.invokes.last()
        assertEquals(PhoneRequest.`signInReturn`.raw, sent["channel"].text)
        assertEquals("""[{"id":"s1","address":"http://127.0.0.1:1/?state=other&code=c"}]""", PhoneJson.write(sent["args"]!!))
        computer.frame("t" to "result", "id" to sent["id"].whole, "ok" to true, "value" to mapOf("status" to 404, "page" to "<p>No</p>")); runCurrent()
        refused.await()
        assertEquals(PhoneGoogleWords.pasteRefused, google.state.value.refused)
        assertTrue("The sign-in still waits for its own return", google.state.value.stage is PhoneGoogle.Stage.Waiting)

        computer.frame("t" to "push", "seq" to 2, "channel" to "inf:app:sign-in-ended", "payload" to mapOf("id" to "s1")); runCurrent()
        assertEquals(PhoneGoogle.Stage.Idle, google.state.value.stage)
        assertNull(google.state.value.showing)
    }

    /** The setup comes first with no client kept, and a sign-in the computer does not know of is never shown here. */
    @Test fun withNoClientKeptTheSignInStartsWithItsSetupAndAStrangersPageShowsNothing() = runTest {
        val (computer, google) = signedOut("""{"kept":false}""")
        refreshed(google, computer)
        google.begin()
        assertEquals(PhoneGoogle.Stage.Setup, google.state.value.stage)
        val page = PhoneJson.obj("url" to PhoneJson.of("https://accounts.google.com/o/oauth2/auth"), "id" to PhoneJson.of("x"), "port" to PhoneJson.of(40000))
        computer.frame("t" to "push", "seq" to 1, "channel" to "inf:app:sign-in-page", "payload" to page); runCurrent()
        assertEquals(PhoneGoogle.Stage.Setup, google.state.value.stage)
        assertNull(google.state.value.showing)
    }

    /** A phone that only reads cannot ask its computer to check, so pressing Google Cloud arms no return check. */
    @Test fun aPhoneThatOnlyReadsArmsNoReturnCheck() = runTest {
        val session = connected(StandInComputer(), access = "read")
        assertFalse(session.canChange)
        val google = googleOf(session)
        google.pressedGoogleCloud()
        assertFalse(google.state.value.returning)
    }

    private val signedInOff = """{"integrations":[{"id":"google","kind":"google","account":"ada@example.com","health":"ok","client":{"kept":true,"mcp":{"refused":"service","off":["calendar"],"link":"$cloud"}}}],"addable":[]}"""
    private val signedInOn = """{"integrations":[{"id":"google","kind":"google","account":"ada@example.com","health":"ok","client":{"kept":true}}],"addable":[]}"""

    /**
     * INF-7536: back from Google Cloud the phone asks the computer to check Google again, says Google has not switched the
     * service on yet while the computer keeps checking, reads the connections on the computer's follow-up schedule, and
     * says once what came back on, stopping its reads there.
     */
    @Test fun backFromGoogleCloudTheRowChecksFollowsAndSaysWhatCameBackOn() = runTest {
        val computer = StandInComputer(mapOf(PhoneRequest.`integrations`.raw to PhoneJson.parse(signedInOff)))
        val google = googleOf(connected(computer))
        refreshed(google, computer)
        assertEquals("Turn on Calendar", google.clientState?.words)

        google.pressedGoogleCloud()
        assertTrue(google.state.value.returning)
        val back = backgroundScope.async { google.returned() }
        runCurrent()
        assertEquals(PhoneRequest.`integrationCheck`.raw, computer.invokes.last()["channel"].text)
        assertEquals("""["google"]""", PhoneJson.write(computer.invokes.last()["args"]!!))
        reply(computer, signedInOff)
        back.await()
        assertFalse(google.state.value.returning)
        assertNull("Google still refuses, so nothing is cleared", google.state.value.cleared)
        assertEquals(
            "Google has not switched it on yet. This can take a few minutes after Enable. Infinitary keeps checking.",
            google.waitingDetail(),
        )
        assertNull("The line goes when the computer's follow-ups end", google.waitingDetail(at = testScheduler.currentTime + PhoneGoogle.followUpWindowMs))

        val reads = computer.invokes.count { it["channel"].text == PhoneRequest.`integrations`.raw }
        advanceTimeBy(((PhoneGoogleWords.followUpWaits.first() + 2) * 1000).toLong() - 1)
        assertEquals("The first follow-up read waits for Google's answer to the computer's own check", reads, computer.invokes.count { it["channel"].text == PhoneRequest.`integrations`.raw })
        advanceTimeBy(2)
        reply(computer, signedInOn)
        assertEquals("Calendar is on.", google.state.value.cleared)
        assertNull(google.state.value.checkedAt)
        advanceTimeBy(300_000)
        assertEquals("Once cleared the follow-up reads stop", reads + 1, computer.invokes.count { it["channel"].text == PhoneRequest.`integrations`.raw })
    }
}
