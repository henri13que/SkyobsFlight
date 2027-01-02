package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

class ReliabilityTest {
    private val gson = Gson()
    private val now = 1800000000000L
    private val hour = TimeUnit.HOURS.toMillis(1)

    private fun flight(id: String, departureIn: Long = 10 * hour, status: FlightStatus? = null) = TrackedFlight(
        id, "SU100", date = "2027-01-15", status = status,
        departure = FlightEndpoint(iata = "SVO", scheduledUtc = Instant.ofEpochMilli(now + departureIn).toString()),
        arrival = FlightEndpoint(iata = "LED", scheduledUtc = Instant.ofEpochMilli(now + departureIn + hour).toString()),
    )

    private fun read(json: String) = decodeStored(json, TrackedFlight::class.java, gson) { f ->
        f.takeIf { it.id.isNotBlank() && it.flightNumber.isNotBlank() }?.withNormalizedFlightIdentity()
    }

    @Test fun oneBadRecordDoesNotHideTheOthers() {
        val good = listOf(flight("a"), flight("b")).map(gson::toJson)
        // Wrong type, missing required fields, and a plain number instead of a record.
        val bad = listOf("""{"id":"x","flightNumber":"SU1","departure":"oops"}""", """{"date":"2027-01-15"}""", "7")
        val result = read("[" + listOf(good[0], bad[0], bad[1], "null", bad[2], good[1]).joinToString(",") + "]")
        assertEquals(listOf("a", "b"), result.rows.map { it.id })
        assertEquals(bad, result.damaged)
    }

    @Test fun cutTextGivesBackWhatItCan() {
        val text = "[" + gson.toJson(flight("a")) + ",{\"id\":\"b\",\"fli"
        val result = read(text)
        assertEquals(listOf("a"), result.rows.map { it.id })
        assertEquals(listOf(text), result.damaged)
        for (empty in listOf("", "null", "[]")) assertTrue(read(empty).run { rows.isEmpty() && damaged.isEmpty() })
    }

    @Test fun storedListReadsTheSameAsBefore() {
        val rows = listOf(flight("a", status = FlightStatus.DELAYED), flight("b").copy(
            live = LiveTelemetry(lat = 1.0, lon = 2.0, altitudeM = 3, speedKmh = 4, headingDeg = 5.0, source = "ADSB.lol", fetchedAt = now),
            skyPath = listOf(SkySample("abc123", now, 1.0, 2.0))))
        val result = decodeStored(gson.toJson(rows), TrackedFlight::class.java, gson) { it }
        assertEquals(rows, result.rows)
        assertTrue(result.damaged.isEmpty())
    }

    @Test fun damagedRecordsAreKeptOnceAndLimited() {
        val kept = DamagedRecords.merged(setOf("a"), listOf("a", "b", "b"))
        assertEquals(setOf("a", "b"), kept)
        assertEquals(50, DamagedRecords.merged(kept, (1..100).map { "n$it" }).size)
        assertTrue(DamagedRecords.merged(kept, (1..100).map { "n$it" }).containsAll(kept))
    }

    @Test fun journalRowWithoutDateIsNotUsed() {
        assertNull(readJournalLeg("""{"from":"SVO","to":"LED"}""", gson))
        assertNull(readJournalLeg("oops", gson))
        assertEquals("SVO", readJournalLeg("""{"day":"2026-01-01","from":"SVO","to":"LED"}""", gson)?.from)
    }

    @Test fun freePositionsStayWithoutTheLicence() {
        fun point(source: String) = LiveTelemetry(lat = 1.0, lon = 2.0, altitudeM = 3, speedKmh = 4, headingDeg = 5.0, source = source, fetchedAt = now)
        val path = listOf(SkySample("abc123", now, 1.0, 2.0))
        val free = flight("a").copy(live = point("ADSB.lol"), skyPath = path, skyAttempt = SkyAttempt(now, "empty"))
        assertEquals(free, free.withoutOpenSky())
        val licensed = free.copy(live = point(OPEN_SKY_SOURCE), lastOpenSky = point(OPEN_SKY_SOURCE),
            skyAttempt = SkyAttempt(now, "callsign", null, point(OPEN_SKY_SOURCE))).withoutOpenSky()
        assertNull(licensed.live); assertNull(licensed.lastOpenSky); assertNull(licensed.skyAttempt)
    }

    @Test fun oagIsAskedDuringTheLastDay() {
        val fresh = FlightPollState()
        assertFalse(FlightPolling.oagEarlyDue(flight("a", 25 * hour), fresh, now))
        assertTrue(FlightPolling.oagEarlyDue(flight("a", 23 * hour), fresh, now))
        assertFalse(FlightPolling.oagEarlyDue(flight("a", 23 * hour, FlightStatus.CANCELED), fresh, now))
        assertFalse(FlightPolling.oagEarlyDue(flight("a", -hour), fresh, now))
        val asked = FlightPollState(oagAttemptedAt = now - 3 * hour)
        assertFalse(FlightPolling.oagEarlyDue(flight("a", 10 * hour), asked, now))
        assertTrue(FlightPolling.oagEarlyDue(flight("a", 5 * hour), asked, now))
    }

    @Test fun oagRequestsPerFlightAreLimited() {
        val departure = now + 26 * hour
        val f = flight("a", 26 * hour)
        var state = FlightPollState()
        var requests = 0
        var time = now
        while (time < departure - 2 * hour) {
            if (FlightPolling.due(f, state, time, false)) {
                val early = FlightPolling.oagEarlyDue(f, state, time)
                if (early) requests++
                state = state.copy(attemptedAt = time, oagAttemptedAt = if (early) time else state.oagAttemptedAt)
            }
            time += TimeUnit.MINUTES.toMillis(15)
        }
        assertTrue("requests $requests", requests in 5..8)
    }

    @Test fun overdueFlightIsCheckedRarely() {
        val f = flight("a", -3 * hour, FlightStatus.EN_ROUTE)
        assertEquals(FlightPolling.OVERDUE_SKY_INTERVAL, FlightPolling.openSkyIntervalMillis(f, now))
        assertEquals(FlightPolling.FINAL_SKY_INTERVAL, FlightPolling.openSkyIntervalMillis(f, now - 2 * hour + 60_000L))
    }

    @Test fun backupReminder() {
        val day = TimeUnit.DAYS.toMillis(1)
        assertTrue(BackupReminder.present(flights = 2, passes = 0, wallet = 0, journal = 0, hasKeys = false).isEmpty())
        val all = BackupReminder.present(flights = 3, passes = 1, wallet = 1, journal = 1, hasKeys = true)
        assertEquals(BackupKind.entries.toSet(), all)
        assertEquals(BackupKind.entries, BackupReminder.missing(all, emptyMap(), now))
        val full = mapOf(BackupKind.FLIGHTS to now - day)
        assertEquals(listOf(BackupKind.JOURNAL, BackupKind.KEYS), BackupReminder.missing(all, full, now))
        val old = BackupKind.entries.associateWith { now - 31 * day }
        assertEquals(listOf(BackupKind.FLIGHTS, BackupKind.WALLET, BackupKind.JOURNAL), BackupReminder.missing(all, old, now))
        assertFalse(BackupReminder.due(listOf(BackupKind.KEYS), 0, now))
        assertFalse(BackupReminder.due(BackupKind.entries, now + day, now))
        assertTrue(BackupReminder.due(BackupKind.entries, now, now))
    }

    private fun memoryPrefs(failCommitKeys: Set<String> = emptySet()): android.content.SharedPreferences {
        val map = linkedMapOf<String, Any?>()
        return object : android.content.SharedPreferences {
            override fun getAll(): MutableMap<String, *> = map.toMutableMap()
            override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
            @Suppress("UNCHECKED_CAST")
            override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
                (map[key] as? Set<String>)?.toMutableSet() ?: defValues
            override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
            override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
            override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
            override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
            override fun contains(key: String?): Boolean = map.containsKey(key)
            override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
            override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
            override fun edit(): android.content.SharedPreferences.Editor {
                val pending = linkedMapOf<String, Any?>()
                val removals = mutableSetOf<String>()
                return object : android.content.SharedPreferences.Editor {
                    override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
                    override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
                    override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
                    override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
                    override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
                    override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
                    override fun remove(key: String?) = apply { if (key != null) removals += key }
                    override fun clear() = apply { map.clear() }
                    override fun commit(): Boolean {
                        if (pending.keys.any { it in failCommitKeys }) return false
                        removals.forEach { map.remove(it) }
                        map.putAll(pending)
                        return true
                    }
                    override fun apply() { commit() }
                }
            }
        }
    }

    @Test fun f08AndF09DamagedRecordsFailClosedOnCommitErrorAndOverflowBeyond50() {
        // 1. F08: Commit failure on damaged_<key> returns kept = false so caller refuses overwrite
        val failPrefs = memoryPrefs(failCommitKeys = setOf("damaged_flights"))
        val failRes = DamagedRecords.keep(failPrefs, "flights", listOf("""{"bad":1}"""), rawOriginal = """[{"bad":1}]""")
        assertFalse(failRes.kept)
        assertFalse(failRes.overflow)

        // 2. F09: 51 unique damaged records -> UI StringSet stays capped at 50, raw snapshot preserves full 51, kept = false!
        val prefs = memoryPrefs()
        val fiftyOne = (1..51).map { """{"i":$it}""" }
        val raw51 = fiftyOne.joinToString(prefix = "[", postfix = "]")
        val ovRes = DamagedRecords.keep(prefs, "flights", fiftyOne, rawOriginal = raw51)
        assertFalse(ovRes.kept)
        assertTrue(ovRes.overflow)
        assertEquals(51, ovRes.totalUnique)
        assertTrue(ovRes.rawPreserved)
        assertEquals(50, prefs.getStringSet("damaged_flights", emptySet())!!.size)
        assertTrue(prefs.getStringSet("damaged_raw_flights", emptySet())!!.contains(raw51))

        // 3. F09: Pre-filled 50 damaged items + repeated already-saved item stays kept = true, while +1 new item overflows!
        val prePrefs = memoryPrefs()
        val fifty = (1..50).map { """{"p":$it}""" }
        val ok50 = DamagedRecords.keep(prePrefs, "baggage", fifty)
        assertTrue(ok50.kept)
        assertFalse(ok50.overflow)

        val rep = DamagedRecords.keep(prePrefs, "baggage", listOf("""{"p":1}"""))
        assertTrue(rep.kept)
        assertFalse(rep.overflow)

        val plusOne = DamagedRecords.keep(prePrefs, "baggage", listOf("""{"p":51}"""), rawOriginal = """[{"p":51}]""")
        assertFalse(plusOne.kept)
        assertTrue(plusOne.overflow)
        assertEquals(51, plusOne.totalUnique)
        assertTrue(plusOne.rawPreserved)
    }

    @Test fun f10SecretStorageDistinguishesAbsentVsReadErrorAndDefersVariFlightMigration() {
        val syntheticKey = javax.crypto.spec.SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
        val wrongKey = javax.crypto.spec.SecretKeySpec(ByteArray(32) { (it + 99).toByte() }, "AES")
        val syntheticMcpToken = "vf_usr_synthetic_test_token_0123456789"
        val syntheticApiToken = "vf_api_synthetic_direct_9876543210"
        val combinedRaw = "$syntheticApiToken,$syntheticMcpToken"

        // Seed synthetic encrypted key into SharedPreferences as if saved on an earlier version
        val prefs = memoryPrefs()
        prefs.edit()
            .putBoolean(SkyGuardRepository.KEY_VARIFLIGHT_USE_PROXY, false)
            .putString(SkyGuardRepository.KEY_VARIFLIGHT_KEY, SecretValueCipher.encrypt(combinedRaw, syntheticKey))
            .commit()
        val originalCiphertext = prefs.getString(SkyGuardRepository.KEY_VARIFLIGHT_KEY, null)!!

        // 1. Transient Keystore unavailability (throwing keyProvider) -> ReadError, migration deferred, ciphertext untouched!
        val unavailableStorage = ApiSecretStorage(prefs) { throw java.security.GeneralSecurityException("keystore locked") }
        assertEquals(SecretReadResult.ReadError, unavailableStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY))
        assertEquals(SecretReadResult.Absent, unavailableStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_MCP_KEY))
        assertFalse(migrateVariFlightSecretsIfNeeded(prefs, unavailableStorage))
        assertFalse(prefs.getBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, false))
        assertEquals(originalCiphertext, prefs.getString(SkyGuardRepository.KEY_VARIFLIGHT_KEY, null))

        // 2. Transient decrypt mismatch (wrong key) -> ReadError (NOT Absent!), migration STILL deferred!
        val wrongKeyStorage = ApiSecretStorage(prefs) { wrongKey }
        assertEquals(SecretReadResult.ReadError, wrongKeyStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY))
        assertFalse(migrateVariFlightSecretsIfNeeded(prefs, wrongKeyStorage))
        assertFalse(prefs.getBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, false))
        assertEquals(originalCiphertext, prefs.getString(SkyGuardRepository.KEY_VARIFLIGHT_KEY, null))

        // 3. App restart with healthy Keystore -> Present, migration completes and separates MCP vs Aviation API tokens!
        val healthyStorage = ApiSecretStorage(prefs) { syntheticKey }
        assertEquals(SecretReadResult.Present(combinedRaw), healthyStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY))
        assertTrue(migrateVariFlightSecretsIfNeeded(prefs, healthyStorage))
        assertTrue(prefs.getBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, false))
        assertEquals(SecretReadResult.Present(syntheticMcpToken), healthyStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_MCP_KEY))
        assertEquals(SecretReadResult.Present(syntheticApiToken), healthyStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY))

        // 4. Genuine absence on fresh installation -> Absent, migration completes cleanly
        val freshPrefs = memoryPrefs()
        val freshStorage = ApiSecretStorage(freshPrefs) { syntheticKey }
        assertEquals(SecretReadResult.Absent, freshStorage.read(SkyGuardRepository.KEY_VARIFLIGHT_KEY))
        assertTrue(migrateVariFlightSecretsIfNeeded(freshPrefs, freshStorage))
        assertTrue(freshPrefs.getBoolean(SkyGuardRepository.KEY_VARIFLIGHT_MCP_SPLIT, false))
    }
}
