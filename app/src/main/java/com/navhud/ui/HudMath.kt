package com.navhud.ui

import kotlin.math.min

/** Pure helpers (no Android dependencies) so they can be unit-tested. */
object FlashClock {
    /** Exactly 3 complete on/off cycles per second: 166.7 ms on, 166.7 ms off. */
    fun isOn(ms: Long): Boolean = (ms * 3) % 1000 < 500
}

object ArrowLayout {
    data class Placement(val scale: Float, val cx: Float, val cy: Float)

    /**
     * Largest uniform scale that keeps the complete arrow inside the view, centered slightly above the
     * vertical middle. [info] reserves a small strip at the bottom for optional distance/speed text.
     */
    fun fit(boundsW: Float, boundsH: Float, viewW: Float, viewH: Float, info: Boolean): Placement {
        val areaW = viewW * 0.92f
        val areaH = viewH * (if (info) 0.78f else 0.88f)
        val scale = min(areaW / boundsW, areaH / boundsH)
        return Placement(scale, viewW / 2f, viewH * (if (info) 0.45f else 0.46f))
    }

    /** Mirror applies to the final rendered output only; commands are never reversed. */
    fun mirrorX(x: Float, width: Float, mirror: Boolean): Float = if (mirror) width - x else x
}
