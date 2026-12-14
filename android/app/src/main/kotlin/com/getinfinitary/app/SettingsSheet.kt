package com.getinfinitary.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.getinfinitary.kit.PhoneLook as LookChoice
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneOwnTheme
import com.getinfinitary.kit.PhoneReach
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings

private enum class SettingsPage(val section: PhoneSettings.Section? = null) {
    List, Computer, Appearance, Integrations, Devices,
    Projects(PhoneSettings.Section.Projects), Intelligence(PhoneSettings.Section.Intelligence), Runbooks(PhoneSettings.Section.Runbooks),
    Usage(PhoneSettings.Section.Usage), Automation(PhoneSettings.Section.Automation),
}

/**
 * Settings, the iPhone's `PhoneSettingsSheet` with what this phone does: Your computer (Leave and Forget), Appearance
 * (theme, text size, language), Devices (notifications and this phone's Secrets approvals), the computer's own pages and the
 * version. A page opens over the list and back, Escape or its Back returns to it, one page at a time.
 */
@Composable
fun SettingsSheet(
    home: PhoneHome,
    session: PhoneSession,
    appearance: PhoneAppearance?,
    frosted: Boolean,
    onClose: () -> Unit,
) {
    val palette = LocalPalette.current
    val kept = remember(session) { home.settings(session) }
    val google = kept.google
    val settings = kept.pages
    val mac by session.mac.collectAsState()
    val reach by session.reach.collectAsState()
    val connections by google.state.collectAsState()
    val homeUpdates by session.homeUpdates.collectAsState()
    // The computer's connections are read as Settings opens; one that refuses the read keeps Integrations off the list.
    LaunchedEffect(reach) { if (reach == PhoneReach.InReach) google.refresh() }
    val computerPages by settings.state.collectAsState()
    var page by rememberSaveable { mutableStateOf(SettingsPage.List) }
    val pages = remember(settings) { ComputerPages(settings, session) }
    val back = { if (!pages.back()) page = SettingsPage.List }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    PhoneSheet(frosted, onClose = { if (page == SettingsPage.List) onClose() else back() }, tall = true) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = PhoneTheme.space4)
                .padding(bottom = PhoneTheme.space5).testTag("settings-sheet"),
            verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
        ) {
            AnimatedContent(
                page,
                transitionSpec = {
                    // A page opens from the trailing edge, and Back brings the list in from the leading one.
                    val toward = if (targetState == SettingsPage.List) -1 else 1
                    val sign = if (rtl) -toward else toward
                    val move = tween<IntOffset>(PhoneTheme.surfaceMillis, easing = PhoneTheme.surfaceMove)
                    (slideInHorizontally(move) { it * sign / 4 } + fadeIn(tween(PhoneTheme.fadeMillis))) togetherWith
                        (slideOutHorizontally(move) { -it * sign / 4 } + fadeOut(tween(PhoneTheme.fadeMillis)))
                },
                label = "settings-page",
            ) { shown ->
                Column(
                    Modifier.fillMaxWidth().followingBack(enabled = shown != SettingsPage.List, onBack = back),
                    verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
                ) {
                    if (shown != SettingsPage.List) {
                        Row(
                            Modifier.clip(RoundedCornerShape(PhoneTheme.controlRadius)).clickable(role = Role.Button, onClick = back)
                                .padding(vertical = PhoneTheme.space2).testTag("settings-back"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(PhoneIcons.chevronLeft, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(PhoneTheme.space2))
                            Text(PhoneMessages.`phoneSettingsBack`(), style = PhoneFonts.callout, color = palette.accent)
                        }
                    }
                    when (shown) {
                        SettingsPage.List -> {
                            FollowComputerPages(session, settings, pages, section = null)
                            Heading(PhoneMessages.`phoneCommonSettings`())
                            val look = appearance?.look?.collectAsState()?.value ?: LookChoice.Device
                            val ownThemes = appearance?.ownThemes?.collectAsState()?.value.orEmpty()
                            Group {
                                SettingsRow(
                                    PhoneMessages.`phoneComputerTitle`(),
                                    PhoneMessages.`phoneSettingsComputerSummary`(`computer` = mac.name, `reach` = if (session.isSample) PhoneMessages.`phoneSampleReach`() else reachWords(reach)),
                                    PhoneIcons.computer, "settings-computer",
                                ) { page = SettingsPage.Computer }
                                if (appearance != null) {
                                    SettingsRow(
                                        PhoneMessages.`phoneSettingsAppearance`(),
                                        PhoneMessages.`phoneSettingsThemeSummary`(`theme` = lookWords(look, ownThemes)),
                                        PhoneIcons.palette, "settings-appearance",
                                    ) { page = SettingsPage.Appearance }
                                }
                                for (computerPage in SettingsPage.entries) {
                                    val section = computerPage.section ?: continue
                                    val summary = computerPages.summary(section) ?: continue
                                    SettingsRow(section.title, summary, section.icon, "settings-${section.name.lowercase()}") { page = computerPage }
                                }
                                if (connections.read) {
                                    SettingsRow(
                                        PhoneMessages.`phoneSettingsIntegrations`(),
                                        PhoneMessages.`phoneSettingsGoogleSummary`(
                                            `account` = connections.row?.let { it.account ?: PhoneMessages.`phoneSettingsGoogleSignedIn`() } ?: PhoneMessages.`phoneSettingsGoogleSignedOut`(),
                                        ),
                                        PhoneIcons.plug, "settings-integrations",
                                    ) { page = SettingsPage.Integrations }
                                }
                                if (!session.isSample) SettingsRow(
                                    PhoneMessages.`phoneSettingsDevices`(), PhoneMessages.`phoneSettingsNotifications`(), PhoneIcons.bell, "settings-devices",
                                ) { page = SettingsPage.Devices }
                            }
                            Heading(PhoneMessages.`phoneSettingsGeneral`())
                            Group {
                                Text(
                                    PhoneMessages.`phoneSettingsVersion`(`version` = appVersion(LocalContext.current)),
                                    style = PhoneFonts.callout, color = palette.secondary,
                                    modifier = Modifier.padding(PhoneTheme.space3).testTag("settings-version"),
                                )
                                // Infinitary on the computer, its version and update, where the computer answers them.
                                if (homeUpdates) Box(Modifier.padding(PhoneTheme.space3)) { HomeUpdateControls(session, row = true) }
                            }
                        }
                        SettingsPage.Computer -> {
                            Heading(PhoneMessages.`phoneComputerTitle`())
                            ComputerPanel(home, session)
                        }
                        SettingsPage.Devices -> {
                            Heading(PhoneMessages.`phoneSettingsDevices`())
                            NotificationsRow(mac.name, home.notificationsAsked)
                            Text(deviceName(LocalContext.current), style = PhoneFonts.headline, color = palette.text)
                            SecretsApprovalsSection(session)
                        }
                        SettingsPage.Appearance -> if (appearance != null) {
                            Heading(PhoneMessages.`phoneSettingsAppearance`())
                            AppearancePage(appearance, mac.name)
                        }
                        SettingsPage.Integrations -> {
                            Heading(PhoneMessages.`phoneSettingsIntegrations`())
                            Group { Box(Modifier.padding(PhoneTheme.space3)) { GoogleSection(session, google) } }
                        }
                        else -> shown.section?.let { ComputerSection(session, settings, pages, it, back) }
                    }
                }
            }
        }
    }
}

/**
 * Whether card notifications are on for this phone: the words of the iPhone's, read again each time the app returns to the
 * front, since the person may have changed it in Android's own settings, which a button opens once they are off.
 */
@Composable
private fun NotificationsRow(computer: String, asked: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    var on by remember { mutableStateOf(CardNotices.allowed(context)) }
    LifecycleResumeEffect(Unit) { on = CardNotices.allowed(context); onPauseOrDispose { } }
    Text(PhoneMessages.`phoneSettingsNotifications`(), style = PhoneFonts.headline, color = palette.text)
    val device = deviceName(context)
    Text(
        when {
            on -> PhoneMessages.`phoneSettingsNotificationsOn`(`computer` = computer, `device` = device)
            asked -> PhoneMessages.`phoneSettingsNotificationsOff`(`computer` = computer, `device` = device)
            else -> PhoneMessages.`phoneSettingsNotificationsNotAsked`(`computer` = computer)
        },
        style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("settings-notifications"),
    )
    if (!on) PhoneButton(PhoneMessages.`phoneSettingsNotificationsOpen`(), tag = "settings-notifications-open") {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun AppearancePage(appearance: PhoneAppearance, computer: String) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val look by appearance.look.collectAsState()
    val ownThemes by appearance.ownThemes.collectAsState()
    val device = deviceName(context)

    Text(PhoneMessages.`phoneSettingsTheme`(), style = PhoneFonts.headline, color = palette.text)
    ThemeTiles(look, ownThemes, appearance::choose, appearance::step)
    Text(PhoneMessages.`phoneSettingsThemeScope`(`computer` = computer, `device` = device), style = PhoneFonts.caption, color = palette.secondary)

    Spacer(Modifier.height(PhoneTheme.space2))
    Text(PhoneMessages.`phoneSettingsTextSize`(), style = PhoneFonts.headline, color = palette.text)
    Text(
        PhoneMessages.`phoneSettingsTextSizeScopeAndroid`(), style = PhoneFonts.callout, color = palette.secondary,
        modifier = Modifier.testTag("settings-text-size"),
    )

    Spacer(Modifier.height(PhoneTheme.space2))
    Text(PhoneMessages.`settingsLanguage`(), style = PhoneFonts.headline, color = palette.text)
    // Android 13 gave each app its own language, on the app's page in Settings; earlier versions use the phone's.
    val ownLanguage = Build.VERSION.SDK_INT >= 33
    Text(
        if (ownLanguage) PhoneMessages.`phoneSettingsLanguageScope`(`computer` = computer, `device` = device)
        else PhoneMessages.`phoneSettingsLanguageFollowsAndroid`(`computer` = computer),
        style = PhoneFonts.callout, color = palette.secondary,
    )
    PhoneButton(PhoneMessages.`phoneSettingsLanguageOpen`(), tag = "settings-language") {
        val intent = if (ownLanguage) {
            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
        } else Intent(Settings.ACTION_LOCALE_SETTINGS)
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // This phone's own switch (INF-9611's approved plan): off until turned on, never sent to the computer.
    val swipeToDecide by appearance.swipeToDecide.collectAsState()
    Spacer(Modifier.height(PhoneTheme.space2))
    SwitchRow(swipeToDecide, enabled = true, tag = "phone-swipe-to-decide", set = appearance::chooseSwipeToDecide) {
        Text(PhoneMessages.`phoneSettingsSwipeToDecide`(), style = PhoneFonts.headline, color = palette.text)
        Text(
            PhoneMessages.`phoneSettingsSwipeToDecideScope`(`device` = device), style = PhoneFonts.callout, color = palette.secondary,
            modifier = Modifier.testTag("phone-swipe-to-decide-scope"),
        )
    }
}

/**
 * Theme as one group of tiles, as on the computer: Device, Dark, Light and each built-in theme under its maker's name,
 * then the person's own under Yours, each a small window in its own colors. A tap applies the pick at once; with the
 * group focused, the arrow keys move the pick.
 */
@Composable
private fun ThemeTiles(look: LookChoice, ownThemes: List<PhoneOwnTheme>, choose: (LookChoice) -> Unit, step: (Int) -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().testTag("phone-theme").onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (event.key) {
                Key.DirectionLeft, Key.DirectionUp -> { step(-1); true }
                Key.DirectionRight, Key.DirectionDown -> { step(1); true }
                else -> false
            }
        }.focusable(),
        verticalArrangement = Arrangement.spacedBy(PhoneTheme.space3),
    ) {
        TileGrid(LookChoice.all, look, ownThemes, choose)
        if (ownThemes.isNotEmpty()) {
            Text(
                PhoneMessages.`settingsAppearanceThemeYours`(), style = PhoneFonts.callout, color = palette.secondary,
                modifier = Modifier.semantics { heading() }.testTag("phone-theme-yours"),
            )
            TileGrid(ownThemes.map { LookChoice.Own(it.id) }, look, ownThemes, choose)
        }
    }
}

@Composable
private fun TileGrid(choices: List<LookChoice>, look: LookChoice, ownThemes: List<PhoneOwnTheme>, choose: (LookChoice) -> Unit) {
    val palette = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = PhoneTheme.space2
        // A tile widens with the font scale, so a theme's name keeps whole words at the phone's largest text.
        val tile = 96.dp * LocalDensity.current.fontScale
        val columns = maxOf(1, ((maxWidth + gap) / (tile + gap)).toInt())
        val width = (maxWidth - gap * (columns - 1)) / columns
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in choices.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (choice in row) {
                        val chosen = choice == look
                        val words = lookWords(choice, ownThemes)
                        Column(
                            Modifier.width(width).clip(RoundedCornerShape(PhoneTheme.controlRadius))
                                .background(if (chosen) palette.accentDim else palette.panel.copy(alpha = 0f))
                                .border(1.dp, if (chosen) palette.accent else palette.line, RoundedCornerShape(PhoneTheme.controlRadius))
                                .clickable(role = Role.RadioButton) { choose(choice) }
                                .semantics { contentDescription = words; selected = chosen }
                                .padding(PhoneTheme.space2).testTag("phone-theme-${choice.raw}"),
                            verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
                        ) {
                            Swatch(choice, ownThemes)
                            Text(words, style = PhoneFonts.caption, color = if (chosen) palette.text else palette.secondary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** A small window in a theme's own colors; Device shows Dark and Light side by side, as it follows the phone. */
@Composable
private fun Swatch(choice: LookChoice, ownThemes: List<PhoneOwnTheme>) {
    val shape = RoundedCornerShape(6.dp)
    when (choice) {
        LookChoice.Device -> Row(Modifier.fillMaxWidth().clip(shape)) {
            Box(Modifier.weight(1f)) { Window(PhonePalette.Dark, RoundedCornerShape(0.dp), half = true) }
            Box(Modifier.weight(1f)) { Window(PhonePalette.Light, RoundedCornerShape(0.dp), half = true) }
        }
        LookChoice.Dark -> Window(PhonePalette.Dark, shape)
        LookChoice.Light -> Window(PhonePalette.Light, shape)
        is LookChoice.Theme -> Window(choice.theme.palette, shape)
        is LookChoice.Own -> {
            val theme = ownThemes.firstOrNull { it.id == choice.id }
            val base = if (theme?.isDark != false) PhonePalette.Dark else PhonePalette.Light
            Window(theme?.let { PhonePalette.of(it.tokens, base, ::cssColor) } ?: base, shape)
        }
    }
}

/** The window's background, a card with a line of words, and the calm, working and person's colors. */
@Composable
private fun Window(palette: PhonePalette, shape: RoundedCornerShape, half: Boolean = false) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape).background(palette.background).border(1.dp, palette.line, shape)
            .padding(6.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        Row(
            Modifier.fillMaxWidth().background(palette.surface, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).height(3.dp).background(palette.text, CircleShape))
            if (!half) {
                Box(Modifier.size(8.dp).background(palette.accent, CircleShape))
                Box(Modifier.size(8.dp).background(palette.hot, CircleShape))
                Box(Modifier.size(8.dp).background(palette.captain, CircleShape))
            } else Box(Modifier.size(8.dp).background(palette.accent, CircleShape))
        }
    }
}

@Composable
internal fun Heading(words: String) {
    Text(words, style = PhoneFonts.title, color = LocalPalette.current.text, modifier = Modifier.semantics { heading() })
}

@Composable
internal fun Group(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(PhoneTheme.cardRadius)).background(palette.raised)
            .border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius)),
    ) { content() }
}

@Composable
private fun SettingsRow(title: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, open: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(PhoneTheme.space3).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = palette.text, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(PhoneTheme.space3))
        Column(Modifier.weight(1f)) {
            Text(title, style = PhoneFonts.body, color = palette.text)
            Text(detail, style = PhoneFonts.caption, color = palette.secondary, maxLines = 2)
        }
        Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
    }
}

/** An own theme under the name the person gave it; every other choice under its own words. */
internal fun lookWords(look: LookChoice, ownThemes: List<PhoneOwnTheme>): String =
    (look as? LookChoice.Own)?.let { own -> ownThemes.firstOrNull { it.id == own.id }?.name } ?: look.words

private fun reachWords(reach: PhoneReach): String =
    if (reach == PhoneReach.InReach) PhoneMessages.`phoneReachLive`() else PhoneMessages.`phoneReachOutOfReach`()

/**
 * The phone by the name its owner sees in Settings, About phone, such as Pixel 9: a product name reads the same in
 * every language, as the iPhone's iPhone and iPad do. The maker's model stands in where none is set.
 */
private fun deviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "0.0.0"
