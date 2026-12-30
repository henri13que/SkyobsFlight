package com.skyguard.flight

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes

internal enum class AppIconStyle(
    val id: String,
    val aliasSuffix: String,
    @DrawableRes val markDrawable: Int,
) {
    CLASSIC("classic", ".LauncherClassic", R.drawable.ic_skyobs_mark),
    GRAPHITE("graphite", ".LauncherGraphite", R.drawable.ic_skyobs_icon_graphite),
    DELTA("delta", ".LauncherDelta", R.drawable.ic_skyobs_icon_delta),
    TEGET("teget", ".LauncherTeget", R.drawable.ic_skyobs_icon_teget),
    SWISS("swiss", ".LauncherSwiss", R.drawable.ic_skyobs_icon_swiss);

    fun title(): String = when (this) {
        CLASSIC -> tr("Классика", "Classic")
        GRAPHITE -> tr("Графит", "Graphite")
        DELTA -> tr("Delta", "Delta")
        TEGET -> tr("Тегет", "Teget")
        SWISS -> tr("Swiss", "Swiss")
    }

    companion object {
        private const val PREF_FILE = "skyobs_appearance"
        private const val PREF_KEY = "app_icon_style"

        fun parse(raw: String?): AppIconStyle = entries.firstOrNull { it.id == raw } ?: CLASSIC

        fun load(context: Context): AppIconStyle {
            val prefs = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            return parse(prefs.getString(PREF_KEY, null))
        }

        fun apply(context: Context, style: AppIconStyle) {
            context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
                .edit().putString(PREF_KEY, style.id).apply()
            val pm = context.packageManager
            val pkg = context.packageName
            entries.forEach { option ->
                val state = if (option == style) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                runCatching {
                    pm.setComponentEnabledSetting(
                        ComponentName(pkg, "com.skyguard.flight${option.aliasSuffix}"),
                        state,
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }
}
