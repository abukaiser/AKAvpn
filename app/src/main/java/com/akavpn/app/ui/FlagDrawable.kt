package com.akavpn.app.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.akavpn.app.R
import com.akavpn.app.config.CountryFlag
import com.akavpn.app.data.Profile

/** A flag emoji as a picture, so it fits the icon tiles. */
class FlagDrawable(private val flag: String) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun draw(canvas: Canvas) {
        paint.textSize = bounds.height().toFloat()
        val middle = (paint.ascent() + paint.descent()) / 2
        canvas.drawText(flag, bounds.exactCenterX(), bounds.exactCenterY() - middle, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit // Icon tints would hide the flag's colors.

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** The server's flag, or a globe when its country isn't known. */
        fun show(view: ImageView, profile: Profile) {
            val flag = CountryFlag.of(profile.name, profile.server)
            if (view.tag == (flag ?: "globe")) return
            view.tag = flag ?: "globe"
            if (flag == null) view.setImageResource(R.drawable.ic_globe) else view.setImageDrawable(FlagDrawable(flag))
        }
    }
}
