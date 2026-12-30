@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.hybridreading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale

private val backgroundPalette = listOf(0xFF151B23, 0xFFF5F7FA, 0xFFF6F1E8, 0xFF000000, 0xFF211D26)
private val accentPalette = listOf(0xFF88B9CF, 0xFF3B6C8E, 0xFF9A7457, 0xFFAD9AC4, 0xFF78ADA0, 0xFFE0B47B)
private val hexColorPattern = Regex("[0-9a-fA-F]{6}")

private fun colorHex(color: Int): String = String.format(Locale.ROOT, "%06X", color and 0xFFFFFF)

internal fun parseAppearanceColor(hex: String): Int? =
    hex.trim().removePrefix("#").takeIf { it.matches(hexColorPattern) }
        ?.toLong(16)?.toInt()?.or(0xFF000000.toInt())

@Composable
fun AppearanceDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { AppearanceStore.appearance.value }
    val systemDark = isSystemInDarkTheme()
    var mode by rememberSaveable { mutableStateOf(initial.mode) }
    var buttonShape by rememberSaveable { mutableStateOf(initial.buttonShape) }
    var backgroundHex by rememberSaveable { mutableStateOf(colorHex(initial.background)) }
    var accentCount by rememberSaveable { mutableIntStateOf(initial.accents.size) }
    var accentHexes by rememberSaveable {
        mutableStateOf<List<String>>(
            (0..2).map { colorHex(initial.accents.getOrElse(it) { accentPalette[it].toInt() }) },
        )
    }
    val background = remember(backgroundHex) { parseAppearanceColor(backgroundHex) }
    val accents = remember(accentHexes, accentCount) { accentHexes.take(accentCount).map { parseAppearanceColor(it) } }
    val valid = mode != AppearanceMode.CUSTOM || (background != null && accents.all { it != null })
    val draft =
        remember(background, accents, mode, buttonShape) {
            AppAppearance(
                background = background ?: initial.background,
                accents =
                    accents.mapIndexed { index, color ->
                        color ?: initial.accents.getOrElse(index) { accentPalette[index].toInt() }
                    },
                mode = mode,
                buttonShape = buttonShape,
            )
        }
    val preview = remember(draft, systemDark) { draft.resolved(systemDark) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column {
                Text(
                    "Внешний вид",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 12.dp),
                )
                Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
                    AppearancePreview(preview)
                }
                Column(
                    modifier =
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Тема", style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 2,
                    ) {
                        listOf(
                            AppearanceMode.SYSTEM to "Как в системе",
                            AppearanceMode.LIGHT to "Светлая",
                            AppearanceMode.DARK to "Тёмная",
                            AppearanceMode.AMOLED to "AMOLED",
                            AppearanceMode.CUSTOM to "Персональная",
                        ).forEach { (value, label) ->
                            FilterChip(selected = mode == value, onClick = { mode = value }, label = { Text(label) })
                        }
                    }
                    Text(
                        when (mode) {
                            AppearanceMode.SYSTEM -> "Светлая и тёмная темы переключаются вместе с Android."
                            AppearanceMode.AMOLED -> "Чёрный фон интерфейса. Цвета сайтов не меняются."
                            else -> "Изменения видны в предпросмотре. Сохраните их кнопкой «Применить»."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Форма кнопок", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ButtonShape.ROUND to "Круглые",
                            ButtonShape.SQUARE to "Квадратные",
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = buttonShape == value,
                                onClick = { buttonShape = value },
                                label = { Text(label) },
                            )
                        }
                    }
                    if (mode == AppearanceMode.CUSTOM) {
                        Text("Готовые цвета", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                Triple("Мягкая ночь", 0xFF151B23.toInt(), 0xFF88B9CF.toInt()),
                                Triple("Тёплая бумага", 0xFFF6F1E8.toInt(), 0xFF9A7457.toInt()),
                                Triple("Чёрный", 0xFF000000.toInt(), 0xFF88B9CF.toInt()),
                            ).forEach { (label, presetBackground, presetAccent) ->
                                TextButton(onClick = {
                                    backgroundHex = colorHex(presetBackground)
                                    accentCount = 1
                                    accentHexes = ArrayList(listOf(colorHex(presetAccent)) + accentHexes.drop(1))
                                }) { Text(label) }
                            }
                        }
                        Text("Фон", style = MaterialTheme.typography.titleMedium)
                        AppearanceColorInput("Цвет фона", backgroundHex, backgroundPalette) { backgroundHex = it }
                        Text("Акцент", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Один", "2 цвета", "3 цвета").forEachIndexed { index, label ->
                                FilterChip(
                                    selected = accentCount == index + 1,
                                    onClick = { accentCount = index + 1 },
                                    label = { Text(label) },
                                )
                            }
                        }
                        repeat(accentCount) { index ->
                            AppearanceColorInput("Цвет ${index + 1}", accentHexes[index], accentPalette) { value ->
                                accentHexes = ArrayList(accentHexes).also { it[index] = value }
                            }
                        }
                        if (preview.accentContrast < 4.5) {
                            Text(
                                "У градиента низкий контраст с надписями. Выберите цвета ближе по яркости.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        "Тема и форма применяются к интерфейсу приложения. Оформление сайтов настраивается отдельно.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        val defaults = AppAppearance()
                        mode = AppearanceMode.SYSTEM
                        buttonShape = ButtonShape.ROUND
                        backgroundHex = colorHex(defaults.background)
                        accentCount = defaults.accents.size
                        accentHexes =
                            ArrayList(
                                (0..2).map {
                                    colorHex(defaults.accents.getOrElse(it) { accentPalette[it].toInt() })
                                },
                            )
                    }) { Text("Сбросить настройки") }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Button(
                        enabled = valid,
                        onClick = {
                            if (valid) {
                                AppearanceStore.save(context, draft)
                                onDismiss()
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("Применить") }
                }
            }
        }
    }
}

@Composable
private fun AppearanceColorInput(
    label: String,
    value: String,
    palette: List<Long>,
    onChange: (String) -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    if (pickerOpen) {
        ColorPickerDialog(
            label = label,
            initialHex = value,
            onDismiss = { pickerOpen = false },
            onUse = {
                onChange(it)
                pickerOpen = false
            },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.removePrefix("#").take(6).uppercase(Locale.ROOT)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(label) },
            prefix = { Text("#") },
            singleLine = true,
            isError = parseAppearanceColor(value) == null,
            supportingText = {
                if (parseAppearanceColor(value) == null) Text("Введите 6 знаков: 0–9 и A–F")
            },
            keyboardOptions =
                KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            palette.forEach { swatch ->
                val hex = colorHex(swatch.toInt())
                val selected = value.equals(hex, ignoreCase = true)
                Box(
                    modifier =
                        Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                            .clickable { onChange(hex) }
                            .semantics { contentDescription = "$label: #$hex" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(30.dp).background(Color(swatch), RoundedCornerShape(7.dp))
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(7.dp),
                            ),
                    )
                }
            }
        }
        TextButton(
            onClick = { pickerOpen = true },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label: палитра и RGB" },
        ) { Text("Палитра и RGB") }
    }
}

@Composable
private fun AppearancePreview(appearance: AppAppearance) {
    val foreground = Color(appearance.foregroundColor)
    val onAccent = Color(appearance.accentForegroundColor)
    val brush =
        remember(appearance.accents) {
            val colors = appearance.accents.map { Color(it) }.let { if (it.size == 1) it + it else it }
            Brush.linearGradient(colors)
        }
    val shape = RoundedCornerShape(10.dp)
    val buttonShape = if (appearance.buttonShape == ButtonShape.ROUND) RoundedCornerShape(50) else shape
    Column(
        Modifier.fillMaxWidth().background(Color(appearance.background), shape)
            .border(1.dp, Color(appearance.borderColor), shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Предпросмотр", color = foreground, style = MaterialTheme.typography.labelMedium)
        Text("Hybrid Reading", color = foreground, style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).background(brush, buttonShape).padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Продолжить", color = onAccent, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(48.dp).background(brush, buttonShape), contentAlignment = Alignment.Center) {
                Text("•••", color = onAccent, fontSize = 18.sp)
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
