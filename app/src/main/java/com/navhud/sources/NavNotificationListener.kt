
package com.navhud.sources

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.navhud.Monitor
import com.navhud.engine.*

class NavNotificationListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())

    private val heartbeat = object : Runnable {

        override fun run() {

            if (!Monitor.listenerConnected) return

            if (Monitor.active) {

                try {

                    activeNotifications?.forEach { notification ->
                        handle(notification, true)
                    }

                } catch (e: Exception) {
                    Log.e("NavHUD", "Notification heartbeat failed", e)
                }
            }

            handler.postDelayed(this, 1000)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()

        Monitor.listenerConnected = true

        handler.removeCallbacks(heartbeat)
        handler.post(heartbeat)

        Log.d("NavHUD", "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        Monitor.listenerConnected = false
        handler.removeCallbacks(heartbeat)
        super.onListenerDisconnected()
    }

    private fun extractTexts(
        notification: Notification
    ): List<String> {

        val extras = notification.extras
        val result = ArrayList<String>()

        val fields = listOf(
            Notification.EXTRA_TITLE,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_INFO_TEXT
        )

        for (field in fields) {

            val value = extras.getCharSequence(field)

            if (!value.isNullOrBlank()) {
                result.add(value.toString())
            }
        }

        val lines = extras.getCharSequenceArray(
            Notification.EXTRA_TEXT_LINES
        )

        if (lines != null) {
            for (line in lines) {
                if (!line.isNullOrBlank()) {
                    result.add(line.toString())
                }
            }
        }

        return result
    }

    private fun handle(
        sbn: StatusBarNotification,
        isHeartbeat: Boolean
    ) {

        if (!Monitor.active || !Monitor.navigationRootVisible) return

        val packageName = sbn.packageName

        if (!KnownNavApps.isNav(packageName)) return

        val texts = try {
            extractTexts(sbn.notification)
        } catch (e: Exception) {
            emptyList()
        }

        if (texts.isEmpty()) return

        val parsed = if (packageName == "com.google.android.apps.maps") {
            TextAnalyzer.analyze(texts)
        } else {
            TextAnalyzer.analyzeForOtherApps(texts)
        } ?: return

        Monitor.activeNavPkg = packageName

        val road = parsed.roadName ?: if (packageName == "com.google.android.apps.maps") {
            TextAnalyzer.extractRoadName(texts)
        } else {
            TextAnalyzer.extractRoadNameForOtherApps(texts)
        }

        NavigationCommandManager.submit(
            NavResult(
                command = parsed.command,
                status = parsed.status,
                distanceM = parsed.distanceM,
                source = SourceType.NOTIFICATION,
                sourceApp = packageName,
                timestamp = System.currentTimeMillis(),
                confidence = parsed.confidence,
                roundDir = parsed.roundDir,
                exitNumber = parsed.exitNumber,
                heartbeat = isHeartbeat,
                roadName = road,
                heading = parsed.heading
            )
        )
    }

    override fun onNotificationPosted(
        sbn: StatusBarNotification?
    ) {

        if (sbn == null) return
        if (!Monitor.active) return

        handle(sbn, false)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?
    ) {
        // Keep the last valid arrow when a navigation notification disappears.
    }

    override fun onDestroy() {
        handler.removeCallbacks(heartbeat)
        Monitor.listenerConnected = false
        super.onDestroy()
    }
}
