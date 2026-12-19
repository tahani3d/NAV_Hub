package com.navhud.sources

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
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
    private var lastNoTextLog = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            val info = serviceInfo
            // A null package filter lets Android deliver events from new Balad variants.
            info.packageNames = null
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK
            info.notificationTimeout = 35
            info.flags = info.flags or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            serviceInfo = info
        } catch (e: Exception) {
            Log.e("NavHUD", "Could not configure accessibility service", e)
        }
        Monitor.accessibilityConnected = true
        Log.d("NavHUD", "Accessibility service connected with dynamic app detection")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Monitor.accessibilityConnected = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!Monitor.active || event == null) return

        var packageName = event.packageName?.toString()
        if (packageName.isNullOrEmpty()) {
            packageName = try { event.source?.packageName?.toString() } catch (_: Exception) { null }
        }
        if (!KnownNavApps.isNav(packageName)) return

        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 45) return
        lastScan = now

        Monitor.activeNavPkg = packageName
        scanPackage(packageName!!, event)
    }

    private fun addEventText(event: AccessibilityEvent, lines: MutableList<String>) {
        try {
            event.text?.forEach { value ->
                val text = value?.toString()?.trim()
                if (!text.isNullOrEmpty() && text.length < 300) lines.add(text)
            }
        } catch (_: Exception) {
        }

        try {
            val description = event.contentDescription?.toString()?.trim()
            if (!description.isNullOrEmpty()) lines.add(description)
        } catch (_: Exception) {
        }

        if (Build.VERSION.SDK_INT >= 28) {
            try {
                val before = event.beforeText?.toString()?.trim()
                if (!before.isNullOrEmpty()) lines.add(before)
            } catch (_: Exception) {
            }
        }
    }

    private fun findEventRoot(
        event: AccessibilityEvent,
        packageName: String
    ): AccessibilityNodeInfo? {
        var node = try { event.source } catch (_: Exception) { null } ?: return null
        if (node.packageName?.toString() != packageName) return node

        var depth = 0
        while (depth < 45) {
            val parent = try { node.parent } catch (_: Exception) { null } ?: break
            if (parent.packageName?.toString() != packageName) break
            node = parent
            depth++
        }
        return node
    }

    private fun scanPackage(packageName: String, event: AccessibilityEvent) {
        val lines = ArrayList<String>()
        addEventText(event, lines)

        val roots = ArrayList<AccessibilityNodeInfo>()
        findEventRoot(event, packageName)?.let { roots.add(it) }

        try {
            val activeRoot = rootInActiveWindow
            if (activeRoot != null && KnownNavApps.isNav(activeRoot.packageName?.toString())) {
                roots.add(activeRoot)
            }
        } catch (e: Exception) {
            Log.d("NavHUD", "Active window scan failed: " + e.message)
        }

        try {
            for (window in windows) {
                val root = try { window.root } catch (_: Exception) { null }
                val rootPackage = root?.packageName?.toString()
                if (root != null && KnownNavApps.isNav(rootPackage)) roots.add(root)
            }
        } catch (e: Exception) {
            Log.d("NavHUD", "Window scan failed: " + e.message)
        }

        for (root in roots) {
            try {
                lines.addAll(AdapterRegistry.extract(packageName, root))
                val rootPackage = root.packageName?.toString()
                if (rootPackage != null && rootPackage != packageName) {
                    lines.addAll(AdapterRegistry.extract(rootPackage, root))
                }
            } catch (_: Exception) {
            }
        }

        val uniqueLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val parsed = TextAnalyzer.analyze(uniqueLines)
        if (parsed == null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastNoTextLog > 3000) {
                lastNoTextLog = now
                Log.d("NavHUD", "Balad/map event received from " + packageName +
                    ", readable strings=" + uniqueLines.size)
            }
            return
        }

        val signature = listOf(
            parsed.command?.name ?: "",
            parsed.status?.name ?: "",
            parsed.distanceM?.toString() ?: "",
            parsed.roundDir.name,
            parsed.exitNumber?.toString() ?: ""
        ).joinToString("|")

        val now = System.currentTimeMillis()
        if (signature == lastSignature && now - lastSubmit < 350) return

        lastSignature = signature
        lastSubmit = now

        Log.d("NavHUD", "Navigation data from " + packageName + ": " + signature)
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
