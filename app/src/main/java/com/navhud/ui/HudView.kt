package com.navhud.ui

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.navhud.HudColors
import com.navhud.engine.Command
import com.navhud.engine.HudFrame

/** Pure black canvas with one huge vector arrow. No other element is ever drawn unless enabled in settings. */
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
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        strokeWidth = ArrowShapes.STROKE; color = arrowColor
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = arrowColor
    }

    private fun infoLines(f: HudFrame): List<String> {
        if (f.command == null) return emptyList()
        val lines = ArrayList<String>()
        if (!f.roadName.isNullOrBlank()) {
            lines.add(context.getString(com.navhud.R.string.road_label, f.roadName!!))
        }
        if (!f.heading.isNullOrBlank()) {
            lines.add(context.getString(com.navhud.R.string.heading_label, f.heading!!))
        }
        val direction = when (f.command) {
            Command.LEFT -> context.getString(com.navhud.R.string.dir_left)
            Command.RIGHT -> context.getString(com.navhud.R.string.dir_right)
            Command.SLIGHT_LEFT -> context.getString(com.navhud.R.string.dir_slight_left)
            Command.SLIGHT_RIGHT -> context.getString(com.navhud.R.string.dir_slight_right)
            Command.UTURN_LEFT -> context.getString(com.navhud.R.string.dir_uturn_left)
            Command.UTURN_RIGHT -> context.getString(com.navhud.R.string.dir_uturn_right)
            Command.STRAIGHT -> context.getString(com.navhud.R.string.dir_straight)
            Command.ROUNDABOUT_ENTER -> context.getString(com.navhud.R.string.dir_roundabout)
            Command.ROUNDABOUT_EXIT -> context.getString(com.navhud.R.string.dir_roundabout_exit)
            null -> ""
        }
        if (direction.isNotEmpty()) lines.add(direction)
        val details = ArrayList<String>()
        if (showDistance) f.distanceM?.let { details.add(if (it >= 1000) String.format("%.1f km", it / 1000f) else "$it m") }
        if (showSpeed) speedKmh?.let { details.add("$it km/h") }
        if (details.isNotEmpty()) lines.add(details.joinToString("   ·   "))
        return lines
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        val f = frame
        val cmd = f.command ?: return          // nothing to show: completely black
        val info = infoLines(f)

        c.save()
        if (mirror) c.scale(-1f, 1f, width / 2f, height / 2f)   // mirror only the final visual output

        val on = !f.flashing || FlashClock.isOn(SystemClock.uptimeMillis())
        if (on) drawArrow(c, cmd, f, info.isNotEmpty())
        if (info.isNotEmpty()) {
            textPaint.textSize = minOf(width, height) * 0.045f
            val lineHeight = textPaint.textSize * 1.25f
            val firstY = height * 0.84f - (info.size - 1) * lineHeight
            info.forEachIndexed { index, line ->
                c.drawText(line, width / 2f, firstY + index * lineHeight, textPaint)
            }
        }
        c.restore()
        if (f.flashing) postInvalidateOnAnimation()
    }

    private fun drawArrow(c: Canvas, cmd: Command, f: HudFrame, info: Boolean) {
        val s = ArrowShapes.get(cmd, f.roundDir)
        val pl = ArrowLayout.fit(s.bounds.width(), s.bounds.height(), width.toFloat(), height.toFloat(), info)
        c.save()
        c.translate(pl.cx - pl.scale * s.bounds.centerX(), pl.cy - pl.scale * s.bounds.centerY())
        c.scale(pl.scale, pl.scale)
        c.drawPath(s.path, arrowPaint)
        val n = f.exitNumber
        val rc = s.ringCenter
        if (showExit && n != null && rc != null && cmd == Command.ROUNDABOUT_ENTER) {
            val p = Paint(textPaint).apply { style = Paint.Style.FILL; textSize = 26f; color = arrowColor }
            c.drawText(n.toString(), rc.x, rc.y + 9f, p)
        }
        c.restore()
    }
}
