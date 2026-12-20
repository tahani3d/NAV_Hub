package com.navhud.sources

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.Prefs
import com.navhud.engine.*
import com.navhud.ui.HudView

class NavAccessibilityService : AccessibilityService() {

    private var lastScan = 0L
    private var lastSignature = ""
    private var lastSubmit = 0L
    private var lastNoTextLog = 0L
    private var lastNavigationRootAt = 0L
    private var noNavigationCleared = false
    private val scanHandler = Handler(Looper.getMainLooper())
    private var overlayView: HudView? = null
    private var overlayListener: ((HudFrame) -> Unit)? = null
    private var windowManager: WindowManager? = null

    private val periodicScan = object : Runnable {
        override fun run() {
            scanVisibleNavigationWindows()
            if (Monitor.active && Monitor.navigationMode) ensureNavigationOverlay()
            scanHandler.postDelayed(this, 250L)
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
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        Monitor.accessibilityConnected = true
        scanHandler.removeCallbacks(periodicScan)
        scanHandler.post(periodicScan)
        Log.d("NavHUD", "Accessibility service connected; continuous multi-window polling enabled")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        scanHandler.removeCallbacks(periodicScan)
        removeNavigationOverlay()
        Monitor.accessibilityConnected = false
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
    }

    private fun ensureNavigationOverlay() {
        if (!Monitor.active || !Monitor.navigationMode) {
            removeNavigationOverlay()
            return
        }

        val existing = overlayView
        if (existing != null && existing.isAttachedToWindow) {
            existing.navigationMode = true
            existing.mirror = true
            existing.arrowColor = HudColors.ALL[Prefs.colorIndex]
            existing.showDistance = Prefs.showDistance
            existing.showSpeed = Prefs.showSpeed
            existing.showExit = Prefs.showExit
            return
        }

        // Android can detach an accessibility overlay while the service remains alive.
        // Clear stale references and recreate the window instead of assuming it is visible.
        if (existing != null) {
            Log.w("NavHUD", "HUD overlay was detached; recreating it")
            removeNavigationOverlay()
        }

        try {
            val view = HudView(this).apply {
                navigationMode = true
                mirror = true
                arrowColor = HudColors.ALL[Prefs.colorIndex]
                showDistance = Prefs.showDistance
                showSpeed = Prefs.showSpeed
                showExit = Prefs.showExit
                frame = NavigationCommandManager.engine.frame()
            }

            val overlayHeight = (resources.displayMetrics.heightPixels * 0.55f).toInt()
                .coerceAtLeast((resources.displayMetrics.density * 220.0f).toInt())
                .coerceAtMost(resources.displayMetrics.heightPixels)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayHeight,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }

            windowManager?.addView(view, params)
            overlayView = view
            val listener: (HudFrame) -> Unit = { view.frame = it }
            overlayListener = listener
            NavigationCommandManager.addListener(listener)
            Log.d("NavHUD", "Transparent navigation overlay attached")
        } catch (e: Exception) {
            Log.e("NavHUD", "Could not attach navigation overlay", e)
        }
    }

    private fun removeNavigationOverlay() {
        val listener = overlayListener
        if (listener != null) NavigationCommandManager.removeListener(listener)
        overlayListener = null

        val view = overlayView
        if (view != null) {
            try {
                windowManager?.removeViewImmediate(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        var packageName = event.packageName?.toString()
        if (packageName.isNullOrEmpty()) {
            packageName = try { event.source?.packageName?.toString() } catch (_: Exception) { null }
        }
        if (!KnownNavApps.isNav(packageName)) return
        if (Monitor.manuallyStopped) return

        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 45L) return
        lastScan = now

        activateNavigationMonitoring(packageName!!)
        lastNavigationRootAt = SystemClock.uptimeMillis()
        noNavigationCleared = false
        Monitor.navigationRootVisible = true
        Monitor.activeNavPkg = packageName
        ensureNavigationOverlay()
        scanPackage(packageName, event)
    }

    private fun scanVisibleNavigationWindows() {
        if (Monitor.manuallyStopped) {
            removeNavigationOverlay()
            return
        }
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

        val groupedRoots = LinkedHashMap<String, ArrayList<AccessibilityNodeInfo>>()
        for (root in roots) {
            val pkg = try { root.packageName?.toString() } catch (_: Exception) { null }
            if (!KnownNavApps.isNav(pkg) || pkg == null) continue
            val list = groupedRoots.getOrPut(pkg) { ArrayList<AccessibilityNodeInfo>() }
            list.add(root)
        }

        if (groupedRoots.isNotEmpty()) {
            val now = SystemClock.uptimeMillis()
            lastNavigationRootAt = now
            noNavigationCleared = false
            Monitor.navigationRootVisible = true

            // Use the foreground app when Android exposes it as a navigation root.
            // Otherwise scan every visible navigation root instead of silently choosing
            // the first package, which may belong to a background or stale map window.
            val foregroundPackage = try {
                rootInActiveWindow?.packageName?.toString()
            } catch (_: Exception) {
                null
            }
            if (foregroundPackage != null && groupedRoots.containsKey(foregroundPackage)) {
                activateNavigationMonitoring(foregroundPackage)
                Monitor.activeNavPkg = foregroundPackage

                // Google Maps keeps its event-driven extraction path to avoid duplicate polling work.
                if (foregroundPackage != "com.google.android.apps.maps") {
                    val selectedRoots = groupedRoots[foregroundPackage] ?: ArrayList<AccessibilityNodeInfo>()
                    scanPackage(foregroundPackage, null, selectedRoots)
                }
            } else {
                for ((pkg, packageRoots) in groupedRoots) {
                    activateNavigationMonitoring(pkg)
                    Monitor.activeNavPkg = pkg

                    // Google Maps is parsed from accessibility events, not the periodic fallback scan.
                    if (pkg != "com.google.android.apps.maps") {
                        scanPackage(pkg, null, packageRoots)
                    }
                }
            }
        } else {
            Monitor.navigationRootVisible = false
            val now = SystemClock.uptimeMillis()
            val backgroundNavigationApp = Monitor.activeNavPkg?.let {
                it != "com.google.android.apps.maps" &&
                    (it.contains("balad", ignoreCase = true) ||
                     it.contains("neshan", ignoreCase = true) ||
                     it.contains("rajman", ignoreCase = true))
            } == true
            if (!backgroundNavigationApp &&
                lastNavigationRootAt != 0L && now - lastNavigationRootAt >= 2500L &&
                !noNavigationCleared) {
                noNavigationCleared = true
                Monitor.activeNavPkg = null
                Monitor.roadName = null
                Monitor.currentSpeedKmh = null
                NavigationCommandManager.clearNavigation()
                lastSignature = ""
                Log.d("NavHUD", "Navigation source disappeared; stale HUD data cleared, scanner remains active")
            } else if (backgroundNavigationApp) {
                // Keep the last Balad/Neshan maneuver while the app remains in the background.
                // Notification updates can still refresh the maneuver without a visible window.
                noNavigationCleared = false
            }
        }

    }

    private fun activateNavigationMonitoring(packageName: String) {
        if (Monitor.manuallyStopped) return
        if (!Monitor.active) {
            Monitor.active = true
            Monitor.destinationHandled = false
            NavigationCommandManager.start()
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(Intent(this, com.navhud.MonitorService::class.java))
                } else {
                    startService(Intent(this, com.navhud.MonitorService::class.java))
                }
            } catch (e: Exception) {
                Log.e("NavHUD", "Could not start monitor notification", e)
            }
            Log.d("NavHUD", "Navigation detected; monitoring activated for " + packageName)
        }
        Monitor.navigationMode = true
        Prefs.navigationMode = true
        ensureNavigationOverlay()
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
        val isGoogleMaps = packageName == "com.google.android.apps.maps"
        val roots = ArrayList<AccessibilityNodeInfo>()

        if (isGoogleMaps) {
            // Keep the existing Google Maps extraction path unchanged.
            if (event != null) addEventText(event, lines)
            if (event != null) findEventRoot(event, packageName)?.let { roots.add(it) }
            roots.addAll(additionalRoots)

            if (event != null) {
                try {
                    val activeRoot = rootInActiveWindow
                    if (activeRoot != null && activeRoot.packageName?.toString() == packageName) {
                        roots.add(activeRoot)
                    }
                } catch (e: Exception) {
                    Log.d("NavHUD", "Active window scan failed: " + e.message)
                }

                try {
                    for (window in windows) {
                        val root = try { window.root } catch (_: Exception) { null }
                        val rootPackage = root?.packageName?.toString()
                        if (root != null && rootPackage == packageName) roots.add(root)
                    }
                } catch (e: Exception) {
                    Log.d("NavHUD", "Window scan failed: " + e.message)
                }
            }
        } else {
            // For Balad and Neshan, never parse event history or background activity roots.
            // Read only the currently visible navigation window and visible roots supplied by polling.
            try {
                val activeRoot = rootInActiveWindow
                if (activeRoot != null && activeRoot.packageName?.toString() == packageName) {
                    roots.add(activeRoot)
                }
            } catch (e: Exception) {
                Log.d("NavHUD", "Active navigation window scan failed: " + e.message)
            }
            roots.addAll(additionalRoots)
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

        val parsed = if (packageName == "com.google.android.apps.maps") {
            TextAnalyzer.analyze(uniqueLines)
        } else {
            TextAnalyzer.analyzeForOtherApps(uniqueLines)
        }
        parsed?.roadName?.takeIf { it.isNotBlank() }?.let { Monitor.roadName = it }
        if (parsed == null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastNoTextLog > 3000L) {
                lastNoTextLog = now
                Log.d("NavHUD", "Navigation scan from " + packageName +
                    ", readable strings=" + uniqueLines.size)
            }
            return
        }

        if (parsed.status == NavStatus.ENDED) {
            Log.d("NavHUD", "Destination reached from " + packageName)
            Monitor.onDestinationReached(this)
            return
        }
        if (parsed.status == NavStatus.APP_CLOSED) {
            if (packageName.contains("balad", ignoreCase = true) ||
                packageName.contains("neshan", ignoreCase = true) ||
                packageName.contains("rajman", ignoreCase = true)) {
                // Balad and Neshan may move their navigation UI to the background.
                // Do not interpret that transition as an explicit navigation stop.
                Log.d("NavHUD", "Background navigation state retained for " + packageName)
            } else {
                Log.d("NavHUD", "Navigation stopped in " + packageName + "; clearing the current maneuver")
                NavigationCommandManager.clearNavigation()
                Monitor.roadName = null
                lastSignature = ""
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
        if (signature == lastSignature && now - lastSubmit < 300L) return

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
        removeNavigationOverlay()
        Monitor.accessibilityConnected = false
        super.onDestroy()
    }
}
