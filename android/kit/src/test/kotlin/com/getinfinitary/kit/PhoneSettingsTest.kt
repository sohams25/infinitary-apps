package com.getinfinitary.kit

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * The computer's own Settings pages on this phone (docs/android.md, "Settings pages in the computer's words"): each page
 * reads what the computer's page reads and hands the answers to the computer's own row rules; a page the computer refuses
 * stays off Settings, one out of reach keeps its last reading, and a change goes through the computer's own action. The
 * rules stand in for the bundled script, whose pages `tests/phone-settings-pages.test.ts` owns: each stand-in page names
 * how many times it was built, and the inputs it was handed are kept.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneSettingsTest {
    @Before fun words() = EnglishWords.use()

    private val inputs = mutableListOf<Pair<String, JsonObject>>()

    private val pages = mapOf(
        "intelligence" to """{"summary":"%s","groups":[],"marks":[],"foot":""}""",
        "automation" to """{"summary":"%s","lead":"","rules":[],"pauseAll":{"label":"","ask":"","enabled":true},"foot":""}""",
        "automationRule" to """{"id":"r1","title":"%s","tone":"ok","state":"","notes":[],"facts":[],"history":{"title":"","empty":"","ledTo":"","read":false,"runs":[]},"foot":""}""",
        "usage" to """{"summary":"%s","periods":[],"units":[],"period":"","unit":"","label":"","readouts":[],"daily":{"title":"","note":"","first":"","last":"","peak":"","bars":[]},"models":{"title":"","rows":[]},"where":{"title":"","legend":"","rows":[]},"milestone":{"title":"","note":""},"foot":""}""",
        "projects" to """{"summary":"%s","projects":[],"foot":""}""",
        "runbooks" to """{"summary":"%s","lead":"","groups":[],"foot":""}""",
    )

    /** The stand-in rules: a page whose summary (or title) says which build of that page it is. */
    private var script = PhoneSettingsWords { name, input ->
        inputs += name to PhoneJson.parse(input) as JsonObject
        pages[name]?.format("built ${inputs.count { it.first == name }}")
    }

    private fun input(name: String): JsonObject = inputs.last { it.first == name }.second

    private fun TestScope.connected(computer: StandInComputer, access: String = "full", changes: List<String> = emptyList()): PhoneSession {
        val session = PhoneSession(
            mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio"),
            dialer = { computer }, scope = backgroundScope, appVersion = "1.0.0",
            now = { testScheduler.currentTime }, wall = { testScheduler.currentTime }, random = { 1.0 },
            decoding = StandardTestDispatcher(testScheduler),
        )
        session.start(); runCurrent()
        computer.welcome(0, "reload", access = access, changes = changes); runCurrent()
        computer.answer(); runCurrent()
        return session
    }

    private fun TestScope.settingsOf(session: PhoneSession) = PhoneSettings(session, { name, input -> script.page(name, input) }, now = { 1_000L })

    /**
     * Runs `work` while the computer answers each read it is asked from `answers`, by channel, and refuses any other, as
     * a computer refuses a channel it does not offer.
     */
    private suspend fun <T> TestScope.serving(computer: StandInComputer, answers: Map<PhoneRequest, String>, work: suspend () -> T): T {
        var answered = computer.invokes.size
        val running = backgroundScope.async { work() }
        while (!running.isCompleted) {
            runCurrent()
            val asked = computer.invokes.drop(answered)
            if (asked.isEmpty() && !running.isCompleted) error("The phone waits on nothing the computer was asked")
            for (invoke in asked) {
                val value = PhoneRequest.of(invoke["channel"].text ?: "")?.let(answers::get)
                if (value != null) computer.frame("t" to "result", "id" to invoke["id"].whole, "ok" to true, "value" to PhoneJson.parse(value))
                else computer.frame("t" to "result", "id" to invoke["id"].whole, "ok" to false, "error" to mapOf("message" to "No such channel"))
            }
            answered += asked.size
            runCurrent()
        }
        return running.await()
    }

    private fun asked(computer: StandInComputer, channel: PhoneRequest): List<String> =
        computer.invokes.filter { it["channel"].text == channel.raw }.map { PhoneJson.write(it["args"]!!) }

    /**
     * Intelligence hands the script what the computer's own page reads, under the names its rules read: the accounts, the
     * allowance snapshot, the providers, the sign-ins of the other computers that run work where the computer shows
     * Devices, and the first mate's account, which a computer that refuses it leaves null.
     */
    @Test fun intelligenceHandsTheScriptEveryAnswerUnderItsOwnName() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer))
        serving(computer, mapOf(
            PhoneRequest.`accounts` to """[{"id":"a1"}]""",
            PhoneRequest.`quota` to """{"accounts":{"a1":{"session":0.26}}}""",
            PhoneRequest.`providers` to """[{"id":"codex"}]""",
            PhoneRequest.`devicesShown` to """{"shown":true}""",
            PhoneRequest.`deviceSignIns` to """[{"device":"Laptop","accounts":[]}]""",
        )) { settings.refresh(PhoneSettings.Section.Intelligence) }

        assertEquals("built 1", settings.state.value.intelligence?.summary)
        assertEquals(
            PhoneJson.parse("""{"accounts":[{"id":"a1"}],"snapshot":{"accounts":{"a1":{"session":0.26}}},"providers":[{"id":"codex"}],
                "devices":[{"device":"Laptop","accounts":[]}],"firstmateAccount":null,"home":"Studio","now":1000}"""),
            input("intelligence"),
        )
    }

    /** A page the computer refuses leaves Settings, while one the computer cannot be reached for keeps its last reading. */
    @Test fun outOfReachAPageKeepsItsLastReading() = runTest {
        val computer = StandInComputer()
        val session = connected(computer)
        val settings = settingsOf(session)
        serving(computer, mapOf(PhoneRequest.`runbooks` to """[{"id":"daily","enabled":true}]""")) { settings.refresh() }
        assertEquals("built 1", settings.state.value.runbooks?.summary)
        assertNull("The computer refused Usage", settings.state.value.usage)

        session.stop(); runCurrent()
        settings.refresh(PhoneSettings.Section.Runbooks)
        assertEquals("built 1", settings.state.value.runbooks?.summary)
    }

    /** A page the script cannot build, such as one missing what the phone draws, leaves the page it last drew. */
    @Test fun aPageTheScriptCannotBuildKeepsTheLastOne() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer))
        val runbooks = mapOf(PhoneRequest.`runbooks` to """[]""")
        serving(computer, runbooks) { settings.refresh(PhoneSettings.Section.Runbooks) }
        script = PhoneSettingsWords { _, _ -> """{"summary":"no groups"}""" }
        serving(computer, runbooks) { settings.refresh(PhoneSettings.Section.Runbooks) }
        assertEquals("built 1", settings.state.value.runbooks?.summary)
    }

    /** A runbook's switch goes through the computer's own channel once, and the page is built from the books it answers. */
    @Test fun aRunbooksSwitchDrawsTheBooksTheComputerAnswers() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer))
        serving(computer, mapOf(
            PhoneRequest.`runbooks` to """[{"id":"daily","enabled":false}]""",
            PhoneRequest.`runbookSet` to """[{"id":"daily","enabled":true}]""",
        )) {
            settings.refresh(PhoneSettings.Section.Runbooks)
            settings.setRunbook("daily", true)
        }
        assertEquals(listOf("""["daily",true]"""), asked(computer, PhoneRequest.`runbookSet`))
        assertEquals(PhoneJson.parse("""[{"id":"daily","enabled":true}]"""), input("runbooks")["books"])
        assertEquals(emptySet<String>(), settings.state.value.changing)
    }

    /** A project's standing choice saves through the computer's project settings, then the page reads what the computer kept. */
    @Test fun aProjectsChoiceIsSavedAndReadBack() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer))
        serving(computer, mapOf(
            PhoneRequest.`projects` to """[{"id":"repo-1","costLimit":null}]""",
            PhoneRequest.`projectConfigure` to "null",
        )) { settings.configure("repo-1", PhoneJson.obj("costLimit" to PhoneJson.obj("none" to JsonPrimitive(true)))) }
        assertEquals(listOf("""["repo-1",{"costLimit":{"none":true}}]"""), asked(computer, PhoneRequest.`projectConfigure`))
        assertEquals("built 1", settings.state.value.projects?.summary)
    }

    /** Usage asks the computer again for another period; the other unit is another reading of the answer it holds. */
    @Test fun usageAsksForAPeriodAndRebuildsForAUnit() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer))
        serving(computer, mapOf(PhoneRequest.`usageSummary` to """{"tokens":12}""")) {
            settings.refresh(PhoneSettings.Section.Usage)
            settings.setUsagePeriod("7d")
            settings.setUsageUnit("usd")
        }
        assertEquals(
            listOf("""[{"period":"30d","scope":"all"}]""", """[{"period":"7d","scope":"all"}]"""),
            asked(computer, PhoneRequest.`usageSummary`),
        )
        assertEquals(JsonPrimitive("usd"), input("usage")["unit"])
    }

    /**
     * An open rule reads its next dates with its id beside its schedule where the computer lists `automation-preview-rule`,
     * and its runs; its page is built from them with the projects its rule names.
     */
    @Test fun anOpenRuleReadsItsDatesFromItsOwnNextRunAndItsRuns() = runTest {
        val computer = StandInComputer()
        val settings = settingsOf(connected(computer, changes = listOf(PhoneContract.automationPreviewRule)))
        val answers = mapOf(
            PhoneRequest.`automations` to """{"rules":[{"id":"r1","spec":{"kind":"interval","hours":2}}]}""",
            PhoneRequest.`automationProjects` to """[{"id":"p1","name":"Site"}]""",
            PhoneRequest.`automationPreview` to """{"dates":[7200000]}""",
            PhoneRequest.`automationHistory` to """[{"id":4}]""",
        )
        serving(computer, answers) {
            settings.refresh(PhoneSettings.Section.Automation)
            settings.openRule("r1")
            settings.refresh(PhoneSettings.Section.Automation)
        }
        assertEquals(listOf("""[{"kind":"interval","hours":2},{"rule":"r1"}]"""), asked(computer, PhoneRequest.`automationPreview`))
        assertEquals(listOf("""["r1"]"""), asked(computer, PhoneRequest.`automationHistory`))
        val rule = input("automationRule")
        assertEquals(PhoneJson.parse("[7200000]"), rule["dates"])
        assertEquals(PhoneJson.parse("""[{"id":4}]"""), rule["runs"])
        assertEquals(PhoneJson.parse("""[{"id":"p1","name":"Site"}]"""), rule["projects"])
    }

    /** What a Settings page shows changing on the computer bumps the revision the open page reads again on; other news does not. */
    @Test fun theComputersSettingsNewsBumpsTheRevision() = runTest {
        val computer = StandInComputer()
        val session = connected(computer)
        val push = { seq: Int, channel: String, payload: JsonElement ->
            computer.frame("t" to "push", "seq" to seq, "channel" to channel, "payload" to payload); runCurrent()
        }
        push(1, "inf:quota", PhoneJson.parse("{}"))
        push(2, "inf:event", PhoneJson.parse("""{"type":"repo_configured"}"""))
        push(3, "inf:event", PhoneJson.parse("""{"type":"user_turn"}"""))
        assertEquals(2, session.settingsRevision.value)
    }
}
