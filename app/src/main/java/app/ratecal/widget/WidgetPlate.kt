package app.ratecal.widget

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.ratecal.R
import app.ratecal.data.Appearance
import app.ratecal.data.ColorPalette
import app.ratecal.data.ColorTone
import app.ratecal.data.PlateStyle
import kotlin.math.roundToInt
import kotlin.math.sqrt

object WidgetPlate {
    private const val MAX_BYTES = 360_000

    fun bind(views: RemoteViews, id: Int, widthDp: Int, heightDp: Int, appearance: Appearance, cornerDp: Int) {
        val hidden = appearance.plate == PlateStyle.NONE || appearance.alphaPercent == 0
        views.setViewVisibility(id, if (hidden) View.GONE else View.VISIBLE)
        if (hidden) {
            views.setImageViewBitmap(id, null)
            return
        }
        if (Build.VERSION.SDK_INT >= 31) {
            // The system rounds the real view, so the radius is exact whatever height the text takes.
            views.setViewOutlinePreferredRadius(id, cornerDp.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            views.setImageViewBitmap(id, bitmap(8, 128, 1f, appearance, 0f, border = false))
        } else {
            val scale = plateScale(widthDp, heightDp)
            views.setImageViewBitmap(
                id,
                bitmap((widthDp * scale).roundToInt(), (heightDp * scale).roundToInt(), scale, appearance, cornerDp * scale, border = true),
            )
        }
    }

    /** Bitmap pixels per dp: the radius must use the same scale as the bitmap, not the screen density. */
    internal fun plateScale(widthDp: Int, heightDp: Int): Float =
        minOf(2f, sqrt(MAX_BYTES / 4f / (widthDp.coerceAtLeast(1) * heightDp.coerceAtLeast(1))))

    private fun bitmap(width: Int, height: Int, scale: Float, appearance: Appearance, radius: Float, border: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = if (border) (0.5f * scale).coerceAtLeast(1f) else 0f
        val rect = RectF(stroke / 2f, stroke / 2f, width - stroke / 2f, height - stroke / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = fillColor(appearance)
        canvas.drawRoundRect(rect, radius, radius, paint)
        if (appearance.plate == PlateStyle.GLASS) {
            paint.shader = LinearGradient(
                0f, rect.top, 0f, rect.top + rect.height() * 0.55f,
                Color.argb(minOf(40, appearance.alphaPercent * 2), 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP,
            )
            paint.color = Color.WHITE
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.shader = null
        }
        if (border) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = Color.argb(minOf(41, appearance.alphaPercent * 2), 255, 255, 255)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        return bitmap
    }

    /** Circle around today's date. Before Android 12 a view background cannot be tinted remotely. */
    fun markToday(views: RemoteViews, id: Int, isToday: Boolean, color: Int) {
        when {
            !isToday -> views.setInt(id, "setBackgroundResource", android.R.color.transparent)
            Build.VERSION.SDK_INT >= 31 -> {
                views.setInt(id, "setBackgroundResource", R.drawable.today_ring)
                views.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color))
            }
            else -> views.setInt(id, "setBackgroundResource",
                WidgetRenderer.todayRing(ColorTone.nearest(color, ColorPalette.swatches)))
        }
    }

    fun withAlpha(color: Int, fraction: Float): Int {
        val alpha = (fraction.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (alpha shl 24)
    }

    private fun fillColor(appearance: Appearance): Int {
        val alpha = (Appearance.clampAlpha(appearance.alphaPercent) / 100f * 255f).roundToInt()
        val rgb = if (appearance.plate == PlateStyle.BLACK) 0 else 255
        return Color.argb(alpha, rgb, rgb, rgb)
    }
}
