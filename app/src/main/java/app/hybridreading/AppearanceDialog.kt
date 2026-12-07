package app.hybridreading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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

private val backgroundPalette = listOf(0xFF000000, 0xFF101014, 0xFF151B1E, 0xFF17131D, 0xFF211617)
private val accentPalette = listOf(0xFF35DFCE, 0xFFAD7DF4, 0xFFFF626E, 0xFF76B5FF, 0xFFFFC46B, 0xFFBDE58B)

private fun colorHex(color: Int): String = String.format(Locale.ROOT, "%06X", color and 0xFFFFFF)

internal fun parseAppearanceColor(hex: String): Int? =
    hex.trim().removePrefix("#").takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
        ?.toLong(16)?.toInt()?.or(0xFF000000.toInt())

@Composable
fun AppearanceDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val initial = remember { AppearanceStore.appearance.value }
    var backgroundHex by rememberSaveable { mutableStateOf(colorHex(initial.background)) }
    var accentCount by rememberSaveable { mutableIntStateOf(initial.accents.size) }
    var accentHexes by rememberSaveable {
        mutableStateOf(ArrayList((0..2).map { colorHex(initial.accents.getOrElse(it) { accentPalette[it].toInt() }) }))
    }
    val background = parseAppearanceColor(backgroundHex)
    val accents = accentHexes.take(accentCount).map { parseAppearanceColor(it) }
    val valid = background != null && accents.all { it != null }
    val preview =
        AppAppearance(
            background ?: initial.background,
            accents.mapIndexed { index, color ->
                color ?: initial.accents.getOrElse(index) { accentPalette[index].toInt() }
            },
        )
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
                Column(
                    modifier =
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppearancePreview(preview)
                    if (preview.accentContrast < 4.5) {
                        Text(
                            "У этих цветов низкий контраст с надписями. Лучше выбрать оттенки ближе по яркости.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("Фон", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "AMOLED — чёрный #000000. Можно выбрать другой оттенок или ввести свой HEX.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AppearanceColorInput("Цвет фона", backgroundHex, backgroundPalette) { backgroundHex = it }
                    Text("Акцент", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text(
                        "Акцент и градиент применяются к кнопкам приложения. Оформление сайтов не меняется.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        val defaults = AppAppearance()
                        backgroundHex = colorHex(defaults.background)
                        accentCount = defaults.accents.size
                        accentHexes = ArrayList(accentPalette.take(3).map { colorHex(it.toInt()) })
                    }) { Text("Сбросить на AMOLED + аквамарин") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Button(
                        enabled = valid,
                        onClick = {
                            if (valid) {
                                AppearanceStore.save(context, preview)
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
    val colors = appearance.accents.map { Color(it) }.let { if (it.size == 1) it + it else it }
    val brush = Brush.linearGradient(colors)
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().background(Color(appearance.background), shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Предпросмотр", color = foreground, style = MaterialTheme.typography.labelMedium)
        Text("Hybrid Reading", color = foreground, style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).background(brush, shape).padding(12.dp), contentAlignment = Alignment.Center) {
                Text("Продолжить чтение", color = onAccent, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.size(44.dp).background(brush, shape), contentAlignment = Alignment.Center) {
                Text("•••", color = onAccent, fontSize = 18.sp)
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
