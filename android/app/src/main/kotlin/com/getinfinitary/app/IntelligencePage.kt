package com.getinfinitary.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneIntelligencePage

/**
 * Settings → Intelligence on the phone: every account the computer's Intelligence lists, in its order and its words,
 * grouped by the computer it is signed in on, each with its allowance windows and its one verdict. It only shows: signing
 * in, pausing and removing stay on the computer, and a row that waits for a sign-in says where.
 */
@Composable
internal fun IntelligencePage(page: PhoneIntelligencePage) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
        Text(page.summary, style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.weight(1f).testTag("intelligence-summary"))
        page.asOf?.let { Text(it, style = PhoneFonts.mono, color = palette.muted, modifier = Modifier.testTag("intelligence-as-of")) }
    }
    for (group in page.groups) {
        Column(Modifier.testTag("intelligence-group-${group.id}"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            group.label?.let { label ->
                Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
                    SectionLabel(label)
                    Spacer(Modifier.weight(1f))
                    group.note?.let { Text(it, style = PhoneFonts.micro, color = palette.warning, modifier = Modifier.testTag("intelligence-away-${group.id}")) }
                }
            }
            group.line?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary) }
            val empty = group.empty
            if (empty != null) NoteLine(empty, color = palette.muted)
            else Group { for (row in group.rows) AccountRow(row) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        for (mark in page.marks) {
            Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
                AccountMark(mark.mark)
                Text(mark.words, style = PhoneFonts.caption, color = palette.secondary)
            }
        }
        NoteLine(page.foot, Modifier.testTag("intelligence-foot"))
    }
}

/** A mark beside an account's name: the crew's preferred account in the accent, the first mate's as a small tag. */
@Composable
private fun AccountMark(mark: String) {
    val palette = LocalPalette.current
    if (mark.length == 1) Text(mark, style = PhoneFonts.callout, color = palette.accent)
    else Text(
        mark, style = PhoneFonts.micro, color = palette.secondary,
        modifier = Modifier.border(1.dp, palette.line, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** One account; a row after the first of a one-at-a-time group names its provider dimmed, and one not in use is dimmed. */
@Composable
private fun AccountRow(row: PhoneIntelligencePage.Row) {
    val palette = LocalPalette.current
    val seat = row.group
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = PhoneTheme.space4).testTag("intelligence-account-${row.id}"),
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
    ) {
        if (seat != null) Rail(seat, Modifier.fillMaxHeight().testTag("intelligence-stop-${row.id}"))
        Column(Modifier.weight(1f).padding(vertical = PhoneTheme.space3), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
                Dot(row.dot)
                Text(row.provider, style = PhoneFonts.body, color = if (seat != null && seat.place != "first") palette.muted else palette.text)
                for (mark in row.marks) AccountMark(mark)
                Spacer(Modifier.weight(1f))
                row.verdict?.let { verdict ->
                    Text(
                        verdict.text, style = PhoneFonts.mono, color = verdictColor(verdict.tone), textAlign = TextAlign.End,
                        modifier = Modifier.testTag("intelligence-verdict-${row.id}"),
                    )
                }
            }
            seat?.caption?.let { Text(it, style = PhoneFonts.micro, color = palette.muted, modifier = Modifier.testTag("intelligence-caption-${row.id}")) }
            Column(Modifier.alpha(if (seat?.dimmed == true) 0.62f else 1f), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
                Text(listOf(row.name, row.sub).filter { it.isNotEmpty() }.joinToString(" · "), style = PhoneFonts.mono, color = palette.secondary, maxLines = 2)
                for (meter in row.meters) Meter(meter)
            }
            row.state?.let {
                Text(it.text, style = PhoneFonts.callout, color = if (it.danger) palette.danger else palette.secondary, modifier = Modifier.testTag("intelligence-state-${row.id}"))
            }
            row.signIn?.let { Text(it, style = PhoneFonts.callout, color = palette.text, modifier = Modifier.testTag("intelligence-sign-in-${row.id}")) }
        }
    }
}

@Composable
private fun verdictColor(tone: String) = when (tone) {
    "ok", "warn", "danger" -> toneColor(tone)
    else -> LocalPalette.current.secondary
}

/**
 * An account's stop on its provider's rail, as the computer draws it (design skill `OneAtATime.prompt.md`): lit in the
 * accent for the account in use, hollow for another, the rail running on to the next row's stop. Switching stays on the
 * computer.
 */
@Composable
private fun Rail(seat: PhoneIntelligencePage.Seat, modifier: Modifier) {
    val palette = LocalPalette.current
    Canvas(modifier.width(20.dp).clearAndSetSemantics { contentDescription = seat.stop }) {
        val x = size.width / 2
        val line = 2.dp.toPx()
        val radius = 7.dp.toPx()
        // The stop sits level with the provider's name, below the row's top padding.
        val y = (PhoneTheme.space3 + 11.dp).toPx()
        if (seat.place != "first") drawRect(palette.lineStrong, Offset(x - line / 2, 0f), Size(line, y - radius))
        if (seat.place != "last") drawRect(palette.lineStrong, Offset(x - line / 2, y + radius), Size(line, size.height - y - radius))
        if (seat.inUse) {
            drawCircle(palette.accentDim, 10.dp.toPx(), Offset(x, y))
            drawCircle(palette.accent, radius, Offset(x, y))
        } else {
            drawCircle(palette.panel, radius, Offset(x, y))
            drawCircle(palette.muted, radius - line / 2, Offset(x, y), style = Stroke(line))
        }
    }
}

/**
 * One allowance window, as the computer's micro meter: its name, how much is left as a bar and a number, where the reset
 * clock stands as a tick on the bar, and when it resets, in the computer's own tones.
 */
@Composable
private fun Meter(meter: PhoneIntelligencePage.Meter) {
    val palette = LocalPalette.current
    val bar = when (meter.bar) {
        "warn" -> palette.warning
        "accent" -> palette.accent
        "ok" -> palette.ok
        "danger" -> palette.danger
        else -> palette.idle
    }
    val figure = when (meter.figure) {
        "fg-1" -> palette.text
        "warn" -> palette.warning
        "danger" -> palette.danger
        else -> palette.muted
    }
    Column(
        Modifier.clearAndSetSemantics { contentDescription = listOfNotNull(meter.label, meter.text, meter.reset).joinToString(", ") }
            .testTag("intelligence-meter-${meter.id}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            Text(meter.label, style = PhoneFonts.micro, color = palette.secondary, maxLines = 1, modifier = Modifier.width(64.dp))
            Canvas(Modifier.weight(1f).height(8.dp)) {
                val thick = 4.dp.toPx()
                val top = (size.height - thick) / 2
                val round = CornerRadius(thick / 2)
                drawRoundRect(palette.line, Offset(0f, top), Size(size.width, thick), round)
                drawRoundRect(bar, Offset(0f, top), Size(size.width * (meter.fill / 100).coerceIn(0.0, 1.0).toFloat(), thick), round)
                meter.clock?.let { clock ->
                    val tick = 1.5.dp.toPx()
                    drawRect(palette.text, Offset(minOf(size.width - tick, size.width * (clock / 100).toFloat()), 0f), Size(tick, size.height))
                }
            }
            Text(meter.text, style = PhoneFonts.mono, color = figure, textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
        }
        meter.reset?.let { Text(it, style = PhoneFonts.micro, color = palette.muted, modifier = Modifier.padding(start = 64.dp + PhoneTheme.space2)) }
    }
}
