package com.getinfinitary.kit

import kotlin.math.hypot

/**
 * One finger's way across a card swipe, read from every sample its touch carried (the iPhone's `PhoneTouchTrail`,
 * INF-5408). An app can hear a swipe late: a busy main thread hands it the whole swipe in one event. When the app heard
 * a move says nothing about when the finger moved or how far it went; the samples' own places and times do.
 */
class PhoneTouchTrail(val landing: Sample, private val decide: Double) {
    /** One place the finger was, in dp, at the touch's own time, in seconds. */
    data class Sample(val x: Double, val y: Double, val time: Double)

    /** The first sample at least `decide` from the landing. */
    var passed: Sample? = null
        private set
    var latest: Sample = landing
        private set

    /** Takes the samples one event carried, oldest first. */
    fun follow(samples: List<Sample>) {
        for (sample in samples) {
            if (passed == null && hypot(sample.x - landing.x, sample.y - landing.y) >= decide) passed = sample
            latest = sample
        }
    }

    /**
     * How long the finger rested where it landed before it moved past `decide`, or, while it has not, how long it has
     * rested so far. A tremble within `decide` is still a rest.
     */
    val rested: Double get() = (passed ?: latest).time - landing.time

    /** How far the finger is from where it landed. */
    val travelX: Double get() = latest.x - landing.x
    val travelY: Double get() = latest.y - landing.y

    /**
     * How far the finger has gone past its first `decide` dp, which decide the gesture and move nothing: the travel less
     * `decide` toward the sample that first passed them, and nothing until one has.
     */
    val dragX: Double get() = drag { it.x - landing.x }
    val dragY: Double get() = drag { it.y - landing.y }

    private fun drag(axis: (Sample) -> Double): Double {
        val first = passed ?: return 0.0
        val reach = hypot(first.x - landing.x, first.y - landing.y)
        val travel = axis(latest)
        return if (reach > 0) travel - decide * axis(first) / reach else travel
    }
}
