package com.vicino

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

internal class SignalChart(ctx: Context): View(ctx) {
    private val points = ArrayList<Pair<Long, Float>>()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var end = 0L
    private val accent = ctx.colors().primary
    fun update(now: Long, time: Long, value: Float?) {
        end = now
        if (!ScanHub.scanning) points.clear()
        if (value != null && time > 0 && points.lastOrNull()?.first != time) points.add(time to value)
        points.removeAll { now-it.first > 30000L }
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val scale = resources.displayMetrics.density
        brush.color = accent
        brush.alpha = 40
        brush.strokeWidth = scale
        for (i in 1..3) canvas.drawLine(0f,height*i/4f,width.toFloat(),height*i/4f,brush)
        brush.alpha = 255
        brush.strokeWidth = scale*2
        var px = 0f
        var py = 0f
        var last = 0L
        for ((time,rssi) in points) {
            val x = width*(1f-(end-time)/30000f)
            val y = height*((-rssi-20f)/90f).coerceIn(0.03f,0.97f)
            if (last > 0 && time-last < 3000L) canvas.drawLine(px,py,x,y,brush)
            canvas.drawCircle(x,y,scale*2,brush)
            px=x
            py=y
            last=time
        }
    }
}
