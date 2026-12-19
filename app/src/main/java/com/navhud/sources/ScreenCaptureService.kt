package com.navhud.sources

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.navhud.Monitor
import com.navhud.R
import com.navhud.engine.*
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MediaProjection + bundled (offline) ML Kit OCR. Started only after explicit user consent.
 * Frames are processed in memory and discarded; nothing is stored or uploaded.
 * While the HUD is full-screen the capture would only see the HUD itself, so OCR is paused then.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var recognizer: TextRecognizer? = null
    private val busy = AtomicBoolean(false)
    private var lastOcr = 0L
    private var lastHash = 0L
    private var lastParsed: Parsed? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, "data", Intent::class.java) }
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("capture", getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        val n: Notification = NotificationCompat.Builder(this, "capture")
            .setSmallIcon(R.drawable.ic_launcher).setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.src_ocr)).setOngoing(true).build()
        ServiceCompat.startForeground(this, 42, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        thread = HandlerThread("hud-ocr").also { it.start() }
        val handler = Handler(thread!!.looper)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val dm = resources.displayMetrics
        val w = (dm.widthPixels / 2).coerceAtLeast(240)
        val h = (dm.heightPixels / 2).coerceAtLeast(240)
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = proj.createVirtualDisplay("hud-ocr", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        r.setOnImageAvailableListener({ rd -> onFrame(rd) }, handler)
        Monitor.ocrRunning = true
        return START_NOT_STICKY
    }

    private fun onFrame(rd: ImageReader) {
        val img = rd.acquireLatestImage() ?: return
        try {
            val now = SystemClock.uptimeMillis()
            if (!Monitor.active || Monitor.hudFullScreen || now - lastOcr < 300 || busy.get()) return
            val plane = img.planes[0]
            val rowPad = plane.rowStride - plane.pixelStride * img.width
            val full = Bitmap.createBitmap(img.width + rowPad / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(plane.buffer)
            val bmp = if (full.width != img.width) Bitmap.createBitmap(full, 0, 0, img.width, img.height) else full

            var hash = 17L
            val sx = (bmp.width / 32).coerceAtLeast(1); val sy = (bmp.height / 32).coerceAtLeast(1)
            var y = 0
            while (y < bmp.height) { var x = 0; while (x < bmp.width) { hash = hash * 31 + bmp.getPixel(x, y); x += sx }; y += sy }
            val captureTs = System.currentTimeMillis()
            lastOcr = now

            if (hash == lastHash) { // screen unchanged: no OCR, just keep the last maneuver alive
                lastParsed?.let { submit(it, captureTs, true) }
                bmp.recycle(); return
            }
            lastHash = hash
            busy.set(true)
            recognizer!!.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener { t ->
                    val lines = t.textBlocks.flatMap { b -> b.lines.map { it.text } }
                    Monitor.updateVisualHints(lines)
                    val p = TextAnalyzer.analyze(lines)
                    lastParsed = p
                    if (p != null) submit(p, captureTs, false)
                }
                .addOnCompleteListener { busy.set(false); bmp.recycle() }
        } finally { img.close() }
    }

    private fun submit(p: Parsed, ts: Long, hb: Boolean) {
        NavigationCommandManager.submit(
            NavResult(p.command, p.status, p.distanceM, SourceType.OCR, Monitor.activeNavPkg, ts,
                p.confidence, roundDir = p.roundDir, exitNumber = p.exitNumber, heartbeat = hb,
                roadName = p.roadName, heading = p.heading)
        )
    }

    override fun onDestroy() {
        Monitor.ocrRunning = false
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        display?.release(); reader?.close(); projection?.stop(); recognizer?.close(); thread?.quitSafely()
        super.onDestroy()
    }
}
