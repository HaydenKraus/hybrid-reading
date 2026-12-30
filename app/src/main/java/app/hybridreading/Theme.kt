package app.hybridreading

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat

val LocalAppAppearance = staticCompositionLocalOf { AppAppearance() }

private val shapes =
    Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(10.dp),
        large = RoundedCornerShape(12.dp),
        extraLarge = RoundedCornerShape(16.dp),
    )

@Composable
fun InkTheme(content: @Composable () -> Unit) {
    val selected by AppearanceStore.appearance.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val appearance = remember(selected, systemDark) { selected.resolved(systemDark) }
    val scheme =
        remember(appearance) {
            val base =
                if (ColorUtils.calculateLuminance(appearance.background) < 0.4) {
                    darkColorScheme()
                } else {
                    lightColorScheme()
                }
            val text = Color(appearance.foregroundColor)
            val surface = Color(appearance.surfaceColor)
            val low =
                Color(ColorUtils.blendARGB(appearance.background, appearance.foregroundColor, 0.03f))
            val high =
                Color(ColorUtils.blendARGB(appearance.background, appearance.foregroundColor, 0.06f))
            val highest =
                Color(ColorUtils.blendARGB(appearance.background, appearance.foregroundColor, 0.09f))
            val container = ColorUtils.blendARGB(appearance.surfaceColor, appearance.accents.first(), 0.15f)
            val primary = legibleAccent(appearance.accents.first(), appearance.background)
            val secondary = legibleAccent(appearance.accents.last(), appearance.background)
            base.copy(
                primary = Color(primary),
                onPrimary = Color(readableTextColor(listOf(primary))),
                primaryContainer = Color(container),
                onPrimaryContainer = text,
                secondary = Color(secondary),
                onSecondary = Color(readableTextColor(listOf(secondary))),
                secondaryContainer = Color(container),
                onSecondaryContainer = text,
                background = Color(appearance.background),
                onBackground = text,
                surface = surface,
                onSurface = text,
                surfaceVariant = Color(ColorUtils.blendARGB(appearance.background, appearance.foregroundColor, 0.1f)),
                onSurfaceVariant = Color(ColorUtils.blendARGB(appearance.background, appearance.foregroundColor, 0.7f)),
                outline = Color(appearance.borderColor),
                outlineVariant = Color(appearance.borderColor),
                surfaceTint = Color.Transparent,
                surfaceContainerLowest = Color(appearance.background),
                surfaceContainerLow = low,
                surfaceContainer = surface,
                surfaceContainerHigh = high,
                surfaceContainerHighest = highest,
            )
        }
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { window ->
            val light = appearance.foregroundColor == android.graphics.Color.BLACK
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
    }
    CompositionLocalProvider(LocalAppAppearance provides appearance) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
    }
}

/** Градиент статический: перерисовка нужна только при смене настроек или состояния кнопки. */
@Composable
fun AccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val appearance = LocalAppAppearance.current
    val brush =
        remember(appearance.accents) {
            val colors = appearance.accents.map { Color(it) }
            Brush.linearGradient(if (colors.size == 1) colors + colors else colors)
        }
    val shape =
        if (appearance.buttonShape == ButtonShape.ROUND) RoundedCornerShape(50) else RoundedCornerShape(10.dp)
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.clip(shape).background(brush),
        shape = shape,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = Color.Transparent,
                contentColor = Color(appearance.accentForegroundColor),
            ),
        content = content,
    )
}
