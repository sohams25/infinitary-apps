package com.getinfinitary.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneChoice
import com.getinfinitary.kit.PhoneFact
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings
import kotlinx.coroutines.delay

/** A page opened inside one of the computer's sections. */
internal sealed interface SettingsDetail {
    data class Rule(val id: String) : SettingsDetail
    data class Review(val id: String) : SettingsDetail
    data class Project(val id: String) : SettingsDetail
}

/**
 * Where Settings stands inside the computer's own pages (docs/android.md, "Settings pages in the computer's words"): the
 * pages opened under a section, outermost first. Back closes the deepest one the computer's answers still hold, so a rule
 * deleted or a project removed on the computer falls back to its list.
 */
@Stable
internal class ComputerPages(private val settings: PhoneSettings, private val session: PhoneSession) {
    var path by mutableStateOf(emptyList<SettingsDetail>())
        private set

    /** The page shown: the deepest opened one the computer's answers still hold. */
    fun detail(state: PhoneSettings.State): SettingsDetail? = path.lastOrNull { detail ->
        when (detail) {
            is SettingsDetail.Rule -> state.rule?.id == detail.id
            is SettingsDetail.Review -> state.rule?.takeIf { it.id == detail.id }?.review != null
            is SettingsDetail.Project -> state.projects?.projects?.any { it.id == detail.id } == true
        }
    }

    /** Opens a page; `over` keeps the one under it, as a rule's review opens over the rule. */
    fun open(detail: SettingsDetail, over: Boolean = false) {
        settings.clearProblem()
        val rule = (detail as? SettingsDetail.Rule)?.id ?: (detail as? SettingsDetail.Review)?.id
        if (!over && rule != null) session.launch { settings.openRule(rule) }
        path = if (over) path + detail else listOf(detail)
    }

    /** One page back; false when none is open, and Back leaves the section. */
    fun back(): Boolean {
        settings.clearProblem()
        val shown = detail(settings.state.value)
        val opened = path.isNotEmpty()
        path = if (shown != null) path.take(path.lastIndexOf(shown)) else emptyList()
        if (path.none { it !is SettingsDetail.Project }) settings.closeRule()
        return opened
    }

    /** Leaves every page: the section closed, or Settings did. */
    fun clear() {
        path = emptyList()
        settings.closeRule()
        settings.clearProblem()
    }
}

internal val PhoneSettings.Section.title: String
    get() = when (this) {
        PhoneSettings.Section.Projects -> PhoneMessages.`panelSettingsProjects`()
        PhoneSettings.Section.Intelligence -> PhoneMessages.`panelSettingsIntelligence`()
        PhoneSettings.Section.Runbooks -> PhoneMessages.`panelSettingsRunbooks`()
        PhoneSettings.Section.Usage -> PhoneMessages.`panelSettingsUsage`()
        PhoneSettings.Section.Automation -> PhoneMessages.`panelSettingsAutomation`()
    }

internal val PhoneSettings.Section.icon: ImageVector
    get() = when (this) {
        PhoneSettings.Section.Projects -> PhoneIcons.folder
        PhoneSettings.Section.Intelligence -> PhoneIcons.sparkles
        PhoneSettings.Section.Runbooks -> PhoneIcons.bookOpen
        PhoneSettings.Section.Usage -> PhoneIcons.chart
        PhoneSettings.Section.Automation -> PhoneIcons.clock
    }

/** The section's row line, the page's state in the computer's words; null keeps its row off Settings until every page was asked once. */
internal fun PhoneSettings.State.summary(section: PhoneSettings.Section): String? = if (!read) null else when (section) {
    PhoneSettings.Section.Projects -> projects?.summary
    PhoneSettings.Section.Intelligence -> intelligence?.summary
    PhoneSettings.Section.Runbooks -> runbooks?.summary
    PhoneSettings.Section.Usage -> usage?.summary
    PhoneSettings.Section.Automation -> automation?.summary
}

/**
 * Reads what Settings shows: every page on the list, for its rows' lines, or the open section. It reads at once as a page
 * opens, when the computer comes into reach, and once a burst of the computer's Settings news settles; Intelligence also
 * reads every ten seconds and Automation every thirty, as the computer's own pages do, and Usage as the work moves on.
 */
@Composable
internal fun FollowComputerPages(session: PhoneSession, settings: PhoneSettings, pages: ComputerPages, section: PhoneSettings.Section?) {
    val reach by session.reach.collectAsState()
    val revision by session.settingsRevision.collectAsState()
    val board by session.taskBoard.collectAsState()
    val place = section to pages.path.lastOrNull()
    var followed by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(place, reach, revision, board.takeIf { section == PhoneSettings.Section.Usage }) {
        if (followed == place) delay(BURST_MS)
        followed = place
        if (section == null) {
            settings.refresh()
            return@LaunchedEffect
        }
        settings.refresh(section)
        val every = when (section) {
            PhoneSettings.Section.Intelligence -> 10_000L
            PhoneSettings.Section.Automation -> 30_000L
            else -> return@LaunchedEffect
        }
        while (true) {
            delay(every)
            settings.refresh(section)
        }
    }
}

private const val BURST_MS = 400L

/** One of the computer's own sections, or the page opened under it; a section the computer stopped answering leaves for the list. */
@Composable
internal fun ComputerSection(session: PhoneSession, settings: PhoneSettings, pages: ComputerPages, section: PhoneSettings.Section, back: () -> Unit) {
    val state by settings.state.collectAsState()
    FollowComputerPages(session, settings, pages, section)
    DisposableEffect(pages) { onDispose { pages.clear() } }
    val gone = state.read && state.summary(section) == null
    LaunchedEffect(gone) { if (gone) { pages.clear(); back() } }
    val detail = pages.detail(state)
    if (detail == null) Heading(section.title)
    when (section) {
        PhoneSettings.Section.Intelligence -> state.intelligence?.let { IntelligencePage(it) }
        PhoneSettings.Section.Usage -> state.usage?.let { UsagePage(it, session, settings) }
        PhoneSettings.Section.Runbooks -> state.runbooks?.let { RunbooksPage(it, state, session, settings) }
        PhoneSettings.Section.Projects -> {
            val project = (detail as? SettingsDetail.Project)?.let { open -> state.projects?.projects?.firstOrNull { it.id == open.id } }
            if (project != null) ProjectPage(project, state, session, settings)
            else state.projects?.let { ProjectsPage(it) { id -> pages.open(SettingsDetail.Project(id)) } }
        }
        PhoneSettings.Section.Automation -> {
            val rule = state.rule
            val review = rule?.review
            when {
                detail is SettingsDetail.Review && rule != null && review != null -> RuleReviewPage(rule, review, state, session, settings) { pages.back() }
                detail is SettingsDetail.Rule && rule != null -> RulePage(rule, state, session, settings) { pages.open(SettingsDetail.Review(rule.id), over = true) }
                else -> state.automation?.let { page ->
                    AutomationPage(page, state, session, settings, open = { pages.open(SettingsDetail.Rule(it)) }, review = { pages.open(SettingsDetail.Review(it)) })
                }
            }
        }
    }
}

/** Whether the computer takes this phone's changes now. */
@Composable
internal fun changesOn(session: PhoneSession): Boolean = session.changesOff.collectAsState().value == null

/** The name a page under a section leads with: a rule's, a project's, or a review's question; it wraps rather than cut short. */
@Composable
internal fun PageName(words: String) {
    Text(words, style = PhoneFonts.title, color = LocalPalette.current.text, modifier = Modifier.semantics { heading() }.testTag("settings-page-name"))
}

@Composable
internal fun SectionLabel(words: String) {
    Text(words.uppercase(), style = PhoneFonts.micro, color = LocalPalette.current.secondary, modifier = Modifier.semantics { heading() })
}

/** A quiet line under a page or a group: what it is, or where the rest is done. */
@Composable
internal fun NoteLine(words: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.secondary) {
    Text(words, style = PhoneFonts.callout, color = color, modifier = modifier)
}

/** Why a change did not go through, in the computer's words, under the control that asked for it. */
@Composable
internal fun ProblemLine(problem: String?) {
    if (problem != null) Text(problem, style = PhoneFonts.callout, color = LocalPalette.current.warning, modifier = Modifier.testTag("settings-problem"))
}

/** The computer's status dot (the design skill's StatusDot): a hollow ring for nothing read yet. */
@Composable
internal fun Dot(tone: String) {
    val palette = LocalPalette.current
    val look = Modifier.size(8.dp).clip(CircleShape)
    if (tone == "ring") Box(look.border(1.dp, palette.secondary, CircleShape))
    else Box(look.background(toneColor(tone)))
}

/** A dot's tone in this phone's palette; a tone this phone does not know reads as idle. */
@Composable
internal fun toneColor(tone: String): Color {
    val palette = LocalPalette.current
    return when (tone) {
        "ok" -> palette.ok
        "warn" -> palette.warning
        "danger" -> palette.danger
        "busy" -> palette.hot
        "captain" -> palette.captain
        else -> palette.idle
    }
}

/** A page's facts as the computer lists them: each term over its value, the prompt in its own box, a list one entry a line. */
@Composable
internal fun Facts(facts: List<PhoneFact>, name: String) {
    if (facts.isEmpty()) return
    val palette = LocalPalette.current
    Group {
        for (fact in facts) {
            Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(fact.term, style = PhoneFonts.caption, color = palette.secondary)
                if (fact.prompt == true) {
                    SelectionContainer {
                        Text(
                            fact.value, style = PhoneFonts.mono, color = palette.text,
                            modifier = Modifier.fillMaxWidth().background(palette.surface, RoundedCornerShape(PhoneTheme.controlRadius))
                                .padding(PhoneTheme.space3).testTag("$name-prompt"),
                        )
                    }
                } else for (line in fact.lines ?: listOf(fact.value)) Text(line, style = PhoneFonts.body, color = palette.text)
            }
        }
    }
}

/**
 * A short set of choices, the one picked lit in the accent, as the computer's pills; Tab reaches each and Enter picks it,
 * and with one focused the left and right arrows step the pick, the ends holding.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Pills(choices: List<PhoneChoice>, value: String, tag: String, enabled: Boolean = true, choose: (String) -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(PhoneTheme.controlRadius)
    fun step(by: Int): Boolean {
        val next = choices.getOrNull(choices.indexOfFirst { it.value == value } + by) ?: return true
        if (enabled) choose(next.value)
        return true
    }
    FlowRow(
        Modifier.selectableGroup().testTag(tag).onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionLeft -> step(-1)
                Key.DirectionRight -> step(1)
                else -> false
            }
        },
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
    ) {
        for (choice in choices) {
            val picked = choice.value == value
            Box(
                Modifier.heightIn(min = 40.dp).clip(shape).background(if (picked) palette.accentDim else palette.panel.copy(alpha = 0f))
                    .border(1.dp, if (picked) palette.accent else palette.lineStrong, shape)
                    .selectable(picked, enabled = enabled, role = Role.RadioButton) { if (!picked) choose(choice.value) }
                    .padding(horizontal = PhoneTheme.space4).testTag("$tag-${choice.value}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(choice.label, style = PhoneFonts.callout, color = if (picked) palette.text else if (enabled) palette.secondary else palette.muted)
            }
        }
    }
}

/** A row with the computer's switch: the whole row toggles it, and it waits while its change is out. */
@Composable
internal fun SwitchRow(on: Boolean, enabled: Boolean, tag: String, set: (Boolean) -> Unit, words: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = set)
            .padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { words() }
        Switch(
            on, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent, uncheckedTrackColor = palette.panel,
                uncheckedThumbColor = palette.muted, uncheckedBorderColor = palette.lineStrong,
            ),
        )
    }
}
