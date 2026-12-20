
package com.navhud.engine

import kotlin.math.max
import kotlin.math.min

class NavigationEngine(
    private val cfg: EngineConfig = EngineConfig(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    private class Active(
        val command: Command,
        val roundDir: RoundDir,
        val exitNumber: Int?,
        var distance: Int?,
        var confidence: Float,
        val source: SourceType,
        val sourceApp: String?,
        var lastRefresh: Long,
        var changedAt: Long,
        var roadName: String?,
        var heading: String?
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
        cur = null
        pending = null
        holdUntil = 0L
        status = NavStatus.NO_INSTRUCTION
        lastAcceptedTs = 0L
        recent.clear()
        lastFrame = HudFrame.BLANK
    }

    @Synchronized
    fun submit(r: NavResult): Decision {

        val decision = decide(r)

        r.decision = decision

        return decision
    }

    private fun isNear(active: Active): Boolean {

        return active.command != Command.STRAIGHT &&
            active.distance != null &&
            active.distance!! <= cfg.flashDistanceM
    }

    private fun sameManeuver(
        active: Active,
        command: Command,
        roundDir: RoundDir,
        distance: Int?
    ): Boolean {

        if (active.command != command) return false

        if (
            command == Command.ROUNDABOUT_ENTER &&
            roundDir != RoundDir.UNKNOWN &&
            active.roundDir != RoundDir.UNKNOWN &&
            roundDir != active.roundDir
        ) {
            return false
        }

        return true
    }

    private fun decide(r: NavResult): Decision {

        val now = clock()

        if (r.heartbeat) {

            val command = r.command
                ?: return Decision.IGNORED_HEARTBEAT

            var found = false

            cur?.let {
                if (it.command == command) {
                    it.lastRefresh = now
                    found = true
                }
            }

            pending?.let {
                if (it.command == command) {
                    it.lastRefresh = now
                    found = true
                }
            }

            return if (found) {
                Decision.HEARTBEAT
            } else {
                Decision.IGNORED_HEARTBEAT
            }
        }

        if (now - r.timestamp > cfg.maxAgeMs) {
            return Decision.REJECTED_STALE
        }

        if (r.timestamp + cfg.reorderToleranceMs < lastAcceptedTs) {
            return Decision.REJECTED_OUT_OF_ORDER
        }

        recent.removeAll {
            now - it.timestamp > cfg.agreementWindowMs
        }

        var confidence = r.confidence * cfg.rel(r.source)

        val agrees = recent.any {
            it.source != r.source &&
                it.command == r.command &&
                it.status == r.status
        }

        if (agrees) {
            confidence = min(
                1f,
                confidence + cfg.agreementBonus
            )
        }

        recent.add(r)

        if (confidence < cfg.minConfidence) {
            return Decision.REJECTED_LOW_CONFIDENCE
        }

        return if (r.command == null) {
            applyStatus(r)
        } else {
            applyCommand(r, now, confidence)
        }
    }

    private fun applyStatus(r: NavResult): Decision {
        when (r.status) {
            NavStatus.APP_CLOSED -> {
                cur = null
                pending = null
                holdUntil = 0L
                status = NavStatus.APP_CLOSED
                lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
                return Decision.STATUS_APPLIED
            }
            NavStatus.GPS_LOST, NavStatus.ENDED -> {
                // A temporary GPS loss or arrival banner must not erase the last valid arrow.
                pending = null
                holdUntil = 0L
                if (cur == null) status = r.status
                lastAcceptedTs = max(lastAcceptedTs, r.timestamp)
                return Decision.STATUS_APPLIED
            }
            else -> return Decision.IGNORED_HEARTBEAT
        }
    }

    private fun applyCommand(
        r: NavResult,
        now: Long,
        confidence: Float
    ): Decision {

        val command = r.command ?: return Decision.IGNORED_HEARTBEAT

        val current = cur

        // Refresh the currently displayed maneuver.
        if (
            current != null &&
            sameManeuver(
                current,
                command,
                r.roundDir,
                r.distanceM
            )
        ) {

            val unchanged = current.distance == r.distanceM &&
                (r.roadName.isNullOrBlank() || current.roadName == r.roadName) &&
                (r.heading.isNullOrBlank() || current.heading == r.heading) &&
                current.roundDir == r.roundDir &&
                current.exitNumber == r.exitNumber

            current.lastRefresh = now
            current.confidence = max(current.confidence, confidence)

            // Always accept the latest distance for the same maneuver.
            // A reroute can increase distance; retaining the old value freezes the HUD.
            val distance = r.distanceM
            if (distance != null) current.distance = distance
            if (!r.roadName.isNullOrBlank()) current.roadName = r.roadName
            if (!r.heading.isNullOrBlank()) current.heading = r.heading

            lastAcceptedTs = max(lastAcceptedTs, r.timestamp)

            return if (unchanged) Decision.DUPLICATE else Decision.ACCEPTED
        }

        // Refresh the next maneuver waiting during the five-second hold.
        val waiting = pending

        if (
            waiting != null &&
            sameManeuver(
                waiting,
                command,
                r.roundDir,
                r.distanceM
            )
        ) {

            waiting.lastRefresh = now

            val distance = r.distanceM
            if (distance != null) waiting.distance = distance
            if (!r.roadName.isNullOrBlank()) waiting.roadName = r.roadName
            if (!r.heading.isNullOrBlank()) waiting.heading = r.heading

            lastAcceptedTs = max(
                lastAcceptedTs,
                r.timestamp
            )

            if (
                waiting.distance != null &&
                waiting.distance!! <= cfg.flashDistanceM
            ) {

                waiting.changedAt = now
                cur = waiting
                pending = null
                holdUntil = 0L

                return Decision.ACCEPTED
            }

            return Decision.DUPLICATE
        }

        // Suppress rapid direction flips and lower-confidence sources while the
        // current maneuver is still fresh. A clearly stronger independent source may replace it.
        if (current != null && current.command != command &&
            now - current.changedAt < cfg.flickerHoldMs &&
            (r.source == current.source || confidence < current.confidence + cfg.switchMargin)
        ) {
            return Decision.REJECTED_CONFLICT
        }

        val candidate = Active(
            command = command,
            roundDir = r.roundDir,
            exitNumber = r.exitNumber,
            distance = r.distanceM,
            confidence = confidence,
            source = r.source,
            sourceApp = r.sourceApp,
            lastRefresh = now,
            changedAt = now,
            roadName = r.roadName,
            heading = r.heading
        )

        lastAcceptedTs = max(
            lastAcceptedTs,
            r.timestamp
        )

        status = NavStatus.ACTIVE

        val candidateNear =
            candidate.distance != null &&
                candidate.distance!! <= cfg.flashDistanceM

        // Keep the previous flashing arrow briefly if the next maneuver is far away.
        if (
            current != null &&
            isNear(current) &&
            !candidateNear
        ) {

            pending = candidate

            if (holdUntil == 0L) {
                holdUntil = now + cfg.postManeuverHoldMs
            }

            return Decision.ACCEPTED
        }

        // New maneuver is displayed immediately.
        cur = candidate
        pending = null
        holdUntil = 0L

        return Decision.ACCEPTED
    }

    @Synchronized
    fun tick(): Boolean {

        val now = clock()

        if (
            holdUntil != 0L &&
            now >= holdUntil
        ) {

            holdUntil = 0L

            val waiting = pending

            if (waiting != null) {

                waiting.changedAt = now
                cur = waiting
                status = NavStatus.ACTIVE

            } else {

                // Keep the previous arrow, but stop flashing it.
                cur?.distance = null
            }

            pending = null
        }

        // Keep Balad and Neshan maneuvers until a new instruction or an explicit stop.
        // Google Maps remains protected by a short stale-data timeout.
        val current = cur
        val isGoogleMaps = current?.sourceApp == "com.google.android.apps.maps"
        if (current != null && isGoogleMaps && now - current.lastRefresh > cfg.steadyExpiryMs) {
            cur = null
            pending = null
            holdUntil = 0L
            status = NavStatus.NO_INSTRUCTION
        }

        val frame = frame()

        val changed = frame != lastFrame

        lastFrame = frame

        return changed
    }

    @Synchronized
    fun frame(): HudFrame {

        val active = cur
            ?: return HudFrame(null, status = status)

        val flashing =
            holdUntil != 0L ||
                (isNear(active) && clock() - active.changedAt < cfg.postManeuverHoldMs)

        return HudFrame(
            command = active.command,
            roundDir = active.roundDir,
            exitNumber = active.exitNumber,
            distanceM = active.distance,
            flashing = flashing,
            status = NavStatus.ACTIVE,
            roadName = active.roadName,
            heading = active.heading
        )
    }
}
