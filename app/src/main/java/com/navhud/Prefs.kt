
package com.navhud_v2

import android.content.Context
import android.content.SharedPreferences

object Prefs {

    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences(
            "navhud",
            Context.MODE_PRIVATE
        )
    }

    var mirror: Boolean
        get() = sp.getBoolean("mirror", true)
        set(v) {
            sp.edit().putBoolean("mirror", v).apply()
        }

    var colorIndex: Int
        get() = sp.getInt("color", 0).coerceIn(0, HudColors.ALL.lastIndex)
        set(v) {
            sp.edit().putInt("color", v).apply()
        }

    var showDistance: Boolean
        get() = sp.getBoolean("showDistance", true)
        set(v) {
            sp.edit().putBoolean("showDistance", v).apply()
        }

    var showSpeed: Boolean
        get() = sp.getBoolean("showSpeed", true)
        set(v) {
            sp.edit().putBoolean("showSpeed", v).apply()
        }

    var showExit: Boolean
        get() = sp.getBoolean("showExit", true)
        set(v) {
            sp.edit().putBoolean("showExit", v).apply()
        }

    var autoRotate: Boolean
        get() = sp.getBoolean("autoRotate", true)
        set(v) {
            sp.edit().putBoolean("autoRotate", v).apply()
        }

    var ocrEnabled: Boolean
        get() = sp.getBoolean("ocr", false)
        set(v) {
            sp.edit().putBoolean("ocr", v).apply()
        }

    var voiceEnabled: Boolean
        get() = sp.getBoolean("voice", true)
        set(v) {
            sp.edit().putBoolean("voice", v).apply()
        }

    var voiceLang: String
        get() = sp.getString("voiceLang", "auto") ?: "auto"
        set(v) {
            sp.edit().putString("voiceLang", v).apply()
        }

    var appLang: String
        get() = sp.getString("appLang", "fa") ?: "fa"
        set(v) {
            sp.edit().putString("appLang", v).apply()
        }

    fun reset() {
        sp.edit().clear().apply()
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
