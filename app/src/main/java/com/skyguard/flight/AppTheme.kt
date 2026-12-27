package com.skyguard.flight

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration

/** Тема приложения: как в системе, всегда светлая или всегда тёмная. */
internal enum class AppTheme(val mode: Int) {
    SYSTEM(UiModeManager.MODE_NIGHT_AUTO),
    LIGHT(UiModeManager.MODE_NIGHT_NO),
    DARK(UiModeManager.MODE_NIGHT_YES);

    companion object {
        private const val PREFS = "skyobs_appearance"
        private const val KEY = "theme"

        fun parse(value: String?): AppTheme = entries.firstOrNull { it.name == value } ?: SYSTEM

        fun current(context: Context): AppTheme =
            parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

        /**
         * Android сам запоминает режим и применяет его до запуска экрана, поэтому заставка,
         * строка состояния и ресурсы values-night совпадают с выбранной темой.
         */
        fun select(context: Context, theme: AppTheme) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.name).apply()
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(theme.mode)
            }
        }

        fun isDark(context: Context): Boolean = when (current(context)) {
            LIGHT -> false
            DARK -> true
            SYSTEM -> context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
    }
}
