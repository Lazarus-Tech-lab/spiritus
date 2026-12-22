package ru.spiritus.android.ui.theme

/**
 * Палитры (#5: палитра отдельно от режима, режим — [ThemeMode]):
 *  - "spiritus"   — фирменная палитра редизайна #253 (по умолчанию)
 *  - "dynamic"    — цвета системы Material You (Android 12+)
 *  - "material"   — стандартные схемы Material 3
 *  - "vim:<name>" — Vim-схемы, у каждой светлый и тёмный вариант.
 */
object ThemeIds {
    const val SPIRITUS = "spiritus"
    const val DYNAMIC = "dynamic"
    const val MATERIAL = "material"
    /** Палитра, если пользователь ничего не выбирал. */
    const val DEFAULT = SPIRITUS
    fun vim(name: String) = "vim:$name"
}

/** Базовые цвета Vim-схемы (ARGB); остальные роли выводятся в [ru.spiritus.android.ui.kit.Palettes]. */
data class VimColors(
    val bg: Int,
    val fg: Int,
    val primary: Int,
    val onPrimary: Int,
    val secondary: Int,
    val tertiary: Int,
    val error: Int,
)

data class VimScheme(val name: String, val label: String, val light: VimColors, val dark: VimColors)

private fun v(bg: Long, fg: Long, p: Long, op: Long, s: Long, t: Long, e: Long) =
    VimColors(bg.toInt(), fg.toInt(), p.toInt(), op.toInt(), s.toInt(), t.toInt(), e.toInt())

val VimSchemes: List<VimScheme> = listOf(
    VimScheme("gruvbox", "Gruvbox",
        v(0xFFFBF1C7, 0xFF3C3836, 0xFFB57614, 0xFFFBF1C7, 0xFF79740E, 0xFF076678, 0xFF9D0006),
        v(0xFF282828, 0xFFEBDBB2, 0xFFFABD2F, 0xFF282828, 0xFFB8BB26, 0xFF83A598, 0xFFFB4934)),
    VimScheme("solarized", "Solarized",
        v(0xFFFDF6E3, 0xFF586E75, 0xFF268BD2, 0xFFFFFFFF, 0xFF2AA198, 0xFFB58900, 0xFFDC322F),
        v(0xFF002B36, 0xFF839496, 0xFF268BD2, 0xFF002B36, 0xFF2AA198, 0xFFB58900, 0xFFFF6E67)),
    VimScheme("dracula", "Dracula",
        v(0xFFF8F8F2, 0xFF282A36, 0xFF7048A8, 0xFFFFFFFF, 0xFFC2185B, 0xFF0277BD, 0xFFD32F2F),
        v(0xFF282A36, 0xFFF8F8F2, 0xFFBD93F9, 0xFF282A36, 0xFFFF79C6, 0xFF8BE9FD, 0xFFFF5555)),
    VimScheme("nord", "Nord",
        v(0xFFECEFF4, 0xFF2E3440, 0xFF5E81AC, 0xFFECEFF4, 0xFF88C0D0, 0xFFA3BE8C, 0xFFBF616A),
        v(0xFF2E3440, 0xFFD8DEE9, 0xFF88C0D0, 0xFF2E3440, 0xFF81A1C1, 0xFFA3BE8C, 0xFFE88A93)),
    VimScheme("monokai", "Monokai",
        v(0xFFFAFAF5, 0xFF272822, 0xFF5E9E00, 0xFFFFFFFF, 0xFFD63384, 0xFF0097A7, 0xFFC2185B),
        v(0xFF272822, 0xFFF8F8F2, 0xFFA6E22E, 0xFF272822, 0xFFF92672, 0xFF66D9EF, 0xFFFF4655)),
    VimScheme("onedark", "One Dark",
        v(0xFFFAFAFA, 0xFF383A42, 0xFF4078F2, 0xFFFFFFFF, 0xFFA626A4, 0xFF50A14F, 0xFFE45649),
        v(0xFF282C34, 0xFFABB2BF, 0xFF61AFEF, 0xFF282C34, 0xFFC678DD, 0xFF98C379, 0xFFE06C75)),
    VimScheme("tokyonight", "Tokyo Night",
        v(0xFFE1E2E7, 0xFF343B58, 0xFF2E5CB8, 0xFFFFFFFF, 0xFF9745BE, 0xFF007197, 0xFFC64343),
        v(0xFF1A1B26, 0xFFC0CAF5, 0xFF7AA2F7, 0xFF1A1B26, 0xFFBB9AF7, 0xFF7DCFFF, 0xFFF7768B)),
    VimScheme("catppuccin", "Catppuccin",
        v(0xFFEFF1F5, 0xFF4C4F69, 0xFF8839EF, 0xFFEFF1F5, 0xFFEA76CB, 0xFF179299, 0xFFD20F39),
        v(0xFF1E1E2E, 0xFFCDD6F4, 0xFFCBA6F7, 0xFF1E1E2E, 0xFFF5C2E7, 0xFF89DCEB, 0xFFF38BA8)),
    VimScheme("rosepine", "Rosé Pine",
        v(0xFFFAF4ED, 0xFF575279, 0xFF907AA9, 0xFFFAF4ED, 0xFFB4637A, 0xFF286983, 0xFFB03030),
        v(0xFF191724, 0xFFE0DEF4, 0xFFC4A7E7, 0xFF191724, 0xFFEBBCBA, 0xFF9CCFD8, 0xFFEB6F92)),
    VimScheme("kanagawa", "Kanagawa",
        v(0xFFF2ECBC, 0xFF545464, 0xFF43436C, 0xFFF2ECBC, 0xFFB35B79, 0xFF3D7A4C, 0xFFC84053),
        v(0xFF1F1F28, 0xFFDCD7BA, 0xFF957FB8, 0xFF1F1F28, 0xFF7FB4CA, 0xFF98BB6C, 0xFFE46876)),
)
