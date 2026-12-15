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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import ru.spiritus.android.R

/**
 * Палитры Material 3 (#5: палитра отдельно от режима, режим — [ThemeMode]):
 *  - "dynamic"    — цвета системы Material You (Android 12+)
 *  - "material"   — стандартные схемы Material 3
 *  - "vim:<name>" — Vim-схемы, у каждой светлый и тёмный вариант, развёрнутые
 *    в полную ColorScheme из базовой палитры (фон/текст + акценты).
 */
object ThemeIds {
    const val DYNAMIC = "dynamic"
    const val MATERIAL = "material"
    fun vim(name: String) = "vim:$name"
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

fun colorSchemeFor(palette: String, dark: Boolean, context: android.content.Context): ColorScheme {
    val id = ThemePrefs.split(palette).first
    return when {
        id == ThemeIds.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        id.startsWith("vim:") -> {
            val theme = VimThemes.firstOrNull { it.name == id.removePrefix("vim:") }
            if (theme == null) { if (dark) darkColorScheme() else lightColorScheme() }
            else vimColorScheme(if (dark) theme.dark else theme.light, dark)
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
    val previewFg: Color
)

/** Палитры для выбора; превью — в текущем режиме (светлом или тёмном). */
@Composable
fun themeOptions(dark: Boolean): List<ThemeOption> {
    val context = LocalContext.current
    val dyn = colorSchemeFor(ThemeIds.DYNAMIC, dark, context)
    val mat = if (dark) darkColorScheme() else lightColorScheme()
    val opts = mutableListOf(
        ThemeOption(ThemeIds.DYNAMIC, R.string.theme_dynamic, "Material You", dyn.background, dyn.primary, dyn.onBackground),
        ThemeOption(ThemeIds.MATERIAL, R.string.theme_material, "Material", mat.background, mat.primary, mat.onBackground)
    )
    for (vim in VimThemes) {
        val p = if (dark) vim.dark else vim.light
        opts += ThemeOption(ThemeIds.vim(vim.name), null, vim.label, p.bg, p.primary, p.fg)
    }
    return opts
}

/**
 * Тёмная ли сейчас тема для режима. «По расписанию» пересчитывается раз в минуту,
 * поэтому переключение в 22:00/07:00 происходит без перезапуска.
 */
@Composable
fun rememberDarkTheme(mode: ThemeMode, nightFrom: Int, nightTo: Int): Boolean {
    val systemDark = isSystemInDarkTheme()
    var minute by remember { mutableIntStateOf(currentMinuteOfDay()) }
    if (mode == ThemeMode.SCHEDULE) {
        LaunchedEffect(Unit) {
            while (true) {
                minute = currentMinuteOfDay()
                delay(60_000L - System.currentTimeMillis() % 60_000L + 100)
            }
        }
    }
    return ThemePrefs.isDark(mode, systemDark, minute, nightFrom, nightTo)
}

private fun currentMinuteOfDay(): Int {
    val c = java.util.Calendar.getInstance()
    return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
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
fun SpiritusTheme(
    palette: String,
    mode: ThemeMode,
    nightFrom: Int,
    nightTo: Int,
    textScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dark = rememberDarkTheme(mode, nightFrom, nightTo)
    val scheme = colorSchemeFor(palette, dark, context)
    // Иконки статус-бара и навигации — под тему приложения, а не системы (режим может отличаться).
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val typography = androidx.compose.runtime.remember(textScale) { scaledTypography(textScale) }
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
