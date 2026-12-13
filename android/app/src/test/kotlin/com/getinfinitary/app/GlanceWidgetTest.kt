package com.getinfinitary.app

import android.app.Application
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasClickAction
import androidx.glance.testing.unit.hasAnyDescendant
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.PhoneGlance
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneWords
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the widget draws of a record and where each tap leads: the small widget is one tap target, the larger ones link
 * each row, the large one carries the message box, and with no card waiting or no computer shown it says so. The iPhone's
 * `GlanceView`, drawn at the sizes Android gives the widget.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlanceWidgetTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val mac = PhoneGlance.Computer("pin-1", "Studio")
    private val now = 1_793_984_400_000

    @Before fun words() { PhoneWords.source = ResourceWords(context.resources, context.packageName) }

    private fun card(n: Int) = PhoneGlance.Card("c-$n", "t-$n", "INF-$n", "Card $n", PhoneGlance.Ask.note, "Infinitary")
    private fun task(n: Int) = PhoneGlance.Task("w-$n", "WEB-$n", "Task $n")

    /** Six cards are open and four of them kept, three tasks work, and four tasks wait. */
    private val busy = PhoneGlance(1, mac, now, 4, 3, 6, (1..4).map(::card), (1..3).map(::task))

    private fun draw(glance: PhoneGlance?, size: DpSize, assertions: GlanceAppWidgetUnitTest.() -> Unit) =
        runGlanceAppWidgetUnitTest {
            setContext(context)
            setAppWidgetSize(size)
            provideComposable { GlanceView(glance, now) }
            assertions()
        }

    private fun opens(link: PhoneGlanceLink) = hasStartActivityClickAction(openLink(context, link))

    private val small = DpSize(110.dp, 110.dp)
    private val medium = DpSize(250.dp, 110.dp)
    private val large = DpSize(250.dp, 250.dp)

    @Test fun theSmallWidgetIsOneTapTargetOpeningItsFirstCard() = draw(busy, small) {
        onAllNodes(hasClickAction()).assertCountEquals(1)
        onNode(hasClickAction()).assert(opens(PhoneGlanceLink.Card("c-1", "pin-1")))
        onNode(hasText("INF-1 Card 1")).assertExists()
        onNode(hasText("INF-2 Card 2")).assertDoesNotExist()
    }

    @Test fun theSmallWidgetWithNoCardOpensHome() = draw(busy.copy(waiting = 0, open = 0, cards = emptyList()), small) {
        onNode(hasClickAction()).assert(opens(PhoneGlanceLink.Home))
    }

    @Test fun theMediumWidgetLinksTwoCardsAndNamesTheRest() = draw(busy, medium) {
        onNode(hasAnyDescendant(hasText("INF-1 Card 1")).and(opens(PhoneGlanceLink.Card("c-1", "pin-1")))).assertExists()
        onNode(hasAnyDescendant(hasText("INF-2 Card 2")).and(opens(PhoneGlanceLink.Card("c-2", "pin-1")))).assertExists()
        onNode(hasText("INF-3 Card 3")).assertDoesNotExist()
        onNode(hasText(PhoneMessages.phoneWidgetMore(4))).assertExists()
    }

    @Test fun theMediumWidgetWithNoCardWaitingLinksTheWorkingTasks() = draw(busy.copy(waiting = 0, open = 0, cards = emptyList()), medium) {
        onNode(hasText(PhoneMessages.cardOverlayNothing())).assertExists()
        onNode(hasAnyDescendant(hasText("WEB-1 Task 1")).and(opens(PhoneGlanceLink.Task("w-1", "pin-1")))).assertExists()
        onNode(hasAnyDescendant(hasText("WEB-2 Task 2")).and(opens(PhoneGlanceLink.Task("w-2", "pin-1")))).assertExists()
        onNode(hasText("WEB-3 Task 3")).assertDoesNotExist()
    }

    @Test fun theLargeWidgetLinksThreeCardsEveryTaskAndTheMessageBox() = draw(busy, large) {
        for (n in 1..3) onNode(hasAnyDescendant(hasText("INF-$n Card $n")).and(opens(PhoneGlanceLink.Card("c-$n", "pin-1")))).assertExists()
        onNode(hasText("INF-4 Card 4")).assertDoesNotExist()
        onNode(hasText(PhoneMessages.phoneWidgetMore(3))).assertExists()
        for (n in 1..3) onNode(hasAnyDescendant(hasText("WEB-$n Task $n")).and(opens(PhoneGlanceLink.Task("w-$n", "pin-1")))).assertExists()
        onNode(hasAnyDescendant(hasText(PhoneMessages.phoneComposerPlaceholder())).and(opens(PhoneGlanceLink.Message))).assertExists()
    }

    @Test fun withNoCardWaitingTheFirstMateStandsBeforeItsCrew() = draw(busy.copy(waiting = 0, open = 0, cards = emptyList()), large) {
        onNode(hasText(PhoneMessages.cardOverlayNothing())).assertExists()
        onNode(hasContentDescription(PhoneMessages.phoneCharacterFirstMate())).assertExists()
    }

    @Test fun aPhoneThatShowsNoComputerSaysToJoin() {
        for (record in listOf(null, PhoneGlance.none(now, null))) draw(record, medium) {
            onNode(hasText(PhoneMessages.phoneWidgetJoin())).assertExists()
            onNode(hasClickAction()).assert(opens(PhoneGlanceLink.Home))
        }
    }
}
