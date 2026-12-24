package app.ratecal.data

import java.util.Locale
import kotlin.math.abs

object RateMath {
    fun cross(rubPerUnit: Map<String, Double>, base: String, quote: String): Double? {
        val baseRub = rubOf(rubPerUnit, base) ?: return null
        val quoteRub = rubOf(rubPerUnit, quote) ?: return null
        if (quoteRub == 0.0) return null
        return baseRub / quoteRub
    }

    fun trend(previous: Double?, next: Double?): Trend = when {
        previous == null || next == null -> Trend.NONE
        abs(next - previous) < 0.0000005 -> Trend.FLAT
        next > previous -> Trend.UP
        else -> Trend.DOWN
    }

    fun format(value: Double, decimals: Int = 2): String {
        val digits = if (decimals >= 4) 4 else 2
        return String.format(Locale("ru", "RU"), "%,.${digits}f", value)
    }

    fun changeLabel(
        previous: Double?,
        next: Double?,
        trend: Trend,
        format: DisplayFormat = DisplayFormat(),
    ): String = when (trend) {
        Trend.UP -> if (previous != null && next != null) "▲ ${deltaText(previous, next, format)}" else "▲"
        Trend.DOWN -> if (previous != null && next != null) "▼ ${deltaText(previous, next, format)}" else "▼"
        Trend.FLAT -> "–"
        Trend.NONE -> ""
    }

    fun deltaText(previous: Double, next: Double, format: DisplayFormat): String {
        val digits = format.normalized().decimals
        val magnitude = if (format.change == ChangeStyle.PERCENT && previous != 0.0) {
            abs((next - previous) / previous * 100.0)
        } else {
            abs(next - previous)
        }
        val number = String.format(Locale("ru", "RU"), "%,.${digits}f", magnitude)
        return if (format.change == ChangeStyle.PERCENT) "$number%" else number
    }

    /** 2026-12-24 -> 24.12.2026; anything else is returned as is. */
    fun date(iso: String): String {
        val parts = iso.split("-")
        return if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else iso
    }

    fun arrow(trend: Trend): String = when (trend) {
        Trend.UP -> "▲"
        Trend.DOWN -> "▼"
        Trend.FLAT -> "–"
        Trend.NONE -> ""
    }

    private fun rubOf(rubPerUnit: Map<String, Double>, code: String): Double? = when (code) {
        "RUB" -> 1.0
        else -> rubPerUnit[code]
    }
}
