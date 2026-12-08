package com.getinfinitary.android.tasks

import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.R
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A long press on a Tasks row offers the Mac's task board menu for that row with what its Tasks panel row shows at rest.
 * Replays PhoneRowMoves.generated.json, the desktop's own reading of one row in each state (`boardMenuOf`, `boardMoveOf`,
 * `rowStartOf`, `rowControlsOf`, `dropAskOf`) recorded by scripts/generate-phone-scene.ts, with the assertions of the
 * iPhone's PhoneRowMovesTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
class RowMovesTest {
    private val words = ApplicationProvider.getApplicationContext<android.content.Context>().words
    private val recorded = fixture("PhoneRowMoves.generated.json")
    private val readings = recorded.getJSONArray("readings").objectList()

    /** A phone move in the Mac's shape, so the two compare field by field. */
    private fun shape(move: RowMoves.Move): Map<String, String> = when (move) {
        is RowMoves.Move.None -> mapOf("kind" to "none", "text" to move.text)
        is RowMoves.Move.Refused -> mapOf("kind" to "refused", "text" to move.text)
        is RowMoves.Move.Now -> mapOf("kind" to "now", "op" to move.op, "text" to move.text, "done" to move.done)
        is RowMoves.Move.Ask -> mapOf("kind" to "ask", "op" to move.op, "sentence" to move.sentence, "confirm" to move.confirm)
        is RowMoves.Move.Card -> mapOf("kind" to "card", "cardId" to move.cardId, "text" to move.text)
    }

    private fun shape(move: JSONObject): Map<String, String> =
        listOf("kind", "text", "op", "done", "sentence", "confirm", "cardId").mapNotNull { key -> move.text(key)?.let { key to it } }.toMap()

    private fun lane(reading: JSONObject, row: BoardTask): RowMoves.Lane? =
        if (reading.getString("lane") == "earlier") RowMoves.Lane.Earlier else RowMoves.lane(row)

    private fun entries(items: List<RowMoves.Item>) = items.mapNotNull { (it as? RowMoves.Item.Of)?.entry }

    // PhoneRowMovesTests.eachRowOffersTheMacsMoves.
    @Test
    fun eachRowOffersTheMacsMoves() {
        assertTrue(readings.size > 20)
        val replay = Replay()
        for (reading in readings) {
            val name = reading.getString("name")
            val row = BoardTask.of(reading.getJSONObject("row"))
            val lane = lane(reading, row)
            replay.expect("$name: the lane", reading.getString("lane"), lane?.id)
            if (lane == null) continue
            val menu = RowMoves.menu(words, row, lane)
            val want = reading.getJSONArray("menu").objectList()
            replay.expect("$name: the menu's entries", want.size, menu.size)
            for ((item, wanted) in menu.zip(want)) {
                when (item) {
                    RowMoves.Item.Separator -> replay.expect("$name: a line before Drop task", wanted.flag("separator") == true)
                    is RowMoves.Item.Of -> {
                        val entry = item.entry
                        replay.expect("$name: the entry", wanted.text("id"), entry.id.id)
                        replay.expect("$name: ${entry.id} is named", wanted.text("label"), entry.label)
                        replay.expect("$name: what ${entry.label} does, or why it cannot", wanted.text("detail"), entry.detail)
                        replay.expect("$name: whether ${entry.label} can run", wanted.flag("disabled") ?: false, entry.disabled)
                        replay.expect("$name: ${entry.label}'s tone", wanted.flag("danger") ?: false, entry.danger)
                        replay.expect("$name: where ${entry.label} moves it", wanted.text("target"), entry.target?.id)
                    }
                }
            }
            val moves = reading.getJSONObject("moves")
            for (target in moves.keys()) {
                val move = RowMoves.move(words, row, lane, RowMoves.Target.byId(target) ?: error("$name: no target $target"))
                replay.expect("$name: moving it to $target", shape(moves.getJSONObject(target)), shape(move))
            }
            val start = RowMoves.rowStart(words, row)
            val wantStart = reading.obj("rowStart")
            replay.expect("$name: the row's Start", wantStart?.text("label"), start?.label)
            replay.expect("$name: why the row's Start cannot start", wantStart?.text("reason"), start?.reason)
        }
        replay.done()
    }

    // PhoneRowMovesTests.theLongPressOffersWhatTheMacsRowShowsAtRest: in every state the phone reads what the Mac's Tasks
    // panel row shows at rest where it lists (`rowControlsOf`), and the long press offers each of it as that row does,
    // keeps Open record on every row with a task, and keeps every other move the board's menu offers.
    @Test
    fun theLongPressOffersWhatTheMacsRowShowsAtRest() {
        val replay = Replay()
        // A control the Mac's row gains must reach the long press too, so the phone knows every kind the Mac records.
        for (reading in readings) {
            replay.expect("${reading.getString("name")}: the Mac's row shows only what the long press offers",
                setOf("start", "pin"), reading.getJSONObject("controls").keys().asSequence().toSet())
        }
        replay.expect("A pinned Done or Dropped row is read", readings.any {
            it.getJSONArray("menu").length() == 0 && it.getJSONObject("controls").text("pin") == "unpin"
        })
        for (reading in readings) {
            val name = reading.getString("name")
            val row = BoardTask.of(reading.getJSONObject("row"))
            val wantControls = reading.getJSONObject("controls")
            val wantStart = wantControls.obj("start")
            // Where the row lists on the phone: its group, or its state's group under Pinned (`Part.home`).
            val group = reading.getString("group")
            val home = NowGroup.byId(if (group == "pinned") reading.text("home") ?: "" else group)
            val controls = RowMoves.rowControls(words, row, home)
            replay.expect("$name: the row's Start", wantStart?.text("label"), controls.start?.label)
            replay.expect("$name: why the row's Start cannot start", wantStart?.text("reason"), controls.start?.reason)
            replay.expect("$name: the row's pin", wantControls.text("pin"), controls.pin?.id)
            val press = RowMoves.longPress(words, row, lane(reading, row), controls)
            val entries = entries(press)
            replay.expect("$name: Open record comes first",
                entries.firstOrNull()?.id == RowMoves.Entry.Id.Open && entries.firstOrNull()?.label == RowMoves.openLabel(words))
            if (wantStart != null) {
                val entry = entries.firstOrNull { it.id == RowMoves.Entry.Id.RowStart }
                replay.expect("$name: the row's Start", entry != null)
                if (entry != null) {
                    val reason = wantStart.text("reason")
                    replay.expect("$name: Start, or Try again after a start that failed", wantStart.text("label"), entry.label)
                    replay.expect("$name: dim exactly when the Mac's row says it cannot start", reason != null, entry.disabled)
                    replay.expect("$name: the Mac's reason, or that it starts at once as the board's moves say",
                        reason ?: words(R.string.phoneRowMoveRowStartDetail), entry.detail)
                }
                replay.expect("$name: one Start, the row's, in Start now's place", entries.none { it.id == RowMoves.Entry.Id.Start })
            } else {
                replay.expect("$name: the Mac's row shows no Start", entries.none { it.id == RowMoves.Entry.Id.RowStart })
            }
            val pins = entries.filter { it.id == RowMoves.Entry.Id.Pin }.map { it.label }
            when (wantControls.text("pin")) {
                "pin" -> replay.expect("$name: Pin, once", listOf(words(R.string.taskPinPin)), pins)
                "unpin" -> replay.expect("$name: Unpin, once", listOf(words(R.string.taskPinUnpin)), pins)
                else -> replay.expect("$name: nothing to pin", emptyList<String>(), pins)
            }
            val menu = reading.getJSONArray("menu").objectList()
            val board = menu.mapNotNull { item -> item.text("id")?.takeUnless { it == "start" && wantStart != null } }
            val added = setOf(RowMoves.Entry.Id.Open, RowMoves.Entry.Id.RowStart, RowMoves.Entry.Id.Pin)
            replay.expect("$name: the board's moves, in order", board, entries.map { it.id.id }.filter { it in board })
            replay.expect("$name: nothing else", entries.all { it.id.id in board || it.id in added })
            replay.expect("$name: the line before Drop task", menu.count { it.flag("separator") == true }, press.count { it == RowMoves.Item.Separator })
        }
        replay.done()
    }

    // PhoneRowMovesTests.dropTaskAsksInTheRecordsWords.
    @Test
    fun dropTaskAsksInTheRecordsWords() {
        val drops = recorded.getJSONArray("drops").objectList()
        assertTrue(drops.size > 4)
        val replay = Replay()
        for (drop in drops) {
            val name = drop.getString("name")
            val effects = drop.obj("effects")?.let { BoardTask.of(JSONObject().put("dropEffects", it)).dropEffects }
            val want = drop.getJSONObject("ask")
            when (val ask = RowMoves.dropAsk(words, drop.getString("key"), effects)) {
                is RowMoves.DropAsk.Ask -> {
                    replay.expect("$name: it asks", "ask", want.text("kind"))
                    replay.expect("$name: the question", want.text("sentence"), ask.sentence)
                    val review = want.obj("review")?.let { r -> r.keys().asSequence().associateWith { r.getJSONArray(it).textList() } }
                    replay.expect("$name: the review the host checks again", review, ask.review)
                }
                is RowMoves.DropAsk.Refused -> {
                    replay.expect("$name: it refuses", "refused", want.text("kind"))
                    replay.expect("$name: why it cannot be dropped", want.text("text"), ask.text)
                }
            }
        }
        replay.done()
    }
}
