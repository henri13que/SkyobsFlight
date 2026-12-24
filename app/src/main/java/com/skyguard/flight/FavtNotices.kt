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

    // «СНЯТЫ ограничения на выпуск. Ограничения на прием введены»: вылеты разрешены, прилёты ещё нет.
    private val partial = Regex("""(?iu)снят[ыо]?\s+(?:временн\p{L}*\s+)?ограничен\p{L}*\s*на\s+выпуск[\s\S]*ограничен\p{L}*\s+на\s+при[её]м\s+введен""")
    // Иногда канал сообщает об открытии припиской к старому сообщению: «UPD: аэропорт открыт».
    private val reopened = Regex("""(?iu)аэропорт\p{L}*\s+(?:снова\s+)?открыт[ыо]?(?!\p{L})""")

    /** Сообщение старше суток ничего не говорит о сегодняшнем дне. */
    private const val MAX_AGE_MS = 24 * 3_600_000L

    /** Аэропорты, у которых в справочнике нет русского названия. Тот же список на сайте: skyguard-web/favt.mjs. */
    private val moreNames: Map<String, List<String>> = listOf(
        "GSV=Саратов|Гагарин;ULY=Ульяновск|Ульяновск Восточный;UCT=Ухта;UUA=Бугульма;IWA=Иваново;KVK=Апатиты|Хибины;ABA=Абакан;ACS=Ачинск;ADH=Алдан;AMV=Амдерма",
        "BCX=Белорецк;BGN=Белая Гора;BTK=Братск;BVJ=Бованенково;BVV=Итуруп;BWO=Балаково;BZK=Брянск;CKH=Чокурдах;CSH=Соловки;CYX=Черский",
        "DEE=Менделеево|Южно-Курильск;DKS=Диксон;DYR=Анадырь;EIE=Енисейск;EIK=Ейск;EKS=Шахтёрск;ERG=Ербогачён;GDG=Магдагачи;GVN=Советская Гавань;GYG=Маган",
        "HTG=Хатанга;IAA=Игарка;IGT=Магас;IKS=Тикси;INA=Инта;IRM=Игрим;KCK=Киренск;KGP=Когалым;KKQ=Красноселькуп;KMW=Кострома;KPW=Кепервеем;KSZ=Котлас",
        "KXD=Кондинское;KXK=Комсомольск-на-Амуре;KYZ=Кызыл;LDG=Лешуконское;LNX=Смоленск;LPK=Липецк;MJZ=Мирный;NEF=Нефтекамск;NER=Нерюнгри|Чульман",
        "NFG=Нефтеюганск;NLI=Николаевск-на-Амуре;NNM=Нарьян-Мар;NOJ=Ноябрьск;NOZ=Новокузнецк|Спиченково;NYA=Нягань;NYM=Надым;NYR=Нюрба;ODO=Бодайбо;OEL=Орёл|Орла",
        "OHH=Оха;OHO=Охотск;OKT=Октябрьский;OLZ=Олёкминск;PEX=Печора;PKC=Петропавловск-Камчатский|Елизово;PVS=Провидения;PWE=Певек;PYJ=Полярный",
        "RGK=Горно-Алтайск;RYB=Рыбинск;RZN=Рязань;SBT=Сабетта;SLY=Салехард;SUY=Сунтар;SWT=Стрежевой;TGK=Таганрог;TGP=Подкаменная Тунгуска;THX=Туруханск",
        "TLK=Талакан;TQL=Тарко-Сале;TYD=Тында;UEN=Уренгой;UIK=Усть-Илимск;UKX=Усть-Кут;ULK=Ленск;UMS=Усть-Мая;URS=Курск;USK=Усинск;USR=Усть-Нера;UTS=Усть-Цильма",
        "VGD=Вологда;VKT=Воркута;VLU=Великие Луки;VUS=Великий Устюг;VYI=Вилюйск;YMK=Мыс Каменный;ZKP=Зырянка;ZZO=Зональное",
        // Эти названия на сайте заданы отдельными правилами.
        "ZIA=Жуковский;KRR=Пашковский;RTW=Саратов;GRV=Грозный;MCX=Махачкала|Уйташ;OGZ=Владикавказ|Беслан;NAL=Нальчик;ASF=Астрахань",
        "IKT=Иркутск;IJK=Ижевск;NBC=Нижнекамск|Бегишево;ULV=Ульяновск|Баратаевка;CSY=Чебоксары;SKX=Саранск;KLF=Калуга|Грабцево;IAR=Ярославль|Туношна",
        "PKV=Псков;TOF=Томск|Богашёво;KEJ=Кемерово;BAX=Барнаул;OSW=Орск;ESL=Элиста;TBW=Тамбов;PEZ=Пенза;TOX=Тобольск;KRO=Курган;OVS=Советский;URJ=Урай",
        "KVX=Киров|Победилово;MQF=Магнитогорск;NSK=Норильск;CEE=Череповец",
    ).flatMap { it.split(';') }.associate { row -> row.substringBefore('=') to row.substringAfter('=').split('|') }

    /** Русские названия для поиска в канале: из справочника и из списка выше. */
    fun russianNames(code: String, vararg known: String): List<String> =
        (known.toList() + moreNames[code].orEmpty()).distinct()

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
        partial.containsMatchIn(text) -> AirspaceStatus.CLOSED
        reopened.containsMatchIn(text) -> AirspaceStatus.OPEN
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
    fun latest(
        posts: List<FavtPost>, names: List<String>, now: Long = System.currentTimeMillis(),
    ): Pair<FavtPost, AirspaceStatus>? {
        val patterns = names.filter(::isRussianName).mapNotNull(::nameRegex)
        return posts.firstNotNullOfOrNull { post ->
            if (post.at != null && now - post.at > MAX_AGE_MS) null
            else if (patterns.none { it.containsMatchIn(post.text) }) null else classify(post.text)?.let { post to it }
        }
    }
}
