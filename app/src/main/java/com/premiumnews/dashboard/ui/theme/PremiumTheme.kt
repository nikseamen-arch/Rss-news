package com.premiumnews.dashboard.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class PremiumThemeId(val storageKey: String) {
    Amoled("amoled"),
    Samsung("samsung"),
    Light("light"),
    Neon("neon");

    companion object {
        fun from(key: String?): PremiumThemeId = entries.firstOrNull { it.storageKey == key } ?: Amoled
    }
}

@Immutable
data class PremiumColors(
    val background: Color,
    val surface: Color,
    val card: Color,
    val accent: Color,
    val accentBright: Color,
    val text: Color,
    val muted: Color,
    val divider: Color,
    val success: Color,
    val warning: Color,
    val breaking: Color,
    val onAccent: Color,
    val light: Boolean,
    /** Заливка кнопок: белый текст на ней читается (контраст от 4,5). */
    val fill: Color = Color(0xFF1668D9),
)

object PremiumSpace {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 20.dp
    val xxl: Dp = 24.dp
    val thumb: Dp = 72.dp
    val tile: Dp = 148.dp
    val hero: Dp = 196.dp
}

object PremiumRadius {
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 22.dp
    val pill: Dp = 999.dp
}

object PremiumType {
    val display = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp)
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val body = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp)
    val caption = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
    val label = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp)
}

private val AmoledColors = PremiumColors(
    background = Color(0xFF000000),
    surface = Color(0xFF10151F),
    card = Color(0xFF192333),
    accent = Color(0xFF2385FF),
    accentBright = Color(0xFF318FFF),
    text = Color(0xFFF5F7FC),
    muted = Color(0xFF9AA5B7),
    divider = Color(0xFF293344),
    success = Color(0xFF2BCB70),
    warning = Color(0xFFFFAA35),
    breaking = Color(0xFFFF4545),
    onAccent = Color.White,
    light = false,
)

private val SamsungColors = AmoledColors.copy(
    background = Color(0xFF071426),
    surface = Color(0xFF0E1C33),
    card = Color(0xFF143056),
    accent = Color(0xFF2385FF),
    accentBright = Color(0xFF36D9FF),
)

private val LightColors = PremiumColors(
    background = Color(0xFFF3F6FB),
    surface = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    accent = Color(0xFF2385FF),
    accentBright = Color(0xFF1867D6),
    text = Color(0xFF121826),
    muted = Color(0xFF5C6B82),
    divider = Color(0xFFD8E0EC),
    success = Color(0xFF1E9E57),
    warning = Color(0xFFC47E12),
    breaking = Color(0xFFD92D2D),
    onAccent = Color.White,
    light = true,
)

private val NeonColors = AmoledColors.copy(
    background = Color(0xFF07040D),
    surface = Color(0xFF140A1E),
    card = Color(0xFF231032),
    fill = Color(0xFF8E2FE0),
    accent = Color(0xFFB14BFF),
    accentBright = Color(0xFF36D9FF),
)

fun PremiumThemeId.colors(): PremiumColors = when (this) {
    PremiumThemeId.Amoled -> AmoledColors
    PremiumThemeId.Samsung -> SamsungColors
    PremiumThemeId.Light -> LightColors
    PremiumThemeId.Neon -> NeonColors
}

val LocalPremiumColors = staticCompositionLocalOf { AmoledColors }

object PremiumTheme {
    val colors: PremiumColors
        @Composable get() = LocalPremiumColors.current
    val space = PremiumSpace
    val radius = PremiumRadius
    val type = PremiumType
}

@Composable
fun PremiumTheme(id: PremiumThemeId, content: @Composable () -> Unit) {
    val colors = id.colors()
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = colors.light
            controller.isAppearanceLightNavigationBars = colors.light
        }
    }
    val scheme = if (colors.light) {
        lightColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.card,
            onPrimary = colors.onAccent,
            onBackground = colors.text,
            onSurface = colors.text,
        )
    } else {
        darkColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.card,
            onPrimary = colors.onAccent,
            onBackground = colors.text,
            onSurface = colors.text,
        )
    }
    CompositionLocalProvider(LocalPremiumColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
