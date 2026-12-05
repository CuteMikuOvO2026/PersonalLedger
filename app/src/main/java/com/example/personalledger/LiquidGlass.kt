package com.example.personalledger

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Outline
import android.os.PowerManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat

/**
 * Liquid Glass 的统一入口。
 *
 * 材质分三档（[Intensity]），由控件「背后有没有可读正文」决定：
 * - [Intensity.Bold]：标题栏、底部导航、输入坞。背后是正文或需要压住整屏，色层最重；
 * - [Intensity.Regular]：内容卡片。正文浮在页面上，背后通常是纯色底，薄一些；
 * - [Intensity.Thin]：轻量胶囊、气泡、内嵌分段控件。只求一层薄雾，不抢内容。
 *
 * 承载方式分两类：
 * - **chrome 玻璃**（标题栏 / 底栏 / 输入坞）：压在滚动内容之上，用较实的半透明底，
 *   保证文字在任意背景上都清晰；
 * - **内容面玻璃**（卡片 / 气泡 / 胶囊 / 分段容器）：背后只有页面的环境光渐变，
 *   用更薄的半透明底，让环境光透出来。
 *
 * **透明度恒定**：两种模式都只画半透明遮罩，不截取窗口背景做模糊，
 * 因此静止与滑动时的观感完全一致，不会出现「一滑就变透」的跳变。
 * 早期版本靠静止截屏模糊 + 滚动遮罩两套模式，实测透明度会明显跳变，已移除。
 *
 * 降级策略统一在 [shouldFlatten]：降低透明度开关、低电量、关闭动画时，
 * 全部玻璃退回不透明实体面，保证可读性。
 */
object LiquidGlass {

    /** 玻璃材质的强度档位。数值越大，色层、边框与高光越明显。 */
    enum class Intensity {
        /** 薄雾：轻量胶囊、气泡、内嵌分段容器。 */
        Thin,

        /** 常规：内容卡片、图表卡。 */
        Regular,

        /** 厚重：标题栏、底部导航、输入坞。 */
        Bold
    }

    /**
     * 把一个 View 变成玻璃控件。
     *
     * @param cornerRadiusDp 圆角半径（dp）。
     * @param elevationDp 外阴影高度（dp），由 View elevation + 圆角 outline 绘制。
     * @param pressFeedback 是否启用「按压内发光 + 轻微缩放」。
     * @param intensity 材质强度档位。
     */
    @JvmOverloads
    fun attach(
        view: View,
        cornerRadiusDp: Float,
        elevationDp: Float = 6f,
        pressFeedback: Boolean = false,
        intensity: Intensity = Intensity.Regular
    ): GlassBackgroundDrawable {
        val context = view.context
        val density = view.resources.displayMetrics.density
        val flatten = shouldFlatten(context)
        val cornerPx = cornerRadiusDp * density

        val drawable = GlassBackgroundDrawable(
            cornerRadiusPx = cornerPx,
            density = density,
            colors = colorsOf(context),
            profile = profileOf(intensity, density),
            fillColor = ContextCompat.getColor(context, R.color.glass_chrome_fill),
            flatten = flatten
        )

        view.background = drawable
        view.clipToOutline = false
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(target: View, outline: Outline) {
                outline.setRoundRect(0, 0, target.width, target.height, cornerPx)
            }
        }
        view.elevation = elevationDp * density

        if (pressFeedback) {
            // clickable 保证 ACTION_UP/CANCEL 能完整回调，避免按一下后卡在缩小状态。
            view.isClickable = true
            installPressFeedback(view, drawable, animate = !flatten)
        }

        return drawable
    }

    /**
     * 给没有窗口快照的控件挂上「静态玻璃」。
     *
     * 玻璃现在完全不依赖窗口快照，因此 [attach] 与 [attachStatic] 的绘制路径一致，
     * 唯一的差别是填充浓度：独立窗口（对话框 / 弹出菜单 / 底部面板）背后往往是深色遮罩，
     * 需要更实的一档；内容面只需要一层薄雾。
     *
     * @param windowSurface true 表示独立窗口（填充更实），false 表示内容面（更薄）。
     * @param fillColorRes 覆盖底层填充色；不传则按 [windowSurface] 取默认令牌。
     */
    fun attachStatic(
        view: View,
        cornerRadiusDp: Float,
        elevationDp: Float = 0f,
        intensity: Intensity = Intensity.Regular,
        windowSurface: Boolean = true,
        fillColorRes: Int? = null
    ): GlassBackgroundDrawable {
        val context = view.context
        val density = view.resources.displayMetrics.density

        val fill = fillColorRes?.let { ContextCompat.getColor(context, it) }
            ?: ContextCompat.getColor(
                context,
                if (windowSurface) R.color.glass_window_fill else R.color.glass_surface_fill
            )

        val drawable = GlassBackgroundDrawable(
            cornerRadiusPx = cornerRadiusDp * density,
            density = density,
            colors = colorsOf(context),
            profile = profileOf(intensity, density),
            fillColor = fill,
            flatten = shouldFlatten(context)
        )

        view.background = drawable
        view.clipToOutline = false
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(target: View, outline: Outline) {
                outline.setRoundRect(
                    0,
                    0,
                    target.width,
                    target.height,
                    cornerRadiusDp * density
                )
            }
        }
        if (elevationDp > 0f) {
            view.elevation = elevationDp * density
        }
        return drawable
    }

    /** 给内容面玻璃挂静态玻璃（卡片 / 图表卡 / 分段容器）。 */
    fun attachSurface(
        view: View,
        cornerRadiusDp: Float,
        intensity: Intensity = Intensity.Regular,
        fillColorRes: Int? = null
    ): GlassBackgroundDrawable = attachStatic(
        view = view,
        cornerRadiusDp = cornerRadiusDp,
        intensity = intensity,
        windowSurface = false,
        fillColorRes = fillColorRes
    )

    /** 是否应把玻璃降级为实体面。 */
    fun shouldFlatten(context: Context): Boolean {
        if (ThemeSettings.isReducedTransparencyEnabled(context)) return true
        return try {
            val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (power?.isPowerSaveMode == true) {
                true
            } else {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) <= 0f
            }
        } catch (_: Throwable) {
            false
        }
    }

    // 这个触摸监听器只做「视觉反馈」：不消费事件，也不改变点击语义。
    // 真正的点击仍由控件自己的 OnClickListener / 子项 Tab 处理，
    // 因此不需要在这里调用 performClick（调用反而会触发重复点击）。
    @SuppressLint("ClickableViewAccessibility")
    private fun installPressFeedback(
        view: View,
        drawable: GlassBackgroundDrawable,
        animate: Boolean
    ) {
        val listener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    drawable.setPressedOverride(true)
                    if (animate) {
                        view.animate()
                            .scaleX(PRESSED_SCALE)
                            .scaleY(PRESSED_SCALE)
                            .setDuration(90L)
                            .setInterpolator(DecelerateInterpolator())
                            .start()
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    drawable.setPressedOverride(false)
                    if (animate) {
                        view.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(150L)
                            .setInterpolator(DecelerateInterpolator())
                            .start()
                    }
                }
            }
            // 返回 false：不拦截子项自己的点击 / ripple。
            false
        }

        view.setOnTouchListener(listener)
        if (view is ViewGroup) {
            // 底部导航的触摸目标是子项（Tab），父容器收不到手势，
            // 因此把同一个反馈挂到可点击的子项上。
            view.post { bindTouchFeedback(view, listener) }
        }
    }

    private fun bindTouchFeedback(group: ViewGroup, listener: View.OnTouchListener) {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child.isClickable) {
                child.setOnTouchListener(listener)
            }
            if (child is ViewGroup) {
                bindTouchFeedback(child, listener)
            }
        }
    }

    private fun colorsOf(context: Context): GlassColors = GlassColors(
        flat = ContextCompat.getColor(context, R.color.glass_flat),
        flatStroke = ContextCompat.getColor(context, R.color.glass_flat_stroke),
        tint = ContextCompat.getColor(context, R.color.glass_tint),
        tintPressed = ContextCompat.getColor(context, R.color.glass_tint_pressed),
        tintHover = ContextCompat.getColor(context, R.color.glass_tint_hover),
        border = ContextCompat.getColor(context, R.color.glass_border),
        highlight = ContextCompat.getColor(context, R.color.glass_highlight)
    )

    /**
     * 把强度档位翻译成绘制参数。
     *
     * 文字永远绘制在玻璃之上，因此这里只调「材质本身」的浓淡：
     * 色层覆盖、边框粗细。Thin 档刻意把边框压到 0.8dp，
     * 避免小尺寸胶囊出现一圈厚重的塑料边。
     */
    private fun profileOf(intensity: Intensity, density: Float): GlassProfile = when (intensity) {
        Intensity.Thin -> GlassProfile(
            tintAlpha = 0.62f,
            borderWidthPx = 0.8f * density,
            highlightWidthPx = 0.9f * density
        )

        Intensity.Regular -> GlassProfile(
            tintAlpha = 0.82f,
            borderWidthPx = 1.0f * density,
            highlightWidthPx = 1.1f * density
        )

        Intensity.Bold -> GlassProfile(
            tintAlpha = 1.0f,
            borderWidthPx = 1.1f * density,
            highlightWidthPx = 1.2f * density
        )
    }

    private const val PRESSED_SCALE = 0.985f
}
