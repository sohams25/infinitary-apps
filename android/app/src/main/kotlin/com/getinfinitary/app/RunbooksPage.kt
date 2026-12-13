package com.getinfinitary.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.getinfinitary.kit.PhoneRunbooksPage
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings

/**
 * Settings → Runbooks on the phone: the crew's guidance, built in and the person's own, each with the computer's own
 * switch. Writing a runbook and opening its folder need the computer and stay there.
 */
@Composable
internal fun RunbooksPage(page: PhoneRunbooksPage, state: PhoneSettings.State, session: PhoneSession, settings: PhoneSettings) {
    val palette = LocalPalette.current
    val changes = changesOn(session)
    NoteLine(page.lead)
    for (group in page.groups) {
        Column(Modifier.testTag("runbooks-group-${group.id}"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            SectionLabel(group.label)
            group.empty?.let { NoteLine(it, Modifier.testTag("runbooks-empty-${group.id}"), palette.muted) }
            if (group.books.isNotEmpty()) Group {
                for (book in group.books) {
                    SwitchRow(
                        book.enabled, enabled = changes && book.id !in state.changing, tag = "runbook-${book.id}",
                        set = { on -> session.launch { settings.setRunbook(book.id, on) } },
                    ) {
                        Text(book.name, style = PhoneFonts.body, color = palette.text)
                        if (book.description.isNotEmpty()) Text(book.description, style = PhoneFonts.caption, color = palette.secondary)
                        book.error?.let { Text(it, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.testTag("runbook-error-${book.id}")) }
                    }
                }
            }
        }
    }
    ProblemLine(state.problem)
    NoteLine(page.foot, Modifier.testTag("runbooks-foot"))
}
