package app.ratecal.ui

import androidx.compose.foundation.layout.FlowRow
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import app.ratecal.data.CalendarGrid
import app.ratecal.data.EventsRepository
import app.ratecal.data.RateMath
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ratecal.R
import app.ratecal.data.Appearance
import app.ratecal.data.PlateStyle
import app.ratecal.data.RateRow
import app.ratecal.data.Snapshot
import app.ratecal.data.Trend
import app.ratecal.data.WeekStart
import app.ratecal.data.WidgetFont
import app.ratecal.data.WidgetKind
import app.ratecal.data.WidgetLook
import app.ratecal.widget.CalendarWidgetProvider
import app.ratecal.widget.RateCalWidgetProvider
import app.ratecal.widget.RatesWidgetProvider
import kotlin.math.roundToInt

@Composable
fun LookPage(
    snapshot: Snapshot,
    kind: WidgetKind,
    wide: Boolean,
    select: (WidgetKind) -> Unit,
    onLook: (WidgetKind, WidgetLook) -> Unit,
    onNotice: (String) -> Unit,
    onLock: () -> Unit,
) {
    var lightWall by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val pinUnsupported = stringResource(R.string.pin_unsupported)
    // The draft leads while this page is open; storing it must not make a moving slider jump back.
    var draft by remember(kind) { mutableStateOf(snapshot.looks.of(kind)) }
    val tone = draft.toned(snapshot.appearance)
    fun show(next: WidgetLook) { draft = next.normalized() }
    fun save() = onLook(kind, draft)
    fun push(next: WidgetLook) { show(next); save() }

    TwoPane(
        wide = wide,
        first = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                WidgetKind.entries.forEach { item ->
                    Segment(
                        title = when (item) {
                            WidgetKind.COMBINED -> "Общий"
                            WidgetKind.CALENDAR -> "Календарь"
                            WidgetKind.RATES -> "Курсы"
                        },
                        selected = item == kind,
                        modifier = Modifier.weight(1f),
                        icon = item,
                        onClick = { select(item) },
                    )
                }
            }
            Wall(lightWall) { LookPreview(kind, draft, tone, snapshot) }
            SettingRow("Обои для проверки") {
                Pill("Тёмные", !lightWall) { lightWall = false }
                Spacer(Modifier.width(6.dp))
                Pill("Светлые", lightWall) { lightWall = true }
            }
            LockEntry(onLock)
        },
        second = {
            Section("Подложка") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(PlateStyle.NONE to "Нет", PlateStyle.GLASS to "Стекло", PlateStyle.BLACK to "Чёрная", PlateStyle.WHITE to "Белая").forEach { (style, label) ->
                        Pill(label, draft.plate == style) {
                            val alpha = if (style != PlateStyle.NONE && draft.alphaPercent == 0) 30 else draft.alphaPercent
                            push(draft.copy(plate = style, alphaPercent = alpha))
                        }
                    }
                }
                if (draft.plate != PlateStyle.NONE) CardBlock {
                    Stepper("Заливка", "${draft.alphaPercent}%", draft.alphaPercent, 0..100, 1, ::save) { show(draft.copy(alphaPercent = it)) }
                    if (!draft.transparent) {
                        Stepper("Скругление", "${draft.cornerDp} dp", draft.cornerDp, 0..44, 2, ::save) { show(draft.copy(cornerDp = it)) }
                    }
                }
            }
            Section("Текст") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Системный", draft.font == WidgetFont.SYSTEM) { push(draft.copy(font = WidgetFont.SYSTEM)) }
                    Pill("Строгий", draft.font == WidgetFont.STRICT) { push(draft.copy(font = WidgetFont.STRICT)) }
                    Pill("Моно", draft.font == WidgetFont.MONO) { push(draft.copy(font = WidgetFont.MONO)) }
                }
                CardBlock {
                    Stepper("Размер текста", "${draft.textScalePercent}%", draft.textScalePercent, 80..130, 2, ::save) { show(draft.copy(textScalePercent = it)) }
                    Stepper("Интервал строк", "${draft.gapPx} px", draft.gapPx, 0..24, 1, ::save) { show(draft.copy(gapPx = it)) }
                    Stepper("Масштаб", "${draft.contentScalePercent}%", draft.contentScalePercent, 70..130, 1, ::save) { show(draft.copy(contentScalePercent = it)) }
                    SwitchRow("Инвертировать текст", "Тёмный для светлых обоев", draft.invertText) { push(draft.copy(invertText = it)) }
                }
            }
        },
        last = {
            Section(if (kind == WidgetKind.RATES) "Курсы" else "Календарь") {
                CardBlock {
                    if (kind == WidgetKind.RATES) {
                        SwitchRow("Мини-графики", null, draft.showSparks) { push(draft.copy(showSparks = it)) }
                    } else {
                        SettingRow("Недель") {
                            val options = listOf(1 to "1", 3 to "3", 5 to "5") + if (kind == WidgetKind.CALENDAR) listOf(0 to "Мес.") else emptyList()
                            options.forEach { (count, label) ->
                                Pill(label, draft.weekCount == count) { push(draft.copy(weekCount = count)) }
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                        SettingRow("Начало недели") {
                            Pill("Пн", draft.weekStart == WeekStart.MONDAY) { push(draft.copy(weekStart = WeekStart.MONDAY)) }
                            Spacer(Modifier.width(6.dp))
                            Pill("Вс", draft.weekStart == WeekStart.SUNDAY) { push(draft.copy(weekStart = WeekStart.SUNDAY)) }
                        }
                        SwitchRow("Выделять выходные", null, draft.highlightWeekends) { push(draft.copy(highlightWeekends = it)) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { push(WidgetLook.defaults(kind)) },
                    modifier = Modifier.weight(0.8f).height(48.dp),
                    shape = RoundedCornerShape(999.dp),
                ) { Text("Сбросить", maxLines = 1) }
                MainButton("На главный экран", Modifier.weight(1.2f)) {
                    val manager = AppWidgetManager.getInstance(context)
                    if (!manager.isRequestPinAppWidgetSupported) {
                        onNotice(pinUnsupported)
                        return@MainButton
                    }
                    val provider = when (kind) {
                        WidgetKind.COMBINED -> RateCalWidgetProvider::class.java
                        WidgetKind.CALENDAR -> CalendarWidgetProvider::class.java
                        WidgetKind.RATES -> RatesWidgetProvider::class.java
                    }
                    manager.requestPinAppWidget(ComponentName(context, provider), null, null)
                }
            }
        },
    )
}

@Composable
internal fun Wall(light: Boolean, content: @Composable () -> Unit) {
    val colors = if (light) listOf(Color(0xFFE6E2DC), Color(0xFFD3CBC0)) else listOf(Color(0xFF24506B), Color(0xFF1B2436))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(colors))
            .padding(12.dp),
    ) { content() }
}

@Composable
private fun Segment(
    title: String,
    selected: Boolean,
    icon: WidgetKind,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val fill = if (selected) Color(0xFF2A3140) else Color(0xFF1A1E27)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(fill)
            .border(1.dp, if (selected) Color(0xFF8E97A8) else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KindIcon(icon, Color(0xFFE8EAED))
        Spacer(Modifier.height(4.dp))
        Text(title, fontSize = 13.sp)
    }
}

@Composable
private fun KindIcon(kind: WidgetKind, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val stroke = Stroke(width = 1.6f)
        when (kind) {
            WidgetKind.COMBINED -> {
                drawRoundRect(color, size = Size(size.width * 0.42f, size.height * 0.7f), cornerRadius = CornerRadius(2f), style = stroke, topLeft = Offset(1f, size.height * 0.15f))
                drawRoundRect(color, size = Size(size.width * 0.42f, size.height * 0.7f), cornerRadius = CornerRadius(2f), style = stroke, topLeft = Offset(size.width * 0.52f, size.height * 0.15f))
            }
            WidgetKind.CALENDAR -> {
                drawRoundRect(color, cornerRadius = CornerRadius(3f), style = stroke)
                drawLine(color, Offset(0f, size.height * 0.32f), Offset(size.width, size.height * 0.32f), strokeWidth = 1.6f)
            }
            WidgetKind.RATES -> {
                drawCircle(color, radius = size.minDimension / 2f - 1f, style = stroke)
                drawLine(color, Offset(size.width * 0.35f, size.height * 0.32f), Offset(size.width * 0.62f, size.height * 0.32f), strokeWidth = 1.6f)
                drawLine(color, Offset(size.width * 0.48f, size.height * 0.22f), Offset(size.width * 0.48f, size.height * 0.78f), strokeWidth = 1.6f)
            }
        }
    }
}

/** [onChange] runs on every movement, [onDone] once the finger is lifted or a button is pressed. */
@Composable
private fun Stepper(
    title: String,
    valueLabel: String,
    value: Int,
    range: IntRange,
    step: Int,
    onDone: () -> Unit,
    onChange: (Int) -> Unit,
) {
    fun nudge(delta: Int) {
        onChange((value + delta).coerceIn(range))
        onDone()
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(title, Modifier.weight(1f), fontSize = 14.sp)
        Text(valueLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundStep("–", "$title: меньше") { nudge(-step) }
        Slider(
            value = value.toFloat(),
            onValueChange = { raw -> onChange((range.first + ((raw - range.first) / step).roundToInt() * step).coerceIn(range)) },
            onValueChangeFinished = onDone,
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = sliderColors(),
            modifier = Modifier.weight(1f).semantics { contentDescription = title },
        )
        RoundStep("+", "$title: больше") { nudge(step) }
    }
}

@Composable
private fun RoundStep(label: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .background(Color(0xFF2A2E38))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 18.sp)
    }
}

@Composable
internal fun LookPreview(kind: WidgetKind, look: WidgetLook, tone: Appearance, snapshot: Snapshot) {
    val font = fontOf(look.font)
    val plate = when (look.plate) {
        PlateStyle.NONE -> Color.Transparent
        PlateStyle.GLASS -> Color.White.copy(alpha = look.alphaPercent / 100f)
        PlateStyle.BLACK -> Color.Black.copy(alpha = (look.alphaPercent / 100f))
        PlateStyle.WHITE -> Color.White.copy(alpha = (look.alphaPercent / 100f))
    }
    val text = Color(tone.textColor)
    val muted = text.copy(alpha = 0.7f)
    val weekend = Color(tone.weekendColor)
    val divider = Color(tone.dividerColor)
    val scale = look.contentScalePercent / 100f
    val labelSize = (11f * look.textScalePercent / 100f * scale).sp
    val valueSize = (14f * look.textScalePercent / 100f * scale).sp
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { (look.gapPx * scale).toDp() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (look.transparent) Modifier else Modifier.clip(RoundedCornerShape(look.cornerDp.dp))
            .background(plate)
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(look.cornerDp.dp)))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        when (kind) {
            WidgetKind.COMBINED -> CombinedPreview(look, tone, snapshot, font, text, muted, weekend, divider, labelSize, valueSize, gap)
            WidgetKind.CALENDAR -> Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                Text("Календарь", color = text, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = valueSize)
                CalendarBlock(look, tone, font, text, muted, weekend, labelSize, weeks = if (look.weekCount == 0) 5 else look.weekCount.coerceIn(1, 5))
                EventBlock(snapshot, font, text, muted, labelSize)
            }
            WidgetKind.RATES -> RatesBlock(look, tone, snapshot, font, text, muted, labelSize, valueSize, gap, sparks = look.showSparks)
        }
    }
}

@Composable
private fun CombinedPreview(
    look: WidgetLook,
    tone: Appearance,
    snapshot: Snapshot,
    font: FontFamily,
    text: Color,
    muted: Color,
    weekend: Color,
    divider: Color,
    labelSize: androidx.compose.ui.unit.TextUnit,
    valueSize: androidx.compose.ui.unit.TextUnit,
    gap: androidx.compose.ui.unit.Dp,
) {
    Row(modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        RatesBlock(
            look, tone, snapshot, font, text, muted, labelSize, valueSize, gap, sparks = false,
            modifier = Modifier.weight(1.15f),
        )
        Box(modifier = Modifier.width(12.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(divider))
            Box(Modifier.size(6.dp).clip(CircleShape).background(divider))
        }
        CalendarBlock(
            look, tone, font, text, muted, weekend, labelSize,
            weeks = look.weekCount.coerceIn(1, 5),
            modifier = Modifier.weight(1f),
        )
    }
    val events = if (snapshot.events.panelEnabled) snapshot.agenda.take(snapshot.events.maxRows) else emptyList()
    if (events.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(divider))
        Spacer(Modifier.height(4.dp))
        events.forEach { event ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Text(EventsRepository.listLabel(event), color = muted, fontFamily = font, fontSize = labelSize, modifier = Modifier.width(58.dp))
                Box(Modifier.width(3.dp).height(16.dp).clip(RoundedCornerShape(2.dp)).background(Color(event.color)))
                Spacer(Modifier.width(8.dp))
                Text(event.title, color = text, fontFamily = font, fontSize = labelSize, maxLines = 1, modifier = Modifier.weight(1f))
                Text(
                    if (!snapshot.events.showTime) "" else if (event.allDay) "весь день" else EventsRepository.clock(event),
                    color = muted,
                    fontFamily = font,
                    fontSize = labelSize,
                )
            }
        }
    }
}

@Composable
private fun RatesBlock(
    look: WidgetLook,
    tone: Appearance,
    snapshot: Snapshot,
    font: FontFamily,
    text: Color,
    muted: Color,
    labelSize: androidx.compose.ui.unit.TextUnit,
    valueSize: androidx.compose.ui.unit.TextUnit,
    gap: androidx.compose.ui.unit.Dp,
    sparks: Boolean,
    modifier: Modifier = Modifier,
) {
    val rows = snapshot.rows.ifEmpty {
        listOf(app.ratecal.data.RateRow(app.ratecal.data.CurrencyPair("EUR", "RUB"), 89.38, 89.15, Trend.UP))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.take(6).forEach { row ->
            val delta = RateMath.changeLabel(row.previous, row.value, row.trend, snapshot.format)
            val deltaColor = when (row.trend) {
                Trend.DOWN -> Color(tone.downColor)
                Trend.UP -> Color(tone.upColor)
                else -> muted
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.pair.label, color = muted, fontSize = labelSize, fontFamily = font, modifier = Modifier.width(62.dp))
                Text(
                    row.value?.let { RateMath.format(it, snapshot.format.decimals) } ?: "—",
                    color = text,
                    fontSize = valueSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = font,
                    modifier = Modifier.weight(1f),
                )
                Text(delta, color = deltaColor, fontSize = labelSize, fontFamily = font)
                val series = snapshot.history[row.pair.label].orEmpty().ifEmpty { listOfNotNull(row.previous, row.value) }
                if (sparks && series.size > 1) {
                    Spacer(Modifier.width(6.dp))
                    Canvas(Modifier.size(36.dp, 14.dp)) {
                        val paint = deltaColor
                        val high = series.max()
                        val span = high - series.min()
                        val points = series.map { if (span == 0.0) 0.5f else ((high - it) / span).toFloat() }
                        for (i in 0 until points.lastIndex) {
                            drawLine(
                                paint,
                                Offset(i * size.width / (points.size - 1), points[i] * size.height),
                                Offset((i + 1) * size.width / (points.size - 1), points[i + 1] * size.height),
                                strokeWidth = 2.2f,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarBlock(
    look: WidgetLook,
    tone: Appearance,
    font: FontFamily,
    text: Color,
    muted: Color,
    weekend: Color,
    labelSize: androidx.compose.ui.unit.TextUnit,
    weeks: Int,
    modifier: Modifier = Modifier,
) {
    val grid = CalendarGrid.of(weekStart = look.weekStart)
    val shown = CalendarGrid.window(grid, weeks)
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            grid.headers.forEachIndexed { index, label ->
                val hot = look.highlightWeekends && index in weekendColumns(look.weekStart)
                Text(label, color = if (hot) weekend else muted, fontSize = labelSize, fontFamily = font, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        shown.forEach { week ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                week.forEach { cell ->
                    Box(Modifier.weight(1f).height(24.dp), contentAlignment = Alignment.Center) {
                        val dayColor = when {
                            cell.isToday -> text
                            look.highlightWeekends && cell.isWeekend -> weekend
                            cell.day == null -> Color.Transparent
                            else -> text
                        }
                        if (cell.isToday) {
                            Box(
                                Modifier.size(21.dp).border(1.dp, Color(tone.todayColor), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(cell.day?.toString().orEmpty(), color = dayColor, maxLines = 1, lineHeight = labelSize * 1.12f, fontSize = labelSize, fontFamily = font, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Text(cell.day?.toString().orEmpty(), color = dayColor, maxLines = 1, lineHeight = labelSize * 1.12f, fontSize = labelSize, fontFamily = font)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventBlock(snapshot: Snapshot, font: FontFamily, text: Color, muted: Color, labelSize: androidx.compose.ui.unit.TextUnit) {
    snapshot.agenda.take(3).forEach { event ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(EventsRepository.listLabel(event), color = muted, fontFamily = font, fontSize = labelSize, modifier = Modifier.width(58.dp))
            Text(event.title, color = text, fontFamily = font, fontSize = labelSize, maxLines = 1)
        }
    }
}

private fun weekendColumns(start: WeekStart): Set<Int> =
    if (start == WeekStart.SUNDAY) setOf(0, 6) else setOf(5, 6)

private fun fontOf(font: WidgetFont): FontFamily {
    val native = when (font) {
        WidgetFont.SYSTEM -> android.graphics.Typeface.SANS_SERIF
        WidgetFont.STRICT -> android.graphics.Typeface.SERIF
        WidgetFont.MONO -> android.graphics.Typeface.MONOSPACE
    }
    return FontFamily(native)
}
