
package com.navhud.sources

import android.view.accessibility.AccessibilityNodeInfo

object KnownNavApps {

    val PACKAGES = setOf(
        "com.google.android.apps.maps",
        "ir.balad",
        "org.rajman.neshan.traffic.tehran",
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
        return !isExcluded(pkg)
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

        return if (adapter != null) {
            adapter(root)
        } else {
            generic(root)
        }
    }

    fun generic(
        root: AccessibilityNodeInfo
    ): List<String> {

        val output = ArrayList<String>()
        val budget = intArrayOf(0)

        fun walk(
            node: AccessibilityNodeInfo?,
            depth: Int
        ) {

            if (node == null) return
            if (depth > 35) return
            if (budget[0] >= 800) return

            budget[0]++

            try {

                if (node.isVisibleToUser) {

                    val text = node.text?.toString()?.trim()

                    if (!text.isNullOrEmpty() && text.length < 250) {
                        output.add(text)
                    }

                    val description =
                        node.contentDescription?.toString()?.trim()

                    if (
                        !description.isNullOrEmpty() &&
                        description.length < 250
                    ) {
                        output.add(description)
                    }
                }

                for (i in 0 until node.childCount) {

                    if (budget[0] >= 800) break

                    val child = try {
                        node.getChild(i)
                    } catch (e: Exception) {
                        null
                    }

                    walk(child, depth + 1)
                }

            } catch (e: Exception) {
            }
        }

        walk(root, 0)

        return output.distinct()
    }
}
