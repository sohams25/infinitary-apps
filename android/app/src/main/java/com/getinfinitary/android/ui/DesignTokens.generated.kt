// Written by scripts/generate-phone-theme.ts from .claude/skills/infinitary-design/tokens; never edit it by hand.
package com.getinfinitary.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class Palette(val background: Color, val panel: Color, val surface: Color, val raised: Color, val line: Color, val lineStrong: Color, val text: Color, val secondary: Color, val muted: Color, val accent: Color, val accentDim: Color, val ok: Color, val warning: Color, val danger: Color, val captain: Color, val idle: Color, val onAccent: Color)

object DesignTokens {
    val dark = Palette(background = Color(0xFF05070D), panel = Color(0xFF0A0E18), surface = Color(0xFF0F1424), raised = Color(0xFF161C30), line = Color(150, 180, 255, 51), lineStrong = Color(150, 180, 255, 61), text = Color(0xFFE9EEF8), secondary = Color(0xFF98A4BD), muted = Color(0xFF7A86A0), accent = Color(0xFF7FDCFF), accentDim = Color(127, 220, 255, 36), ok = Color(0xFF7FDCFF), warning = Color(0xFFFFA257), danger = Color(0xFFFF6B52), captain = Color(0xFFB99AFF), idle = Color(0xFF5D6884), onAccent = Color(0xFF05070D))
    val light = Palette(background = Color(0xFFEEF1F7), panel = Color(0xFFF7F9FC), surface = Color(0xFFFFFFFF), raised = Color(0xFFE7ECF5), line = Color(30, 50, 90, 46), lineStrong = Color(30, 50, 90, 66), text = Color(0xFF151B2B), secondary = Color(0xFF4D5A75), muted = Color(0xFF6C7891), accent = Color(0xFF0E8FD0), accentDim = Color(14, 143, 208, 26), ok = Color(0xFF0E8FD0), warning = Color(0xFFD97A1F), danger = Color(0xFFCF4A2E), captain = Color(0xFF7254C9), idle = Color(0xFF8B96AD), onAccent = Color(0xFF05070D))
    val space2 = 8.dp
    val space3 = 12.dp
    val space4 = 16.dp
    val space5 = 24.dp
    val controlRadius = 10.dp
    val cardRadius = 16.dp
}
