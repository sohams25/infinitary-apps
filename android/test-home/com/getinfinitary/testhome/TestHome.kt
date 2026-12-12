package com.getinfinitary.testhome

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import java.net.HttpURLConnection
import java.net.URL

/**
 * The disposable test home a journey joins (`scripts/phone-test-home.ts`), named by two instrumentation arguments:
 * `joinLink`, an `infinitary://join` link, and `control`, its control address. Both reach the phone through
 * `adb reverse`, so they name 127.0.0.1. Without them a journey is skipped, since it checks what a computer raised.
 * The app's card journeys and the Macrobenchmark journeys share this one copy (docs/android-build.md, "Test homes").
 */
object TestHome {
    private val arguments get() = InstrumentationRegistry.getArguments()
    val joinLink: String get() = arguments.getString("joinLink")!!
    private val control: String get() = arguments.getString("control")!!

    fun require() = assumeTrue("joinLink and control name the test home", arguments.getString("joinLink") != null && arguments.getString("control") != null)

    /** Sends one of the test home's controls, such as `question-card`, with its JSON body, and returns its answer. */
    fun post(name: String, body: String = "{}"): String = send("POST", name, body)

    /** Reads one of the test home's states, such as `card-state`. */
    fun get(name: String): String = send("GET", name, null)

    private val posted = mutableSetOf<String>()

    /**
     * Sends a control once per run: a control that raises fixed cards, such as `revised-scroll-card`, refuses a second
     * call because its tasks already exist, and the cards it raised stay for the next iteration.
     */
    fun postOnce(name: String) { if (posted.add(name)) post(name) }

    private fun send(method: String, name: String, body: String?): String {
        val connection = URL("${control.trimEnd('/')}/$name").openConnection() as HttpURLConnection
        connection.requestMethod = method
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        return connection.inputStream.bufferedReader().use { it.readText() }.also { connection.disconnect() }
    }
}
