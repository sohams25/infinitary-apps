package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The computer's own update as the phone reads and starts it (`inf:home-update:*`, the frozen shape in
 * src/shared/homeUpdate.ts), as the iPhone's `PhoneHomeUpdateTests` hold it: the phone sees the update and presses
 * Update or Update later, even while it only reads across a version split.
 */
class PhoneHomeUpdateTest {
    private val offered = PhoneHomeUpdate("0.7.2-alpha.585", "0.7.2-alpha.590", "offered", stoppedTasks = listOf("Fix the footer", "Plan the release"), stoppedJobs = 1)

    @Before fun words() = EnglishWords.use()

    /** The computer's answer, as `src/shared/homeUpdate.ts` shapes it, reads whole. */
    @Test fun readsTheComputersAnswer() {
        val answer = PhoneJson.parse(
            """{"version":"0.7.2-alpha.585","channel":"alpha","offered":"0.7.2-alpha.590","step":"offered","waitingFor":[],"stops":{"tasks":["Fix the footer","Plan the release"],"jobs":1},"problem":null}""",
        )
        assertEquals(offered, PhoneHomeUpdate.of(answer))
        assertNull("An answer with no step is none", PhoneHomeUpdate.of(PhoneJson.parse("""{"version":"0.7.2"}""")))
    }

    @Test fun offersOnlyWhatTheComputerInstallsFromAfar() {
        assertTrue(offered.offersUpdate && !offered.offersLater)
        assertEquals("Mac mini has 0.7.2-alpha.590 ready.", offered.line("Mac mini"))
        val elsewhere = PhoneHomeUpdate("0.7.2-alpha.585", null, "elsewhere", problem = "This copy is updated at the computer itself, not from afar.")
        assertFalse(elsewhere.offersUpdate)
        assertEquals(elsewhere.problem, elsewhere.line("Mac mini"))
        val saving = PhoneHomeUpdate("0.7.2-alpha.585", "0.7.2-alpha.590", "saving", waitingFor = listOf("Fix the footer"))
        assertTrue(saving.offersLater && !saving.offersUpdate && saving.aboutToRestart && saving.underWay)
        assertEquals("Saving work on Mac mini. Waiting for Fix the footer to finish what is running.", saving.line("Mac mini"))
        val failed = PhoneHomeUpdate("0.7.2-alpha.585", "0.7.2-alpha.590", "failed", problem = "No disk space.")
        assertTrue("A failed try offers Update again", failed.offersUpdate)
        assertEquals("The update on Mac mini did not finish. No disk space.", failed.line("Mac mini"))
    }

    @Test fun confirmsAgainstTheWorkItStops() {
        assertEquals(
            listOf(
                "Running work finishes first, then carries on after the restart: Fix the footer and Plan the release.",
                "Background jobs that stop at the restart: 1.",
                "If the new version does not start, someone needs to be at Mac mini. It cannot be undone from here.",
            ),
            offered.confirmLines("Mac mini"),
        )
        assertEquals("No crewmate is running work there now.", PhoneHomeUpdate("1", "2", "offered").confirmLines("Mac mini").first())
    }

    /** A step this phone does not know shows the version alone and offers nothing. */
    @Test fun showsTheVersionForAStepItDoesNotKnow() {
        val later = PhoneHomeUpdate("0.7.2-alpha.585", "0.7.2-alpha.590", "verifying")
        assertNull(later.line("Mac mini"))
        assertEquals("0.7.2-alpha.585", later.status("Mac mini"))
        assertFalse(later.offersUpdate || later.underWay)
        assertEquals("0.7.2-alpha.585, up to date.", PhoneHomeUpdate("0.7.2-alpha.585", null, "current").status("Mac mini"))
    }

    /** The computer answers by the change's name, or by the major that folds it in. */
    @Test fun knowsWhichComputersAnswer() {
        assertTrue(PhoneHomeUpdate.supported("15.2.0", setOf(PhoneContract.homeUpdate)))
        assertFalse(PhoneHomeUpdate.supported("15.2.0", emptySet()))
        assertTrue(PhoneHomeUpdate.supported("${PhoneContract.homeUpdateFolded}.0.0", emptySet()))
        assertFalse(PhoneHomeUpdate.supported(null, emptySet()))
    }

    /** Update and Update later, with no arguments, are the changes a reading-only phone sends beside plain words. */
    @Test fun sendsTheUpdateAsksWhileReading() {
        assertTrue(PhoneSession.homeUpdateAsk("inf:home-update:install", emptyList()))
        assertTrue(PhoneSession.homeUpdateAsk("inf:home-update:later", emptyList()))
        assertFalse(PhoneSession.homeUpdateAsk("inf:home-update:install", listOf(kotlinx.serialization.json.JsonPrimitive("0.7.2-alpha.590"))))
        assertFalse(PhoneSession.homeUpdateAsk("inf:update:install", emptyList()))
    }
}
