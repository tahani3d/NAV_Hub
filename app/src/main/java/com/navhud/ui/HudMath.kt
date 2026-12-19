package com.navhud.ui

import kotlin.math.min

/** Pure helpers (no Android dependencies) so they can be unit-tested. */
object FlashClock {
    /** Slow pulse timing for navigation and hazard alerts. */
    fun isOn(ms: Long): Boolean = (ms * 2) % 1000 < 650
}

object ArrowLayout {
    data class Placement(val scale: Float, val cx: Float, val cy: Float)

    /** Slightly smaller arrow, positioned above center with room for the street name. */
    fun fit(boundsW: Float, boundsH: Float, viewW: Float, viewH: Float, info: Boolean): Placement {
        val areaW = viewW * 0.84f
        val areaH = viewH * 0.70f
        val scale = min(areaW / boundsW, areaH / boundsH) * 0.90f
        return Placement(scale, viewW / 2f, viewH * 0.405f)
    }

    /** Mirror applies to the final rendered output only; commands are never reversed. */
    fun mirrorX(x: Float, width: Float, mirror: Boolean): Float = if (mirror) width - x else x
}
