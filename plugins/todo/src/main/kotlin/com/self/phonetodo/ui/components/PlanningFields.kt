package com.self.phonetodo.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
internal fun PointsField(
    value: String,
    onChange: (String) -> Unit,
    label: String = "完成积分",
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value,
        { if (it.isEmpty() || it == "-" || it.toIntOrNull() != null) onChange(it) },
        label = { Text(label) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
    )
}

@Composable
internal fun ReminderTimeField(label: String, value: String?, onChange: (String?) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        TextButton(
            onClick = {
                val initial =
                    runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.of(20, 0))
                TimePickerDialog(
                        context,
                        { _, h, m ->
                            onChange(
                                LocalTime.of(h, m).format(DateTimeFormatter.ofPattern("HH:mm"))
                            )
                        },
                        initial.hour,
                        initial.minute,
                        true,
                    )
                    .show()
            }
        ) {
            Text(label + "  " + (value ?: "设置时间"))
        }
        if (value != null) TextButton(onClick = { onChange(null) }) { Text("关闭") }
    }
}

@Composable
internal fun DaySelector(day: LocalDate, onChange: (LocalDate) -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        TextButton(onClick = { onChange(day.minusDays(1)) }) { Text("前一天") }
        TextButton(
            onClick = {
                DatePickerDialog(
                        context,
                        { _, y, m, d -> onChange(LocalDate.of(y, m + 1, d)) },
                        day.year,
                        day.monthValue - 1,
                        day.dayOfMonth,
                    )
                    .show()
            }
        ) {
            Text(day.toString())
        }
        TextButton(onClick = { onChange(day.plusDays(1)) }) { Text("后一天") }
    }
}
