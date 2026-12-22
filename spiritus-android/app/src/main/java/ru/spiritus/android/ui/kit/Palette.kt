package ru.spiritus.android.ui.kit

import android.content.Context
import android.os.Build
import androidx.annotation.ColorInt
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemePrefs
import ru.spiritus.android.ui.theme.VimColors
import ru.spiritus.android.ui.theme.VimSchemes

/**
 * Цвета UI на View (#253). Роли — из макета редизайна (`bg`, `surf`, `text`, `muted`, `line`,
 * `accent`, `soft`, `link`, `saved`, `chat`, `danger`); фирменная палитра задаёт их напрямую,
 * палитры dynamic / material / vim выводят их из ролей Material 3 ([fromM3]).
 */
data class Palette(
    val dark: Boolean,
    /** Фон экранов, карточек, диалогов, входящих пузырей. */
    @ColorInt val bg: Int,
    /** Нижняя панель, полоса разделов, поле поиска, страницы настроек и профиля. */
    @ColorInt val surf: Int,
    @ColorInt val text: Int,
    /** Вторичный текст: время, превью, неактивные вкладки, подсказки. */
    @ColorInt val muted: Int,
    /** Разделители 1 dp. */
    @ColorInt val line: Int,
    /** FAB, бейджи, активная вкладка. */
    @ColorInt val accent: Int,
    @ColorInt val onAccent: Int,
    /** Подложка активного пункта навигации, выбранной строки, иконок «Новая группа». */
    @ColorInt val soft: Int,
    /** Акцентный текст: заголовки секций, «Закреплённое сообщение», авторы комментариев. */
    @ColorInt val link: Int,
    /** Постоянная серая подложка строки «Избранное». */
    @ColorInt val saved: Int,
    /** Фон ленты сообщений и строки поля ввода. */
    @ColorInt val chatBg: Int,
    @ColorInt val danger: Int,
    @ColorInt val bubbleOut: Int,
    @ColorInt val onBubbleOut: Int,
    @ColorInt val bubbleIn: Int,
    @ColorInt val onBubbleIn: Int,
    /** Плашка даты в ленте. */
    @ColorInt val chip: Int,
    @ColorInt val onChip: Int,
    /** Ручка нижнего листа. */
    @ColorInt val handle: Int,
    /** Подложка полей ввода на фоне [surf] (чуть контрастнее). */
    @ColorInt val field: Int,
    /** Код и цитаты в пузырях. */
    @ColorInt val codeBg: Int,
) {
    val online: Int get() = 0xFF2E9E5B.toInt()
    val ripple: Int get() = withAlpha(text, 0.10f)
    val scrim: Int get() = 0x730A0C18
    val scrimStrong: Int get() = 0x8C0A0C18.toInt()
    /** Фирменный акцент — полоска закрепа, кнопка микрофона, подчёркивание вкладок. */
    val brand: Int get() = bubbleOut
    val onBrand: Int get() = onBubbleOut
}

object Palettes {
    fun resolve(context: Context, storedId: String, dark: Boolean): Palette {
        val id = ThemePrefs.split(storedId).first
        return when {
            id == ThemeIds.SPIRITUS -> spiritus(dark)
            id == ThemeIds.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamic(context, dark)
            id == ThemeIds.DYNAMIC -> spiritus(dark)
            id.startsWith("vim:") -> VimSchemes.firstOrNull { it.name == id.removePrefix("vim:") }
                ?.let { vim(if (dark) it.dark else it.light, dark) } ?: spiritus(dark)
            id == ThemeIds.MATERIAL -> material(dark)
            else -> spiritus(dark)
        }
    }

    /** Фирменная палитра редизайна #253 (токены макета). */
    fun spiritus(dark: Boolean): Palette = if (!dark) Palette(
        dark = false,
        bg = 0xFFFFFFFF.toInt(), surf = 0xFFF4F4F9.toInt(), text = 0xFF172033.toInt(), muted = 0xFF545D73.toInt(),
        line = 0xFFECEDF2.toInt(), accent = 0xFF5B5BD6.toInt(), onAccent = 0xFFFFFFFF.toInt(),
        soft = 0xFFE8E8FC.toInt(), link = 0xFF4444B8.toInt(), saved = 0xFFF0F1F4.toInt(),
        chatBg = 0xFFEEF0F7.toInt(), danger = 0xFFB3261E.toInt(),
        bubbleOut = 0xFF5B5BD6.toInt(), onBubbleOut = 0xFFFFFFFF.toInt(),
        bubbleIn = 0xFFFFFFFF.toInt(), onBubbleIn = 0xFF172033.toInt(),
        chip = 0xFFDFE2EE.toInt(), onChip = 0xFF4A5268.toInt(), handle = 0xFFC9CCD8.toInt(),
        field = 0xFFFFFFFF.toInt(), codeBg = 0xFFF0F1F6.toInt(),
    ) else Palette(
        dark = true,
        bg = 0xFF15161C.toInt(), surf = 0xFF1E2029.toInt(), text = 0xFFECEDF3.toInt(), muted = 0xFF9AA0B4.toInt(),
        line = 0xFF272935.toInt(), accent = 0xFFA5A5F7.toInt(), onAccent = 0xFF15161C.toInt(),
        soft = 0xFF2C2D4A.toInt(), link = 0xFFA5A5F7.toInt(), saved = 0xFF22242E.toInt(),
        chatBg = 0xFF0F1015.toInt(), danger = 0xFFFF9C94.toInt(),
        bubbleOut = 0xFF5B5BD6.toInt(), onBubbleOut = 0xFFFFFFFF.toInt(),
        bubbleIn = 0xFF1E2029.toInt(), onBubbleIn = 0xFFECEDF3.toInt(),
        chip = 0xFF272935.toInt(), onChip = 0xFF9AA0B4.toInt(), handle = 0xFF3A3D4C.toInt(),
        field = 0xFF1E2029.toInt(), codeBg = 0xFF23252F.toInt(),
    )

    /** Роли Material 3 → роли макета. */
    private fun fromM3(
        dark: Boolean,
        primary: Int, onPrimary: Int, primaryContainer: Int, onPrimaryContainer: Int,
        secondaryContainer: Int, error: Int,
        background: Int, onSurface: Int, onSurfaceVariant: Int,
        surfaceLow: Int, surfaceContainer: Int, surfaceHigh: Int, surfaceHighest: Int,
        outline: Int, outlineVariant: Int,
    ) = Palette(
        dark = dark,
        bg = background, surf = surfaceContainer, text = onSurface, muted = onSurfaceVariant,
        line = outlineVariant, accent = primary, onAccent = onPrimary,
        soft = secondaryContainer, link = primary, saved = surfaceHigh,
        chatBg = if (dark) blend(background, 0xFF000000.toInt(), 0.25f) else surfaceLow, danger = error,
        bubbleOut = primary, onBubbleOut = onPrimary,
        bubbleIn = if (dark) surfaceHigh else background, onBubbleIn = onSurface,
        chip = surfaceHighest, onChip = onSurfaceVariant, handle = outline,
        field = if (dark) surfaceHigh else background, codeBg = surfaceHighest,
    )

    /** Стандартная схема Material 3 (baseline). */
    fun material(dark: Boolean): Palette = if (!dark) fromM3(
        false, primary = 0xFF6750A4.toInt(), onPrimary = 0xFFFFFFFF.toInt(),
        primaryContainer = 0xFFEADDFF.toInt(), onPrimaryContainer = 0xFF21005D.toInt(),
        secondaryContainer = 0xFFE8DEF8.toInt(), error = 0xFFB3261E.toInt(),
        background = 0xFFFEF7FF.toInt(), onSurface = 0xFF1D1B20.toInt(), onSurfaceVariant = 0xFF49454F.toInt(),
        surfaceLow = 0xFFF7F2FA.toInt(), surfaceContainer = 0xFFF3EDF7.toInt(),
        surfaceHigh = 0xFFECE6F0.toInt(), surfaceHighest = 0xFFE6E0E9.toInt(),
        outline = 0xFF79747E.toInt(), outlineVariant = 0xFFCAC4D0.toInt(),
    ) else fromM3(
        true, primary = 0xFFD0BCFF.toInt(), onPrimary = 0xFF381E72.toInt(),
        primaryContainer = 0xFF4F378B.toInt(), onPrimaryContainer = 0xFFEADDFF.toInt(),
        secondaryContainer = 0xFF4A4458.toInt(), error = 0xFFF2B8B5.toInt(),
        background = 0xFF141218.toInt(), onSurface = 0xFFE6E0E9.toInt(), onSurfaceVariant = 0xFFCAC4D0.toInt(),
        surfaceLow = 0xFF1D1B20.toInt(), surfaceContainer = 0xFF211F26.toInt(),
        surfaceHigh = 0xFF2B2930.toInt(), surfaceHighest = 0xFF36343B.toInt(),
        outline = 0xFF938F99.toInt(), outlineVariant = 0xFF49454F.toInt(),
    )

    /** Material You (Android 12+): тональные палитры системы. */
    private fun dynamic(context: Context, dark: Boolean): Palette {
        fun c(name: String): Int = context.getColor(context.resources.getIdentifier(name, "color", "android"))
        fun a1(t: Int) = c("system_accent1_$t")
        fun a2(t: Int) = c("system_accent2_$t")
        fun n1(t: Int) = c("system_neutral1_$t")
        fun n2(t: Int) = c("system_neutral2_$t")
        return if (!dark) fromM3(
            false, primary = a1(600), onPrimary = a1(0), primaryContainer = a1(100), onPrimaryContainer = a1(900),
            secondaryContainer = a2(100), error = 0xFFB3261E.toInt(),
            background = n1(10), onSurface = n1(900), onSurfaceVariant = n2(700),
            surfaceLow = blend(n1(10), n1(50), 0.5f), surfaceContainer = n1(50),
            surfaceHigh = blend(n1(50), n1(100), 0.5f), surfaceHighest = n1(100),
            outline = n2(500), outlineVariant = n2(200),
        ) else fromM3(
            true, primary = a1(200), onPrimary = a1(800), primaryContainer = a1(700), onPrimaryContainer = a1(100),
            secondaryContainer = a2(700), error = 0xFFF2B8B5.toInt(),
            background = n1(900), onSurface = n1(100), onSurfaceVariant = n2(200),
            surfaceLow = blend(n1(900), n1(800), 0.25f), surfaceContainer = blend(n1(900), n1(800), 0.45f),
            surfaceHigh = n1(800), surfaceHighest = blend(n1(800), n1(700), 0.5f),
            outline = n2(400), outlineVariant = n2(700),
        )
    }

    /** Vim-схема: из фона/текста и акцентов разворачиваем все роли. */
    private fun vim(p: VimColors, dark: Boolean): Palette {
        fun mix(f: Float) = blend(p.bg, p.fg, f)
        fun container(accent: Int) = blend(accent, p.bg, if (dark) 0.72f else 0.82f)
        return fromM3(
            dark, primary = p.primary, onPrimary = p.onPrimary,
            primaryContainer = container(p.primary), onPrimaryContainer = p.fg,
            secondaryContainer = container(p.secondary), error = p.error,
            background = p.bg, onSurface = p.fg, onSurfaceVariant = mix(if (dark) 0.78f else 0.72f),
            surfaceLow = mix(if (dark) 0.06f else 0.03f), surfaceContainer = mix(if (dark) 0.10f else 0.06f),
            surfaceHigh = mix(if (dark) 0.16f else 0.10f), surfaceHighest = mix(if (dark) 0.22f else 0.14f),
            outline = mix(if (dark) 0.35f else 0.45f), outlineVariant = mix(if (dark) 0.26f else 0.30f),
        )
    }

    /** Превью палитры для экрана выбора: (фон, акцент, текст). */
    fun preview(context: Context, id: String, dark: Boolean): Triple<Int, Int, Int> =
        resolve(context, id, dark).let { Triple(it.bg, it.accent, it.text) }
}

/** Смешивание цветов: f = 0 → a, f = 1 → b. */
fun blend(@ColorInt a: Int, @ColorInt b: Int, f: Float): Int {
    val inv = 1f - f
    val aA = (a ushr 24) and 0xFF; val aR = (a shr 16) and 0xFF; val aG = (a shr 8) and 0xFF; val aB = a and 0xFF
    val bA = (b ushr 24) and 0xFF; val bR = (b shr 16) and 0xFF; val bG = (b shr 8) and 0xFF; val bB = b and 0xFF
    return ((aA * inv + bA * f).toInt() shl 24) or ((aR * inv + bR * f).toInt() shl 16) or
        ((aG * inv + bG * f).toInt() shl 8) or (aB * inv + bB * f).toInt()
}

fun withAlpha(@ColorInt c: Int, alpha: Float): Int = ((alpha * 255).toInt().coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
