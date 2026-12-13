package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.JoinedMac
import com.getinfinitary.kit.PhoneGlance
import com.getinfinitary.kit.PhoneLook as LookChoice
import com.getinfinitary.kit.PhoneRequest
import com.getinfinitary.kit.PhoneSampleHome
import com.getinfinitary.kit.PhoneSaved
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneWords
import com.getinfinitary.kit.StandInComputer
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.get
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * What the app writes for the Home Screen widget, from a stand-in computer holding the board the desktop records for the
 * project filter: the record of the computer shown once its board is read, stamped with when it was last heard, a record
 * naming no computer once the phone shows none, and nothing for the sample. The iPhone's `PhoneGlanceWriter` rules.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlanceWriterTest {
    private val mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio")
    private val recorded = StandInComputer.recorded("PhoneProjectFocus.generated.json")

    @Before fun words() {
        val context: Application = ApplicationProvider.getApplicationContext()
        PhoneWords.source = ResourceWords(context.resources, context.packageName)
    }

    private class Saved : PhoneSaved {
        private val kept = mutableMapOf<String, String>()
        override fun read(key: String) = kept[key]
        override fun write(key: String, value: String?) { if (value == null) kept.remove(key) else kept[key] = value }
    }

    private inner class Rig(val test: TestScope) {
        val screen = MutableStateFlow<PhoneHome.Screen>(PhoneHome.Screen.Join)
        val appearance = PhoneAppearance(Saved())
        val written = mutableListOf<PhoneGlance>()
        val computer = StandInComputer(mapOf(PhoneRequest.`board`.raw to recorded["board"]!!))
        val session = PhoneSession(mac, { computer }, test.backgroundScope, "1.0.0",
            now = { test.testScheduler.currentTime }, wall = { test.testScheduler.currentTime }, random = { 1.0 },
            decoding = StandardTestDispatcher(test.testScheduler))
        var write: suspend (PhoneGlance) -> Unit = { written += it }
        val writer = GlanceWriter(test.backgroundScope, screen, appearance, { write(it) }, now = { test.testScheduler.currentTime })

        /** The computer answers every first read, so the board is read and the session shows it. */
        fun show() {
            session.start(); test.runCurrent()
            computer.welcome(0, "reload"); test.runCurrent()
            computer.answer(); test.runCurrent()
            screen.value = PhoneHome.Screen.Joined(session); test.runCurrent()
        }
    }

    @Test fun aComputerWithItsBoardReadIsWrittenWithTheTotalsHomeCounts() = runTest {
        val rig = Rig(this)
        rig.show()
        val record = rig.written.last()
        assertEquals(PhoneGlance.Computer(mac.pin, "Studio"), record.computer)
        assertEquals(onStage(rig.session.cards.value).map { it.id }, record.cards.map { it.id })
    }

    // Facts kept while the computer is out of reach never read as true just now: the record carries the last time it was
    // heard, never a later one.
    @Test fun aRecordIsStampedWithWhenTheComputerWasLastHeard() = runTest {
        val rig = Rig(this)
        rig.show()
        val heard = rig.session.heardAt.value!!
        advanceTimeBy(10_000)
        rig.writer.leaving(); runCurrent()
        assertEquals(heard, rig.written.last().at)
    }

    @Test fun showingNoComputerWritesARecordThatNamesNone() = runTest {
        val rig = Rig(this)
        runCurrent()
        assertNull("Showing none at launch", rig.written.single().computer)
        rig.show()
        assertEquals(mac.pin, rig.written.last().computer?.pin)
        rig.screen.value = PhoneHome.Screen.Join; runCurrent()
        val left = rig.written.last()
        assertNull(left.computer)
        assertEquals(0, left.cards.size + left.tasks.size + left.waiting + left.working + left.open)
        rig.screen.value = PhoneHome.Screen.Removed; runCurrent()
        assertNull(rig.written.last().computer)
    }

    @Test fun theSampleWritesNothing() = runTest {
        val rig = Rig(this)
        runCurrent()
        val home = PhoneSampleHome()
        val sample = PhoneSession(home.mac, { throw PhoneError.Unavailable }, backgroundScope, "1.0.0",
            now = { testScheduler.currentTime }, wall = { testScheduler.currentTime }, random = { 1.0 },
            decoding = StandardTestDispatcher(testScheduler), sampleHome = home)
        val before = rig.written.size
        rig.screen.value = PhoneHome.Screen.Joined(sample)
        sample.start(); advanceTimeBy(5_000); runCurrent()
        assertTrue("The sample's board is read", sample.taskBoard.value != null)
        assertEquals(before, rig.written.size)
        rig.writer.leaving(); runCurrent()
        assertEquals(before, rig.written.size)
    }

    // The widget wears the phone's own look: a look that sets its base draws in that base whatever the device's setting,
    // and the colors are the generated ones in the record's `#rrggbbaa`.
    @Test fun theRecordCarriesTheLooksColorsInEachBase() = runTest {
        val rig = Rig(this)
        runCurrent()
        val device = rig.written.last().colors!!
        assertEquals(PhoneGlanceColors.dark.background, device.dark.background)
        assertEquals(PhoneGlanceColors.light.accent, device.light.accent)
        assertEquals(PhoneGlanceColors.dark.line, device.dark.line)
        rig.appearance.choose(LookChoice.Light); runCurrent()
        val light = rig.written.last().colors!!
        assertEquals(PhoneGlanceColors.light.background, light.dark.background)
        assertEquals(PhoneGlanceColors.light.background, light.light.background)
        assertNotEquals(device, light)
    }

    // A write the disk refuses is tried again at the next change, and never stops the writer.
    @Test fun aWriteTheDiskRefusesIsTriedAgainAtTheNextChange() = runTest {
        val context: Application = ApplicationProvider.getApplicationContext()
        val store = GlanceStore(context)
        // A folder in the record's place makes the store's own rename fail, as a full or failing disk does.
        val blocked = File(context.noBackupFilesDir, "glance.json")
        File(blocked, "held").apply { parentFile!!.mkdirs(); writeText("held") }
        val rig = Rig(this)
        rig.write = { store.write(it) }
        runCurrent()
        blocked.deleteRecursively()
        rig.appearance.choose(LookChoice.Light); runCurrent()
        assertEquals(PhoneGlanceColors.light.background, store.read()?.colors?.light?.background)
    }
}
