package com.navhud.sources

import android.view.accessibility.AccessibilityNodeInfo

object KnownNavApps {

    val PACKAGES = setOf(
        "com.google.android.apps.maps",
        "ir.balad",
        "com.baladmaps",
        "org.rajman.neshan.traffic.tehran",
        "org.rajman.neshan.traffic.tehran.navigator",
        "com.here.app.maps",
        "net.osmand",
        "net.osmand.plus",
        "app.organicmaps",
        "com.mapswithme.maps.pro",
        "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps",
        "com.sygic.aura",
        "com.tomtom.gplay.navapp",
        "cz.seznam.mapy",
        "com.mapfactor.navigator",
        "com.navmii.android.regular.navmii",
        "net.osmand.dev"
    )

    fun isExcluded(pkg: String?): Boolean {
        return pkg == null ||
            pkg == "com.waze" ||
            pkg == "com.navhud"
    }

    fun isNav(pkg: String?): Boolean {
        if (isExcluded(pkg)) return false
        val value = pkg!!.toLowerCase(java.util.Locale.ROOT)
        return PACKAGES.contains(value) ||
            value.contains("balad") ||
            value.contains("neshan") ||
            value.contains("rajman")
    }
}

object AdapterRegistry {

    private val adapters =
        HashMap<String, (AccessibilityNodeInfo) -> List<String>>()

    fun register(
        pkg: String,
        fn: (AccessibilityNodeInfo) -> List<String>
    ) {
        adapters[pkg] = fn
    }

    fun extract(
        pkg: String,
        root: AccessibilityNodeInfo
    ): List<String> {
        val adapter = adapters[pkg]
        return if (adapter != null) adapter(root) else generic(root, pkg != "com.google.android.apps.maps", pkg != "com.google.android.apps.maps")
    }

    private val metadataSplitter = Regex("[^a-z0-9]+")
    private val leftDirectionTokens = setOf("left")
    private val rightDirectionTokens = setOf("right")
    private val straightDirectionTokens = setOf("straight", "forward", "ahead")

    private fun addDirectionalMetadata(
        value: CharSequence?,
        output: MutableList<String>
    ) {
        val raw = value?.toString()?.toLowerCase(java.util.Locale.ROOT) ?: return
        val tokens = raw.split(metadataSplitter).filter { it.isNotEmpty() }
        val compact = tokens.joinToString("")
        when {
            tokens.any { it in leftDirectionTokens } ||
                compact.contains("arrowleft") || compact.contains("leftarrow") || compact.contains("turnleft") ||
                compact.contains("maneuverleft") || compact.contains("leftturn") ->
                output.add("←")
            tokens.any { it in rightDirectionTokens } ||
                compact.contains("arrowright") || compact.contains("rightarrow") || compact.contains("turnright") ||
                compact.contains("maneuverright") || compact.contains("rightturn") ->
                output.add("→")
            tokens.any { it in straightDirectionTokens } ||
                compact.contains("arrowup") || compact.contains("turnstraight") ->
                output.add("↑")
            compact.contains("uturn") || compact.contains("u_turn") ->
                output.add("u-turn")
            compact.contains("roundabout") || compact.contains("rotary") ->
                output.add("roundabout")
        }
    }

    fun generic(
        root: AccessibilityNodeInfo,
        includeDirectionalMetadata: Boolean = true,
        visibleOnly: Boolean = false
    ): List<String> {
        val output = ArrayList<String>()
        val budget = intArrayOf(0)

        fun add(value: CharSequence?) {
            val text = value?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.length < 300) {
                output.add(text)
            }
        }

        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 45 || budget[0] >= 1800) return
            budget[0]++

            try {
                if (visibleOnly) {
                    val bounds = android.graphics.Rect()
                    node.getBoundsInScreen(bounds)
                    if (!node.isVisibleToUser || bounds.isEmpty) return
                }

                // Read visible labels and resource identifiers only; class names are implementation details.
                add(node.text)
                add(node.contentDescription)
                if (includeDirectionalMetadata) {
                    addDirectionalMetadata(node.viewIdResourceName, output)
                }

                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    add(node.hintText)
                    add(node.tooltipText)
                }
                if (android.os.Build.VERSION.SDK_INT >= 28) add(node.paneTitle)
                if (android.os.Build.VERSION.SDK_INT >= 30) add(node.stateDescription)

                for (i in 0 until node.childCount) {
                    if (budget[0] >= 1800) break
                    val child = try { node.getChild(i) } catch (_: Exception) { null }
                    walk(child, depth + 1)
                }
            } catch (_: Exception) {
            }
        }

        walk(root, 0)
        return output.distinct()
    }
}
