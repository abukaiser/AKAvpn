package com.akavpn.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import com.akavpn.app.R
import com.akavpn.app.data.Accent
import com.akavpn.app.data.AppSettings
import com.akavpn.app.data.SurfaceStyle
import com.akavpn.app.data.ThemeMode
import com.google.android.material.card.MaterialCardView

/** Applies the user's Appearance settings (page background + card style) to a screen. */
object Surfaces {

    const val TAG_SURFACE = "surface"

    fun accentOverlay(accent: Accent): Int = when (accent) {
        Accent.RED -> R.style.ThemeOverlay_AKAvpn_Accent_Red
        Accent.BLUE -> R.style.ThemeOverlay_AKAvpn_Accent_Blue
        Accent.OCEAN -> R.style.ThemeOverlay_AKAvpn_Accent_Ocean
        Accent.EMERALD -> R.style.ThemeOverlay_AKAvpn_Accent_Emerald
        Accent.AMBER -> R.style.ThemeOverlay_AKAvpn_Accent_Amber
        Accent.VIOLET -> R.style.ThemeOverlay_AKAvpn_Accent_Violet
        Accent.ROSE -> R.style.ThemeOverlay_AKAvpn_Accent_Rose
    }

    fun accentColor(context: Context, accent: Accent): Int = ContextCompat.getColor(
        context,
        when (accent) {
            Accent.RED -> R.color.accent_red
            Accent.BLUE -> R.color.accent_blue
            Accent.OCEAN -> R.color.accent_ocean
            Accent.EMERALD -> R.color.accent_emerald
            Accent.AMBER -> R.color.accent_amber
            Accent.VIOLET -> R.color.accent_violet
            Accent.ROSE -> R.color.accent_rose
        },
    )

    @ColorInt
    fun pageColor(context: Context, settings: AppSettings): Int =
        ContextCompat.getColor(context, if (settings.theme == ThemeMode.AMOLED) R.color.bg_black else R.color.bg_dark)

    /** Page background plus every card tagged "surface" below [root]. */
    fun apply(root: View, settings: AppSettings) {
        val ctx = root.context
        root.background = when {
            settings.surface == SurfaceStyle.GLASS -> GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    blend(ctx.themeColor(androidx.appcompat.R.attr.colorPrimary), pageColor(ctx, settings), 0.22f),
                    pageColor(ctx, settings),
                    pageColor(ctx, settings),
                ),
            )
            settings.theme == ThemeMode.AMOLED -> GradientDrawable().apply { setColor(Color.BLACK) }
            else -> ContextCompat.getDrawable(ctx, R.drawable.bg_gradient)
        }
        styleCards(root, settings.surface)
    }

    fun styleCards(view: View, style: SurfaceStyle) {
        if (view is MaterialCardView && view.tag == TAG_SURFACE) styleCard(view, style)
        if (view is ViewGroup) for (i in 0 until view.childCount) styleCards(view.getChildAt(i), style)
    }

    private fun styleCard(card: MaterialCardView, style: SurfaceStyle) {
        val ctx = card.context
        val content = card.getChildAt(0)
        val dp = ctx.resources.displayMetrics.density
        when (style) {
            SurfaceStyle.CARBON -> {
                card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card))
                card.strokeColor = ContextCompat.getColor(ctx, R.color.surface_card_stroke)
                card.strokeWidth = dp.toInt().coerceAtLeast(1)
                content?.background = CarbonDrawable(ctx, card.radius)
            }
            SurfaceStyle.FLAT -> {
                card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card_flat))
                card.strokeWidth = 0
                content?.background = null
            }
            SurfaceStyle.GLASS -> {
                card.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_card_glass))
                card.strokeColor = ContextCompat.getColor(ctx, R.color.surface_card_stroke_glass)
                card.strokeWidth = dp.toInt().coerceAtLeast(1)
                content?.background = null
            }
        }
    }

    fun blend(@ColorInt a: Int, @ColorInt b: Int, amountOfA: Float): Int {
        val t = amountOfA.coerceIn(0f, 1f)
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * t + ((b shr shift) and 0xFF) * (1 - t)).toInt()
        return Color.rgb(ch(16), ch(8), ch(0))
    }
}

@ColorInt
fun Context.themeColor(@AttrRes attr: Int): Int {
    val tv = TypedValue()
    theme.resolveAttribute(attr, tv, true)
    return if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
}

/** Woven carbon-fibre texture with a soft diagonal sheen, clipped to rounded corners. */
class CarbonDrawable(context: Context, private val radius: Float) : Drawable() {

    private val texture: Paint
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        val tile: Bitmap = tileCache ?: BitmapFactory.decodeResource(context.resources, R.drawable.carbon_tile).also { tileCache = it }
        val shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        // One tile cell ≈ 4dp on every screen density.
        val scale = context.resources.displayMetrics.density * 8f / tile.width
        shader.setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        texture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
    }

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        rect.set(bounds)
        sheen.shader = LinearGradient(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            intArrayOf(0x14FFFFFF, 0x00FFFFFF, 0x0AFFFFFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, texture)
        canvas.drawRoundRect(rect, radius, radius, sheen)
    }

    override fun setAlpha(alpha: Int) {
        texture.alpha = alpha
        sheen.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        texture.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        var tileCache: Bitmap? = null
    }
}
