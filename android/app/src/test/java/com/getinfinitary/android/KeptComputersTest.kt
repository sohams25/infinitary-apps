package com.getinfinitary.android

import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.net.JoinedMac
import com.getinfinitary.android.net.KeptMacs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The kept computers have one writer (docs/android-app.md, "Several computers"), for a bug where a screen that read the list
 * before a welcome saved a computer's new addresses wrote the old addresses back when it renamed or switched computers.
 */
@RunWith(RobolectricTestRunner::class)
class KeptComputersTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val studio = JoinedMac(listOf("studio.local:47623", "192.168.1.20:47623"), "EWYEB9cN7aueQ-3-92zsfCE0H58PPzZo7KnPANeYnnE", "device-1", "192.168.1.20")
    private val office = JoinedMac(listOf("10.20.1.9:47623"), "c2VwYXJhdGUtb2ZmaWNlLXBpbg", "device-2", "Work computer")
    private val moved = listOf("100.82.4.30:47623", "192.168.1.31:47623")

    @Test
    fun aRenameAfterAWelcomeMovedTheComputerKeepsTheNewAddresses() {
        KeptComputers.change(context) { KeptMacs().joined(studio) }
        // The welcome's addresses land first, then the screen hears the name the same welcome told.
        KeptComputers.change(context) { it.readdressed(studio.pin, moved) }
        KeptComputers.change(context) { it.renamed(studio.pin, "Studio") }
        assertEquals(KeptMacs(studio.copy(addresses = moved, name = "Studio")), Saved(context).kept)
    }

    @Test
    fun aSwitchAfterAWelcomeMovedAnotherComputerKeepsItsNewAddresses() {
        KeptComputers.change(context) { KeptMacs().joined(studio).joined(office) }
        KeptComputers.change(context) { it.readdressed(studio.pin, moved) }
        KeptComputers.change(context) { it.show(studio.pin) }
        assertEquals(KeptMacs(studio.copy(addresses = moved), listOf(office)), Saved(context).kept)
    }

    @Test
    fun eachChangeMovesTheRevisionTheScreensRedrawOn() {
        val before = KeptComputers.revision
        val (was, now) = KeptComputers.change(context) { KeptMacs().joined(office) }
        assertEquals(KeptMacs(), was)
        assertEquals(KeptMacs(office), now)
        KeptComputers.change(context) { it }
        assertEquals(before + 1, KeptComputers.revision)
    }
}
