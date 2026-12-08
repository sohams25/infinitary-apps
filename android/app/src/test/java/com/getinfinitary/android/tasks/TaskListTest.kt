package com.getinfinitary.android.tasks

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The phone's Tasks list reads as the Mac's Tasks panel. Replays PhoneTaskList.generated.json, the desktop panel's own
 * reading of one board (`rowsOf`, `earlierRowsOf`, `wordOf`, `trailingOf`, the folding headers' counts, `tagChipsOf`,
 * `carriesTag` and `NowFilter.projectId`) recorded by scripts/generate-phone-scene.ts, with the assertions of the
 * iPhone's PhoneTaskListTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
class TaskListTest {
    private val words = ApplicationProvider.getApplicationContext<android.content.Context>().words
    private val readings = fixture("PhoneTaskList.generated.json").getJSONArray("readings").objectList()

    // PhoneTaskListTests.theListReadsAsTheMacsTasksPanel.
    @Test
    fun theListReadsAsTheMacsTasksPanel() {
        assertEquals(13, readings.size)
        val replay = Replay()
        for (reading in readings) {
            val name = reading.getString("name")
            val list = TaskList(
                words, Board.of(reading.getJSONObject("board")), emptyList(), query = reading.getString("query"), tag = reading.text("tag"),
                earlier = reading.getJSONArray("earlier").objectList().map(BoardTask::of), project = reading.text("project"),
            )
            val chips = reading.getJSONArray("chips").objectList().map { TaskList.TagChip(it.text("id"), it.text("name") ?: "", it.num("count")?.toInt()) }
            replay.expect("$name: the tag row", chips, list.tagChips)
            val sections = reading.getJSONArray("sections").objectList()
            replay.expect("$name: the groups that show", sections.map { it.getString("section") }, list.parts.map { it.section.id })
            for ((part, expected) in list.parts.zip(sections)) {
                val section = "$name ${expected.getString("section")}"
                replay.expect("$section: whether it folds", expected.getBoolean("folds"), part.section.folds)
                replay.expect("$section: its count", expected.getInt("count"), part.count)
                replay.expect("$section: its new count", expected.text("newWords"), part.newWords(words))
                replay.expect("$section: its failed count", expected.text("failedWords"), part.failedWords(words))
                val rows = expected.getJSONArray("rows").objectList()
                replay.expect("$section: the order", rows.map { it.getString("key") }, part.rows.map { it.task.key })
                for ((row, want) in part.rows.zip(rows)) {
                    val key = want.getString("key")
                    replay.expect("$key: its depth", want.getInt("depth"), row.depth)
                    replay.expect("$key: where it rests", want.text("rest"), row.rest?.id)
                    replay.expect("$key: its word", want.text("word"), TaskList.word(words, row.task))
                    val trailing = want.getJSONObject("trailing")
                    replay.expect("$key: its trailing words",
                        TaskList.Trailing(trailing.getBoolean("outOfReach"), trailing.getBoolean("connecting"), trailing.getString("reach")),
                        list.trailing(words, row.task))
                    replay.expect("$key: its wait line", want.text("wait"), part.waitLine(row.task))
                    // A pinned row keeps what its home gives it, a backlog row's Start among them.
                    replay.expect("$key: its home", want.text("home"), part.home(row.task)?.id)
                    val status = TaskFacts.status(words, row.task, now = reading.getDouble("now"))
                    replay.expect("$key: its mark", want.text("mark"), status.mark)
                    replay.expect("$key: its reason", want.text("reason"), status.reason)
                }
            }
        }
        replay.done()
    }

    // PhoneTaskListTests.eachRestsSublineSitsAboveItsFirstRow (INF-7344): each rest's sub-line sits above its first row in
    // Working, waiting on others before put off by you, as the Mac's `restStartsOf` places it.
    @Test
    fun eachRestsSublineSitsAboveItsFirstRow() {
        val reading = readings.first { it.getString("name") == "tasks resting at Working's end" }
        val list = TaskList(words, Board.of(reading.getJSONObject("board")), emptyList())
        val working = list.parts.first { it.section == TaskList.Section.Group(NowGroup.Working) }
        val starts = working.rows.mapNotNull { row -> working.restStart(row)?.let { row.task.key to it } }
        assertEquals(listOf("INF-2950", "INF-2951"), starts.map { it.first })
        assertEquals(listOf(TaskList.Rest.Others, TaskList.Rest.You), starts.map { it.second })
    }
}
