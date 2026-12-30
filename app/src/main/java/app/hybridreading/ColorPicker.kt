@file:OptIn(ExperimentalMaterial3Api::class)

package app.hybridreading

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import android.graphics.Color as AndroidColor

internal fun pickerRgb(
    red: String,
    green: String,
    blue: String,
): Int? {
    val channels = listOf(red, green, blue).map { it.trim().toIntOrNull()?.takeIf { value -> value in 0..255 } }
    if (channels.any { it == null }) return null
    return 0xFF000000.toInt() or (channels[0]!! shl 16) or (channels[1]!! shl 8) or channels[2]!!
}

internal fun pickerHsv(
    color: Int,
    previousHue: Float,
): FloatArray =
    FloatArray(3).also {
        AndroidColor.colorToHSV(color, it)
        if (it[1] == 0f || it[2] == 0f) it[0] = previousHue
    }

internal fun pickerColor(
    hue: Float,
    saturation: Float,
    brightness: Float,
): Int = AndroidColor.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), saturation, brightness))

internal fun saturationValueAt(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
): Pair<Float, Float> =
    (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f) to
        (1f - y / height.coerceAtLeast(1f)).coerceIn(0f, 1f)

private fun pickerHex(color: Int): String = String.format(Locale.ROOT, "%06X", color and 0xFFFFFF)

private fun pickerChannels(color: Int): ArrayList<String> =
    arrayListOf(
        AndroidColor.red(color).toString(),
        AndroidColor.green(color).toString(),
        AndroidColor.blue(color).toString(),
    )

@Composable
internal fun ColorPickerDialog(
    label: String,
    initialHex: String,
    onDismiss: () -> Unit,
    onUse: (String) -> Unit,
) {
    val initial = remember { parseAppearanceColor(initialHex) ?: AndroidColor.BLACK }
    val initialHsv = remember { pickerHsv(initial, 0f) }
    var hue by rememberSaveable { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(initialHsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(initialHsv[2]) }
    var selected by rememberSaveable { mutableIntStateOf(initial) }
    var channels by rememberSaveable { mutableStateOf<List<String>>(pickerChannels(initial)) }
    var hex by rememberSaveable { mutableStateOf(pickerHex(initial)) }
    val valid = pickerRgb(channels[0], channels[1], channels[2]) != null && parseAppearanceColor(hex) != null

    fun fromColor(color: Int) {
        val hsv = pickerHsv(color, hue)
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
        selected = color
        hex = pickerHex(color)
    }

    fun fromHsv(
        newHue: Float = hue,
        newSaturation: Float = saturation,
        newBrightness: Float = brightness,
    ) {
        hue = newHue
        saturation = newSaturation
        brightness = newBrightness
        selected = pickerColor(hue, saturation, brightness)
        channels = pickerChannels(selected)
        hex = pickerHex(selected)
    }

    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    val hueBrush = remember { Brush.horizontalGradient((0..6).map { Color(pickerColor(it * 60f, 1f, 1f)) }) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column {
                Text(
                    "$label — палитра",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(20.dp),
                )
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(44.dp)
                            .background(Color(selected), RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("#$hex", color = Color(AppAppearance(background = selected).foregroundColor))
                    }
                    SaturationValuePalette(label, hue, saturation, brightness) { newSaturation, newBrightness ->
                        fromHsv(newSaturation = newSaturation, newBrightness = newBrightness)
                    }
                    Text("Оттенок", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = hue,
                        onValueChange = { fromHsv(newHue = it) },
                        valueRange = 0f..360f,
                        modifier = Modifier.semantics { contentDescription = "$label: оттенок" },
                        track = {
                            Box(Modifier.fillMaxWidth().height(12.dp).background(hueBrush, RoundedCornerShape(4.dp)))
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("R", "G", "B").forEachIndexed { index, name ->
                            OutlinedTextField(
                                value = channels[index],
                                onValueChange = { value ->
                                    val next = ArrayList(channels).also { it[index] = value }
                                    channels = next
                                    pickerRgb(next[0], next[1], next[2])?.let { fromColor(it) }
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text(name) },
                                singleLine = true,
                                isError = channels[index].trim().toIntOrNull()?.let { it in 0..255 } != true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                    }
                    Text("RGB: от 0 до 255", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = hex,
                        onValueChange = { value ->
                            hex = value.removePrefix("#").uppercase(Locale.ROOT)
                            parseAppearanceColor(hex)?.let {
                                fromColor(it)
                                channels = pickerChannels(it)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("HEX") },
                        prefix = { Text("#") },
                        singleLine = true,
                        isError = parseAppearanceColor(hex) == null,
                        supportingText = { Text("6 знаков: 0–9 и A–F") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Button(onClick = { onUse(pickerHex(selected)) }, enabled = valid) { Text("Использовать") }
                }
            }
        }
    }
}

@Composable
private fun SaturationValuePalette(
    label: String,
    hue: Float,
    saturation: Float,
    brightness: Float,
    onSelect: (Float, Float) -> Unit,
) {
    val select by rememberUpdatedState(onSelect)
    val hueBrush =
        remember(hue) {
            Brush.horizontalGradient(listOf(Color.White, Color(pickerColor(hue, 1f, 1f))))
        }
    val shadeBrush =
        remember {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
        }
    val density = LocalDensity.current
    val markerRadius = with(density) { 9.dp.toPx() }
    val markerStroke = with(density) { 2.dp.toPx() }
    Canvas(
        Modifier.fillMaxWidth().height(170.dp)
            .semantics {
                contentDescription = "$label: насыщенность и яркость"
                stateDescription = "Насыщенность ${(saturation * 100).toInt()}%, яркость ${(brightness * 100).toInt()}%"
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val (firstSaturation, firstBrightness) =
                        saturationValueAt(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat())
                    select(firstSaturation, firstBrightness)
                    down.consume()
                    drag(down.id) { change ->
                        val (nextSaturation, nextBrightness) =
                            saturationValueAt(
                                change.position.x,
                                change.position.y,
                                size.width.toFloat(),
                                size.height.toFloat(),
                            )
                        select(nextSaturation, nextBrightness)
                        change.consume()
                    }
                }
            },
    ) {
        drawRect(hueBrush)
        drawRect(shadeBrush)
        val center = Offset(saturation * size.width, (1f - brightness) * size.height)
        drawCircle(Color.Black, markerRadius, center, style = Stroke(markerStroke))
        drawCircle(Color.White, markerRadius * 7f / 9f, center, style = Stroke(markerStroke))
    }
}
