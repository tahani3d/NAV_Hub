
package com.navhud.ui

import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.MonitorService
import com.navhud.R
import com.navhud.engine.NavigationCommandManager
import android.content.Intent
import android.widget.LinearLayout

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(30), dp(20), dp(30))
        }

        val startButton = bigButton(
            getString(R.string.start_hud),
            HudColors.ALL[0]
        ) {
            startHud()
        }

        val stopButton = bigButton(
            getString(R.string.stop_hud),
            HudColors.ALL[5]
        ) {
            confirmStop()
        }

        root.addView(
            startButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.addView(
            stopButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val settingsButton = android.widget.Button(this).apply {
            text = getString(R.string.settings)
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF333333.toInt())
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }
        root.addView(
            settingsButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply {
                topMargin = dp(12)
            }
        )

        setContentView(root)
    }

    private fun startHud() {

        Monitor.active = true

        NavigationCommandManager.start()

        ContextCompat.startForegroundService(
            this,
            Intent(this, MonitorService::class.java)
        )

        startActivity(
            Intent(this, HudActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        )
    }

    private fun confirmStop() {

        AlertDialog.Builder(this)
            .setTitle("خاموش کردن نرم‌افزار")
            .setMessage("آیا می‌خواهید نرم‌افزار به‌طور کامل متوقف و بسته شود؟")
            .setPositiveButton("بله، خاموش شود") { _, _ ->

                Monitor.stopAll(this)

                finishAffinity()
            }
            .setNegativeButton("ادامه فعالیت", null)
            .show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
