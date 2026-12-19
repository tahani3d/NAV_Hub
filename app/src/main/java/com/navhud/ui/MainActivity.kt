
package com.navhud.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.navhud.*
import com.navhud.engine.NavigationCommandManager
import com.navhud.sources.ScreenCaptureService

class MainActivity : AppCompatActivity() {

    private lateinit var statusView: TextView
    private var projCode = 0
    private var projData: Intent? = null

    private val permLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            proceed(1)
        }

    private val projLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { res ->

            if (res.resultCode == RESULT_OK && res.data != null) {
                projCode = res.resultCode
                projData = res.data
            } else {
                projData = null
            }

            launchAll()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(0, dp(24), 0, dp(12))
        }

        statusView = label(
            "",
            16f,
            0xFFAAAAAA.toInt()
        ).apply {
            gravity = Gravity.CENTER
        }

        root.addView(
            statusView,
            LinearLayout.LayoutParams(-1, -2)
        )

        root.addView(
            bigButton(
                getString(R.string.start_hud),
                HudColors.ALL[0]
            ) {
                startHudFlow()
            }
        )

        root.addView(
            bigButton(
                getString(R.string.stop_hud),
                HudColors.ALL[5]
            ) {
                Monitor.stopAll(this)
                refresh()
            }
        )

        root.addView(
            bigButton(
                getString(R.string.settings),
                0xFFDDDDDD.toInt()
            ) {
                startActivity(
                    Intent(this, SettingsActivity::class.java)
                )
            }.apply {
                (layoutParams as LinearLayout.LayoutParams).weight = 0.6f
                textSize = 20f
            }
        )

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        statusView.text = getString(
            if (Monitor.active) {
                R.string.status_running
            } else {
                R.string.status_stopped
            }
        )
    }

    private fun missing(): List<String> {
        val m = ArrayList<String>()

        if (!Perms.accessibilityEnabled(this)) {
            m += getString(R.string.src_accessibility) +
                    ": " + getString(R.string.disabled)
        }

        if (!Perms.listenerEnabled(this)) {
            m += getString(R.string.src_notification) +
                    ": " + getString(R.string.disabled)
        }

        if (Prefs.voiceEnabled && !Perms.micGranted(this)) {
            m += getString(R.string.st_mic) +
                    ": " + getString(R.string.not_granted)
        }

        return m
    }

    private fun startHudFlow() {

        if (Perms.readySources(this) == 0) {

            AlertDialog.Builder(this)
                .setTitle(R.string.no_source_title)
                .setMessage(R.string.no_source_body)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(
                        Intent(this, SettingsActivity::class.java)
                    )
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()

            return
        }

        val m = missing()

        if (m.isEmpty()) {
            proceed(0)
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.missing_title)
            .setMessage(
                getString(
                    R.string.missing_body,
                    m.joinToString("\n") { "• $it" }
                )
            )
            .setPositiveButton(R.string.start_anyway) { _, _ ->
                proceed(0)
            }
            .setNegativeButton(R.string.open_settings) { _, _ ->
                startActivity(
                    Intent(this, SettingsActivity::class.java)
                )
            }
            .show()
    }

    private fun proceed(stage: Int) {

        when (stage) {

            0 -> {

                val need = ArrayList<String>()

                if (
                    Build.VERSION.SDK_INT >= 33 &&
                    !Perms.postNotifGranted(this)
                ) {
                    need += Manifest.permission.POST_NOTIFICATIONS
                }

                if (
                    Prefs.voiceEnabled &&
                    !Perms.micGranted(this)
                ) {
                    need += Manifest.permission.RECORD_AUDIO
                }

                if (need.isEmpty()) {
                    proceed(1)
                } else {
                    permLauncher.launch(need.toTypedArray())
                }
            }

            1 -> {

                if (Prefs.ocrEnabled) {

                    val mpm =
                        getSystemService(
                            Context.MEDIA_PROJECTION_SERVICE
                        ) as MediaProjectionManager

                    projLauncher.launch(
                        mpm.createScreenCaptureIntent()
                    )

                } else {

                    projData = null
                    launchAll()
                }
            }
        }
    }

    private fun launchAll() {

        Monitor.active = true

        NavigationCommandManager.start()

        ContextCompat.startForegroundService(
            this,
            Intent(this, MonitorService::class.java)
        )

        projData?.let {

            ContextCompat.startForegroundService(
                this,
                Intent(this, ScreenCaptureService::class.java)
                    .putExtra("code", projCode)
                    .putExtra("data", it)
            )
        }

        projData = null

        startActivity(
            Intent(this, HudActivity::class.java)
        )
    }
}
