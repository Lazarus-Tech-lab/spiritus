package ru.spiritus.android.ui.chat

/**
 * Раскладка меню сообщения (#260). Все числа — пиксели в координатах корня оверлея.
 * [stripTop] = null, если реакций нет. [clipTop]/[clipBottom] — видимая часть пузыря (снимок обрезается).
 * [overlap] — сообщение не помещается вместе с панелями: оно на месте, панели лежат поверх него.
 */
data class MenuPlacement(
    val stripTop: Int?,
    val cardTop: Int,
    val clipTop: Int,
    val clipBottom: Int,
    val overlap: Boolean,
)

fun menuLayout(
    anchorTop: Int,
    anchorBottom: Int,
    viewportH: Int,
    stripH: Int,
    cardH: Int,
    canReact: Boolean,
    gap: Int,
    marginTop: Int,
    marginBottom: Int,
): MenuPlacement {
    val clipTop = anchorTop.coerceIn(0, viewportH)
    val clipBottom = anchorBottom.coerceIn(0, viewportH)
    val minY = marginTop
    val maxY = viewportH - marginBottom
    val spaceAbove = anchorTop - minY
    val spaceBelow = maxY - anchorBottom
    val sh = if (canReact) stripH else 0
    val stripBlock = if (canReact) sh + gap else 0

    if (spaceBelow >= cardH + gap) {
        val cardTop = anchorBottom + gap
        if (!canReact) return MenuPlacement(null, cardTop, clipTop, clipBottom, false)
        if (spaceAbove >= stripBlock) return MenuPlacement(anchorTop - gap - sh, cardTop, clipTop, clipBottom, false)
        if (spaceBelow >= cardH + gap + stripBlock) {
            // Сверху тесно: и реакции, и карточка снизу, реакции ближе к сообщению.
            return MenuPlacement(anchorBottom + gap, cardTop + stripBlock, clipTop, clipBottom, false)
        }
        // Снизу хватает только на карточку, сверху на реакции нет: обе панели снизу (реакции над
        // карточкой), если помещаются до самого края экрана без нижнего отступа.
        if (spaceBelow + marginBottom >= cardH + gap + stripBlock) {
            return MenuPlacement(anchorBottom + gap, cardTop + stripBlock, clipTop, clipBottom, false)
        }
    } else if (spaceAbove >= cardH + gap + stripBlock) {
        val cardTop = anchorTop - gap - cardH
        return MenuPlacement(if (canReact) cardTop - gap - sh else null, cardTop, clipTop, clipBottom, false)
    }
    // Фолбэк: сообщение на месте, карточка у нижнего края, реакции у верхнего края видимой части
    // сообщения (#454: раньше всегда у края экрана — отрывались от высокого медиа-сообщения).
    val cardTop = (maxY - cardH).coerceAtLeast(minY)
    val stripTop = if (canReact) (clipTop + gap).coerceIn(minY, maxOf(minY, cardTop - gap - sh)) else null
    return MenuPlacement(stripTop, cardTop, clipTop, clipBottom, true)
}
