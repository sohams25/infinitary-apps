package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.PhoneGlance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/**
 * The widget's record on disk (docs/android.md, "The Home Screen widget"): a widget that is already drawn redraws each
 * time the app writes it, and a write the disk refuses is the writer's `IOException` to catch, never a crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class GlanceStoreTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val store = GlanceStore(context)

    @Test fun aWidgetAlreadyDrawnReadsEachRecordWrittenAfter() = runTest {
        store.write(PhoneGlance.none(1, null).copy(waiting = 1))
        val started = CompletableDeferred<Unit>()
        val second = async(Dispatchers.Default) { store.records().onEach { started.complete(Unit) }.first { it?.waiting == 2 } }
        started.await()
        store.write(PhoneGlance.none(2, null).copy(waiting = 2))
        assertEquals(2, second.await()?.waiting)
    }

    @Test fun aRecordTheDiskCannotReplaceThrowsAnIoException() {
        val blocked = File(context.noBackupFilesDir, "glance.json")
        File(blocked, "held").apply { parentFile!!.mkdirs(); writeText("held") }
        assertThrows(IOException::class.java) { store.write(PhoneGlance.none(1, null)) }
    }
}
