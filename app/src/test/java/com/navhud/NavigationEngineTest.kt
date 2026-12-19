package com.navhud

import com.navhud.engine.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NavigationEngineTest {
    private var now = 1_000_000L
    private lateinit var e: NavigationEngine

    @Before fun setup() { now = 1_000_000L; e = NavigationEngine(EngineConfig()) { now } }

    private fun r(c: Command?, dist: Int? = null, src: SourceType = SourceType.ACCESSIBILITY, conf: Float = 0.95f,
                  ts: Long = now, st: NavStatus? = null, hb: Boolean = false, rd: RoundDir = RoundDir.UNKNOWN) =
        NavResult(c, st, dist, src, "t", ts, conf, roundDir = rd, heartbeat = hb)

    private fun adv(ms: Long) { now += ms; e.tick() }

    @Test fun basicCommandsShow() {
        for (c in Command.values()) {
            e.reset(); assertEquals(Decision.ACCEPTED, e.submit(r(c, 300)))
            assertEquals(c, e.frame().command); assertFalse(e.frame().flashing)
        }
    }

    @Test fun noInstructionIsBlank() { assertNull(e.frame().command) }

    @Test fun flashesAtFiftyMetersOrLess() {
        e.submit(r(Command.LEFT, 51)); assertFalse(e.frame().flashing)
        adv(100); e.submit(r(Command.LEFT, 50, ts = now)); assertTrue(e.frame().flashing)
    }

    @Test fun unknownDistanceNeverFlashes() {
        e.submit(r(Command.LEFT, null)); assertFalse(e.frame().flashing)
    }

    @Test fun straightNeverFlashes() { e.submit(r(Command.STRAIGHT, 10)); assertFalse(e.frame().flashing) }

    @Test fun duplicateIsDetected() {
        e.submit(r(Command.LEFT, 200)); adv(300)
        assertEquals(Decision.DUPLICATE, e.submit(r(Command.LEFT, 200, ts = now)))
    }

    @Test fun staleRejected() {
        assertEquals(Decision.REJECTED_STALE, e.submit(r(Command.LEFT, 100, src = SourceType.NOTIFICATION, ts = now - 30_000)))
        assertNull(e.frame().command)
    }

    @Test fun oldNotificationCannotOverwriteNewerResult() {
        e.submit(r(Command.LEFT, 100, SourceType.ACCESSIBILITY, ts = now)); adv(1000)
        val d = e.submit(r(Command.RIGHT, 100, SourceType.NOTIFICATION, ts = now - 3000))
        assertEquals(Decision.REJECTED_OUT_OF_ORDER, d); assertEquals(Command.LEFT, e.frame().command)
    }

    @Test fun lowConfidenceRejected() {
        assertEquals(Decision.REJECTED_LOW_CONFIDENCE, e.submit(r(Command.LEFT, 100, SourceType.VOICE, conf = 0.4f)))
    }

    @Test fun agreementRaisesConfidence() {
        assertEquals(Decision.REJECTED_LOW_CONFIDENCE, e.submit(r(Command.LEFT, null, SourceType.VOICE, conf = 0.6f))) // 0.36
        assertEquals(Decision.ACCEPTED, e.submit(r(Command.LEFT, null, SourceType.OCR, conf = 0.6f)))                 // 0.48 + bonus
    }

    @Test fun conflictLowerSourceCannotFlipFreshHigherSource() {
        e.submit(r(Command.LEFT, 150, SourceType.ACCESSIBILITY)); adv(1000)
        assertEquals(Decision.REJECTED_CONFLICT, e.submit(r(Command.RIGHT, null, SourceType.VOICE, conf = 0.95f, ts = now)))
        assertEquals(Command.LEFT, e.frame().command)
    }

    @Test fun rapidFlipIsPrevented() {
        e.submit(r(Command.LEFT, 150, SourceType.OCR)); adv(200)
        assertEquals(Decision.REJECTED_CONFLICT, e.submit(r(Command.RIGHT, 150, SourceType.OCR, ts = now)))
    }

    @Test fun gpsLossAndEndedKeepLastValidArrow() {
        e.submit(r(Command.LEFT, 40)); adv(2000)
        e.submit(r(null, st = NavStatus.GPS_LOST, ts = now))
        assertEquals(Command.LEFT, e.frame().command)
        adv(2000); e.submit(r(Command.RIGHT, 300, ts = now)); adv(2000)
        e.submit(r(null, st = NavStatus.ENDED, ts = now))
        assertEquals(Command.LEFT, e.frame().command)
    }

    @Test fun passedManeuverHoldsFlashingFiveSecondsThenBlack() {
        e.submit(r(Command.LEFT, 30))
        adv(800); e.submit(r(Command.STRAIGHT, 700, ts = now))         // next one is far: hold previous arrow
        assertEquals(Command.LEFT, e.frame().command); assertTrue(e.frame().flashing)
        adv(4000); assertEquals(Command.LEFT, e.frame().command)
        adv(1500); assertEquals(Command.STRAIGHT, e.frame().command)   // pending far maneuver appears steady
        assertFalse(e.frame().flashing)
    }

    @Test fun noNewManeuverAfterPassingKeepsLastArrowSteady() {
        e.submit(r(Command.LEFT, 30))
        adv(500)
        e.submit(r(Command.LEFT, 80, ts = now))
        adv(5100)
        assertEquals(Command.LEFT, e.frame().command)
        assertFalse(e.frame().flashing)
    }

    @Test fun nextManeuverWithinFiftyMetersSwitchesImmediately() {
        e.submit(r(Command.LEFT, 30)); adv(900)
        e.submit(r(Command.RIGHT, 40, ts = now))
        assertEquals(Command.RIGHT, e.frame().command); assertTrue(e.frame().flashing)
    }

    @Test fun heartbeatKeepsAliveButNeverChanges() {
        e.submit(r(Command.LEFT, 30))
        repeat(8) { adv(1000); assertEquals(Decision.HEARTBEAT, e.submit(r(Command.LEFT, 30, SourceType.NOTIFICATION, hb = true))) }
        assertEquals(Command.LEFT, e.frame().command)
        assertEquals(Decision.IGNORED_HEARTBEAT, e.submit(r(Command.RIGHT, 30, SourceType.NOTIFICATION, hb = true)))
        assertEquals(Command.LEFT, e.frame().command)
    }

    @Test fun roundaboutDirectionIsPreserved() {
        e.submit(r(Command.ROUNDABOUT_ENTER, 200, rd = RoundDir.RIGHT))
        assertEquals(RoundDir.RIGHT, e.frame().roundDir)
    }
}
