
package com.navhud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.navhud.sources.VoiceRecognizer

class MonitorService : Service() {

    private var voice: VoiceRecognizer? = null

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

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
                .build()

        val microphoneAvailable =
            Perms.micGranted(this) && Prefs.voiceEnabled

        val foregroundType =
            if (android.os.Build.VERSION.SDK_INT >= 34) {

                if (microphoneAvailable) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }

            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
            }

        ServiceCompat.startForeground(
            this,
            41,
            notification,
            foregroundType
        )

        Monitor.active = true
        Monitor.navigationMode = Prefs.navigationMode
        Monitor.hudFullScreen = false

        if (
            microphoneAvailable &&
            voice == null
        ) {

            voice = VoiceRecognizer(this)

            voice?.start()
        }

        return START_STICKY
    }

    override fun onDestroy() {

        voice?.stop()

        voice = null

        Monitor.voiceRunning = false

        super.onDestroy()
    }
}
