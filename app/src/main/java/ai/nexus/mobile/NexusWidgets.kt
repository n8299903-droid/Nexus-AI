package ai.nexus.mobile

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val WidgetBg = ColorProvider(Color(0xFF151E2D))
private val WidgetAccent = ColorProvider(Color(0xFF8EA7FF))
private val WidgetText = ColorProvider(Color(0xFFF3F6FC))
private val WidgetMuted = ColorProvider(Color(0xFFA8B3C5))

class NexusTasksWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val raw = context.getSharedPreferences("nexus_tasks", Context.MODE_PRIVATE).getString("items", "[]") ?: "[]"
        val tasks = runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val item = array.getJSONObject(i)
                if (item.optBoolean("done")) null else {
                    val dueAt = item.optLong("dueAt", 0L)
                    val remaining = ((dueAt - System.currentTimeMillis()).coerceAtLeast(0L) / 60000L)
                    val countdown = if (dueAt <= 0L) "" else if (dueAt <= System.currentTimeMillis()) "Срок наступил" else "Осталось: ${remaining / 1440}д ${(remaining % 1440) / 60}ч ${remaining % 60}м"
                    item.optString("title") to countdown
                }
            }.take(4)
        }.getOrDefault(emptyList())
        provideContent {
            Column(
                modifier = GlanceModifier.fillMaxSize().background(WidgetBg).padding(14.dp)
                    .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
            ) {
                Text("Мои задачи", style = TextStyle(color = WidgetText, fontSize = 17.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(7.dp))
                if (tasks.isEmpty()) Text("Нет активных задач", style = TextStyle(color = WidgetMuted, fontSize = 13.sp))
                tasks.forEach { task ->
                    Text("• ${task.first}", style = TextStyle(color = WidgetText, fontSize = 13.sp))
                    if (task.second.isNotBlank()) Text(task.second, style = TextStyle(color = WidgetAccent, fontSize = 11.sp))
                    Spacer(GlanceModifier.height(4.dp))
                }
            }
        }
    }
}

class NexusScheduleWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val schedule = context.getSharedPreferences("nexus_schedule", Context.MODE_PRIVATE)
            .getString("text", "").orEmpty().lineSequence().map { it.trim() }.filter { it.isNotBlank() }.take(6).toList()
        provideContent {
            Column(
                modifier = GlanceModifier.fillMaxSize().background(WidgetBg).padding(14.dp)
                    .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
            ) {
                Text("Моё расписание", style = TextStyle(color = WidgetText, fontSize = 17.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(7.dp))
                if (schedule.isEmpty()) Text("Добавь расписание в Nexus AI", style = TextStyle(color = WidgetMuted, fontSize = 13.sp))
                schedule.forEach { line ->
                    Text(line, style = TextStyle(color = WidgetText, fontSize = 12.sp))
                    Spacer(GlanceModifier.height(3.dp))
                }
            }
        }
    }
}

class NexusTasksWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NexusTasksWidget()
}

class NexusScheduleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NexusScheduleWidget()
}

fun refreshNexusWidgets(context: Context) {
    CoroutineScope(Dispatchers.IO).launch {
        runCatching { NexusTasksWidget().updateAll(context) }
        runCatching { NexusScheduleWidget().updateAll(context) }
    }
}
