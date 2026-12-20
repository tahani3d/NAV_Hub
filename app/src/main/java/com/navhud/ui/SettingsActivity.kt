package com.navhud.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.os.LocaleListCompat
import com.navhud.*
import com.navhud.engine.SourceType

class SettingsActivity : AppCompatActivity() {
    private val refreshers = ArrayList<() -> Unit>()
    private lateinit var box: LinearLayout

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshAll() }

    private val voiceTags = listOf("auto", "fa-IR", "en-US", "ar-SA", "tr-TR", "ru-RU", "az-AZ")
    private val voiceNames = listOf("", "فارسی", "English", "العربية", "Türkçe", "Русский", "Azərbaycanca")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.BLACK) }
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        scroll.addView(box)
        setContentView(scroll)
        build()
    }

    override fun onResume() { super.onResume(); refreshAll() }
    private fun refreshAll() = refreshers.forEach { it() }

    private fun switchRow(text: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val s = SwitchCompat(this).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = 16f; isChecked = get()
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, v -> set(v) }
        }
        box.addView(s, LinearLayout.LayoutParams(-1, -2))
    }

    /** A status row: title, colored status text, optional action button. */
    private fun statusRow(title: String, status: () -> Pair<String, Boolean?>, actionText: String? = null, action: (() -> Unit)? = null) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val st = label("", 13f)
        col.addView(label(title, 16f)); col.addView(st)
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (actionText != null && action != null) row.addView(Button(this).apply { text = actionText; setOnClickListener { action() } })
        box.addView(row, LinearLayout.LayoutParams(-1, -2))
        refreshers.add {
            val (t, ok) = status()
            st.text = t
            st.setTextColor(when (ok) { true -> 0xFF39FF14.toInt(); false -> 0xFFFF5555.toInt(); null -> 0xFFAAAAAA.toInt() })
        }
    }

    private fun open(action: String) = startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun sliderRow(title: String, min: Int, max: Int, initial: Int, changed: (Int) -> Unit) {
        box.addView(label(title, 15f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val value = label(initial.toString(), 14f)
        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val v = progress + min
                    value.text = v.toString()
                    if (fromUser) changed(v)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        row.addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(value, LinearLayout.LayoutParams(dp(42), -2))
        box.addView(row)
    }

    private fun build() {
        // ---- display ----
        box.addView(header(getString(R.string.sec_display)))

        box.addView(label(getString(R.string.s_color), 16f))
        val colors = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val hs = HorizontalScrollView(this).apply { addView(colors) }
        fun drawSwatches() {
            colors.removeAllViews()
            HudColors.ALL.forEachIndexed { i, c -> colors.addView(swatch(c, i == Prefs.colorIndex) { Prefs.colorIndex = i; drawSwatches() }) }
        }
        drawSwatches(); refreshers.add { drawSwatches() }
        box.addView(hs)

        switchRow(getString(R.string.s_distance), { Prefs.showDistance }) { Prefs.showDistance = it }
        switchRow(getString(R.string.s_speed), { Prefs.showSpeed }) {
            Prefs.showSpeed = it
            if (it && !Perms.locationGranted(this)) permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        switchRow(getString(R.string.s_exit), { Prefs.showExit }) { Prefs.showExit = it }
        switchRow(getString(R.string.s_rotate), { Prefs.autoRotate }) { Prefs.autoRotate = it }

        box.addView(label(getString(R.string.s_language), 16f).apply { setPadding(0, dp(12), 0, 0) })
        box.addView(spinner(listOf("فارسی", "English"), if (Prefs.appLang == "fa") 0 else 1) {
            Prefs.appLang = if (it == 0) "fa" else "en"
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(Prefs.appLang))
        })

        // ---- sources ----
        box.addView(header(getString(R.string.sec_sources)))
        switchRow(getString(R.string.s_ocr), { Prefs.ocrEnabled }) { Prefs.ocrEnabled = it }
        switchRow(getString(R.string.s_voice), { Prefs.voiceEnabled }) {
            Prefs.voiceEnabled = it
            if (it && !Perms.micGranted(this)) permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        box.addView(label(getString(R.string.s_voice_lang), 16f).apply { setPadding(0, dp(8), 0, 0) })
        val names = voiceNames.toMutableList().also { it[0] = getString(R.string.voice_auto) }
        box.addView(spinner(names, voiceTags.indexOf(Prefs.voiceLang).coerceAtLeast(0)) { Prefs.voiceLang = voiceTags[it] })

        fun last(s: SourceType): String {
            val t = Monitor.lastSeen[s] ?: return getString(R.string.src_never)
            return getString(R.string.src_last, ((System.currentTimeMillis() - t) / 1000).toInt())
        }
        fun ready(b: Boolean) = getString(if (b) R.string.src_ready else R.string.src_not_ready)
        statusRow(getString(R.string.src_accessibility), { ready(Perms.accessibilityEnabled(this)) + " · " + last(SourceType.ACCESSIBILITY) to Perms.accessibilityEnabled(this) })
        statusRow(getString(R.string.src_notification), { ready(Perms.listenerEnabled(this)) + " · " + last(SourceType.NOTIFICATION) to Perms.listenerEnabled(this) })
        statusRow(getString(R.string.src_ocr), { ready(Monitor.ocrRunning) + " · " + last(SourceType.OCR) to Monitor.ocrRunning })
        statusRow(getString(R.string.src_voice), {
            val ok = Monitor.voiceRunning
            (ready(ok) + " · " + last(SourceType.VOICE) + (if (Monitor.voiceNote.isNotEmpty()) "\n" + Monitor.voiceNote else "")) to ok
        })

        // ---- permissions / status ----
        box.addView(header(getString(R.string.sec_status)))
        statusRow(getString(R.string.st_accessibility), {
            getString(if (Perms.accessibilityEnabled(this)) R.string.enabled else R.string.disabled) to Perms.accessibilityEnabled(this)
        }, "فعال‌سازی دسترس‌پذیری") {
            open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }

        statusRow(getString(R.string.st_notification), {
            getString(if (Perms.listenerEnabled(this)) R.string.enabled else R.string.disabled) to Perms.listenerEnabled(this)
        }, "فعال‌سازی اعلان‌ها") {
            open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }

        statusRow(getString(R.string.st_capture), { getString(R.string.capture_note) to null })
        statusRow(getString(R.string.st_mic), {
            getString(if (Perms.micGranted(this)) R.string.granted else R.string.not_granted) to Perms.micGranted(this)
        }, "درخواست مجوز") {
            if (!Perms.micGranted(this)) permLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }

        statusRow(getString(R.string.st_postnotif), {
            getString(if (Perms.postNotifGranted(this)) R.string.granted else R.string.not_granted) to Perms.postNotifGranted(this)
        }, "درخواست مجوز") {
            if (Build.VERSION.SDK_INT >= 33 && !Perms.postNotifGranted(this)) {
                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        statusRow(getString(R.string.st_location), {
            getString(if (Perms.locationGranted(this)) R.string.granted else R.string.not_granted) to Perms.locationGranted(this)
        }, "درخواست مجوز") {
            if (!Perms.locationGranted(this)) permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        statusRow(getString(R.string.st_brightness), { getString(R.string.brightness_note) to true })
        statusRow(getString(R.string.st_service), {
            getString(if (Monitor.active) R.string.running else R.string.stopped) to Monitor.active
        })
        statusRow(getString(R.string.st_battery), {
            val ok = Perms.batteryUnrestricted(this)
            getString(if (ok) R.string.unrestricted else R.string.optimized) to ok
        }, "تنظیم مصرف باتری") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + packageName)))
            } catch (_: Exception) {
                open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            }
        }

        statusRow(getString(R.string.st_restricted), { getString(R.string.restricted_note) to null })

        // ---- HUD display tuning ----
        box.addView(header("تنظیم تصویر HUD"))
        sliderRow("روشنایی صفحه", 20, 100, Prefs.hudBrightness) { Prefs.hudBrightness = it }
        sliderRow("کنتراست نمایش", 50, 150, Prefs.hudContrast) { Prefs.hudContrast = it }

        // ---- actions ----
        box.addView(Button(this).apply {
            text = getString(R.string.s_reset)
            setOnClickListener {
                Prefs.reset()
                Toast.makeText(context, R.string.s_reset_done, Toast.LENGTH_SHORT).show()
                recreate()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
    }
}
