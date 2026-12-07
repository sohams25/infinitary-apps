package com.getinfinitary.android.tasks

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The phone says each task's facts in the desktop's words. Replays PhoneTaskFacts.generated.json, which
 * scripts/generate-phone-scene.ts records from the desktop's `taskFactsOf` and the summary's line, with the assertions of
 * the iPhone's PhoneTaskFactsTests.swift.
 */
@RunWith(RobolectricTestRunner::class)
class TaskFactsTest {
    private val words = ApplicationProvider.getApplicationContext<android.content.Context>().words
    private val sample = fixture("PhoneTaskFacts.generated.json")
    private val cases = sample.getJSONArray("cases").objectList()

    private fun row(name: String) = BoardTask.of(cases.first { it.getString("name") == name }.getJSONObject("row"))

    // PhoneTaskFactsTests.aTaskHandedToTheFirstMateReadsWorking (INF-8452): a task handed to the first mate reads Working;
    // one only assigned waits in the backlog for Start. Either row's dim word is the Mac's `wordOf`: first mate.
    @Test
    fun aTaskHandedToTheFirstMateReadsWorking() {
        val handed = row("handed to the first mate")
        assertEquals("Working · With your first mate", TaskList.state(words, handed))
        assertEquals(NowGroup.Working, handed.group)
        assertEquals("first mate", TaskList.word(words, handed))
        val assigned = row("assigned to the first mate")
        assertEquals("Backlog", TaskList.state(words, assigned))
        assertEquals(NowGroup.Backlog, assigned.group)
        assertEquals("first mate", TaskList.word(words, assigned))
    }

    // PhoneTaskFactsTests.saysEachTaskAsTheDesktopSummaryDoes.
    @Test
    fun saysEachTaskAsTheDesktopSummaryDoes() {
        val now = sample.getDouble("now")
        val modelNames = sample.getJSONObject("modelNames")
        assertTrue(cases.size > 40)
        val replay = Replay()
        for (item in cases) {
            val name = item.getString("name")
            val want = item.getJSONObject("facts")
            val facts = TaskFacts(words, BoardTask.of(item.getJSONObject("row")), { model ->
                modelNames.text(model) ?: model.substringAfter("/", model)
            })
            fun expect(what: String, wanted: Any?, got: Any?) = replay.expect("$name: $what", wanted, got)
            val status = want.getJSONObject("status")
            expect("key", want.text("key"), facts.key)
            expect("title", want.text("title"), facts.title)
            expect("mark", status.text("mark"), facts.status.mark)
            expect("word", status.text("word"), facts.status.word)
            expect("reason", status.text("reason"), facts.status.reason)
            expect("label", want.text("label"), facts.status.label)
            expect("out of reach", status.flag("outOfReach") ?: false, facts.status.outOfReach)
            expect("wait", status.text("wait"), facts.status.wait)
            expect("since", status.num("since"), facts.status.since)
            expect("waits on", status.array("waitsOn")?.textList(), facts.status.waitsOn)
            // The desktop leaves Now and the plan out until the record answers, and reads them null after.
            expect("read", want.has("now"), facts.read)
            val wantNow = want.obj("now")
            expect("now", wantNow?.text("text"), facts.now?.text)
            expect("now at", wantNow?.num("at"), facts.now?.at)
            expect("now age", want.text("nowAge"), facts.now?.let { TaskFacts.relativeAge(words, it.at, now) })
            val wantItems = want.obj("plan")?.array("items")?.objectList()
            expect("plan labels", wantItems?.map { it.text("label") }, facts.plan?.items?.map { it.label })
            expect("plan states", wantItems?.map { it.text("state") }, facts.plan?.items?.map { it.state })
            expect("model", want.text("model"), facts.model)
            expect("tier", want.text("tier"), facts.tier)
            expect("reasoning", want.text("reasoningWords"), facts.reasoning)
            expect("reasoning note", want.text("reason"), facts.reason)
            val delivery = want.obj("delivery")
            expect("delivery", delivery == null, facts.delivery == null)
            val change = delivery?.obj("change")
            expect("change noun", change?.text("noun"), facts.delivery?.change?.noun)
            expect("change label", change?.text("label"), facts.delivery?.change?.label)
            expect("change url", change?.text("url"), facts.delivery?.change?.url)
            val checks = facts.delivery?.checks
            val wantChecks = delivery?.obj("checks")
            expect("checks problem", wantChecks?.text("problem"), checks?.problem)
            expect("checks dot", wantChecks?.text("dot"), checks?.dot)
            expect("checks words", wantChecks?.text("words"), checks?.words)
            expect("checks state", wantChecks?.text("state"), checks?.state)
            expect("checks at", wantChecks?.num("at"), checks?.at)
            val span = wantChecks?.obj("span")
            expect("span start", span?.num("startedAt"), checks?.span?.startedAt)
            expect("span end", span?.num("finishedAt"), checks?.span?.finishedAt)
            expect("span joint", span?.text("joint"), checks?.span?.joint)
            expect("checks span words", want.text("checksWords"), checks?.spanWords(words, now))
            expect("checks state words", want.text("checksStateWords"), checks?.stateWords(words, now))
            expect("checks ago", want.text("checksAgo"), checks?.span?.finishedAt?.let { TaskFacts.checksFinishedAgo(words, it, now) })
            val review = delivery?.obj("review")
            expect("review dot", review?.text("dot"), facts.delivery?.review?.dot)
            expect("review words", review?.text("words"), facts.delivery?.review?.words)
            val plan = facts.plan
            val planWords = want.obj("planWords")
            if (plan == null || plan.items.isEmpty()) {
                expect("no plan words", null, planWords)
                continue
            }
            val counts = TaskFacts.planCounts(plan.items)
            expect("plan count", planWords?.text("count"), "${counts.done} of ${counts.total}")
            expect("plan skipped", planWords?.num("skipped")?.toInt(), counts.skipped)
            expect("plan current", planWords?.text("current"), counts.current ?: if (counts.done == counts.total) "All done" else "Between items")
            expect("plan age", want.text("planAge"), plan.at?.let { TaskFacts.relativeAge(words, it, now) })
            val dots = TaskFacts.planNodes(plan.items)
            val wantDots = want.array("planDots")?.objectList()
            expect("dot labels", wantDots?.map { it.text("label") }, dots.map { it.label })
            expect("dot shorts", wantDots?.map { it.text("short") }, dots.map { it.short })
            expect("dot states", wantDots?.map { it.text("state") }, dots.map { it.state })
            expect("dot groups", wantDots?.map { it.num("group")?.toInt() }, dots.map { it.group })
        }
        replay.done()
    }
}
