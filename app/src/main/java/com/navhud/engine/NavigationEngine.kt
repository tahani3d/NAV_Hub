package com.navhud.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Pure (Android-free) decision engine + HUD state machine. All timing goes through [clock] so it is unit-testable.
 *
 * Responsibilities: stale rejection, out-of-order rejection, duplicate detection, source reliability,
 * multi-source agreement, conflict resolution, anti-flicker, 50 m flashing, post-maneuver 5 s hold, expiry.
 */
class NavigationEngine(
    private val cfg: EngineConfig = EngineConfig(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private class Active(
        val command: Command, val roundDir: RoundDir, val exitNumber: Int?,
        var distance: Int?, var confidence: Float, val source: SourceType,
        var lastRefresh: Long, var changedAt: Long
    )

    private var cur: Active? = null
    private var pending: Active? = null
    private var holdUntil = 0L
    private var status = NavStatus.NO_INSTRUCTION
    private var lastAcceptedTs = 0L
    private val recent = ArrayList<NavResult>()
    private var lastFrame = HudFrame.BLANK

    @Synchronized
    fun reset() {
        cur = null; pending = null; holdUntil = 0L; status = NavStatus.NO_INSTRUCTION
        lastAcceptedTs = 0L; recent.clear(); lastFrame = HudFrame.BLANK
    }

    @Synchronized
    fun submit(r: NavResult): Decision {
        val d = decide(r)
        r.decision = d
        return d
    }

    private fun isNear(a: Active) =
        a.command != Command.STRAIGHT && a.distance != null && a.distance!! <= cfg.flashDistanceM

    private fun sameManeuver(a: Active, c: Command, rd: RoundDir, dist: Int?): Boolean {
        if (a.command != c) return false
        if (c == Command.ROUNDABOUT_ENTER && rd != RoundDir.UNKNOWN && a.roundDir != RoundDir.UNKNOWN && rd != a.roundDir) return false
        val ad = a.distance
        // distance grew noticeably -> this is the next maneuver of the same kind
        if (dist != null && ad != null && dist > ad + cfg.distanceNoiseM) return false
        return true
    }

    private fun decide(r: NavResult): Decision {
        val now = clock()

        if (r.heartbeat) {
            val c = r.command ?: return Decision.IGNORED_HEARTBEAT
            var hit = false
            cur?.let { if (it.command == c) { it.lastRefresh = now; hit = true } }
            pending?.let { if (it.command == c) { it.lastRefresh = now; hit = true } }
            return if (hit) Decision.HEARTBEAT else Decision.IGNORED_HEARTBEAT
        }

        if (now - r.timestamp > cfg.maxAgeMs) return Decision.REJECTED_STALE
        if (r.timestamp + cfg.reorderToleranceMs < lastAcceptedTs) return Decision.REJECTED_OUT_OF_ORDER

        // multi-source agreement
        recent.removeAll { now - it.timestamp > cfg.agreementWindowMs }
        var conf = r.confidence * cfg.rel(r.source)
        val agrees = recent.any { it.source != r.source && it.command == r.command && it.status == r.status }
        if (agrees) conf = min(1f, conf + cfg.agreementBonus)
        recent.add(r)
        if (conf < cfg.minConfidence) return Decision.REJECTED_LOW_CONFIDENCE

        return if (r.command == null) applyStatus(r, now, conf, agrees) else applyCommand(r, now, conf, agrees)
    }

    private fun applyStatus(r: NavResult, now: Long, conf: Float, agrees: Boolean): Decision {
        val st = r.status ?: return Decision.IGNORED_HEARTBEAT
        if (st == NavStatus.ACTIVE) return Decision.IGNORED_HEARTBEAT
        val a = cur
        if (st == NavStatus.NO_INSTRUCTION && a != null && !agrees) {
            if (now - a.changedAt < cfg.flickerHoldMs && conf < a.confidence + cfg.switchMargin) return Decision.REJECTED_CONFLICT
            if (cfg.rel(a.source) > cfg.rel(r.source) && now - a.lastRefresh < cfg.sourceFreshMs) return Decision.REJECTED_CONFLICT
        }
        cur = null; pending = null; holdUntil = 0L
        status = st
        lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
        return Decision.STATUS_APPLIED
    }

    private fun applyCommand(r: NavResult, now: Long, conf: Float, agrees: Boolean): Decision {
        val c = r.command!!
        val a = cur

        // 1) refresh of the current maneuver (duplicate)
        if (a != null && sameManeuver(a, c, r.roundDir, r.distanceM)) {
            a.lastRefresh = now
            a.confidence = max(a.confidence, conf)
            lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
            val d = r.distanceM
            if (d != null && (a.distance == null || d < a.distance!!)) { a.distance = d; return Decision.ACCEPTED }
            return Decision.DUPLICATE
        }

        // 2) refresh / promotion of the pending (next) maneuver during the post-maneuver hold
        val p = pending
        if (p != null && sameManeuver(p, c, r.roundDir, r.distanceM)) {
            p.lastRefresh = now
            val d = r.distanceM
            if (d != null && (p.distance == null || d < p.distance!!)) p.distance = d
            lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
            if (p.distance != null && p.distance!! <= cfg.flashDistanceM) {
                p.changedAt = now; cur = p; pending = null; holdUntil = 0L
                return Decision.ACCEPTED
            }
            return Decision.DUPLICATE
        }

        // 3) a different maneuver: conflict / anti-flicker checks against what is on screen
        if (a != null && !agrees) {
            if (now - a.changedAt < cfg.flickerHoldMs && conf < a.confidence + cfg.switchMargin) return Decision.REJECTED_CONFLICT
            if (cfg.rel(a.source) > cfg.rel(r.source) && now - a.lastRefresh < cfg.sourceFreshMs) return Decision.REJECTED_CONFLICT
        }

        val cand = Active(c, r.roundDir, r.exitNumber, r.distanceM, conf, r.source, now, now)
        lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
        status = NavStatus.ACTIVE

        val candNear = cand.distance != null && cand.distance!! <= cfg.flashDistanceM
        if (a != null && isNear(a) && !candNear) {
            // The previous maneuver was just reached and the next one is still far (or unknown distance):
            // keep flashing the previous arrow for at most postManeuverHoldMs.
            pending = cand
            if (holdUntil == 0L) holdUntil = now + cfg.postManeuverHoldMs
            return Decision.ACCEPTED
        }
        cur = cand; pending = null; holdUntil = 0L
        return Decision.ACCEPTED
    }

    /** Call regularly (the manager does it every 50 ms). Returns true when the visible frame changed. */
    @Synchronized
    fun tick(): Boolean {
        val now = clock()
        val a = cur
        if (holdUntil != 0L) {
            if (now >= holdUntil) {
                holdUntil = 0L
                val p = pending
                pending = null
                if (p != null && now - p.lastRefresh <= cfg.steadyExpiryMs) { p.changedAt = now; cur = p; status = NavStatus.ACTIVE }
                else { cur = null; status = NavStatus.NO_INSTRUCTION }
            }
        } else if (a != null) {
            val expiry = if (isNear(a)) cfg.postManeuverHoldMs else cfg.steadyExpiryMs
            if (now - a.lastRefresh > expiry) { cur = null; status = NavStatus.NO_INSTRUCTION }
        }
        val f = frame()
        val changed = f != lastFrame
        lastFrame = f
        return changed
    }

    @Synchronized
    fun frame(): HudFrame {
        val a = cur ?: return HudFrame(null, status = status)
        val flashing = holdUntil != 0L || isNear(a)
        return HudFrame(a.command, a.roundDir, a.exitNumber, a.distance, flashing, NavStatus.ACTIVE)
    }
}
