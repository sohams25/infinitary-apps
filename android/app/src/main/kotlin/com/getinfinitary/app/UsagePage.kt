package com.getinfinitary.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings
import com.getinfinitary.kit.PhoneUsagePage

/**
 * Settings → Usage on the phone: the period's total, its days, its models and where it went, in the computer's own figures
 * and words. It only shows; the period and the unit are the two things a person changes here, and neither changes
 * anything on the computer.
 */
@Composable
internal fun UsagePage(page: PhoneUsagePage, session: PhoneSession, settings: PhoneSettings) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
        Pills(page.periods, page.period, "usage-period") { period -> session.launch { settings.setUsagePeriod(period) } }
        Pills(page.units, page.unit, "usage-unit") { unit -> session.launch { settings.setUsageUnit(unit) } }
        Text(page.label, style = PhoneFonts.mono, color = palette.muted, modifier = Modifier.testTag("usage-label"))
    }
    val empty = page.empty
    if (empty != null) {
        Column(Modifier.testTag("usage-empty"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            Text(empty.title, style = PhoneFonts.headline, color = palette.text)
            NoteLine(empty.line)
        }
    } else {
        Readouts(page.readouts)
        Daily(page.daily)
        Models(page.models)
        Places(page.where)
    }
    Column(Modifier.testTag("usage-milestone"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(page.milestone.title, style = PhoneFonts.callout, color = palette.text)
        Text(page.milestone.note, style = PhoneFonts.caption, color = palette.secondary)
    }
    NoteLine(page.foot, Modifier.testTag("usage-foot"))
}

@Composable
private fun Readouts(readouts: List<PhoneUsagePage.Readout>) {
    val palette = LocalPalette.current
    readouts.firstOrNull()?.let { total ->
        Column(Modifier.testTag("usage-total")) {
            Text(total.label, style = PhoneFonts.caption, color = palette.secondary)
            Text(total.value, style = PhoneFonts.display, color = palette.text, maxLines = 1)
            Text(total.note, style = PhoneFonts.caption, color = palette.muted)
        }
    }
    // The tiles stand as tall as the tallest, so a note that wraps in one leaves them level.
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
        val shape = RoundedCornerShape(PhoneTheme.controlRadius)
        for (readout in readouts.drop(1)) {
            Column(Modifier.weight(1f).fillMaxHeight().background(palette.panel, shape).border(1.dp, palette.line, shape).padding(PhoneTheme.space3)) {
                Text(readout.label, style = PhoneFonts.caption, color = palette.secondary)
                Text(readout.value, style = PhoneFonts.title, color = palette.text)
                Text(readout.note, style = PhoneFonts.caption, color = palette.muted)
            }
        }
    }
}

/** One bar a day against the period's largest day, today last and lighter because it is still filling. */
@Composable
private fun Daily(daily: PhoneUsagePage.Daily) {
    val palette = LocalPalette.current
    Column(Modifier.testTag("usage-daily"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        Row {
            SectionLabel(daily.title)
            Spacer(Modifier.weight(1f))
            Text(daily.note, style = PhoneFonts.micro, color = palette.muted)
        }
        Text(daily.peak, style = PhoneFonts.micro, color = palette.muted)
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val bars = daily.bars
            if (bars.isEmpty()) return@Canvas
            val gap = if (bars.size > 60) 0f else 2.dp.toPx()
            val width = maxOf(1f, (size.width - gap * (bars.size - 1)) / bars.size)
            drawRect(palette.line, Offset(0f, size.height - 1), Size(size.width, 1f))
            bars.forEachIndexed { index, bar ->
                if (bar.share <= 0) return@forEachIndexed
                val height = maxOf(2f, (size.height - 1) * bar.share.toFloat())
                drawRoundRect(
                    palette.accent.copy(alpha = if (index == bars.size - 1) 0.45f else 1f),
                    Offset(index * (width + gap), size.height - 1 - height), Size(width, height), CornerRadius(minOf(2.dp.toPx(), width / 2)),
                )
            }
        }
        Row {
            Text(daily.first, style = PhoneFonts.micro, color = palette.muted)
            Spacer(Modifier.weight(1f))
            Text(daily.last, style = PhoneFonts.micro, color = palette.muted)
        }
    }
}

@Composable
private fun Models(models: PhoneUsagePage.Models) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        SectionLabel(models.title)
        Group {
            for (model in models.rows) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space3).testTag("usage-model-${model.id}"),
                    horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(model.name, style = PhoneFonts.body, color = palette.text)
                        Text(model.line, style = PhoneFonts.caption, color = palette.secondary)
                    }
                    Text(model.value, style = PhoneFonts.mono, color = palette.text)
                }
            }
        }
    }
}

@Composable
private fun Places(places: PhoneUsagePage.Places) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        SectionLabel(places.title)
        Group {
            for (place in places.rows) {
                val top = place.depth == 0
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = if (top) PhoneTheme.space3 else PhoneTheme.space2)
                        .testTag("usage-where-${place.id}"),
                    horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
                ) {
                    Text(
                        place.name, style = if (top) PhoneFonts.body else PhoneFonts.callout, color = if (top) palette.text else palette.secondary,
                        modifier = Modifier.weight(1f).padding(start = if (top) 0.dp else PhoneTheme.space4),
                    )
                    Text(place.value, style = PhoneFonts.mono, color = if (top) palette.text else palette.secondary)
                }
            }
        }
        Text(places.legend, style = PhoneFonts.caption, color = palette.muted)
    }
}
