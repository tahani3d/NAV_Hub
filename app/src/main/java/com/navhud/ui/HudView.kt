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

    private fun infoText(f: HudFrame): String? {
        if (f.command == null) return null
        val parts = ArrayList<String>()
        if (showDistance) f.distanceM?.let { parts.add(if (it >= 1000) String.format("%.1f km", it / 1000f) else "$it m") }
        if (showSpeed) speedKmh?.let { parts.add("$it km/h") }
        return if (parts.isEmpty()) null else parts.joinToString("   ·   ")
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        val f = frame
        val cmd = f.command ?: return          // nothing to show: completely black
        val info = infoText(f)

        c.save()
        if (mirror) c.scale(-1f, 1f, width / 2f, height / 2f)   // mirror only the final visual output

        val on = !f.flashing || FlashClock.isOn(SystemClock.uptimeMillis())
        if (on) drawArrow(c, cmd, f, info != null)
        if (info != null) {
            textPaint.textSize = minOf(width, height) * 0.085f
            c.drawText(info, width / 2f, height * 0.955f, textPaint)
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
