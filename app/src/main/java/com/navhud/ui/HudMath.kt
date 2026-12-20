package com.navhud.ui

import kotlin.math.min

/** Pure helpers (no Android dependencies) so they can be unit-tested. */
object FlashClock {
    // Three cycles per second with an exact 50 percent duty cycle.
    fun isOn(ms: Long): Boolean = ((ms * 3L) % 1000L) < 500L
}

object HazardFlashClock {
    data class State(val active: Boolean, val warningOn: Boolean)

    /** Five complete one-second cycles: warning on for 500 ms, then arrow on for 500 ms. */
    fun state(elapsedMs: Long): State {
        if (elapsedMs < 0L || elapsedMs >= 5000L) return State(false, false)
        return State(true, elapsedMs % 1000L < 500L)
    }
}

object ArrowLayout {
    data class Placement(val scale: Float, val cx: Float, val cy: Float)

    /** The navigation-mode arrow is larger and sits slightly higher than the normal HUD arrow. */
    fun fit(
        boundsW: Float,
        boundsH: Float,
        viewW: Float,
        viewH: Float,
        info: Boolean,
        navigationMode: Boolean = false
    ): Placement {
        val areaW = viewW * if (navigationMode) 0.96f else 0.84f
        val areaH = viewH * if (navigationMode) 0.80f else 0.70f
        val baseScale = min(areaW / boundsW, areaH / boundsH)
        val scale = if (navigationMode) {
            min(baseScale * 1.10f, min(viewW * 0.94f / boundsW, viewH * 0.72f / boundsH))
        } else {
            baseScale * 0.90f
        }
        val centerY = viewH * if (navigationMode) 0.38f else 0.405f
        return Placement(scale, viewW / 2f, centerY)
    }

    /** Mirror applies to the final rendered output only; commands are never reversed. */
    fun mirrorX(x: Float, width: Float, mirror: Boolean): Float = if (mirror) width - x else x
}
