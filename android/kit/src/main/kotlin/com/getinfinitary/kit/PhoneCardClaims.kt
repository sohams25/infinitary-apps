package com.getinfinitary.kit

import kotlinx.serialization.json.JsonArray

/**
 * Where a card body's own sideways controls sit (the iPhone's `CardClaims`, INF-3110): a slider, a canvas, anything a
 * script drags and anything that scrolls sideways. A swipe that starts inside one stays the body's. The page reports
 * rectangles only, as `[left, top, width, height]` in dp of the body's frame, which is the body view's own.
 */
class PhoneCardClaims private constructor(private val boxes: List<List<Double>>) {
    fun holds(x: Double, y: Double): Boolean = boxes.any { (left, top, width, height) ->
        x >= left && x < left + width && y >= top && y < top + height
    }

    companion object {
        val none = PhoneCardClaims(emptyList())

        /** A body's own report is a short list; one past this is not a report of controls. */
        const val MAX_BOXES = 256

        /** What a body reported, or null when it is not a list of four-number boxes. */
        fun read(report: String): PhoneCardClaims? {
            val list = runCatching { PhoneJson.parse(report) as? JsonArray }.getOrNull()?.takeIf { it.size <= MAX_BOXES } ?: return null
            val boxes = list.map { box ->
                val sides = (box as? JsonArray)?.map { it.numeric?.takeIf(Double::isFinite) }
                if (sides?.size != 4 || sides.any { it == null }) return null
                sides.filterNotNull()
            }
            return PhoneCardClaims(boxes)
        }
    }
}
