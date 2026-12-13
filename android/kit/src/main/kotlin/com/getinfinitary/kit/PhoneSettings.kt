package com.getinfinitary.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The phone's Settings pages over the computer's own Settings (docs/android.md, "Settings pages in the computer's
 * words"), the iPhone's `PhoneSettings`: Projects, Intelligence, Runbooks, Usage and Automation. Each page reads what the
 * computer's page reads, hands it to the computer's own row rules ([PhoneSettingsWords]) and keeps the rows they answer.
 * A page the computer does not answer stays null and its row stays off Settings; out of reach, the last reading stays.
 * What a page changes goes through the computer's existing actions, and signing in stays on the computer. Every call
 * runs on the session's own thread.
 */
class PhoneSettings(
    private val session: PhoneSession,
    private val words: PhoneSettingsWords,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The computer's pages, in the order Settings lists them. */
    enum class Section { Projects, Intelligence, Runbooks, Usage, Automation }

    data class State(
        val intelligence: PhoneIntelligencePage? = null,
        val automation: PhoneAutomationPage? = null,
        val usage: PhoneUsagePage? = null,
        val projects: PhoneProjectsPage? = null,
        val runbooks: PhoneRunbooksPage? = null,
        /** The automation whose page is open. */
        val rule: PhoneRulePage? = null,
        /** Whether every page has been asked for once, so Settings can show its rows together. */
        val read: Boolean = false,
        /** What is changing now, by its row's id: that row's control waits for the computer's answer. */
        val changing: Set<String> = emptySet(),
        /** Why the last change did not go through, in the computer's words. */
        val problem: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private enum class Reading {
        Accounts, Quota, Providers, Flagship, Devices, Automations, Names, Summary, Repos, Folder, Books, Integrations,
        /** This computer's accounts as Projects reads them, apart from Intelligence's, which a refusal here must not empty. */
        ProjectAccounts,
    }

    private sealed interface Answer {
        data class Value(val value: JsonElement) : Answer
        data object Away : Answer
        data object Refused : Answer
    }

    /** The computer's answers as they came, by what was asked: the script reads them, never this phone. */
    private val answers = mutableMapOf<Reading, JsonElement>()
    private var usagePeriod = "30d"
    private var usageUnit = "tokens"
    private var ruleId: String? = null
    private var ruleAnswers: RuleAnswers? = null
    /** Whether the last `keep` stopped because the computer was out of reach, which keeps the page as last read. */
    private var away = false

    private class RuleAnswers(val id: String, var dates: JsonElement = JsonNull, var runs: JsonElement = JsonNull)

    val canChange: Boolean get() = session.canChange

    private val home: JsonPrimitive get() = JsonPrimitive(session.mac.value.name)

    /** Every page again, for the Settings list's one-line summaries. A cancelled reading leaves `read` as it was. */
    suspend fun refresh() {
        coroutineScope { Section.entries.map { async { refresh(it) } }.forEach { it.await() } }
        _state.update { it.copy(read = true) }
    }

    suspend fun refresh(section: Section) = when (section) {
        Section.Intelligence -> readIntelligence()
        Section.Automation -> readAutomation()
        Section.Usage -> readUsage()
        Section.Projects -> readProjects()
        Section.Runbooks -> readRunbooks()
    }

    fun clearProblem() = _state.update { it.copy(problem = null) }

    // Intelligence

    private suspend fun readIntelligence() {
        val (own, flagship, devices) = coroutineScope {
            val reads = listOf(Reading.Accounts to PhoneRequest.`accounts`, Reading.Quota to PhoneRequest.`quota`, Reading.Providers to PhoneRequest.`providers`)
                .map { (reading, channel) -> async { reading to ask(channel) } }
            val first = async { ask(PhoneRequest.`firstmateAccount`) }
            val devices = readDevices()
            Triple(reads.map { it.await() }, first.await(), devices)
        }
        if (!keep(own)) {
            if (!away) _state.update { it.copy(intelligence = null) }
            return
        }
        take(Reading.Flagship, flagship, JsonNull)
        take(Reading.Devices, devices, JsonNull)
        buildIntelligence()
    }

    private suspend fun buildIntelligence() {
        val accounts = answers[Reading.Accounts] ?: return
        val quota = answers[Reading.Quota] ?: return
        val providers = answers[Reading.Providers] ?: return
        val built = page<PhoneIntelligencePage>("intelligence", PhoneJson.obj(
            "accounts" to accounts, "snapshot" to quota, "providers" to providers,
            "devices" to JsonArray(answers[Reading.Devices].list), "firstmateAccount" to (answers[Reading.Flagship] ?: JsonNull),
            "home" to home, "now" to JsonPrimitive(now()),
        )) ?: _state.value.intelligence
        _state.update { it.copy(intelligence = built) }
    }

    /** The other computers that run work and their sign-ins, or null where the computer offers no Devices. */
    private suspend fun readDevices(): Answer = when (val shown = ask(PhoneRequest.`devicesShown`)) {
        is Answer.Value -> if (shown.value["shown"].flag) ask(PhoneRequest.`deviceSignIns`) else Answer.Value(JsonNull)
        else -> shown
    }

    // Automation

    private suspend fun readAutomation() {
        // The projects a rule names come with the list, so a rule's page names its project as it opens.
        val (list, names) = coroutineScope {
            val list = async { ask(PhoneRequest.`automations`) }
            val names = async { ask(PhoneRequest.`automationProjects`) }
            list.await() to names.await()
        }
        if (!keep(listOf(Reading.Automations to list))) {
            if (!away) _state.update { it.copy(automation = null, rule = null) }
            return
        }
        take(Reading.Names, names, JsonArray(emptyList()))
        buildAutomation()
        ruleId?.let { readRule(it) }
    }

    private suspend fun buildAutomation() {
        val list = answers[Reading.Automations] ?: return
        val built = page<PhoneAutomationPage>("automation", PhoneJson.obj("list" to list, "home" to home)) ?: _state.value.automation
        _state.update { it.copy(automation = built) }
        buildRule()
    }

    /**
     * Opens one automation's page with what the list already says; reading Automation again adds what needs its next
     * dates and its runs, so the page fills in and never says something it then takes back.
     */
    suspend fun openRule(id: String) {
        ruleId = id
        ruleAnswers = null
        _state.update { it.copy(rule = null) }
        buildRule()
    }

    fun closeRule() {
        ruleId = null
        ruleAnswers = null
        _state.update { it.copy(rule = null) }
    }

    private suspend fun readRule(id: String) {
        val saved = savedRule(id) ?: return
        val spec = saved["spec"] ?: JsonObject(emptyMap())
        // The rule's id beside its schedule, so an hourly rule's dates start at its own next run, as its Next run says.
        val previewArgs = listOf(spec) + if (session.homePreviewsRule) listOf(PhoneJson.obj("rule" to JsonPrimitive(id))) else emptyList()
        val (dates, runs, integrations) = coroutineScope {
            val dates = async { ask(PhoneRequest.`automationPreview`, previewArgs) }
            val runs = async { ask(PhoneRequest.`automationHistory`, listOf(JsonPrimitive(id))) }
            // Only a rule that listens to an integration names one.
            val integrations = if (spec["kind"].text == "event") async { ask(PhoneRequest.`integrations`) } else null
            Triple(dates.await(), runs.await(), integrations?.await() ?: Answer.Value(JsonNull))
        }
        if (ruleId != id) return
        val held = ruleAnswers?.takeIf { it.id == id } ?: RuleAnswers(id)
        if (dates is Answer.Value) held.dates = dates.value["dates"] ?: JsonNull
        if (runs is Answer.Value) held.runs = runs.value
        ruleAnswers = held
        take(Reading.Integrations, integrations, JsonNull)
        buildRule()
    }

    private fun savedRule(id: String): JsonElement? = answers[Reading.Automations]?.get("rules").list.firstOrNull { it["id"].text == id }

    private suspend fun buildRule() {
        val id = ruleId ?: return
        // A rule deleted on the computer leaves its page.
        val saved = savedRule(id) ?: run {
            _state.update { it.copy(rule = null) }
            return
        }
        val held = ruleAnswers?.takeIf { it.id == id }
        val built = page<PhoneRulePage>("automationRule", PhoneJson.obj(
            "rule" to saved, "dates" to (held?.dates ?: JsonNull), "runs" to (held?.runs ?: JsonNull),
            "projects" to (answers[Reading.Names] ?: JsonArray(emptyList())), "integrations" to (answers[Reading.Integrations] ?: JsonNull),
            "home" to home, "now" to JsonPrimitive(now()),
        )) ?: _state.value.rule?.takeIf { it.id == id }
        if (ruleId == id) _state.update { it.copy(rule = built) }
    }

    /** Pause or Resume, as the computer's own button does. */
    suspend fun setRule(id: String, action: String) {
        change(id) {
            session.change(PhoneRequest.`automationState`, listOf(JsonPrimitive(id), JsonPrimitive(action)))
            readAutomation()
        }
    }

    /** Applies a project file's change to its rule at the commit the page showed (docs/project-files.md, "Apply"). */
    suspend fun applyRule(id: String, commit: String) {
        change(id) {
            session.change(PhoneRequest.`automationApply`, listOf(JsonPrimitive(id), JsonPrimitive(commit)))
            readAutomation()
        }
    }

    suspend fun pauseAll() {
        change(PAUSE_ALL) {
            session.change(PhoneRequest.`automationPauseAll`, emptyList())
            readAutomation()
        }
    }

    /** Turns the open draft on with the save its review showed. */
    suspend fun turnOn(): Boolean {
        val rule = _state.value.rule ?: return false
        val save = rule.review?.save ?: return false
        return change(rule.id) {
            session.change(PhoneRequest.`automationSave`, listOf(save))
            readAutomation()
        }
    }

    // Usage

    private suspend fun readUsage() {
        val period = usagePeriod
        val answer = ask(PhoneRequest.`usageSummary`, listOf(PhoneJson.obj("period" to JsonPrimitive(period), "scope" to JsonPrimitive("all"))))
        if (period != usagePeriod) return
        if (!keep(listOf(Reading.Summary to answer))) {
            if (!away) _state.update { it.copy(usage = null) }
            return
        }
        buildUsage()
    }

    private suspend fun buildUsage() {
        val summary = answers[Reading.Summary] ?: return
        val built = page<PhoneUsagePage>("usage", PhoneJson.obj("summary" to summary, "unit" to JsonPrimitive(usageUnit), "home" to home))
            ?: _state.value.usage
        _state.update { it.copy(usage = built) }
    }

    suspend fun setUsagePeriod(period: String) {
        if (period == usagePeriod) return
        usagePeriod = period
        readUsage()
    }

    /** The other unit is another reading of the same answer: nothing is asked again. */
    suspend fun setUsageUnit(unit: String) {
        if (unit == usageUnit) return
        usageUnit = unit
        buildUsage()
    }

    // Projects

    private suspend fun readProjects() {
        // The projects the repositories belong to come with them, so a project of several reads as one group.
        val reads = coroutineScope {
            val repos = async { ask(PhoneRequest.`projects`) }
            val folder = async { ask(PhoneRequest.`projectsFolder`) }
            val names = async { ask(PhoneRequest.`automationProjects`) }
            val accounts = async { ask(PhoneRequest.`accounts`) }
            val devices = readDevices()
            listOf(repos.await(), folder.await(), names.await(), devices, accounts.await())
        }
        if (!keep(listOf(Reading.Repos to reads[0]))) {
            if (!away) _state.update { it.copy(projects = null) }
            return
        }
        take(Reading.Folder, reads[1], JsonNull)
        take(Reading.Names, reads[2], JsonArray(emptyList()))
        take(Reading.Devices, reads[3], JsonNull)
        take(Reading.ProjectAccounts, reads[4], JsonArray(emptyList()))
        buildProjects()
    }

    private suspend fun buildProjects() {
        val repos = answers[Reading.Repos] ?: return
        val built = page<PhoneProjectsPage>("projects", PhoneJson.obj(
            "repos" to repos, "projects" to (answers[Reading.Names] ?: JsonArray(emptyList())),
            "folder" to (answers[Reading.Folder]?.get("path") ?: JsonNull), "devices" to (answers[Reading.Devices] ?: JsonNull),
            "accounts" to (answers[Reading.ProjectAccounts] ?: JsonArray(emptyList())), "home" to home,
        )) ?: _state.value.projects
        _state.update { it.copy(projects = built) }
    }

    /** One standing choice of a project, saved through the computer's own project settings. */
    suspend fun configure(id: String, patch: JsonObject) {
        change(id) {
            session.change(PhoneRequest.`projectConfigure`, listOf(JsonPrimitive(id), patch))
            readProjects()
        }
    }

    // Runbooks

    private suspend fun readRunbooks() {
        if (!keep(listOf(Reading.Books to ask(PhoneRequest.`runbooks`)))) {
            if (!away) _state.update { it.copy(runbooks = null) }
            return
        }
        buildRunbooks()
    }

    private suspend fun buildRunbooks() {
        val books = answers[Reading.Books] ?: return
        val built = page<PhoneRunbooksPage>("runbooks", PhoneJson.obj("books" to books, "home" to home)) ?: _state.value.runbooks
        _state.update { it.copy(runbooks = built) }
    }

    suspend fun setRunbook(id: String, on: Boolean) {
        change(id) {
            answers[Reading.Books] = session.change(PhoneRequest.`runbookSet`, listOf(JsonPrimitive(id), JsonPrimitive(on)))
            buildRunbooks()
        }
    }

    // Reading and changing

    private suspend fun ask(channel: PhoneRequest, args: List<JsonElement> = emptyList()): Answer = try {
        Answer.Value(session.read(channel.raw, args))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: PhoneError.Unavailable) {
        Answer.Away
    } catch (_: PhoneError) {
        Answer.Refused
    }

    /**
     * Keeps a page's own answers when every one came. One refused leaves the page unread; one out of reach leaves the
     * last reading as it was.
     */
    private fun keep(read: List<Pair<Reading, Answer>>): Boolean {
        away = false
        val values = mutableListOf<Pair<Reading, JsonElement>>()
        for ((reading, answer) in read) when (answer) {
            is Answer.Value -> values += reading to answer.value
            Answer.Away -> away = true
            Answer.Refused -> {
                read.forEach { answers.remove(it.first) }
                return false
            }
        }
        if (away) return false
        answers.putAll(values)
        return true
    }

    /** An answer a page can do without: refused, it reads as [otherwise]; out of reach, the last one stays. */
    private fun take(reading: Reading, answer: Answer, otherwise: JsonElement) {
        when (answer) {
            is Answer.Value -> answers[reading] = answer.value
            Answer.Refused -> answers[reading] = otherwise
            Answer.Away -> answers.putIfAbsent(reading, otherwise)
        }
    }

    /** One page from the answers; null when the script cannot build it, and the caller keeps the page it last drew. */
    private suspend inline fun <reified P> page(name: String, input: JsonObject): P? {
        val text = words.page(name, PhoneJson.write(input)) ?: return null
        // A `SerializationException`, a page missing a field the phone draws, is one of these.
        return try { PhoneJson.format.decodeFromString<P>(text) } catch (_: IllegalArgumentException) { null }
    }

    private suspend fun change(id: String, work: suspend () -> Unit): Boolean {
        if (!session.canChange || id in _state.value.changing) return false
        _state.update { it.copy(changing = it.changing + id, problem = null) }
        return try {
            work()
            true
        } catch (error: PhoneError) {
            _state.update { it.copy(problem = error.message) }
            false
        } finally {
            _state.update { it.copy(changing = it.changing - id) }
        }
    }

    companion object {
        /** Pause all's id among what is changing. */
        const val PAUSE_ALL = "pause-all"
    }
}
