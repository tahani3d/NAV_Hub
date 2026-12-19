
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
        Monitor.accessibilityConnected = true
        Log.d("NavHUD", "Accessibility connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Monitor.accessibilityConnected = false
        Monitor.activeNavPkg = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {

        if (!Monitor.active || event == null) return

        val packageName = event.packageName?.toString() ?: return

        if (packageName == applicationContext.packageName) return

        val eventType = event.eventType

        if (
            eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
        ) {
            return
        }

        val now = SystemClock.uptimeMillis()

        if (now - lastScan < 80) return

        lastScan = now

        scanActiveWindow(packageName)
    }

    private fun scanActiveWindow(packageName: String) {

        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return

        try {

            val actualPackage = root.packageName?.toString()

            if (actualPackage != packageName) return

            val lines = ArrayList<String>()

            collectText(root, lines, 0, intArrayOf(0))

            if (lines.isEmpty()) return

            val parsed = TextAnalyzer.analyze(lines) ?: return

            val signature = listOf(
                parsed.command?.name ?: "",
                parsed.status?.name ?: "",
                parsed.distanceM?.toString() ?: "",
                parsed.roundDir?.name ?: "",
                parsed.exitNumber?.toString() ?: ""
            ).joinToString("|")

            val now = System.currentTimeMillis()

            if (signature == lastSignature && now - lastSubmit < 500) {
                return
            }

            lastSignature = signature
            lastSubmit = now

            Monitor.activeNavPkg = packageName

            Log.d(
                "NavHUD",
                "Accessibility command: " + signature +
                    " package=" + packageName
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
                    exitNumber = parsed.exitNumber
                )
            )

        } catch (e: Exception) {
            Log.e("NavHUD", "Accessibility scan failed", e)
        }
    }

    private fun collectText(
        node: AccessibilityNodeInfo?,
        output: MutableList<String>,
        depth: Int,
        budget: IntArray
    ) {

        if (node == null) return
        if (depth > 35 || budget[0] >= 800) return

        budget[0]++

        try {

            if (node.isVisibleToUser) {

                val text = node.text?.toString()?.trim()

                if (!text.isNullOrEmpty() && text.length < 250) {
                    output.add(text)
                }

                val description = node.contentDescription?.toString()?.trim()

                if (!description.isNullOrEmpty() && description.length < 250) {
                    output.add(description)
                }
            }

            val count = node.childCount

            for (i in 0 until count) {

                if (budget[0] >= 800) break

                val child = try {
                    node.getChild(i)
                } catch (e: Exception) {
                    null
                }

                collectText(child, output, depth + 1, budget)
            }

        } catch (e: Exception) {
            Log.e("NavHUD", "Node scan error", e)
        }
    }
}
