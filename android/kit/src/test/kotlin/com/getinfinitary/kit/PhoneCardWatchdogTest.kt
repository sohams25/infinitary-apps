package com.getinfinitary.kit

import com.getinfinitary.kit.PhoneCardWatchdog.Look
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The card watchdog counts only once a card's body can answer (docs/ios.md, "Cards"; the iPhone's `CardWatchdogTests`,
 * whose readings are the iPad cards journey's late picture card and the join part's card after a long trip away).
 */
class PhoneCardWatchdogTest {
    @Test fun aBodyStillLoadingOnABusyDeviceIsNeverStalled() {
        val watch = PhoneCardWatchdog()
        repeat(10) { assertEquals(Look.Wait, watch.look(shown = false)) }
        assertEquals(Look.Ping(1), watch.look(shown = true))
        assertEquals(Look.Ping(2), watch.look(shown = true))
        watch.pageAnswered(1); watch.pageAnswered(2)
        watch.bodyReady()
        assertEquals(Look.Ping(3), watch.look(shown = true))
        watch.bodyAnswered(3)
        assertEquals(Look.Ping(4), watch.look(shown = true))
    }

    @Test fun aPageThatStopsAnsweringBeforeItsBodyIsReadyIsStalled() {
        val watch = PhoneCardWatchdog()
        assertEquals(Look.Ping(1), watch.look(shown = true))
        watch.pageAnswered(1)
        assertEquals(Look.Ping(2), watch.look(shown = true))
        assertEquals(Look.Ping(3), watch.look(shown = true))
        assertEquals(Look.Ping(4), watch.look(shown = true))
        assertEquals(Look.Stalled, watch.look(shown = true))
    }

    @Test fun aLoadedPageTheEngineIsStillStartingIsNeverStalled() {
        val watch = PhoneCardWatchdog()
        repeat(10) { assertEquals(Look.Wait, watch.look(shown = false)) }
        for (seq in 1..4) assertEquals(Look.Ping(seq), watch.look(shown = true))
        watch.pageMounted()
        for (seq in 1..4) watch.pageAnswered(seq)
        watch.bodyReady()
        assertEquals(Look.Ping(5), watch.look(shown = true))
        watch.bodyAnswered(5)
        assertEquals(Look.Ping(6), watch.look(shown = true))
    }

    @Test fun aPageThatStopsAnsweringOnceItMountsIsStalled() {
        val watch = PhoneCardWatchdog()
        assertEquals(Look.Ping(1), watch.look(shown = true))
        watch.pageMounted()
        assertEquals(Look.Ping(2), watch.look(shown = true))
        assertEquals(Look.Ping(3), watch.look(shown = true))
        assertEquals(Look.Stalled, watch.look(shown = true))
    }

    @Test fun aSlowAnswerIsStillAnAnswer() {
        val watch = PhoneCardWatchdog()
        watch.look(shown = true); watch.bodyReady()
        for (seq in 2..9) {
            assertEquals(Look.Ping(seq), watch.look(shown = true))
            // Each answer arrives a look late, as a busy body's does, and never lets three looks pass unheard.
            watch.bodyAnswered(seq - 1)
        }
    }
}
