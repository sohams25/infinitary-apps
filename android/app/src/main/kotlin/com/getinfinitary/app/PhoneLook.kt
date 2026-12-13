package com.getinfinitary.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The palette of the appearance on screen, from the generated theme; never Material's Dynamic Color. */
val LocalPalette = staticCompositionLocalOf { PhonePalette.Dark }
val LocalDark = staticCompositionLocalOf { true }
/** Whether Home draws its cards as the deck Swipe to decide throws (Settings, Appearance), rather than as the paging row. */
val LocalSwipeToDecide = staticCompositionLocalOf { false }
/** What a card's page takes as `colorTheme` under the look on screen: a built-in theme's id, own tokens, or null. */
val LocalColorTheme = staticCompositionLocalOf<JsonElement> { JsonNull }

/** Space Grotesk for words and JetBrains Mono for data, as on the iPhone; both are variable fonts set by weight. */
object PhoneFonts {
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun grotesk(weight: FontWeight) =
        Font(R.font.space_grotesk, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun mono(weight: FontWeight) =
        Font(R.font.jetbrains_mono, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

    val words = FontFamily(grotesk(FontWeight.Light), grotesk(FontWeight.Normal), grotesk(FontWeight.Medium), grotesk(FontWeight.SemiBold))
    val data = FontFamily(mono(FontWeight.Normal), mono(FontWeight.Medium))

    // The iPhone's sizes (PhoneFont.swift), in sp so they follow the phone's font scale.
    val body = TextStyle(fontFamily = words, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 22.sp)
    val title = TextStyle(fontFamily = words, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp)
    val headline = TextStyle(fontFamily = words, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
    val callout = TextStyle(fontFamily = words, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 21.sp)
    val subheadline = TextStyle(fontFamily = words, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp)
    val caption = TextStyle(fontFamily = words, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val display = TextStyle(fontFamily = words, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp)
    val mono = TextStyle(fontFamily = data, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
    val micro = TextStyle(fontFamily = data, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 14.sp)
}

/**
 * The app's look: the palette of the phone's own choice (`PhoneAppearance`), carried to Material 3 components too. With
 * no appearance, as in the screen tests, it draws the plain Dark or Light palette.
 */
@Composable
fun PhoneLook(dark: Boolean = isSystemInDarkTheme(), appearance: PhoneAppearance? = null, content: @Composable () -> Unit) {
    val look = appearance?.look?.collectAsState()?.value
    appearance?.ownThemes?.collectAsState()
    val drawnDark = if (appearance != null && look != null) appearance.dark(look, dark) else dark
    val palette = if (appearance != null && look != null) appearance.palette(look, dark)
        else if (dark) PhonePalette.Dark else PhonePalette.Light
    val frame = if (appearance != null && look != null) appearance.frameValue(look) else JsonNull
    PhoneScheme(palette, drawnDark, frame, content)
}

@Composable
fun PhoneScheme(palette: PhonePalette, dark: Boolean, colorTheme: JsonElement = JsonNull, content: @Composable () -> Unit) {
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, background = palette.background, onBackground = palette.text,
            surface = palette.panel, onSurface = palette.text, surfaceVariant = palette.raised, onSurfaceVariant = palette.secondary,
            outline = palette.line, error = palette.danger, surfaceContainer = palette.panel, surfaceContainerHigh = palette.raised,
            surfaceContainerLow = palette.panel, surfaceContainerHighest = palette.raised,
        )
    } else {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, background = palette.background, onBackground = palette.text,
            surface = palette.panel, onSurface = palette.text, surfaceVariant = palette.raised, onSurfaceVariant = palette.secondary,
            outline = palette.line, error = palette.danger, surfaceContainer = palette.panel, surfaceContainerHigh = palette.raised,
            surfaceContainerLow = palette.panel, surfaceContainerHighest = palette.raised,
        )
    }
    // Every press ripple is drawn in the content color, which is black unless a Surface says otherwise: on a dark panel
    // that is no press at all.
    CompositionLocalProvider(
        LocalPalette provides palette, LocalDark provides dark, LocalColorTheme provides colorTheme, LocalContentColor provides palette.text,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
