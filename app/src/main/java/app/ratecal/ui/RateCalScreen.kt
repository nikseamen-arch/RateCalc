package app.ratecal.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.ratecal.R
import app.ratecal.RateCalApp
import app.ratecal.data.Appearance
import app.ratecal.data.ChangeStyle
import app.ratecal.data.ColorPalette
import app.ratecal.data.Currencies
import app.ratecal.data.CurrencyPair
import app.ratecal.data.DeviceCalendar
import app.ratecal.data.DisplayFormat
import app.ratecal.data.EventKind
import app.ratecal.data.EventsPrefs
import app.ratecal.data.PlateStyle
import app.ratecal.data.RateMath
import app.ratecal.data.RateRow
import app.ratecal.data.RateSource
import app.ratecal.data.RefreshPolicy
import app.ratecal.data.Snapshot
import app.ratecal.data.SourceChoice
import app.ratecal.data.SourceHealth
import app.ratecal.data.SourceStatus
import app.ratecal.data.Trend
import app.ratecal.data.WidgetKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EventAccent = Color(0xFF8EB4FF)

private enum class Page(val title: String, val icon: Int) {
    RATES("Курсы", R.drawable.ic_nav_rates),
    LOOK("Вид", R.drawable.ic_nav_look),
    COLORS("Цвета", R.drawable.ic_nav_colors),
    REFRESH("Обновление", R.drawable.ic_nav_refresh),
    EVENTS("События", R.drawable.ic_nav_events),
}

@Composable
fun RateCalScreen(viewModel: RateCalViewModel = rateCalViewModel(), openRates: Int = 0) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    // Saveable: folding or unfolding the phone recreates the screen.
    var page by rememberSaveable { mutableStateOf(Page.RATES) }
    var previewKind by rememberSaveable { mutableStateOf(WidgetKind.COMBINED) }
    var lockPage by rememberSaveable { mutableStateOf(false) }
    var askCalendar by rememberSaveable { mutableStateOf(false) }
    var askTime by rememberSaveable { mutableStateOf(false) }
    var handledRates by rememberSaveable { mutableIntStateOf(0) }
    val snapshot = state.snapshot
    val events = snapshot.events
    val latestEvents by rememberUpdatedState(events)
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val calendarGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
        PackageManager.PERMISSION_GRANTED
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.setEvents(latestEvents.copy(panelEnabled = granted))
        viewModel.reloadCalendars()
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.setEvents(latestEvents.copy(morningEnabled = true))
        else notice = "Уведомления запрещены. Разрешить их можно в настройках приложения."
    }
    LaunchedEffect(openRates) {
        if (openRates > handledRates) {
            page = Page.RATES
            lockPage = false
        }
        handledRates = openRates
    }
    LaunchedEffect(page, snapshot.loaded, calendarGranted) {
        if (page == Page.EVENTS && snapshot.loaded) {
            viewModel.reloadCalendars()
            if (!calendarGranted && latestEvents.panelEnabled) askCalendar = true
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF12151C)) {
                Page.entries.forEach { item ->
                    NavigationBarItem(
                        selected = item == page,
                        onClick = { page = item; lockPage = false; notice = null },
                        icon = { Icon(painterResource(item.icon), contentDescription = null, modifier = Modifier.size(24.dp)) },
                        label = { Text(item.title, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color(0xFF12141A),
                            selectedTextColor = EventAccent,
                            indicatorColor = EventAccent,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        // Until the stored settings are read, editing would save defaults over them.
        if (!snapshot.loaded) return@Scaffold
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 600.dp
            Column(Modifier.fillMaxSize()) {
                Header(snapshot, state.loading)
                notice?.let {
                    Text(it, color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
                }
                when (page) {
                    Page.RATES -> RatesPage(
                        snapshot = snapshot,
                        wide = wide,
                        onSource = viewModel::setSource,
                        onFormat = viewModel::setFormat,
                        onPairs = viewModel::setPairs,
                    )
                    Page.LOOK -> if (lockPage) LockPage(
                        snapshot = snapshot,
                        kind = previewKind,
                        wide = wide,
                        onChange = viewModel::setYield,
                        onBack = { lockPage = false },
                    ) else LookPage(
                        snapshot = snapshot,
                        kind = previewKind,
                        wide = wide,
                        select = { previewKind = it },
                        onLook = viewModel::setLook,
                        onNotice = { notice = it },
                        onLock = { lockPage = true },
                    )
                    Page.COLORS -> ColorsPage(snapshot, previewKind, wide, viewModel::setAppearance)
                    Page.REFRESH -> RefreshPage(
                        snapshot = snapshot,
                        wide = wide,
                        loading = state.loading,
                        onPolicy = viewModel::setPolicy,
                        onRefresh = viewModel::refresh,
                        onSource = viewModel::setSourceEnabled,
                    )
                    Page.EVENTS -> EventsPage(
                        prefs = events,
                        calendars = calendars,
                        granted = calendarGranted,
                        wide = wide,
                        onChange = viewModel::setEvents,
                        onAskPermission = { askCalendar = true },
                        onAskNotification = {
                            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.setEvents(events.copy(morningEnabled = true))
                            }
                        },
                        onOpenSettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        },
                        onPickTime = { askTime = true },
                    )
                }
            }
        }
        if (askCalendar) {
            AlertDialog(
                onDismissRequest = { askCalendar = false },
                title = { Text("Показывать события из календаря?") },
                text = {
                    Text("Виджет покажет напоминания и дни рождения. Данные календаря читаются только на телефоне и никуда не отправляются.")
                },
                dismissButton = {
                    TextButton(onClick = {
                        askCalendar = false
                        viewModel.setEvents(events.copy(panelEnabled = false))
                    }) { Text("Не сейчас") }
                },
                confirmButton = {
                    TextButton(onClick = {
                        askCalendar = false
                        calendarPermission.launch(Manifest.permission.READ_CALENDAR)
                    }) { Text("Продолжить", color = EventAccent) }
                },
            )
        }
        if (askTime) {
            TimeDialog(
                hour = events.morningHour,
                minute = events.morningMinute,
                onDismiss = { askTime = false },
                onConfirm = { hour, minute ->
                    askTime = false
                    viewModel.setEvents(events.copy(morningHour = hour, morningMinute = minute))
                },
            )
        }
    }
}

@Composable
private fun Header(snapshot: Snapshot, loading: Boolean) {
    val age = snapshot.updatedAtMillis?.let { System.currentTimeMillis() - it }
    val daily = snapshot.source == RateSource.CBR || snapshot.refresh.intervalMinutes == 0
    val stale = age == null || age > 60_000L * maxOf(if (daily) 1440 else 30, snapshot.refresh.intervalMinutes * 2)
    val warn = stale || snapshot.error != null
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), fontSize = 27.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val time = snapshot.updatedAtMillis?.let(::stamp) ?: "нет данных"
            val day = snapshot.published?.takeIf { snapshot.source == RateSource.CBR }?.let { " на " + RateMath.date(it).take(5) }.orEmpty()
            Text(
                "${snapshot.source.title}$day · $time",
                color = if (warn) Color(0xFFFFC777) else Color(0xFF7BE3A5),
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (warn) Color(0xFF2A2215) else Color(0xFF14251D))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
        snapshot.error?.let { Text(it, color = Color(0xFFFFC777), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
}

private val RateSource.title: String get() = when (this) {
    RateSource.CBR -> "ЦБ РФ"
    RateSource.MOEX -> "Мосбиржа"
    RateSource.YAHOO -> "Yahoo"
}

/** One scrolling column on a narrow screen; on an unfolded one [second] moves to its own column. */
@Composable
internal fun TwoPane(
    wide: Boolean,
    first: @Composable ColumnScope.() -> Unit,
    second: @Composable ColumnScope.() -> Unit,
    last: @Composable ColumnScope.() -> Unit = {},
) {
    val gap = Arrangement.spacedBy(14.dp)
    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = gap) {
            first()
            last()
        }
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = gap) { second() }
    } else Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = gap,
    ) {
        first()
        second()
        last()
    }
}

@Composable
private fun RatesPage(
    snapshot: Snapshot,
    wide: Boolean,
    onSource: (RateSource) -> Unit,
    onFormat: (DisplayFormat) -> Unit,
    onPairs: (List<CurrencyPair>) -> Unit,
) {
    val format = snapshot.format
    val sourceBlock: @Composable ColumnScope.() -> Unit = {
        Section("Источник") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceChoice.all.filter { it !in snapshot.sourcesOff }.forEach { item ->
                    Pill(item.title, snapshot.source == item) { if (snapshot.source != item) onSource(item) }
                }
            }
        }
    }
    val formatBlock: @Composable ColumnScope.() -> Unit = {
        Section("Формат") {
            CardBlock {
                SettingRow("Знаков после запятой") {
                    Pill("2", format.decimals == 2) { onFormat(format.copy(decimals = 2)) }
                    Spacer(Modifier.width(6.dp))
                    Pill("4", format.decimals == 4) { onFormat(format.copy(decimals = 4)) }
                }
                SettingRow("Изменение") {
                    Pill("Число", format.change == ChangeStyle.NUMBER) { onFormat(format.copy(change = ChangeStyle.NUMBER)) }
                    Spacer(Modifier.width(6.dp))
                    Pill("%", format.change == ChangeStyle.PERCENT) { onFormat(format.copy(change = ChangeStyle.PERCENT)) }
                }
            }
        }
    }
    val pairsBlock: @Composable ColumnScope.() -> Unit = { PairList(snapshot, onPairs) }
    if (wide) TwoPane(true, first = pairsBlock, second = { sourceBlock(); formatBlock() })
    else TwoPane(false, first = sourceBlock, second = pairsBlock, last = formatBlock)
}

private val PairRowHeight = 64.dp

@Composable
private fun PairList(snapshot: Snapshot, onPairs: (List<CurrencyPair>) -> Unit) {
    val saved = snapshot.rows.map { it.pair }
    val order = remember(saved) { saved.toMutableStateList() }
    val rows = snapshot.rows.associateBy { it.pair }
    val save by rememberUpdatedState(onPairs)
    var dragged by remember(saved) { mutableStateOf<CurrencyPair?>(null) }
    var offset by remember(saved) { mutableFloatStateOf(0f) }
    // Index of the edited pair, or order.size when a new one is being added.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }

    Section("Валютные пары · перетащите за ≡") {
        CardBlock {
            order.forEach { pair ->
                key(pair) {
                    val row = rows[pair] ?: RateRow(pair, null, null, Trend.NONE)
                    PairRow(
                        row = row,
                        snapshot = snapshot,
                        canRemove = order.size > 1,
                        lifted = dragged == pair,
                        modifier = Modifier
                            .zIndex(if (dragged == pair) 1f else 0f)
                            .graphicsLayer { translationY = if (dragged == pair) offset else 0f },
                        handle = Modifier
                            .semantics {
                                contentDescription = "Переместить ${pair.label}"
                                customActions = listOf(-1 to "Выше", 1 to "Ниже").map { (step, label) ->
                                    CustomAccessibilityAction(label) {
                                        val from = order.indexOf(pair)
                                        val to = from + step
                                        if (to !in order.indices) return@CustomAccessibilityAction false
                                        order.add(to, order.removeAt(from))
                                        save(order.toList())
                                        true
                                    }
                                }
                            }
                            .pointerInput(pair, order) {
                                val height = PairRowHeight.toPx()
                                detectVerticalDragGestures(
                                    onDragStart = { dragged = pair; offset = 0f },
                                    onDragEnd = { dragged = null; offset = 0f; save(order.toList()) },
                                    onDragCancel = { dragged = null; offset = 0f; save(order.toList()) },
                                ) { change, amount ->
                                    change.consume()
                                    offset += amount
                                    val index = order.indexOf(pair)
                                    if (offset > height / 2 && index < order.lastIndex) {
                                        order.add(index + 1, order.removeAt(index))
                                        offset -= height
                                    } else if (offset < -height / 2 && index > 0) {
                                        order.add(index - 1, order.removeAt(index))
                                        offset += height
                                    }
                                }
                            },
                        onEdit = { editing = order.indexOf(pair) },
                        onRemove = { save(order.filter { it != pair }) },
                    )
                }
            }
        }
        OutlinedButton(
            onClick = { editing = order.size },
            enabled = order.size < CurrencyPair.MAX_PAIRS,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(999.dp),
        ) { Text("+ " + stringResource(R.string.add_pair)) }
    }
    editing?.let { index ->
        PairDialog(
            initial = order.getOrNull(index) ?: nextPair(order),
            isNew = index >= order.size,
            taken = order.filterIndexed { item, _ -> item != index }.toSet(),
            onDismiss = { editing = null },
        ) { pair ->
            editing = null
            val next = order.toMutableList()
            if (index < next.size) next[index] = pair else next += pair
            if (next != order.toList()) save(next)
        }
    }
}

@Composable
private fun PairRow(
    row: RateRow,
    snapshot: Snapshot,
    canRemove: Boolean,
    lifted: Boolean,
    modifier: Modifier,
    handle: Modifier,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val color = when (row.trend) {
        Trend.UP -> Color(snapshot.appearance.upColor)
        Trend.DOWN -> Color(snapshot.appearance.downColor)
        else -> muted
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(PairRowHeight)
            .clip(RoundedCornerShape(14.dp))
            .background(if (lifted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(handle.size(40.dp, PairRowHeight), contentAlignment = Alignment.Center) { Text("≡", color = muted, fontSize = 20.sp) }
        Column(Modifier.weight(1f).clickable(onClickLabel = "Изменить пару", onClick = onEdit)) {
            Text(row.pair.label, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(Currencies.title(row.pair.base), color = muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val series = snapshot.history[row.pair.label].orEmpty().ifEmpty { listOfNotNull(row.previous, row.value) }
        Spark(series, color, Modifier.size(44.dp, 18.dp))
        Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
            Text(row.value?.let { RateMath.format(it, snapshot.format.decimals) } ?: "—", fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(RateMath.changeLabel(row.previous, row.value, row.trend, snapshot.format), color = color, fontSize = 12.sp, maxLines = 1)
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .clickable(enabled = canRemove, onClickLabel = "Удалить ${row.pair.label}", onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { if (canRemove) Text("×", color = muted, fontSize = 20.sp) }
    }
}

@Composable
private fun Spark(series: List<Double>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (series.size < 2) return@Canvas
        val high = series.max()
        val span = high - series.min()
        val points = series.mapIndexed { index, value ->
            Offset(index * size.width / (series.size - 1), if (span == 0.0) size.height / 2 else ((high - value) / span).toFloat() * size.height)
        }
        points.zipWithNext { from, to -> drawLine(color, from, to, strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round) }
    }
}

@Composable
private fun PairDialog(
    initial: CurrencyPair,
    isNew: Boolean,
    taken: Set<CurrencyPair>,
    onDismiss: () -> Unit,
    onConfirm: (CurrencyPair) -> Unit,
) {
    var base by rememberSaveable { mutableStateOf(initial.base) }
    var quote by rememberSaveable { mutableStateOf(initial.quote) }
    val problem = when {
        base == quote -> stringResource(R.string.same_currency)
        CurrencyPair(base, quote) in taken -> "Такая пара уже есть."
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Новая пара" else "Изменить пару") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CurrencyMenu(base, "База") { base = it }
                CurrencyMenu(quote, "Котировка") { quote = it }
                if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        confirmButton = { TextButton(onClick = { onConfirm(CurrencyPair(base, quote)) }, enabled = problem == null) { Text("Готово") } },
    )
}

private val Contrast = Appearance(upColor = 0xFF57FFC4.toInt(), downColor = 0xFFFF7987.toInt(), textColor = -1, todayColor = 0xFFFFD464.toInt())
private val Pastel = Appearance(upColor = 0xFF9BDACA.toInt(), downColor = 0xFFFFB8AC.toInt(), textColor = 0xFFE1E5F1.toInt(), todayColor = 0xFFBDAFFF.toInt())

@Composable
private fun ColorsPage(snapshot: Snapshot, kind: WidgetKind, wide: Boolean, onSave: (Appearance) -> Unit) {
    var draft by remember { mutableStateOf(snapshot.appearance) }
    fun set(next: Appearance) { draft = next; onSave(next) }
    fun preset(from: Appearance) = draft.copy(
        upColor = from.upColor, downColor = from.downColor, weekendColor = from.weekendColor,
        dividerColor = from.dividerColor, textColor = from.textColor, todayColor = from.todayColor,
    )
    val look = snapshot.looks.of(kind)
    TwoPane(
        wide = wide,
        first = {
            Wall(!look.transparent && look.plate == PlateStyle.WHITE || look.invertText) { LookPreview(kind, look, look.toned(draft), snapshot) }
            Section("Готовые наборы") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Обычный" to Appearance.Default, "Контраст" to Contrast, "Пастель" to Pastel).forEach { (name, colors) ->
                        Pill(name, preset(colors) == draft) { set(preset(colors)) }
                    }
                }
            }
            CardBlock {
                SwitchRow("Подстраивать под белую подложку", "Цвета темнеют сами, красный остаётся красным", draft.autoContrast) {
                    set(draft.copy(autoContrast = it))
                }
            }
        },
        second = {
            CardBlock {
                ColorChoice("Рост", draft.upColor) { set(draft.copy(upColor = it)) }
                ColorChoice("Падение", draft.downColor) { set(draft.copy(downColor = it)) }
                ColorChoice("Выходные", draft.weekendColor) { set(draft.copy(weekendColor = it)) }
                ColorChoice("Сегодня", draft.todayColor) { set(draft.copy(todayColor = it)) }
                ColorChoice("Разделитель", draft.dividerColor) { set(draft.copy(dividerColor = it)) }
                ColorChoice("Текст", draft.textColor) { set(draft.copy(textColor = it)) }
            }
        },
    )
}

@Composable
private fun RefreshPage(
    snapshot: Snapshot,
    wide: Boolean,
    loading: Boolean,
    onPolicy: (RefreshPolicy) -> Unit,
    onRefresh: () -> Unit,
    onSource: (RateSource, Boolean) -> Unit,
) {
    val policy = snapshot.refresh
    TwoPane(
        wide = wide,
        first = {
            Section("Как часто") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15 to "15 мин", 30 to "30 мин", 60 to "1 ч", 180 to "3 ч", 360 to "6 ч", 0 to "Вручную").forEach { (minutes, label) ->
                        Pill(label, policy.intervalMinutes == minutes) { onPolicy(policy.copy(intervalMinutes = minutes)) }
                    }
                }
                Hint(if (snapshot.source == RateSource.CBR) "ЦБ публикует курс раз в сутки, 1–3 часа достаточно."
                    else "Android может немного отложить запуск, чтобы беречь батарею.")
            }
            CardBlock {
                SwitchRow("Только по Wi-Fi", "Экономит мобильный трафик", policy.wifiOnly) { onPolicy(policy.copy(wifiOnly = it)) }
                SwitchRow("Не обновлять ночью", if (policy.nightFrom == policy.nightUntil) "Пауза отключена" else null, policy.skipNight) {
                    onPolicy(policy.copy(skipNight = it))
                }
                if (policy.skipNight) NightHours(policy, onPolicy)
                SwitchRow("При разблокировке", "Пока приложение в памяти телефона", policy.onUnlock) { onPolicy(policy.copy(onUnlock = it)) }
            }
        },
        second = {
            Section("Источники курсов") {
                CardBlock {
                    SourceChoice.all.forEach { source ->
                        SourceRow(
                            source = source,
                            snapshot = snapshot,
                            canTurnOff = SourceChoice.all.size - snapshot.sourcesOff.size > 1,
                        ) { onSource(source, it) }
                    }
                }
                Hint("Отключённый источник пропадёт из выбора на вкладке «Курсы». Один всегда остаётся включённым.")
            }
            MainButton(if (loading) stringResource(R.string.refreshing) else "Обновить сейчас", Modifier.fillMaxWidth(), !loading, onRefresh)
            SettingsTransfer()
        },
    )
}

@Composable
private fun SourceRow(source: RateSource, snapshot: Snapshot, canTurnOff: Boolean, onChecked: (Boolean) -> Unit) {
    val on = source !in snapshot.sourcesOff
    val status = snapshot.sources[source] ?: SourceStatus()
    val published = snapshot.published?.takeIf { source == RateSource.CBR && snapshot.source == source }
    val (label, color) = when {
        !on -> "отключён" to MaterialTheme.colorScheme.onSurfaceVariant
        status.health == SourceHealth.OK -> "работает" to Color(0xFF7BE3A5)
        status.health == SourceHealth.PARTIAL -> "работает, но не для всех пар" to Color(0xFFFFC777)
        status.health == SourceHealth.FAILED -> "ошибка" to MaterialTheme.colorScheme.error
        else -> "ещё не проверялся" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val enabled = !on || canTurnOff
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(if (source == snapshot.source) "${source.title} · выбран" else source.title, fontSize = 14.sp)
            Text(label, color = color, fontSize = 12.sp)
            if (on && status.note.isNotBlank()) Hint(status.note)
            else if (on && published != null) Hint("Курс на ${RateMath.date(published)}")
        }
        Switch(checked = on, onCheckedChange = null, enabled = enabled, colors = switchColors())
    }
}

@Composable
private fun NightHours(policy: RefreshPolicy, onPolicy: (RefreshPolicy) -> Unit) {
    var editing by rememberSaveable { mutableIntStateOf(0) }
    Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("С " + clockLabel(policy.nightFrom), false) { editing = 1 }
        Pill("До " + clockLabel(policy.nightUntil), false) { editing = 2 }
    }
    if (editing > 0) {
        val start = if (editing == 1) policy.nightFrom else policy.nightUntil
        TimeDialog(start / 60, start % 60, { editing = 0 }) { hour, minute ->
            val value = hour * 60 + minute
            onPolicy(if (editing == 1) policy.copy(nightFrom = value) else policy.copy(nightUntil = value))
            editing = 0
        }
    }
}

@Composable
private fun rateCalViewModel(): RateCalViewModel {
    val app = LocalContext.current.applicationContext as RateCalApp
    return viewModel(factory = RateCalViewModel.factory(app))
}

private fun stamp(millis: Long): String {
    val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val pattern = if (at.toLocalDate() == java.time.LocalDate.now()) "HH:mm" else "d MMM, HH:mm"
    return at.format(DateTimeFormatter.ofPattern(pattern, Locale("ru")))
}

private fun clockLabel(m: Int) = String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)

@Composable
private fun ColorChoice(title: String, selected: Int, onPick: (Int) -> Unit) {
    // Preset colours are not in the palette, so the current one is added in front.
    val swatches = ColorPalette.swatches.toList().let { if (selected in it) it else listOf(selected) + it }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            swatches.forEach { swatch ->
                val current = swatch == selected
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(swatch))
                        .border(if (current) 2.dp else 1.dp, if (current) Color.White else Color.White.copy(alpha = 0.18f), CircleShape)
                        .clickable { onPick(swatch) }
                        .semantics {
                            this.selected = current
                            contentDescription = "$title, цвет #%06X".format(swatch and 0xFFFFFF)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (current) Text("✓", color = if (android.graphics.Color.luminance(swatch) > .4f) Color.Black else Color.White, fontWeight = FontWeight.Bold, lineHeight = 16.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CurrencyMenu(selected: String, label: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Currencies.all.forEach { currency ->
                DropdownMenuItem(
                    text = { Text("${currency.code}  ${currency.title}") },
                    onClick = {
                        expanded = false
                        onPick(currency.code)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        text = { TimePicker(state = state) },
    )
}

@Composable
private fun EventsPage(
    prefs: EventsPrefs,
    calendars: List<DeviceCalendar>,
    granted: Boolean,
    wide: Boolean,
    onChange: (EventsPrefs) -> Unit,
    onAskPermission: () -> Unit,
    onAskNotification: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickTime: () -> Unit,
) {
    TwoPane(
        wide = wide,
        first = {
            CardBlock {
                SwitchRow("Панель событий в виджете", "Нижняя строка общего виджета", prefs.panelEnabled) { checked ->
                    if (checked && !granted) onAskPermission() else onChange(prefs.copy(panelEnabled = checked))
                }
                if (prefs.panelEnabled) SettingRow("Строк в панели") {
                    listOf(1, 2, 3).forEach { count ->
                        Pill(count.toString(), prefs.maxRows == count) { onChange(prefs.copy(maxRows = count)) }
                        Spacer(Modifier.width(6.dp))
                    }
                }
                SwitchRow("Утреннее уведомление", "Список дел на день", prefs.morningEnabled) { checked ->
                    if (checked) onAskNotification() else onChange(prefs.copy(morningEnabled = false))
                }
                if (prefs.morningEnabled) SettingRow("Время") {
                    Pill(clockLabel(prefs.morningHour * 60 + prefs.morningMinute), true, onClick = onPickTime)
                }
            }
            Section("Что показывать") {
                CardBlock {
                    SettingRow("Период") {
                        Pill("Сегодня", !prefs.includeTomorrow) { onChange(prefs.copy(includeTomorrow = false)) }
                        Spacer(Modifier.width(6.dp))
                        Pill("+ завтра", prefs.includeTomorrow) { onChange(prefs.copy(includeTomorrow = true)) }
                    }
                    SwitchRow("События", null, prefs.showEvents) { onChange(prefs.copy(showEvents = it)) }
                    SwitchRow("Дни рождения", null, prefs.showBirthdays) { onChange(prefs.copy(showBirthdays = it)) }
                    SwitchRow("Напоминания", null, prefs.showReminders) { onChange(prefs.copy(showReminders = it)) }
                    SwitchRow("Время события", null, prefs.showTime) { onChange(prefs.copy(showTime = it)) }
                    SwitchRow("Точки под датами", "Многодневные события — на каждый день", prefs.showDots) { onChange(prefs.copy(showDots = it)) }
                }
            }
        },
        second = {
            Section("Виджет под часами") {
                CardBlock {
                    Hint("Как поставить «Дата и события»: удерживайте экран блокировки и нажмите на место под часами")
                    SwitchRow("Скрывать названия", "Вместо названия — «Событие»", prefs.lockHideTitles) { onChange(prefs.copy(lockHideTitles = it)) }
                    SwitchRow("Курс вместо даты", "Первая пара списка, когда нет событий", prefs.lockRate) { onChange(prefs.copy(lockRate = it)) }
                }
            }
            Section("Календари") {
                CardBlock {
                    if (!granted) Hint("Сначала разрешите доступ к календарю")
                    else if (calendars.isEmpty()) Hint("Календари не найдены")
                    else calendars.forEach { calendar -> CalendarRow(calendar, prefs, onChange) }
                }
            }
            CardBlock {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Доступ к календарю")
                        Text(
                            if (granted) "Разрешён" else "Не разрешён",
                            color = if (granted) Color(0xFF7BE3A5) else MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                        )
                    }
                    Pill(if (granted) "Изменить" else "Разрешить", false) { if (granted) onOpenSettings() else onAskPermission() }
                }
            }
        },
    )
}

@Composable
private fun CalendarRow(calendar: DeviceCalendar, prefs: EventsPrefs, onChange: (EventsPrefs) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(calendar.color)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(calendar.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (calendar.account.isNotBlank() && calendar.account != calendar.name) Hint(calendar.account)
            val type = prefs.kinds[calendar.id]
            val label = when (type) {
                null -> "авто"
                EventKind.EVENT -> "события"
                EventKind.BIRTHDAY -> "дни рождения"
                EventKind.REMINDER -> "напоминания"
            }
            Text("Тип: $label ↻", color = EventAccent, fontSize = 13.sp, modifier = Modifier.clickable {
                val next = EventKind.entries.getOrNull((type?.ordinal ?: -1) + 1)
                onChange(prefs.copy(kinds = if (next == null) prefs.kinds - calendar.id else prefs.kinds + (calendar.id to next)))
            }.padding(vertical = 6.dp))
        }
        Switch(
            checked = prefs.allows(calendar),
            onCheckedChange = { onChange(prefs.withToggle(calendar, it)) },
            colors = switchColors(),
        )
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
}

@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(999.dp),
        colors = ButtonDefaults.buttonColors(containerColor = EventAccent, contentColor = Color(0xFF12141A)),
    ) { Text(text, maxLines = 1) }
}

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedTrackColor = EventAccent,
    checkedThumbColor = Color(0xFF12141A),
    uncheckedTrackColor = Color(0xFF343844),
    uncheckedThumbColor = Color(0xFFC9CDD4),
    uncheckedBorderColor = Color(0xFF4A5060),
)

@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChecked)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 14.sp)
            if (subtitle != null) Hint(subtitle)
        }
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.padding(vertical = 4.dp), colors = switchColors())
    }
}

@Composable
internal fun Pill(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    fontFamily: FontFamily? = null,
    accent: Color? = null,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            selected -> Color(0xFF12141A)
            else -> MaterialTheme.colorScheme.onSurface
        },
        fontSize = 14.sp,
        fontFamily = fontFamily,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) (accent ?: EventAccent) else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        content()
    }
}

@Composable
internal fun CardBlock(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        content()
    }
}

@Composable
internal fun SettingRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
internal fun sliderColors() = SliderDefaults.colors(
    thumbColor = Color(0xFF8EB4FF),
    activeTrackColor = Color(0xFF8EB4FF),
    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
)

private fun nextPair(existing: List<CurrencyPair>): CurrencyPair {
    val used = existing.toSet()
    val bases = Currencies.codes.filter { it != "RUB" }
    for (base in bases) {
        val candidate = CurrencyPair(base, "RUB")
        if (candidate !in used) return candidate
    }
    return CurrencyPair("USD", "EUR")
}

@Composable
private fun SettingsTransfer() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Uri?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    val data = app.ratecal.data.SettingsStore(context.applicationContext).exportSettings()
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data.toByteArray()) }
                }
                "Настройки сохранены"
            }.getOrDefault("Не удалось записать файл")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    pending?.let { uri ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("Заменить общие настройки?") },
            text = { Text("Пары, источник, оформление и расписание будут взяты из файла. Выбор календарей останется прежним.") },
            confirmButton = { TextButton(onClick = {
                pending = null
                scope.launch {
                    message = runCatching {
                        withContext(Dispatchers.IO) {
                            val raw = requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                                val chars = CharArray(65537)
                                var n = 0
                                while (n < chars.size) {
                                    val size = reader.read(chars,n,chars.size-n)
                                    if (size < 0) break
                                    n += size
                                }
                                require(n in 1..65536)
                                String(chars,0,n)
                            }
                            (context.applicationContext as RateCalApp).repository.restore(raw)
                        }
                        "Настройки загружены"
                    }.getOrElse { (it as? app.ratecal.data.ImportException)?.message ?: "Проверьте формат файла RateCal" }
                }
            }) { Text("Загрузить") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Отмена") } })
    }
    Section("Перенос настроек") {
        Hint("Пары, источник, оформление и расписание. Без записей календаря.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { save.launch("RateCal.json") }) { Text("Экспорт") }
            OutlinedButton(onClick = { open.launch(arrayOf("application/json","text/plain")) }) { Text("Импорт") }
        }
        if (message.isNotBlank()) Text(message)
    }
}
