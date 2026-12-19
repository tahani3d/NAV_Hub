package com.navhud.ui

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.navhud.HudColors
import com.navhud.Monitor
import com.navhud.engine.Command
import com.navhud.engine.HudFrame

/** Black HUD canvas with a compact arrow, street label and permanent speed-limit sign. */
class HudView(context: Context) : View(context) {
    var frame: HudFrame = HudFrame.BLANK
        set(v) { field = v; invalidate() }
    var arrowColor: Int = HudColors.ALL[0]
        set(v) { field = v; arrowPaint.color = v; textPaint.color = v; invalidate() }
    var mirror = false
        set(v) { field = v; invalidate() }
    var showDistance = false
    var showSpeed = false
    var showExit = false
    var speedKmh: Int? = null
        set(v) { field = v; invalidate() }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = ArrowShapes.STROKE
        color = arrowColor
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        color = arrowColor
    }
    private val signPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastHazardEventId = -1L
    private var hazardStartedAt = 0L

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        val f = frame

        c.save()
        if (mirror) c.scale(-1f, 1f, width / 2f, height / 2f)

        drawSpeedLimit(c)

        val cmd = f.command
        if (cmd != null) {
            val shape = ArrowShapes.get(cmd, f.roundDir)
            val placement = ArrowLayout.fit(
                shape.bounds.width(),
                shape.bounds.height(),
                width.toFloat(),
                height.toFloat(),
                true
            )
            val on = !f.flashing || FlashClock.isOn(SystemClock.uptimeMillis())
            if (on) {
                c.save()
                c.translate(
                    placement.cx - placement.scale * shape.bounds.centerX(),
                    placement.cy - placement.scale * shape.bounds.centerY()
                )
                c.scale(placement.scale, placement.scale)
                c.drawPath(shape.path, arrowPaint)
                val n = f.exitNumber
                val ring = shape.ringCenter
                if (showExit && n != null && ring != null && cmd == Command.ROUNDABOUT_ENTER) {
                    val p = Paint(textPaint).apply {
                        style = Paint.Style.FILL
                        textSize = 26f
                        color = arrowColor
                    }
                    c.drawText(n.toString(), ring.x, ring.y + 9f, p)
                }
                c.restore()
            }
            drawRoadName(c, f.roadName)
        }

        c.restore()

        drawHazardAlert(c)
        if (frame.flashing || hazardStartedAt > 0L) postInvalidateDelayed(40L)
    }

    private fun drawRoadName(c: Canvas, roadName: String?) {
        val label = if (roadName.isNullOrBlank()) "نام خیابان" else roadName
        textPaint.color = Color.WHITE
        textPaint.textSize = minOf(width, height) * 0.036f
        textPaint.textAlign = Paint.Align.CENTER
        c.drawText(label, width / 2f, height * 0.735f, textPaint)
        textPaint.color = arrowColor
    }

    private fun drawSpeedLimit(c: Canvas) {
        val limit = Monitor.speedLimitKmh ?: return
        val radius = minOf(width, height) * 0.052f
        val cx = width - radius - minOf(width, height) * 0.045f
        val cy = radius + minOf(width, height) * 0.045f

        signPaint.style = Paint.Style.FILL
        signPaint.color = Color.WHITE
        c.drawCircle(cx, cy, radius, signPaint)

        signPaint.style = Paint.Style.STROKE
        signPaint.strokeWidth = radius * 0.14f
        signPaint.color = Color.RED
        c.drawCircle(cx, cy, radius * 0.91f, signPaint)

        signPaint.style = Paint.Style.FILL
        signPaint.color = Color.BLACK
        signPaint.textAlign = Paint.Align.CENTER
        signPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        signPaint.textSize = radius * 0.86f
        c.drawText(limit.toString(), cx, cy + signPaint.textSize * 0.34f, signPaint)
    }

    private fun drawHazardAlert(c: Canvas) {
        val eventId = Monitor.hazardEventId
        if (Monitor.hazardLabel.isNullOrBlank()) {
            hazardStartedAt = 0L
            lastHazardEventId = eventId
            return
        }
        if (eventId != lastHazardEventId) {
            lastHazardEventId = eventId
            hazardStartedAt = SystemClock.uptimeMillis()
        }
        if (hazardStartedAt <= 0L) return

        val elapsed = SystemClock.uptimeMillis() - hazardStartedAt
        if (elapsed >= 6000L) {
            hazardStartedAt = 0L
            return
        }
        val phase = elapsed % 1200L
        if (phase >= 560L) return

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
