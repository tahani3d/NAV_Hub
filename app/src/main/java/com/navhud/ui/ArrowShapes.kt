package com.navhud.ui

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import com.navhud.engine.Command
import com.navhud.engine.RoundDir

/**
 * Vector arrow geometry in a 0..100 unit space (y down). Every arrow is a thick, round-capped,
 * round-joined stroke so it stays sharp at any resolution. [bounds] already includes the stroke width.
 */
class Shape(val path: Path, val bounds: RectF, val ringCenter: PointF?)

object ArrowShapes {
    const val STROKE = 14f
    private val cache = HashMap<String, Shape>()

    fun get(c: Command, d: RoundDir): Shape = cache.getOrPut("$c/$d") { build(c, d) }

    private fun head(p: Path, x1: Float, y1: Float, tx: Float, ty: Float, x2: Float, y2: Float) {
        p.moveTo(x1, y1); p.lineTo(tx, ty); p.lineTo(x2, y2)
    }

    private fun mirrored(p: Path): Path {
        val m = Matrix(); m.setScale(-1f, 1f, 50f, 0f)
        return Path(p).also { it.transform(m) }
    }

    private fun leftTurn(): Path = Path().apply {
        moveTo(60f, 95f); lineTo(60f, 55f); quadTo(60f, 25f, 30f, 25f); lineTo(12f, 25f)
        head(this, 32f, 5f, 12f, 25f, 32f, 45f)
    }

    private fun slightLeft(): Path = Path().apply {
        moveTo(64f, 95f); lineTo(64f, 62f); lineTo(34f, 32f)
        head(this, 34f, 58f, 34f, 32f, 60f, 32f)
    }

    private fun uturnLeft(): Path = Path().apply {
        moveTo(72f, 95f); lineTo(72f, 48f)
        arcTo(RectF(24f, 24f, 72f, 72f), 0f, -180f)  // over the top, counter-clockwise, ends at (24,48)
        lineTo(24f, 82f)
        head(this, 4f, 62f, 24f, 82f, 44f, 62f)
    }

    private fun roundabout(c: Command, d: RoundDir): Pair<Path, PointF> {
        val p = Path()
        p.addCircle(50f, 52f, 24f, Path.Direction.CW)
        if (c == Command.ROUNDABOUT_ENTER) { p.moveTo(50f, 98f); p.lineTo(50f, 76f) }  // entry stub from the bottom
        val dir = if (c == Command.ROUNDABOUT_EXIT && d == RoundDir.UNKNOWN) RoundDir.STRAIGHT else d
        when (dir) {
            RoundDir.LEFT -> { p.moveTo(26f, 52f); p.lineTo(4f, 52f); head(p, 14f, 40f, 4f, 52f, 14f, 64f) }
            RoundDir.RIGHT -> { p.moveTo(74f, 52f); p.lineTo(96f, 52f); head(p, 86f, 40f, 96f, 52f, 86f, 64f) }
            RoundDir.STRAIGHT -> { p.moveTo(50f, 28f); p.lineTo(50f, 4f); head(p, 38f, 16f, 50f, 4f, 62f, 16f) }
            // Unknown exit: show only the circular movement (counter-clockwise), never a guessed exit.
            RoundDir.UNKNOWN -> head(p, 56f, 20f, 46f, 28f, 56f, 36f)
        }
        return p to PointF(50f, 52f)
    }

    private fun build(c: Command, d: RoundDir): Shape {
        var ring: PointF? = null
        val path: Path = when (c) {
            Command.STRAIGHT -> Path().apply {
                moveTo(50f, 95f); lineTo(50f, 12f); head(this, 28f, 34f, 50f, 12f, 72f, 34f)
            }
            Command.LEFT -> leftTurn()
            Command.RIGHT -> mirrored(leftTurn())
            Command.SLIGHT_LEFT -> slightLeft()
            Command.SLIGHT_RIGHT -> mirrored(slightLeft())
            Command.UTURN_LEFT -> uturnLeft()
            Command.UTURN_RIGHT -> mirrored(uturnLeft())
            Command.ROUNDABOUT_ENTER, Command.ROUNDABOUT_EXIT -> roundabout(c, d).also { ring = it.second }.first
        }
        val b = RectF()
        path.computeBounds(b, true)
        b.inset(-STROKE / 2f, -STROKE / 2f)
        return Shape(path, b, ring)
    }
}
