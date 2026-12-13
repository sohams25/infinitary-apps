package com.getinfinitary.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The computer's own Settings script on this phone (docs/android.md, "Settings pages in the computer's words"), run in a
 * WebView that loads no page. Robolectric's WebView runs no JavaScript, so these hold what the phone hands the script and
 * how it reads what `evaluateJavascript` hands back; `tests/phone-settings-pages.test.ts` runs the script itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PhoneSettingsScriptTest {
    private fun TestScope.script() = PhoneSettingsScript(ApplicationProvider.getApplicationContext(), StandardTestDispatcher(testScheduler))

    /** The script names its languages as the catalog does, so a phone in Taiwan's Chinese reads the pages in Traditional Chinese. */
    @Test @Config(qualifiers = "zh-rTW")
    fun theScriptSpeaksTheCatalogsLanguageForThePhonesLocale() = runTest {
        val script = script()
        backgroundScope.async { script.page("runbooks", "{}") }
        runCurrent()
        val loading = shadowOf(script.web).lastEvaluatedJavascript
        assertEquals("zh-Hant", Regex("""PhoneSettingsWords\.language\("([^"]*)"\)""").find(loading)?.groupValues?.get(1))
    }

    /** A page comes back as the JSON text of a string, and a script that could not build it as null. */
    @Test fun aPageIsTheTextTheScriptAnswered() = runTest {
        val script = script()
        val built = backgroundScope.async { script.page("runbooks", """{"books":[]}""") }
        runCurrent()
        shadowOf(script.web).lastEvaluatedJavascriptCallback.onReceiveValue("true")
        runCurrent()
        shadowOf(script.web).lastEvaluatedJavascriptCallback.onReceiveValue(""""{\"summary\":\"2 on · 1 off\"}"""")
        runCurrent()
        assertEquals("""{"summary":"2 on · 1 off"}""", built.await())

        val refused = backgroundScope.async { script.page("runbooks", "{}") }
        runCurrent()
        shadowOf(script.web).lastEvaluatedJavascriptCallback.onReceiveValue("null")
        runCurrent()
        assertNull(refused.await())
    }

    /** A page still being read when its session ends answers nothing, where a destroyed WebView would never call back. */
    @Test fun aPageReadAsTheSessionEndsAnswersNothing() = runTest {
        val script = script()
        val built = backgroundScope.async { script.page("runbooks", "{}") }
        runCurrent()
        shadowOf(script.web).lastEvaluatedJavascriptCallback.onReceiveValue("true")
        runCurrent()
        script.close()
        runCurrent()
        assertNull(built.await())
    }
}
