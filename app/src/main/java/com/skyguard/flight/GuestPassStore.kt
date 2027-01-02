package com.skyguard.flight

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local set of boarding pass IDs marked as belonging to another passenger (excluded from Visa PDF by default). */
internal object GuestPassStore {
    private const val PREFS = "skyobs_guest_passes_v1"
    private const val KEY = "ids"
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty().toSet()

    fun toggle(context: Context, id: String): Set<String> {
        val current = load(context).toMutableSet()
        if (!current.add(id)) current.remove(id)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, current).apply()
        _revision.value++
        return current
    }

    fun replaceAll(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, ids).apply()
        _revision.value++
    }

    internal fun notifyChanged() {
        _revision.value++
    }
}
