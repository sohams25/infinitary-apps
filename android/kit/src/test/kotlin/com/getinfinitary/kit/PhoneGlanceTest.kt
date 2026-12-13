package com.getinfinitary.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Home Screen widget's record, read from the board the desktop records for the project filter
 * (`PhoneProjectFocus.generated.json`), so the widget's counts are read against the counts that fixture's own test owns,
 * and where its taps lead. The iPhone's `PhoneGlanceTests`, on the same recording.
 */
class PhoneGlanceTest {
    private val home: JsonElement by lazy { iosFixture("PhoneProjectFocus.generated.json") }
    private val mac = PhoneGlance.Computer("9f2c41d0", "Studio")
    private val stage by lazy { PhoneCard.list(home["cards"]!!) }

    /** The fixture's board with each named task's fields replaced. */
    private fun board(changing: Map<String, Map<String, JsonElement>> = emptyMap()): PhoneBoard {
        val board = home["board"] as JsonObject
        val tasks = board["tasks"].list.map { JsonObject((it as JsonObject) + (changing[it["id"].text].orEmpty())) }
        return PhoneBoard.read(JsonObject(board + ("tasks" to JsonArray(tasks))))
    }

    private fun record(board: PhoneBoard = board(), stage: List<PhoneCard> = this.stage) = PhoneGlance.of(mac, board, stage, 1, null)

    // The counts match the app's (the Filter's totals), the cards are Home's stage in order, and the working tasks are
    // the ones those counts call working; the limits are four cards and three tasks.
    @Test fun theRecordHoldsWhatHomeShows() {
        val pills = home["pills"]
        val record = record()
        assertEquals(mac, record.computer)
        assertEquals(pills["waiting"].whole, record.waiting)
        assertEquals(pills["working"].whole, record.working)
        // Four tasks wait, but Home holds seven cards open: "+N more" counts the cards, not the tasks.
        assertEquals(7, record.open)
        assertEquals(
            listOf(
                PhoneGlance.Card("card-1", "t-1", "INF-1", "Answer the harbour master", PhoneGlance.Ask.note, "Infinitary"),
                PhoneGlance.Card("card-5", "t-5", "HAR-5", "Relight the lamp", PhoneGlance.Ask.note, "Harbour"),
                PhoneGlance.Card("card-fm", null, null, "First mate's note", PhoneGlance.Ask.note, null),
                PhoneGlance.Card("card-6", "t-6", "HAR-6", "Ring the bell", PhoneGlance.Ask.note, "Harbour"),
            ),
            record.cards,
        )
        // Six crew work now, every task last written at the same moment, so the board's order holds for the three kept.
        assertEquals(listOf("t-2", "t-4", "t-7"), record.tasks.map { it.id })
        assertEquals(PhoneGlance.Task("t-2", "INF-2", "Port the row's word"), record.tasks.first())
    }

    // Home keeps a card its author ended until it is put aside, but the widget names only cards that still wait, and
    // counts only those under "+N more".
    @Test fun anEndedCardIsLeftOut() {
        val ended = stage.map { if (it.id == "card-5") it.with("ended", PhoneJson.obj("line" to JsonPrimitive("Done."), "at" to JsonPrimitive(1))) else it }
        val record = record(stage = ended)
        assertEquals(listOf("card-1", "card-fm", "card-6", "card-7"), record.cards.map { it.id })
        assertEquals(6, record.open)
    }

    // The most recently written working tasks come first; the board's order breaks only a tie.
    @Test fun theNewestWorkingTasksComeFirst() {
        val record = record(board(mapOf("t-7" to mapOf("updatedAt" to JsonPrimitive(1_793_984_400_000)), "t-4" to mapOf("updatedAt" to JsonPrimitive(1_793_984_390_000)))))
        assertEquals(listOf("t-7", "t-4", "t-2"), record.tasks.map { it.id })
    }

    // The captain's "ember counts crew working now, cyan the rest": a crewmate waiting for its checks (t-13) or with
    // nothing continuing (t-3) is idle, so it never takes a working row or counts as working, however recently written.
    @Test fun anIdleCrewmateTakesNoWorkingRow() {
        val record = record(board(mapOf("t-13" to mapOf("updatedAt" to JsonPrimitive(1_793_984_400_000)), "t-3" to mapOf("updatedAt" to JsonPrimitive(1_793_984_390_000)))))
        assertEquals(listOf("t-2", "t-4", "t-7"), record.tasks.map { it.id })
        assertEquals(6, record.working)
    }

    // A task resting at Working's end, waiting on others or put off by you, is not working in the counts either.
    @Test fun aRestingTaskTakesNoWorkingRow() {
        val record = record(board(mapOf("t-11" to mapOf("updatedAt" to JsonPrimitive(1_793_984_400_000)), "t-12" to mapOf("updatedAt" to JsonPrimitive(1_793_984_390_000)))))
        assertEquals(listOf("t-2", "t-4", "t-7"), record.tasks.map { it.id })
        assertEquals(home["pills"]["working"].whole, record.working)
    }

    // The fixture waits on four tasks and works six now, so one task closed tells the waiting total from the working one.
    @Test fun theCountsAreWaitingThenWorking() {
        val record = record(board(mapOf("t-7" to mapOf("status" to JsonPrimitive("done"), "closedAt" to JsonPrimitive(1_793_984_400_000)))))
        assertEquals(4, record.waiting)
        assertEquals(5, record.working)
    }

    // The widget words what a card asks: a merge, a decision among buttons, or a note to read.
    @Test fun aCardSaysWhatItAsks() {
        fun card(vararg actions: String) = PhoneCard.read(PhoneJson.obj(
            "id" to JsonPrimitive("c"), "title" to JsonPrimitive("Card"), "author" to JsonPrimitive("crewmate"), "body" to JsonPrimitive("<p>.</p>"),
            "actions" to JsonArray(actions.map { PhoneJson.obj("id" to JsonPrimitive(it), "label" to JsonPrimitive(it),
                "effect" to if (it == "merge") PhoneJson.obj("kind" to JsonPrimitive("merge"), "after" to JsonPrimitive("close")) else null) }),
        ))
        assertEquals(PhoneGlance.Ask.merge, PhoneGlance.ask(card("merge", "later")))
        assertEquals(PhoneGlance.Ask.decision, PhoneGlance.ask(card("red", "green")))
        assertEquals(PhoneGlance.Ask.note, PhoneGlance.ask(card()))
    }

    // A size draws up to its limit of cards and names how many more Home holds open beyond them; a note waiting with no
    // task still lists, since the headline counts tasks, never the cards.
    @Test fun aSizeNamesTheCardsBeyondItsLimit() {
        val record = record()
        assertEquals(PhoneGlance.Shown(record.cards.take(2), 5), record.shown(2))
        assertEquals(PhoneGlance.Shown(record.cards, 3), record.shown(PhoneGlance.CARD_LIMIT))
        assertEquals(true, record.copy(waiting = 0).listsCards)
        assertEquals(false, record.copy(waiting = 0, cards = emptyList(), open = 0).listsCards)
    }

    // The record is read back only at its own version, and a phone that shows no computer names none.
    @Test fun theRecordIsReadOnlyAtItsOwnVersion() {
        val record = record()
        assertEquals(record, PhoneGlance.decode(record.encode()))
        assertNull(PhoneGlance.decode(record.copy(v = 2).encode()))
        assertNull(PhoneGlance.decode("not a record"))
        val none = PhoneGlance.decode(PhoneGlance.none(5, null).encode())!!
        assertNull(none.computer)
        assertEquals(0, none.waiting + none.working + none.open + none.cards.size + none.tasks.size)
    }

    // The links carry ids only and open the card, the task, Home ready to type, or Home.
    @Test fun theLinksCarryIdsOnly() {
        assertEquals("infinitary://open/card/card-1?computer=9f2c41d0", PhoneGlanceLink.Card("card-1", "9f2c41d0").url)
        assertEquals("infinitary://open/task/t-2?computer=9f2c41d0", PhoneGlanceLink.Task("t-2", "9f2c41d0").url)
        assertEquals("infinitary://open/message", PhoneGlanceLink.Message.url)
        assertEquals("infinitary://open/home", PhoneGlanceLink.Home.url)
        for (link in listOf(PhoneGlanceLink.Card("a/b?c d+e", "9f2c41d0"), PhoneGlanceLink.Task("t-2", "9f2c41d0"), PhoneGlanceLink.Message, PhoneGlanceLink.Home)) {
            assertEquals(link.url, link, PhoneGlanceLink.parse(link.url))
        }
    }

    @Test fun otherLinksAreNotTheWidgets() {
        for (text in listOf(
            "infinitary://join?pin=9f2c41d0", "infinitary://open/card/card-1", "infinitary://open/card?computer=9f2c41d0",
            "infinitary://open/card/card-1?computer=", "infinitary://open/card/a/b?computer=9f2c41d0", "infinitary://open/settings",
            "https://open/home", "infinitary://elsewhere/home", "infinitary://open/card/%zz?computer=9f2c41d0",
        )) assertNull(text, PhoneGlanceLink.parse(text))
    }
}
