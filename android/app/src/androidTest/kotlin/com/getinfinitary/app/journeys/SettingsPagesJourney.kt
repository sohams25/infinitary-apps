package com.getinfinitary.app.journeys

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The settings-pages part (docs/android.md, "Settings pages in the computer's words"; the iPhone's `testSettingsPages`).
 * Intent: INF-3563, the approved plan and the captain's choices on it: Settings shows the computer's Intelligence (the
 * allowance only), Automation (Pause, Resume, Pause all, and a draft turned on after the computer's review), Usage (read
 * only), Projects and Runbooks, in the computer's own words, and signing in stays on the computer; INF-10022, a
 * pay-per-use account says what it spent this month; issue #287, a project's decision cards start at Ask me. Data: the
 * test home starts with four accounts, the allowance readings of three, two projects, a few weeks of recorded usage and
 * four automations (tests/helpers/phoneSettings.ts), each written by the computer's own writers. Completion: each page
 * shows what the computer holds; each change asked here is the computer's own afterwards (`settings-state`); a new
 * allowance reading reaches the open page. Pages open and change by taps; a set of choices steps with the arrow keys and a
 * runbook's switch turns with Enter, the keyboard paths these pages offer. The iPhone's Command-Comma and Command-[ have
 * no Android counterpart on these pages: Back here is the system's, which Escape matches (`PhoneSheet`), and the arrows
 * and Return that walk an iPhone page's stops are Tab and Enter on Android, left out here.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsPagesJourney : JoinedJourney() {
    @Test
    fun testSettingsPages() {
        joinByLink(JourneyHome.link())
        val start = JourneyHome.call("settings-state", method = "GET")
        val rules = start.getJSONObject("rules")
        val morning = rules.getJSONObject("morning").getString("id")
        val weekly = rules.getJSONObject("weekly").getString("id")
        val draft = rules.getJSONObject("draft").getString("id")
        val once = rules.getJSONObject("once").getString("id")
        val books = start.getJSONObject("runbooks")

        // The list: the computer's sections between Appearance and Integrations, in the computer's order, each row saying
        // its state in the computer's words, and General below them.
        tap("settings-button")
        val rows = listOf("computer", "appearance", "projects", "intelligence", "runbooks", "usage", "automation", "integrations")
            .map { "settings-$it" } + "settings-version"
        for (row in rows) waitFor("$row to show", 20_000) { exists(hasTestTag(row)) }
        for ((above, below) in rows.zipWithNext()) assertTrue("$above sits above $below", top(above) < top(below))
        val on = books.keys().asSequence().count { books.getBoolean(it) }
        shows("settings-projects", "2 projects")
        shows("settings-intelligence", "4 accounts · 1 needs a sign-in")
        shows("settings-runbooks", "$on on · ${books.length() - on} off")
        shows("settings-usage", "19.00M tokens · Last 30 days")
        shows("settings-automation", "1 active · 1 paused")
        picture("settings-pages")

        intelligence()
        back()
        automation(morning, weekly, draft, once)
        back()
        tap("settings-usage")
        usage()
        back()
        tap("settings-projects")
        projects()
        back()
        tap("settings-runbooks")
        runbooks()
        back()
        waitFor("the list") { exists(hasTestTag("settings-version")) }
        back()
        waitFor("Settings to close") { !exists(hasTestTag("settings-sheet")) }
    }

    private fun intelligence() {
        tap("settings-intelligence")
        waitFor("the summary") { exists(hasTestTag("intelligence-summary") and hasText("4 accounts · 1 needs a sign-in")) }
        val accounts = listOf("personal", "work", "team", "metered").map { "intelligence-account-acct_phone_$it" }
        for (account in accounts) waitFor("$account to show") { exists(hasTestTag(account)) }
        for ((above, below) in accounts.zipWithNext()) assertTrue("The computer's order", top(above) < top(below))
        shows(accounts[0], "Personal")
        shows(accounts[0], "Plus · ada@example.com")
        assertTrue(exists(meter("session, 74%")))
        assertTrue(exists(meter("weekly, 62%")))
        assertTrue("The row's one verdict", exists(hasTestTag("intelligence-verdict-acct_phone_personal")))
        assertTrue(exists(hasTestTag("intelligence-sign-in-acct_phone_work") and hasText("Sign in on $FIRST_HOME.")))
        // A stale reading keeps its last figure.
        assertTrue(exists(meter("credits, 57%")))
        // The captain's choice: the page shows the allowance only, so no account's row has anything to press or turn.
        for (account in accounts) {
            assertFalse("$account has nothing to press", exists(hasTestTag(account) and hasAnyDescendant(hasClickAction() or isToggleable())))
        }
        shows("intelligence-foot", "Sign-ins stay on $FIRST_HOME.")
        // INF-10022: a pay-per-use account with no allowance reader says what it spent this month, its replies with no price counted.
        shows("intelligence-state-acct_phone_metered", "About \$0.0036 this month, estimated · 1 reply had no price")

        val left = JourneyHome.call("settings-allowance").getInt("session")
        waitFor("the new reading", 30_000) { exists(meter("session, $left%")) }
        picture("settings-intelligence")
    }

    private fun automation(morning: String, weekly: String, draft: String, once: String) {
        tap("settings-automation")
        waitFor("Pause all") { exists(hasTestTag("automation-pause-all")) }
        // Each row: its name, its schedule, then its next run under its term, or its state alone when it has none.
        val rows = listOf(
            morning to listOf("Morning summary", "Every day at 8:00 AM", "Next run"),
            weekly to listOf("Check for outdated packages", "Mondays at 9:30 AM", "Paused"),
            draft to listOf("Friday wrap-up", "Fridays at 4:00 PM", "Draft"),
            once to listOf("Release notes reminder", "Once, ", "Done"),
        )
        for ((id, words) in rows) for (said in words) shows("automation-rule-$id", said)
        assertTrue(exists(hasTestTag("automation-pause-$morning")))
        assertTrue(exists(hasTestTag("automation-resume-$weekly")))
        assertTrue(exists(hasTestTag("automation-review-$draft")))
        for (action in listOf("pause", "resume", "review")) assertFalse("A finished rule has nothing to do", exists(hasTestTag("automation-$action-$once")))
        shows("automation-foot", FIRST_HOME)
        picture("settings-automation")

        tap("automation-pause-$morning")
        waitFor("Resume on the morning rule", 20_000) { exists(hasTestTag("automation-resume-$morning")) }
        keeps("rules.morning.state", "paused")

        tap("automation-resume-$weekly")
        waitFor("Pause on the weekly rule", 20_000) { exists(hasTestTag("automation-pause-$weekly")) }
        keeps("rules.weekly.state", "enabled")

        tap("automation-pause-all")
        waitFor("Pause all to ask") { exists(hasTestTag("automation-pause-all-confirm")) }
        keeps("rules.weekly.state", "enabled")
        tap("automation-pause-all-confirm")
        waitFor("Resume on the weekly rule", 20_000) { exists(hasTestTag("automation-resume-$weekly")) }
        keeps("rules.weekly.state", "paused")
        keeps("rules.morning.state", "paused")

        tap("automation-rule-$morning")
        waitFor("the rule's state") { exists(hasTestTag("rule-state")) }
        assertTrue(exists(hasTestTag("rule-state") and hasText("Paused")))
        assertTrue(exists(hasTestTag("settings-page-name") and hasText("Morning summary")))
        waitFor("the rule's project") { exists(hasText("Project")) && exists(hasText("Website")) }
        waitFor("the prompt", 20_000) { exists(hasTestTag("rule-prompt")) }
        shows("rule-prompt", "Summarize what changed in the project since yesterday. It is ")
        assertFalse("The prompt names its time, as the first mate gets it", exists(hasTestTag("rule-prompt") and hasText("{{", substring = true)))
        assertTrue(exists(hasTestTag("rule-resume")))
        waitFor("no runs yet", 20_000) { exists(hasTestTag("rule-history-empty")) }
        picture("settings-rule")
        back()
        waitFor("Automation") { exists(hasTestTag("automation-pause-all")) }

        tap("automation-rule-$once")
        waitFor("the rule's state") { exists(hasTestTag("rule-state") and hasText("Done")) }
        assertTrue(exists(hasTestTag("settings-page-name") and hasText("Release notes reminder")))
        // It ran at its one time, so its prompt names that time, with nothing left to fill in.
        shows("rule-prompt", "Remind me to send the release notes. It is ")
        assertFalse(exists(hasTestTag("rule-prompt") and hasText("{{", substring = true)))
        val run = tagStarting("rule-run-") and SemanticsMatcher("a run's own row") { node -> node.tag?.removePrefix("rule-run-")?.toIntOrNull() != null }
        waitFor("the run", 20_000) { exists(tagStarting("rule-run-prompt-")) }
        assertFalse("The prompt stays folded until asked for", exists(run and hasAnyDescendant(hasText("Remind me to send the release notes.", substring = true))))
        tap(tagOf(tagStarting("rule-run-prompt-")))
        waitFor("the prompt as sent") { exists(run and hasAnyDescendant(hasText("Remind me to send the release notes. It is ", substring = true))) }
        assertFalse(exists(run and hasAnyDescendant(hasText("{{", substring = true))))
        picture("settings-rule-ran")
        back()
        waitFor("Automation") { exists(hasTestTag("automation-pause-all")) }

        // A draft turns on only from the computer's review.
        tap("automation-review-$draft")
        waitFor("Turn on") { exists(hasTestTag("review-turn-on")) }
        assertTrue(exists(hasTestTag("settings-page-name") and hasText("Turn on this automation?")))
        assertTrue(exists(hasTestTag("review-rule") and hasText("Friday wrap-up")))
        waitFor("its next runs", 20_000) { exists(hasText("Next runs")) }
        assertTrue(exists(hasTestTag("review-back")))
        waitFor("Turn on to take a press") { exists(hasTestTag("review-turn-on") and isEnabled()) }
        keeps("rules.draft.state", "draft")
        picture("settings-review")
        tap("review-turn-on")
        waitFor("Pause on the draft", 20_000) { exists(hasTestTag("automation-pause-$draft")) }
        keeps("rules.draft.state", "enabled")
        // Making, changing and deleting a rule stay on the computer.
        for (words in listOf("New automation", "Edit", "Delete")) assertFalse(words, exists(hasText(words)))
    }

    private fun usage() {
        waitFor("the total") { exists(hasTestTag("usage-total")) }
        shows("usage-total", "19.00M")
        shows("usage-where-firstmate", "First mate")
        shows("usage-milestone", "8 tasks finished")
        // The bar's tabs under the sheet are toggles of their own, so only the sheet is read.
        assertFalse("Usage only shows", exists(isToggleable() and hasAnyAncestor(hasTestTag("settings-sheet"))))
        picture("settings-usage")
        tap(tagOf(tagStarting("usage-unit-") and hasAnyDescendant(hasText("Estimated \$"))))
        shows("usage-total", "\$29.54")
        // The right arrow on the period moves it one along.
        val period = tagStarting("usage-period-")
        assertTrue(exists(period and isSelected() and hasAnyDescendant(hasText("Last 30 days"))))
        step(tagOf(period and isSelected()), Key.DirectionRight)
        waitFor("All recorded time", 20_000) { exists(period and isSelected() and hasAnyDescendant(hasText("All recorded time"))) }
        shows("usage-total", "\$29.54")
    }

    private fun projects() {
        waitFor("Website") { exists(hasTestTag("project-phone-website")) }
        shows("project-phone-website", "Website")
        shows("project-phone-app", "Field notes")
        shows("projects-foot", FIRST_HOME)
        picture("settings-projects")
        tap("project-phone-website")
        val rigor = tagStarting("project-rigor-")
        waitFor("Rigor") { exists(rigor) }
        assertTrue(exists(rigor and isSelected() and hasAnyDescendant(hasText("Default"))))
        assertTrue(exists(hasTestTag("settings-page-name") and hasText("Website")))
        picture("settings-project")

        // Every project starts at Ask me for its decision cards (the approved plan for issue #287); the right arrow chooses
        // Recommend defaults, and on Rigor it chooses Careful.
        val cards = tagStarting("project-decision-cards-")
        assertTrue(exists(cards and isSelected() and hasAnyDescendant(hasText("Ask me"))))
        step(tagOf(cards and isSelected()), Key.DirectionRight)
        waitFor("Recommend defaults", 20_000) { exists(cards and isSelected() and hasAnyDescendant(hasText("Recommend defaults"))) }
        keeps("projects.phone-website.decisionCards", "recommend")

        // Every control of a project waits while one of its changes waits for the computer's answer, so each step after a
        // change waits for its control to take input.
        waitFor("Rigor to take input", 20_000) { exists(rigor and isSelected() and isEnabled()) }
        step(tagOf(rigor and isSelected()), Key.DirectionRight)
        waitFor("Careful", 20_000) { exists(rigor and isSelected() and hasAnyDescendant(hasText("Careful"))) }
        keeps("projects.phone-website.rigor", "reviewed")

        assertTrue("It asks before merging", exists(hasTestTag("project-asks") and isOn()))
        waitFor("the switch to take input", 20_000) { exists(hasTestTag("project-asks") and isEnabled()) }
        tap("project-asks")
        waitFor("it not to ask", 20_000) { exists(hasTestTag("project-asks") and isOff()) }
        keeps("projects.phone-website.autonomy", "true")

        waitFor("Local only to take input", 20_000) { exists(hasTestTag("project-delivery-local-only") and isEnabled()) }
        tap("project-delivery-local-only")
        waitFor("Local only", 20_000) { exists(hasTestTag("project-delivery-local-only") and isSelected()) }
        keeps("projects.phone-website.delivery", "local-only")

        // A cost limit of its own starts at the app's amount; a typed one is kept as typed.
        val own = tagStarting("project-cost-") and hasAnyDescendant(hasText("Own amount"))
        waitFor("Own amount to take input", 20_000) { exists(own and isEnabled()) }
        tap(tagOf(own))
        waitFor("the amount", 20_000) { exists(hasTestTag("project-cost-field")) }
        assertTrue("Nothing to save until the amount changes", exists(hasTestTag("project-cost-save") and isNotEnabled()))
        compose.onNodeWithTag("project-cost-field", useUnmergedTree = true).apply { performTextClearance(); performTextInput("75") }
        waitFor("Save to take a press") { exists(hasTestTag("project-cost-save") and isEnabled()) }
        tap("project-cost-save")
        waitFor("the amount kept", 20_000) { exists(hasTestTag("project-cost-save") and isNotEnabled()) }
        keeps("projects.phone-website.costLimit.usd", "75")
        assertFalse("Every change went through", exists(hasTestTag("settings-problem")))

        back()
        waitFor("the projects") { exists(hasTestTag("project-phone-website")) }
    }

    private fun runbooks() {
        waitFor("the runbooks") { exists(hasTestTag("runbook-delivery")) }
        assertTrue(exists(hasTestTag("runbook-delivery") and isOn()))
        shows("runbooks-foot", FIRST_HOME)
        picture("settings-runbooks")
        tap("runbook-delivery")
        waitFor("delivery off", 20_000) { exists(hasTestTag("runbook-delivery") and isOff()) }
        keeps("runbooks.delivery", "false")
        // Enter on a runbook turns its switch, and its switch waits for its own change's answer as a project's controls do.
        step("runbook-sequences", Key.Enter)
        waitFor("sequences off", 20_000) { exists(hasTestTag("runbook-sequences") and isOff()) }
        keeps("runbooks.sequences", "false")
        waitFor("the switch to take input", 20_000) { exists(hasTestTag("runbook-sequences") and isEnabled()) }
        step("runbook-sequences", Key.Enter)
        waitFor("sequences on", 20_000) { exists(hasTestTag("runbook-sequences") and isOn()) }
        keeps("runbooks.sequences", "true")
    }

    /** Waits for the node with `tag` to hold `words` in its own text or its descendants'. */
    private fun shows(tag: String, words: String) {
        waitFor("$tag to say $words", 20_000) { exists(hasTestTag(tag) and (hasText(words, substring = true) or hasAnyDescendant(hasText(words, substring = true)))) }
    }

    /** What the computer holds at a dotted path of `settings-state`, read once after the page showed the change. */
    private fun keeps(path: String, expected: String) {
        var value: Any? = JourneyHome.call("settings-state", method = "GET")
        for (key in path.split(".")) value = (value as? JSONObject)?.opt(key)
        val kept = when (value) {
            is Number -> value.toDouble().let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
            else -> value.toString()
        }
        assertEquals(path, expected, kept)
    }

    /** A meter, read as the computer's micro meter speaks: its name, then what is left. */
    private fun meter(starts: String) = SemanticsMatcher("a meter reading $starts") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(starts) }
    }

    private fun tagStarting(prefix: String) = SemanticsMatcher("a tag starting $prefix") { it.tag?.startsWith(prefix) == true }

    private val androidx.compose.ui.semantics.SemanticsNode.tag: String? get() = config.getOrNull(SemanticsProperties.TestTag)

    /** The tag of the first node `matcher` finds, once one shows. */
    private fun tagOf(matcher: SemanticsMatcher): String {
        waitFor(matcher.description) { exists(matcher) }
        return compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().first().tag!!
    }

    /** The node's top edge on the screen. */
    private fun top(tag: String): Float = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInWindow.top

    /**
     * Focuses the node with `tag` and presses `key` there, as a keyboard does. A tap leaves the phone in touch mode, where
     * a row or a choice takes no focus, so a key from the keyboard comes first, as it would from a person's.
     */
    private fun step(tag: String, key: Key) {
        device.pressKeyCode(KeyEvent.KEYCODE_TAB)
        compose.onNodeWithTag(tag, useUnmergedTree = true).apply { requestFocus(); performKeyInput { pressKey(key) } }
        compose.waitForIdle()
    }
}
