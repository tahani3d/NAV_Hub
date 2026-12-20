package com.navhud.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.MonitorService
import com.navhud.Perms
import com.navhud.Prefs
import com.navhud.R
import com.navhud.engine.NavigationCommandManager
import com.navhud.sources.ScreenCaptureService

class MainActivity : AppCompatActivity() {

    private var pendingNavigationMode = false
    private var permissionSetupInProgress = false
    private var permissionSettingsStep = 0
    private var waitingForAppInfoReturn = false
    private var restrictedSettingsGuideShown = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        continueStartMode()
    }

    private val setupPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (permissionSetupInProgress) {
            continuePermissionSetup()
        }
    }

    private val setupSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!permissionSetupInProgress) return@registerForActivityResult
        val enabled = when (permissionSettingsStep) {
            1 -> Perms.accessibilityEnabled(this)
            2 -> Perms.listenerEnabled(this)
            else -> true
        }
        if (!enabled) {
            permissionSetupInProgress = false
            Toast.makeText(this, "این دسترسی هنوز فعال نشده است. می‌توانید از راهنمای دستی استفاده کنید.", Toast.LENGTH_LONG).show()
        } else {
            permissionSettingsStep = 0
            continuePermissionSetup()
        }
    }

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val granted = result.resultCode == RESULT_OK && data != null
        if (!granted) {
            Toast.makeText(this, "ضبط صفحه فعال نشد؛ حالت ناوبری با دسترسی‌پذیری ادامه می‌یابد.", Toast.LENGTH_LONG).show()
        }
        activateMode(pendingNavigationMode, if (granted) result.resultCode else 0, if (granted) data else null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        val startButton = bigButton(
            getString(R.string.start_hud),
            HudColors.ALL[0]
        ) {
            startMode(false)
        }

        val navigationButton = bigButton(
            getString(R.string.navigation_mode),
            HudColors.ALL[1]
        ) {
            startMode(true)
        }

        val stopButton = bigButton(
            getString(R.string.stop_hud),
            HudColors.ALL[5]
        ) {
            confirmStop()
        }

        root.addView(startButton, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(navigationButton, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(stopButton, LinearLayout.LayoutParams(-1, 0, 1f))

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
            LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(12) }
        )

        val setupButton = android.widget.Button(this).apply {
            text = "راهنمای دستی تنظیمات ویژه"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF245A80.toInt())
            setOnClickListener { openNextPermissionStep() }
        }
        root.addView(setupButton, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(8) })

        setContentView(root)
        startPermissionSetup()
    }

    private fun startPermissionSetup() {
        if (permissionSetupInProgress) return
        permissionSetupInProgress = true
        continuePermissionSetup()
    }

    private fun continuePermissionSetup() {
        if (!permissionSetupInProgress || isFinishing) return

        if (!Perms.locationGranted(this)) {
            setupPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }

        if (!Perms.micGranted(this)) {
            setupPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        if (android.os.Build.VERSION.SDK_INT >= 33 && !Perms.postNotifGranted(this)) {
            setupPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        permissionSetupInProgress = false
        showSpecialPermissionReminder()
    }

    private fun openNextPermissionStep() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            !Perms.accessibilityEnabled(this) && !restrictedSettingsGuideShown) {
            restrictedSettingsGuideShown = true
            AlertDialog.Builder(this)
                .setTitle("مرحله اول: اجازه دسترسی محدود")
                .setMessage("ابتدا صفحه اطلاعات برنامه باز می‌شود. در آن صفحه منوی سه‌نقطه بالا را لمس کنید و گزینه «Allow restricted settings / مجاز کردن تنظیمات محدود» را تأیید کنید. سپس به NAV_Hub برگردید تا مرحله دسترس‌پذیری باز شود. این لمس باید توسط خودتان انجام شود؛ اندروید اجازه انجام خودکار آن را به برنامه نمی‌دهد.")
                .setPositiveButton("باز کردن اطلاعات برنامه") { _, _ ->
                    waitingForAppInfoReturn = true
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + packageName)))
                }
                .setNegativeButton("انصراف", null)
                .show()
            return
        }

        val action = when {
            !Perms.accessibilityEnabled(this) -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            !Perms.listenerEnabled(this) -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            !Perms.locationGranted(this) -> {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                return
            }
            else -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        val intent = if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
            Intent(action, android.net.Uri.parse("package:" + packageName))
        } else {
            Intent(action)
        }
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onResume() {
        super.onResume()
        if (waitingForAppInfoReturn) {
            waitingForAppInfoReturn = false
            showAccessibilityEnableGuide()
        } else if (!permissionSetupInProgress) {
            showSpecialPermissionReminder()
        }
        if (Monitor.active && Monitor.navigationMode && Prefs.ocrEnabled && !Monitor.ocrRunning) {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    private fun showAccessibilityEnableGuide() {
        AlertDialog.Builder(this)
            .setTitle("مرحله بعد: دسترس‌پذیری")
            .setMessage("اگر محدودیت دسترسی را در صفحه اطلاعات برنامه مجاز کردید، اکنون به تنظیمات دسترس‌پذیری بروید، NAV_Hub را انتخاب کنید و کلید استفاده از سرویس را روشن کنید. تأیید نهایی اندروید را نیز بزنید.")
            .setPositiveButton("باز کردن دسترس‌پذیری") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton("بعداً", null)
            .show()
    }

    private fun showSpecialPermissionReminder() {
        val missingAccessibility = !Perms.accessibilityEnabled(this)
        val missingListener = !Perms.listenerEnabled(this)
        if (!missingAccessibility && !missingListener) return

        val message = if (missingAccessibility && missingListener) {
            "برای تشخیص فلش و حفظ اعلان‌های مسیریابی، دسترسی‌پذیری و دسترسی اعلان‌ها باید فعال شوند."
        } else if (missingAccessibility) {
            "برای تشخیص فرمان حرکت و نمایش فلش، سرویس دسترس‌پذیری NAV_Hub را فعال کنید."
        } else {
            "برای دریافت اعلان‌های مسیریابی، دسترسی اعلان‌ها را برای NAV_Hub فعال کنید."
        }

        AlertDialog.Builder(this)
            .setTitle("تکمیل دسترسی‌های ضروری")
            .setMessage(message)
            .setPositiveButton("راهنمای فعال‌سازی") { _, _ ->
                openNextPermissionStep()
            }
            .setNegativeButton("بعداً", null)
            .show()
    }

    private fun startMode(navigationMode: Boolean) {
        pendingNavigationMode = navigationMode
        if (!Perms.locationGranted(this)) {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        continueStartMode()
    }

    private fun continueStartMode() {
        val navigationMode = pendingNavigationMode
        if (navigationMode && Prefs.ocrEnabled) {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureLauncher.launch(manager.createScreenCaptureIntent())
        } else {
            activateMode(navigationMode, 0, null)
        }
    }

    private fun activateMode(navigationMode: Boolean, resultCode: Int, data: Intent?) {
        Monitor.navigationMode = navigationMode
        Prefs.navigationMode = navigationMode
        Monitor.hudFullScreen = false
        Monitor.active = true

        NavigationCommandManager.start()

        ContextCompat.startForegroundService(
            this,
            Intent(this, MonitorService::class.java)
        )

        if (navigationMode && resultCode == RESULT_OK && data != null) {
            val capture = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("code", resultCode)
                putExtra("data", data)
            }
            ContextCompat.startForegroundService(this, capture)
        }

        if (navigationMode) {
            Toast.makeText(
                this,
                "حالت ناوبری فعال شد؛ مسیریاب را باز کنید. هاب روی نقشه باقی می‌ماند.",
                Toast.LENGTH_LONG
            ).show()
            moveTaskToBack(true)
        } else {
            startActivity(
                Intent(this, HudActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            )
        }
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
