package com.navhud.engine

/** Normalized maneuvers. Every phrase in every language maps to exactly one of these. */
enum class Command {
    STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT,
    UTURN_LEFT, UTURN_RIGHT, ROUNDABOUT_ENTER, ROUNDABOUT_EXIT
}

/** Navigation state. ACTIVE means a maneuver is currently shown. All other values mean a black screen. */
enum class NavStatus { ACTIVE, NO_INSTRUCTION, ENDED, GPS_LOST, APP_CLOSED, RECOGNITION_UNAVAILABLE }

/** Exit direction of a roundabout. UNKNOWN is never replaced with a guess. */
enum class RoundDir { UNKNOWN, LEFT, STRAIGHT, RIGHT }

enum class SourceType { ACCESSIBILITY, NOTIFICATION, OCR, VOICE, DEBUG }

enum class Decision {
    ACCEPTED, DUPLICATE, HEARTBEAT, IGNORED_HEARTBEAT, STATUS_APPLIED,
    REJECTED_STALE, REJECTED_LOW_CONFIDENCE, REJECTED_CONFLICT, REJECTED_OUT_OF_ORDER
}

/**
 * One structured recognition result from any source.
 * Either [command] or [status] is set. [heartbeat] results only keep an existing maneuver alive,
 * they can never create or change one (so an old notification cannot overwrite newer OCR/Accessibility data).
 */
data class NavResult(
    val command: Command?,
    val status: NavStatus? = null,
    val distanceM: Int? = null,
    val source: SourceType,
    val sourceApp: String? = null,
    val timestamp: Long,
    val confidence: Float,
    val sessionId: String? = null,
    val roundDir: RoundDir = RoundDir.UNKNOWN,
    val exitNumber: Int? = null,
    val heartbeat: Boolean = false,
    val roadName: String? = null,
    val heading: String? = null
) {
    /** Validity status, filled in by the engine after the decision. */
    var decision: Decision? = null
}

/** What the HUD should draw right now. command == null means a completely black screen. */
data class HudFrame(
    val command: Command?,
    val roundDir: RoundDir = RoundDir.UNKNOWN,
    val exitNumber: Int? = null,
    val distanceM: Int? = null,
    val flashing: Boolean = false,
    val status: NavStatus = NavStatus.NO_INSTRUCTION,
    val roadName: String? = null,
    val heading: String? = null
) {
    companion object { val BLANK = HudFrame(null) }
}

data class EngineConfig(
    val flashDistanceM: Int = 50,
    val postManeuverHoldMs: Long = 5000,
    val minConfidence: Float = 0.40f,
    val maxAgeMs: Long = 8000,
    val steadyExpiryMs: Long = 20000,
    val flickerHoldMs: Long = 700,
    val switchMargin: Float = 0.10f,
    val agreementWindowMs: Long = 2000,
    val agreementBonus: Float = 0.15f,
    val sourceFreshMs: Long = 1500,
    val distanceNoiseM: Int = 40,
    val reorderToleranceMs: Long = 200,
    val reliability: Map<SourceType, Float> = mapOf(
        SourceType.ACCESSIBILITY to 0.95f,
        SourceType.NOTIFICATION to 0.90f,
        SourceType.OCR to 0.80f,
        SourceType.VOICE to 0.60f,
        SourceType.DEBUG to 1.00f
    )
) {
    fun rel(s: SourceType): Float = reliability[s] ?: 0.5f
}
