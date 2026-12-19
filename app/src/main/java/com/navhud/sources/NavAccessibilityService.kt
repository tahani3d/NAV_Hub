package com.navhud.sources

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.navhud.Monitor
import com.navhud.engine.*

class NavAccessibilityService : AccessibilityService() {

    private var lastScan = 0L
    private var lastSignature = ""
    private var lastSubmit = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()

        try {
            val info = serviceInfo
            info.packageNames = KnownNavApps.PACKAGES.toTypedArray()
            serviceInfo = info
        } catch (e: Exception) {
            Log.e("NavHUD", "Could not apply navigation package filter", e)
        }

        Monitor.accessibilityConnected = true
        Log.d("NavHUD", "Accessibility service connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Monitor.accessibilityConnected = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {

        if (!Monitor.active || event == null) return

        val packageName = event.packageName?.toString() ?: return

        if (!KnownNavApps.isNav(packageName)) return

        val type = event.eventType

        if (
            type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            type != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            type != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            type != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
        ) {
            return
        }

        val now = SystemClock.uptimeMillis()

        if (now - lastScan < 80) return

        lastScan = now

        scanPackage(packageName, event)
    }

    private fun findEventRoot(
        event: AccessibilityEvent,
        packageName: String
    ): AccessibilityNodeInfo? {

        var node = try {
            event.source
        } catch (e: Exception) {
            null
        } ?: return null

        if (node.packageName?.toString() != packageName) return null

        var depth = 0

        while (depth < 40) {

            val parent = try {
                node.parent
            } catch (e: Exception) {
                null
            } ?: break

            if (parent.packageName?.toString() != packageName) {
                break
            }

            node = parent
            depth++
        }

        return node
    }

    private fun scanPackage(
        packageName: String,
        event: AccessibilityEvent
    ) {

        val roots = ArrayList<AccessibilityNodeInfo>()

        findEventRoot(event, packageName)?.let {
            roots.add(it)
        }

        try {

            val activeRoot = rootInActiveWindow

            if (
                activeRoot != null &&
                activeRoot.packageName?.toString() == packageName &&
                roots.none { it == activeRoot }
            ) {
                roots.add(activeRoot)
            }

        } catch (e: Exception) {
            Log.e("NavHUD", "Active window scan failed", e)
        }

        try {

            for (window in windows) {

                val root = try {
                    window.root
                } catch (e: Exception) {
                    null
                }

                if (
                    root != null &&
                    root.packageName?.toString() == packageName &&
                    roots.none { it == root }
                ) {
                    roots.add(root)
                }
            }

        } catch (e: Exception) {
            Log.e("NavHUD", "Window scan failed", e)
        }

        if (roots.isEmpty()) {
            Log.d("NavHUD", "No accessible window for " + packageName)
            return
        }

        val lines = ArrayList<String>()

        for (root in roots) {
            lines.addAll(
                AdapterRegistry.extract(packageName, root)
            )
        }

        if (lines.isEmpty()) {
            Log.d("NavHUD", "No readable text from " + packageName)
            return
        }

        val parsed = TextAnalyzer.analyze(lines) ?: return

        val signature = listOf(
            parsed.command?.name ?: "",
            parsed.status?.name ?: "",
            parsed.distanceM?.toString() ?: "",
            parsed.roundDir.name,
            parsed.exitNumber?.toString() ?: ""
        ).joinToString("|")

        val now = System.currentTimeMillis()

        if (
            signature == lastSignature &&
            now - lastSubmit < 500
        ) {
            return
        }

        lastSignature = signature
        lastSubmit = now

        Monitor.activeNavPkg = packageName

        Log.d(
            "NavHUD",
            "Navigation command received from " + packageName +
                ": " + signature
        )

        NavigationCommandManager.submit(
            NavResult(
                command = parsed.command,
                status = parsed.status,
                distanceM = parsed.distanceM,
                source = SourceType.ACCESSIBILITY,
                sourceApp = packageName,
                timestamp = now,
                confidence = parsed.confidence,
                roundDir = parsed.roundDir,
                exitNumber = parsed.exitNumber,
                roadName = parsed.roadName,
                heading = parsed.heading
            )
        )
    }
}
