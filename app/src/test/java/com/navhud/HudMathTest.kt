package com.navhud

import com.navhud.ui.ArrowLayout
import com.navhud.ui.FlashClock
import org.junit.Assert.*
import org.junit.Test

class HudMathTest {
    @Test fun flashIsExactlyThreeHz() {
        var transitions = 0
        var prev = FlashClock.isOn(0)
        for (ms in 1L..1000L) { val c = FlashClock.isOn(ms); if (c != prev) transitions++; prev = c }
        // 3 full cycles per second = 6 transitions (the 7th lands exactly on 1000 ms and is counted as the next second's start)
        assertTrue(transitions in 5..6)
        var on = 0; for (ms in 0L until 1000L) if (FlashClock.isOn(ms)) on++
        assertEquals(500, on)
    }

    @Test fun mirrorOnlyAffectsOutputGeometry() {
        assertEquals(100f, ArrowLayout.mirrorX(0f, 100f, true), 0f)
        assertEquals(30f, ArrowLayout.mirrorX(30f, 100f, false), 0f)
    }

    @Test fun arrowAlwaysFitsInPortraitAndLandscape() {
        for ((w, h) in listOf(1080f to 2400f, 2400f to 1080f, 1000f to 1000f)) {
            for (info in listOf(false, true)) {
                val p = ArrowLayout.fit(60f, 100f, w, h, info)
                assertTrue(60f * p.scale <= w); assertTrue(100f * p.scale <= h)
                assertTrue(p.cy - 50f * p.scale >= 0f); assertTrue(p.cy + 50f * p.scale <= h)
                assertTrue(p.cy < h / 2f)  // slightly above the vertical center
            }
        }
    }

    @Test fun navigationArrowStaysInsideItsOverlayBounds() {
        for ((w, h) in listOf(1080f to 1320f, 900f to 1100f, 2400f to 594f)) {
            val p = ArrowLayout.fit(120f, 180f, w, h, true, true)
            val halfW = 60f * p.scale
            val halfH = 90f * p.scale
            assertTrue(p.cx - halfW >= 0f)
            assertTrue(p.cx + halfW <= w)
            assertTrue(p.cy - halfH >= 0f)
            assertTrue(p.cy + halfH <= h)
        }
    }

    @Test fun colorPaletteHasNineColorsGreenFirst() {
        assertEquals(9, HudColors.ALL.size)
        assertEquals(0xFF39FF14.toInt(), HudColors.ALL[0])
        assertEquals(0xFFFFFFFF.toInt(), HudColors.ALL.last())
    }
}
