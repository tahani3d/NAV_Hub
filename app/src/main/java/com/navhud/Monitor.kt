package com.navhud

import android.content.Context
import android.content.Intent
import com.navhud.engine.NavigationCommandManager
import com.navhud.engine.SourceType
import java.util.concurrent.ConcurrentHashMap

/** Process-wide runtime flags shared by the services and activities. */
object Monitor {
    const val ACTION_STOP_HUD = "com.navhud.STOP_HUD"

    @Volatile var active = false
    @Volatile var hudForeground = false
    @Volatile var hudFullScreen = false
    @Volatile var accessibilityConnected = false
    @Volatile var listenerConnected = false
    @Volatile var ocrRunning = false
    @Volatile var voiceRunning = false
    @Volatile var voiceNote: String = ""
    @Volatile var activeNavPkg: String? = null

    val lastSeen = ConcurrentHashMap<SourceType, Long>()

    fun stopAll(ctx: Context) {
        active = false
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
