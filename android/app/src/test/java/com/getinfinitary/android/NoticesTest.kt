package com.getinfinitary.android

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.glance.GlanceLink
import com.getinfinitary.android.net.CardNews
import com.getinfinitary.android.net.CardNotice
import com.getinfinitary.android.net.JoinedMac
import com.getinfinitary.android.net.KeptMacs
import com.getinfinitary.android.net.NoticeKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Closed-app alerts across several kept computers, as the iPhone's pushes behave (docs/ios.md, "Card pushes"; the
 * captain's pick for Android, "Keep a background connection with a quiet ongoing notification"): each computer's
 * notification names it while more than one is kept, its tap opens that card on that computer, forgetting a computer
 * removes only its notifications, and the computer shown stays quiet while Infinitary is on screen.
 */
@RunWith(RobolectricTestRunner::class)
class NoticesTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val studio = JoinedMac(listOf("studio.local:47623"), "EWYEB9cN7aueQ-3-92zsfCE0H58PPzZo7KnPANeYnnE", "device-1", "Studio")
    private val office = JoinedMac(listOf("10.20.1.9:47623"), "c2VwYXJhdGUtb2ZmaWNlLXBpbg", "device-2", "Work computer")

    private fun news(vararg ids: String, gone: List<String> = emptyList()) =
        CardNews(ids.map { CardNotice(NoticeKind.Card, it, R.string.uiCardKindDecision, "Footer fix $it", null) }, gone)

    @Before
    fun allow() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Foreground.visible = false
    }

    @After
    fun leaveTheFront() { Foreground.visible = false }

    @Test
    fun withSeveralComputersKeptANotificationNamesItsComputerAndItsTapShowsThatComputersCard() {
        Saved(context).kept = KeptMacs().joined(studio).joined(office)
        Notices(context, studio.pin, { studio.name }, quietInFront = false).deliver(news("card-7"))
        val posted = shadowOf(manager).allNotifications.single()
        assertEquals("Studio", posted.extras.getString("android.subText"))
        val tap = shadowOf(posted.contentIntent).savedIntent
        assertEquals(Intent.ACTION_VIEW, tap.action)
        assertEquals(GlanceLink.Card("card-7", studio.pin), GlanceLink.of(tap.data))
    }

    @Test
    fun withOneComputerKeptANotificationNamesNoComputer() {
        Saved(context).kept = KeptMacs().joined(studio)
        Notices(context, studio.pin, { studio.name }, quietInFront = false).deliver(news("card-7"))
        assertNull(shadowOf(manager).allNotifications.single().extras.getString("android.subText"))
    }

    @Test
    fun theSameCardIdOnTwoComputersRaisesTwoNotificationsAndForgettingOneKeepsTheOther() {
        Saved(context).kept = KeptMacs().joined(studio).joined(office)
        Notices(context, studio.pin, { studio.name }, quietInFront = false).deliver(news("card-1"))
        Notices(context, office.pin, { office.name }, quietInFront = false).deliver(news("card-1", "card-2"))
        assertEquals(3, shadowOf(manager).allNotifications.size)
        Notices.forget(context, office.pin)
        assertEquals(listOf("${studio.pin}/card-1"), manager.activeNotifications.map { it.tag })
    }

    @Test
    fun aCardThatLeftTheStageTakesOnlyItsOwnComputersNotification() {
        Saved(context).kept = KeptMacs().joined(studio).joined(office)
        Notices(context, studio.pin, { studio.name }, quietInFront = false).deliver(news("card-1"))
        val work = Notices(context, office.pin, { office.name }, quietInFront = false)
        work.deliver(news("card-1"))
        work.deliver(news(gone = listOf("card-1")))
        assertEquals(listOf("${studio.pin}/card-1"), manager.activeNotifications.map { it.tag })
    }

    @Test
    fun theComputerShownIsQuietOnScreenWhileAnotherKeptComputerStillNotifies() {
        Saved(context).kept = KeptMacs().joined(office).joined(studio)
        Foreground.visible = true
        Notices(context, studio.pin, { studio.name }, quietInFront = true).deliver(news("card-1"))
        Notices(context, office.pin, { office.name }, quietInFront = false).deliver(news("card-2"))
        assertEquals(listOf("${office.pin}/card-2"), manager.activeNotifications.map { it.tag })
    }

    @Test
    fun aRestartOfThePhoneStartsTheListeningAgainWhileAComputerIsKept() {
        Saved(context).kept = KeptMacs().joined(studio)
        RestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(NoticeService::class.java.name, shadowOf(context as Application).nextStartedService?.component?.className)
    }

    @Test
    fun aRestartWithNoComputerKeptStartsNothing() {
        RestartReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertNull(shadowOf(context as Application).nextStartedService)
    }
}
