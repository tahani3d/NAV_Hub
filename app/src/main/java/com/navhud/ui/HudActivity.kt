
package com.navhud.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.Perms
import com.navhud.Prefs
import com.navhud.engine.HudFrame
import com.navhud.engine.NavigationCommandManager

class HudActivity : AppCompatActivity() {

    private lateinit var hud: HudView

    private val listener: (HudFrame) -> Unit = {
        hud.frame = it
    }

    private var lm: LocationManager? = null

    private val stopReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            finish()
        }
    }

    private val locListener = object : LocationListener {

        override fun onLocationChanged(l: Location) {
            hud.speedKmh = if (l.hasSpeed()) {
                Math.round(l.speed * 3.6f)
            } else {
                null
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(
            p: String?,
            s: Int,
            e: Bundle?
        ) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        hud = HudView(this)
        setContentView(hud)

        WindowCompat.setDecorFitsSystemWindows(window, false)

        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }


        requestedOrientation =
            if (Prefs.autoRotate) {
                ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LOCKED
            }

        ContextCompat.registerReceiver(
            this,
            stopReceiver,
            IntentFilter(Monitor.ACTION_STOP_HUD),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    confirmExit()
                }
            }
        )
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("پایان فعالیت")
            .setMessage(
                "آیا می‌خواهید نرم‌افزار کاملاً متوقف و بسته شود؟"
            )
            .setPositiveButton("بله، پایان") { _, _ ->
                Monitor.stopAll(this)
                finishAffinity()
            }
            .setNegativeButton("ادامه فعالیت", null)
            .show()
    }

    override fun onResume() {
        super.onResume()

        hud.arrowColor = HudColors.ALL[Prefs.colorIndex]
        hud.mirror = Prefs.mirror
        hud.showDistance = Prefs.showDistance
        hud.showSpeed = Prefs.showSpeed
        hud.showExit = Prefs.showExit
        hud.contrastPercent = Prefs.hudContrast
        window.attributes = window.attributes.also { it.screenBrightness = Prefs.hudBrightness / 100f }

        Monitor.hudForeground = true
        Monitor.hudFullScreen = !isInMultiWindowMode

        hideBars()

        NavigationCommandManager.addListener(listener)

        startSpeed()
    }

    override fun onPause() {
        Monitor.hudForeground = false

        NavigationCommandManager.removeListener(listener)

        lm?.removeUpdates(locListener)

        super.onPause()
    }

    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onMultiWindowModeChanged(
            isInMultiWindowMode,
            newConfig
        )

        Monitor.hudFullScreen = !isInMultiWindowMode
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) {
            hideBars()
        }
    }

    private fun hideBars() {
        val c = WindowInsetsControllerCompat(
            window,
            window.decorView
        )

        c.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    @SuppressLint("MissingPermission")
    private fun startSpeed() {
        if (!Prefs.showSpeed || !Perms.locationGranted(this)) {
            return
        }

        lm = getSystemService(
            Context.LOCATION_SERVICE
        ) as LocationManager

        try {
            lm?.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                locListener
            )
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(stopReceiver)
        } catch (_: Exception) {
        }

        window.attributes = window.attributes.also {
            it.screenBrightness =
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }

        super.onDestroy()
    }
}
