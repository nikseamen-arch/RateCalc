package app.ratecal.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import app.ratecal.data.WidgetLook
import kotlin.math.ceil

internal fun sizeDp(context: Context, id: Int): Pair<Int,Int> {
    val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
    val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val w = options.getInt(if (landscape) "appWidgetMaxWidth" else "appWidgetMinWidth")
    val h = options.getInt(if (landscape) "appWidgetMinHeight" else "appWidgetMaxHeight")
    return (w.takeIf { it > 0 } ?: 340) to (h.takeIf { it > 0 } ?: 240)
}

internal data class Fit(val rows:Int, val events:Int, val scale:Float, val height:Int) {
    companion object {
        fun plan(w:Int,h:Int,count:Int,weeks:Int,requested:Int,look:WidgetLook,density:Float,font:Float):Fit {
            val factor = look.textScalePercent / 100f * font
            val scale = minOf(look.contentScalePercent/100f, (w-16)/(300f*factor)).coerceAtLeast(.62f)
            val line = 18f*factor*scale + look.gapPx * scale / density
            val grid = (16f + weeks * 18f) * scale * maxOf(1f,factor)
            var e = requested.coerceIn(0,3)
            fun extra() = if (e==0) 0f else 14f + e*34f*font
            while(e>0 && 8f + maxOf(line,grid)+extra()>h) e--
            val n = ((h-8f-extra())/line).toInt().coerceIn(1,count.coerceIn(1,6))
            val used = maxOf(line*n,grid)
            val shrink = ((h-8f-extra())/used).coerceIn(.7f,1f)
            return Fit(n,e,scale*shrink,ceil(8f + used*shrink+extra()).toInt().coerceAtLeast(40))
        }
    }
}
