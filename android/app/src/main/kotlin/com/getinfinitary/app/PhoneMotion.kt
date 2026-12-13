package com.getinfinitary.app

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException

/**
 * Whether the Home tab is the one on screen. Home stays composed under another tab (`KeptTabs`), and a card is only
 * the front card, marked seen and allowed to play its sound, while its tab shows.
 */
internal val LocalHomeShown = compositionLocalOf { true }

/**
 * Tabs that stay composed once opened, so a switch brings each back as it was left: Tasks' scroll and search, Activity's
 * place and Home's card pages, which a switch would otherwise build again. The tab shown fades in over `--dur-fade`,
 * except the first one, which is simply there. The others are still measured, so Activity can follow its newest line
 * and Tasks focus its search, but never placed: they draw nothing and take no touch, though a test's node finders still
 * see them, as `assertIsDisplayed` does not.
 */
@Composable
internal fun KeptTabs(selected: PhoneTab, tabs: List<PhoneTab>, modifier: Modifier = Modifier, content: @Composable (PhoneTab) -> Unit) {
    var opened by rememberSaveable { mutableStateOf(listOf(selected)) }
    SideEffect { if (selected !in opened) opened = opened + selected }
    val first = remember { selected }
    Box(modifier) {
        for (tab in tabs) if (tab == selected || tab in opened) key(tab) { KeptPane(tab == selected, fadesIn = tab != first) { content(tab) } }
    }
}

@Composable
private fun KeptPane(shown: Boolean, fadesIn: Boolean, content: @Composable () -> Unit) {
    val visible = remember { Animatable(if (shown && !fadesIn) 1f else 0f) }
    LaunchedEffect(shown) {
        if (shown) visible.animateTo(1f, tween(PhoneTheme.fadeMillis)) else visible.snapTo(0f)
    }
    Box(
        Modifier.fillMaxSize().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                if (shown) placeable.placeWithLayer(0, 0) { alpha = visible.value }
            }
        },
    ) { content() }
}

/**
 * What Back closes follows the finger, as Android's own predictive back does: it shrinks and slides toward the edge with
 * the gesture, and a cancelled gesture puts it back. It stays opaque, so the screen beneath shows only around it and
 * never through its words. `onBack` runs once the gesture commits.
 */
@Composable
internal fun Modifier.followingBack(enabled: Boolean = true, onBack: () -> Unit): Modifier {
    var progress by remember { mutableFloatStateOf(0f) }
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    PredictiveBackHandler(enabled) { gestures ->
        try {
            gestures.collect { progress = it.progress }
            onBack()
        } catch (cancelled: CancellationException) {
            progress = 0f
            throw cancelled
        }
    }
    return graphicsLayer {
        val scale = 1f - 0.08f * progress
        scaleX = scale; scaleY = scale
        translationX = sign * size.width * 0.1f * progress
    }
}
