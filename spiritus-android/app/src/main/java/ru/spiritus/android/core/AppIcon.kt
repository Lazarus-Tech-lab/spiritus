package ru.spiritus.android.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * #395: иконка приложения на выбор — стандартная (призрак с тенями) или минималистичная. Переключение —
 * включением одного из двух `activity-alias` (`.LauncherStandard`/`.LauncherMinimal` → `MainActivity`) в манифесте;
 * у каждого своя адаптивная иконка, и тематическая (Monet) строится из того же варианта. Значок уведомлений
 * (`ic_stat_note`) — всегда минималистичный.
 * Выбор хранит сам PackageManager (состояние компонентов), отдельной настройки нет.
 */
enum class AppIconVariant(val alias: String) {
    STANDARD(".LauncherStandard"),
    MINIMAL(".LauncherMinimal");

    /** Имя алиаса — относительно namespace (пакета классов), пакет компонента — applicationId. */
    fun component(context: Context) = ComponentName(context.packageName, "ru.spiritus.android$alias")
}

object AppIcon {
    /** Текущий вариант: включённый алиас; по умолчанию (состояние из манифеста) — стандартный. */
    fun current(context: Context): AppIconVariant {
        val pm = context.packageManager
        return when (pm.getComponentEnabledSetting(AppIconVariant.MINIMAL.component(context))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> AppIconVariant.MINIMAL
            else -> AppIconVariant.STANDARD
        }
    }

    /** Включить [variant] и выключить второй; DONT_KILL_APP — приложение не перезапускается (лаунчер обновит иконку сам). */
    fun set(context: Context, variant: AppIconVariant) {
        if (current(context) == variant) return
        val pm = context.packageManager
        // сначала включаем нужный — чтобы ни на миг не остаться без точки входа в лаунчере
        pm.setComponentEnabledSetting(variant.component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (other in AppIconVariant.entries) if (other != variant) {
            pm.setComponentEnabledSetting(other.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
