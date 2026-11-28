package com.dsh.sy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.cos
import kotlin.math.sin

/**
 * 液态玻璃的背景层：几团柔和的色雾（纯代码绘制，不依赖图片）。
 * 玻璃面板直接把它重绘到自己的画布上，于是能"透"出后面的颜色。
 */
class AuroraBackground @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val baseColor = ContextCompat.getColor(context, R.color.aurora_base)

    private val blobs = intArrayOf(
        ContextCompat.getColor(context, R.color.aurora_1),
        ContextCompat.getColor(context, R.color.aurora_2),
        ContextCompat.getColor(context, R.color.aurora_3)
    )

    /** 色雾的相位：固定值（玻璃面板要采样这张背景，动画会让快照失效） */
    private val phase = 0.9f

    /** 柔光斜带：大尺度、边缘渐变，看不出"花纹"，但提供了可被折射放大的明暗 */
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.aurora_streak)
    }

    private val streakPeriod = 130f * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(baseColor)

        val w = width.toFloat()
        val h = height.toFloat()
        val r = maxOf(w, h) * 0.62f

        // 三团色雾各自绕不同节奏漂浮
        drawBlob(canvas, blobs[0],
            w * 0.16f + sin(phase) * w * 0.10f,
            h * 0.12f + cos(phase) * h * 0.05f,
            r)

        drawBlob(canvas, blobs[1],
            w * 0.94f + cos(phase * 0.8f) * w * 0.08f,
            h * 0.36f + sin(phase * 0.6f) * h * 0.08f,
            r * 0.88f)

        drawBlob(canvas, blobs[2],
            w * 0.28f + sin(phase * 0.7f + 1.2f) * w * 0.12f,
            h * 0.94f + cos(phase * 0.9f) * h * 0.05f,
            r * 1.05f)

        drawStreaks(canvas, w, h)
    }

    /**
     * 斜向柔光带：用 REPEAT 的渐变实现，条纹边缘是渐变的，不会出现硬边。
     * 玻璃的折射环带与导航镜片会把这几道明暗放大/错位，于是"玻璃后面有东西"看得出来。
     */
    private fun drawStreaks(canvas: Canvas, w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return

        val shader = LinearGradient(
            0f, 0f, streakPeriod, 0f,
            intArrayOf(Color.TRANSPARENT, streakPaint.color, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.REPEAT
        )

        streakPaint.shader = shader

        canvas.save()
        canvas.rotate(-22f, w / 2f, h / 2f)
        canvas.translate(w / 2f, h / 2f)
        canvas.drawRect(-2f * w, -2f * h, 2f * w, 2f * h, streakPaint)
        canvas.restore()

        streakPaint.shader = null
    }

    private fun drawBlob(canvas: Canvas, color: Int, cx: Float, cy: Float, radius: Float) {
        paint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(color, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
    }
}
