package com.navhud.sources

import android.view.accessibility.AccessibilityNodeInfo

/** Packages treated as navigation apps. Extend this set or register an adapter for app-specific extraction. */
object KnownNavApps {
    val PACKAGES = setOf(
        "com.google.android.apps.maps", "com.waze", "ir.balad", "org.rajman.neshan.traffic.tehran",
        "com.here.app.maps", "net.osmand", "net.osmand.plus", "app.organicmaps", "com.mapswithme.maps.pro",
        "ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "com.sygic.aura", "com.tomtom.gplay.navapp",
        "cz.seznam.mapy", "com.mapfactor.navigator", "com.navmii.android.regular.navmii", "net.osmand.dev"
    )
    fun isNav(pkg: String?) = pkg != null && pkg in PACKAGES
}

/** Configurable extraction adapters with a generic fallback. */
object AdapterRegistry {
    private val adapters = HashMap<String, (AccessibilityNodeInfo) -> List<String>>()

    fun register(pkg: String, fn: (AccessibilityNodeInfo) -> List<String>) { adapters[pkg] = fn }

    fun extract(pkg: String, root: AccessibilityNodeInfo): List<String> =
        (adapters[pkg] ?: ::generic)(root)

    /** Depth/size-limited walk collecting visible text and content descriptions. */
    fun generic(root: AccessibilityNodeInfo): List<String> {
        val out = ArrayList<String>()
        var budget = 500
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || budget <= 0 || depth > 30) return
            budget--
            if (n.isVisibleToUser) {
                n.text?.toString()?.trim()?.let { if (it.isNotEmpty() && it.length < 200) out.add(it) }
                n.contentDescription?.toString()?.trim()?.let { if (it.isNotEmpty() && it.length < 200) out.add(it) }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out
    }
}
