package app.ratecal.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ratecal.data.BottomKind
import app.ratecal.data.Snapshot
import app.ratecal.data.WidgetKind
import app.ratecal.data.YieldPrefs
import app.ratecal.work.BottomItem
import app.ratecal.work.LockStatus
import app.ratecal.work.LockWatch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The row of the look page that opens [LockPage]. */
@Composable
internal fun LockEntry(onOpen: () -> Unit) {
    CardBlock {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Экран блокировки", fontSize = 14.sp)
                Hint("Скрывать виджет под плеером Samsung")
            }
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 20.sp)
        }
    }
}

/** When the widgets on the lock screen give way to what Samsung shows at its bottom. */
@Composable
internal fun LockPage(snapshot: Snapshot, kind: WidgetKind, wide: Boolean, onChange: (YieldPrefs) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val status by LockWatch.status.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(LockWatch.granted(context)) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var sample by rememberSaveable { mutableStateOf<BottomKind?>(BottomKind.MEDIA) }
    val prefs = snapshot.yielding
    // Access is given on a system page, so it is looked up again on the way back.
    LifecycleResumeEffect(Unit) {
        granted = LockWatch.granted(context)
        onPauseOrDispose { }
    }
    BackHandler(onBack = onBack)
    fun change(next: YieldPrefs) { if (granted) onChange(next) else asking = true }

    TwoPane(
        wide = wide,
        first = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("‹ Вид", false, onClick = onBack)
                Text("Экран блокировки", fontSize = 18.sp, fontWeight = FontWeight.Medium)
            }
            val shown = prefs.visible(locked = true, bottom = listOfNotNull(sample))
            Wall(false) {
                val look = snapshot.looks.of(kind)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.alpha(shown / 100f)) { LookPreview(kind, look, look.toned(snapshot.appearance), snapshot) }
                    sample?.let { BottomSample(it) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Пусто", sample == null) { sample = null }
                Pill("Плеер", sample == BottomKind.MEDIA) { sample = BottomKind.MEDIA }
                Pill("Режим", sample == BottomKind.MODE) { sample = BottomKind.MODE }
            }
            Section("Уступать место внизу экрана") {
                CardBlock {
                    SwitchRow("Плееру", "Музыка, радио, видео", granted && prefs.media) { change(prefs.copy(media = it)) }
                    SwitchRow("Режиму Samsung", "Сон, вождение и другие, «Не беспокоить»", granted && prefs.mode) { change(prefs.copy(mode = it)) }
                    SwitchRow("Таймеру, записи, звонку, маршруту", "«Живые» уведомления", granted && prefs.live) { change(prefs.copy(live = it)) }
                }
            }
            Section("Насколько видно виджет") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    YieldPrefs.levels.forEach { level ->
                        Pill(if (level == 0) "Скрыть" else "$level%", prefs.level == level) { change(prefs.copy(level = level)) }
                    }
                }
                if (Build.VERSION.SDK_INT < 31) Hint("До Android 12 виджет можно только скрыть.")
            }
        },
        second = {
            CardBlock {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Доступ к уведомлениям")
                        Text(
                            if (granted) "Разрешён" else "Не разрешён",
                            color = if (granted) Color(0xFF7BE3A5) else MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                        )
                    }
                    Pill(if (granted) "Изменить" else "Разрешить", false) { if (granted) openAccess(context) else asking = true }
                }
            }
            if (granted) Section("Проверка") { CardBlock { StatusRows(status) } }
            Hint("Обычные уведомления виджет не меняют. На разблокированном телефоне он всегда обычный.")
        },
    )

    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Нужен доступ к уведомлениям") },
        text = {
            Text(
                "Иначе RateCal не узнает, что на экране блокировки появился плеер или режим.\n\n" +
                    "Android разрешает этим доступом читать уведомления. RateCal проверяет только, есть ли среди них плеер, режим или «живое». " +
                    "Тексты не читает, ничего не сохраняет и не отправляет.\n\n" +
                    "Если Android пишет, что настройка ограничена: откройте сведения о приложении, нажмите ⋮ и выберите «Разрешить ограниченные настройки».",
            )
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Не сейчас") } },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                openAccess(context)
            }) { Text("Открыть", color = MaterialTheme.colorScheme.secondary) }
        },
    )
}

@Composable
private fun BottomSample(kind: BottomKind) {
    Text(
        if (kind == BottomKind.MEDIA) "◂◂    ❚❚    ▸▸" else "Режим «Сон»",
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (kind == BottomKind.MEDIA) Color(0xFF3A2830) else Color(0xFF2E3560))
            .padding(horizontal = 28.dp, vertical = 16.dp),
    )
}

/** Shows which apps are seen, so a mark that Samsung changes can be found from a screenshot. */
@Composable
private fun StatusRows(status: LockStatus) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!status.connected) {
            Text("Android ещё не подключил RateCal к уведомлениям", color = Color(0xFFFFC777), fontSize = 14.sp)
            return@Column
        }
        val (known, other) = status.items.partition { it.kind != null }
        Text("Сейчас внизу", fontSize = 14.sp)
        if (known.isEmpty()) Hint("ничего") else known.forEach { Hint(line(it)) }
        if (other.isNotEmpty()) {
            Text("Постоянные, на них виджет не реагирует", fontSize = 14.sp)
            other.forEach { Hint(it.app) }
        }
        Text("Последняя смена виджета", fontSize = 14.sp)
        val at = status.changedAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss")) }
        Hint(when {
            at == null -> "ещё не было"
            status.percent == 100 -> "$at, виджет вернулся"
            status.percent == 0 -> "$at, виджет скрыт"
            else -> "$at, виджет ${status.percent}%"
        })
    }
}

private fun line(item: BottomItem) = when (item.kind) {
    BottomKind.MEDIA -> "плеер"
    BottomKind.MODE -> "режим"
    else -> "живое уведомление"
} + " · " + item.app

private fun openAccess(context: Context) {
    val pages = buildList {
        if (Build.VERSION.SDK_INT >= 30) add(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, LockWatch.component(context).flattenToString()),
        )
        add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        add(Intent(Settings.ACTION_SETTINGS))
    }
    for (page in pages) try {
        context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    } catch (_: ActivityNotFoundException) {
        continue
    }
}
