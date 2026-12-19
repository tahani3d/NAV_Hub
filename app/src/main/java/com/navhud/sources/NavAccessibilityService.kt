package com.navhud.sources

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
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
    private val scanHandler = Handler(Looper.getMainLooper())

    private val periodicScan = object : Runnable {
        override fun run() {
            if (Monitor.active) scanVisibleNavigationWindows()
            scanHandler.postDelayed(this, 1000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            val info = serviceInfo
            // A null package filter lets Android deliver events from new navigation app variants.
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
        scanHandler.removeCallbacks(periodicScan)
        scanHandler.postDelayed(periodicScan, 1000L)
        Log.d("NavHUD", "Accessibility service connected; one-second polling enabled")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        scanHandler.removeCallbacks(periodicScan)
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
        if (now - lastScan < 45L) return
        lastScan = now

        Monitor.activeNavPkg = packageName
        scanPackage(packageName!!, event)
    }

    private fun scanVisibleNavigationWindows() {
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            val activeRoot = rootInActiveWindow
            if (activeRoot != null) roots.add(activeRoot)
        } catch (_: Exception) {
        }

        try {
            for (window in windows) {
                val root = try { window.root } catch (_: Exception) { null }
                if (root != null) roots.add(root)
            }
        } catch (e: Exception) {
            Log.d("NavHUD", "Periodic window scan failed: " + e.message)
        }

        val seen = HashSet<String>()
        for (root in roots) {
            val pkg = try { root.packageName?.toString() } catch (_: Exception) { null }
            if (!KnownNavApps.isNav(pkg) || pkg == null || !seen.add(pkg)) continue
            Monitor.activeNavPkg = pkg
            scanPackage(pkg, null, listOf(root))
        }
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

    private fun scanPackage(
        packageName: String,
        event: AccessibilityEvent?,
        additionalRoots: List<AccessibilityNodeInfo> = emptyList()
    ) {
        val lines = ArrayList<String>()
        if (event != null) addEventText(event, lines)

        val roots = ArrayList<AccessibilityNodeInfo>()
        if (event != null) findEventRoot(event, packageName)?.let { roots.add(it) }
        roots.addAll(additionalRoots)

        if (event != null) {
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
        }

        for (root in roots) {
            try {
                val rootPackage = root.packageName?.toString() ?: packageName
                lines.addAll(AdapterRegistry.extract(rootPackage, root))
            } catch (_: Exception) {
            }
        }

        val uniqueLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        Monitor.updateVisualHints(uniqueLines)
        val parsed = TextAnalyzer.analyze(uniqueLines)
        if (parsed == null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastNoTextLog > 3000L) {
                lastNoTextLog = now
                Log.d("NavHUD", "Navigation scan from " + packageName +
                    ", readable strings=" + uniqueLines.size)
            }
            return
        }

        val signature = listOf(
            parsed.command?.name ?: "",
            parsed.status?.name ?: "",
            parsed.distanceM?.toString() ?: "",
            parsed.roundDir.name,
            parsed.exitNumber?.toString() ?: "",
            parsed.roadName ?: "",
            parsed.heading ?: ""
        ).joinToString("|")

        val now = System.currentTimeMillis()
        if (signature == lastSignature && now - lastSubmit < 900L) return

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

    override fun onDestroy() {
        scanHandler.removeCallbacks(periodicScan)
        Monitor.accessibilityConnected = false
        super.onDestroy()
    }
}
