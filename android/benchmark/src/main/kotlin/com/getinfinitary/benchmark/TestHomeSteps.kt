package com.getinfinitary.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.getinfinitary.testhome.TestHome
import java.util.regex.Pattern

/** The Macrobenchmark journeys' steps on the shared test home (`TestHome`): joining it and clearing Home's stage. */
object TestHomeSteps {
    const val PACKAGE = "com.getinfinitary.app"

    private var joined = false

    /**
     * Opens the join link and accepts the app's question, which joins the test home; a joined app shows Home at once.
     * The link's key joins once, so later iterations find the app already joined. Fails when Home never shows: a
     * journey that stopped at the join screen would time and profile the wrong screen.
     */
    fun MacrobenchmarkScope.join() {
        // Opened as a browser opens it, in a new task only: startActivityAndWait also clears the task, and the app then
        // stays backgrounded after the join (the old window's stop lands after the new one's start).
        // No shell reads the command: it splits on spaces, so the link goes unquoted, `&` and all.
        device.executeShellCommand("am start -W -a android.intent.action.VIEW -d ${TestHome.joinLink} $PACKAGE")
        // The question's title is "Join <host>?"; its button reads "Join <host>", a label inside the clickable button.
        val question = device.wait(Until.findObject(By.text(Pattern.compile("Join [^?]+"))), 5_000)
        // An app still joined to an earlier test home opens that home's Home without asking, out of reach, and every
        // journey would then time an empty scene and a card row that never comes.
        check(joined || question != null) { "The app never asked to join this test home: uninstall it before the run" }
        question?.click()
        joined = true
        check(device.wait(Until.hasObject(By.res("settings-button")), 15_000)) { "Home never showed after joining" }
    }

    /** Answers the card on the stage with its Got it, leaving the stage to the crew scene. */
    fun MacrobenchmarkScope.clearStage() {
        repeat(4) {
            val gotIt = device.wait(Until.findObject(By.text("Got it")), 3_000) ?: return
            gotIt.click()
            device.waitForIdle()
        }
    }
}
