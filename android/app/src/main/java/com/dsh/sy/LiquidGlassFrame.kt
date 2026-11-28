package com.dsh.sy

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.core.content.ContextCompat

/**
 * 液态玻璃容器（对照 Apple Liquid Glass 的三个特征）：
 *
 * 1. **边缘折射**：中间不放大、只弯边缘 —— 背景整体画一份做底，再画一份放大的、
 *    仅裁剪到四周环带内（环带 = 圆角矩形 evenOdd 挖掉内缩一圈），边缘于是有"玻璃鼓起"感；
 * 2. **边缘高光**：内外两道描边（上亮下暗），配合系统 elevation 的浮动阴影；
 * 3. **通透度**：玻璃本体只是一层很淡的渐变染色，背景（含点阵细节）透过来，
 *    所以能看出"玻璃后面是什么"。
 *
 * 实现上不截屏、不建离屏位图，直接把背景 View 画进本面板的画布（两者同一坐标系，
 * 平移即可），全程在硬件画布上完成，性能与保真度都更稳。
 */
class LiquidGlassFrame @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : FrameLayout(context, attrs, defStyle) {

    /** 背景来源，Activity 里注入 */
    var backdrop: AuroraBackground? = null
        set(value) {
            field = value
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val corner   = dp(26f)   // 圆角
    private val band     = dp(12f)   // 折射环带宽度
    private val refractK = 1.35f     // 环带放大倍率（越大边缘"鼓"得越明显）

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val clip = Path()
    private val ring = Path()

    private val fillTop    = ContextCompat.getColor(context, R.color.glass_fill_top)
    private val fillBottom = ContextCompat.getColor(context, R.color.glass_fill_bottom)
    private val strokeTop  = ContextCompat.getColor(context, R.color.glass_stroke_top)
    private val strokeBot  = ContextCompat.getColor(context, R.color.glass_stroke_bottom)

    init {
        setWillNotDraw(false)

        // 圆角轮廓 + elevation：交给系统画浮动阴影
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, corner)
            }
        }
        elevation = dp(9f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildPaths()
    }

    private fun buildPaths() {
        if (width == 0 || height == 0) return

        clip.reset()
        clip.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            corner, corner, Path.Direction.CW
        )

        ring.reset()
        ring.fillType = Path.FillType.EVEN_ODD
        ring.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            corner, corner, Path.Direction.CW
        )

        val inR = (corner - band).coerceAtLeast(dp(4f))
        ring.addRoundRect(
            RectF(band, band, width - band, height - band),
            inR, inR, Path.Direction.CW
        )
    }

    override fun onDraw(canvas: Canvas) {
        val bg = backdrop ?: return
        if (width == 0 || height == 0) return
        if (clip.isEmpty) buildPaths()

        // 本控件左上角在背景控件坐标系里的位置
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val bgLoc = IntArray(2)
        bg.getLocationInWindow(bgLoc)

        val ox = (loc[0] - bgLoc[0]).toFloat()
        val oy = (loc[1] - bgLoc[1]).toFloat()

        canvas.save()
        canvas.clipPath(clip)

        // 底：背景原样透过来
        canvas.save()
        canvas.translate(-ox, -oy)
        bg.draw(canvas)
        canvas.restore()

        // 边缘折射：同一背景放大一圈，只画在环带里
        canvas.save()
        canvas.clipPath(ring)
        canvas.scale(
            refractK, refractK,
            ox + width / 2f, oy + height / 2f
        )
        canvas.translate(-ox, -oy)
        bg.draw(canvas)
        canvas.restore()

        // 玻璃染色：上亮下透，压住一点背景才像"有厚度的玻璃"
        paint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            fillTop, fillBottom, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        canvas.restore()

        drawRims(canvas)
    }

    /** 边缘高光：外圈亮、内圈一道更暗的副高光 */
    private fun drawRims(canvas: Canvas) {
        val sw = dp(1.2f)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sw
        paint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            strokeTop, strokeBot, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(
            RectF(sw / 2, sw / 2, width - sw / 2, height - sw / 2),
            corner, corner, paint
        )

        paint.strokeWidth = dp(0.6f)
        paint.alpha = 110
        canvas.drawRoundRect(
            RectF(sw + dp(2f), sw + dp(2f), width - sw - dp(2f), height - sw - dp(2f)),
            corner - dp(2f), corner - dp(2f), paint
        )

        paint.alpha = 255
        paint.shader = null
        paint.style = Paint.Style.FILL
    }
}
