package com.skyguard.flight

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import java.io.StringReader

internal class StoredList<T>(val rows: List<T>, val damaged: List<String>)

/**
 * Reads a saved list one record at a time, so a record that cannot be read never hides the others.
 * [accept] returns the record to use, or null when it is unusable. Unreadable records come back as raw text.
 */
internal fun <T : Any> decodeStored(json: String, type: Class<T>, gson: Gson, accept: (T) -> T?): StoredList<T> {
    val rows = mutableListOf<T>()
    val damaged = mutableListOf<String>()
    if (json.isBlank() || json.trim() == "null") return StoredList(rows, damaged)
    try {
        val reader = JsonReader(StringReader(json))
        reader.beginArray()
        while (reader.hasNext()) {
            val element = JsonParser.parseReader(reader)
            if (element.isJsonNull) continue
            val row = runCatching { gson.fromJson(element, type)?.let(accept) }.getOrNull()
            if (row != null) rows += row else damaged += element.toString()
        }
        reader.endArray()
    } catch (_: Exception) {
        damaged += json
    }
    return StoredList(rows, damaged)
}

/** Raw text of records that could not be read. It stays on the phone and goes into the full backup. */
internal object DamagedRecords {
    private const val PREFIX = "damaged_"
    private const val LIMIT = 50
    private val files = listOf("skyguard_prefs", "skyobs.personal", "skyobs_baggage_v1", "skyobs_travel_wallet_v1")

    fun merged(kept: Set<String>, found: List<String>): Set<String> =
        kept + found.filterNot(kept::contains).distinct().take((LIMIT - kept.size).coerceAtLeast(0))

    /** Goes to the same preferences file as the list, so it is written before the list is saved again. */
    fun keep(prefs: SharedPreferences, key: String, found: List<String>) {
        if (found.isEmpty()) return
        val kept = prefs.getStringSet(PREFIX + key, null).orEmpty()
        val next = merged(kept, found)
        if (next != kept) prefs.edit { putStringSet(PREFIX + key, next) }
    }

    fun all(context: Context): Map<String, List<String>> = files.flatMap { file ->
        context.getSharedPreferences(file, Context.MODE_PRIVATE).all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(PREFIX)) return@mapNotNull null
            key.removePrefix(PREFIX) to (value as? Set<*>).orEmpty().filterIsInstance<String>()
        }
    }.filter { it.second.isNotEmpty() }.toMap()
}
