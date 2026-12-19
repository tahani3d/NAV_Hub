package com.navhud.sources

import android.app.Notification
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.navhud.Monitor
import com.navhud.engine.*

class NavNotificationListener : NotificationListenerService() {
    private val h = Handler(Looper.getMainLooper())
    private val removalChecks = HashMap<String, Runnable>()

    private val heartbeat = object : Runnable {
        override fun run() {
            if (Monitor.listenerConnected) {
                if (Monitor.active) try {
                    activeNotifications?.forEach { sbn -> if (isNav(sbn)) handle(sbn, heartbeat = true) }
                } catch (_: Exception) {}
                h.postDelayed(this, 1000)
            }
        }
    }

    override fun onListenerConnected() { Monitor.listenerConnected = true; h.post(heartbeat) }
    override fun onListenerDisconnected() { Monitor.listenerConnected = false; h.removeCallbacks(heartbeat) }

    private fun isNav(sbn: StatusBarNotification): Boolean =
        KnownNavApps.isNav(sbn.packageName) || sbn.notification.category == Notification.CATEGORY_NAVIGATION

    private fun texts(n: Notification): List<String> {
        val e = n.extras
        return listOfNotNull(
            e.getCharSequence(Notification.EXTRA_TITLE), e.getCharSequence(Notification.EXTRA_TEXT),
            e.getCharSequence(Notification.EXTRA_SUB_TEXT), e.getCharSequence(Notification.EXTRA_BIG_TEXT),
            e.getCharSequence(Notification.EXTRA_INFO_TEXT)
        ).map { it.toString() } + (e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() } ?: emptyList())
    }

    private fun handle(sbn: StatusBarNotification, heartbeat: Boolean) {
        val p = TextAnalyzer.analyze(texts(sbn.notification)) ?: return
        Monitor.activeNavPkg = sbn.packageName
        val ts = minOf(sbn.postTime, System.currentTimeMillis())
        NavigationCommandManager.submit(
            NavResult(
                command = p.command, status = p.status, distanceM = p.distanceM,
                source = SourceType.NOTIFICATION, sourceApp = sbn.packageName,
                timestamp = ts, confidence = p.confidence,
                roundDir = p.roundDir, exitNumber = p.exitNumber, heartbeat = heartbeat
            )
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !Monitor.active || !isNav(sbn)) return
        removalChecks.remove(sbn.packageName)?.let { h.removeCallbacks(it) }
        handle(sbn, heartbeat = false)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || !Monitor.active || !isNav(sbn)) return
        // Navigation apps often cancel + repost on every update; only report "ended" if nothing comes back.
        val pkg = sbn.packageName
        removalChecks.remove(pkg)?.let { h.removeCallbacks(it) }
        val r = Runnable {
            val still = try { activeNotifications?.any { it.packageName == pkg && isNav(it) } == true } catch (_: Exception) { false }
            if (!still) NavigationCommandManager.submit(
                NavResult(null, NavStatus.ENDED, null, SourceType.NOTIFICATION, pkg,
                    System.currentTimeMillis(), 0.75f)
            )
            removalChecks.remove(pkg)
        }
        removalChecks[pkg] = r
        h.postDelayed(r, 2000)
    }
}
