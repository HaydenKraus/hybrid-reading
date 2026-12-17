@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.hybridreading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val menuIcons =
    mapOf(
        "home" to R.drawable.ic_home,
        "sites" to R.drawable.ic_globe,
        "protection" to R.drawable.ic_shield,
        "find" to R.drawable.ic_search,
        "hide" to R.drawable.ic_hide,
        "reload" to R.drawable.ic_reload,
        "settings" to R.drawable.ic_settings,
        "history" to R.drawable.ic_history,
    )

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
                FlowRow {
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
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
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
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("Порядок действий", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Стрелки меняют порядок кнопок. Удерживайте кнопку в меню, чтобы увидеть полное название.",
                    style = MaterialTheme.typography.bodySmall,
                )
                options.order.forEachIndexed { index, id ->
                    if (index == 0 || index == 4) {
                        Text(
                            if (index == 0) "Ближняя дуга" else "Дальняя дуга",
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val caption = MenuPreferences.captions.getValue(id)
                        Icon(
                            painterResource(menuIcons.getValue(id)),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(caption, modifier = Modifier.weight(1f).padding(start = 6.dp))

                        fun move(to: Int) {
                            val changed = options.order.toMutableList()
                            changed.removeAt(index)
                            changed.add(to, id)
                            options = options.copy(order = changed)
                        }
                        IconButton(onClick = { move(index - 1) }, enabled = index > 0) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Переместить выше — $caption")
                        }
                        IconButton(onClick = { move(index + 1) }, enabled = index < options.order.lastIndex) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Переместить ниже — $caption")
                        }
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
