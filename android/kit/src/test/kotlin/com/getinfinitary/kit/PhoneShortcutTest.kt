package com.getinfinitary.kit

import com.getinfinitary.kit.PhoneShortcut.Sent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What Check what's waiting says, read from the widget's record of the board the desktop records for the project filter,
 * and what each end of Message your first mate's send is: it sends once over the phone's own connection, says Sent only
 * after the computer accepted, and never queues or retries. The iPhone's `PhoneShortcutTests` and `PhoneShortcutSendTests`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneShortcutTest {
    private val mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio")

    @Before fun words() = EnglishWords.use()

    private fun TestScope.session(dialer: PhoneDialer) = PhoneSession(
        mac, dialer, backgroundScope, "1.0.0", now = { testScheduler.currentTime }, wall = { testScheduler.currentTime },
        random = { 1.0 }, decoding = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.inReach(computer: StandInComputer, session: PhoneSession, access: String = "full", changes: List<String> = emptyList()) {
        session.start(); runCurrent()
        computer.welcome(0, "reload", access, changes = changes); runCurrent()
        computer.answer(); runCurrent()
    }

    private fun StandInComputer.messages() = invokes.filter { it["channel"].text == PhoneRequest.`converse`.raw }

    private fun StandInComputer.answered(call: JsonElement?, ok: Boolean, value: Any? = emptyMap<String, Any>()) =
        frame("t" to "result", "id" to call["id"].whole, "ok" to ok, "value" to value, "error" to mapOf("message" to "Not now."))

    @Test fun aMessageSaysSentOnlyOnceTheComputerAcceptedItAndSendsOnce() = runTest {
        val computer = StandInComputer()
        val session = session { computer }
        inReach(computer, session)
        val sent = async { PhoneShortcut.send("Hello there", session) }
        runCurrent()
        assertTrue("It waits for the computer's answer", sent.isActive)
        val call = computer.messages().single()
        assertEquals("Hello there", call["args"].list.single()["text"].text)
        computer.answered(call, ok = true)
        runCurrent()
        assertEquals(Sent.Accepted, sent.await())
        assertEquals(1, computer.messages().size)
    }

    @Test fun aLostAnswerSaysItMayNotHaveArrivedAndNeverSendsAgain() = runTest {
        val computer = StandInComputer()
        val session = session { computer }
        inReach(computer, session)
        val sent = async { PhoneShortcut.send("Hello there", session) }
        advanceTimeBy(PhoneShortcut.SEND_LIMIT_MS + 1)
        runCurrent()
        assertEquals(Sent.Unconfirmed, sent.await())
        advanceTimeBy(60_000)
        assertEquals("Past the limit the message is never sent again", 1, computer.messages().size)
    }

    @Test fun aComputerOutOfReachGivesUpAtTheLimitAndGetsNothingAfterwards() = runTest {
        val computer = StandInComputer()
        var open = false
        val session = session { if (open) computer else throw PhoneSocketEnded(null) }
        session.start(); runCurrent()
        val sent = async { PhoneShortcut.send("Hello there", session) }
        advanceTimeBy(PhoneShortcut.SEND_LIMIT_MS - 1)
        assertTrue("It tries until the limit", sent.isActive)
        advanceTimeBy(2)
        assertEquals(Sent.OutOfReach, sent.await())

        open = true
        advanceTimeBy(20_000); runCurrent()
        computer.welcome(0, "reload"); runCurrent()
        computer.answer(); runCurrent()
        advanceTimeBy(20_000)
        assertEquals(PhoneReach.InReach, session.reach.value)
        assertTrue("A message that gave up is never queued", computer.messages().isEmpty())
    }

    @Test fun aRefusalSaysWhy() = runTest {
        val computer = StandInComputer()
        val session = session { computer }
        inReach(computer, session)
        val sent = async { PhoneShortcut.send("Hello there", session) }
        runCurrent()
        computer.answered(computer.messages().single(), ok = false, value = null)
        runCurrent()
        assertEquals(Sent.Refused("Not now."), sent.await())
    }

    // Reading only, a computer that hears messages takes words alone, as one plain string.
    @Test fun aReadOnlyPhoneSendsWordsAsOnePlainString() = runTest {
        val computer = StandInComputer()
        val session = session { computer }
        inReach(computer, session, access = "read", changes = listOf(PhoneContract.messagesWhileReading))
        val sent = async { PhoneShortcut.send("Hello there", session) }
        runCurrent()
        val call = computer.messages().single()
        assertEquals(JsonPrimitive("Hello there"), call["args"].list.single())
        computer.answered(call, ok = true)
        runCurrent()
        assertEquals(Sent.Accepted, sent.await())
    }

    @Test fun noWordsAndTooManyWordsSendNothing() = runTest {
        val computer = StandInComputer()
        val session = session { computer }
        inReach(computer, session)
        assertEquals(Sent.NoWords, PhoneShortcut.send(" \n", session))
        assertEquals(Sent.TooLong, PhoneShortcut.send("a".repeat(PhoneLimits.text + 1), session))
        assertTrue(computer.messages().isEmpty())
    }

    private val home: JsonElement by lazy { iosFixture("PhoneProjectFocus.generated.json") }

    private fun record(at: Long) = PhoneGlance.of(
        PhoneGlance.Computer("9f2c41d0", "Studio"), PhoneBoard.read(home["board"]!!), PhoneCard.list(home["cards"]!!), at, null,
    )

    // Four tasks wait and six work; seven cards are open, so the four titles the record keeps are named and the three
    // cards beyond them are counted.
    @Test fun aLiveCheckSaysTheCountsAndTheTitles() {
        val said = PhoneShortcut.said(record(1_793_984_400_000), live = true, now = 1_793_984_400_000)
        assertEquals(
            "4 tasks wait on you on Studio. Waiting: Answer the harbour master, Relight the lamp, First mate's note, Ring the bell and 3 more cards. 6 tasks are working.",
            said,
        )
    }

    // Answering from the record says the computer is out of reach and when its facts were true.
    @Test fun aCheckFromTheRecordSaysItIsOutOfReach() {
        val at = 1_793_984_400_000
        val said = PhoneShortcut.said(record(at), live = false, now = at + 40 * 60_000)
        assertTrue(said, said.startsWith("Studio is out of reach. As of "))
        assertTrue(said, said.contains(": 4 tasks wait on you on Studio."))
        assertFalse(PhoneShortcut.said(record(at), live = true, now = at).contains("out of reach"))
    }

    // With nothing waiting it says so rather than listing cards.
    @Test fun aCheckWithNothingWaitingSaysSo() {
        val quiet = record(1).copy(waiting = 0, open = 0, cards = emptyList())
        assertEquals("Nothing waits on you on Studio. 6 tasks are working.", PhoneShortcut.said(quiet, live = true, now = 1))
    }

    // A phone that shows no computer says what the widget says.
    @Test fun aCheckWithNoComputerSaysToJoin() {
        assertEquals("Open Infinitary to join your computer", PhoneShortcut.said(null, live = false))
        assertEquals("Open Infinitary to join your computer", PhoneShortcut.said(PhoneGlance.none(0, null), live = true))
    }
}
