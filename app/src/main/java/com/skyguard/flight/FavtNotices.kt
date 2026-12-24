package com.skyguard.flight

import org.jsoup.nodes.Document
import java.time.OffsetDateTime

/** Сообщение канала @favt_info. */
data class FavtPost(val text: String, val at: Long? = null)

/** Разбор сообщений Росавиации. Правила совпадают с skyguard-web/favt.mjs. */
object FavtNotices {
    private val lifted = Regex("""(?iu)(?<!не\s)(?<!будут\s)снят[ыо]?(?!\p{L})|возобновил\p{L}*\s+при[её]м|штатном\s+режиме""")
    private val approval = Regex("""(?iu)по\s+согласованию""")
    private val closed = Regex("""(?iu)ков[её]р|введен[ыо](?!\p{L})|временн\p{L}*\s+ограничен\p{L}*\s+на\s+при[её]м|ограничен\p{L}*\s+введен|закрыт\s+на\s+при[её]м|приостановлен\p{L}*\s+при[её]м|не\s+принимает\s+и\s+не\s+отправляет""")

    /** Сообщения страницы канала от новых к старым. */
    fun parse(page: Document): List<FavtPost> = page.select("div.tgme_widget_message").reversed().mapNotNull { message ->
        // О снятии канал пишет ответом на старое сообщение: цитата идёт первой, её читать нельзя.
        message.select(".tgme_widget_message_reply").remove()
        val text = message.selectFirst("div.tgme_widget_message_text")?.text()?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val at = message.selectFirst("time[datetime]")?.attr("datetime")
            ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        FavtPost(text, at)
    }

    /** null — сообщение не говорит ни о введении, ни о снятии ограничений. */
    fun classify(text: String): AirspaceStatus? = when {
        lifted.containsMatchIn(text) -> AirspaceStatus.OPEN
        approval.containsMatchIn(text) -> AirspaceStatus.RESTRICTED
        closed.containsMatchIn(text) -> AirspaceStatus.CLOSED
        else -> null
    }

    /** Название в любом падеже: «Казань» найдётся в «аэропорту Казани», а «Орск» не найдётся в «Магнитогорск». */
    private fun nameRegex(name: String): Regex? {
        val words = name.trim().split(Regex("""[\s-]+""")).filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        return Regex("(?iu)(?<!\\p{L})" + words.joinToString("[\\s-]+") { word ->
            val stem = word.trimEnd { it.lowercaseChar() in "аеёиоуыюяьй" }.ifEmpty { word }
            stem.map { if (it.lowercaseChar() in "её") "[её]" else Regex.escape(it.toString()) }.joinToString("") +
                "[аеёиоуыюяьймхг]{0,3}"
        } + "(?!\\p{L})")
    }

    /** Канал пишет по-русски: по латинскому названию сообщения не найти. */
    fun isRussianName(name: String): Boolean = name.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    /** Последнее сообщение об аэропорте, которое меняет его статус. [posts] идут от новых к старым. */
    fun latest(posts: List<FavtPost>, names: List<String>): Pair<FavtPost, AirspaceStatus>? {
        val patterns = names.filter(::isRussianName).mapNotNull(::nameRegex)
        return posts.firstNotNullOfOrNull { post ->
            if (patterns.none { it.containsMatchIn(post.text) }) null else classify(post.text)?.let { post to it }
        }
    }
}
