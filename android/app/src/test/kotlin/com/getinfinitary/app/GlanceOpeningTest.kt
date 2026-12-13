package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.JoinedMac
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Where a tap on the widget leads once the app takes it: a link names the computer it was written for, so a card or a task
 * of another kept computer shows that computer first, one of a computer no longer kept opens Home instead of a card the
 * phone does not hold, and with no computer shown there is nowhere to open anything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlanceOpeningTest {
    // Unconfined, so the home's work runs in the test's own thread wherever it does not wait on the kept list's file.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val context: Application = ApplicationProvider.getApplicationContext()
    // Made at the first use, after `words`: the home words its notification channel as it is made.
    private val home by lazy { PhoneHome(context, scope, "1.0.0") { true } }
    private val studio = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio")
    private val office = JoinedMac(listOf("192.168.1.21:47623"), "b".repeat(43), "phone-2", "Office")

    @Before fun words() { PhoneWords.source = ResourceWords(context.resources, context.packageName) }

    @After fun end() = scope.cancel()

    @Test fun withNoComputerShownNothingOpens() {
        assertNull(home.tapped(PhoneGlanceLink.Message))
        assertNull(home.opening.value)
    }

    @Test fun aLinkOfTheComputerShownOpensItsPlace() = runBlocking {
        home.joined(studio)
        for (link in listOf(PhoneGlanceLink.Card("c-1", studio.pin), PhoneGlanceLink.Task("t-1", studio.pin), PhoneGlanceLink.Message)) {
            home.tapped(link)?.join()
            assertEquals(link, home.opening.value)
            home.taken()
        }
    }

    @Test fun aCardOrTaskOfAComputerNoLongerKeptOpensHome() = runBlocking {
        home.joined(studio)
        home.tapped(PhoneGlanceLink.Card("c-1", office.pin))?.join()
        assertEquals(PhoneGlanceLink.Home, home.opening.value)
        home.taken()
        home.tapped(PhoneGlanceLink.Task("t-1", office.pin))?.join()
        assertEquals(PhoneGlanceLink.Home, home.opening.value)
    }

    @Test fun aTaskOfAnotherKeptComputerShowsThatComputerFirst() = runBlocking {
        home.joined(office)
        home.joined(studio)
        home.tapped(PhoneGlanceLink.Task("t-1", office.pin))?.join()
        assertEquals(office.pin, home.kept.value.shown?.pin)
        assertEquals(PhoneGlanceLink.Task("t-1", office.pin), home.opening.value)
    }
}
