package ru.spiritus.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import ru.spiritus.android.R

/**
 * Material 3 theming:
 *  - "dynamic"      — system Material You colors (Android 12+), follows OS light/dark
 *  - "material_*"   — stock Material 3 light/dark schemes
 *  - "vim:<name>:<mode>" — Vim colorschemes, each in a light and a dark variant,
 *    converted to a full Material 3 ColorScheme from the scheme's core palette
 *    (background/foreground + syntax accent colors).
 */
object ThemeIds {
    const val DYNAMIC = "dynamic"
    const val MATERIAL_LIGHT = "material_light"
    const val MATERIAL_DARK = "material_dark"
    fun vim(name: String, dark: Boolean) = "vim:$name:${if (dark) "dark" else "light"}"
}

data class VimPalette(
    val bg: Color,
    val fg: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val tertiary: Color,
    val error: Color
)

data class VimTheme(
    val name: String,
    val label: String,
    val light: VimPalette,
    val dark: VimPalette
)

private fun c(hex: Long) = Color(hex)

val VimThemes: List<VimTheme> = listOf(
    VimTheme(
        "gruvbox", "Gruvbox",
        light = VimPalette(c(0xFFFBF1C7), c(0xFF3C3836), c(0xFFB57614), c(0xFFFBF1C7), c(0xFF79740E), c(0xFF076678), c(0xFF9D0006)),
        dark = VimPalette(c(0xFF282828), c(0xFFEBDBB2), c(0xFFFABD2F), c(0xFF282828), c(0xFFB8BB26), c(0xFF83A598), c(0xFFFB4934))
    ),
    VimTheme(
        "solarized", "Solarized",
        light = VimPalette(c(0xFFFDF6E3), c(0xFF586E75), c(0xFF268BD2), c(0xFFFFFFFF), c(0xFF2AA198), c(0xFFB58900), c(0xFFDC322F)),
        dark = VimPalette(c(0xFF002B36), c(0xFF839496), c(0xFF268BD2), c(0xFF002B36), c(0xFF2AA198), c(0xFFB58900), c(0xFFFF6E67))
    ),
    VimTheme(
        "dracula", "Dracula",
        light = VimPalette(c(0xFFF8F8F2), c(0xFF282A36), c(0xFF7048A8), c(0xFFFFFFFF), c(0xFFC2185B), c(0xFF0277BD), c(0xFFD32F2F)),
        dark = VimPalette(c(0xFF282A36), c(0xFFF8F8F2), c(0xFFBD93F9), c(0xFF282A36), c(0xFFFF79C6), c(0xFF8BE9FD), c(0xFFFF5555))
    ),
    VimTheme(
        "nord", "Nord",
        light = VimPalette(c(0xFFECEFF4), c(0xFF2E3440), c(0xFF5E81AC), c(0xFFECEFF4), c(0xFF88C0D0), c(0xFFA3BE8C), c(0xFFBF616A)),
        dark = VimPalette(c(0xFF2E3440), c(0xFFD8DEE9), c(0xFF88C0D0), c(0xFF2E3440), c(0xFF81A1C1), c(0xFFA3BE8C), c(0xFFE88A93))
    ),
    VimTheme(
        "monokai", "Monokai",
        light = VimPalette(c(0xFFFAFAF5), c(0xFF272822), c(0xFF5E9E00), c(0xFFFFFFFF), c(0xFFD63384), c(0xFF0097A7), c(0xFFC2185B)),
        dark = VimPalette(c(0xFF272822), c(0xFFF8F8F2), c(0xFFA6E22E), c(0xFF272822), c(0xFFF92672), c(0xFF66D9EF), c(0xFFFF4655))
    ),
    VimTheme(
        "onedark", "One Dark",
        light = VimPalette(c(0xFFFAFAFA), c(0xFF383A42), c(0xFF4078F2), c(0xFFFFFFFF), c(0xFFA626A4), c(0xFF50A14F), c(0xFFE45649)),
        dark = VimPalette(c(0xFF282C34), c(0xFFABB2BF), c(0xFF61AFEF), c(0xFF282C34), c(0xFFC678DD), c(0xFF98C379), c(0xFFE06C75))
    ),
    VimTheme(
        "tokyonight", "Tokyo Night",
        light = VimPalette(c(0xFFE1E2E7), c(0xFF343B58), c(0xFF2E5CB8), c(0xFFFFFFFF), c(0xFF9745BE), c(0xFF007197), c(0xFFC64343)),
        dark = VimPalette(c(0xFF1A1B26), c(0xFFC0CAF5), c(0xFF7AA2F7), c(0xFF1A1B26), c(0xFFBB9AF7), c(0xFF7DCFFF), c(0xFFF7768B))
    ),
    VimTheme(
        "catppuccin", "Catppuccin",
        light = VimPalette(c(0xFFEFF1F5), c(0xFF4C4F69), c(0xFF8839EF), c(0xFFEFF1F5), c(0xFFEA76CB), c(0xFF179299), c(0xFFD20F39)),
        dark = VimPalette(c(0xFF1E1E2E), c(0xFFCDD6F4), c(0xFFCBA6F7), c(0xFF1E1E2E), c(0xFFF5C2E7), c(0xFF89DCEB), c(0xFFF38BA8))
    ),
    VimTheme(
        "rosepine", "Rosé Pine",
        light = VimPalette(c(0xFFFAF4ED), c(0xFF575279), c(0xFF907AA9), c(0xFFFAF4ED), c(0xFFB4637A), c(0xFF286983), c(0xFFB03030)),
        dark = VimPalette(c(0xFF191724), c(0xFFE0DEF4), c(0xFFC4A7E7), c(0xFF191724), c(0xFFEBBCBA), c(0xFF9CCFD8), c(0xFFEB6F92))
    ),
    VimTheme(
        "kanagawa", "Kanagawa",
        light = VimPalette(c(0xFFF2ECBC), c(0xFF545464), c(0xFF43436C), c(0xFFF2ECBC), c(0xFFB35B79), c(0xFF3D7A4C), c(0xFFC84053)),
        dark = VimPalette(c(0xFF1F1F28), c(0xFFDCD7BA), c(0xFF957FB8), c(0xFF1F1F28), c(0xFF7FB4CA), c(0xFF98BB6C), c(0xFFE46876))
    )
)

private fun vimColorScheme(p: VimPalette, dark: Boolean): ColorScheme {
    fun mix(fraction: Float) = lerp(p.bg, p.fg, fraction)
    fun container(accent: Color) = lerp(accent, p.bg, if (dark) 0.72f else 0.82f)
    val onBg = p.fg
    return if (dark) {
        darkColorScheme(
            primary = p.primary, onPrimary = p.onPrimary,
            primaryContainer = container(p.primary), onPrimaryContainer = p.fg,
            secondary = p.secondary, onSecondary = p.bg,
            secondaryContainer = container(p.secondary), onSecondaryContainer = p.fg,
            tertiary = p.tertiary, onTertiary = p.bg,
            tertiaryContainer = container(p.tertiary), onTertiaryContainer = p.fg,
            error = p.error, onError = p.bg,
            errorContainer = container(p.error), onErrorContainer = p.fg,
            background = p.bg, onBackground = onBg,
            surface = mix(0.05f), onSurface = p.fg,
            surfaceVariant = mix(0.12f), onSurfaceVariant = mix(0.78f),
            surfaceContainerLowest = mix(0.03f),
            surfaceContainerLow = mix(0.06f),
            surfaceContainer = mix(0.10f),
            surfaceContainerHigh = mix(0.16f),
            surfaceContainerHighest = mix(0.22f),
            outline = mix(0.35f), outlineVariant = mix(0.26f),
            inverseSurface = p.fg, inverseOnSurface = p.bg,
            scrim = p.bg
        )
    } else {
        lightColorScheme(
            primary = p.primary, onPrimary = p.onPrimary,
            primaryContainer = container(p.primary), onPrimaryContainer = p.fg,
            secondary = p.secondary, onSecondary = p.onPrimary,
            secondaryContainer = container(p.secondary), onSecondaryContainer = p.fg,
            tertiary = p.tertiary, onTertiary = p.onPrimary,
            tertiaryContainer = container(p.tertiary), onTertiaryContainer = p.fg,
            error = p.error, onError = p.onPrimary,
            errorContainer = container(p.error), onErrorContainer = p.fg,
            background = p.bg, onBackground = onBg,
            surface = mix(0.04f), onSurface = p.fg,
            surfaceVariant = mix(0.10f), onSurfaceVariant = mix(0.72f),
            surfaceContainerLowest = p.bg,
            surfaceContainerLow = mix(0.03f),
            surfaceContainer = mix(0.06f),
            surfaceContainerHigh = mix(0.10f),
            surfaceContainerHighest = mix(0.14f),
            outline = mix(0.45f), outlineVariant = mix(0.30f),
            inverseSurface = p.fg, inverseOnSurface = p.bg,
            scrim = p.bg
        )
    }
}

fun colorSchemeFor(themeId: String, dark: Boolean, context: android.content.Context): ColorScheme {
    return when {
        themeId == ThemeIds.DYNAMIC -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (dark) darkColorScheme() else lightColorScheme()
            }
        }
        themeId == ThemeIds.MATERIAL_LIGHT -> lightColorScheme()
        themeId == ThemeIds.MATERIAL_DARK -> darkColorScheme()
        themeId.startsWith("vim:") -> {
            val parts = themeId.split(":")
            val name = parts.getOrNull(1) ?: ""
            val isDark = parts.getOrNull(2) == "dark"
            val theme = VimThemes.firstOrNull { it.name == name }
            if (theme == null) {
                if (isDark) darkColorScheme() else lightColorScheme()
            } else {
                vimColorScheme(if (isDark) theme.dark else theme.light, isDark)
            }
        }
        else -> if (dark) darkColorScheme() else lightColorScheme()
    }
}

data class ThemeOption(
    val id: String,
    val labelRes: Int?,
    val labelText: String,
    val previewBg: Color,
    val previewPrimary: Color,
    val previewFg: Color,
    val isDarkVariant: Boolean
)

@Composable
fun themeOptions(): List<ThemeOption> {
    val opts = mutableListOf(
        ThemeOption(ThemeIds.DYNAMIC, R.string.theme_dynamic, "Material You", MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onBackground, false),
        ThemeOption(ThemeIds.MATERIAL_LIGHT, R.string.theme_material_light, "Material Light", lightColorScheme().background, lightColorScheme().primary, lightColorScheme().onBackground, false),
        ThemeOption(ThemeIds.MATERIAL_DARK, R.string.theme_material_dark, "Material Dark", darkColorScheme().background, darkColorScheme().primary, darkColorScheme().onBackground, true)
    )
    for (vim in VimThemes) {
        opts += ThemeOption(
            ThemeIds.vim(vim.name, false), null, "${vim.label} · Light",
            vim.light.bg, vim.light.primary, vim.light.fg, false
        )
        opts += ThemeOption(
            ThemeIds.vim(vim.name, true), null, "${vim.label} · Dark",
            vim.dark.bg, vim.dark.primary, vim.dark.fg, true
        )
    }
    return opts
}

private fun scaledTypography(scale: Float): androidx.compose.material3.Typography {
    if (scale == 1.0f) return androidx.compose.material3.Typography()
    val base = androidx.compose.material3.Typography()
    fun scaled(style: androidx.compose.ui.text.TextStyle) = style.copy(
        fontSize = style.fontSize * scale,
        lineHeight = style.lineHeight * scale
    )
    return androidx.compose.material3.Typography(
        displayLarge = scaled(base.displayLarge),
        displayMedium = scaled(base.displayMedium),
        displaySmall = scaled(base.displaySmall),
        headlineLarge = scaled(base.headlineLarge),
        headlineMedium = scaled(base.headlineMedium),
        headlineSmall = scaled(base.headlineSmall),
        titleLarge = scaled(base.titleLarge),
        titleMedium = scaled(base.titleMedium),
        titleSmall = scaled(base.titleSmall),
        bodyLarge = scaled(base.bodyLarge),
        bodyMedium = scaled(base.bodyMedium),
        bodySmall = scaled(base.bodySmall),
        labelLarge = scaled(base.labelLarge),
        labelMedium = scaled(base.labelMedium),
        labelSmall = scaled(base.labelSmall)
    )
}

@Composable
fun SpiritusTheme(themeId: String, textScale: Float = 1.0f, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = colorSchemeFor(themeId, dark, context)
    val typography = androidx.compose.runtime.remember(textScale) { scaledTypography(textScale) }
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
