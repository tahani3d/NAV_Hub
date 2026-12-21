package com.navhud.ui

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.engine.Command
import com.navhud.engine.HudFrame

/** HUD canvas. Navigation mode keeps the real navigation app visible below a dim transparent overlay. */
class HudView(context: Context) : View(context) {
    var frame: HudFrame = HudFrame.BLANK
        set(v) { field = v; invalidate() }
    var arrowColor: Int = HudColors.ALL[0]
        set(v) {
            field = v
            arrowPaint.color = v
            arrowGlowPaint.color = v
            invalidate()
        }
    var contrastPercent: Int = 100
        set(value) { field = value.coerceIn(50, 150); invalidate() }
    var mirror = false
        set(v) { field = v; invalidate() }
    var navigationMode = false
        set(v) { field = v; invalidate() }
    var showDistance = false
    var showSpeed = false
    var showExit = false
    var speedKmh: Int? = null
        set(v) { field = v; invalidate() }

    private val arrowGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = ArrowShapes.STROKE * 2.8f
        color = arrowColor
        alpha = 105
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = ArrowShapes.STROKE
        color = arrowColor
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val signPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastHazardEventId = -1L
    private var hazardStartedAt = 0L

    override fun onDraw(c: Canvas) {
        val factor = contrastPercent / 100f
        val translate = 128f * (1f - factor)
        val contrastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                factor, 0f, 0f, 0f, translate,
                0f, factor, 0f, 0f, translate,
                0f, 0f, factor, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )))
        }
        c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), contrastPaint)
        // Keep the navigation app visible behind the floating HUD overlay.
        if (!navigationMode) c.drawColor(Color.BLACK)

        val now = SystemClock.uptimeMillis()
        val hazard = currentHazardState(now)
        val f = frame
        val currentSpeed = speedKmh ?: Monitor.currentSpeedKmh
        val speedLimit = Monitor.speedLimitKmh
        val speeding = (currentSpeed != null && speedLimit != null && currentSpeed > speedLimit) || Monitor.visualSpeedWarning

        if (Monitor.destinationReachedAt > 0L) {
            drawArrivalMessage(c)
            c.restore()
            postInvalidateDelayed(250L)
            return
        }

        c.save()
        if (mirror) c.scale(-1f, 1f, width / 2f, height / 2f)

        drawSpeedLimit(c, speedLimit)

        val cmd = f.command
        if (cmd != null) {
            val shape = ArrowShapes.get(cmd, f.roundDir)
            val placement = ArrowLayout.fit(
                shape.bounds.width(),
                shape.bounds.height(),
                width.toFloat(),
                height.toFloat(),
                true,
                navigationMode
            )

            val normalArrowOn = !f.flashing || FlashClock.isOn(now)
            val arrowOn = if (hazard.active) !hazard.warningOn else normalArrowOn
            if (arrowOn) {
                c.save()
                c.translate(
                    placement.cx - placement.scale * shape.bounds.centerX(),
                    placement.cy - placement.scale * shape.bounds.centerY()
                )
                c.scale(placement.scale, placement.scale)
                c.drawPath(shape.path, arrowGlowPaint)
                c.drawPath(shape.path, arrowPaint)
                val n = f.exitNumber
                val ring = shape.ringCenter
                if (showExit && n != null && ring != null && cmd == Command.ROUNDABOUT_ENTER) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                        textSize = 26f
                        color = arrowColor
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    c.drawText(n.toString(), ring.x, ring.y + 9f, p)
                }
                c.restore()
            }
        }

        val road = f.roadName?.takeIf { it.isNotBlank() } ?: Monitor.roadName
        drawRoadName(c, road)

        c.restore()

        if (speeding) {
            c.save()
            if (mirror) c.scale(-1f, 1f, width / 2f, height / 2f)
            drawSpeedingAlert(c, currentSpeed ?: 0, now)
            c.restore()
            postInvalidateDelayed(250L)
        } else if (hazard.active && hazard.warningOn) {
            drawHazardAlert(c)
        }

        c.restore()
        if (f.flashing || hazard.active) postInvalidateDelayed(30L)
        else if (Monitor.active) postInvalidateDelayed(500L)
    }

    private fun currentHazardState(now: Long): HazardFlashClock.State {
        val eventId = Monitor.hazardEventId
        if (eventId != lastHazardEventId && !Monitor.hazardLabel.isNullOrBlank()) {
            lastHazardEventId = eventId
            hazardStartedAt = now
        }
        if (hazardStartedAt <= 0L) return HazardFlashClock.State(false, false)

        val state = HazardFlashClock.state(now - hazardStartedAt)
        if (!state.active) hazardStartedAt = 0L
        return state
    }

    private fun drawArrivalMessage(canvas: Canvas) {
        // Do not dim or cover the navigation app when drawing the floating HUD.
        if (!navigationMode) canvas.drawColor(Color.BLACK)
        canvas.save()
        if (mirror) canvas.scale(-1f, 1f, width / 2f, height / 2f)

        val cx = width / 2f
        val cy = height / 2f
        val unit = minOf(width, height)
        val box = RectF(width * 0.07f, cy - unit * 0.15f, width * 0.93f, cy + unit * 0.15f)

        signPaint.reset()
        signPaint.isAntiAlias = true
        signPaint.color = 0xE6207A36.toInt()
        signPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(box, unit * 0.035f, unit * 0.035f, signPaint)

        signPaint.color = Color.WHITE
        signPaint.textAlign = Paint.Align.CENTER
        signPaint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        signPaint.textSize = unit * 0.075f
        canvas.drawText("شما به مقصد رسیدید", cx, cy + signPaint.textSize * 0.34f, signPaint)
        canvas.restore()
    }

    private fun drawRoadName(c: Canvas, roadName: String?) {
        val label = roadName?.trim()?.takeIf { value ->
            value.length in 5..48 &&
                (Regex("(خیابان|بلوار|بزرگراه|اتوبان|جاده|کوچه|آزادراه|میدان|کمربندی)\\s+").containsMatchIn(value) ||
                    Regex("(?i)^[ABLKSM]\\s?\\d{1,4}$").matches(value))
        } ?: return

        textPaint.reset()
        textPaint.isAntiAlias = true
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textPaint.color = Color.rgb(255, 165, 35)

        var size = minOf(width, height) * 0.095f
        textPaint.textSize = size
        val display = label.take(48)
        val maxWidth = width * 0.86f
        while (textPaint.measureText(display) > maxWidth && size > minOf(width, height) * 0.065f) {
            size *= 0.92f
            textPaint.textSize = size
        }

        val y = height * 0.94f
        val textWidth = textPaint.measureText(display)
        val padX = size * 0.30f
        val padY = size * 0.22f
        val box = RectF(
            width / 2f - textWidth / 2f - padX,
            y - size - padY,
            width / 2f + textWidth / 2f + padX,
            y + padY * 0.45f
        )
        signPaint.reset()
        signPaint.isAntiAlias = true
        signPaint.style = Paint.Style.FILL
        signPaint.color = 0xD9000000.toInt()
        c.drawRoundRect(box, size * 0.18f, size * 0.18f, signPaint)
        c.drawText(display, width / 2f, y, textPaint)
    }

    private fun drawSpeedLimit(c: Canvas, limit: Int?) {
        if (limit == null) return
        val unit = minOf(width, height)
        val radius = unit * 0.060f
        val cx = if (mirror) width - radius - unit * 0.045f else radius + unit * 0.045f
        val cy = radius + unit * 0.045f

        signPaint.reset()
        signPaint.isAntiAlias = true
        signPaint.style = Paint.Style.FILL
        signPaint.color = Color.WHITE
        c.drawCircle(cx, cy, radius, signPaint)

        signPaint.style = Paint.Style.STROKE
        signPaint.strokeWidth = radius * 0.17f
        signPaint.color = Color.RED
        c.drawCircle(cx, cy, radius * 0.91f, signPaint)

        signPaint.style = Paint.Style.FILL
        signPaint.color = Color.BLACK
        signPaint.textAlign = Paint.Align.CENTER
        signPaint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        signPaint.textSize = radius * 0.92f
        c.drawText(limit.toString(), cx, cy + signPaint.textSize * 0.34f, signPaint)
    }

    private fun drawSpeedingAlert(c: Canvas, speed: Int, now: Long) {
        val visible = (now / 500L) % 2L == 0L
        if (!visible) return

        val unit = minOf(width, height)
        val cx = width / 2f
        val cy = height / 2f
        val radius = unit * 0.19f

        signPaint.reset()
        signPaint.isAntiAlias = true
        signPaint.style = Paint.Style.FILL
        signPaint.color = Color.RED
        c.drawCircle(cx, cy, radius, signPaint)

        signPaint.style = Paint.Style.STROKE
        signPaint.strokeWidth = unit * 0.009f
        signPaint.color = Color.WHITE
        c.drawCircle(cx, cy, radius * 0.91f, signPaint)

        signPaint.style = Paint.Style.FILL
        signPaint.textAlign = Paint.Align.CENTER
        signPaint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        signPaint.color = Color.WHITE
        signPaint.textSize = radius * 0.94f
        c.drawText(speed.toString(), cx, cy + signPaint.textSize * 0.34f, signPaint)

        signPaint.textSize = unit * 0.045f
        c.drawText("سرعت غیرمجاز", cx, cy + radius * 1.32f, signPaint)
    }

    private fun drawHazardAlert(c: Canvas) {
        val label = Monitor.hazardLabel ?: "هشدار مسیر"
        val cx = width / 2f
        val cy = height / 2f
        val size = minOf(width, height) * 0.31f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.YELLOW
            style = Paint.Style.STROKE
            strokeWidth = size * 0.075f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        val triangle = Path().apply {
            moveTo(cx, cy - size)
            lineTo(cx - size * 0.9f, cy + size * 0.65f)
            lineTo(cx + size * 0.9f, cy + size * 0.65f)
            close()
        }
        c.drawPath(triangle, p)

        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        when (Monitor.hazardType) {
            "camera" -> {
                val box = RectF(cx - size * 0.38f, cy - size * 0.16f, cx + size * 0.38f, cy + size * 0.30f)
                p.color = Color.YELLOW
                c.drawRoundRect(box, size * 0.08f, size * 0.08f, p)
                p.color = Color.BLACK
                c.drawCircle(cx + size * 0.18f, cy + size * 0.07f, size * 0.11f, p)
            }
            "bump" -> {
                p.color = Color.YELLOW
                p.style = Paint.Style.STROKE
                p.strokeWidth = size * 0.12f
                val hump = Path().apply {
                    moveTo(cx - size * 0.48f, cy + size * 0.25f)
                    quadTo(cx, cy - size * 0.55f, cx + size * 0.48f, cy + size * 0.25f)
                }
                c.drawPath(hump, p)
            }
            "police" -> {
                p.color = Color.YELLOW
                val star = Path()
                for (i in 0 until 10) {
                    val angle = Math.PI * i / 5.0 - Math.PI / 2.0
                    val radius = if (i % 2 == 0) size * 0.40f else size * 0.20f
                    val x = cx + Math.cos(angle).toFloat() * radius
                    val y = cy + Math.sin(angle).toFloat() * radius
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                c.drawPath(star, p)
            }
            "roadwork" -> {
                p.color = Color.YELLOW
                p.strokeWidth = size * 0.12f
                c.drawLine(cx - size * 0.45f, cy + size * 0.22f, cx + size * 0.45f, cy + size * 0.22f, p)
                c.drawLine(cx - size * 0.30f, cy - size * 0.12f, cx - size * 0.12f, cy + size * 0.22f, p)
                c.drawLine(cx + size * 0.12f, cy - size * 0.12f, cx + size * 0.30f, cy + size * 0.22f, p)
            }
            else -> {
                p.color = Color.YELLOW
                p.textSize = size * 0.95f
                c.drawText("!", cx, cy + size * 0.36f, p)
            }
        }

        p.color = Color.WHITE
        p.textSize = minOf(width, height) * 0.055f
        c.drawText(label, cx, cy + size * 0.95f, p)
    }
}
