package com.skyguard.flight

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.Normalizer
import java.util.Locale

private val cityTables by lazy {
    val type = object : TypeToken<List<Map<String, String>>>() {}.type
    checkNotNull(AirportEntry::class.java.getResourceAsStream("/i18n/cities-cyrl.json"))
        .bufferedReader().use { Gson().fromJson<List<Map<String, String>>>(it, type) }
}

internal fun cyrillicCity(english: String, russian: String): String {
    val (names, letters) = cityTables
    names[english.trim().lowercase(Locale.ROOT)]?.let { return it }
    val source = russian.takeIf { it.any { c -> c.code in 1024..1279 } } ?: english.ifBlank { russian }
    val plain = Normalizer.normalize(source, Normalizer.Form.NFC)
    return buildString {
        var i = 0
        while (i < plain.length) {
            val pair = if (i + 1 < plain.length) letters[plain.substring(i, i + 2)] else null
            val letter = plain[i].toString()
            val base = Normalizer.normalize(letter, Normalizer.Form.NFD).take(1)
            append(pair ?: letters[letter] ?: letters[base] ?: letter)
            i += if (pair == null) 1 else 2
        }
    }
}
