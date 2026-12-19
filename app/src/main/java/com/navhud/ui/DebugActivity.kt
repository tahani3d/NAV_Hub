package com.navhud.ui

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.navhud.HudColors
import com.navhud.Prefs
import com.navhud.engine.*

/**
 * Debug / simulator screen (separate from the real HUD). Sends synthetic results through the same
 * NavigationCommandManager the real sources use, so the whole engine can be tested without a navigation app.
 */
class DebugActivity : AppCompatActivity() {
    private lateinit var hud: HudView
    private lateinit var log: TextView
    private val h = Handler(Looper.getMainLooper())
    private val listener: (HudFrame) -> Unit = { hud.frame = it }
    private var cmdIdx = 1; private var dirIdx = 0; private var srcIdx = 4
    private lateinit var distEdit: EditText
    private lateinit var exitEdit: EditText

    private val logTick = object : Runnable {
        override fun run() { log.text = DiagLog.tail(14).joinToString("\n"); h.postDelayed(this, 700) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        hud = HudView(this)
        root.addView(hud, LinearLayout.LayoutParams(-1, 0, 1f))
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1.2f))
        setContentView(root)

        box.addView(spinner(Command.values().map { it.name }, cmdIdx) { cmdIdx = it })
        box.addView(spinner(RoundDir.values().map { "roundabout exit: " + it.name }, dirIdx) { dirIdx = it })
        box.addView(spinner(SourceType.values().map { "source: " + it.name }, srcIdx) { srcIdx = it })
        distEdit = EditText(this).apply { hint = "distance (m), empty = unknown"; inputType = 2; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        exitEdit = EditText(this).apply { hint = "exit number, empty = unknown"; inputType = 2; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        box.addView(distEdit); box.addView(exitEdit)

        fun btn(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        btn("Send command") { send(Command.values()[cmdIdx], distEdit.text.toString().toIntOrNull()) }
        btn("Scenario: LEFT 200 → 120 → 40 → next STRAIGHT 600") {
            send(Command.LEFT, 200); later(900) { send(Command.LEFT, 120) }; later(1800) { send(Command.LEFT, 40) }
            later(3500) { send(Command.STRAIGHT, 600) }
        }
        btn("Scenario: next maneuver within 50 m (switch immediately)") {
            send(Command.LEFT, 40); later(1500) { send(Command.RIGHT, 30) }
        }
        btn("Scenario: conflict ACCESSIBILITY LEFT vs VOICE RIGHT") {
            send(Command.LEFT, 150, SourceType.ACCESSIBILITY); later(150) { send(Command.RIGHT, null, SourceType.VOICE) }
        }
        btn("Scenario: stale notification (30 s old)") {
            NavigationCommandManager.submit(NavResult(Command.RIGHT, null, 80, SourceType.NOTIFICATION, "debug",
                System.currentTimeMillis() - 30_000, 0.9f))
        }
        for (s in listOf(NavStatus.ENDED, NavStatus.GPS_LOST, NavStatus.NO_INSTRUCTION, NavStatus.APP_CLOSED)) {
            btn("Status: $s") {
                NavigationCommandManager.submit(NavResult(null, s, null, SourceType.values()[srcIdx], "debug", System.currentTimeMillis(), 0.95f))
            }
        }
        btn("Reset engine") { NavigationCommandManager.engine.reset() }
        log = TextView(this).apply { setTextColor(0xFF39FF14.toInt()); textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE }
        box.addView(log)
    }

    private fun later(ms: Long, f: () -> Unit) { h.postDelayed(f, ms) }

    private fun send(c: Command, dist: Int?, src: SourceType = SourceType.values()[srcIdx]) {
        NavigationCommandManager.submit(
            NavResult(c, null, dist, src, "debug", System.currentTimeMillis(), 0.95f,
                roundDir = RoundDir.values()[dirIdx], exitNumber = exitEdit.text.toString().toIntOrNull())
        )
    }

    override fun onResume() {
        super.onResume()
        hud.arrowColor = HudColors.ALL[Prefs.colorIndex]; hud.mirror = Prefs.mirror
        hud.showDistance = Prefs.showDistance; hud.showExit = Prefs.showExit
        NavigationCommandManager.addListener(listener)
        h.post(logTick)
    }

    override fun onPause() {
        NavigationCommandManager.removeListener(listener); h.removeCallbacksAndMessages(null); super.onPause()
    }
}
