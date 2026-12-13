package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.JoinedMac
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings
import com.getinfinitary.kit.PhoneSettingsWords
import com.getinfinitary.kit.PhoneWords
import com.getinfinitary.kit.StandInComputer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Back inside the computer's own Settings pages (docs/android.md, "Settings pages in the computer's words"): Back, Escape
 * and the system's back close one page at a time, a rule's review back to the rule and the rule back to Automation, before
 * the section itself closes. Data: an automation list holding one draft, and a stand-in for the script that answers its
 * page with the computer's review.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ComputerPagesTest {
    @Before fun words() {
        val context: Application = ApplicationProvider.getApplicationContext()
        PhoneWords.source = ResourceWords(context.resources, context.packageName)
    }

    private val pages = mapOf(
        "automation" to """{"summary":"1 draft","lead":"","rules":[],"pauseAll":{"label":"","ask":"","enabled":false},"foot":""}""",
        "automationRule" to """{"id":"r1","title":"Friday wrap-up","tone":"idle","state":"Draft","notes":[],"facts":[],
            "review":{"title":"Turn on this automation?","facts":[],"turnOn":"Turn on","back":"Back","canTurnOn":true,"save":{}},
            "history":{"title":"","empty":"","ledTo":"","read":false,"runs":[]},"foot":""}""",
    )

    @Test fun backClosesARulesReviewThenTheRuleThenTheSection() = runTest {
        val computer = StandInComputer(mapOf("inf:automation:list" to PhoneJson.parse("""{"rules":[{"id":"r1","spec":{"kind":"weekly"}}]}""")))
        val session = PhoneSession(
            mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio"),
            dialer = { computer }, scope = backgroundScope, appVersion = "1.0.0",
            now = { testScheduler.currentTime }, wall = { testScheduler.currentTime }, random = { 1.0 },
            decoding = StandardTestDispatcher(testScheduler),
        )
        session.start(); runCurrent()
        computer.welcome(0, "reload"); runCurrent()
        computer.answer(); runCurrent()
        val settings = PhoneSettings(session, PhoneSettingsWords { name, _ -> pages[name] })
        val reading = backgroundScope.async { settings.refresh(PhoneSettings.Section.Automation) }
        runCurrent(); computer.answer(); runCurrent()
        reading.await()

        val shown = ComputerPages(settings, session)
        shown.open(SettingsDetail.Rule("r1")); runCurrent()
        shown.open(SettingsDetail.Review("r1"), over = true)
        assertEquals(SettingsDetail.Review("r1"), shown.detail(settings.state.value))

        shown.back()
        assertEquals(SettingsDetail.Rule("r1"), shown.detail(settings.state.value))
        shown.back()
        assertNull(shown.detail(settings.state.value))
        assertNull("Leaving the rule closes it", settings.state.value.rule)
        assertFalse("With no page open, Back leaves the section", shown.back())
    }
}
