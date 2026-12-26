package com.phlox.tvwebbrowser.widgets.cursor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF

/** Shared high-contrast TV cursor, purely visual; input semantics are unchanged. */
class CursorRenderer(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    enum class Grab { NONE, DRAG, SCROLL }
    fun draw(canvas: Canvas, position: PointF, pressed: Boolean, grab: Grab, radiusMultiplier: Float) {
        val x = position.x
        val y = position.y
        val radius = if (grab != Grab.NONE) 24f * density else (if (pressed) 8f else 10f * radiusMultiplier.coerceIn(1f, 2f)) * density
        paint.style = Paint.Style.FILL
        paint.color = if (grab != Grab.NONE) 0x33000000 else 0x66000000
        canvas.drawCircle(x, y + 2f * density, radius + (if (grab != Grab.NONE) 1f else 2f) * density, paint)
        paint.color = if (grab != Grab.NONE) 0xe62d2d2d.toInt() else 0xeef5f8ff.toInt()
        canvas.drawCircle(x, y, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (grab != Grab.NONE) 1f else 1.5f) * density
        paint.color = if (grab != Grab.NONE) 0xffd0d0d0.toInt() else 0xff24364a.toInt()
        canvas.drawCircle(x, y, radius, paint)
        if (grab == Grab.NONE) return
        paint.strokeWidth = 2.6f * density
        paint.color = Color.WHITE
        for (i in 0..3) {
            val dx = SIDES_X[i]
            val dy = SIDES_Y[i]
            val tip = radius * .72f
            val base = radius * .48f
            val wing = radius * .18f
            val tx = x + dx * tip
            val ty = y + dy * tip
            val bx = x + dx * base
            val by = y + dy * base
            canvas.drawLine(x + dx * radius * .30f, y + dy * radius * .30f, tx, ty, paint)
            canvas.drawLine(bx - dy * wing, by + dx * wing, tx, ty, paint)
            canvas.drawLine(bx + dy * wing, by - dx * wing, tx, ty, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = 0xffa1c4ed.toInt()
        canvas.drawCircle(x, y, 1.8f * density, paint)
    }
    private companion object {
        val SIDES_X = floatArrayOf(0f, 1f, 0f, -1f)
        val SIDES_Y = floatArrayOf(-1f, 0f, 1f, 0f)
    }
}
