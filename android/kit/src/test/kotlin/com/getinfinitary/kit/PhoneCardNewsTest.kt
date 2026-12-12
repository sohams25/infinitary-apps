package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Card notifications (`docs/android.md`, "Card notifications"): which snapshots of the cards are news for a phone in the
 * background. The rules are the computer's own `CardNotifier` (`src/core/notifications.ts`, cases in
 * `src/core/notifications.test.ts`): the first snapshot only learns, a card is news when it reaches the stage, and a reply
 * is news when its author answers; a body update alone and an ended card are not.
 */
class PhoneCardNewsTest {
    @Before fun words() = EnglishWords.use()

    private fun card(id: String, extra: String = "", title: String = "Footer fix", actions: String = "[]", author: String = "crewmate") =
        PhoneCard.read(PhoneJson.parse("""{"id":"$id","author":"$author","title":"$title","body":"<p>b</p>","actions":$actions$extra}"""))

    private val merge = """[{"id":"merge","label":"Merge","effect":{"kind":"merge","after":"close"}}]"""
    private val choose = """[{"id":"small","label":"Small"},{"id":"large","label":"Large"}]"""

    private fun learned(vararg cards: PhoneCard) = PhoneCardWatch().also { it.observe(cards.toList()) }

    @Test
    fun cardsAlreadyThereAtStartAreOldNews() {
        assertTrue(PhoneCardWatch().observe(listOf(card("a"))).notices.isEmpty())
    }

    @Test
    fun aNewCardIsNewsOnce() {
        val watch = learned()
        val first = watch.observe(listOf(card("a")))
        assertEquals(listOf("a"), first.notices.map { it.cardId })
        assertEquals(false, first.notices.single().reply)
        assertTrue(watch.observe(listOf(card("a"))).notices.isEmpty())
    }

    @Test
    fun aBodyUpdateAloneIsNotNews() {
        val watch = learned(card("a"))
        assertTrue(watch.observe(listOf(card("a", ""","note":"changed""""))).notices.isEmpty())
    }

    @Test
    fun aCardAwaitingItsAuthorsFirstCloseOutIsNotThereYetAndIsNewsOnceItIs() {
        val watch = learned()
        assertTrue(watch.observe(listOf(card("a", ""","awaiting":"answer""""))).notices.isEmpty())
        assertEquals(listOf("a"), watch.observe(listOf(card("a"))).notices.map { it.cardId })
    }

    @Test
    fun anAuthorsAnswerToACaptainReplyIsAReply() {
        val watch = learned(card("a"))
        // The captain replied: the card stays on the stage, sent back, while its author answers.
        watch.observe(listOf(card("a", ""","awaiting":"answer","sentBackAt":1764000000000""")))
        val news = watch.observe(listOf(card("a")))
        assertEquals(PhoneAsk.Reply, news.notices.single().ask)
        assertTrue(news.notices.single().reply)
    }

    @Test
    fun aCardThatLeftTheStageToAwaitItsAuthorReturnsAsAReply() {
        val watch = learned(card("a"))
        assertEquals(listOf("a"), watch.observe(listOf(card("a", ""","awaiting":"answer""""))).gone)
        assertTrue(watch.observe(listOf(card("a"))).notices.single().reply)
    }

    @Test
    fun anEndedCardIsNotNewsAndItsNotificationGoes() {
        val watch = learned(card("a"))
        val news = watch.observe(listOf(card("a", ""","ended":{"how":"ended","at":1764000000000}""")))
        assertTrue(news.notices.isEmpty())
        assertEquals(listOf("a"), news.gone)
    }

    @Test
    fun aCardTheCaptainSawIsNotNewsAndItsNotificationGoes() {
        val seen = learned().observe(listOf(card("a", ""","currentUpdateSeen":true""")))
        assertTrue(seen.notices.isEmpty())
        assertEquals(listOf("a"), seen.gone)
    }

    @Test
    fun aCardPutAsideIsNotNews() {
        assertTrue(learned().observe(listOf(card("a", ""","minimized":true"""))).notices.isEmpty())
    }

    @Test
    fun aCardThatLeftTheStackHasNothingLeftToSay() {
        val watch = learned(card("a"), card("b"))
        assertEquals(listOf("a"), watch.observe(listOf(card("b"))).gone)
    }

    @Test
    fun aReloadLearnsAgainSoWhatItFindsIsOldNews() {
        val watch = learned(card("a"))
        watch.forget()
        assertTrue(watch.observe(listOf(card("a"), card("b"))).notices.isEmpty())
    }

    @Test
    fun aCardWithAMergeButtonAsksToMerge() {
        assertEquals(PhoneAsk.ReadyToMerge, learned().observe(listOf(card("a", actions = merge))).notices.single().ask)
        assertEquals("Ready to merge", learned().observe(listOf(card("a", actions = merge))).notices.single().title)
    }

    @Test
    fun theOlderSettleMergeAndRequestMergeReadAsAMerge() {
        val settle = """[{"id":"m","label":"Merge","effect":{"kind":"settle","mode":"merge"}}]"""
        val request = """[{"id":"m","label":"Merge","effect":{"kind":"request_merge","review":"r-1"}}]"""
        assertEquals(PhoneAsk.ReadyToMerge, learned().observe(listOf(card("a", actions = settle))).notices.single().ask)
        assertEquals(PhoneAsk.ReadyToMerge, learned().observe(listOf(card("a", actions = request))).notices.single().ask)
    }

    @Test
    fun aStoryNoteMergesOnItsOwn() {
        val story = card("a", ""","risk":{"blast":{"level":"low","why":"narrow"}}""")
        assertEquals(PhoneAsk.MergesOnItsOwn, learned().observe(listOf(story)).notices.single().ask)
    }

    @Test
    fun theOtherCardsAskByTheirKind() {
        val asks = learned().observe(listOf(
            card("decision", actions = choose),
            card("note"),
            card("attention", actions = choose, author = "host"),
        )).notices.associate { it.cardId to it.ask }
        assertEquals(mapOf("decision" to PhoneAsk.Decision, "note" to PhoneAsk.Note, "attention" to PhoneAsk.Attention), asks)
    }

    private fun thread(vararg messages: String) = PhoneJson.parse("""{"cardId":"a","messages":[${messages.joinToString(",")}]}""")

    @Test
    fun aReplyNamesTheAuthorsAnswerUnderTheCaptainsNewestReply() {
        val thread = thread(
            """{"who":"captain","text":"Can it wait?"}""",
            """{"who":"crewmate","text":"Old answer"}""",
            """{"who":"captain","text":"And now?"}""",
            """{"who":"host","text":"Card revised"}""",
            """{"who":"crewmate","text":"  Yes,\n it can wait until Friday. ","revision":null}""",
            """{"who":"crewmate","text":"revised","revision":{"n":2}}""",
        )
        val notice = PhoneCardNotice("a", reply = true, ask = PhoneAsk.Reply, name = "Footer fix").answered(thread)
        assertEquals("Yes, it can wait until Friday.", notice.answer)
        assertEquals("Reply", notice.title)
        assertEquals("Footer fix\nYes, it can wait until Friday.", notice.body)
    }

    @Test
    fun aReplyAnsweredOnlyByARevisionNamesNoAnswer() {
        assertNull(PhoneCardNotice.authorAnswer(thread("""{"who":"captain","text":"Can it wait?"}""", """{"who":"host","text":"Card revised"}""")))
    }

    @Test
    fun aLongBodyIsCutAtAWholeWordWithAnEllipsis() {
        val body = PhoneCardNotice("a", false, PhoneAsk.Note, "Footer fix", "word ".repeat(200)).body
        // 11 characters of name and line break, then whole words of 5 each leave room for 4 letters of the next: 595 and the ellipsis.
        assertEquals(596, body.length)
        assertTrue(body.endsWith("word…"))
    }
}
