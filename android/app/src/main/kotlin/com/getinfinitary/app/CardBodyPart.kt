package com.getinfinitary.app

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.ui.geometry.Rect

/**
 * Brings a part of a card's body into the room the card's scroller shows, with a margin around it: a question a step went
 * to, or a note's part. `top` and `height` are the body's CSS pixels, which are dp in the body's view; `density` turns
 * them into the pixels the scroller moves by. The requester sits on the body's view inside the card's one scroller.
 */
internal suspend fun BringIntoViewRequester.showBodyPart(top: Double, height: Double, density: Float) {
    val margin = 16 * density
    bringIntoView(Rect(0f, top.toFloat() * density - margin, 1f, (top + height).toFloat() * density + margin))
}
