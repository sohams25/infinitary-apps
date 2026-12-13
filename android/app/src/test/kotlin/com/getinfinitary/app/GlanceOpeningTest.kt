package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
 * of a computer other than the one shown opens Home instead of a card the phone does not hold, and with no computer shown
 * there is nowhere to open anything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlanceOpeningTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val home = PhoneHome(context, scope, "1.0.0")

    @Before fun words() { PhoneWords.source = ResourceWords(context.resources, context.packageName) }

    @After fun end() = scope.cancel()

    @Test fun withNoComputerShownNothingOpens() {
        home.tapped(PhoneGlanceLink.Message)
        assertNull(home.opening.value)
    }

    @Test fun aLinkOfTheComputerShownOpensItsPlace() {
        home.openSample()
        home.tapped(PhoneGlanceLink.Card("c-1", "sample"))
        assertEquals(PhoneGlanceLink.Card("c-1", "sample"), home.opening.value)
        home.taken()
        home.tapped(PhoneGlanceLink.Task("t-1", "sample"))
        assertEquals(PhoneGlanceLink.Task("t-1", "sample"), home.opening.value)
        home.taken()
        home.tapped(PhoneGlanceLink.Message)
        assertEquals(PhoneGlanceLink.Message, home.opening.value)
        home.taken()
        assertNull(home.opening.value)
    }

    @Test fun aCardOrTaskOfAnotherComputerOpensHome() {
        home.openSample()
        home.tapped(PhoneGlanceLink.Card("c-1", "another"))
        assertEquals(PhoneGlanceLink.Home, home.opening.value)
        home.tapped(PhoneGlanceLink.Task("t-1", "another"))
        assertEquals(PhoneGlanceLink.Home, home.opening.value)
    }
}
