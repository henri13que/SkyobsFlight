package com.skyguard.flight

import android.content.Context

/** Local set of boarding pass IDs marked as belonging to another passenger (excluded from Visa PDF by default). */
internal object GuestPassStore {
    private const val PREFS = "skyobs_guest_passes_v1"
    private const val KEY = "ids"

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty().toSet()

    fun toggle(context: Context, id: String): Set<String> {
        val current = load(context).toMutableSet()
        if (!current.add(id)) current.remove(id)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, current).apply()
        return current
    }

    fun replaceAll(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, ids).apply()
    }
}
