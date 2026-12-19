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
    private var navigationWasSeen = false
    private var noNavigationSince = 0L
    private val scanHandler = Handler(Looper.getMainLooper())
    private var overlayView: HudView? = null
    private var overlayListener: ((HudFrame) -> Unit)? = null
    private var windowManager: WindowManager? = null

    private val periodicScan = object : Runnable {
        override fun run() {
            if (Monitor.active) {
                ensureNavigationOverlay()
                scanVisibleNavigationWindows()
            } else {
                removeNavigationOverlay()
            }
            scanHandler.postDelayed(this, 400L)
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
        Log.d("NavHUD", "Accessibility service connected; one-second polling enabled")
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
        if (existing != null) {
            existing.navigationMode = true
            existing.mirror = Prefs.mirror
            existing.arrowColor = HudColors.ALL[Prefs.colorIndex]
            existing.showDistance = Prefs.showDistance
            existing.showSpeed = Prefs.showSpeed
            existing.showExit = Prefs.showExit
            return
        }

        try {
            val view = HudView(this).apply {
                navigationMode = true
                mirror = Prefs.mirror
                arrowColor = HudColors.ALL[Prefs.colorIndex]
                showDistance = Prefs.showDistance
                showSpeed = Prefs.showSpeed
                showExit = Prefs.showExit
                frame = NavigationCommandManager.engine.frame()
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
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
        if (!Monitor.active || event == null) return
        ensureNavigationOverlay()

        var packageName = event.packageName?.toString()
        if (packageName.isNullOrEmpty()) {
            packageName = try { event.source?.packageName?.toString() } catch (_: Exception) { null }
        }
        if (!KnownNavApps.isNav(packageName)) return

        val now = SystemClock.uptimeMillis()
        if (now - lastScan < 45L) return
        lastScan = now

        Monitor.activeNavPkg = packageName
        navigationWasSeen = true
        noNavigationSince = 0L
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
        var hasNavigationWindow = false
        var activePackage: String? = null
        try {
            activePackage = rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
        }

        for (root in roots) {
            val pkg = try { root.packageName?.toString() } catch (_: Exception) { null }
            if (!KnownNavApps.isNav(pkg) || pkg == null || !seen.add(pkg)) continue
            hasNavigationWindow = true
            navigationWasSeen = true
            noNavigationSince = 0L
            Monitor.activeNavPkg = pkg
            scanPackage(pkg, null, listOf(root))
        }

        if (Monitor.navigationMode && navigationWasSeen && !hasNavigationWindow &&
            !activePackage.isNullOrEmpty() && activePackage != packageName &&
            !KnownNavApps.isNav(activePackage)) {
            val now = SystemClock.uptimeMillis()
            if (noNavigationSince == 0L) noNavigationSince = now
            if (now - noNavigationSince >= 2500L) {
                Log.d("NavHUD", "Navigation app left foreground; stopping navigation hub")
                navigationWasSeen = false
                noNavigationSince = 0L
                Monitor.returnHomeAfterNavigationExit(this)
            }
        } else if (hasNavigationWindow || KnownNavApps.isNav(activePackage)) {
            noNavigationSince = 0L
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

        if (parsed.status == NavStatus.ENDED) {
            Log.d("NavHUD", "Destination reached from " + packageName)
            Monitor.onDestinationReached(this)
            return
        }
        if (parsed.status == NavStatus.APP_CLOSED) {
            Log.d("NavHUD", "Navigation was stopped from " + packageName)
            Monitor.returnHomeAfterNavigationExit(this)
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
