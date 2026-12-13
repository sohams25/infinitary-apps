package com.getinfinitary.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import com.getinfinitary.benchmark.TestHomeSteps.clearStage
import com.getinfinitary.benchmark.TestHomeSteps.join
import com.getinfinitary.testhome.TestHome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The goal's frame-timing journeys (INF-10376): "Macrobenchmark journeys record frame timing for an idle 24-crew scene,
 * a card swipe and a Tasks scroll". The scene draws on its own thread, outside Compose's frames, so its journey reads
 * the renderer's own `CrewScene#frame` sections; the others read Compose's frames. Typing in a card, opening Settings
 * and switching tabs join them for the Android app's feel, and `frame-budgets.json` holds each frame journey's budget.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class HomeBenchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun idleCrewScene() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(
                TraceSectionMetric("CrewScene#frame", TraceSectionMetric.Mode.Average),
                TraceSectionMetric("CrewScene#frame", TraceSectionMetric.Mode.Max),
                TraceSectionMetric("CrewScene#frame", TraceSectionMetric.Mode.Count),
            ),
            compilationMode = CompilationMode.Partial(),
            // Cold: a process already running when the trace starts records the renderer's sections only some of the
            // time (12 to 417 of about 400 frames across warm passes on the emulator); one started under the trace
            // records every frame.
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = {
                join()
                // Seeds 24 crewmates and raises one card, which the journey answers so the stage holds the scene alone.
                TestHome.post("scene-drift-card")
                clearStage()
                pressHome()
            },
        ) {
            startActivityAndWait()
            device.wait(Until.hasObject(By.res("settings-button")), 10_000)
            Thread.sleep(IDLE_MILLIS)
        }
    }

    @Test fun cardSwipe() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                join()
                // Three cards in the row, the second a long decision.
                TestHome.postOnce("revised-scroll-card")
                pressHome()
                startActivityAndWait()
                check(device.wait(Until.hasObject(By.res("card-row")), 30_000)) { "Home's card row never showed" }
            },
        ) {
            val row = device.findObject(By.res("card-row"))
            row.setGestureMargin(device.displayWidth / 5)
            repeat(2) { row.fling(Direction.RIGHT); device.waitForIdle() }
            repeat(2) { row.fling(Direction.LEFT); device.waitForIdle() }
        }
    }

    @Test fun tasksScroll() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                join()
                // 24 working crewmates fill Tasks past one screen; the card it raises is answered so Home is clear.
                TestHome.postOnce("scene-drift-card")
                clearStage()
                pressHome()
                startActivityAndWait()
                device.findObject(By.res("tab-tasks")).click()
                check(device.wait(Until.hasObject(By.res("tasks-list")), 10_000)) { "Tasks never showed its list" }
            },
        ) {
            val list = device.findObject(By.res("tasks-list"))
            list.setGestureMargin(device.displayHeight / 5)
            repeat(2) { list.fling(Direction.DOWN); device.waitForIdle() }
            repeat(2) { list.fling(Direction.UP); device.waitForIdle() }
        }
    }

    @Test fun cardTyping() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                join()
                // The same three cards as the row's journeys, whichever runs first: the card row rests on the first or
                // the last, both short, so the shown card's reply field needs no scrolling.
                TestHome.postOnce("revised-scroll-card")
                pressHome()
                startActivityAndWait()
                check(device.wait(Until.hasObject(By.res("card-reply")), 30_000)) { "The card's reply field never showed" }
            },
        ) {
            device.findObject(By.res("card-reply")).click()
            // One key event per character, as a keyboard sends them; %s is a space to `input`.
            device.executeShellCommand("input text ${TYPED.replace(" ", "%s")}")
            device.waitForIdle()
            val reply = device.findObject(By.res("card-reply"))
            check(reply.text == TYPED) { "The reply field holds \"${reply.text}\", not the typed words" }
            reply.text = ""
            device.pressBack()
        }
    }

    @Test fun settingsOpen() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                join()
                pressHome()
                startActivityAndWait()
            },
        ) {
            device.findObject(By.res("settings-button")).click()
            // The sheet is a window of its own, whose tags are no resource ids, so its heading names it.
            check(device.wait(Until.hasObject(By.text(SETTINGS)), 10_000)) { "Settings never opened" }
            device.waitForIdle()
            device.pressBack()
            check(device.wait(Until.gone(By.text(SETTINGS)), 10_000)) { "Settings never closed" }
        }
    }

    @Test fun tabSwitch() {
        TestHome.require()
        rule.measureRepeated(
            packageName = TestHomeSteps.PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.WARM,
            iterations = 5,
            setupBlock = {
                join()
                // Three cards on Home, so a switch back has card bodies to bring up again.
                TestHome.postOnce("revised-scroll-card")
                pressHome()
                startActivityAndWait()
                check(device.wait(Until.hasObject(By.res("card-row")), 30_000)) { "Home's card row never showed" }
            },
        ) {
            repeat(2) {
                device.findObject(By.res("tab-tasks")).click()
                check(device.wait(Until.hasObject(By.res("tasks-list")), 10_000)) { "Tasks never showed its list" }
                device.findObject(By.res("tab-home")).click()
                check(device.wait(Until.hasObject(By.res("card-row")), 10_000)) { "Home's card row never came back" }
            }
        }
    }

    companion object {
        /** The Settings sheet's heading in English, the emulator's language. */
        const val SETTINGS = "Settings"
        const val TYPED = "the tide table is up to date"

        /** Long enough for the governor to read heat twice and the scene to settle. */
        const val IDLE_MILLIS = 6_000L
    }
}
