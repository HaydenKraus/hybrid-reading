package app.hybridreading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun MenuSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var options by remember { mutableStateOf(MenuPreferences.read(context)) }
    val height = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Плавающее меню") },
        text = {
            Column(Modifier.heightIn(max = height).verticalScroll(rememberScrollState())) {
                Text("Сторона", style = MaterialTheme.typography.titleSmall)
                Row {
                    TextButton(onClick = { options = options.copy(leftSide = true) }) {
                        Text(if (options.leftSide) "✓ Слева" else "Слева")
                    }
                    TextButton(onClick = { options = options.copy(leftSide = false) }) {
                        Text(if (!options.leftSide) "✓ Справа" else "Справа")
                    }
                }
                Row(
                    modifier =
                        Modifier.fillMaxWidth().toggleable(
                            options.locked,
                            role = Role.Checkbox,
                            onValueChange = { options = options.copy(locked = it) },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = options.locked, onCheckedChange = null)
                    Text("Закрепить положение", modifier = Modifier.weight(1f))
                }
                Text("Автоскрытие", style = MaterialTheme.typography.titleSmall)
                Text("При прокрутке скрывается сразу.", style = MaterialTheme.typography.bodySmall)
                MenuPreferences.hideDelays.forEach { delay ->
                    val caption =
                        when (delay) {
                            0L -> "Без таймера"
                            4500L -> "Через 4,5 секунды"
                            else -> "Через ${delay / 1000} секунд"
                        }
                    TextButton(onClick = { options = options.copy(hideDelayMillis = delay) }) {
                        Text((if (options.hideDelayMillis == delay) "✓ " else "") + caption)
                    }
                }
                Text("Порядок действий", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Сверху вниз: сначала ближняя дуга из четырёх кнопок, затем дальняя. " +
                        "Меню раскрывается к центру экрана.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "Подписи находятся под кнопками. Полное название — при долгом нажатии.",
                    style = MaterialTheme.typography.bodySmall,
                )
                options.order.forEachIndexed { index, id ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val caption = MenuPreferences.captions.getValue(id)
                        Text(caption, modifier = Modifier.weight(1f))

                        fun move(to: Int) {
                            val changed = options.order.toMutableList()
                            changed.removeAt(index)
                            changed.add(to, id)
                            options = options.copy(order = changed)
                        }
                        TextButton(
                            onClick = { move(index - 1) },
                            enabled = index > 0,
                            modifier = Modifier.semantics { contentDescription = "$caption: выше" },
                        ) { Text("↑") }
                        TextButton(
                            onClick = { move(index + 1) },
                            enabled = index < options.order.lastIndex,
                            modifier = Modifier.semantics { contentDescription = "$caption: ниже" },
                        ) { Text("↓") }
                    }
                }
                TextButton(onClick = { options = MenuOptions() }) { Text("Сбросить настройки меню") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                MenuPreferences.save(context, options)
                onDismiss()
            }) { Text("Применить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
