package com.navhud

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.navhud.engine.NavigationCommandManager
import com.navhud.engine.SourceType
import com.navhud.engine.TextAnalyzer
import java.util.concurrent.ConcurrentHashMap

/** Process-wide runtime flags shared by the services and activities. */
object Monitor {
    const val ACTION_STOP_HUD = "com.navhud.STOP_HUD"

    @Volatile var active = false
    @Volatile var manuallyStopped = false
    @Volatile var navigationMode = false
    @Volatile var hudForeground = false
    @Volatile var hudFullScreen = false
    @Volatile var accessibilityConnected = false
    @Volatile var listenerConnected = false
    @Volatile var ocrRunning = false
    @Volatile var voiceRunning = false
    @Volatile var voiceNote: String = ""
    @Volatile var activeNavPkg: String? = null
    @Volatile var navigationRootVisible: Boolean = false
    @Volatile var destinationReachedAt: Long = 0L
    @Volatile var destinationHandled: Boolean = false

    @Volatile var speedLimitKmh: Int? = null
    @Volatile var visualSpeedWarning: Boolean = false
    @Volatile var visualSpeedWarningAt: Long = 0L
    @Volatile var currentSpeedKmh: Int? = null
    @Volatile var roadName: String? = null
    @Volatile var hazardLabel: String? = null
    @Volatile var hazardType: String? = null
    @Volatile var hazardEventId: Long = 0L
    @Volatile var hazardEventAt: Long = 0L

    private var lastHazardKey = ""
    private var lastHazardSeenAt = 0L

    val lastSeen = ConcurrentHashMap<SourceType, Long>()

    @Synchronized
    fun updateVisualHints(lines: List<String>) {
        val raw = lines.joinToString(" ")
        val normalized = buildString(raw.length) {
            for (ch in raw) {
                append(when (ch) {
                    in '۰'..'۹' -> '0' + (ch - '۰')
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    'ي', 'ى' -> 'ی'
                    'ك' -> 'ک'
                    else -> ch
                })
            }
        }.lowercase(java.util.Locale.ROOT)

        val speedPattern = Regex(
            "(?:حداکثر\\s*سرعت|سرعت\\s*مجاز|محدودیت\\s*سرعت|speed\\s*limit|max(?:imum)?\\s*speed|limit)\\D{0,20}(\\d{1,3})",
            RegexOption.IGNORE_CASE
        )
        val speedWithUnitPattern = Regex(
            "(\\d{1,3})\\s*(?:km/?h|kmh|کیلومتر\\s*بر\\s*ساعت)",
            RegexOption.IGNORE_CASE
        )
        val speed = speedPattern.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: speedWithUnitPattern.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (speed != null && speed in 10..200) speedLimitKmh = speed

        val detectedRoad = if (activeNavPkg == "com.google.android.apps.maps") {
            TextAnalyzer.extractRoadName(lines)
        } else {
            TextAnalyzer.extractRoadNameForOtherApps(lines)
        }
        detectedRoad?.let { roadName = it }

        val hazards = listOf(
            Triple("police", "پلیس", listOf("پلیس", "کنترل پلیس", "police", "police control")),
            Triple("camera", "دوربین کنترل سرعت", listOf("دوربین کنترل سرعت", "دوربین سرعت", "speed camera", "radar camera")),
            Triple("bump", "دست‌انداز", listOf("دست انداز", "دست‌انداز", "سرعت گیر", "سرعت‌گیر", "speed bump", "speed hump", "bump")),
            Triple("accident", "تصادف", listOf("تصادف", "حادثه", "accident", "crash")),
            Triple("roadwork", "عملیات عمرانی", listOf("عملیات عمرانی", "کارگاه جاده", "road work", "roadworks", "construction"))
        )

        val found = hazards.firstOrNull { item -> item.third.any { normalized.contains(it) } }
        val now = android.os.SystemClock.uptimeMillis()
        if (found != null) {
            lastHazardSeenAt = now
            if (found.first != lastHazardKey) {
                lastHazardKey = found.first
                hazardLabel = found.second
                hazardType = found.first
                hazardEventAt = now
                hazardEventId += 1L
            }
        } else if (lastHazardKey.isNotEmpty() && now - lastHazardSeenAt > 6000L) {
            lastHazardKey = ""
            hazardLabel = null
            hazardType = null
        }
    }

    @Synchronized
    fun onDestinationReached(ctx: Context) {
        if (!active || destinationHandled) return
        destinationHandled = true
        destinationReachedAt = android.os.SystemClock.uptimeMillis()
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            stopAll(app)
            val home = Intent(app, com.navhud.ui.MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try {
                app.startActivity(home)
            } catch (e: Exception) {
                android.util.Log.e("NavHUD", "Could not return to home after arrival", e)
            }
        }, 7000L)
    }

    fun returnHomeAfterNavigationExit(ctx: Context) {
        if (!active || destinationHandled) return
        stopAll(ctx)
        val home = Intent(ctx, com.navhud.ui.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try {
            ctx.startActivity(home)
        } catch (e: Exception) {
            android.util.Log.e("NavHUD", "Could not return to home after navigation exit", e)
        }
    }

    fun stopAll(ctx: Context) {
        manuallyStopped = true
        active = false
        destinationHandled = false
        destinationReachedAt = 0L
        activeNavPkg = null
        navigationRootVisible = false
        roadName = null
        speedLimitKmh = null
        visualSpeedWarning = false
        visualSpeedWarningAt = 0L
        currentSpeedKmh = null
        navigationMode = false
        Prefs.navigationMode = false
        hudFullScreen = false
        ctx.stopService(Intent(ctx, MonitorService::class.java))
        ctx.stopService(Intent(ctx, com.navhud.sources.ScreenCaptureService::class.java))
        NavigationCommandManager.stop()
        ctx.sendBroadcast(Intent(ACTION_STOP_HUD).setPackage(ctx.packageName))
    }
}

object Perms {
    fun accessibilityEnabled(ctx: Context): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val cn = android.content.ComponentName(ctx, com.navhud.sources.NavAccessibilityService::class.java)
        return enabled.split(':').any { it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true) }
    }

    fun listenerEnabled(ctx: Context) =
        androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun granted(ctx: Context, perm: String) =
        androidx.core.content.ContextCompat.checkSelfPermission(ctx, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun micGranted(ctx: Context) = granted(ctx, android.Manifest.permission.RECORD_AUDIO)
    fun locationGranted(ctx: Context) = granted(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION)
    fun postNotifGranted(ctx: Context) =
        android.os.Build.VERSION.SDK_INT < 33 || granted(ctx, android.Manifest.permission.POST_NOTIFICATIONS)

    fun batteryUnrestricted(ctx: Context) =
        (ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    fun voiceSupported(ctx: Context) =
        android.os.Build.VERSION.SDK_INT >= 33 && android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)

    /** Number of sources that could deliver data right now (OCR counts because consent is asked at Start). */
    fun readySources(ctx: Context): Int =
        (if (accessibilityEnabled(ctx)) 1 else 0) + (if (listenerEnabled(ctx)) 1 else 0) +
        (if (Prefs.ocrEnabled) 1 else 0) + (if (Prefs.voiceEnabled && micGranted(ctx) && voiceSupported(ctx)) 1 else 0)
}
