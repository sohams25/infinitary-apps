package com.getinfinitary.app.journeys

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.getinfinitary.app.MainActivity
import com.getinfinitary.app.NoticeService
import com.getinfinitary.app.PhoneApp
import com.getinfinitary.app.PhoneKeys
import com.getinfinitary.app.PhoneSshKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import java.io.File
import java.net.Socket
import java.net.URL
import java.security.KeyStore

/**
 * The disposable test home a journey joins (`docs/android-build.md`, "Journeys that join a test home"): its control
 * address comes as the instrumentation argument `control`, and a journey without one skips itself.
 *
 * The emulator reaches the computer's own loopback at 10.0.2.2, so every address the test home names at 127.0.0.1 - its
 * control, a second home's, a join link's and its SSH server's - is reached there with no `adb reverse`: a second home
 * starts mid-journey on ports no one could reverse in advance.
 */
object JourneyHome {
    const val HOST = "10.0.2.2"

    val control: String by lazy {
        val given = InstrumentationRegistry.getArguments().getString("control")
        assumeTrue("The journey needs a test home's control address as the instrumentation argument control", !given.isNullOrEmpty())
        reachable(given!!)
    }

    /** An address the test home named at 127.0.0.1, as the emulator reaches it. */
    fun reachable(address: String) = address.replace("127.0.0.1", HOST).replace("localhost", HOST)

    /**
     * One control command of the home at [at]; its answer as JSON. It speaks HTTP over a plain socket: the journey runs in
     * the app's process, whose network rules refuse cleartext HTTP, which the app itself never sends.
     */
    fun call(command: String, at: String = control, method: String = "POST", body: String? = null): JSONObject {
        val url = URL("$at/$command")
        val sent = body.orEmpty().toByteArray()
        val reply = Socket(url.host, url.port).use { socket ->
            socket.soTimeout = 180_000
            socket.getOutputStream().apply {
                write("$method ${url.path} HTTP/1.1\r\nHost: ${url.host}:${url.port}\r\nContent-Length: ${sent.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(sent)
                flush()
            }
            socket.getInputStream().readBytes().decodeToString()
        }
        val head = reply.substringBefore("\r\n\r\n")
        val code = head.substringBefore("\r\n").split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        val raw = reply.substringAfter("\r\n\r\n")
        val text = if (head.contains("transfer-encoding: chunked", ignoreCase = true)) unchunked(raw) else raw
        check(code in 200..299) { "The test home answered $command with $code: $text" }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun unchunked(raw: String): String = buildString {
        var rest = raw
        while (true) {
            val size = rest.substringBefore("\r\n").trim().toIntOrNull(16) ?: break
            if (size == 0) break
            val after = rest.substringAfter("\r\n")
            append(after.take(size))
            rest = after.drop(size).removePrefix("\r\n")
        }
    }

    /** A fresh join link from the home at [at], with its addresses as the emulator reaches them. */
    fun link(at: String = control): String = reachable(call("link", at).getString("link"))

    /** Lets the app show notifications before it asks, so Android's question never covers the journey's screen. */
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Leaves the app as a fresh install finds it, for the journey that runs next in the same process, such as the sample's,
     * which checks that nothing is kept: every computer forgotten here, the listening stopped, and the saved list, the
     * trusted fingerprints and both Keystore keys gone.
     */
    fun forgetEverything() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val home = (context.applicationContext as PhoneApp).home
        runBlocking {
            var refused = false
            while (!refused) {
                val forgetting = withContext(Dispatchers.Main) { home.forget { refused = true } } ?: break
                forgetting.join()
            }
            withContext(Dispatchers.Main) { NoticeService.keep(context, false) }
        }
        File(context.noBackupFilesDir, "kept.json").delete()
        File(context.noBackupFilesDir, "trusted-homes.json").delete()
        val keys = KeyStore.getInstance(PhoneKeys.STORE).apply { load(null) }
        listOf(PhoneKeys.ALIAS, PhoneSshKey.ALIAS).forEach { if (keys.containsAlias(it)) keys.deleteEntry(it) }
    }
}

/**
 * A journey that joins test homes: the home listing no device and notifications allowed before the app can ask, the
 * computers joined by their pasted links, and everything forgotten on the phone after it, whatever the journey's outcome.
 */
abstract class JoinedJourney {
    @get:Rule val compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity> = createAndroidComposeRule<MainActivity>()

    @Before fun start() {
        // The home forgets the devices an earlier journey of the same run joined, so each journey counts only its own.
        JourneyHome.call("remove")
        JourneyHome.allowNotifications()
    }

    @After fun forget() {
        // A journey that ended with the shade open would keep the next journey's window from taking keys.
        device.executeShellCommand("cmd statusbar collapse")
        JourneyHome.forgetEverything()
    }

    protected val device: UiDevice by lazy { UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()) }

    /** Joins by Paste its link, from the first screen or Add another computer, and waits for that computer's first card. */
    protected fun joinByLink(link: String) {
        tap("join-paste")
        compose.onNodeWithTag("join-paste-field").performTextInput(link)
        tap("join-paste-continue")
        tap("join-confirm")
        waitFor("the joined computer's first card") { exists(hasTestTag("card-title") and hasText(FIRST_CARD)) }
    }

    /** Opens Settings' Your computer page and waits until it names [computer] as the one shown. */
    protected fun openComputer(computer: String) {
        tap("settings-button")
        tap("settings-computer")
        waitFor("the Your computer page to show $computer") { exists(hasTestTag("computer-row") and hasAnyDescendant(hasText(computer))) }
    }

    /** A picture of the whole screen for the change's record, kept in the app's files under `pictures/` for the run to pull. */
    protected fun picture(name: String) {
        compose.waitForIdle()
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "pictures").apply { mkdirs() }
        device.takeScreenshot(File(folder, "$name.png"))
    }

    /**
     * Opens the Your computer page again, so it looks at the other computers afresh, through Settings' own Back to Settings
     * row: the phone's Back key goes to whichever window has focus, which the Settings sheet's own window may not have yet.
     */
    protected fun computerPageAgain(computer: String) {
        tap("settings-back")
        tap("settings-computer")
        waitFor("the Your computer page to show $computer") { exists(hasTestTag("computer-row") and hasAnyDescendant(hasText(computer))) }
    }

    /**
     * The phone's own Back key, which goes to the window that has focus: press it only after a press inside the window it
     * should go back in, such as a Settings page's own row.
     */
    protected fun back() { device.pressBack(); compose.waitForIdle() }

    protected fun tap(tag: String) {
        waitFor("$tag to show") { exists(hasTestTag(tag)) }
        compose.onNodeWithTag(tag, useUnmergedTree = true).apply { runCatching { performScrollTo() } }.performClick()
        compose.waitForIdle()
    }

    protected fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    protected fun waitFor(what: String, waitMs: Long = WAIT_MS, condition: () -> Boolean) {
        try {
            compose.waitUntil(waitMs, condition)
        } catch (error: ComposeTimeoutException) {
            // What the screen and its semantics showed when the wait ran out, for the run's reader.
            runCatching {
                picture("failed-wait")
                File(File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "pictures"), "failed-wait.txt")
                    .writeText("Waited for $what\n" + compose.onRoot(useUnmergedTree = true).printToString(maxDepth = 40))
            }
            throw AssertionError("Waited for $what", error)
        }
    }

    protected companion object {
        const val WAIT_MS = 30_000L
        /** The card every test home starts with (`tests/helpers/phoneHome.ts`, `cardTitle`). */
        const val FIRST_CARD = "Your phone is reading your Mac"
        /** The test home's own name, and the second home's (`tests/helpers/phoneSecondHome.ts`, `SECOND_HOME_NAME`). */
        const val FIRST_HOME = "Test Mac mini"
        const val SECOND_HOME = "Test MacBook Pro"
    }
}
