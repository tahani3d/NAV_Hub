
package com.navhud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.app.PendingIntent
import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.navhud.sources.VoiceRecognizer

class MonitorService : Service() {

    private var voice: VoiceRecognizer? = null
    private var locationManager: LocationManager? = null

    private val speedListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            Monitor.currentSpeedKmh = if (location.hasSpeed()) {
                Math.round(location.speed * 3.6f)
            } else {
                null
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        if (intent?.action == Monitor.ACTION_STOP_HUD) {
            Monitor.stopAll(this)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val manager =
            getSystemService(NotificationManager::class.java)

        manager.createNotificationChannel(
            NotificationChannel(
                "monitor",
                getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )

        val notification =
            NotificationCompat.Builder(this, "monitor")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(
                    R.drawable.ic_launcher,
                    "خروج کامل",
                    PendingIntent.getService(
                        this,
                        4102,
                        Intent(this, MonitorService::class.java).setAction(Monitor.ACTION_STOP_HUD),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .build()

        val microphoneAvailable =
            Perms.micGranted(this) && Prefs.voiceEnabled

        val locationAvailable = Perms.locationGranted(this)
        val foregroundType =
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (microphoneAvailable) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                if (locationAvailable) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                type
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
            }

        ServiceCompat.startForeground(
            this,
            41,
            notification,
            foregroundType
        )

        Monitor.hudForeground = true
        Monitor.active = true
        Monitor.navigationMode = Prefs.navigationMode
        Monitor.hudFullScreen = false

        if (locationAvailable) startSpeedTracking()

        if (
            microphoneAvailable &&
            voice == null
        ) {

            voice = VoiceRecognizer(this)

            voice?.start()
        }

        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startSpeedTracking() {
        try {
            locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
            locationManager?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                500L,
                0f,
                speedListener
            )
        } catch (e: Exception) {
            android.util.Log.e("NavHUD", "GPS speed tracking could not start", e)
        }
    }

    override fun onDestroy() {
        try {
            locationManager?.removeUpdates(speedListener)
        } catch (_: Exception) {
        }
        locationManager = null
        Monitor.currentSpeedKmh = null

        voice?.stop()

        voice = null

        Monitor.voiceRunning = false
        Monitor.hudForeground = false

        super.onDestroy()
    }
}
