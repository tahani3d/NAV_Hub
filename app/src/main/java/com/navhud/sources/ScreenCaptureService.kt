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
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.googlecode.tesseract.android.TessBaseAPI
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.navhud.Monitor
import com.navhud.R
import com.navhud.engine.*
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MediaProjection OCR. Persian Tesseract OCR is used in transparent navigation mode,
 * where the real map remains visible underneath the HUD overlay.
 */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var recognizer: TextRecognizer? = null
    private var persianOcr: TessBaseAPI? = null
    private val busy = AtomicBoolean(false)
    private var lastOcr = 0L
    private var lastPersianOcr = 0L
    private var lastHash = 0L
    private var lastParsed: Parsed? = null
    @Volatile private var latestPersianLines: List<String> = emptyList()
    @Volatile private var latestTopBannerLines: List<String> = emptyList()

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
        initializePersianOcr()

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val dm = resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(480)
        val h = dm.heightPixels.coerceAtLeast(800)
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = proj.createVirtualDisplay("hud-ocr", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        r.setOnImageAvailableListener({ rd -> onFrame(rd) }, handler)
        Monitor.ocrRunning = true
        return START_NOT_STICKY
    }

    private fun initializePersianOcr() {
        try {
            val baseDir = File(filesDir, "tesseract")
            val tessDir = File(baseDir, "tessdata")
            if (!tessDir.exists()) tessDir.mkdirs()
            val model = File(tessDir, "fas.traineddata")
            if (!model.exists() || model.length() < 100000L) {
                assets.open("tessdata/fas.traineddata").use { input ->
                    FileOutputStream(model).use { output -> input.copyTo(output) }
                }
            }

            val api = TessBaseAPI()
            if (api.init(baseDir.absolutePath, "fas")) {
                persianOcr = api
                Log.d("NavHUD", "Persian OCR initialized")
            } else {
                api.recycle()
                Log.e("NavHUD", "Persian OCR model could not be initialized")
            }
        } catch (e: Exception) {
            Log.e("NavHUD", "Persian OCR initialization failed", e)
        }
    }

    private fun recognizePersian(bitmap: Bitmap): List<String> {
        val api = persianOcr ?: return emptyList()
        var crop: Bitmap? = null
        var enlarged: Bitmap? = null
        return try {
            val cropHeight = (bitmap.height * 0.68f).toInt().coerceAtLeast(1)
            crop = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, cropHeight)
            enlarged = Bitmap.createScaledBitmap(crop, crop.width * 3 / 2, crop.height * 3 / 2, true)
            api.setImage(enlarged)
            val text = api.getUTF8Text() ?: ""
            text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.e("NavHUD", "Persian OCR frame failed", e)
            emptyList()
        } finally {
            if (enlarged != null && enlarged !== crop) enlarged.recycle()
            crop?.recycle()
        }
    }

    private fun recognizeTopBanner(bitmap: Bitmap): List<String> {
        val api = persianOcr ?: return emptyList()
        var crop: Bitmap? = null
        var enlarged: Bitmap? = null
        return try {
            val height = (bitmap.height * 0.19f).toInt().coerceAtLeast(1)
            crop = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, height)
            enlarged = Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true)
            api.setImage(enlarged)
            (api.getUTF8Text() ?: "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.e("NavHUD", "Top banner OCR failed", e)
            emptyList()
        } finally {
            if (enlarged != null && enlarged !== crop) enlarged.recycle()
            crop?.recycle()
        }
    }

    private fun detectTopBannerArrow(bitmap: Bitmap): Command? {
        val left = (bitmap.width * 0.78f).toInt().coerceIn(0, bitmap.width - 1)
        val right = (bitmap.width * 0.995f).toInt().coerceIn(left + 1, bitmap.width)
        val top = (bitmap.height * 0.015f).toInt().coerceIn(0, bitmap.height - 1)
        val bottom = (bitmap.height * 0.17f).toInt().coerceIn(top + 1, bitmap.height)
        val cols = 120
        val rows = 48
        val mask = BooleanArray(cols * rows)
        for (gy in 0 until rows) {
            val py = top + ((bottom - top - 1) * gy / rows)
            for (gx in 0 until cols) {
                val px = left + ((right - left - 1) * gx / cols)
                val color = bitmap.getPixel(px, py)
                val red = android.graphics.Color.red(color)
                val green = android.graphics.Color.green(color)
                val blue = android.graphics.Color.blue(color)
                mask[gy * cols + gx] = red > 175 && green > 175 && blue > 175 &&
                    kotlin.math.abs(red - green) < 65 &&
                    kotlin.math.abs(green - blue) < 65
            }
        }

        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var bestStart = -1
        var bestCount = 0
        var bestIndices = IntArray(0)
        var bestMinX = 0
        var bestMaxX = 0
        var bestMinY = 0
        var bestMaxY = 0

        for (startIndex in mask.indices) {
            if (!mask[startIndex] || visited[startIndex]) continue
            var head = 0
            var tail = 0
            queue[tail++] = startIndex
            visited[startIndex] = true
            var minX = cols
            var maxX = -1
            var minY = rows
            var maxY = -1
            while (head < tail) {
                val index = queue[head++]
                val x = index % cols
                val y = index / cols
                minX = minOf(minX, x)
                maxX = maxOf(maxX, x)
                minY = minOf(minY, y)
                maxY = maxOf(maxY, y)
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until cols || ny !in 0 until rows) continue
                        val next = ny * cols + nx
                        if (mask[next] && !visited[next]) {
                            visited[next] = true
                            queue[tail++] = next
                        }
                    }
                }
            }
            val componentWidth = maxX - minX + 1
            val componentHeight = maxY - minY + 1
            if (tail > bestCount && tail >= 16 && componentWidth >= 7 &&
                componentHeight >= 7 && componentWidth.toFloat() / componentHeight.toFloat() in 0.45f..2.8f) {
                bestStart = startIndex
                bestCount = tail
                bestIndices = queue.copyOf(tail)
                bestMinX = minX
                bestMaxX = maxX
                bestMinY = minY
                bestMaxY = maxY
            }
        }

        if (bestStart < 0) return null
        var edgeX = 0L
        var edgeCount = 0
        val edgeBand = ((bestMaxY - bestMinY + 1) * 0.28f).toInt().coerceAtLeast(1)
        for (index in bestIndices) {
            val x = index % cols
            val y = index / cols
            if (y <= bestMinY + edgeBand || y >= bestMaxY - edgeBand) {
                edgeX += x.toLong()
                edgeCount++
            }
        }
        if (edgeCount < 5) return null
        val center = (bestMinX + bestMaxX) / 2f
        val edgeCenter = edgeX.toFloat() / edgeCount.toFloat()
        val threshold = (bestMaxX - bestMinX + 1) * 0.075f
        return when {
            edgeCenter > center + threshold -> Command.RIGHT
            edgeCenter < center - threshold -> Command.LEFT
            else -> null
        }
    }

    private fun onFrame(rd: ImageReader) {
        val img = rd.acquireLatestImage() ?: return
        try {
            val now = SystemClock.uptimeMillis()
            if (!Monitor.active || now - lastOcr < 250 || busy.get()) return

            if (!Monitor.navigationMode) {
                lastParsed = null
                latestPersianLines = emptyList()
                latestTopBannerLines = emptyList()
            }

            val plane = img.planes[0]
            val rowPad = plane.rowStride - plane.pixelStride * img.width
            val full = Bitmap.createBitmap(img.width + rowPad / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(plane.buffer)
            val bmp = if (full.width != img.width) Bitmap.createBitmap(full, 0, 0, img.width, img.height) else full
            if (full !== bmp) full.recycle()

            var hash = 17L
            val sx = (bmp.width / 16).coerceAtLeast(1)
            val sy = (bmp.height / 16).coerceAtLeast(1)
            var y = 0
            while (y < bmp.height) {
                var x = 0
                while (x < bmp.width) {
                    hash = hash * 31 + bmp.getPixel(x, y)
                    x += sx
                }
                y += sy
            }

            // Sample the navigation banner densely so small arrow changes are not missed.
            if (Monitor.activeNavPkg != null &&
                Monitor.activeNavPkg != "com.google.android.apps.maps") {
                val bannerHeight = (bmp.height * 0.20f).toInt().coerceAtLeast(1)
                val bannerStepX = (bmp.width / 96).coerceAtLeast(1)
                val bannerStepY = (bannerHeight / 24).coerceAtLeast(1)
                var bannerY = 0
                while (bannerY < bannerHeight) {
                    var bannerX = 0
                    while (bannerX < bmp.width) {
                        hash = hash * 31 + bmp.getPixel(bannerX, bannerY)
                        bannerX += bannerStepX
                    }
                    bannerY += bannerStepY
                }
            }

            detectSpeedometerWarning(bmp, now)
            val captureTs = System.currentTimeMillis()
            lastOcr = now
            if (hash == lastHash) {
                if (Monitor.navigationMode) lastParsed?.let { submit(it, captureTs, true) }
                bmp.recycle()
                return
            }
            lastHash = hash
            busy.set(true)

            if (Monitor.navigationMode && now - lastPersianOcr >= 500L) {
                lastPersianOcr = now
                val persianLines = recognizePersian(bmp)
                val topBannerLines = if (Monitor.activeNavPkg != null &&
                    Monitor.activeNavPkg != "com.google.android.apps.maps") {
                    recognizeTopBanner(bmp)
                } else {
                    emptyList()
                }
                latestPersianLines = persianLines
                latestTopBannerLines = topBannerLines
                if (persianLines.isNotEmpty() || topBannerLines.isNotEmpty()) {
                    Monitor.updateVisualHints(persianLines + topBannerLines)
                    val isGoogleMaps = Monitor.activeNavPkg == "com.google.android.apps.maps"
                    var persianParsed = if (isGoogleMaps) {
                        analyzeForActiveNavigationApp(persianLines + topBannerLines)
                    } else {
                        TextAnalyzer.analyzeForOtherApps(topBannerLines)
                    }
                    if (Monitor.activeNavPkg != null &&
                        Monitor.activeNavPkg != "com.google.android.apps.maps") {
                        val bannerParsed = TextAnalyzer.analyzeForOtherApps(topBannerLines)
                        val hasRouteEvidence = bannerParsed?.distanceM != null ||
                            bannerParsed?.command != null || persianParsed?.distanceM != null
                        val visualArrow = if (hasRouteEvidence) detectTopBannerArrow(bmp) else null
                        if (bannerParsed != null || visualArrow != null) {
                            val base = persianParsed ?: Parsed()
                            persianParsed = base.copy(
                                command = visualArrow ?: bannerParsed?.command ?: base.command,
                                distanceM = bannerParsed?.distanceM ?: base.distanceM,
                                roadName = bannerParsed?.roadName ?: base.roadName,
                                confidence = if (visualArrow != null) 0.70f else bannerParsed?.confidence ?: base.confidence
                            )
                        }
                        val bannerRoad = TextAnalyzer.extractRoadNameFromBanner(topBannerLines)
                        if (!bannerRoad.isNullOrBlank()) Monitor.roadName = bannerRoad
                    }
                    if (persianParsed != null) {
                        if (persianParsed.status == NavStatus.ENDED) {
                            Monitor.onDestinationReached(this)
                        } else if (persianParsed.status == NavStatus.APP_CLOSED) {
                            Monitor.returnHomeAfterNavigationExit(this)
                        } else {
                            lastParsed = persianParsed
                            submit(persianParsed, captureTs, false)
                        }
                    }
                }
            }

            recognizer!!.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener { t ->
                    val lines = t.textBlocks.flatMap { b -> b.lines.map { it.text } }
                    val isGoogleMaps = Monitor.activeNavPkg == "com.google.android.apps.maps"
                    val combinedLines = if (isGoogleMaps) lines + latestPersianLines else latestTopBannerLines
                    Monitor.updateVisualHints(combinedLines)
                    var p = analyzeForActiveNavigationApp(combinedLines)
                    if (Monitor.activeNavPkg != null &&
                        Monitor.activeNavPkg != "com.google.android.apps.maps") {
                        val bannerParsed = TextAnalyzer.analyzeForOtherApps(latestTopBannerLines)
                        val hasRouteEvidence = bannerParsed?.distanceM != null ||
                            bannerParsed?.command != null || p?.distanceM != null
                        val visualArrow = if (hasRouteEvidence) detectTopBannerArrow(bmp) else null
                        if (bannerParsed != null || visualArrow != null) {
                            val base = p ?: Parsed()
                            p = base.copy(
                                command = visualArrow ?: bannerParsed?.command ?: base.command,
                                distanceM = bannerParsed?.distanceM ?: base.distanceM,
                                roadName = bannerParsed?.roadName ?: base.roadName,
                                confidence = if (visualArrow != null) 0.70f else bannerParsed?.confidence ?: base.confidence
                            )
                        }
                        val bannerRoad = TextAnalyzer.extractRoadNameFromBanner(latestTopBannerLines)
                        if (!bannerRoad.isNullOrBlank()) Monitor.roadName = bannerRoad
                    }
                    if (p != null && Monitor.navigationMode) {
                        if (p.status == NavStatus.ENDED) {
                            Monitor.onDestinationReached(this)
                        } else if (p.status == NavStatus.APP_CLOSED) {
                            Monitor.returnHomeAfterNavigationExit(this)
                        } else {
                            lastParsed = p
                            submit(p, captureTs, false)
                        }
                    }
                }
                .addOnFailureListener { e -> Log.e("NavHUD", "Latin OCR failed", e) }
                .addOnCompleteListener {
                    busy.set(false)
                    bmp.recycle()
                }
        } catch (e: Exception) {
            busy.set(false)
            Log.e("NavHUD", "Screen capture processing failed", e)
        } finally {
            img.close()
        }
    }

    private fun detectSpeedometerWarning(bitmap: Bitmap, now: Long) {
        val left = 0
        val top = (bitmap.height * 0.66f).toInt().coerceAtLeast(0)
        val right = (bitmap.width * 0.38f).toInt().coerceAtMost(bitmap.width)
        val bottom = bitmap.height
        if (right <= left || bottom <= top) return

        var red = 0
        var samples = 0
        val stepX = (right / 90).coerceAtLeast(1)
        val stepY = ((bottom - top) / 70).coerceAtLeast(1)
        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val color = bitmap.getPixel(x, y)
                val r = android.graphics.Color.red(color)
                val g = android.graphics.Color.green(color)
                val b = android.graphics.Color.blue(color)
                if (r > 165 && g < 105 && b < 105 && r > g * 1.55 && r > b * 1.55) red++
                samples++
                x += stepX
            }
            y += stepY
        }
        val warning = samples > 0 && red >= 24 && red.toFloat() / samples.toFloat() > 0.012f
        if (warning) {
            Monitor.visualSpeedWarning = true
            Monitor.visualSpeedWarningAt = now
        } else if (now - Monitor.visualSpeedWarningAt > 1300L) {
            Monitor.visualSpeedWarning = false
        }
    }

    private fun analyzeForActiveNavigationApp(lines: List<String>): Parsed? {
        return if (Monitor.activeNavPkg == "com.google.android.apps.maps") {
            TextAnalyzer.analyze(lines)
        } else {
            TextAnalyzer.analyzeForOtherApps(lines)
        }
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
        display?.release()
        reader?.close()
        projection?.stop()
        recognizer?.close()
        try { persianOcr?.recycle() } catch (_: Exception) {}
        persianOcr = null
        thread?.quitSafely()
        super.onDestroy()
    }
}
