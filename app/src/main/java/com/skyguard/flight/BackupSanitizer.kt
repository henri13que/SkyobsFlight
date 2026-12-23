package com.skyguard.flight

/**
 * Pure Kotlin sanitizer for JSON backup restoration edge cases:
 * - Deduplicates flights sharing an id or legKey (keeps the most recently updated entry).
 * - Preserves manual boarding passes even if rawValue (QR) is blank when flight/route identity exists.
 * - Drops malformed or duplicate lounge entries without aborting the entire restore.
 */
internal object BackupSanitizer {
    fun sanitizeFlights(items: List<TrackedFlight?>): List<TrackedFlight>? {
        if (items.any { it == null || it.id.isNullOrBlank() || it.flightNumber.isNullOrBlank() }) return null
        val byId = linkedMapOf<String, TrackedFlight>()
        val byLeg = linkedMapOf<String, TrackedFlight>()
        for (f in items.filterNotNull()) {
            val fUpdated = f.lastUpdated ?: 0L
            val prevId = byId[f.id]
            if (prevId != null && (prevId.lastUpdated ?: 0L) > fUpdated) continue
            val key = f.legKey
            val prevLeg = if (key.isNotBlank()) byLeg[key] else null
            if (prevLeg != null && (prevLeg.lastUpdated ?: 0L) > fUpdated) continue
            if (prevLeg != null && prevLeg.id != f.id) byId.remove(prevLeg.id)
            byId[f.id] = f
            if (key.isNotBlank()) byLeg[key] = f
        }
        return byId.values.toList()
    }

    fun sanitizePasses(rawPasses: List<BoardingPass?>): List<BoardingPass>? {
        val seenIds = hashSetOf<String>()
        val clean = rawPasses.filterNotNull().filter { p ->
            if (p.id.isNullOrBlank()) return@filter false
            val hasIdentity = !p.rawValue.isNullOrBlank() ||
                !p.flightNumber.isNullOrBlank() ||
                (!p.fromIata.isNullOrBlank() && !p.toIata.isNullOrBlank())
            hasIdentity && seenIds.add(p.id)
        }
        return if (rawPasses.isNotEmpty() && clean.isEmpty()) null else clean
    }

    fun sanitizeLounges(rawLounges: List<ProfileLoungeCode?>?): List<ProfileLoungeCode>? {
        if (rawLounges == null) return null
        val seenIds = hashSetOf<String>()
        return rawLounges.filterNotNull().filter { lc ->
            !lc.id.isNullOrBlank() && !lc.rawValue.isNullOrBlank() && !lc.service.isNullOrBlank() && seenIds.add(lc.id)
        }
    }
}
