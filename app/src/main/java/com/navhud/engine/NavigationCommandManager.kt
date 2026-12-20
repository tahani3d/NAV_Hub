package com.navhud.engine

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.navhud.Monitor
import java.util.concurrent.CopyOnWriteArrayList

/** Local, in-memory diagnostic log (no audio, no conversations, no screenshots are ever logged). */
object DiagLog {
    private val lines = ArrayDeque<String>()
    @Synchronized fun add(msg: String) {
        Log.d("NavHUD", msg)
        lines.addLast("${java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())} $msg")
        while (lines.size > 200) lines.removeFirst()
    }
    @Synchronized fun tail(n: Int): List<String> = lines.toList().takeLast(n)
}

/**
 * Central manager: every source sends [NavResult]s here. It owns the [NavigationEngine],
 * ticks it every 50 ms (expiry/hold timers only; accepted commands are published immediately),
 * and notifies HUD listeners on the main thread.
 */
object NavigationCommandManager {
    val engine = NavigationEngine()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(HudFrame) -> Unit>()
    private var lastPublished = HudFrame.BLANK
    @Volatile private var running = false
    @Volatile private var tickerOn = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!running && listeners.isEmpty()) { tickerOn = false; return }
            if (engine.tick()) publish()
            main.postDelayed(this, 50)
        }
    }

    private fun ensureTicker() {
        if (!tickerOn) { tickerOn = true; main.post(ticker) }
    }

    fun start() {
        if (!running) {
            engine.reset()
            running = true
        }
        ensureTicker()
        publish()
    }
    fun stop() { running = false; engine.reset(); publish() }

    @Synchronized
    fun clearNavigation() {
        engine.reset()
        publish()
    }

    fun addListener(l: (HudFrame) -> Unit) {
        listeners.add(l); ensureTicker()
        val f = engine.frame()
        main.post { l(f) }
    }
    fun removeListener(l: (HudFrame) -> Unit) { listeners.remove(l) }

    fun submit(r: NavResult): Decision {
        val d = engine.submit(r)
        if (!r.heartbeat) {
            Monitor.lastSeen[r.source] = System.currentTimeMillis()
            DiagLog.add("${r.source} ${r.command ?: r.status} d=${r.distanceM} c=${"%.2f".format(r.confidence)} -> $d")
        } else {
            Monitor.lastSeen[r.source] = System.currentTimeMillis()
        }
        if (d == Decision.ACCEPTED || d == Decision.STATUS_APPLIED) publish()
        return d
    }

    private fun publish() {
        val f = engine.frame()
        main.post {
            if (f != lastPublished) {
                lastPublished = f
                listeners.forEach { it(f) }
            }
        }
    }
}
