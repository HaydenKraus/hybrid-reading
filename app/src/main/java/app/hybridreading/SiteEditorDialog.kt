@file:OptIn(ExperimentalLayoutApi::class)

package app.hybridreading

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Диалог добавления и правки сайта. [onSave] возвращает текст ошибки или null, если всё сохранилось.
 * [onClearCache] есть только при правке: чистит кэш глав этого сайта.
 */
@Composable
internal fun SiteEditorDialog(
    initial: Site?,
    onDismiss: () -> Unit,
    onSave: (url: String, title: String?, limitMb: Int, zoom: Int, dark: Boolean) -> String?,
    onClearCache: (() -> Unit)? = null,
    onClearAll: (() -> Unit)? = null,
    onMeasure: (((Long?) -> Unit) -> Unit)? = null,
    hiddenCount: Int = 0,
    onClearHidden: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    refreshLabel: String? = "Обновить страницу",
    canRefresh: Boolean = true,
    onRecount: (() -> Unit)? = null,
    hiddenSelectors: List<String> = emptyList(),
    onPreviewHidden: ((String) -> Unit)? = null,
    onDeleteHidden: ((String) -> Unit)? = null,
    initialUrl: String = "",
    initialTitle: String = "",
) {
    var url by rememberSaveable { mutableStateOf(initial?.url ?: initialUrl) }
    var title by rememberSaveable { mutableStateOf(initial?.title ?: initialTitle) }
    var error by remember { mutableStateOf<String?>(null) }
    var limitMb by rememberSaveable { mutableIntStateOf(initial?.cacheLimitMb ?: 0) }
    var zoom by rememberSaveable { mutableIntStateOf(initial?.textZoom ?: 100) }
    var dark by rememberSaveable { mutableStateOf(initial?.darkMode ?: false) }
    var hiddenOpen by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var measuring by remember { mutableStateOf(onMeasure != null) }

    // Размер кэша узнаём при открытии: для этого сайт один раз загружается в скрытом WebView.
    LaunchedEffect(Unit) {
        if (onMeasure == null) return@LaunchedEffect
        onMeasure { bytes ->
            cacheBytes = bytes
            measuring = false
        }
    }

    val cacheSummary =
        when {
            measuring -> "Считаем занятое место…"
            cacheBytes == null -> "Не удалось измерить: сайт не открылся"
            else -> "Занято ${formatBytes(cacheBytes!!)}: кэш, офлайн-главы и картинки."
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый сайт" else "Правка сайта") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        error = null
                    },
                    label = { Text("Ссылка") },
                    placeholder = { Text("*****.me") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = {
                        Text(
                            if (error != null) {
                                error!!
                            } else {
                                "Можно без https:// — например: *****.me или *****.com/ranobe/123"
                            },
                        )
                    },
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название") },
                    placeholder = { Text("Необязательно") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onRefresh != null && refreshLabel != null && canRefresh) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Страница сайта", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Перезагрузить текущую страницу сайта.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = {
                            onRefresh()
                            onDismiss()
                        }) { Text("Обновить") }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Автоочистка кэша", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (limitMb == 0) {
                            "Выключена: кэш сайта не чистится автоматически."
                        } else {
                            "Когда кэш сайта превысит $limitMb МБ, скачанные главы удалятся " +
                                "автоматически. Вход сохранится."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(0, 100, 200, 500).forEach { option ->
                            FilterChip(
                                selected = limitMb == option,
                                onClick = { limitMb = option },
                                label = { Text(if (option == 0) "Выкл" else "$option МБ") },
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Отображение сайта", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Масштаб текста $zoom %",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(90, 100, 110, 120, 130, 150).forEach { option ->
                            FilterChip(
                                selected = zoom == option,
                                onClick = { zoom = option },
                                label = { Text("$option %") },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Тёмная тема", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Перекрашивать сайты без своей тёмной темы",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = dark, onCheckedChange = { dark = it })
                    }
                }
                if (onClearHidden != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Скрытые блоки", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (hiddenCount > 0) {
                                    "Спрятано на этом сайте: $hiddenCount"
                                } else {
                                    "Пока ничего не скрыто. В меню на странице есть «Удалить блок»."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (hiddenCount > 0) {
                            TextButton(onClick = { hiddenOpen = true }) { Text("Список") }
                        }
                    }
                }
                if (onClearCache != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Кэш глав сайта", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                cacheSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Очистка не сбрасывает вход на сайт.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (onRecount != null) {
                            TextButton(onClick = onRecount) { Text("Пересчитать") }
                        }
                        TextButton(onClick = {
                            onClearCache()
                            onDismiss()
                        }) { Text("Очистить") }
                    }
                }
                if (onClearAll != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Полная очистка сайта", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Кэш, хранилище и куки: сайт забудет вход, придётся войти заново.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        TextButton(onClick = {
                            onClearAll()
                            onDismiss()
                        }) { Text("Стереть") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = onSave(url.trim(), title.trim().ifBlank { null }, limitMb, zoom, dark)
                if (problem == null) onDismiss() else error = problem
            }) { Text(if (initial == null) "Добавить" else "Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )

    if (hiddenOpen) {
        AlertDialog(
            onDismissRequest = { hiddenOpen = false },
            title = { Text("Скрытые блоки") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hiddenSelectors.isEmpty()) {
                        Text(
                            "Пока ничего не скрыто.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    hiddenSelectors.forEach { selector ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                selector,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (onPreviewHidden != null) {
                                TextButton(onClick = { onPreviewHidden.invoke(selector) }) {
                                    Text("Показать")
                                }
                            }
                            if (onDeleteHidden != null) {
                                TextButton(onClick = { onDeleteHidden.invoke(selector) }) {
                                    Text("Убрать")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { hiddenOpen = false }) { Text("Готово") }
            },
            dismissButton =
                if (hiddenSelectors.isNotEmpty() && onClearHidden != null) {
                    {
                        TextButton(onClick = {
                            onClearHidden.invoke()
                            hiddenOpen = false
                        }) { Text("Вернуть все") }
                    }
                } else {
                    null
                },
        )
    }
}
