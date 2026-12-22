package com.skyguard.flight

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local-only passenger documents profile storage (Option A).
 * Stores ONLY ISO2 citizenships, RU passport type (biometric/non-biometric/unknown),
 * expiry YYYY-MM, and active visa/residence flags. Never stores full name or passport number.
 */
object DocsProfileStore {
    private const val PREFS = "skyobs_docs_profile_v1"
    private const val KEY = "profile_json"
    private val gson = Gson()
    private val state = MutableStateFlow(DocsProfile())
    @Volatile private var loaded = false

    fun observe(context: Context): StateFlow<DocsProfile> {
        ensureLoaded(context)
        return state.asStateFlow()
    }

    fun get(context: Context): DocsProfile {
        ensureLoaded(context)
        return state.value
    }

    fun save(context: Context, profile: DocsProfile): DocsProfile {
        val clean = profile.normalized()
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, gson.toJson(clean))
            .apply()
        loaded = true
        state.value = clean
        return clean
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            val parsed = raw?.let { runCatching { gson.fromJson(it, DocsProfile::class.java) }.getOrNull() }
            state.value = (parsed ?: DocsProfile()).normalized()
            loaded = true
        }
    }
}
