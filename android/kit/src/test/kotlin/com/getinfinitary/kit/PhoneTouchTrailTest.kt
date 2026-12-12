package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * INF-5408's goal on the iPhone, held here too: a card swipe's rest is read from the touch sample that first passed the
 * deciding dp and its travel from where the finger landed, so a swipe the app hears late, all at once after a busy main
 * thread, still reads the rest and the way the finger went. The swipes are four an iPhone simulator's card row heard
 * (`PhoneCardRowSwipes.json`), event by event: x in dp at the touch's own time in seconds. The log kept no y, so y stays
 * where the finger landed. The iPhone's `PhoneTouchTrailTests`, on the same recording.
 */
class PhoneTouchTrailTest {
    private class Swipe(val name: String, val landing: PhoneTouchTrail.Sample, val samples: List<PhoneTouchTrail.Sample>)

    private class Expected(val passed: Int, val rested: Double, val travel: Double, val drag: Double, val splits: Int)

    /** Worked out by hand from each swipe's samples, as the iPhone's test works them: which sample first passes 10 dp from the landing and the rest. */
    private val expected = mapOf(
        "fast swipe" to Expected(0, 0.0167, -182.0, -172.0, 1024),
        "press and fast drag, main thread held" to Expected(1, 0.1, -172.6, -162.6, 16384),
        "slow drag, main thread held" to Expected(3, 0.1333, -163.6, -153.6, 8474),
        "slow drag" to Expected(3, 0.1333, 214.0, 204.0, 23479),
    )

    private val swipes: List<Swipe> by lazy {
        iosFixture("PhoneCardRowSwipes.json")["swipes"].list.map { swipe ->
            val landing = swipe["landing"].list.map { it.numeric!! }
            Swipe(
                swipe["name"].text!!, PhoneTouchTrail.Sample(landing[0], 0.0, landing[1]),
                swipe["events"].list.flatMap { it.list }.map { PhoneTouchTrail.Sample(it.list[0].numeric!!, 0.0, it.list[1].numeric!!) },
            )
        }
    }

    /** Each way `count` samples can arrive in order as events, by where each event but the last ends: every way, or with `cuts` only those of at most that many ends. */
    private fun splits(count: Int, cuts: Int?): List<List<Int>> {
        var all = listOf(emptyList<Int>())
        for (end in 1 until count) all = all + all.filter { cuts == null || it.size < cuts }.map { it + end }
        return all
    }

    /**
     * Every way the app could hear each recorded swipe, its samples split into events in order. After each event, as the
     * pan may begin at any of them, the travel is the newest sample's place less the landing's; once the first sample past
     * 10 dp has come the rest is that sample's time less the landing's and the drag the travel less 10 dp the way that
     * sample went, and before then the rest is the time the finger has rested so far and the drag is nothing.
     */
    @Test fun restAndTravelAreTheFingersHoweverItsSamplesArrive() {
        assertEquals(expected.keys, swipes.map { it.name }.toSet())
        for (swipe in swipes) {
            val want = expected.getValue(swipe.name)
            val ways = splits(swipe.samples.size, if (swipe.samples.size > 16) 3 else null)
            assertEquals(swipe.name, want.splits, ways.size)
            val way = if (swipe.samples[want.passed].x < swipe.landing.x) -1 else 1
            for (ends in ways) {
                val trail = PhoneTouchTrail(swipe.landing, 10.0)
                var from = 0
                for (end in ends + swipe.samples.size) {
                    trail.follow(swipe.samples.subList(from, end))
                    val newest = swipe.samples[end - 1]
                    val passed = end > want.passed
                    val rest = if (passed) want.rested else newest.time - swipe.landing.time
                    val drag = if (passed) newest.x - swipe.landing.x - 10.0 * way else 0.0
                    assertTrue(
                        "${swipe.name}, events ending $ends, after the one ending $end: travel ${trail.travelX}, rest ${trail.rested}, drag ${trail.dragX}",
                        abs(trail.travelX - (newest.x - swipe.landing.x)) < 1e-9 && trail.travelY == 0.0 &&
                            abs(trail.rested - rest) < 1e-9 && abs(trail.dragX - drag) < 1e-9 && trail.dragY == 0.0,
                    )
                    from = end
                }
                assertTrue("${swipe.name}, events ending $ends: travel ${trail.travelX}, drag ${trail.dragX}",
                    abs(trail.travelX - want.travel) < 1e-9 && abs(trail.dragX - want.drag) < 1e-9)
            }
        }
    }
}
