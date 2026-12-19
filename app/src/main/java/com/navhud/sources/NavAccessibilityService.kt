package com.navhud.sources

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.navhud.Monitor
import com.navhud.engine.*

class NavAccessibilityService : AccessibilityService() {
    private var lastScan = 0L

    override fun onServiceConnected() { Monitor.accessibilityConnected = true }
    override fun onUnbind(intent: Intent?): Boolean { Monitor.accessibilityConnected = false; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (!Monitor.active || e == null) return
        val pkg = e.packageName?.toString()
        if (!KnownNavApps.isNav(pkg)) return
        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 120) return
        lastScan = now
        scan(pkg!!)
    }

    private fun scan(pkg: String) {
        var root = try {
            windows.firstOrNull { w -> w.root?.packageName?.toString() == pkg }?.root
        } catch (_: Exception) { null }
        if (root == null) root = rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg }
        val rt = root ?: return

        val lines = AdapterRegistry.extract(pkg, rt)
        val p = TextAnalyzer.analyze(lines) ?: return
        Monitor.activeNavPkg = pkg
        NavigationCommandManager.submit(
            NavResult(
                command = p.command, status = p.status, distanceM = p.distanceM,
                source = SourceType.ACCESSIBILITY, sourceApp = pkg,
                timestamp = System.currentTimeMillis(), confidence = p.confidence,
                roundDir = p.roundDir, exitNumber = p.exitNumber
            )
        )
    }
}
