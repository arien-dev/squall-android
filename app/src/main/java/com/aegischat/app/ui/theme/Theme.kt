package com.aegischat.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class SquallColors(
    val page: Color,
    val surface: Color,
    val surface2: Color,
    val text: Color,
    val secondary: Color,
    val separator: Color,
    val fill: Color,
    val accent: Color,
    val accentFill: Color,
    val otherBubble: Color,
    val danger: Color,
    val isDark: Boolean,
    val bubbleText: Color = Color.White,
)

val LightSquallColors = SquallColors(
    page = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF2F2F7),
    text = Color(0xFF000000),
    secondary = Color(0xBA3C3C43), // rgba(60,60,67,0.73)
    separator = Color(0x383C3C43), // rgba(60,60,67,0.22)
    fill = Color(0x1F787880), // rgba(120,120,128,0.12)
    accent = Color(0xFF007AFF),
    accentFill = Color(0xFF0071EC),
    otherBubble = Color(0xFFE9E9EB),
    danger = Color(0xFFC90012),
    isDark = false,
)

val DarkSquallColors = SquallColors(
    page = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    surface2 = Color(0xFF2C2C2E),
    text = Color(0xFFFFFFFF),
    secondary = Color(0x99EBEBF5), // rgba(235,235,245,0.6)
    separator = Color(0xA6545458), // rgba(84,84,88,0.65)
    fill = Color(0x3D787880), // rgba(120,120,128,0.24)
    accent = Color(0xFF0A84FF),
    accentFill = Color(0xFF0974DF),
    otherBubble = Color(0xFF26262A),
    danger = Color(0xFFFF453A),
    isDark = true,
)

val LocalSquallColors = staticCompositionLocalOf { LightSquallColors }

object SquallThemeTokens {
    val colors: SquallColors
        @Composable get() = LocalSquallColors.current
}

/** Chat themes (default/ocean/violet/rose/sunset/midnight) with light and dark tokens. */
object ChatVisuals {
    data class ChatPalette(val ownLight: Color, val ownDark: Color, val otherLight: Color, val otherDark: Color)

    private val palettes = mapOf(
        "default" to ChatPalette(Color(0xFF0071EC), Color(0xFF0974DF), Color(0xFFE9E9EB), Color(0xFF26262A)),
        "ocean" to ChatPalette(Color(0xFF0A84FF), Color(0xFF2AA7FF), Color(0xFFE3F2FD), Color(0xFF102A3A)),
        "violet" to ChatPalette(Color(0xFF7C4DFF), Color(0xFF9E7BFF), Color(0xFFF0E9FF), Color(0xFF251B3A)),
        "rose" to ChatPalette(Color(0xFFE91E63), Color(0xFFFF5C8A), Color(0xFFFCE4EC), Color(0xFF3A1824)),
        "sunset" to ChatPalette(Color(0xFFF4511E), Color(0xFFFF7043), Color(0xFFFFF0E6), Color(0xFF3A2015)),
        "midnight" to ChatPalette(Color(0xFF1F2A44), Color(0xFF3A4D7A), Color(0xFFE8ECF5), Color(0xFF151A26)),
    )

    fun ownBubbleColor(theme: String, isDark: Boolean, customHex: String?): Color {
        if (!customHex.isNullOrBlank()) parseHex(customHex)?.let { return it }
        val p = palettes[theme] ?: palettes.getValue("default")
        return if (isDark) p.ownDark else p.ownLight
    }

    fun otherBubbleColor(theme: String, isDark: Boolean): Color {
        val p = palettes[theme] ?: palettes.getValue("default")
        return if (isDark) p.otherDark else p.otherLight
    }

    fun contrastTextColor(background: Color): Color {
        val r = background.red * 255.0
        val g = background.green * 255.0
        val b = background.blue * 255.0
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
        return if (luminance > 0.6) Color(0xFF111B21) else Color.White
    }

    fun parseHex(hex: String): Color? {
        val cleaned = hex.trim().removePrefix("#")
        if (cleaned.length != 6 && cleaned.length != 8) return null
        return runCatching {
            val value = cleaned.toLong(16)
            if (cleaned.length == 6) Color(0xFF000000 or value) else Color(value)
        }.getOrNull()
    }
}

@Composable
fun SquallTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkSquallColors else LightSquallColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            background = colors.page,
            surface = colors.surface,
            surfaceVariant = colors.surface2,
            onSurface = colors.text,
            onBackground = colors.text,
            error = colors.danger,
            outline = colors.separator,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            background = colors.page,
            surface = colors.surface,
            surfaceVariant = colors.surface2,
            onSurface = colors.text,
            onBackground = colors.text,
            error = colors.danger,
            outline = colors.separator,
        )
    }
    val typography = Typography().let { base ->
        base.copy(
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, lineHeight = 22.sp, color = colors.text),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 20.sp, color = colors.text),
            bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 17.sp, color = colors.secondary),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.text),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.text),
            labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.secondary),
        )
    }
    val shapes = Shapes(
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(22.dp),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalSquallColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
