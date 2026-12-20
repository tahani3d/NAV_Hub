
package com.navhud

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences(
            "navhud",
            Context.MODE_PRIVATE
        )
        sp.edit()
            .putBoolean("showDistance", true)
            .putBoolean("showSpeed", true)
            .putBoolean("showExit", true)
            .putBoolean("ocr", true)
            .putBoolean("voice", true)
            .apply()
    }

    var hudBrightness: Int
        get() = sp.getInt("hudBrightness", 100).coerceIn(20, 100)
        set(value) { sp.edit().putInt("hudBrightness", value.coerceIn(20, 100)).apply() }

    var hudContrast: Int
        get() = sp.getInt("hudContrast", 100).coerceIn(50, 150)
        set(value) { sp.edit().putInt("hudContrast", value.coerceIn(50, 150)).apply() }

    var navigationMode: Boolean
        get() = sp.getBoolean("navigationMode", false)
        set(value) {
            sp.edit().putBoolean("navigationMode", value).apply()
        }

    var mirror: Boolean
        get() = sp.getBoolean("mirror", true)
        set(value) {
            sp.edit().putBoolean("mirror", value).apply()
        }

    var colorIndex: Int
        get() = sp.getInt("color", 0).coerceIn(0, HudColors.ALL.lastIndex)
        set(value) {
            sp.edit().putInt("color", value).apply()
        }

    var showDistance: Boolean
        get() = sp.getBoolean("showDistance", true)
        set(value) {
            sp.edit().putBoolean("showDistance", value).apply()
        }

    var showSpeed: Boolean
        get() = sp.getBoolean("showSpeed", true)
        set(value) {
            sp.edit().putBoolean("showSpeed", value).apply()
        }

    var showExit: Boolean
        get() = sp.getBoolean("showExit", true)
        set(value) {
            sp.edit().putBoolean("showExit", value).apply()
        }

    var autoRotate: Boolean
        get() = sp.getBoolean("autoRotate", true)
        set(value) {
            sp.edit().putBoolean("autoRotate", value).apply()
        }

    var ocrEnabled: Boolean
        get() = sp.getBoolean("ocr", true)
        set(value) {
            sp.edit().putBoolean("ocr", value).apply()
        }

    var voiceEnabled: Boolean
        get() = sp.getBoolean("voice", true)
        set(value) {
            sp.edit().putBoolean("voice", value).apply()
        }

    var voiceLang: String
        get() = sp.getString("voiceLang", "auto") ?: "auto"
        set(value) {
            sp.edit().putString("voiceLang", value).apply()
        }

    var appLang: String
        get() = sp.getString("appLang", "fa") ?: "fa"
        set(value) {
            sp.edit().putString("appLang", value).apply()
        }

    fun reset() {
        val lang = appLang
        sp.edit().clear().apply()
        appLang = lang
    }
}

object HudColors {

    val ALL: List<Int> = listOf(
        0xFF39FF14.toInt(),
        0xFF2E9BFF.toInt(),
        0xFF00FFFF.toInt(),
        0xFFF7FF00.toInt(),
        0xFFFF5F1F.toInt(),
        0xFFFF073A.toInt(),
        0xFFFF10F0.toInt(),
        0xFFBC13FE.toInt(),
        0xFFFFFFFF.toInt()
    )
}
