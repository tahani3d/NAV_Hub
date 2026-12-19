package com.navhud

import android.content.Context
import android.content.SharedPreferences

/** All settings persist locally in SharedPreferences. */
object Prefs {
    private lateinit var sp: SharedPreferences
    fun init(ctx: Context) { sp = ctx.applicationContext.getSharedPreferences("navhud", Context.MODE_PRIVATE) }

    var mirror: Boolean get() = sp.getBoolean("mirror", false); set(v) = sp.edit().putBoolean("mirror", v).apply()
    var colorIndex: Int get() = sp.getInt("color", 0).coerceIn(0, HudColors.ALL.lastIndex); set(v) = sp.edit().putInt("color", v).apply()
    var showDistance: Boolean get() = sp.getBoolean("showDistance", false); set(v) = sp.edit().putBoolean("showDistance", v).apply()
    var showSpeed: Boolean get() = sp.getBoolean("showSpeed", false); set(v) = sp.edit().putBoolean("showSpeed", v).apply()
    var showExit: Boolean get() = sp.getBoolean("showExit", false); set(v) = sp.edit().putBoolean("showExit", v).apply()
    var autoRotate: Boolean get() = sp.getBoolean("autoRotate", true); set(v) = sp.edit().putBoolean("autoRotate", v).apply()
    var ocrEnabled: Boolean get() = sp.getBoolean("ocr", true); set(v) = sp.edit().putBoolean("ocr", v).apply()
    var voiceEnabled: Boolean get() = sp.getBoolean("voice", true); set(v) = sp.edit().putBoolean("voice", v).apply()
    /** "auto" = device language, otherwise a BCP-47 tag such as fa-IR. */
    var voiceLang: String get() = sp.getString("voiceLang", "auto") ?: "auto"; set(v) = sp.edit().putString("voiceLang", v).apply()
    var appLang: String get() = sp.getString("appLang", "fa") ?: "fa"; set(v) = sp.edit().putString("appLang", v).apply()

    fun reset() { val lang = appLang; sp.edit().clear().apply(); appLang = lang }
}

object HudColors {
    /** Fluorescent colors chosen for maximum contrast on pure black. First entry is the default (fluorescent green). */
    val ALL: List<Int> = listOf(
        0xFF39FF14.toInt(), // green
        0xFF2E9BFF.toInt(), // blue
        0xFF00FFFF.toInt(), // cyan
        0xFFF7FF00.toInt(), // yellow
        0xFFFF5F1F.toInt(), // orange
        0xFFFF073A.toInt(), // red
        0xFFFF10F0.toInt(), // pink
        0xFFBC13FE.toInt(), // purple
        0xFFFFFFFF.toInt()  // white
    )
}
