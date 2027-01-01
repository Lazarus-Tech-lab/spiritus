package ru.spiritus.android.ui.settings

/** #704: локальная проверка формы смены пароля (границы как на сервере: 8–72). */
object ChangePasswordLogic {
    const val MIN = 8
    const val MAX = 72

    fun canSubmit(current: String, new: String, repeat: String): Boolean =
        current.isNotEmpty() && new.length in MIN..MAX && new == repeat && new != current
}
