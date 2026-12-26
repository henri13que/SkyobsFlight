package com.skyguard.flight

import com.skyguard.flight.ui.airspaceBriefText
import com.skyguard.flight.ui.airspaceEnds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class FavtNoticesTest {
    private fun latest(name: String, vararg posts: String) = FavtNotices.latest(posts.map { FavtPost(it) }, listOf(name))?.second

    @Test fun `notices are classified by severity`() {
        assertEquals(AirspaceStatus.CLOSED, FavtNotices.classify("Аэропорт Калуга. Введены временные ограничения на прием и выпуск ВС."))
        assertEquals(AirspaceStatus.OPEN, FavtNotices.classify("Временные ограничения на прием и выпуск ВС в аэропорту Калуга сняты."))
        assertEquals(AirspaceStatus.CLOSED, FavtNotices.classify("Ограничения пока не сняты, действуют временные ограничения на прием ВС."))
        assertEquals(AirspaceStatus.RESTRICTED, FavtNotices.classify("Внуково принимает рейсы по согласованию с соответствующими органами."))
        assertEquals(AirspaceStatus.CLOSED, FavtNotices.classify("Введены ограничения. О снятии ограничений сообщим дополнительно."))
        assertNull(FavtNotices.classify("О работе аэропортов в праздники"))
    }

    @Test fun `airport is found in any case form and not inside another name`() {
        val closed = "введены временные ограничения на прием ВС"
        assertEquals(AirspaceStatus.CLOSED, latest("Казань", "В аэропорту Казани $closed"))
        assertEquals(AirspaceStatus.CLOSED, latest("Минеральные Воды", "В аэропорту Минеральных Вод $closed"))
        assertEquals(AirspaceStatus.CLOSED, latest("Толмачёво", "Аэропорт Толмачево: $closed"))
        assertNull(latest("Орск", "Аэропорт Магнитогорск: $closed"))
        assertNull(latest("Киров", "Аэропорт Кировск: $closed"))
    }

    @Test fun `general post does not hide an earlier restriction`() {
        assertEquals(AirspaceStatus.CLOSED, latest("Внуково", "Внуково: о работе аэропорта", "Внуково: ограничения введены", "Внуково: ограничения сняты"))
    }

    @Test fun `brief covers departure before takeoff and arrival before landing`() {
        val now = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
        val flight = TrackedFlight(id = "1", flightNumber = "SU6", date = "2026-12-24",
            departure = FlightEndpoint(iata = "SVO", scheduledUtc = "2026-12-24T14:00:00Z"),
            arrival = FlightEndpoint(iata = "LED", scheduledUtc = "2026-12-24T15:30:00Z"))
        val airspace = mapOf("SVO" to AirspaceStatus.OPEN, "LED" to null)
        assertEquals(listOf("SVO" to AirspaceStatus.OPEN, "LED" to null), flight.airspaceEnds(airspace, now))
        assertEquals(listOf("LED" to null), flight.copy(status = FlightStatus.EN_ROUTE).airspaceEnds(airspace, now))
        assertEquals(emptyList<Any>(), flight.copy(status = FlightStatus.CANCELED).airspaceEnds(airspace, now))
        assertEquals(emptyList<Any>(), flight.airspaceEnds(emptyMap(), now))
        assertEquals("Без ограничений", airspaceBriefText(AirspaceStatus.OPEN))
        assertEquals("Нет данных", airspaceBriefText(null))
    }

    @Test fun `lifting posted as a reply is read and not the quoted restriction`() {
        val page = org.jsoup.Jsoup.parse("""<div class="tgme_widget_message_wrap"><div class="tgme_widget_message" data-post="favt_info/2">
<a class="tgme_widget_message_reply user-color-default" href="https://t.me/favt_info/1"><div class="tgme_widget_message_text js-message_reply_text">Аэропорт ТАМБОВ (Донское) ВВЕДЕНЫ временные ограничения на прием и выпуск воздушных судов.</div></a>
<div class="tgme_widget_message_text js-message_text">Аэропорт <b>ТАМБОВ</b><br/><b><u>СНЯТЫ</u> ограничения</b> на прием и выпуск воздушных судов.</div>
<time datetime="2026-12-24T03:00:00+00:00"></time></div></div>""")
        val post = FavtNotices.parse(page).single()
        val at = Instant.parse("2026-12-24T03:00:00Z").toEpochMilli()
        assertEquals(at, post.at)
        assertEquals(AirspaceStatus.OPEN, FavtNotices.latest(listOf(post), listOf("Тамбов"), now = at + 3_600_000L)?.second)
    }

    @Test fun `real channel wordings`() {
        assertEquals(AirspaceStatus.CLOSED, FavtNotices.classify("Аэропорт ВНУКОВО СНЯТЫ ограничения на выпуск воздушных судов. Ограничения на прием введены для обеспечения безопасности полетов."))
        assertEquals(AirspaceStatus.OPEN, FavtNotices.classify("Аэропорт ИЖЕВСК ВВЕДЕНЫ временные ограничения на прием и выпуск воздушных судов. UPD: аэропорт открыт на прием и выпуск воздушных судов"))
        assertEquals(AirspaceStatus.OPEN, FavtNotices.classify("СНЯТЫ временные ограниченияна прием и выпуск воздушных судов. Ограничения вводили для обеспечения безопасности полетов."))
        val names = FavtNotices.russianNames("UCT", "Ukhta Airport", "Ukhta")
        val posts = listOf(FavtPost("Аэропорт УХТА ВВЕДЕНЫ временные ограничения на прием и выпуск воздушных судов."))
        assertEquals(AirspaceStatus.CLOSED, FavtNotices.latest(posts, names)?.second)
        assertEquals(listOf("Калуга", "Грабцево"), FavtNotices.russianNames("KLF"))
    }

    @Test fun `post older than a day is not the current state`() {
        val now = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
        fun at(hours: Int) = FavtNotices.latest(
            listOf(FavtPost("Аэропорт Пенза. Введены ограничения", now - hours * 3_600_000L)), listOf("Пенза"), now)?.second
        assertEquals(AirspaceStatus.CLOSED, at(23))
        assertNull(at(25))
    }
}
