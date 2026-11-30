package com.self.phonetodo.widget

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.self.toolbox.pluginapi.TodoWidgetRowItem
import com.self.toolbox.pluginapi.TodoWidgetSnapshot
import com.self.toolbox.pluginapi.TodoWidgetSnapshotProvider
import com.self.toolbox.pluginapi.findToolboxService

/**
 * Host-owned Glance AppWidget stub preserving existing home-screen widget bindings.
 * Pulls live snapshot data from the loaded Todo plugin via [TodoWidgetSnapshotProvider].
 */
class PhoneTodoWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val now = System.currentTimeMillis()
        val snapshot = context.findToolboxService<TodoWidgetSnapshotProvider>()
            ?.buildSnapshot(now)
            ?: TodoWidgetSnapshot()
        val mainComponent = ComponentName(context.packageName, TOOLBOX_MAIN_ACTIVITY)

        provideContent {
            WidgetContent(
                mainComponent = mainComponent,
                unlocks = snapshot.unlocks,
                screenTime = snapshot.screenTime,
                todayCount = snapshot.todayCount,
                rows = snapshot.rows,
            )
        }
    }

    @Composable
    private fun WidgetContent(
        mainComponent: ComponentName,
        unlocks: Int,
        screenTime: String,
        todayCount: Int,
        rows: List<TodoWidgetRowItem>,
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(Color(0xEB0F1316))
                .clickable(actionStartActivity(mainComponent))
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (todayCount > 0) "今日 $todayCount" else "今日",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFEEF2F1)),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(modifier = GlanceModifier.defaultWeight())
                Text(
                    text = "${unlocks}次  $screenTime",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF3DB59E)),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }

            Spacer(modifier = GlanceModifier.height(10.dp))

            if (rows.isEmpty()) {
                Text(
                    text = "今日待办已清空",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF818C91)),
                        fontSize = 13.sp,
                    ),
                )
            } else {
                rows.forEach { row ->
                    Text(
                        text = if (row.isUrgentRed) "● ${row.title}" else row.title,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(if (row.isUrgentRed) Color(0xFFF06C6C) else Color(0xFFEEF2F1)),
                            fontSize = 13.sp,
                        ),
                        modifier = GlanceModifier.padding(vertical = 2.dp),
                    )
                }
                if (todayCount > rows.size) {
                    Text(
                        text = "其余 ${todayCount - rows.size} 项",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFF818C91)),
                            fontSize = 11.sp,
                        ),
                        modifier = GlanceModifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }

    companion object {
        private const val TOOLBOX_MAIN_ACTIVITY = "com.self.toolbox.ToolboxActivity"
    }
}

class PhoneTodoWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PhoneTodoWidget()
}
