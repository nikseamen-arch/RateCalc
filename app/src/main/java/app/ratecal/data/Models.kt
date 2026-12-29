package app.ratecal.data

data class Currency(
    val code: String,
    val title: String,
)

object Currencies {
    val all: List<Currency> = listOf(
        Currency("USD", "Доллар США"),
        Currency("EUR", "Евро"),
        Currency("GBP", "Фунт стерлингов"),
        Currency("CHF", "Швейцарский франк"),
        Currency("CNY", "Китайский юань"),
        Currency("JPY", "Японская иена"),
        Currency("TRY", "Турецкая лира"),
        Currency("KZT", "Казахстанский тенге"),
        Currency("AED", "Дирхам ОАЭ"),
        Currency("BYN", "Белорусский рубль"),
        Currency("INR", "Индийская рупия"),
        Currency("RUB", "Российский рубль"),
    )

    val codes: Set<String> = all.map { it.code }.toSet()

    fun title(code: String): String = all.firstOrNull { it.code == code }?.title ?: code
}

data class CurrencyPair(
    val base: String,
    val quote: String,
) {
    val label: String get() = "$base/$quote"

    companion object {
        val defaults: List<CurrencyPair> = listOf(
            CurrencyPair("EUR", "RUB"),
            CurrencyPair("GBP", "RUB"),
            CurrencyPair("USD", "RUB"),
        )

        const val MAX_PAIRS: Int = 6

        fun parseLabel(raw: String): CurrencyPair? {
            val parts = raw.split("/")
            if (parts.size != 2) return null
            val base = parts[0]
            val quote = parts[1]
            if (base !in Currencies.codes || quote !in Currencies.codes || base == quote) return null
            return CurrencyPair(base, quote)
        }
    }
}

enum class Trend {
    UP,
    DOWN,
    FLAT,
    NONE,
}

enum class RateSource {
    CBR,
    YAHOO,
    MOEX,
}

object SourceChoice {
    /** Order in which sources are offered. */
    val all: List<RateSource> = listOf(RateSource.CBR, RateSource.MOEX, RateSource.YAHOO)

    /** Unknown names are skipped; if everything is off, everything is on: there must be something to choose. */
    fun decode(raw: String?): Set<RateSource> {
        val off = all.filter { it.name in raw.orEmpty().split(",") }.toSet()
        return if (off.size == all.size) emptySet() else off
    }

    fun encode(off: Set<RateSource>): String = off.joinToString(",") { it.name }
}

enum class SourceHealth { UNKNOWN, OK, PARTIAL, FAILED }

data class SourceStatus(
    val health: SourceHealth = SourceHealth.UNKNOWN,
    val note: String = "",
) {
    fun encode(): String = "${health.name}|$note"

    companion object {
        fun decode(raw: String?): SourceStatus {
            val parts = raw?.split("|", limit = 2).orEmpty()
            val health = SourceHealth.entries.firstOrNull { it.name == parts.firstOrNull() } ?: return SourceStatus()
            return SourceStatus(health, parts.getOrElse(1) { "" })
        }
    }
}

enum class ChangeStyle {
    NUMBER,
    PERCENT,
}

enum class WidgetFont {
    SYSTEM,
    STRICT,
    MONO,
}

enum class WeekStart {
    MONDAY,
    SUNDAY,
}

data class DisplayFormat(
    val decimals: Int = 2,
    val change: ChangeStyle = ChangeStyle.NUMBER,
) {
    fun normalized(): DisplayFormat = copy(decimals = if (decimals >= 4) 4 else 2)
}

data class RefreshPolicy(
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = false,
    val skipNight: Boolean = true,
    val onUnlock: Boolean = true,
    val nightFrom: Int = 23 * 60,
    val nightUntil: Int = 7 * 60,
) {
    fun quietAt(minute: Int): Boolean = skipNight && when {
        nightFrom == nightUntil -> false
        nightFrom < nightUntil -> minute in nightFrom until nightUntil
        else -> minute >= nightFrom || minute < nightUntil
    }

    fun normalized(): RefreshPolicy = copy(
        nightFrom = nightFrom.coerceIn(0,1439),
        nightUntil = nightUntil.coerceIn(0,1439),
        intervalMinutes = when (intervalMinutes) {
            0, 15, 30, 60, 180, 360 -> intervalMinutes
            else -> 60
        },
    )
}

object RowGap {
    const val MIN = 0
    const val MAX = 20
    const val STEP = 2
    const val DEFAULT = 4

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)
}

data class RateRow(
    val pair: CurrencyPair,
    val value: Double?,
    val previous: Double?,
    val trend: Trend,
)

enum class PlateStyle {
    NONE,
    GLASS,
    BLACK,
    WHITE,
}

data class Appearance(
    val plate: PlateStyle = PlateStyle.GLASS,
    val alphaPercent: Int = DEFAULT_ALPHA,
    val upColor: Int = DEFAULT_UP,
    val downColor: Int = DEFAULT_DOWN,
    val weekendColor: Int = DEFAULT_WEEKEND,
    val dividerColor: Int = DEFAULT_DIVIDER,
    val todayColor: Int = DEFAULT_TODAY,
    val textColor: Int = DEFAULT_TEXT,
    val font: WidgetFont = WidgetFont.SYSTEM,
    val textScalePercent: Int = DEFAULT_SCALE,
    val weekCount: Int = DEFAULT_WEEKS,
    val weekStart: WeekStart = WeekStart.MONDAY,
    val highlightWeekends: Boolean = true,
    val autoContrast: Boolean = true,
) {
    companion object {
        const val DEFAULT_ALPHA = 8
        const val ALPHA_MIN = 0
        const val ALPHA_MAX = 100
        const val DEFAULT_UP = 0xFF4ADE80.toInt()
        const val DEFAULT_DOWN = 0xFFF87171.toInt()
        const val DEFAULT_WEEKEND = 0xFFF87171.toInt()
        const val DEFAULT_DIVIDER = 0xFFC98A5B.toInt()
        const val DEFAULT_TODAY = 0xFFF472B6.toInt()
        const val DEFAULT_TEXT = 0xFFF9FAFB.toInt()
        const val DEFAULT_SCALE = 100
        const val SCALE_MIN = 70
        const val SCALE_MAX = 150
        const val DEFAULT_WEEKS = 3
        val Default = Appearance()

        fun clampAlpha(value: Int): Int = value.coerceIn(ALPHA_MIN, ALPHA_MAX)

        fun clampScale(value: Int): Int = value.coerceIn(SCALE_MIN, SCALE_MAX)

        fun clampWeeks(value: Int): Int = when {
            value <= 1 -> 1
            value >= 5 -> 5
            else -> 3
        }
    }
}

enum class WidgetKind {
    COMBINED,
    CALENDAR,
    RATES,
}

data class WidgetLook(
    val plate: PlateStyle,
    val alphaPercent: Int,
    val cornerDp: Int,
    val font: WidgetFont,
    val invertText: Boolean,
    val textScalePercent: Int,
    val gapPx: Int,
    val contentScalePercent: Int,
    val weekCount: Int,
    val weekStart: WeekStart,
    val highlightWeekends: Boolean,
    val showSparks: Boolean,
) {
    fun normalized(): WidgetLook = copy(
        alphaPercent = alphaPercent.coerceIn(0, 100),
        cornerDp = cornerDp.coerceIn(0, 44).let { it - it % 2 },
        textScalePercent = textScalePercent.coerceIn(80, 130).let { it - (it - 80) % 2 },
        gapPx = gapPx.coerceIn(0, 24),
        contentScalePercent = contentScalePercent.coerceIn(70, 130),
        weekCount = if (weekCount == 0) 0 else Appearance.clampWeeks(weekCount),
    )

    val transparent: Boolean get() = plate == PlateStyle.NONE || alphaPercent == 0

    fun toned(base: Appearance): Appearance {
        val dark = (!transparent && plate == PlateStyle.WHITE) xor invertText
        val text = if (dark) DARK_TEXT else base.textColor
        val adapt = dark && base.autoContrast
        return base.copy(
            plate = plate,
            alphaPercent = alphaPercent,
            font = font,
            textColor = text,
            upColor = if (adapt) ColorTone.onLight(base.upColor) else base.upColor,
            downColor = if (adapt) ColorTone.onLight(base.downColor) else base.downColor,
            weekendColor = if (adapt) ColorTone.onLight(base.weekendColor) else base.weekendColor,
            dividerColor = if (adapt) ColorTone.onLight(base.dividerColor) else base.dividerColor,
            todayColor = if (adapt) ColorTone.onLight(base.todayColor) else base.todayColor,
            weekCount = if (weekCount == 0) 6 else Appearance.clampWeeks(weekCount),
            weekStart = weekStart,
            highlightWeekends = highlightWeekends,
        )
    }

    companion object {
        const val DARK_TEXT = 0xFF1C1C1E.toInt()

        fun defaults(kind: WidgetKind): WidgetLook = when (kind) {
            WidgetKind.COMBINED -> WidgetLook(
                PlateStyle.BLACK, 60, 26, WidgetFont.STRICT, false, 100, 4, 98, 3, WeekStart.MONDAY, true, true,
            )
            WidgetKind.CALENDAR -> WidgetLook(
                PlateStyle.GLASS, 25, 26, WidgetFont.STRICT, false, 100, 6, 100, 0, WeekStart.MONDAY, true, true,
            )
            WidgetKind.RATES -> WidgetLook(
                PlateStyle.BLACK, 60, 26, WidgetFont.STRICT, false, 100, 10, 100, 3, WeekStart.MONDAY, true, true,
            )
        }

        fun encode(look: WidgetLook): String {
            val clean = look.normalized()
            return listOf(
                clean.plate.name,
                clean.alphaPercent,
                clean.cornerDp,
                clean.font.name,
                if (clean.invertText) 1 else 0,
                clean.textScalePercent,
                clean.gapPx,
                clean.contentScalePercent,
                clean.weekCount,
                clean.weekStart.name,
                if (clean.highlightWeekends) 1 else 0,
                if (clean.showSparks) 1 else 0,
            ).joinToString("|")
        }

        fun decode(raw: String?, kind: WidgetKind): WidgetLook {
            val parts = raw?.split("|").orEmpty()
            if (parts.size < 12) return defaults(kind)
            return WidgetLook(
                plate = runCatching { PlateStyle.valueOf(parts[0]) }.getOrDefault(defaults(kind).plate),
                alphaPercent = parts[1].toIntOrNull() ?: defaults(kind).alphaPercent,
                cornerDp = parts[2].toIntOrNull() ?: defaults(kind).cornerDp,
                font = runCatching { WidgetFont.valueOf(parts[3]) }.getOrDefault(defaults(kind).font),
                invertText = parts[4] == "1",
                textScalePercent = parts[5].toIntOrNull() ?: 100,
                gapPx = parts[6].toIntOrNull() ?: defaults(kind).gapPx,
                contentScalePercent = parts[7].toIntOrNull() ?: 100,
                weekCount = parts[8].toIntOrNull() ?: defaults(kind).weekCount,
                weekStart = runCatching { WeekStart.valueOf(parts[9]) }.getOrDefault(WeekStart.MONDAY),
                highlightWeekends = parts[10] != "0",
                showSparks = parts[11] != "0",
            ).normalized()
        }
    }
}

data class WidgetLooks(
    val combined: WidgetLook = WidgetLook.defaults(WidgetKind.COMBINED),
    val calendar: WidgetLook = WidgetLook.defaults(WidgetKind.CALENDAR),
    val rates: WidgetLook = WidgetLook.defaults(WidgetKind.RATES),
) {
    fun of(kind: WidgetKind): WidgetLook = when (kind) {
        WidgetKind.COMBINED -> combined
        WidgetKind.CALENDAR -> calendar
        WidgetKind.RATES -> rates
    }

    fun with(kind: WidgetKind, look: WidgetLook): WidgetLooks = when (kind) {
        WidgetKind.COMBINED -> copy(combined = look.normalized())
        WidgetKind.CALENDAR -> copy(calendar = look.normalized())
        WidgetKind.RATES -> copy(rates = look.normalized())
    }
}

/** Darkens an accent until it is readable on a white background, keeping its hue. */
object ColorTone {
    private const val TARGET = 4.5

    fun onLight(color: Int): Int {
        var result = color
        var factor = 1.0
        while (contrastOnWhite(result) < TARGET && factor > 0.05) {
            factor -= 0.03
            result = scale(color, factor)
        }
        return result
    }

    fun contrastOnWhite(color: Int): Double = 1.05 / (luminance(color) + 0.05)

    /** The palette colour closest to [color]; used where only prepared drawables are available. */
    fun nearest(color: Int, options: IntArray): Int = options.minBy { option ->
        // The eye is most sensitive to green and least to blue.
        listOf(16 to 3, 8 to 6, 0 to 1).sumOf { (shift, weight) ->
            val delta = (option shr shift and 255) - (color shr shift and 255)
            weight * delta * delta
        }
    }

    private fun scale(color: Int, factor: Double): Int {
        fun part(shift: Int) = ((color shr shift and 255) * factor).toInt().coerceIn(0, 255) shl shift
        return (color and 0xFF000000.toInt()) or part(16) or part(8) or part(0)
    }

    private fun luminance(color: Int): Double {
        fun part(shift: Int): Double {
            val value = (color shr shift and 255) / 255.0
            return if (value <= 0.03928) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * part(16) + 0.7152 * part(8) + 0.0722 * part(0)
    }
}

object ColorPalette {
    val swatches: IntArray = intArrayOf(
        0xFF4ADE80.toInt(),
        0xFF34D399.toInt(),
        0xFFA3E635.toInt(),
        0xFFFACC15.toInt(),
        0xFFC98A5B.toInt(),
        0xFFFB923C.toInt(),
        0xFFF87171.toInt(),
        0xFFFB7185.toInt(),
        0xFFF472B6.toInt(),
        0xFFA78BFA.toInt(),
        0xFF818CF8.toInt(),
        0xFF60A5FA.toInt(),
        0xFF38BDF8.toInt(),
        0xFF2DD4BF.toInt(),
        0xFFE5E7EB.toInt(),
        0xFFF9FAFB.toInt(),
    )
}

enum class EventKind { EVENT, BIRTHDAY, REMINDER }

data class CalEvent(
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val color: Int,
    val kind: EventKind,
)

data class DeviceCalendar(
    val id: Long,
    val name: String,
    val color: Int,
    val account: String,
    val visible: Boolean,
)

data class EventsPrefs(
    val panelEnabled: Boolean = true,
    val morningEnabled: Boolean = false,
    val morningHour: Int = 8,
    val morningMinute: Int = 0,
    val includeTomorrow: Boolean = true,
    val maxRows: Int = 2,
    val showEvents: Boolean = true,
    val showBirthdays: Boolean = true,
    val showReminders: Boolean = true,
    val showTime: Boolean = true,
    val showDots: Boolean = true,
    /** Lock screen: anyone can read it, so titles may be replaced with a neutral word. */
    val lockHideTitles: Boolean = false,
    /** Lock screen: the first rate instead of the date while there are no events. */
    val lockRate: Boolean = false,
    val disabledIds: Set<Long> = emptySet(),
    val enabledHiddenIds: Set<Long> = emptySet(),
    val kinds: Map<Long, EventKind> = emptyMap(),
) {
    fun allows(calendar: DeviceCalendar): Boolean {
        if (calendar.id in enabledHiddenIds) return true
        if (calendar.id in disabledIds) return false
        return calendar.visible
    }

    fun withToggle(calendar: DeviceCalendar, enabled: Boolean): EventsPrefs {
        val disabled = disabledIds.toMutableSet()
        val hidden = enabledHiddenIds.toMutableSet()
        if (enabled) {
            disabled.remove(calendar.id)
            if (!calendar.visible) hidden.add(calendar.id)
        } else {
            disabled.add(calendar.id)
            hidden.remove(calendar.id)
        }
        return copy(disabledIds = disabled, enabledHiddenIds = hidden)
    }

    fun allowsKind(kind: EventKind): Boolean = when (kind) {
        EventKind.EVENT -> showEvents
        EventKind.BIRTHDAY -> showBirthdays
        EventKind.REMINDER -> showReminders
    }
}

data class Snapshot(
    val rows: List<RateRow>,
    val updatedAtMillis: Long?,
    val error: String?,
    val rowGapDp: Int = RowGap.DEFAULT,
    val appearance: Appearance = Appearance.Default,
    val source: RateSource = RateSource.CBR,
    val format: DisplayFormat = DisplayFormat(),
    val refresh: RefreshPolicy = RefreshPolicy(),
    val events: EventsPrefs = EventsPrefs(),
    val agenda: List<CalEvent> = emptyList(),
    val history: Map<String, List<Double>> = emptyMap(),
    val looks: WidgetLooks = WidgetLooks(),
    val published: String? = null,
    val sources: Map<RateSource, SourceStatus> = emptyMap(),
    val sourcesOff: Set<RateSource> = emptySet(),
    /** After a failed download the current source is not asked again by itself before this time. */
    val retryAtMillis: Long? = null,
    val yielding: YieldPrefs = YieldPrefs(),
    /** False only for the placeholder shown before the stored settings are read. */
    val loaded: Boolean = false,
) {
    companion object {
        val Empty = Snapshot(
            rows = CurrencyPair.defaults.map { RateRow(it, null, null, Trend.NONE) },
            updatedAtMillis = null,
            error = null,
        )
    }
}

data class ScreenState(
    val snapshot: Snapshot,
    val loading: Boolean,
)
