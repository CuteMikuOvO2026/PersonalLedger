package com.example.personalledger

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.min
import kotlin.math.roundToInt

/** 玻璃材质用到的颜色集合（全部来自 values / values-night 令牌）。 */
internal class GlassColors(
    val flat: Int,
    val flatStroke: Int,
    val tint: Int,
    val tintPressed: Int,
    val tintHover: Int,
    val border: Int,
    val highlight: Int
)

/**
 * 一种强度档位的绘制参数，由 [LiquidGlass.Intensity] 翻译而来。
 *
 * 之所以把这些值做成数据而不是在 draw 里写死：标题栏需要压住整屏文字，卡片只需要一层薄雾，
 * 小尺寸胶囊再用同样的边框就会显得像塑料。集中成一份参数，改质感只改一处。
 */
internal class GlassProfile(
    /** 色层 alpha 缩放系数（叠加在 tint 令牌自身 alpha 之上）。 */
    val tintAlpha: Float,
    val borderWidthPx: Float,
    val highlightWidthPx: Float
)

/**
 * Liquid Glass 的背景绘制层。
 *
 * 三层结构（从下到上）：
 * 1. 半透明填充（[fillColor]）—— 让后方内容以恒定比例透出；
 * 2. 半透明白色色层（按压 / 悬停时提高）；
 * 3. 半透明白边 + 顶部渐隐高光。
 *
 * 文字与图标是 View 的子项，绘制在背景之上，永远不参与透明。
 *
 * **为什么不做窗口快照模糊**
 * 早期版本在静止时截取窗口背景做软件高斯模糊、滚动时改用半透明遮罩，
 * 结果是同一块底栏在「静止 / 滑动」之间透明度会明显跳变，用户直接感知为闪动。
 * 现在统一走半透明遮罩：观感恒定，也不再需要每帧截屏 + 模糊的开销。
 *
 * 降级模式（[flatten]）：降低透明度开关、低电量或关闭动画时，
 * 改画不透明实体面，保证正文可读。
 */
class GlassBackgroundDrawable internal constructor(
    private val cornerRadiusPx: Float,
    private val density: Float,
    private val colors: GlassColors,
    private val profile: GlassProfile,
    /** 半透明填充色：chrome 用较实的一档，内容面用更薄的一档。 */
    private val fillColor: Int,
    private val flatten: Boolean
) : Drawable() {

    private val path = Path()
    private val boundsRect = RectF()
    private val rimRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private var pressed = false
    private var hovered = false

    /**
     * 由 [LiquidGlass] 的触摸反馈驱动。
     *
     * 底部导航的点击目标在子项上，父容器的 drawableState 不会进入 pressed，
     * 因此需要一个独立的覆盖位来点亮按压色层。
     */
    private var pressedOverride = false

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty) return

        val radius = min(cornerRadiusPx, min(bounds.width(), bounds.height()) / 2f)
        boundsRect.set(
            bounds.left.toFloat(),
            bounds.top.toFloat(),
            bounds.right.toFloat(),
            bounds.bottom.toFloat()
        )
        path.reset()
        path.addRoundRect(boundsRect, radius, radius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(path)

        // 降级时用不透明实体面，否则恒定画半透明填充 + 色层。
        fillPaint.color = if (flatten) colors.flat else fillColor
        canvas.drawRect(boundsRect, fillPaint)
        tintPaint.color = currentTint()
        canvas.drawRect(boundsRect, tintPaint)

        canvas.restore()
        drawRim(canvas, radius)
    }

    /** 内侧高光 + 半透明边框。 */
    private fun drawRim(canvas: Canvas, radius: Float) {
        rimRect.set(boundsRect)
        rimRect.inset(0.75f * density, 0.75f * density)

        borderPaint.strokeWidth = profile.borderWidthPx
        borderPaint.color = if (flatten) colors.flatStroke else colors.border
        canvas.drawRoundRect(rimRect, radius, radius, borderPaint)

        highlightPaint.strokeWidth = profile.highlightWidthPx
        highlightPaint.shader = LinearGradient(
            rimRect.left,
            rimRect.top,
            rimRect.left,
            rimRect.top + rimRect.height() * 0.55f,
            colors.highlight,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rimRect, radius, radius, highlightPaint)
        highlightPaint.shader = null
    }

    fun setPressedOverride(value: Boolean) {
        if (pressedOverride == value) return
        pressedOverride = value
        invalidateSelf()
    }

    /** 按强度缩放令牌自身的 alpha，得到当前档位的色层浓度。 */
    private fun scaledTint(color: Int): Int {
        val alpha = (Color.alpha(color) * profile.tintAlpha).roundToInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun currentTint(): Int = scaledTint(
        when {
            pressedOverride || pressed -> colors.tintPressed
            hovered -> colors.tintHover
            else -> colors.tint
        }
    )

    override fun getOutline(outline: Outline) {
        val bounds = bounds
        if (bounds.isEmpty) {
            outline.setEmpty()
            return
        }
        val radius = min(cornerRadiusPx, min(bounds.width(), bounds.height()) / 2f)
        outline.setRoundRect(bounds, radius)
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val newPressed = state.contains(android.R.attr.state_pressed)
        val newHovered = state.contains(android.R.attr.state_hovered)
        if (newPressed == pressed && newHovered == hovered) return false
        pressed = newPressed
        hovered = newHovered
        invalidateSelf()
        return true
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
