package com.navhud

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.navhud.sources.VoiceRecognizer

/** Foreground service that keeps monitoring alive while the HUD (or another app) is on screen. */
class MonitorService : Service() {
    private var voice: VoiceRecognizer? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { Monitor.stopAll(this); stopSelf(); return START_NOT_STICKY }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("monitor", getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(this, 1, Intent(this, MonitorService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, "monitor")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(getString(R.string.notif_title)).setContentText(getString(R.string.notif_text))
            .setOngoing(true).addAction(0, getString(R.string.notif_stop), stopPi).build()

        // Microphone-type foreground service requires RECORD_AUDIO to already be granted.
        val micOk = Perms.micGranted(this) && Prefs.voiceEnabled
        val type = when {
            android.os.Build.VERSION.SDK_INT < 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
            micOk -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        ServiceCompat.startForeground(this, 41, n, type)

        Monitor.active = true
        if (micOk && voice == null) voice = VoiceRecognizer(this).also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        voice?.stop(); voice = null
        Monitor.voiceRunning = false
        super.onDestroy()
    }
}
