package com.getinfinitary.android.net

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The goal's "reconnects with catch-up": the phone's place in the computer's numbered pushes, by docs/connection.md,
 * "The handshake and the numbering" and "Catching up". Welcomes are shaped as `homeFrameSchema` in
 * src/shared/connection.ts says a computer sends them.
 */
@RunWith(RobolectricTestRunner::class)
class NumberingTest {
    private fun welcome(epoch: String, seq: Long, catchUp: String) =
        JSONObject().put("t", "welcome").put("protocolVersion", "16.0.0").put("epoch", epoch).put("seq", seq).put("catchUp", catchUp)

    @Test
    fun aFirstHelloNamesNoPlace() {
        assertNull(Numbering().cursor())
    }

    @Test
    fun aReloadStartsAtTheWelcomesNewestPush() {
        val numbering = Numbering()
        assertEquals(Numbering.CatchUp.Reload, numbering.welcome(welcome("e1", 219, "reload")))
        assertEquals("""{"epoch":"e1","seq":219}""", numbering.cursor().toString())
        assertTrue(numbering.caughtUp)
    }

    @Test
    fun aReplayKeepsThePlaceHeldAndMovesWithEachReplayedPush() {
        val numbering = Numbering()
        numbering.welcome(welcome("e1", 219, "reload"))
        assertEquals(Numbering.CatchUp.Replay, numbering.welcome(welcome("e1", 222, "replay")))
        assertFalse(numbering.caughtUp)
        assertTrue(numbering.push(220))
        assertTrue(numbering.push(221))
        // A connection that drops here replays the rest: the hello names the last push held.
        assertEquals("""{"epoch":"e1","seq":221}""", numbering.cursor().toString())
        assertTrue(numbering.push(222))
        assertTrue(numbering.caughtUp)
    }

    @Test
    fun aPushThatSkipsANumberDropsThePlaceSoTheNextWelcomeReloads() {
        val numbering = Numbering()
        numbering.welcome(welcome("e1", 10, "reload"))
        assertFalse(numbering.push(12))
        assertNull(numbering.cursor())
        // Once the place is dropped nothing after it counts until a welcome gives a new one.
        assertFalse(numbering.push(13))
    }

    @Test
    fun aWelcomeWithoutNumberingIsNotOneThePhoneReads() {
        assertNull(Numbering().welcome(JSONObject().put("t", "welcome").put("seq", 3).put("catchUp", "replay")))
        assertNull(Numbering().welcome(welcome("e1", 3, "resume")))
    }

    @Test
    fun aWelcomeOfAnotherEpochStartsAfresh() {
        val numbering = Numbering()
        numbering.welcome(welcome("e1", 40, "reload"))
        numbering.welcome(welcome("e2", 3, "reload"))
        assertEquals("""{"epoch":"e2","seq":3}""", numbering.cursor().toString())
        assertTrue(numbering.push(4))
    }
}
