package com.getinfinitary.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.getinfinitary.kit.PhoneFormats
import com.getinfinitary.kit.PhoneGlance
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneMessages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

private val SMALL = DpSize(110.dp, 110.dp)
private val MEDIUM = DpSize(250.dp, 110.dp)
private val LARGE = DpSize(250.dp, 250.dp)

/**
 * Infinitary's Home Screen widget (docs/android.md, "The Home Screen widget"), a still of the app's Home in the small,
 * medium and large sizes. It draws the record the app keeps (`GlanceStore`), holds no connection and changes nothing, so
 * every tap opens the app. The app draws it again on each write, and Android about every 30 minutes
 * (`glance_widget.xml`), so the time beside its facts and a day's change stay right.
 */
class GlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = GlanceStore(context)
        val kept = withContext(Dispatchers.IO) { store.read() }
        // Collected inside the composition, so each write redraws a widget whose session is already running.
        provideContent {
            val glance by store.records().collectAsState(kept)
            GlanceView(glance, System.currentTimeMillis())
        }
    }
}

class GlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = GlanceWidget()
}

/** The colors the widget draws with: the record's palette for the base the phone draws in, or the app's built-in Dark and Light. */
internal class GlanceColors(record: PhoneGlance.Colors?, dark: Boolean) {
    private val shipped = if (dark) PhoneGlanceColors.dark else PhoneGlanceColors.light
    private val palette = record?.let { if (dark) it.dark else it.light }

    // A color the record holds but cannot be read, such as one a later app writes differently, takes the built-in one.
    private fun of(own: String?, builtIn: String): Color = own?.let(::cssColor) ?: cssColor(builtIn)!!

    val background = of(palette?.background, shipped.background)
    val surface = of(palette?.surface, shipped.surface)
    val line = of(palette?.line, shipped.line)
    val text = of(palette?.text, shipped.text)
    val secondary = of(palette?.secondary, shipped.secondary)
    val muted = of(palette?.muted, shipped.muted)
    val accent = of(palette?.accent, shipped.accent)
    val hot = of(palette?.hot, shipped.hot)
    val wire = of(palette?.wire, shipped.wire)
    val wireDim = of(palette?.wireDim, shipped.wireDim)
}

/**
 * The widget's three sizes, as the iPhone draws them. While cards wait each size lists them; with none waiting it shows
 * the first mate with its working crew; a phone that shows no computer says to open Infinitary. Every size names the
 * time its facts were true.
 */
@Composable
internal fun GlanceView(glance: PhoneGlance?, now: Long) {
    val dark = LocalContext.current.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val colors = GlanceColors(glance?.colors, dark)
    val size = LocalSize.current
    val computer = glance?.computer
    val frame = GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.background).padding(16.dp)
        .let { if (Build.VERSION.SDK_INT >= 31) it.cornerRadius(android.R.dimen.system_app_widget_background_radius) else it.cornerRadius(16.dp) }
    // The small widget is one tap target, its first waiting card or Home; the larger ones link each row and open Home elsewhere.
    val first = glance?.cards?.firstOrNull()
    val tap = if (size == SMALL && first != null && computer != null) PhoneGlanceLink.Card(first.id, computer.pin) else PhoneGlanceLink.Home
    Box(frame.opens(tap)) {
        when {
            glance == null || computer == null -> Join(colors)
            size == LARGE -> Large(glance, computer, colors, now)
            size == MEDIUM -> Medium(glance, computer, colors, now)
            else -> Small(glance, colors, now)
        }
    }
}

/** Small: the count and the first waiting card; with none waiting, the first mate. */
@Composable
private fun Small(glance: PhoneGlance, colors: GlanceColors, now: Long) {
    Column(GlanceModifier.fillMaxSize()) {
        if (glance.listsCards) {
            Count(glance.waiting, colors)
            glance.cards.firstOrNull()?.let { Text(titled(it.key, it.title), GlanceModifier.padding(top = 8.dp), style = look(colors.text, 14), maxLines = 3) }
        } else {
            Calm(glance, colors, 72)
        }
        Spacer(GlanceModifier.defaultWeight())
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Working(glance.working, colors)
            Spacer(GlanceModifier.defaultWeight())
            Text(since(glance, now), style = look(colors.muted, 10, mono = true), maxLines = 1)
        }
    }
}

/** Medium: the count on the left, up to two waiting cards on the right; with none waiting, the first mate beside the working tasks. */
@Composable
private fun Medium(glance: PhoneGlance, computer: PhoneGlance.Computer, colors: GlanceColors, now: Long) {
    Row(GlanceModifier.fillMaxSize()) {
        Column(GlanceModifier.width(104.dp).fillMaxHeight()) {
            if (glance.listsCards) Count(glance.waiting, colors) else FirstMate(glance.working, colors, 64)
            Spacer(GlanceModifier.defaultWeight())
            if (glance.listsCards) Working(glance.working, colors, GlanceModifier.padding(bottom = 4.dp))
            Text(since(glance, now), style = look(colors.muted, 10, mono = true), maxLines = 1)
        }
        Spacer(GlanceModifier.width(1.dp).fillMaxHeight().background(colors.line))
        Column(GlanceModifier.defaultWeight().fillMaxHeight().padding(start = 12.dp)) {
            if (glance.listsCards) {
                val (cards, more) = glance.shown(2)
                Cards(cards, more, computer, 2, colors)
            } else {
                Text(PhoneMessages.cardOverlayNothing(), style = look(colors.text, 14))
                Working(glance.working, colors)
                for (task in glance.tasks.take(2)) TaskRow(task, computer, colors)
            }
        }
    }
}

/** Large: up to three waiting cards, up to three working tasks and the message box. */
@Composable
private fun Large(glance: PhoneGlance, computer: PhoneGlance.Computer, colors: GlanceColors, now: Long) {
    Column(GlanceModifier.fillMaxSize()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            if (glance.listsCards) {
                Text(number(glance.waiting), style = look(colors.text, 34), maxLines = 1)
                Text(PhoneMessages.phoneWorkStateWaitingOnYou(), GlanceModifier.padding(start = 8.dp, bottom = 4.dp), style = look(colors.secondary, 14), maxLines = 1)
            } else {
                Text(PhoneMessages.cardOverlayNothing(), style = look(colors.text, 17, FontWeight.Medium), maxLines = 1)
            }
            Spacer(GlanceModifier.defaultWeight())
            Text(if (computer.name.isEmpty()) since(glance, now) else "${computer.name} · ${since(glance, now)}", style = look(colors.muted, 10, mono = true), maxLines = 1)
        }
        if (glance.listsCards) {
            val (cards, more) = glance.shown(3)
            Cards(cards, more, computer, 1, colors)
        } else {
            Box(GlanceModifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { FirstMate(glance.working, colors, 96) }
        }
        Spacer(GlanceModifier.fillMaxWidth().height(1.dp).background(colors.line))
        Working(glance.working, colors, GlanceModifier.padding(vertical = 8.dp))
        for (task in glance.tasks) TaskRow(task, computer, colors)
        Spacer(GlanceModifier.defaultWeight())
        // The captain's pick on the iPhone's preview: the large widget carries the message box, which only opens Home ready to type.
        MessageBox(colors)
    }
}

/** No computer shown: the first mate and a line saying to open Infinitary. */
@Composable
private fun Join(colors: GlanceColors) {
    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        FirstMate(0, colors, if (LocalSize.current == LARGE) 140 else 72)
        Text(PhoneMessages.phoneWidgetJoin(), GlanceModifier.padding(top = 8.dp), style = look(colors.secondary, 13, align = TextAlign.Center))
    }
}

@Composable
private fun Cards(cards: List<PhoneGlance.Card>, more: Int, computer: PhoneGlance.Computer, lines: Int, colors: GlanceColors) {
    for (card in cards) {
        Row(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp).opens(PhoneGlanceLink.Card(card.id, computer.pin))) {
            Text("○", GlanceModifier.padding(end = 6.dp), style = look(colors.accent, 12))
            Column {
                Text(titled(card.key, card.title), style = look(colors.text, 14), maxLines = lines)
                Text(asked(card), style = look(colors.muted, 10, mono = true), maxLines = 1)
            }
        }
    }
    if (more > 0) Text(PhoneMessages.phoneWidgetMore(more), style = look(colors.muted, 10, mono = true))
}

@Composable
private fun TaskRow(task: PhoneGlance.Task, computer: PhoneGlance.Computer, colors: GlanceColors) {
    Row(GlanceModifier.fillMaxWidth().padding(bottom = 4.dp).opens(PhoneGlanceLink.Task(task.id, computer.pin))) {
        Text("●", GlanceModifier.padding(end = 6.dp), style = look(colors.hot, 10))
        Text(titled(task.key, task.title), style = look(colors.text, 14), maxLines = 1)
    }
}

@Composable
private fun Count(count: Int, colors: GlanceColors) {
    Column {
        Text(number(count), style = look(colors.text, 34), maxLines = 1)
        Text(PhoneMessages.phoneWorkStateWaitingOnYou(), style = look(colors.secondary, 13), maxLines = 2)
    }
}

/** The working count beside the crew's ember dot, as Home's crew summary marks working. */
@Composable
private fun Working(count: Int, colors: GlanceColors, modifier: GlanceModifier = GlanceModifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("●", GlanceModifier.padding(end = 5.dp), style = look(colors.hot, 8))
        Text(PhoneMessages.phoneWidgetWorking(count), style = look(colors.secondary, 10, mono = true), maxLines = 1)
    }
}

/** With no card waiting: the first mate with its working crew, and the line that nothing waits. */
@Composable
private fun Calm(glance: PhoneGlance, colors: GlanceColors, size: Int) {
    FirstMate(glance.working, colors, size)
    Text(PhoneMessages.cardOverlayNothing(), GlanceModifier.fillMaxWidth().padding(top = 6.dp), style = look(colors.secondary, 13, align = TextAlign.Center))
}

@Composable
private fun FirstMate(working: Int, colors: GlanceColors, size: Int) {
    val density = LocalContext.current.resources.displayMetrics.density
    Image(
        ImageProvider(firstMate(working, colors, (size * density).toInt())), PhoneMessages.phoneCharacterFirstMate(),
        GlanceModifier.height(size.dp).width(size.dp), contentScale = ContentScale.Fit,
    )
}

/** The message box as Home draws it; a tap opens Home ready to type, and the widget itself takes no words. */
@Composable
private fun MessageBox(colors: GlanceColors) {
    Row(
        GlanceModifier.fillMaxWidth().height(40.dp).background(colors.surface).cornerRadius(20.dp).padding(horizontal = 14.dp)
            .opens(PhoneGlanceLink.Message),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(PhoneMessages.phoneComposerPlaceholder(), GlanceModifier.defaultWeight(), style = look(colors.muted, 14), maxLines = 1)
        Text("↑", style = look(colors.secondary, 16, FontWeight.Medium))
    }
}

/** The intent that opens Infinitary on `link`: a tap on the widget, or a shortcut's pick. */
internal fun openLink(context: Context, link: PhoneGlanceLink): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(link.url)).setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** A tap that opens `link` in the app. */
@Composable
private fun GlanceModifier.opens(link: PhoneGlanceLink): GlanceModifier =
    clickable(actionStartActivity(openLink(LocalContext.current, link)))

/** The widget's type: Glance draws the system's faces, so the app's own fonts stand as sans serif and monospace. */
private fun look(
    color: Color, size: Int, weight: FontWeight = FontWeight.Normal, mono: Boolean = false, align: TextAlign? = null,
) = TextStyle(
    color = ColorProvider(color), fontSize = size.sp, fontWeight = weight,
    fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif, textAlign = align,
)

internal fun titled(key: String?, title: String) = if (key == null) title else "$key $title"

private fun number(count: Int): String = NumberFormat.getIntegerInstance(PhoneFormats.locale).format(count)

private fun since(glance: PhoneGlance, now: Long) = PhoneFormats.since(glance.at.toDouble(), now.toDouble())

/** What a card asks, with its project. */
private fun asked(card: PhoneGlance.Card): String {
    val ask = when (card.ask) {
        PhoneGlance.Ask.merge -> PhoneMessages.noticeReadyToMerge()
        PhoneGlance.Ask.decision -> PhoneMessages.phoneRecordCardDecision()
        PhoneGlance.Ask.note -> PhoneMessages.phoneRecordCardNote()
    }
    return card.project?.let { "$ask · $it" } ?: ask
}
