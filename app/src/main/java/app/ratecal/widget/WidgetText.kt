package app.ratecal.widget

import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import app.ratecal.data.WidgetFont

internal fun widgetFamily(font: WidgetFont): String = when (font) {
    WidgetFont.SYSTEM -> "sans-serif"
    WidgetFont.STRICT -> "serif"
    WidgetFont.MONO -> "monospace"
}

internal fun widgetText(text: String, font: WidgetFont, bold: Boolean): CharSequence =
    widgetText(text, widgetFamily(font), bold)

internal fun widgetText(text: String, family: String, bold: Boolean): CharSequence {
    if (text.isEmpty()) return text
    val span = SpannableString(text)
    val style = if (bold) Typeface.BOLD else Typeface.NORMAL
    if (Build.VERSION.SDK_INT >= 28) {
        span.setSpan(TypefaceSpan(Typeface.create(family, style)), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    } else {
        span.setSpan(TypefaceSpan(family), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (bold) span.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return span
}
