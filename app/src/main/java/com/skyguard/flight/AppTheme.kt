package com.skyguard.flight

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Тема приложения: как в системе, всегда светлая или всегда тёмная. */
internal enum class AppTheme(val mode: Int) {
    SYSTEM(UiModeManager.MODE_NIGHT_AUTO),
    LIGHT(UiModeManager.MODE_NIGHT_NO),
    DARK(UiModeManager.MODE_NIGHT_YES);

    companion object {
        private const val PREFS = "skyobs_appearance"
        private const val KEY = "theme"
        private val _revision = MutableStateFlow(0)
        val revision: StateFlow<Int> = _revision.asStateFlow()

        fun parse(value: String?): AppTheme = entries.firstOrNull { it.name == value } ?: SYSTEM

        fun current(context: Context): AppTheme =
            parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

        /**
         * Android сам запоминает режим и применяет его до запуска экрана, поэтому заставка,
         * строка состояния и ресурсы values-night совпадают с выбранной темой.
         * На Android 10–11 (API 29–30) смена темы применяется немедленно через revision.
         */
        fun select(context: Context, theme: AppTheme) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.name).apply()
            _revision.value++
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
