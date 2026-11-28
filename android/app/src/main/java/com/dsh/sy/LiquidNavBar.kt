package com.dsh.sy

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.min

/**
 * 液态玻璃导航条。
 *
 * 交互：**按下即进入拖动**，选中胶囊变成一枚"玻璃透镜"，跟着手指滑；
 * 镜片里是**放大的背景 + 放大的图标文字**，所以能看到它们被撑开、边缘发亮 ——
 * 就像把一块凸透镜压在导航条上。松手后镜片弹到最近的项并切页。
 */
class LiquidNavBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : View(context, attrs, defStyle) {

    /** 背景来源（用来在镜片里放大） */
    var backdrop: AuroraBackground? = null
        set(value) {
            field = value
            invalidate()
        }

    /** 底下的页面容器：镜片里要把它一起放大，玻璃也才能"透"出真实内容 */
    var content: View? = null

    /** 选中项变化 */
    var onSelected: ((Int) -> Unit)? = null

    private data class Item(val icon: Int, val label: Int)

    private val items = listOf(
        Item(R.drawable.ic_nav_beast, R.string.tab_beast),
        Item(R.drawable.ic_nav_hash, R.string.tab_hash),
        Item(R.drawable.ic_nav_file, R.string.tab_file),
        Item(R.drawable.ic_nav_code, R.string.tab_code),
        Item(R.drawable.ic_nav_radix, R.string.tab_radix)
    )

    private val icons: List<Drawable> =
        items.map { ContextCompat.getDrawable(context, it.icon)!! }

    private val labels: List<String> =
        items.map { context.getString(it.label) }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private val corner   = dp(26f)
    private val lensW    = dp(78f)      // 镜片宽
    private val lensH    = dp(58f)      // 镜片高
    private val iconSize = dp(21f)
    private val labelGap = dp(3f)

    private val bgZoom   = 1.35f        // 背景在镜片里的放大倍率（折射强度）
    private val itemZoom = 1.16f        // 图标文字的放大倍率（太大会被镜片边界裁掉）

    private val colSelected   = ContextCompat.getColor(context, R.color.primary)
    private val colUnselected = ContextCompat.getColor(context, R.color.on_surface_variant)

    private val strokeTop  = ContextCompat.getColor(context, R.color.glass_stroke_top)
    private val strokeBot  = ContextCompat.getColor(context, R.color.glass_stroke_bottom)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(11f)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val barFillTop = ContextCompat.getColor(context, R.color.bar_fill_top)
    private val barFillBottom = ContextCompat.getColor(context, R.color.bar_fill_bottom)
    private val lensFill = ContextCompat.getColor(context, R.color.lens_fill_top)
    private val lensFillBottom = ContextCompat.getColor(context, R.color.lens_fill_bottom)
    private val lensRimTop = ContextCompat.getColor(context, R.color.lens_rim_top)
    private val lensRimBottom = ContextCompat.getColor(context, R.color.lens_rim_bottom)

    private val clip = Path()
    private val lensClip = Path()
    private val tmpRect = RectF()
    private val shadowRect = RectF()
    private val loc = IntArray(2)
    private val bgLoc = IntArray(2)

    private var selected = 0

    /** 镜片中心 x */
    private var lensX = 0f

    /** 镜片缩放（按下时略微鼓起） */
    private var lensScale = 1f

    private var lastTouchX = 0f
    private var dragging = false

    private var anim: ValueAnimator? = null
    private var scaleAnim: ValueAnimator? = null

    init {
        setWillNotDraw(false)

        // 不用 elevation：系统阴影画在半透明玻璃底下会透出来发灰，
        // 改为自己画一层在胶囊外面的柔和阴影
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, corner)
            }
        }
        elevation = 0f
    }

    /**
     * 底部内侧压深一点点，让玻璃有厚度。
     *
     * 注意不能用 elevation / 外部阴影：胶囊本身是半透明的，画在它底下的阴影会
     * 直接透上来，整块发灰。
     */
    private fun drawBottomShade(canvas: Canvas) {
        fillPaint.shader = LinearGradient(
            0f, height * 0.5f, 0f, height.toFloat(),
            Color.TRANSPARENT, 0x1F000000, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        fillPaint.shader = null
    }

    // ---------------------------------------------------------------- 布局

    private fun itemWidth(): Float = if (items.isEmpty()) width.toFloat() else width / items.size.toFloat()

    private fun itemCenter(index: Int): Float = itemWidth() * (index + 0.5f)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)

        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), corner, corner, Path.Direction.CW)

        if (lensX == 0f) lensX = itemCenter(selected)
    }

    /** 外部（ViewPager 翻页）同步选中项 */
    fun setCurrent(index: Int, animate: Boolean = true) {
        if (index !in items.indices) return

        selected = index
        val target = itemCenter(index)

        if (animate && width > 0) slideTo(target) else {
            lensX = target
            invalidate()
        }
    }

    // ---------------------------------------------------------------- 触摸

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                lastTouchX = event.x
                parent?.requestDisallowInterceptTouchEvent(true)
                animateScale(1.10f)
                moveLens(event.x)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    // 轻微阻尼，指哪跟哪，但不越界
                    moveLens(event.x)
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false

                dragging = false
                animateScale(1f)

                val index = nearestIndex(event.x)
                selected = index

                slideTo(itemCenter(index))
                onSelected?.invoke(index)

                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun moveLens(x: Float) {
        val half = lensW * lensScale / 2f
        lensX = x.coerceIn(half, width - half)
        invalidate()
    }

    private fun nearestIndex(x: Float): Int {
        var best = 0
        var bestD = Float.MAX_VALUE

        for (i in items.indices) {
            val d = abs(itemCenter(i) - x)
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }

    private fun slideTo(target: Float) {
        anim?.cancel()

        anim = ValueAnimator.ofFloat(lensX, target).apply {
            duration = 260
            interpolator = OvershootInterpolator(1.15f)
            addUpdateListener {
                lensX = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateScale(target: Float) {
        scaleAnim?.cancel()

        scaleAnim = ValueAnimator.ofFloat(lensScale, target).apply {
            duration = 160
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                lensScale = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return

        // 1) 玻璃底：
        //    · 把色雾以半透明叠回来 → 玻璃后面还有环境色，不会变成一块灰白
        //    · 底下真实的页面内容（文字、按钮）仍从这层下面透出来
        canvas.save()
        canvas.clipPath(clip)

        val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * 0.42f).toInt())
        drawBackdrop(canvas, 1f, lensX, height / 2f)
        canvas.restoreToCount(layer)

        drawBarTint(canvas)
        drawBottomShade(canvas)
        canvas.restore()

        // 2) 图标与文字
        drawItems(canvas)

        // 3) 液态透镜
        drawLens(canvas)

        // 4) 外圈高光
        drawRim(canvas, 0f, 0f, width.toFloat(), height.toFloat(), corner, dp(1.2f))
    }

    /** 背景：直接把它画进自己的画布（同一坐标系平移） */
    private fun drawBackdrop(canvas: Canvas, scale: Float, pivotX: Float, pivotY: Float) {
        val bg = backdrop ?: return

        getLocationInWindow(loc)
        bg.getLocationInWindow(bgLoc)

        canvas.save()
        if (scale != 1f) canvas.scale(scale, scale, pivotX, pivotY)
        canvas.translate((bgLoc[0] - loc[0]).toFloat(), (bgLoc[1] - loc[1]).toFloat())
        bg.draw(canvas)
        canvas.restore()
    }

    private fun drawBarTint(canvas: Canvas) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            barFillTop, barFillBottom, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        fillPaint.shader = null
    }

    /** 把页面内容画进来（镜片里用它做放大） */
    private fun drawContent(canvas: Canvas, scale: Float, pivotX: Float, pivotY: Float) {
        val c = content ?: return

        getLocationInWindow(loc)
        c.getLocationInWindow(bgLoc)

        canvas.save()
        if (scale != 1f) canvas.scale(scale, scale, pivotX, pivotY)
        canvas.translate((bgLoc[0] - loc[0]).toFloat(), (bgLoc[1] - loc[1]).toFloat())
        c.draw(canvas)
        canvas.restore()
    }

    /** 图标 + 文字；离镜片越近越"选中色" */
    private fun drawItems(canvas: Canvas) {
        val top = (height - iconSize - labelGap - textPaint.textSize) / 2f
        val labelBase = top + iconSize + labelGap - textPaint.fontMetrics.top

        for (i in items.indices) {
            val cx = itemCenter(i)

            // 与镜片的接近程度 → 颜色插值
            val reach = lensW * 0.75f
            val t = (1f - min(1f, abs(cx - lensX) / reach)).coerceIn(0f, 1f)
            val boost = if (i == selected) 0.35f else 0f
            val k = (t + boost).coerceAtMost(1f)

            val color = blend(colUnselected, colSelected, k)

            val icon = icons[i]
            icon.setTint(color)
            icon.setBounds(
                (cx - iconSize / 2).toInt(), top.toInt(),
                (cx + iconSize / 2).toInt(), (top + iconSize).toInt()
            )
            icon.draw(canvas)

            textPaint.color = color
            canvas.drawText(labels[i], cx, labelBase, textPaint)
        }
    }

    /** 液态透镜：给镜片内重画一份放大的背景与内容 */
    private fun drawLens(canvas: Canvas) {
        val cx = lensX
        val cy = height / 2f
        val w = lensW * lensScale
        val h = lensH * lensScale

        tmpRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)

        // 透镜的浮动投影（比导航条本身高一层，才像"浮起来"）
        shadowPaint.color = 0x40000000
        shadowPaint.maskFilter = BlurMaskFilter(dp(7f), BlurMaskFilter.Blur.NORMAL)
        shadowRect.set(tmpRect)
        shadowRect.offset(0f, dp(3.5f))
        canvas.drawRoundRect(shadowRect, h / 2f, h / 2f, shadowPaint)
        shadowPaint.maskFilter = null

        lensClip.reset()
        lensClip.addRoundRect(tmpRect, h / 2f, h / 2f, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(lensClip)

        // 放大的背景（这就是"折射"的来源）；先铺一层不透明的底，把镜片下
        // 未放大的内容盖掉，否则会看到重影
        drawBackdrop(canvas, bgZoom, cx, cy)

        // 页面内容也跟着放大
        drawContent(canvas, bgZoom, cx, cy)

        // 放大的图标文字
        canvas.save()
        canvas.scale(itemZoom, itemZoom, cx, cy)
        drawItems(canvas)
        canvas.restore()

        // 透镜本身的一层高光染色（上亮下透）
        fillPaint.shader = LinearGradient(
            cx, cy - h / 2f, cx, cy + h / 2f,
            lensFill, lensFillBottom,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(tmpRect, fillPaint)
        fillPaint.shader = null

        canvas.restore()

        // 透镜边缘高光（上亮下暗，但底边仍留一圈亮边才像玻璃）
        rimPaint.shader = LinearGradient(
            cx, cy - h / 2f, cx, cy + h / 2f,
            lensRimTop, lensRimBottom, Shader.TileMode.CLAMP
        )
        rimPaint.strokeWidth = dp(1.5f)
        canvas.drawRoundRect(tmpRect, h / 2f, h / 2f, rimPaint)

        // 内圈再压一道极淡的副高光
        rimPaint.strokeWidth = dp(0.6f)
        rimPaint.alpha = 120
        canvas.drawRoundRect(
            RectF(tmpRect.left + dp(1.5f), tmpRect.top + dp(1.5f), tmpRect.right - dp(1.5f), tmpRect.bottom - dp(1.5f)),
            h / 2f - dp(1.5f), h / 2f - dp(1.5f), rimPaint
        )

        rimPaint.alpha = 255
        rimPaint.shader = null
    }

    private fun drawRim(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, radius: Float, sw: Float) {
        rimPaint.strokeWidth = sw
        rimPaint.shader = LinearGradient(
            0f, t, 0f, b,
            strokeTop, strokeBot, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(RectF(l + sw / 2, t + sw / 2, r - sw / 2, b - sw / 2), radius, radius, rimPaint)
        rimPaint.shader = null
    }

    private fun blend(from: Int, to: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * k).toInt()
        val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * k).toInt()
        val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * k).toInt()
        val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * k).toInt()
        return Color.argb(a, r, g, b)
    }
}
