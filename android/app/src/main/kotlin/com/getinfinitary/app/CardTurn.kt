package com.getinfinitary.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * A card turning over about its upright axis (INF-1919): the face in front, its thread on the back. The turn takes
 * `--dur-med` and is a cut when the phone's animations are off, as the iPhone's is under Reduce Motion. The face stays
 * composed through the turn, so the body's page is never built again; the side turned away takes no touch and is out of
 * the accessibility tree. The back is composed only while it shows or turns.
 */
@Composable
fun CardTurn(back: Boolean, modifier: Modifier = Modifier, face: @Composable () -> Unit, behind: @Composable () -> Unit) {
    val angle = remember { Animatable(if (back) 180f else 0f) }
    val reduceMotion = rememberReduceMotion()
    LaunchedEffect(back) {
        val aim = if (back) 180f else 0f
        if (reduceMotion) angle.snapTo(aim) else angle.animateTo(aim, tween(PhoneTheme.surfaceMillis, easing = PhoneTheme.surfaceMove))
    }
    val reach = 16f * LocalDensity.current.density
    val turned = angle.value >= 90f
    Box(modifier) {
        Box(Modifier.graphicsLayer { rotationY = angle.value; cameraDistance = reach; alpha = if (turned) 0f else 1f }.awayWhen(turned)) { face() }
        if (back || angle.value > 0f) {
            Box(Modifier.graphicsLayer { rotationY = angle.value - 180f; cameraDistance = reach; alpha = if (turned) 1f else 0f }.awayWhen(!turned)) { behind() }
        }
    }
}

/** A side turned away: no touch reaches it and the accessibility tree skips it. */
private fun Modifier.awayWhen(away: Boolean): Modifier =
    if (!away) this else this.pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }.clearAndSetSemantics {}
