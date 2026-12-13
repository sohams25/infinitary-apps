package com.getinfinitary.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import com.getinfinitary.kit.isNull
import com.getinfinitary.kit.list
import com.getinfinitary.kit.numeric
import com.getinfinitary.kit.text
import kotlinx.serialization.json.JsonElement

/**
 * The Mac's count of the picks, as a stepper through the body's reachable questions (docs/keyboard.md, "Moving between a
 * card's questions"): a press on the count goes to the next question with no answer, and from two questions on an arrow
 * before it goes to the previous question and one after it to the next, each going round past either end.
 */
@Composable
internal fun AnswersCount(reading: JsonElement, enabled: Boolean, step: (step: Int, unpicked: Boolean) -> Unit) {
    val palette = LocalPalette.current
    val of = reading["of"].numeric?.toInt() ?: return
    val answered = reading["answered"].numeric?.toInt() ?: 0
    // As the Mac counts: the picks a person made, the required questions still waiting, and those left to their Default.
    val picked = reading["answers"].list.count { !it["skipped"].flag && (it["values"].list.isNotEmpty() || !it["written"].isNull) }
    val words = PhoneCardWords.answersLine(
        answered = picked, of = of, changed = reading["changed"].numeric?.toInt() ?: 0,
        toAnswer = maxOf(0, of - answered), defaults = reading["defaults"].numeric?.toInt() ?: 0,
    )
    val steps = reading["steps"].numeric?.toInt() ?: 0
    // The choices' row breaks its lines at the count's whole width, so the choices move on before the count wraps.
    if (steps == 0) {
        Text(words, style = PhoneFonts.mono, color = palette.secondary, modifier = Modifier.width(IntrinsicSize.Max).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).testTag("card-answers"))
        return
    }
    val hint = PhoneMessages.`commandCardsUnansweredQuestion`()
    Row(Modifier.width(IntrinsicSize.Max), verticalAlignment = Alignment.CenterVertically) {
        if (steps > 1) Arrow(PhoneIcons.chevronLeft, PhoneMessages.`uiCardPreviousQuestion`(), "card-question-previous", enabled) { step(-1, false) }
        Text(
            words, style = PhoneFonts.mono, color = palette.secondary,
            // The words give way before the arrows do: a long count wraps rather than pushing the next arrow out.
            modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 4.dp)
                .clickable(enabled = enabled, role = Role.Button) { step(1, true) }
                .semantics { contentDescription = "$words. $hint"; onClick(hint) { if (enabled) step(1, true); enabled } }
                .testTag("card-answers"),
        )
        if (steps > 1) Arrow(PhoneIcons.chevronRight, PhoneMessages.`uiCardNextQuestion`(), "card-question-next", enabled) { step(1, false) }
    }
}

@Composable
private fun Arrow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.sizeIn(minWidth = 36.dp, minHeight = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = LocalPalette.current.secondary, modifier = Modifier.size(14.dp)) }
}

/**
 * What the front card does for a hardware keyboard, which the workspace's key handler runs through `CardPaging.front`:
 * step through its questions with Ctrl+J and Ctrl+Shift+J, put itself aside with Ctrl+Shift+M (docs/keyboard.md) and turn over
 * to its thread and back with Ctrl+\, which `turn` answers false for a card with no thread.
 */
internal class CardKeys(val step: (Int) -> Boolean, val putAside: () -> Boolean, val turn: () -> Boolean = { false })
