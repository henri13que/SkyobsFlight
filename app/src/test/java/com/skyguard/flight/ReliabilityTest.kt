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
}
